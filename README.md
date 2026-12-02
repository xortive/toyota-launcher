# Toyota Launcher

A native Android launcher for FYT/TEYES headunits, styled after mid-2000s Toyota navigation systems. Built for the JZS171 Crown installation on a TEYES CC3L, with a 1280 × 720 interface, Noto Sans JP typography, blue-green striped backgrounds, and tactile climate-style controls.

The launcher brings climate, radio, Bluetooth, phone projection, and sound controls into one interface. It uses native Kotlin views and Canvas rendering, without a WebView.

## Interface previews

These GIFs are recorded from the debug emulator with mocked vehicle, radio, Bluetooth, and DSP feedback. **CarPlay uses a widescreen CarPlay home-screen screenshot behind working climate controls; Android Auto uses an interactive layout stand-in. Neither clip is a live phone session.**

| Home launcher | Climate | Radio |
| --- | --- | --- |
| ![Home launcher](docs/media/launcher.gif) | ![Climate controls](docs/media/climate.gif) | ![Radio controls](docs/media/radio.gif) |

| CarPlay layout preview | Bluetooth audio | Audio settings |
| --- | --- | --- |
| ![CarPlay UI preview with climate controls](docs/media/carplay.gif) | ![Bluetooth audio and device selection](docs/media/bluetooth.gif) | ![Headunit EQ, fader, vehicle amplifier and subwoofer](docs/media/audio.gif) |

| Phone and contacts | Launcher settings | Android Auto layout preview |
| --- | --- | --- |
| ![Bluetooth phone and contacts](docs/media/phone.gif) | ![Launcher settings and custom scrollbar](docs/media/settings.gif) | ![Android Auto UI preview with climate controls](docs/media/android-auto.gif) |

## Features

- Home screen with outside temperature, clock/date, app drawer, radio, climate, settings, and state-aware phone shortcuts.
- RHD dual-zone climate controls, five fan selections, airflow modes, and Celsius/Fahrenheit display. Airflow requests follow the CAN box's cycling behavior and keep reported intermediate feedback separate from the requested target.
- Wired and wireless CarPlay/Android Auto receiver integration with a permanent expandable climate strip, plus optional climate, volume, and Bluetooth-call overlays over other apps.
- FM/AM radio tuning, seek/scan, presets, and region/sensitivity controls.
- Bluetooth music transport, timing/artwork/codec feedback, device management, dial pad/call controls, searchable contacts, per-phone favorites and speed dial, automatic contact-sync choices, filtered call history, and phone-reported signal/battery indicators.
- Headunit EQ, fader, source levels, subwoofer, and original-car amplifier controls.
- English/Japanese titles, path-based Back navigation, custom chunky scrollbars, and full-screen choices/forms instead of app-owned dialogs.

## Current hardware support

Vehicle integration targets FYT's `com.syu.ms` Binder service and the tested Lexus IS300 CAN profile used by this Crown installation. This is an active hardware-specific project, not a universal Toyota adapter.

Wired and wireless CarPlay have both connected on the headunit. CarPlay music cut-outs, mid-song loudness changes and blank Now Playing text are still open, and the latest 5 GHz hotspot, video decoder and touch changes have not yet run with a phone on the car. Wired and wireless Android Auto are implemented using the installed CarLink receiver. Emulator checks cover JNI startup, wireless discovery messages, the Wi-Fi endpoint, native TCP transport and H.264 decoding; a real Android phone session has not yet been tested. Its preview GIF remains a UI stand-in. Other hardware verification gaps and the one-time OEM service/overlay setup are documented in the [Android implementation README](android/README.md), the [phone connection coordinator](android/docs/projection-coordinator.md) and the [Android Auto implementation](android/docs/android-auto.md).

The installed Android package remains `dev.crown.headunit` so existing installations and preferences can be updated in place. The project and application label are Toyota Launcher.

## Build and install

Requires the Android SDK (compile SDK 35, minimum device API 26) and a JDK; JDK 17 is recommended because the build targets Java 17. Set `JAVA_HOME` and `ANDROID_HOME` for your environment, then run:

```sh
./scripts/build-android.sh
```

The build script regenerates the vector icons, builds the debug and release APKs, and runs unit tests and lint. Gradle copies the shared icons and fonts into the build itself, so a fresh clone needs no other setup. Debug builds on an Android emulator use interactive mocks automatically; physical headunits and release builds use the hardware services.

On an emulator, install the debug APK directly:

```sh
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n dev.crown.headunit/.MainActivity
```

The CC3L headunit runs the release build, platform-signed: the projection hotspot needs the platform certificate for its privileged Wi-Fi APIs, and the release build is not debuggable and leaves the debug probes off the car. The signing helper first checks the headunit's framework certificate. `setup-launcher.py --apk` then installs in place with `adb install -r`, compiles Crown ahead of time and checks the hotspot permissions (`HEADUNIT` is the headunit's ADB serial, such as its IP and port):

```sh
python3 scripts/sign-cc3l-apk.py --serial HEADUNIT
python3 scripts/setup-launcher.py --serial HEADUNIT --verify-projection \
  --apk android/app/build/outputs/apk/platform-release/Crown-platform-release.apk
```

For a probe session, sign the debug build with `--variant debug`, install `android/app/build/outputs/apk/platform-debug/Crown-platform-debug.apk` with `adb install --no-streaming -r`, run the probe scripts, then reinstall the release build as above. Both builds share the package and certificate, so app data is kept.

Never install the ordinary debug APK or the unsigned release APK over the platform-signed car install. See [privileged deployment](android/docs/projection-coordinator.md#privileged-deployment) and [Android setup and integration](android/README.md) before installing on a headunit.

## Regenerate release GIFs

Start a landscape Android emulator and install `ffmpeg` (`brew install ffmpeg` on macOS). Run:

```sh
python3 scripts/record-previews.py
```

The script builds and installs the current debug APK, sets the emulator to **1280 × 720 at 144 dpi**, enables visible touch feedback, and records all nine screen recipes into `docs/media/`, with a still PNG for each screen. GIFs default to 960px wide at 10 fps; source recordings are 720p. It restores the touch-feedback setting and returns to Home afterward. It refuses to run on physical devices.

For selected screens or a new release capture:

```sh
python3 scripts/record-previews.py --only climate radio audio
python3 scripts/record-previews.py --serial emulator-5554 --skip-build --keep-video
python3 scripts/record-previews.py --language ja --width 1280 --fps 12
```

Use `--adb` or `--ffmpeg` for explicit executable paths, and `--output` for another artifact directory. `--skip-build` still installs the existing debug APK. The script uses accessible control names for most interactions, so moving buttons generally does not break captures; projection canvas interactions and swipes use coordinates. Update `RECIPES` in [record-previews.py](scripts/record-previews.py) when a flow or control name changes. `docs/media/manifest.json` records which pages/scenarios were captured and the APK SHA-256 for new captures.

The script leaves the emulator at 720p/144 dpi and the chosen title language. It uses fictitious phone/contact/media data. Preview GIFs can be checked into the repository; optional MP4s are ignored.

## Project layout

- [`android/`](android/): native launcher, hardware integration, tests, and implementation notes.
- [`assets/`](assets/): reusable SVG icons, bundled fonts, and vendor/license information.
- [`scripts/`](scripts/): builds, asset conversion, capture recipes, and hardware research utilities.
- [`docs/media/`](docs/media/): generated interface GIFs and capture metadata.

Bundled fonts and sourced icons retain their licenses and provenance under `assets/`. Protocol and firmware research is documented separately from the UI previews.

The debug-only CarPlay reference is a widescreen screenshot from MacStories, not an open-source UI asset. Source and provenance are recorded in [CarPlay preview reference](docs/reference/carplay.md); it is excluded from release APKs.
