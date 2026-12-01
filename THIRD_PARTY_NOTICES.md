# Third-party notices

## FFmpegKit-compatible Android libraries

Dependency: `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.7`

The maintainer identifies the non-GPL `full` artifact as LGPL-3.0. This project does not depend on any `-gpl` FFmpeg artifact and does not invoke the GPL x264 encoder. The converter uses stream-copy/remux, OpenH264 when available, and Android MediaCodec as a fallback.

Project and license information: https://github.com/ffmpegkit-maintained/ffmpeg

The dependency AAR carries its own third-party notices. Do not strip those notices from builds or redistributions.

## Xposed API

Compile-only dependency: `de.robv.android.xposed:api:82`, provided at runtime by LSPosed. It is not packaged into the app APK.

Project: https://github.com/LSPosed/LSPosed
