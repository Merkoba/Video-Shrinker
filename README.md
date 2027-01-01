# Video Shrinker

An Android app that makes smaller copies of your videos before you upload them. It runs FFmpeg on the phone itself, so nothing is sent anywhere.

<img src="docs/screenshot.png" width="320" alt="Video Shrinker with CRF 28 and 1080p selected, showing a 412 MB example video reduced to 58 MB">

*Example values; results depend on the video.*

## Features

- **CRF quality:** quick buttons for 26, 28, 30 and 33, or anything from 18 to 40. Higher means a smaller file and lower quality.
- **Downscaling:** 4K, 1440p, 1080p, 720p or 480p. Smaller videos are never enlarged.
- **Remove sound:** for muted copies.
- **Several videos at once,** picked in the app or shared to it from your gallery.
- **Remembers your settings.**
- **Private:** the app doesn't have Android's internet permission.

Originals are never changed. Copies are saved in `Movies/Video shrinker`, with the settings in the name, such as `holiday-crf28-1080p.mp4`. They don't keep the recording date or location.

## Install

You need a 64-bit phone with Android 10 or newer. Prebuilt APKs, when available, are on the [Releases](../../releases) page. Otherwise, build it as shown below.

While it works, the app needs free space of about twice the video's size. Keep it open until it finishes.

## Build

On 64-bit Linux, you need a JDK (11 or newer), `curl`, `make`, `pkg-config`, `zip`, `unzip`, and the Android SDK with these packages:

```bash
sdkmanager "platforms;android-35" "build-tools;35.0.1"
```

Then:

```bash
export ANDROID_HOME=/path/to/android-sdk
./build-ffmpeg.sh   # once; downloads the Android NDK and compiles FFmpeg and x264
./build.sh          # makes VideoShrinker.apk
```

The first build creates `signing-key.jks`. Keep it private and backed up: Android only installs an update over an existing app if both are signed with the same key. To use your own key, set `KEY` and `KEYPASS`.

### Emulator

Don't test on an Android emulator or virtual machine. It isn't necessary and it is too slow, especially in cloud sessions, so skip it: build the APK and try it on a real phone instead.

## How it works

| File | What it does |
| --- | --- |
| `page.html` | The app's screen |
| `src/app/videoshrinker/MainActivity.java` | Picks videos, runs FFmpeg, saves and shares the results |
| `build-ffmpeg.sh` | Compiles a small FFmpeg with only the formats the app needs |
| `build.sh` | Packages and signs the app, without Gradle |

For each video, the app runs roughly this:

```bash
ffmpeg -i input.mp4 -vf "scale=...,format=yuv420p" -c:v libx264 -preset veryfast -crf 28 \
  -c:a aac -b:a 128k -map_metadata -1 -movflags +faststart output.mp4
```

## License

[GNU General Public License v3.0](LICENSE).

The app includes [FFmpeg](https://ffmpeg.org) and [x264](https://www.videolan.org/developers/x264.html), both under the GPL version 2 or later in this build. The exact versions are set in `build-ffmpeg.sh`. The Instrument Sans and Sofia Sans Condensed fonts are under the SIL Open Font License; see `fonts/`.
