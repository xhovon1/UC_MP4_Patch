# UC MP4 Patch — Android 14 / UC Browser 15.6.8.1502

An Android companion app and legacy Xposed/LSPosed module for the UC Browser package `com.UCMobile.intl`.
The hook is loaded into UC Browser by LSPosed. Captured video download requests are passed to the companion app, where FFmpeg fetches/remuxes/transcodes them and publishes the result to:

`Movies/UC Downloads/`

The published media entry is always named with a `.mp4` extension and has MIME type `video/mp4`.

## What this build intercepts

- `android.webkit.WebView.setDownloadListener()` callbacks whose MIME type, filename, or URL identifies a video or HLS/DASH playlist.
- `android.app.DownloadManager.enqueue(DownloadManager.Request)` requests whose URI, request MIME field, or title identifies a supported video type.
- Shared HTTP/HTTPS video URLs can be pasted into the companion app and queued manually.

Supported input types include direct MP4/M4V, WebM, MKV, MOV, AVI, FLV, 3GP, MPEG/TS, HLS `.m3u8`, and DASH `.mpd` streams, subject to the codecs and access rules of the source.

The converter first attempts stream-copy/remux (fast, no quality loss). If the source container/codecs cannot be muxed as MP4, it attempts H.264/AAC conversion using the LGPL FFmpeg build's OpenH264 encoder, then Android's hardware H.264 encoder. Temporary conversion files are kept in the app cache and removed when the job ends.

## Important integration limitation

This is a generic runtime hook, not a reverse-engineered patch of UC's private player implementation. It can intercept the Android WebView download callback and Android DownloadManager paths, but UC may use a private Chromium/native player path for some playback pages. A stream that never reaches either hooked API will not be auto-captured by this first build.

For a fully player-native patch, supply the exact installed UC APK or XAPK bundle for `15.6.8.1502` (including split APKs if installed as a bundle). The package/version string alone does not reveal the private Java/native player methods. Do not install a third-party modified UC APK just to match this project.

The project does not bypass DRM, paywalls, authentication controls, geo restrictions, or other access controls. Streams with DRM protection are expected to fail conversion. Use it only for videos you are authorized to download.

## Requirements

- Android 14 (API 34)
- Magisk with Zygisk enabled
- LSPosed Zygisk framework installed and active
- UC Browser standard package: `com.UCMobile.intl`
- Android Studio with JDK 17 and Android SDK 35
- A 64-bit ARM phone (`arm64-v8a`) or x86_64 device for the published FFmpeg binaries

**Magisk does not itself provide Xposed method hooks.** Install LSPosed as a Magisk/Zygisk module first. This project's APK is then installed as a normal Android app and enabled as an LSPosed module.

## Install on the phone

1. In Magisk, enable Zygisk and reboot.
2. Install the official LSPosed Zygisk module from the LSPosed release page using Magisk, then reboot again.
3. Build and install `app-debug.apk` (or install the signed release APK).
4. Open LSPosed Manager → Modules → **UC MP4 Patch** → enable it.
5. Select **UC Browser** (`com.UCMobile.intl`) in the module scope.
6. Force-stop UC Browser and reopen it.
7. Allow notifications for UC MP4 Patch so foreground conversion status is visible.
8. Use UC's normal video download action. Captured jobs should appear as notifications and save to `Movies/UC Downloads/`.

To undo the patch, disable UC MP4 Patch in LSPosed and reboot. UC Browser's APK is never modified on disk.

## Build in Android Studio

1. Open this folder (`UC_MP4_Patch`) in Android Studio.
2. Allow Gradle sync and SDK 35 installation.
3. Select **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. Install the generated `app/build/outputs/apk/debug/app-debug.apk`.

The module uses the maintained FFmpegKit-compatible dependency:

`dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.7`

The project pins the LGPL `full` variant, not the GPL `full-gpl` variant. Its OpenH264 encoder is used for fallback conversion; the project intentionally does not use x264.

## Troubleshooting

- **Module does not appear in LSPosed:** verify APK installation, reboot after LSPosed activation, and open LSPosed Manager again.
- **No UC interception:** verify module scope contains `com.UCMobile.intl`; force-stop UC Browser; test a normal downloadable video with a `video/*` MIME type. Some player implementations bypass the hooked Android APIs.
- **Conversion fails:** the URL may have expired, require additional site-specific headers, use an unsupported codec, or be DRM protected. Try sharing/pasting a direct authorized stream URL into the app.
- **No public output:** check free storage and notification status. Published files appear under `Movies/UC Downloads/`.

## Project layout

- `app/src/main/java/com/xhovon/ucmp4/hook/` — LSPosed hooks.
- `app/src/main/java/com/xhovon/ucmp4/service/` — foreground conversion service.
- `app/src/main/java/com/xhovon/ucmp4/shared/` — media URL classifier.
- `app/src/main/assets/xposed_init` — legacy Xposed entry registration.
- `app/src/main/resources/META-INF/xposed/scope.list` — suggested target scope.

## Safety and packaging notes

- This repository contains source code only; no prebuilt APK is included because the build environment used to prepare this ZIP has no Android SDK/Gradle toolchain.
- This is an LSPosed module APK, not a standalone Magisk flashable ZIP. LSPosed itself is installed through Magisk/Zygisk.
- Preserve the FFmpeg AAR's bundled license and third-party notices in any redistributed APK. See `THIRD_PARTY_NOTICES.md`.
