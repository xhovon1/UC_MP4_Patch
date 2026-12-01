package com.xhovon.ucmp4;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.xhovon.ucmp4.service.DownloadService;
import com.xhovon.ucmp4.shared.IntegrationContract;

public final class MainActivity extends Activity {
    private EditText urlField;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        consumeIncomingIntent(getIntent());
        askNotificationPermission();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        consumeIncomingIntent(intent);
    }

    private void buildUi() {
        int pad = dp(20);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);
        root.setBackgroundColor(0xFF10151E);

        TextView title = new TextView(this);
        title.setText("UC MP4 Patch");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(26);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        TextView subtitle = new TextView(this);
        subtitle.setText("Capture UC Browser video downloads and publish MP4 files only.");
        subtitle.setTextColor(0xFFB9C4D3);
        subtitle.setTextSize(14);
        subtitle.setPadding(0, dp(8), 0, dp(20));
        root.addView(subtitle);

        TextView label = new TextView(this);
        label.setText("Manual video URL (optional fallback)");
        label.setTextColor(0xFFE6EDF7);
        label.setTextSize(14);
        root.addView(label);

        urlField = new EditText(this);
        urlField.setSingleLine(true);
        urlField.setHint("https://example.com/video.m3u8");
        urlField.setTextColor(0xFFFFFFFF);
        urlField.setHintTextColor(0xFF7F8A99);
        urlField.setSelectAllOnFocus(false);
        urlField.setPadding(dp(12), dp(10), dp(12), dp(10));
        root.addView(urlField, new LinearLayout.LayoutParams(-1, -2));

        Button download = new Button(this);
        download.setText("Download as MP4");
        download.setOnClickListener(v -> queueManualUrl());
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(-1, -2);
        buttonParams.topMargin = dp(12);
        root.addView(download, buttonParams);

        status = new TextView(this);
        status.setTextColor(0xFFB9C4D3);
        status.setTextSize(13);
        status.setPadding(0, dp(18), 0, dp(12));
        status.setText("Ready. Captured and converted files are saved to Movies/UC Downloads.");
        root.addView(status);

        TextView setup = new TextView(this);
        setup.setText(
                "UC Browser target: com.UCMobile.intl\n" +
                "Configured version: 15.6.8.1502\n\n" +
                "ROOT INTEGRATION SETUP\n" +
                "1. Install and activate LSPosed through Magisk/Zygisk.\n" +
                "2. Install this app.\n" +
                "3. In LSPosed, enable UC MP4 Patch and select UC Browser (com.UCMobile.intl).\n" +
                "4. Force-stop and reopen UC Browser.\n\n" +
                "The hook captures UC WebView download callbacks and Android DownloadManager video requests. " +
                "Some player-only streams use private UC code and may need a hook tailored to your exact APK."
        );
        setup.setTextColor(0xFF91A0B3);
        setup.setTextSize(13);
        setup.setPadding(0, dp(10), 0, 0);
        root.addView(setup);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(root);
        setContentView(scroll);
    }

    private void queueManualUrl() {
        String url = urlField.getText().toString().trim();
        if (!DownloadService.isValidHttpUrl(url)) {
            Toast.makeText(this, "Enter a valid http(s) video URL", Toast.LENGTH_LONG).show();
            return;
        }
        Intent service = new Intent(this, DownloadService.class);
        service.setAction(DownloadService.ACTION_QUEUE);
        service.putExtra(IntegrationContract.EXTRA_TOKEN, IntegrationContract.TOKEN);
        service.putExtra("url", url);
        service.putExtra("source", "Manual");
        startQueueService(service);
        status.setText("Queued manual MP4 conversion. Check the notification for status.");
    }

    private void consumeIncomingIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_SEND.equals(intent.getAction())) return;
        String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (shared == null) return;
        String candidate = findHttpUrl(shared);
        if (!candidate.isEmpty()) urlField.setText(candidate);
    }

    private String findHttpUrl(String text) {
        for (String part : text.split("\\s+")) {
            String cleaned = part.replaceAll("^[<(]+|[)>.,]+$", "");
            if (DownloadService.isValidHttpUrl(cleaned)) return cleaned;
        }
        return "";
    }

    private void startQueueService(Intent intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent);
        else startService(intent);
    }

    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 401);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
