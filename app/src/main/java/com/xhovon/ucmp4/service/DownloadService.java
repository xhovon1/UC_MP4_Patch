package com.xhovon.ucmp4.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.provider.MediaStore;

import com.arthenica.ffmpegkit.FFmpegKit;
import com.arthenica.ffmpegkit.FFmpegSession;
import com.arthenica.ffmpegkit.ReturnCode;
import com.xhovon.ucmp4.shared.IntegrationContract;

import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.net.URI;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Serial foreground conversion queue. Output is always published as video/mp4. */
public final class DownloadService extends Service {
    public static final String ACTION_QUEUE = "com.xhovon.ucmp4.QUEUE";
    private static final String CHANNEL_ID = "uc_mp4_downloads";
    private static final int NOTIFICATION_ID = 4107;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startAsForeground("Preparing MP4 conversion…");
        if (intent == null || !ACTION_QUEUE.equals(intent.getAction())
                || !IntegrationContract.TOKEN.equals(intent.getStringExtra(IntegrationContract.EXTRA_TOKEN))) {
            stopSelfResult(startId);
            return START_NOT_STICKY;
        }
        final String url = intent.getStringExtra("url");
        if (!isValidHttpUrl(url)) {
            updateNotification("Rejected an invalid video URL", false);
            stopSelfResult(startId);
            return START_NOT_STICKY;
        }

        final String userAgent = safe(intent.getStringExtra("user_agent"));
        final String referer = safe(intent.getStringExtra("referer"));
        final String cookie = safe(intent.getStringExtra("cookie"));
        final String disposition = safe(intent.getStringExtra("content_disposition"));
        final String mime = safe(intent.getStringExtra("mime_type"));
        executor.execute(() -> {
            try {
                convertAndPublish(url, userAgent, referer, cookie, disposition, mime);
            } catch (Throwable error) {
                updateNotification("MP4 conversion failed: " + shortMessage(error), false);
            } finally {
                cleanupTemporaryFiles();
                stopSelfResult(startId);
            }
        });
        return START_NOT_STICKY;
    }

    private void convertAndPublish(String url, String userAgent, String referer, String cookie,
                                   String disposition, String mime) throws Exception {
        File tempDir = new File(getCacheDir(), "ucmp4");
        if (!tempDir.exists() && !tempDir.mkdirs()) throw new IllegalStateException("Cannot create temporary folder");
        String token = UUID.randomUUID().toString();
        File output = new File(tempDir, token + ".mp4");
        updateNotification("Downloading and remuxing video…", true);

        FFmpegSession session = null;
        for (int mode = 0; mode < 3; mode++) {
            if (mode == 1) updateNotification("Remux unavailable; encoding MP4 with OpenH264…", true);
            if (mode == 2) updateNotification("Trying Android hardware H.264 encoder…", true);
            if (output.exists()) output.delete();
            session = FFmpegKit.executeWithArguments(buildArguments(
                    url, userAgent, referer, cookie, output.getAbsolutePath(), mode));
            if (ReturnCode.isSuccess(session.getReturnCode()) && isUsable(output)) break;
        }

        if (session == null || !ReturnCode.isSuccess(session.getReturnCode()) || !isUsable(output)) {
            String details = session == null ? null : session.getFailStackTrace();
            output.delete();
            throw new IllegalStateException(details == null || details.trim().isEmpty()
                    ? "The stream could not be converted. It may be DRM-protected or unavailable."
                    : details.substring(0, Math.min(220, details.length())));
        }

        String displayName = makeDisplayName(disposition, url);
        Uri published = publishMp4(output, displayName);
        output.delete();
        updateNotification("Saved MP4: " + displayName, false);
        sendBroadcast(new Intent("com.xhovon.ucmp4.DOWNLOAD_COMPLETE").setPackage(getPackageName())
                .putExtra("display_name", displayName).putExtra("uri", published.toString()));
    }

    private String[] buildArguments(String url, String userAgent, String referer, String cookie,
                                    String outputPath, int mode) {
        List<String> args = new ArrayList<>();
        add(args, "-hide_banner", "-y", "-nostdin", "-protocol_whitelist",
                "file,http,https,tcp,tls,crypto,data");
        if (!userAgent.isEmpty()) add(args, "-user_agent", userAgent);
        StringBuilder headers = new StringBuilder();
        if (!referer.isEmpty()) headers.append("Referer: ").append(referer).append("\r\n");
        if (!cookie.isEmpty()) headers.append("Cookie: ").append(cookie).append("\r\n");
        if (headers.length() > 0) add(args, "-headers", headers.toString());
        add(args, "-i", url, "-map", "0:v:0", "-map", "0:a?", "-sn", "-dn");
        if (mode == 1) {
            // The selected LGPL FFmpeg build contains OpenH264 but not x264 (which is GPL).
            add(args, "-c:v", "libopenh264", "-b:v", "1800k", "-pix_fmt", "yuv420p",
                    "-c:a", "aac", "-b:a", "128k");
        } else if (mode == 2) {
            // Use the Android device's H.264 MediaCodec encoder as a second conversion fallback.
            add(args, "-c:v", "h264_mediacodec", "-b:v", "1800k", "-pix_fmt", "yuv420p",
                    "-c:a", "aac", "-b:a", "128k");
        } else {
            add(args, "-c", "copy");
        }
        add(args, "-movflags", "+faststart", "-f", "mp4", outputPath);
        return args.toArray(new String[0]);
    }

    private static void add(List<String> list, String... values) {
        for (String value : values) list.add(value);
    }

    private Uri publishMp4(File source, String displayName) throws Exception {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Video.Media.DISPLAY_NAME, displayName);
        values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.Video.Media.RELATIVE_PATH,
                    Environment.DIRECTORY_MOVIES + "/UC Downloads");
            values.put(MediaStore.Video.Media.IS_PENDING, 1);
        }
        Uri collection = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ? MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        Uri uri = getContentResolver().insert(collection, values);
        if (uri == null) throw new IllegalStateException("Android could not create the MP4 media entry");

        boolean success = false;
        try (FileInputStream input = new FileInputStream(source);
             OutputStream output = getContentResolver().openOutputStream(uri, "w")) {
            if (output == null) throw new IllegalStateException("Could not open MP4 destination");
            byte[] buffer = new byte[1024 * 1024];
            int count;
            while ((count = input.read(buffer)) >= 0) output.write(buffer, 0, count);
            output.flush();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues ready = new ContentValues();
                ready.put(MediaStore.Video.Media.IS_PENDING, 0);
                getContentResolver().update(uri, ready, null, null);
            }
            success = true;
        } finally {
            if (!success) getContentResolver().delete(uri, null, null);
        }
        return uri;
    }

    private void cleanupTemporaryFiles() {
        File dir = new File(getCacheDir(), "ucmp4");
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isFile()) {
                try { file.delete(); } catch (Throwable ignored) { }
            }
        }
    }

    private static boolean isUsable(File file) {
        return file.exists() && file.isFile() && file.length() > 1024;
    }

    private String makeDisplayName(String disposition, String url) {
        String base = extractFilename(disposition);
        if (base.isEmpty()) {
            try {
                String path = Uri.parse(url).getLastPathSegment();
                if (path != null && !path.trim().isEmpty()) base = path;
            } catch (Throwable ignored) { }
        }
        if (base.isEmpty()) base = "UC_Video_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        base = base.replaceAll("(?i)\\.(mp4|m4v|m3u8|mpd|webm|mkv|mov|avi|flv|3gp|ts|mpeg|mpg)$", "");
        base = base.replaceAll("[^a-zA-Z0-9._ -]", "_").trim();
        if (base.isEmpty()) base = "UC_Video";
        if (base.length() > 90) base = base.substring(0, 90);
        return base + ".mp4";
    }

    private static String extractFilename(String disposition) {
        if (disposition == null) return "";
        String lower = disposition.toLowerCase(Locale.ROOT);
        int index = lower.indexOf("filename*");
        if (index < 0) index = lower.indexOf("filename");
        if (index < 0) return "";
        int equals = disposition.indexOf('=', index);
        if (equals < 0) return "";
        String value = disposition.substring(equals + 1).trim();
        if (value.startsWith("\"")) {
            int end = value.indexOf('"', 1);
            if (end > 1) value = value.substring(1, end);
        } else {
            int semicolon = value.indexOf(';');
            if (semicolon >= 0) value = value.substring(0, semicolon).trim();
        }
        int slash = Math.max(value.lastIndexOf('/'), value.lastIndexOf('\\'));
        return slash >= 0 ? value.substring(slash + 1) : value;
    }

    public static boolean isValidHttpUrl(String value) {
        if (value == null || value.length() > 8192) return false;
        try {
            URI uri = new URI(value.trim());
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) return false;
            return uri.getHost() != null && !uri.getHost().isEmpty();
        } catch (Exception ignored) {
            return false;
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    "UC MP4 downloads", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Video download and MP4 conversion status");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private void startAsForeground(String text) {
        Notification notification = buildNotification(text);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void updateNotification(String text, boolean ongoing) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(text, ongoing));
    }

    private Notification buildNotification(String text) {
        return buildNotification(text, true);
    }

    private Notification buildNotification(String text, boolean ongoing) {
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        builder.setContentTitle("UC MP4 Patch")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setOngoing(ongoing)
                .setOnlyAlertOnce(true);
        return builder.build();
    }

    private static String safe(String value) { return value == null ? "" : value.trim(); }
    private static String shortMessage(Throwable t) {
        String message = t.getMessage();
        if (message == null || message.trim().isEmpty()) return t.getClass().getSimpleName();
        return message.length() > 160 ? message.substring(0, 160) : message;
    }

    @Override
    public void onDestroy() {
        executor.shutdown();
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
