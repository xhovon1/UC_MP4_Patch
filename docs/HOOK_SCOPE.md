# Hook scope and verification notes

Target package configured in source: `com.UCMobile.intl`.

The module only attaches when LSPosed loads the `com.xhovon.ucmp4.hook.UcHookEntry` class into that package. It installs two hooks:

1. `WebView.setDownloadListener(DownloadListener)` — observes the listener object and hooks its `onDownloadStart(String, String, String, String, long)` implementation. It captures known video MIME types, filenames, and video/playlist URL extensions.
2. `DownloadManager.enqueue(DownloadManager.Request)` — inspects the request URI, MIME field, title, and request headers. Recognized video requests are forwarded to the exported companion foreground service and the browser's original enqueue result is replaced with `-1` to avoid a second non-MP4 download.

Cookies are read via `CookieManager` when available; WebView callback user-agent and content-disposition values are forwarded. DownloadManager request Referer/Cookie/User-Agent headers are extracted when present.

The user must enable the module and assign UC Browser scope in LSPosed. The `scope.list` file is a recommended/default scope hint; verify the scope manually in LSPosed Manager.

The exact UC 15.6.8.1502 binary was not available during preparation, so this project does not claim to hook UC's private video player classes. For that, inspect the exact installed APK/splits and validate methods against that build before adding deeper hooks.
