# Toyota Launcher handoff

Repository: `/Users/malonso/Code/toyota-launcher`, branch `main`. The working tree
holds extensive uncommitted work; preserve it and never reset, clean or discard
untracked files.

Terms used below:

- **Crown** is the launcher app (package `dev.crown.headunit`, label Toyota Launcher).
- **CC3L** is the TEYES CC3L head unit in the car: FYT platform 6316, UIS8581A,
  Android 10 (API 29), 1280×720 panel.
- **FYT Toolkit** is the factory `com.syu.ms` Binder service that carries CAN,
  radio, Bluetooth, audio and amplifier commands. Its "modules" are numbered
  channels (module 0 system, 1 radio, 2 Bluetooth phone, 4 audio, 7 CAN).
- **Native receiver** is the factory `CarplayServer` binary. Crown drives it with
  numbered Binder commands (for example `200` start, `201` stop, `202` touch,
  `218` viewport, `225` hotspot credentials) and decodes its numbered
  notifications (for example `100` connection state, `109` wireless request,
  `113` Now Playing).
- **Coordinator** is `ProjectionCoordinator`, the event-driven state machine that
  owns every phone connection attempt.
- **Platform-signed** means signed with the CC3L's platform certificate (the public
  AOSP Android 10 test key), which grants the privileged Wi-Fi permissions the
  projection hotspot needs.
- **Probes** are the debug-only test activities and `FytProbeService` under
  `android/app/src/debug`, driven by scripts such as `capture-canbox.py`.

The dated session log that used to fill this file (11–13 October 2026) is kept
verbatim in [docs/history/handoff-log-2026-10.md](docs/history/handoff-log-2026-10.md).

## Objective

Crown replaces the factory launcher on the CC3L in a JZS171 Toyota Crown. It keeps
an OEM-style climate strip visible at all times and runs wired and wireless
CarPlay and Android Auto inside its own window, using the installed factory
projection engines. Radio, Bluetooth music and phone, audio/DSP settings and
climate popups are native Crown pages over the FYT Toolkit. The current focus is
CarPlay reliability and audio on the real car; broader feature work is parked.

## Current state

- **CarPlay on the car.** Wired CarPlay has worked since early October. Wireless
  CarPlay connected on 10 October, and connected again with the coordinator after
  the 11 October Bluetooth identity replay fix (the last build recorded as
  installed on the car; APK SHA-256 beginning `634f0c86`).
- **Open CarPlay symptoms reported by the user:** music cut-outs while video stays
  connected, mid-song quiet-to-louder jumps with unchanged displayed volume,
  skipping, and all-blank Now Playing title/artist/album. Persistent music focus
  and a playback-status-to-mixer mapping bug have been corrected in code; neither
  correction has been heard on the car.
- **Newest work, not yet run with a phone on the car:**
  - The projection hotspot always uses 5 GHz.
  - The Wi-Fi region and CarPlay frame rate are set in Launcher settings.
  - The CarPlay decoder runs in MediaCodec callback mode.
  - Touches go out on a dedicated thread.
  - Several reconnect bugs are fixed.
  - Wireless projection no longer asks for location.

  See the implemented table below.
- **Android Auto.** Wired and wireless paths are implemented on the installed
  CarLink GAL/JNI engine and pass emulator and captured-JNI checks. No Android
  phone session has run on the car.
- **DSP work is paused** at the user's request (12 October). Factory radio preset
  import is excluded at the user's request.
- **Install state.** Builds after the `634f0c86` bootstrap APK, including the
  audio-focus, metadata and all newer changes, are not recorded as installed on
  the car. Every build installed so far was the debuggable debug build; the next
  install switches the car to the platform-signed release build (see
  [Deployment](#deployment)).

## User requirements to preserve

- All four transports must work: wired/wireless CarPlay and wired/wireless
  Android Auto. Android phone validation is still outstanding.
- Crown may run on other FYT/TEYES units. Decode recovered messages and gate
  features on reported hardware/firmware capability instead of assuming the CC3L.
- Keep the native engines, permanent climate strip and existing audio routing.
  The CarPlay viewport is 1280×632 above an 88px climate strip; Android Auto uses
  a 1280×720 coded frame with 88px total vertical margin.
- **Wi-Fi region** is chosen in Launcher settings, default United States. Crown
  applies it as the Wi-Fi country code when it creates the projection hotspot.
- **The projection hotspot is always 5 GHz**, on a channel that needs no radar
  detection (DFS) in the chosen region. It never falls back to 2.4 GHz.
- **CarPlay frame rate** is chosen in Launcher settings: 60 fps (default) or 30 fps.
- **Wireless projection needs no location permission.** Location is requested
  only for the optional Android Auto GPS feed.
- The fascia rotary volume knob already works. Preserve it and do not duplicate
  volume handling. Some bezel buttons are hidden by the installation.
- Screen off must turn the panel off while audio and the session continue.
  Ignition sleep/wake should restore the remembered Bluetooth/projection choice.
- CarPlay navigation must be audible over FM, with FM lowered during prompts.
  Navigation, assistant and call channels must not take over the chosen
  entertainment source. Never force music playback on recovery.
- Adopt compatible existing native sessions. Use the head unit's driver-side
  setting (CAN module 7, value 1003), not fixed right-hand drive. Reconnect as fast
  as the protocol and the 10-second factory cooldown allow.
- Keep the CarPlay native receiver supervised and ready while Bluetooth is
  selected. Recoverable phone failures retry indefinitely while projection is
  preferred, with bounded individual attempts and clean ownership.
- Explicit Bluetooth selection suppresses projection until the preference
  changes. Wired attachment outranks pending wireless discovery but does not
  interrupt a connected wireless session. Calls block unsafe source/phone changes.
- The native "return to interface" action goes straight to Home. Home's
  connected-phone tile opens a CarPlay / Android Auto Now Playing page with Home
  and Open Projection buttons; returning Home leaves the session running.
- Privileged SoftAP/tethering access through platform signing is the agreed
  deployment. Probe it before changing Wi-Fi; never fall back to a local-only
  hotspot or depend on a live ADB connection.
- Vehicle amplifier volume uses bytes 0–127 with inverted direction and a
  quiet-side stop at 40, as the user chose. Older 0–63 notes are historical.

## Already implemented: do not redo as missing work

### Recent projection work (not yet run with a phone on the car)

| Area | Current implementation | Code |
| --- | --- | --- |
| CarPlay decoder | MediaCodec callback mode on a display-priority thread. Each decoded frame is presented as soon as its output callback arrives, with the decoder set to real-time priority and an operating rate equal to the frame rate. A size other than the configured viewport is rejected. `Video stats` logs `pending`/`pendingMax` (frames queued but not yet presented). | `projection/ProjectionVideoReceiver.kt` |
| Surface changes | Switching or detaching the surface waits for an in-flight frame, drops later frames for the old surface and ignores errors from the retired decoder, so leaving the CarPlay page no longer ends the session. Emulator: detach/reattach mid-stream started a fresh decoder and kept the session. | `ProjectionVideoReceiver.kt`, `ProjectionService.attach` |
| Video surface per attempt | Teardown detaches the surface; each new attempt hands it back, so a reconnect on the same page shows video again. | `ProjectionService.deliverReceiver` |
| Touch thread | CarPlay touches bypass the coordinator executor and native command lane. A dedicated display-priority thread sends `202`; a drag queued behind another drag replaces it, so only the newest position is sent. A failed touch is logged and the session continues. | `projection/ProjectionTouchLane.kt` |
| Frame-rate setting | Launcher settings → CarPlay frame rate (30/60, default 60), stored in `projection-settings` preferences. A change is applied when the next attempt finds the receiver idle, by rerunning the full idle configuration: `201` → `220` → 100 ms settle → `215` idle check → `218` viewport and frame rate → best-effort `213` branding → `214` driver side → `219` → `223` night mode, then Bluetooth identity `226` and surface `210`. `218` alone is rejected by an initialized receiver. | `ProjectionService.configureIdle`, `ProjectionSettings.kt` |
| Wi-Fi region and channel | Launcher settings → Wi-Fi region, 19 regions, default United States. Channels without DFS: 36–48 everywhere, plus 149–165 in US, CA, MX, CN, HK, SG, AU, NZ and 149–161 in KR. The factory `syu.wifi.apChannel` is kept when legal in the region, otherwise channel 36. The settings row shows region and resulting channel. | `projection/ProjectionSettings.kt`, `HotspotPolicy.kt`, `WirelessHotspot.kt` |
| Always 5 GHz | Android 10's `is5GHzBandSupported()` reports false whenever ordinary Wi-Fi is off (Crown's normal state between attempts), so the band is fixed at 5 GHz. If the AP cannot start on 5 GHz the attempt fails. `persist.lsec.carlink.apband` is not consulted. | `HotspotPolicy.kt` |
| Hotspot readiness once | Readiness is delivered once per hotspot; repeated AP/tether broadcasts no longer resend `225` and restart the 800 ms start delay. | `WirelessHotspot.kt` |
| Key failures | A rejected steering-wheel/hardware key command is logged and the session continues; it no longer triggers a reconnect. | `ProjectionService` key dispatch |
| Worker errors | Exceptions in service worker tasks are logged instead of disappearing inside unread futures. | `ProjectionService` |
| Wireless Android Auto screen-off | Follows the screen-off state like CarPlay. | `ProjectionService` |
| No location for wireless | The wireless start path no longer requests location; only the optional Android Auto GPS feed asks (request code 44). | `ui/MediaPages.kt` |

### Established projection and launcher behavior

| Area | Current implementation |
| --- | --- |
| Connection ownership | Typed events/states/effects, serialized coordinator, attempt IDs, stale-resource cleanup, one-shot protocol deadlines and ordered teardown. |
| Native receiver supervision | Missing Binder: factory property edge `sys.fyt.carplay=0` → 20 ms → `1`, recheck after 800 ms, indefinitely. Binder-death handling, independent receiver epoch, no polling of healthy receivers. |
| CarPlay handshake | Listener registration, Bluetooth identity `226`, wireless `109`/hotspot requests, actual network `225` → 800 ms → `200 [1]`; wired `200 [0]` after the `227 [0]` idle preflight; audio-off property copy. |
| Wireless readiness replay | Factory-style `226` refresh 900 ms after idle receiver readiness and on each new wireless attempt; Bluetooth changes debounce at 600 ms. |
| Branding/adoption | Best-effort `213` Home label and generated 180×180 PNG on fresh idle initialization. Live native states 1–4 are adopted without duplicate start. |
| Privileged hotspot | Saved AP credentials, ordinary Wi-Fi disabled first, SoftAP/tethering/interface readiness, AP ownership marker, Wi-Fi restoration markers. |
| Android Auto transport | Event-driven USB permission and accessory re-enumeration; verified wireless discovery; TCP on the AP subnet; cancellable 8-second start retransmission; factory GAL/JNI engine reused. Device switching, pairing checks, navigation focus, HFP priority, real GPS feed and reported head-unit identity are implemented and JNI/emulator-verified. |
| Projection Bluetooth | External FYT Bluetooth on the CC3L (type 8); type 0 units get the factory RFCOMM bridge. |
| Projection audio | Full CarPlay music focus while connected and selected; auxiliary, guidance and call focus separate. Only native media states 0/1 drive mixer route `157`; playback flags 2048/2049 are status only. Factory 3-second route-release grace. FM stays selected during navigation prompts. The 20-second mixer refresh experiment was withdrawn and must not return. |
| Notifications/metadata | Native `113` metadata and Now Playing readiness with partial merge; readiness gives metadata ownership of playback status. Numeric-only diagnostics for unknown `105`/`106`. Dedicated Now Playing page. |
| Startup ownership | Failed or unknown receiver queries never authorize cleanup; a persisted owned AP survives a missing Binder. |
| Video failure reporting | Android Auto codec failures report once per attempt; CarPlay socket loss is attempt-tagged with a bounded replacement grace. |
| Drive diagnostics | Rotating logs in `/sdcard/Android/data/dev.crown.headunit/files/projection-logs` (4 × 2 MiB). Launcher settings → Diagnostics → Save log snapshot copies them to `snapshots/<timestamp>/`. No credentials, phone identifiers or song text are logged. |
| Panel off | Menu screen-off sends FYT panel-off `16 [1]` and keeps the page and audio. |
| Radio | Native `FmNative` wrapper through the stock class loader, Crown-owned presets, RDS/stereo reads, autostore, bounded recovery with Retry. |
| Bluetooth phone | Multi-call states and controls, caller-name lookup, per-phone favorites and speed dial, contact-sync policy, Bluetooth power, OEM Bluetooth app access. |
| Climate | IS300 profiles 3080631/3146167 and Alphard direct airflow profiles; feedback-driven fan and airflow sequences; outside temperature from system module 0 field 40; Crown climate popup replaces the stock popup via command 1009. |
| DSP (paused) | EQ frequency/Q editing and native saved slots for chips 11–18 with capability gating; C7604 filters/bass/delay/stereo; DU561/C7738 filters, bass, widening, subwoofer cutoffs; C7738 surround and timing. |
| Release build | The car runs the platform-signed release build: not debuggable, no probes. `versionName` is `0.1.0-<git short hash>` so Diagnostics shows the installed commit. Gradle copies the shared icons and fonts itself (task `:app:syncSharedRes`), so a clean clone builds with Gradle alone. |

Coordinator deadlines: hotspot preparation 15 s; negotiation 60 s without a new
milestone; 120 s cap per attempt; accessory re-enumeration 10 s; teardown 10 s;
CarPlay start cooldown 10 s; established wireless CarPlay recovery window 30 s.

## Next work, in priority order

1. **Car test of the current build.** Build the tree, then platform-sign and
   install the release build as in [Deployment](#deployment). Run wired and
   wireless CarPlay with the iPhone. Check:
   - The hotspot comes up on 5 GHz in the chosen region. Logs record band, channel
     and region.
   - 60 and 30 fps both negotiate after a change made while idle. Look for
     `receiver reconfigured frameRate=` in the logs.
   - Video comes back after reconnect and after leaving and returning to the page.
   - Touch and drag feel responsive.
   - `Video stats` shows `pending` and read/input waits on the hardware decoder.
2. **CarPlay audio on the car.** Test iPhone playback for skipping, cut-outs and
   mid-song quiet-to-louder jumps. If a jump recurs, correlate native media states,
   focus events, route `157`, mixer callback 111 and Android music-stream volume in
   the projection logs. Do not restore the withdrawn periodic mixer refresh, and do
   not remove route `157` or force music volume to maximum.
3. **CarPlay Now Playing text.** Capture `113` readiness (kind 2) and metadata (kind
   1) on the car. Determine whether packets are absent, text is empty, the
   connection guard rejects them, or the page observer has gone, and fix that
   cause. Emulator checks with real Parcel framing pass but bypass receiver
   ownership. See `android/docs/carplay-metadata-investigation-results.json`.
4. **Decide Wi-Fi country restoration.** `WirelessHotspot` sets the system Wi-Fi
   country code to the chosen region and does not restore the previous value when
   the hotspot is torn down, so ordinary Wi-Fi also uses that region afterwards.
   Ask the user whether to restore the original code on teardown.
5. **Touch latency follow-ups.** Each `202` still waits for the Binder reply. Sending
   one-way would remove that wait, but whether the native receiver accepts it is
   unknown; the factory CarLink source is no longer on this machine. Android 10 has
   no standard low-latency decode switch; a vendor key for this chip is unknown.
6. **Android phone sessions.** Wired and wireless Android Auto on the car: video,
   touch, audio, microphone, calls, GPS feed, device switching and HFP re-link.
7. **Parked backlog** (resume only when the user reprioritizes):
   - Radio tuner power/force-use ownership (`media/StockRadioEngine.kt` does not
     reproduce the factory power-up/down lifecycle; establish which process owns
     tuner power before adding writes).
   - Physical acceptance of panel off/wake, multi-call, Bluetooth media/contacts,
     volume-popup dismissal and airflow transitions.
   - Capability coverage for other FYT units (radio backends, DSP profiles, panel
     geometry, exact volume maximum).
   - Bluetooth SMS, ringtone selection and contact photos.
   - DSP, using the resume checklist below.
8. **Structural items raised by the December repository review** (user decision):
   - Leaving the emulator preview code (`EmulatorMedia`, `MockVehicleSource`,
     `ProjectionPreviewView`) out of the release build, as part of giving
     `MediaRepository` a separate FYT and emulator backend.
   - One shared FYT Toolkit connection instead of about eleven.
   - Splitting `MainActivity` and `ProjectionService`.
   - `HeadunitProbeActivity` has no wrapper script.
   - `ProbeTransport.java` in `auto-bridge` ships in the release dex but only the
     debug Android Auto probe uses it.

DSP resume checklist:

1. Finish the C7738 timing GUI check first:
   `python3 scripts/verify-dsp-effects.py --serial emulator-5554 --timing-only --install`.
   The last run stopped at the script's assertion on the restore confirmation text
   `current on/off state is kept`. That is a verifier assertion, not an established
   production defect. Partial results are in
   `android/docs/dsp-timing-c7738-paused-results.json`.
2. Remaining profile-13 controls: speaker gains, surround mode and sound-field
   position editing.
3. Legacy chips 6/7/10 need profile-specific EQ parsing and command validation.
   DU561NEW profiles 17/18 deliberately reject frequency edits because the traced
   register path does not apply them.
4. Hardware coefficients, audible effect, slot persistence, reset side effects and
   power/wake are unverified on the car.

Resume files: `headunit/DspEffects.kt`, `DspEq.kt`, `DspSubwoofer.kt`,
`HeadunitState.kt`, `HeadunitRepository.kt`, `ui/HeadunitPages.kt`,
`MainActivity.kt`, and the debug `DspEffectsProbeActivity.kt` /
`DspEqProbeActivity.kt` with their scripts. DSP probes need the debug build on
the car (see probe sessions under [Deployment](#deployment)).

## Verification baseline

Current tree, run on the development Mac:

- **452 JVM unit tests pass**, debug lint passes, and the debug build assembles.
- Emulator (Crown720 AVD, 1280×720) checks:
  - Launcher settings shows the CarPlay frame rate and Wi-Fi region rows. Picking
    a region saves it to `projection-settings`.
  - Test H.264 went through the callback-mode decoder at 1280×632 and reached the
    screen, with clean shutdown.
  - Detaching and reattaching the surface mid-stream started a fresh decoder and
    the session stayed up.
  - The emulator's software decoder sometimes held 2–7 frames while the stream
    paused; the car's hardware decoder may differ.
- **No phone session has run on the car with these changes.**

Earlier evidence that still applies, each report carrying its own APK hash:

- `android/docs/projection-coordinator-emulator-results.json`: nine connection
  phases, Retry, climate interaction, Now Playing/Home, real Parcel framing for
  native notifications, branding `213` and wired `227`.
- `android/docs/android-auto-coordinator-regression.json`: factory GAL/JNI startup,
  discovery, Wi-Fi endpoint and native TCP exchange; `phoneConnected=false`.
- `android/docs/carplay-audio-state-emulator-results.json` and
  `carplay-metadata-live-ui-emulator-results.json`: production mixer dispatch and
  metadata handling with real Binder frames.
- `android/docs/projection-hotspot-cc3l-results.json`: privileged AP, tethering and
  interface readiness on the CC3L with Wi-Fi restoration, recorded on 11 October
  under the earlier band policy as **2.4 GHz channel 1**. It says nothing about
  the 5 GHz path and connected no phone.

Physical acceptance still needed: each transport through cold boot, remembered
autoconnect, unplug/reconnect, Bluetooth ↔ projection, Home/Now Playing ↔ video
and screen-off/wake; Wi-Fi initially on and off; FM with navigation, Siri and
calls; calls during negotiation; Binder death and process recreation; radio cold
start and wake; FYT force-stop cleanup and ignition sleep/wake.

## Deployment

Run from the repository root. JDK 17 is recommended because the build targets
Java 17; Gradle also runs on newer JDKs. Point `JAVA_HOME` at it, for example
`~/Library/CrownAndroid/tooling/jdk-17.0.20.1+1/Contents/Home` where that JDK is
installed. `scripts/build-android.sh` runs the same Gradle tasks.

```sh
python3 scripts/build-vector-assets.py
env JAVA_HOME=PATH_TO_JDK_17 \
  android/gradlew -p android :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug
```

The car runs the release build, platform-signed: it is not debuggable and has
none of the probes. The CC3L framework certificate matches the public AOSP
Android 10 test platform certificate; the signing helper pulls the device's
framework certificate and checks it before signing. `HEADUNIT` is the head
unit's ADB serial. Its IP changes with the network: the last recorded address was
`172.20.10.11:5555`, and several scripts default to `192.168.1.134:5555`.

```sh
python3 scripts/sign-cc3l-apk.py --serial HEADUNIT
python3 scripts/setup-launcher.py --serial HEADUNIT --verify-projection \
  --apk android/app/build/outputs/apk/platform-release/Crown-platform-release.apk
```

`sign-cc3l-apk.py` signs `app-release-unsigned.apk` into
`outputs/apk/platform-release/Crown-platform-release.apk`. With `--apk`,
`setup-launcher.py` runs `adb install --no-streaming -r`, compiles Crown ahead of
time with `cmd package compile -m speed -f dev.crown.headunit` (skip with
`--no-compile`), force-stops Crown so it restarts on the compiled code, then runs
the read-only projection check.

Probe sessions (`capture-canbox.py`, `probe-airflow.py`, `probe-projection.py`
and the other scripts that start debug activities) need the debug build. Sign it
the same way, install it over the car build, run the probes, then put the release
build back:

```sh
python3 scripts/sign-cc3l-apk.py --serial HEADUNIT --variant debug
adb -s HEADUNIT install --no-streaming -r android/app/build/outputs/apk/platform-debug/Crown-platform-debug.apk
# run the probe scripts
python3 scripts/setup-launcher.py --serial HEADUNIT --verify-projection \
  --apk android/app/build/outputs/apk/platform-release/Crown-platform-release.apk
```

Both builds share the package, the platform certificate and `versionCode` 1, so
`install -r` in either direction keeps app data.

Offline signing with the captured framework APK and cached key (add
`--variant debug` for a probe build):

```sh
python3 scripts/sign-cc3l-apk.py --framework-apk PATH_TO_CAPTURED_FRAMEWORK_APK \
  --key-directory PATH_TO_CACHED_PLATFORM_KEY_DIRECTORY
```

- Never install the ordinary debug-signed APK or the unsigned release APK over
  the platform-signed car install, and never uninstall to get around a signature
  mismatch.
- Signing keys stay outside the repository (`.gitignore` excludes `*.pk8`,
  `*.jks`, `*.p12` and `*.keystore`); never paste them into logs.
- `scripts/setup-launcher.py` without `--verify-projection` changes Home,
  permissions and package state. Review it before running.
- `--restore-stock` puts the factory launcher and Car Link back.
- The OEM Java `com.syu.carlink` frontend stays disabled and stock autoconnect is
  suppressed with FYT `166 [0]`. Keep its package and native library files
  installed, and never run both video frontends at once.

Pull drive logs after a car test:

```sh
adb -s HEADUNIT pull /sdcard/Android/data/dev.crown.headunit/files/projection-logs
```

Emulator checks (run sequentially; they share one emulator):

```sh
python3 scripts/verify-projection-coordinator.py --install
python3 scripts/verify-handoff-settings.py --install
python3 scripts/verify-carplay-audio-state.py --install
python3 scripts/verify-carplay-metadata-live-ui.py --install
python3 scripts/probe-android-auto.py --serial emulator-5554 \
  --factory-apk /tmp/crown-carlink-installed.apk --wireless \
  --output android/docs/android-auto-coordinator-regression.json
```

## Evidence map

Current references:

- [android/docs/projection-coordinator.md](android/docs/projection-coordinator.md):
  the current projection reference (sequences, privileged deployment, Wi-Fi
  region and channel policy, diagnostics, deadlines, evidence).
- [android/docs/android-auto.md](android/docs/android-auto.md): Android Auto engine
  integration and tested scope.
- [android/docs/projection-firmware-status.md](android/docs/projection-firmware-status.md):
  firmware status properties and their uncertainty.
- [android/README.md](android/README.md): screens, vehicle integration, settings,
  emulator scenarios and navigation inventory.
- [android/docs/lz-airflow.md](android/docs/lz-airflow.md),
  [android/docs/raw-airflow-route.md](android/docs/raw-airflow-route.md) and
  [android/docs/toyo-is300-command-reference.md](android/docs/toyo-is300-command-reference.md):
  climate and CAN command evidence.
- `android/docs/*.json`: emulator, JNI and source-trace reports, each with its own
  APK or source hashes.

Historical references (superseded where they disagree with current code):

- [android/docs/projection-integration.md](android/docs/projection-integration.md):
  first receiver integration and 10 October live wireless findings.
- [docs/history/bt-to-carplay.md](docs/history/bt-to-carplay.md): the 10 October
  polling connection flow.
- [docs/history/teyes-cc3l-handoff.md](docs/history/teyes-cc3l-handoff.md): the
  original 7 October technical handover. Its scope excluded radio and native music,
  which Crown now includes.
- [docs/history/handoff-log-2026-10.md](docs/history/handoff-log-2026-10.md): the
  11–13 October session log, with factory source coordinates for each change.

Code entry points (under `android/app/src/main/java/dev/crown/headunit/`):

- Projection: `projection/ProjectionService.kt`, `ProjectionCoordinator.kt`,
  `ReceiverLiveness.kt`, `NativeProjectionClient.kt`, `ProjectionVideoReceiver.kt`,
  `ProjectionTouchLane.kt`, `WirelessHotspot.kt`, `HotspotPolicy.kt`,
  `ProjectionSettings.kt`, `AndroidAutoSession.kt`.
- FYT core: `media/FytModule.kt`, `media/MediaRepository.kt`,
  `media/NativeRadioController.kt`, `media/StockRadioEngine.kt`,
  `headunit/HeadunitRepository.kt`, `headunit/HeadunitState.kt`.
- Calls and climate: `model/PhoneState.kt`, `data/FytPhoneSource.kt`,
  `data/FytVehicleSource.kt`, `model/FytCommands.kt`, `ClimateOsdService.kt`,
  `ui/MediaPages.kt`, `ui/HeadunitPages.kt`.

Saved factory artifacts (local paths; `/tmp` copies may be gone, so re-extract
from the known APK and confirm identity before citing):

| Target | Location and useful classes |
| --- | --- |
| Installed CarLink 2.25.1023.1625 (2125102316) | `/tmp/crown-carlink-installed.apk`, `/tmp/crown-carlink-full/sources`, `/tmp/crown-oem-events/sources`; `f/c`, `f/e`, `c/m`, `com/syu/carlink/CarLinkService`; Android Auto `d/t`, `d/b0`, `d/j0`. |
| Retained CarLink APK | `/Users/malonso/Documents/Codex/2026-10-06/w/work/lz-protocol/teyes-projection/vital-app/190000000_com.syu.carlink.apk`, SHA-256 `65c970a06013ec5515b4361116c16f0759b7f32bb8ac9e5669d3b11c2a94570e`. |
| Installed MS 25.1107 (2125110709) source | `/Users/malonso/Library/CrownAndroid/headunit/ms-installed-src/sources`; `w0/g`, `module/sound/AudioDevice`, `s0/i`, vehicle driver `i0/fh`. |
| Installed Bluetooth 1.0 (2119010940) source | `/Users/malonso/Library/CrownAndroid/headunit/bt-installed-src/sources`. |
| Radio and EQ sources | `/tmp/crown-radio-src/sources` (`FmNative`, `FmService`, `App_Radio`); `/tmp/crown-eq-src/sources` (`FinalSound`, `SoundFragmentAKM`). |
| Native receiver boot | `teyes-projection/vendor-files/etc/init/hw/lsec.carplay.rc` and `cps.sh`; the service is disabled/oneshot, so Crown supervises it. |

Some factory GAL source embeds certificate/key blobs. Do not dump them into tool
output.

## Corrections and distinctions

- **Wi-Fi country.** Older notes said to preserve the head unit's own Wi-Fi
  country. That requirement is replaced by the Launcher settings Wi-Fi region
  (default United States). Note that Crown does not restore the previous country
  code afterwards (next work item 4).
- **Hotspot band.** Older notes cite the CC3L hotspot probe as proof the hotspot
  works. That run used 2.4 GHz channel 1 under the earlier band policy; the
  always-5 GHz path has no car result yet.
- **Location.** Older notes said wireless projection needs location permission.
  Only the removed local-only hotspot needed it; current wireless projection does
  not ask.
- **Viewport and frame rate.** The 10 October flow in `docs/history/bt-to-carplay.md`
  sends 25 fps, and the 7 October handover and first receiver tests use a
  1280×544 viewport. Current CarPlay values are 1280×632 at 60 fps by default
  (30 fps selectable).
- **Car build.** Older notes install `Crown-platform-debug.apk` on the car. The car
  build is now `Crown-platform-release.apk`; the debug build goes on only for
  probe sessions.
- **Test counts.** The log entries cite 202 to 434 tests at different dates; the
  current suite is 452.
- Ambient temperature is read from system module 0 field 40; statements that no
  ambient callback exists are stale.
- FYT still supplies the CAN driver, amplifier/DSP processing, HFP/A2DP/AVRCP
  transport and projection engines. Missing Crown controls do not mean those
  backends were removed.
- Crown's Fahrenheit setpoint labels follow the discrete 66–95 scale on purpose;
  ambient uses normal conversion.
- Phone capability `-2` means the factory reports communication interruption, not
  proof of weak Wi-Fi. `-1` is unsupported iOS; `0` asks to check phone Bluetooth.
- Native `105` is an action envelope; unknown events stay unknown.
- Navigation prompt-level control (module 4 command 11) is accepted by the service,
  but no consumer was found in the installed mixer. Do not claim it changes volume.
- Recovered factory source establishes a code path, not that this CC3L exposes
  every feature; many BT/DSP features are reseller, phone or hardware gated.

## Definition of done

Close each issue with implemented behavior, tests, capability and ownership guards,
and its evidence. Keep untested hardware effects explicitly open, prepare a
correctly signed release APK, then use the car and phones to establish the rest.
Update this file as work lands so completed fixes and open evidence stay distinct.
