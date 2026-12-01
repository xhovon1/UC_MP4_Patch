package com.xhovon.ucmp4.shared;

import android.net.Uri;

import java.util.Locale;

/** Conservative classifier: only video MIME types and known video/playlist extensions are intercepted. */
public final class VideoClassifier {
    private VideoClassifier() { }

    public static boolean isVideo(String url, String mimeType, String contentDisposition) {
        String mime = mimeType == null ? "" : mimeType.toLowerCase(Locale.ROOT).trim();
        if (mime.startsWith("video/")) return true;
        if (mime.contains("mpegurl") || mime.contains("vnd.apple.mpegurl") || mime.contains("dash+xml")) return true;

        String candidate = contentDisposition == null ? "" : contentDisposition.toLowerCase(Locale.ROOT);
        if (hasVideoExtension(candidate)) return true;
        return hasVideoExtension(url == null ? "" : url.toLowerCase(Locale.ROOT));
    }

    public static boolean isPlaylist(String url, String mimeType) {
        String value = ((url == null ? "" : url) + " " + (mimeType == null ? "" : mimeType))
                .toLowerCase(Locale.ROOT);
        return value.contains(".m3u8") || value.contains(".mpd")
                || value.contains("mpegurl") || value.contains("dash+xml");
    }

    private static boolean hasVideoExtension(String value) {
        if (value == null || value.isEmpty()) return false;
        String path = value;
        try {
            if (value.startsWith("http://") || value.startsWith("https://")) {
                String parsed = Uri.parse(value).getPath();
                if (parsed != null) path = parsed.toLowerCase(Locale.ROOT);
            }
        } catch (Throwable ignored) { }
        int query = path.indexOf('?');
        if (query >= 0) path = path.substring(0, query);
        int fragment = path.indexOf('#');
        if (fragment >= 0) path = path.substring(0, fragment);
        String[] extensions = {
                ".mp4", ".m4v", ".m3u8", ".mpd", ".webm", ".mkv", ".mov",
                ".avi", ".flv", ".3gp", ".ts", ".m4s", ".mpeg", ".mpg", ".ogv"
        };
        for (String extension : extensions) {
            if (path.endsWith(extension)) return true;
        }
        return false;
    }
}
