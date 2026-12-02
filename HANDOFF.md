# Toyota Launcher handoff

Repository: `/Users/malonso/Code/toyota-launcher`, branch `main`, at commit
`e3d3561` (Split MainActivity into page classes with typed actions). It sits on top
of `be86762` (one shared FYT Toolkit connection) and `b60d544` (CarPlay video
recovery and the release build). Preserve any uncommitted work you find; never
reset, clean or discard untracked files.

Terms used below:

- **Crown** is the launcher app (package `dev.crown.headunit`, label Toyota Launcher).
- **CC3L** is the TEYES CC3L head unit in the car: FYT platform 6316, UIS8581A,
  Android 10 (API 29), 1280×720 panel.
- **FYT Toolkit** is the factory `com.syu.ms` Binder service that carries CAN,
  radio, Bluetooth, audio and amplifier commands. Its "modules" are numbered
  channels (module 0 system, 1 radio, 2 Bluetooth phone, 4 audio, 7 CAN). Inside a
  module, numbered codes report values and numbered commands write them.
- **Native receiver** is the factory `CarplayServer` binary. Crown drives it with
  numbered Binder commands (for example `200` start, `201` stop, `202` touch,
  `210` video on/off, `218` viewport, `225` hotspot credentials) and reads its
  numbered notifications (for example `100` connection state, `109` wireless
  request, `113` Now Playing).
- **GAL** is the Android Auto protocol engine inside the factory CarLink app; Crown
  loads it through JNI instead of reimplementing Android Auto.
- **Coordinator** is `ProjectionCoordinator`, the state machine that owns every
  phone connection attempt. Each attempt gets a number, so late events from an
  older attempt are ignored.
- **Projection worker** is the single thread in `ProjectionService` that runs the
  coordinator and session bookkeeping.
- **Lane** means a single background thread that runs one kind of work in order,
  for example all reads and commands for one Toolkit module.
- **Platform-signed** means signed with the CC3L's platform certificate (the public
  AOSP Android 10 test key). That signature grants the privileged Wi-Fi
  permissions the projection hotspot needs.
- **Probes** are the debug-only test activities and `FytProbeService` under
  `android/app/src/debug`, driven by scripts such as `capture-canbox.py`.

The 11–13 October 2026 session log is kept verbatim in
[docs/history/handoff-log-2026-10.md](docs/history/handoff-log-2026-10.md). Older
handovers are in `docs/history/`.

## Objective

Crown replaces the factory launcher on the CC3L in a JZS171 Toyota Crown. It keeps
an OEM-style climate strip on screen at all times and runs wired and wireless
CarPlay and Android Auto inside its own window, using the installed factory
projection engines. Radio, Bluetooth music and phone, audio/DSP settings and
climate popups are Crown pages that talk to the FYT Toolkit. The current focus is
CarPlay reliability and audio on the real car; other feature work is parked.

## Current state

- **CarPlay on the car.** Wired CarPlay has worked since early October. Wireless
  CarPlay connected on 10 October, and again through the coordinator after the
  11 October Bluetooth identity fix. That is the last build recorded as installed
  on the car (APK SHA-256 beginning `634f0c86`).
- **Open CarPlay symptoms reported by the user:** music cuts out while video stays
  connected, music jumps from quiet to louder mid-song while the displayed volume
  stays the same, songs skip, and the Now Playing title, artist and album are
  blank. Crown now holds music audio focus for the whole session and maps playback
  status to the mixer correctly; nobody has listened to either fix on the car.
- **Changes since the last car install, none yet run with a phone on the car:**
  - Wireless projection always uses 5 GHz, and the Launcher settings Wi-Fi region
    is the head unit's Wi-Fi country.
  - The CarPlay decoder runs in MediaCodec callback mode and rebuilds itself after
    a failure. Touches go out on their own thread.
  - Launcher settings offers 60 or 30 fps for CarPlay.
  - The whole app shares one FYT Toolkit connection, and the launcher and climate
    popup share one vehicle data source.
  - `MainActivity` is split into page classes.
  - The climate popup, contact sync, stock volume bar and USB permission receiver
    have fixes, listed in the tables below.
- **Android Auto.** Wired and wireless paths run on the installed CarLink GAL
  engine and pass emulator and captured-JNI checks. No Android phone has connected
  on the car yet.
- **DSP work is paused** at the user's request (12 October). The user excluded
  importing the factory radio presets.
- **Install state.** No build after `634f0c86` is recorded as installed on the car.
  Every build installed so far was the debuggable debug build; the next install
  switches the car to the platform-signed release build ([Deployment](#deployment)).

## User requirements to preserve

- All four transports must work: wired and wireless CarPlay, wired and wireless
  Android Auto.
- Crown may run on other FYT/TEYES units. Turn features on from the hardware and
  firmware capabilities the unit reports, without assuming the CC3L.
- Keep the factory projection engines, the permanent climate strip and the
  existing audio routing. CarPlay video is 1280×632 above an 88px climate strip;
  Android Auto uses a 1280×720 frame with 88px of vertical margin in total.
- **Wi-Fi region** (Launcher settings, default United States) is the head unit's
  Wi-Fi country for all Wi-Fi. Projection reads that country and never changes it.
- **Wireless projection always uses 5 GHz**, on a channel that needs no radar
  detection (DFS) in the current country. It never falls back to 2.4 GHz.
- **CarPlay frame rate** is 60 fps (default) or 30 fps, chosen in Launcher settings.
- **Wireless projection asks for no location permission.** Only the optional
  Android Auto GPS feed asks for location.
- **The release build uses no R8 shrinking or obfuscation.**
- The rotary volume knob on the dash already works; do not add a second volume
  handler. The installation hides some bezel buttons.
- Screen off turns the panel off while audio and the phone session keep running.
  Ignition sleep and wake restore the remembered Bluetooth or projection choice.
- CarPlay navigation prompts must be audible over FM, with FM lowered during the
  prompt. Navigation, Siri and call audio must never switch away from the chosen
  music source. Never start music playback on your own during recovery.
- If a compatible native session is already running, take it over. Use the head
  unit's driver-side setting (CAN module 7, value 1003) instead of assuming
  right-hand drive. Reconnect as fast as the protocol and the factory's 10-second
  cooldown allow.
- Keep the CarPlay native receiver running and ready while Bluetooth is selected.
  While projection is the preferred source, retry recoverable phone failures
  forever, with a time limit on each attempt and clean hand-off of resources.
- Choosing Bluetooth explicitly stops projection until the preference changes. A
  wired phone wins over a wireless phone that is still being discovered, but never
  interrupts a connected wireless session. During a call, Crown blocks source and
  phone changes that would drop it.
- The native "return to interface" action goes straight to Home. Home's phone tile
  opens a Now Playing page with Home and Open Projection buttons; going Home leaves
  the session running.
- The agreed deployment uses privileged SoftAP and tethering through platform
  signing. Never fall back to a local-only hotspot or rely on a live ADB connection.
- Vehicle amplifier volume uses bytes 0–127 with the direction inverted and the
  quiet end stopping at 40, as the user chose. Notes about a 0–63 range are old.
- Page titles follow the Launcher settings title language (Japanese by default).
  The user accepts partial Japanese coverage.

## Already implemented: do not redo as missing work

Paths are under `android/app/src/main/java/dev/crown/headunit/` unless they start
with `android/` or `scripts/`.

### Projection (not yet run with a phone on the car)

| Area | What the code does | Code |
| --- | --- | --- |
| Wi-Fi country | `ProjectionSettings.applyWifiCountry` sets the chosen region through the hidden `WifiManager.setCountryCode`. Android 10 forgets the country on reboot, so `ProjectionService.onCreate` applies it when the service starts at boot, and `setWifiRegion` applies it whenever the user changes it. The log line is `wifi-country applied=… chosen=…`. | `projection/ProjectionSettings.kt`, `ProjectionService.onCreate` |
| Hotspot channel | `WirelessHotspot.radio()` reads the current country with `getCountryCode`, looks it up with `WifiRegions.forCountry`, and picks a channel with `HotspotPolicy.radio`. If Android reports no country, the attempt fails. Channels without radar detection are 36–48 everywhere, plus 149–165 in US, CA, MX, CN, HK, SG, AU and NZ, and 149–161 in KR. A country outside the 19 listed regions gets 36–48. Crown keeps the factory's preferred channel (`syu.wifi.apChannel`) when it is allowed, and otherwise uses the region's first channel. The log line is `radio-selection country=… configuredBand=… configuredChannel=…`. | `projection/WirelessHotspot.kt`, `HotspotPolicy.kt`, `ProjectionSettings.kt` |
| Always 5 GHz | The band is fixed at `BAND_5GHZ`. Android 10's `is5GHzBandSupported()` returns false whenever ordinary Wi-Fi is off, which is Crown's normal state between attempts, so Crown ignores it and also ignores `persist.lsec.carlink.apband`. If the hotspot cannot start on 5 GHz, the attempt fails. | `HotspotPolicy.kt` |
| CarPlay decoder | The decoder runs in MediaCodec callback mode on the `CrownProjectionRender` thread at display priority, and shows each frame as soon as the decoder finishes it. A second thread, `CrownProjectionVideo`, reads packets and creates and stops decoders. The decoder's operating-rate hint follows the frame-rate setting. Every 10 s a `Video stats` line logs the slowest packet read (`readMaxMs`), the number of slow reads, waits for decoder input, the frames queued but not yet shown (`pending`, peak `pendingMax`), decoder starts and stops, and failures. | `projection/ProjectionVideoReceiver.kt` |
| Recreated surfaces | When the view recreates its surface, Android 10 hands back the same `Surface` object. The view therefore reports `replaced=true`, the receiver increases a surface generation number, and on the next packet it stops any decoder made for an older surface or generation. `setSurface` waits up to 200 ms for a frame already in progress. | `ProjectionVideoReceiver.setSurface`, `ui/ProjectionHostView.kt` |
| Decoder recovery | After a decoder error, an input stall (25 waits of 10 ms for a free input buffer) or a surface race, Crown stops the decoder, starts a new one on the next packet and sends `210 [3]` so the receiver resumes video. The session fails only after 3 decoder failures within 10 s. When the video socket drops, `CarplayVideoRecovery` waits a short time for that same attempt to reconnect it before failing. | `ProjectionVideoReceiver.decoderFailed`, `CarplayVideoRecovery.kt` |
| Surface on each attempt | Teardown detaches the video surface and each new attempt hands it back, so a reconnect on the same page shows video again. After `attach`, the worker applies the final surface choice again. | `ProjectionService.attach`, `deliverReceiver`, `ProjectionSurfaces.kt` |
| Touch thread | A thread at display priority sends `202` directly, skipping the coordinator and the receiver's command queue. It sends only while the attempt is current and the phone is connected. When a drag is still waiting behind another drag, the newer one replaces it. A failed touch is logged and the session continues. | `projection/ProjectionTouchLane.kt` |
| Frame-rate setting | The setting is stored in the `projection-settings` preferences. Before an attempt, `ReceiverPreparation.plan` decides what an idle receiver (native state 0) needs. A new frame rate reruns the full idle setup (`201`, `220`, a 100 ms pause, `215`, `218` with viewport and rate, best-effort `213`, `214`, `219`, `223`), followed by `226` and `210`. A changed driver side alone sends only `214`. A receiver that is already set up rejects `218` on its own, which is why the full setup reruns. The log line is `receiver reconfigured frameRate=…`. | `projection/ReceiverPreparation.kt`, `ProjectionService.configureIdle` |
| Service structure | Several jobs moved out of `ProjectionService` (now 940 lines). `ProjectionFocus` holds the audio focus requests. `ProjectionNowPlayingBridge` updates Now Playing observers and sends FYT system command 23/10 for the factory widgets. `ProjectionSurfaces` tracks the page surface and whether the screen is on. `TeardownJoin` stops Android Auto and the native receiver first and the hotspot last. Worker tasks run through `dispatch` and `schedule`, which log any exception. FYT projection controls (keys, screen on/off, ignition, mixer feedback) arrive on the projection worker. | `projection/` files of those names |
| Hotspot ready once | The hotspot reports ready once. Repeated access-point or tethering broadcasts no longer resend `225` or restart the 800 ms delay before start. | `WirelessHotspot.kt` |
| Recoverable failures | A rejected steering-wheel key command is logged and the session continues. Android Auto touch, key, metadata, night-mode and device-list calls go through `postBestEffort`, which logs `Android Auto action failed` and continues. Wireless Android Auto turns video off with the screen, as CarPlay does. | `ProjectionService`, `projection/AndroidAutoSession.kt` |
| No location for wireless | Only the Android Auto GPS feed asks for location (request code 44). | `ui/MediaPages.kt` |

### Shared FYT Toolkit and vehicle data

| Area | What the code does | Code |
| --- | --- | --- |
| One connection | `FytToolkit.get(context)` is the single connection to `com.syu.ms` for the whole app. It binds once, watches for the service dying once, keeps connection state on one thread, and gives each module its own lane, so a slow CAN read cannot hold up a DSP command. `AndroidToolkit.kt` holds the Binder calls. | `toolkit/FytToolkit.kt`, `toolkit/AndroidToolkit.kt` |
| Subscriptions and cache | Crown counts users per module and code. It registers a code with the service when the first user asks for it and unregisters it when the last user leaves. It keeps the last value of each code and hands it straight to a new user. Two codes report one-off events and are never read, kept or replayed: module 0 code 133 (a hardware key press) and module 4 code 25 (the stock volume popup is about to show). Commands are never resent after a reconnect. | `FytToolkit.EVENTS` |
| Reconnect | After losing the service, Crown rebinds after 1 s, then 2 s, then every 5 s (`BACKOFF_MILLIS`). When no user remains, it unbinds and resets the delay. A factory service restart therefore resets every subsystem together. | `FytToolkit` |
| Module wrapper | `FytModule` is a thin wrapper that one user holds for one module: `start`, `send` (with an optional key release 100 ms later and an `allowed` check run just before writing), `refresh`, `afterQueued` and `close`. | `media/FytModule.kt` |
| Vehicle data | `VehicleRepository.get(context)` is the single climate and amplifier feed: CAN module 7, plus outside temperature from module 0 code 40. `MainActivity` and `ClimateOsdService` share it, so the CAN query runs once per connection. Its link state is `DOWN`, `LINKED` or `SETTLED`, and only a real disconnect reports `DOWN`. | `data/VehicleRepository.kt` |
| Climate popup | The popup starts reacting once the first batch of climate values has arrived, and resets only when the Toolkit connection drops. A fan or mode command that times out leaves the popup working. | `model/ClimatePopupGate.kt` |

### Launcher UI

| Area | What the code does | Code |
| --- | --- | --- |
| Router | `MainActivity` (197 lines) keeps the navigation path, the stack of open action screens and the vehicle connection, and builds each page from its `PageSpec`. | `MainActivity.kt` |
| Pages | Each page is a `CrownPage` subclass with `build`, `attach`, `close` and `refresh`: Home, Apps, Climate, Settings, Launcher settings, Diagnostics, Vehicle settings and Projection. `MediaPages` and `HeadunitPages` each draw several pages, and `ActionPage` draws action screens. `PageHost` lists what a page may ask of the activity. | `ui/CrownPage.kt`, `ui/*Page.kt`, `ui/*Pages.kt` |
| Page specs | `PageSpec` holds each page's English and Japanese titles, whether it shows a header, climate strip and tabs, and which pages it links to. The navigation tests read it. | `navigation/LauncherNavigation.kt`, `NavigationPathTest.kt` |
| Typed tasks | An action screen (a full-page picker or confirmation) carries a typed `Task` that saves its own arguments, so it survives the activity being recreated. Each feature handles its own tasks: `RadioTasks`, `PhoneTasks`, `DspTasks`, `LauncherTasks`. `TaskCodecTest` checks that every task's arguments save and load back unchanged. | `ui/Tasks.kt`, `ui/*Tasks.kt` |
| Settings rows | `SettingsList` builds every settings row and records how to redraw it. Launcher settings and Diagnostics redraw their rows in place after a tap. | `ui/SettingsList.kt` |
| Action-screen text | Long detail text wraps onto several lines and ends with an ellipsis if it still does not fit. | `ui/ActionScreen.kt` |
| Diagnostics | The page shows the installed `versionName`, which includes the git hash. The switch to a demo vehicle appears only when `EmulatorPreview.enabled` is true, which happens only in the debug build on an emulator; the release copy of `EmulatorPreview` is the constant `false`. | `ui/DiagnosticsPage.kt`, `android/app/src/release/.../EmulatorPreview.kt` |

### Other fixes in the same round

| Area | What the code does | Code |
| --- | --- | --- |
| Stock volume bar | When code 25 says the stock volume bar is about to show, Crown hides it at once, then every 16 ms up to 144 ms, then at 250 and 400 ms, for as long as the stock bar is still reported. The factory hide call does nothing until the bar is on screen, so one stock frame can still flash on each volume step. | `headunit/StockVolumeDismissal.kt` |
| Contact sync | The sync keeps going while entries arrive: it gives up 60 s after the start or the latest entry, and at most 10 minutes after the start. | `media/MediaRepository.extendSync` |
| Caller names | Crown caches the looked-up caller name and reuses it while the call numbers and contact list stay the same. | `media/MediaRepository.kt` (`CallerNames`) |
| USB permission receiver | The receiver for `dev.crown.headunit.USB_IDENTITY` (the USB permission answer) is private on API 33 and newer. Below API 33 it only accepts senders holding the signature permission `dev.crown.headunit.permission.INTERNAL`, which only Crown has. | `media/MediaRepository.kt`, `AndroidManifest.xml` |
| Probe safety | `FytProbeService` range-checks every array it writes to module 7, including an explicit key-release array. | `android/app/src/debug/.../FytProbeService.kt` |

### Established projection and launcher behavior

| Area | What the code does |
| --- | --- |
| Connection ownership | The coordinator handles typed events, states and effects one at a time on the worker. It numbers attempts, cleans up resources left by older attempts, gives each protocol step one deadline and tears down in a fixed order. |
| Receiver supervision | If the receiver's Binder is missing, Crown toggles the factory property `sys.fyt.carplay` from `0` to `1` 20 ms apart and checks again after 800 ms, forever. It reacts to the receiver dying, counts receiver restarts separately from phone attempts, and does not poll a healthy receiver. |
| CarPlay handshake | Crown registers its listener and sends the Bluetooth identity (`226`). For wireless, it answers `109` and hotspot requests, sends the real network details (`225`), waits 800 ms and sends `200 [1]`. For wired, it sends `200 [0]` after checking the receiver is idle with `227 [0]`. It resends `226` 900 ms after the receiver becomes idle and on every new wireless attempt, and waits 600 ms after Bluetooth changes settle. |
| Branding and takeover | On a fresh idle setup Crown sends `213` with a Home label and a 180×180 icon when the receiver accepts it. If the receiver is already in a live state (1–4), Crown takes it over without starting it again. |
| Privileged hotspot | Crown reuses saved hotspot credentials, turns ordinary Wi-Fi off first, waits for the access point, tethering and network interface to be ready, and records that it owns the access point and how to restore Wi-Fi afterwards. |
| Android Auto | USB permission and accessory re-enumeration are event-driven. Wireless discovery is verified, the phone connects over TCP on the hotspot subnet, and the start message is resent for up to 8 s. Device switching, pairing checks, navigation focus, Bluetooth hands-free priority, the GPS feed and the reported head-unit identity are checked through JNI and on the emulator. `AutoVideoDecoder` still pulls buffers with `dequeueInputBuffer` and `dequeueOutputBuffer` instead of callbacks. |
| Projection Bluetooth | The CC3L has the external FYT Bluetooth module (type 8). Type 0 units use the factory RFCOMM bridge. |
| Projection audio | CarPlay holds music focus while connected and selected; navigation, guidance and call audio each have their own focus. Only native media states 0 and 1 drive mixer route `157`; playback flags 2048 and 2049 only report status. The route is released 3 s after music stops, as the factory does. FM stays selected during navigation prompts. A 20-second mixer refresh was tried, removed, and must not come back. |
| Now Playing data | Crown merges partial `113` metadata. Once the phone reports Now Playing is ready, metadata decides the playback status. Unknown `105` and `106` events are logged as numbers only. |
| Startup ownership | A failed or unclear receiver query never triggers cleanup. An access point Crown recorded as its own survives a missing Binder. |
| Drive logs | Logs rotate in `/sdcard/Android/data/dev.crown.headunit/files/projection-logs` (4 files of 2 MiB). Diagnostics → Save log snapshot copies them to `snapshots/<timestamp>/`. Logs contain no credentials, phone identifiers or song text. |
| Panel off | Screen off from the menu sends FYT panel-off `16 [1]` and keeps the page and audio running. |
| Radio | Crown calls the factory `FmNative` class through the stock app's class loader, keeps its own presets, reads RDS and stereo, runs autostore, and retries a failed tuner a limited number of times before offering Retry. |
| Bluetooth phone | Crown handles several calls at once, caller names, favorites and speed dial per phone, a contact-sync policy, Bluetooth power, and opening the factory Bluetooth app. |
| Climate | Crown supports the IS300 profiles 3080631 and 3146167 and the Alphard direct airflow profiles, steps fan and airflow changes based on feedback from the car, and replaces the stock climate popup through command 1009. |
| DSP (paused) | EQ frequency and Q editing and saved slots for chips 11–18 depend on reported capability. C7604 has filters, bass, delay and stereo; DU561 and C7738 have filters, bass, widening and subwoofer cutoffs; C7738 also has surround and timing. |
| Release build | The car build is platform-signed and non-debuggable, and it has no probes and no R8. `versionName` is `0.1.0-<git short hash>` and `versionCode` is 1. The Gradle task `:app:syncSharedRes` copies the shared icons and fonts, so a clean clone builds with Gradle alone. |

Coordinator deadlines: hotspot setup 15 s; negotiation 60 s without progress;
120 s per attempt at most; accessory re-enumeration 10 s; teardown 10 s; CarPlay
start cooldown 10 s; recovery window for an established wireless CarPlay session
30 s.

## Next work, in priority order

1. **Car acceptance of CarPlay on the current build, with logs.** Install the
   release build ([Deployment](#deployment)), connect the iPhone wired and
   wireless, then pull the drive logs. What to read in them:
   - 5 GHz: `wifi-country applied=US chosen=US` when the service starts, and
     `radio-selection country=US configuredBand=1 configuredChannel=…` on each
     wireless attempt (US stands for whichever region is chosen).
   - `Video stats` lines on the car's hardware decoder: `readMaxMs` and
     `slowReads` show packets arriving late from the receiver, and
     `pending`/`pendingMax` show frames the decoder is holding. Compare 60 and
     30 fps. After changing the rate while idle, look for
     `receiver reconfigured frameRate=`. Note any `Video decoder failure n/3`.
   - Whether video comes back after a reconnect and after leaving and returning to
     the CarPlay page, and how touch and drag feel.
   - Audio skipping, cut-outs and volume jumps. If a jump happens, line up the
     native media states, focus events, route `157`, mixer callback 111 and the
     Android music volume in the logs. Do not bring back the periodic mixer
     refresh, remove route `157`, or force music volume to maximum.
   - Now Playing text. Capture `113` readiness (kind 2) and metadata (kind 1), and
     find out whether the packets never arrive, arrive empty, are rejected by the
     connection check, or reach a page that is no longer listening. Background:
     `android/docs/carplay-metadata-investigation-results.json`.
2. **Volume-bar flicker.** On the car, turn the knob one step at a time and in
   fast runs, and note whether the stock bar still flashes. `StockVolumeDismissal`
   cannot hide the bar before it is on screen.
3. **Android Auto decoder and touch path.** Move `AutoVideoDecoder` to MediaCodec
   callback mode as CarPlay did, and give Android Auto touches their own thread.
   Today they go through the projection worker (`ProjectionService.androidAutoTouch`)
   and then `postBestEffort`. Then connect an Android phone on the car: video,
   touch, audio, microphone, calls, GPS feed, switching phones and Bluetooth
   hands-free reconnect.
4. **Finish splitting `ProjectionService`.** Move the native receiver handling
   (Binder connection, supervision, idle setup, command queue) into its own host
   class, the way `ProjectionFocus`, `ProjectionSurfaces` and `TeardownJoin` were
   moved.
5. **Batch `HeadunitRepository` notifications.** Each module callback calls
   `notifyChanged()`, which runs every observer, so a burst of DSP or display
   values redraws the page once per code.
6. **Optional: Japanese titles for action screens.** Page headers follow the title
   language; action-screen titles are English only.
7. **Debug probe cleanup.** `HeadunitProbeActivity` has no script under `scripts/`
   to drive it. `android/auto-bridge/src/main/java/dev/crown/auto/ProbeTransport.java`
   ships in the release APK although only the debug Android Auto probe uses it.
   The emulator preview code (`media/EmulatorMedia.kt`, `MockVehicleSource` in
   `data/VehicleSource.kt`, `ui/ProjectionPreviewView.kt`) is still in the main
   source set.
8. **Parked backlog** (only when the user moves it up):
   - Touch latency: each `202` waits for the receiver's Binder reply. Nobody knows
     whether the receiver accepts one-way calls, and the factory CarLink source is
     no longer on this machine.
   - Radio tuner power: `media/StockRadioEngine.kt` does not repeat the factory's
     power-up and power-down steps. Find out which process owns tuner power before
     adding writes.
   - Car checks of panel off and wake, several calls at once, Bluetooth music and
     contacts, hiding the volume popup, and airflow changes.
   - Support for other FYT units: radio backends, DSP profiles, screen layout and
     the exact maximum volume.
   - Bluetooth SMS, ringtone choice and contact photos.
   - DSP, following the checklist below.

DSP resume checklist:

1. Finish the C7738 timing check on the emulator:
   `python3 scripts/verify-dsp-effects.py --serial emulator-5554 --timing-only --install`.
   The last run stopped at the script's own check of the confirmation text
   `current on/off state is kept`; it did not show a bug in Crown. Partial
   results are in `android/docs/dsp-timing-c7738-paused-results.json`.
2. Profile 13 still lacks speaker gains, surround mode and sound-field position.
3. Older chips 6, 7 and 10 need their own EQ parsing and command checks. DU561NEW
   profiles 17 and 18 refuse frequency edits on purpose, because the traced
   register path does not apply them.
4. On the car, nobody has checked the hardware coefficients, how the effects
   sound, whether slots persist, what reset changes, or behavior across power and
   wake.

Files to start from: `headunit/DspEffects.kt`, `DspEq.kt`, `DspSubwoofer.kt`,
`HeadunitState.kt`, `HeadunitRepository.kt`, `ui/HeadunitPages.kt`,
`ui/DspTasks.kt`, and the debug `DspEffectsProbeActivity.kt` and
`DspEqProbeActivity.kt`.

## Verification baseline

Current tree, on the development Mac:

- **482 JVM unit tests, 0 failures.** To count them after a test run, run
  `grep -h -o 'tests="[0-9]*"' android/app/build/test-results/testDebugUnitTest/*.xml`
  and add up the numbers.
- Debug lint passes, and the debug and release builds assemble.
- Emulator (Crown720 AVD, 1280×720):
  - Screenshots and accessibility trees of every page, in English and Japanese,
    were the same before and after the `MainActivity` split, apart from the clock.
  - A test H.264 stream went through the callback-mode decoder at 1280×632 and
    shut down cleanly. Detaching and reattaching the surface mid-stream started a
    new decoder and the session stayed up.
  - The emulator's software decoder sometimes held 2–7 frames while the stream
    paused; the car's hardware decoder may behave differently.
- **No phone has connected on the car with these changes.**

Earlier reports that still apply, each naming the APK it tested:

- `android/docs/projection-coordinator-emulator-results.json`: nine connection
  phases, Retry, climate interaction, Now Playing and Home, real Parcel framing,
  branding `213` and wired `227`.
- `android/docs/video-recovery-emulator-results.json`: recovery from a simulated
  socket loss and the emulator's GAL and MediaCodec path
  (`scripts/verify-video-recovery.py`); no phone.
- `android/docs/android-auto-coordinator-regression.json`: GAL startup through JNI,
  discovery, Wi-Fi endpoint and the native TCP exchange; `phoneConnected=false`.
- `android/docs/carplay-audio-state-emulator-results.json` and
  `carplay-metadata-live-ui-emulator-results.json`: mixer commands and metadata
  handling with real Binder messages.
- `android/docs/projection-hotspot-cc3l-results.json`: on the CC3L, the privileged
  access point, tethering and network interface came up and Wi-Fi was restored. It
  was recorded on 11 October under the earlier band rule on **2.4 GHz channel 1**,
  with no phone, so it says nothing about 5 GHz.

Still to check in the car: each transport through cold boot, remembered automatic
connection, unplug and reconnect, switching between Bluetooth and projection,
moving between Home or Now Playing and video, and screen off and wake; starting
with Wi-Fi on and off; FM with navigation, Siri and calls; calls during
negotiation; the receiver dying and the app being recreated; radio cold start and
wake; cleanup after FYT force-stops Crown; and ignition sleep and wake.

## Deployment

Run from the repository root. JDK 17 is recommended because the build targets
Java 17; JDK 21 also works on the development Mac. An example `JAVA_HOME` is
`~/Library/CrownAndroid/tooling/jdk-17.0.20.1+1/Contents/Home`, which is also the
signing script's default. `scripts/build-android.sh` runs the same Gradle tasks.

```sh
python3 scripts/build-vector-assets.py
env JAVA_HOME=PATH_TO_JDK_17 \
  android/gradlew -p android :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug
```

The car runs `Crown-platform-release.apk`. The CC3L's framework certificate is the
public AOSP Android 10 test platform certificate; the signing script pulls the
device's framework certificate and compares it before signing. `HEADUNIT` below is
the head unit's ADB serial. The last recorded address was `172.20.10.11:5555`, and
several scripts default to `192.168.1.134:5555`.

```sh
python3 scripts/sign-cc3l-apk.py --serial HEADUNIT
python3 scripts/setup-launcher.py --serial HEADUNIT --verify-projection \
  --apk android/app/build/outputs/apk/platform-release/Crown-platform-release.apk
```

`sign-cc3l-apk.py` signs the release build by default (`--variant release`),
turning `app-release-unsigned.apk` into
`outputs/apk/platform-release/Crown-platform-release.apk`. With `--apk`,
`setup-launcher.py` runs `adb install --no-streaming -r`, compiles Crown ahead of
time with `cmd package compile -m speed -f dev.crown.headunit` (skip with
`--no-compile`), force-stops Crown so it restarts on the compiled code, and then
runs the read-only projection check.

Probe scripts (`capture-canbox.py`, `probe-airflow.py`, `probe-projection.py` and
the others that start debug activities) need the debug build. Install it, run the
probes, then put the release build back:

```sh
python3 scripts/sign-cc3l-apk.py --serial HEADUNIT --variant debug
adb -s HEADUNIT install --no-streaming -r android/app/build/outputs/apk/platform-debug/Crown-platform-debug.apk
# run the probe scripts, then reinstall Crown-platform-release.apk with setup-launcher.py as above
```

Both builds share the package name, the certificate and `versionCode` 1, so
`install -r` in either direction keeps app data. To sign without the car, add
`--framework-apk PATH_TO_CAPTURED_FRAMEWORK_APK --key-directory PATH_TO_CACHED_PLATFORM_KEY_DIRECTORY`.

- Never install the ordinary debug-signed APK or the unsigned release APK over the
  platform-signed install, and never uninstall to get around a signature mismatch.
- Signing keys stay outside the repository (`.gitignore` excludes `*.pk8`, `*.jks`,
  `*.p12` and `*.keystore`). Never paste them into logs.
- `setup-launcher.py` without `--verify-projection` changes Home, permissions and
  package state, so read it before running. `--restore-stock` brings back the
  factory launcher and Car Link.
- The factory `com.syu.carlink` app stays disabled, and FYT command `166 [0]` turns
  off its automatic connection. Keep its package and native libraries installed,
  and never run both video front ends at once.

Pull drive logs after a car test:
`adb -s HEADUNIT pull /sdcard/Android/data/dev.crown.headunit/files/projection-logs`.

Emulator checks (run one after another; they share one emulator):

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
  projection message sequences, privileged deployment, Wi-Fi country and channel
  rules, logs, deadlines and evidence.
- [android/docs/android-auto.md](android/docs/android-auto.md): how Crown uses the
  Android Auto engine and what has been tested.
- [android/docs/projection-firmware-status.md](android/docs/projection-firmware-status.md):
  firmware status properties and how far they can be trusted.
- [android/README.md](android/README.md): screens, vehicle integration, settings,
  emulator scenarios and the list of pages.
- [android/docs/lz-airflow.md](android/docs/lz-airflow.md),
  [android/docs/raw-airflow-route.md](android/docs/raw-airflow-route.md) and
  [android/docs/toyo-is300-command-reference.md](android/docs/toyo-is300-command-reference.md):
  climate and CAN command evidence.
- `android/docs/*.json`: emulator, JNI and source-trace reports.

Historical references, which lose to the current code where they disagree:
[android/docs/projection-integration.md](android/docs/projection-integration.md)
(first receiver integration and 10 October wireless findings),
[docs/history/bt-to-carplay.md](docs/history/bt-to-carplay.md) (the 10 October
polling flow), [docs/history/teyes-cc3l-handoff.md](docs/history/teyes-cc3l-handoff.md)
(the 7 October handover, which left out radio and Crown's own music pages) and
[docs/history/handoff-log-2026-10.md](docs/history/handoff-log-2026-10.md) (the
11–13 October log, with factory source locations for each change).

Where to start reading code (under `android/app/src/main/java/dev/crown/headunit/`):
projection in `projection/`, starting with `ProjectionService.kt`,
`ProjectionCoordinator.kt`, `ProjectionVideoReceiver.kt`, `WirelessHotspot.kt` and
`AndroidAutoSession.kt`; the Toolkit connection in `toolkit/` and
`media/FytModule.kt`; radio, Bluetooth music and phone in
`media/MediaRepository.kt`; DSP and volume in `headunit/`; climate in
`data/VehicleRepository.kt`, `model/` and `ClimateOsdService.kt`; the UI in
`MainActivity.kt`, `navigation/` and `ui/`. Probes are in
`android/app/src/debug/java/dev/crown/headunit/`.

Saved factory files (the `/tmp` copies may be gone; extract them again from the
known APK and confirm which version it is before citing):

| Target | Location and useful classes |
| --- | --- |
| Installed CarLink 2.25.1023.1625 (2125102316) | `/tmp/crown-carlink-installed.apk`, `/tmp/crown-carlink-full/sources`, `/tmp/crown-oem-events/sources`; `f/c`, `f/e`, `c/m`, `com/syu/carlink/CarLinkService`; Android Auto `d/t`, `d/b0`, `d/j0`. |
| Kept CarLink APK | `/Users/malonso/Documents/Codex/2026-10-06/w/work/lz-protocol/teyes-projection/vital-app/190000000_com.syu.carlink.apk`, SHA-256 `65c970a06013ec5515b4361116c16f0759b7f32bb8ac9e5669d3b11c2a94570e`. |
| Installed MS 25.1107 (2125110709) source | `/Users/malonso/Library/CrownAndroid/headunit/ms-installed-src/sources`; `w0/g`, `module/sound/AudioDevice`, `s0/i`, vehicle driver `i0/fh`. |
| Installed Bluetooth 1.0 (2119010940) source | `/Users/malonso/Library/CrownAndroid/headunit/bt-installed-src/sources`. |
| Radio and EQ sources | `/tmp/crown-radio-src/sources` (`FmNative`, `FmService`, `App_Radio`); `/tmp/crown-eq-src/sources` (`FinalSound`, `SoundFragmentAKM`). |
| Native receiver startup | `teyes-projection/vendor-files/etc/init/hw/lsec.carplay.rc` and `cps.sh`. The service is disabled and runs once, which is why Crown restarts it. |

Some factory GAL source files contain certificate and key data. Do not print them
in tool output.

## Corrections and distinctions

- **Wi-Fi country.** Older notes said Crown sets the region when it creates the
  projection hotspot, leaves the country changed afterwards, and asked whether to
  restore it. The region is now the head unit's Wi-Fi country for all Wi-Fi,
  applied at service start and on every change, and the user decided projection
  never switches the country. Notes saying to keep the head unit's own country are
  also out of date.
- **Hotspot band.** The CC3L hotspot probe ran on 2.4 GHz channel 1 under the
  earlier band rule. The always-5 GHz path has no car result yet.
- **Location.** Only the removed local-only hotspot needed location permission.
- **Viewport and frame rate.** `docs/history/bt-to-carplay.md` sends 25 fps, and the
  7 October handover uses a 1280×544 viewport. CarPlay now uses 1280×632 at 60 fps
  by default, with 30 fps available.
- **Car build.** Older notes install `Crown-platform-debug.apk` on the car. The car
  build is now `Crown-platform-release.apk`.
- **Toolkit and vehicle data.** Older notes and the December review describe about
  eleven Toolkit connections and a `FytVehicleSource` class. `FytToolkit` is now the
  single connection, and `VehicleRepository` replaced `FytVehicleSource`.
- **MainActivity.** Notes describing one large `MainActivity` predate the page split.
- **Test counts.** Log entries cite between 202 and 452 tests on different dates.
  The suite now has 482.
- Outside temperature comes from system module 0 code 40. Notes saying no such
  callback exists are out of date.
- FYT still supplies the CAN driver, amplifier and DSP processing, Bluetooth
  hands-free and audio transport, and the projection engines. A missing Crown
  control does not mean the backend was removed.
- Fahrenheit setpoint labels follow the car's fixed 66–95 scale on purpose; the
  outside temperature uses normal conversion.
- Phone capability `-2` means the factory reports a broken connection, which on its
  own does not show weak Wi-Fi. `-1` means an unsupported iOS version; `0` asks the
  user to check Bluetooth on the phone.
- Native `105` wraps an action; Crown leaves unknown events unnamed.
- The service accepts the navigation prompt level command (module 4 command 11),
  but nothing in the installed mixer uses it, so do not claim it changes volume.
- Recovered factory source shows that a code path exists. It does not show that
  this CC3L offers every feature; many Bluetooth and DSP features depend on the
  reseller, the phone or the hardware.

Update this file as work lands so finished fixes and open evidence stay separate.
