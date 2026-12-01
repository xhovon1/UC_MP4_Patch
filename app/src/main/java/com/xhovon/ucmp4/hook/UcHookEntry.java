package com.xhovon.ucmp4.hook;

import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.WebView;
import android.util.Pair;

import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.xhovon.ucmp4.shared.VideoClassifier;
import com.xhovon.ucmp4.shared.IntegrationContract;

import de.robv.android.xposed.AndroidAppHelper;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Runtime hook for the standard UC Browser package. It does not modify UC's APK on disk.
 * Hooks WebView download callbacks and Android DownloadManager requests.
 */
public final class UcHookEntry implements IXposedHookLoadPackage {
    private static final String TARGET_PACKAGE = "com.UCMobile.intl";
    private static final String COMPANION_PACKAGE = "com.xhovon.ucmp4";
    private static final String SERVICE_CLASS = "com.xhovon.ucmp4.service.DownloadService";
    private static final Set<String> HOOKED_LISTENERS = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!TARGET_PACKAGE.equals(lpparam.packageName)) return;
        XposedBridge.log("UC MP4 Patch: loaded in " + lpparam.packageName + " / " + lpparam.processName);
        hookWebViewDownloadListener();
        hookDownloadManager();
    }

    private static void hookWebViewDownloadListener() {
        try {
            XposedHelpers.findAndHookMethod(WebView.class, "setDownloadListener", DownloadListener.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            Object listener = param.args[0];
                            if (listener == null) return;
                            hookListenerImplementation(listener);
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log("UC MP4 Patch: WebView hook unavailable: " + t);
        }
    }

    private static void hookListenerImplementation(final Object listener) {
        Class<?> type = listener.getClass();
        String key = type.getName();
        if (!HOOKED_LISTENERS.add(key)) return;

        Class<?> current = type;
        while (current != null && current != Object.class) {
            for (final Method method : current.getDeclaredMethods()) {
                if (!"onDownloadStart".equals(method.getName()) || method.getParameterTypes().length != 5) continue;
                try {
                    method.setAccessible(true);
                    XposedBridge.hookMethod(method, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                String url = stringArg(param.args, 0);
                                String userAgent = stringArg(param.args, 1);
                                String disposition = stringArg(param.args, 2);
                                String mime = stringArg(param.args, 3);
                                long length = param.args[4] instanceof Number ? ((Number) param.args[4]).longValue() : -1L;
                                if (!VideoClassifier.isVideo(url, mime, disposition)) return;

                                // The listener does not retain a WebView context; use the UC application context.
                                Context context = AndroidAppHelper.currentApplication();
                                if (context != null) {
                                    sendCapture(context, url, userAgent, disposition, mime, length, "WebView");
                                    // Replace UC's original download path after the companion service has started.
                                    param.setResult(null);
                                }
                            } catch (Throwable t) {
                                XposedBridge.log("UC MP4 Patch: WebView callback error: " + t);
                            }
                        }
                    });
                } catch (Throwable t) {
                    XposedBridge.log("UC MP4 Patch: could not hook listener method " + method + ": " + t);
                }
            }
            current = current.getSuperclass();
        }
    }

    private static void hookDownloadManager() {
        try {
            XposedHelpers.findAndHookMethod(DownloadManager.class, "enqueue", DownloadManager.Request.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Object request = param.args[0];
                                if (request == null) return;
                                Object uriObject = readField(request, "mUri");
                                if (uriObject == null) return;
                                String url = uriObject.toString();
                                String mime = stringValue(readField(request, "mMimeType"));
                                String title = stringValue(readField(request, "mTitle"));
                                StringBuilder headers = new StringBuilder();
                                String referer = "";
                                String cookie = "";
                                Object rawHeaders = readField(request, "mRequestHeaders");
                                if (rawHeaders instanceof List<?>) {
                                    for (Object entry : (List<?>) rawHeaders) {
                                        if (!(entry instanceof Pair)) continue;
                                        Pair<?, ?> pair = (Pair<?, ?>) entry;
                                        String name = stringValue(pair.first);
                                        String value = stringValue(pair.second);
                                        if (name.equalsIgnoreCase("Referer")) referer = value;
                                        if (name.equalsIgnoreCase("Cookie")) cookie = value;
                                        if (!name.isEmpty() && !value.isEmpty()) {
                                            headers.append(name).append(": ").append(value).append("\r\n");
                                        }
                                    }
                                }
                                if (!VideoClassifier.isVideo(url, mime, title)) return;

                                if (cookie.isEmpty()) cookie = readWebViewCookie(url);
                                String userAgent = findHeader(headers.toString(), "User-Agent");
                                Context context = AndroidAppHelper.currentApplication();
                                if (context != null) {
                                    sendCapture(context, url, userAgent, title, mime, -1L, "DownloadManager",
                                            referer, cookie);
                                    // Avoid leaving a non-MP4 copy in UC's own download queue.
                                    param.setResult(-1L);
                                }
                            } catch (Throwable t) {
                                XposedBridge.log("UC MP4 Patch: DownloadManager hook error: " + t);
                            }
                        }
                    });
        } catch (Throwable t) {
            XposedBridge.log("UC MP4 Patch: DownloadManager hook unavailable: " + t);
        }
    }

    private static Object readField(Object target, String name) {
        try { return XposedHelpers.getObjectField(target, name); }
        catch (Throwable ignored) { return null; }
    }

    private static String stringArg(Object[] args, int index) {
        return args != null && index < args.length && args[index] != null ? String.valueOf(args[index]) : "";
    }

    private static String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String findHeader(String headers, String wanted) {
        if (headers == null) return "";
        for (String line : headers.split("\\r?\\n")) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase(wanted)) {
                return line.substring(colon + 1).trim();
            }
        }
        return "";
    }

    private static String readWebViewCookie(String url) {
        try {
            CookieManager manager = CookieManager.getInstance();
            String value = manager.getCookie(url);
            return value == null ? "" : value;
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static void sendCapture(Context context, String url, String userAgent, String disposition,
                                    String mime, long contentLength, String source) {
        String cookie = readWebViewCookie(url);
        sendCapture(context, url, userAgent, disposition, mime, contentLength, source, "", cookie);
    }

    private static void sendCapture(Context context, String url, String userAgent, String disposition,
                                    String mime, long contentLength, String source, String referer, String cookie) {
        try {
            Intent intent = new Intent(IntegrationContract.ACTION_QUEUE);
            intent.setClassName(COMPANION_PACKAGE, SERVICE_CLASS);
            intent.putExtra(IntegrationContract.EXTRA_TOKEN, IntegrationContract.TOKEN);
            intent.putExtra("url", url == null ? "" : url);
            intent.putExtra("user_agent", userAgent == null ? "" : userAgent);
            intent.putExtra("content_disposition", disposition == null ? "" : disposition);
            intent.putExtra("mime_type", mime == null ? "" : mime);
            intent.putExtra("referer", referer == null ? "" : referer);
            intent.putExtra("cookie", cookie == null ? "" : cookie);
            intent.putExtra("content_length", contentLength);
            intent.putExtra("source", source);
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
            XposedBridge.log("UC MP4 Patch: started MP4 service from " + source);
        } catch (Throwable t) {
            XposedBridge.log("UC MP4 Patch: dispatch failed: " + t);
        }
    }
}
