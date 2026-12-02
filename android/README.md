# Toyota Launcher Android APK

Native Kotlin/View implementation of the 1280×720 Toyota Launcher, with vehicle amplifier settings, diagnostics, HOME/launcher entry points, and FYT Binder integration. No WebView is used. Fonts and VectorDrawables come from the shared assets. Android 8.0/API 26 or later is required; the CC3L runs Android 10 (API 29).

## Build

Install a JDK (JDK 17 recommended; the build targets Java 17), Android SDK platform 35 and build tools 35.0.0. Set `JAVA_HOME`, and set `ANDROID_HOME` or create ignored `local.properties` containing `sdk.dir=/path/to/sdk`.

From the repository root:

```sh
python3 scripts/build-vector-assets.py
cd android
./gradlew :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :app:lintDebug
```

Gradle's `:app:syncSharedRes` task copies `android/drawable` and the three bundled fonts from `assets/fonts` into `app/build/generated/shared-res` before every build. `versionName` is `0.1.0-<git short hash>`, or `0.1.0` outside a git checkout.

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`, signed with the local Android debug certificate, for the emulator. Release APK: `app/build/outputs/apk/release/app-release-unsigned.apk`. The CC3L runs the release APK after `scripts/sign-cc3l-apk.py` platform-signs it as `app/build/outputs/apk/platform-release/Crown-platform-release.apk`; see [projection provisioning](#projection-receiver-integration). Installation neither replaces stock apps nor automatically selects this app as default HOME.

```sh
adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 shell am start -n dev.crown.headunit/.MainActivity
```

## Screens

- Climate: passenger-left/driver-right temperature controls, DUAL, A / C, four airflow buttons, five fan buttons (LO, square, M, square, HI), independent FRONT/REAR feedback. Unknown values show an em dash; LO and HI are distinct temperature endpoints.
- Vehicle settings: original-car amplifier volume, fade, balance, bass, treble, mid and discrete ASL. HVAC buttons are removed from this page. Amplifier volume bytes span 0–127; minus increases attenuation and plus decreases it. The user-selected quiet-side stop blocks minus at 40 or above; plus remains available at 40 and sends 39, and at 127 sends 126. Other amplifier controls retain their existing ranges. Android audio volume is separate. Invalid amplifier feedback (including 255) disables relative adjustment and preserves last valid feedback separately; it cannot produce 254/255 writes. The amplifier volume is shown as a bar.
- The Home screen centers outside temperature, clock, and date in its top third. Two rows of three buttons below provide linked device, Link Phone, Climate; Apps, Radio, Settings. When disconnected, one wide Link Phone button replaces the two device buttons. The linked device tile says BT AUDIO, CARPLAY, or ANDROID AUTO.  Apps is a scrollable grid of installed app icons and labels, with permanent climate controls. Phone is available from the header. Settings contains Audio, Display, Connectivity, Launcher settings and Android settings; Launcher settings holds popup setup, projection choices and default launcher selection.
- Diagnostics: installed versions, SDK, model, panel dimensions, observed profile ID, latest raw callback, clipboard report, C/F callback interpretation and local temperature side reversal. Open Diagnostics from Launcher settings or hold a page heading. Save log snapshot preserves the current rolling projection logs while recording continues. Demo data remains available for UI verification; the app defaults to the real FYT connection.

Colors, coarse inset stripes, solid top bar, Noto Sans JP Light labels, bold yellow-gradient heading, fixed-width digits, cream borders, selected green faces and crisp shadows are defined by the native control views. Native controls support focus and accessibility labels and scale uniformly with letterboxing.

## Vehicle integration

The app keeps one process-wide connection to `com.syu.ms/app.ToolkitService` (action `com.syu.ms.toolkit`), owned by `toolkit/FytToolkit.kt` on its own thread. Every feature (climate, sound, radio, Bluetooth, projection) shares it: each Toolkit module is fetched once per connection, each callback code is registered remotely once however many features use it, and the last value of each code is cached so a feature that starts later sees it at once. Hardware key code 133 and stock volume popup code 25 are events and are never cached or replayed. Blocking reads and commands run on one thread per module. After a lost connection the app rebinds after 1 s, 2 s, then every 5 s, clears stale feedback and never replays settings. `data/VehicleRepository.kt` decodes CAN module 7 once for the whole app; the app screens and the climate popup only observe it, so leaving and returning to the app keeps the climate state and sends no new CAN queries.

Commands follow explicit taps; selection follows returned vehicle feedback. Press/release pairs are spaced 100ms apart, a timing assumption to verify on-device.

- IS300 profiles 3080631 and 3146167: command 0 `[key, pressed]` for temperatures, DUAL, AC and mapped HVAC events. Amplifier writes use command 2 `[parameter, value]`.
- Temperature roles: right-side driver/master uses keys 2/3 and callback 27; left-side passenger uses keys 4/5 and callback 28. Diagnostic side reversal swaps commands and feedback together. DUAL sends key 16 only: the OEM climate system synchronizes passenger to driver when DUAL is off, and the launcher displays returned temperatures without synthetic temperature writes. Demo mode simulates that synchronization.
- Five fan buttons target decoder levels 1, 2, 3, 4 and 7 using keys 9/10 and wait for each confirmed callback 21 change. Duplicate feedback does not advance the sequence. The live Crown transition 4↔7 is accepted; other unexpected changes, service loss or a 2s per-step timeout stop it. No absolute fan setter is invented.
- Alphard profiles 4063687, 4129223, 4719047: direct airflow uses command 33 keys 26–29. IS300 keys are not reused through that driver. The user confirmed the Crown box accepts these direct modes with the head unit configured for Alphard.
- IS300 airflow selection uses confirmed MODE key 36, cycling Face → Face/Feet → Feet → Feet/Windshield → Face. Each step waits for settled outlet feedback; duplicate feedback never triggers another press. The app and popup immediately highlight the requested mode and hide intermediate cycling. Missing feedback, unexpected transitions, disconnects, or profile changes stop the sequence and restore reported state. The unsuccessful direct-mode packets are no longer used by IS300 selectors. See `docs/lz-airflow.md` for the investigation and capture results.
- The installed stock IS renderer converts callback temperature indices 1–30 with `(raw + 35) / 2` °C; raw 5 is 20.0°C. Fahrenheit follows the stock integer formula `(raw * 9 + 635) / 10`. The service converts raw endpoint bytes into LO/HI sentinels. Outside temperature comes from system module 0 field 40 (`VehicleRepository`), separate from CAN module 7.
- FRONT callback 15 is independent of windshield airflow callback 18; the physical FRONT control is preserved.

ToolkitService access is verified on the live CC3L. Full command coverage still requires vehicle testing. Vehicle integration uses the ordinary Toolkit Binder API and does not modify firmware; the platform signature on the car install is needed only for the projection hotspot.

## Projection

Phone projection runs inside Toyota Launcher with persistent climate controls. CarPlay uses the installed native `CarplayServer`; wired and wireless Android Auto load the installed CarLink Java/JNI receiver into our process. The OEM Java frontend remains disabled through the existing one-time setup. See [Android Auto integration](docs/android-auto.md) for its tested scope and phone validation steps.

The original technical handover is preserved at [docs/history/teyes-cc3l-handoff.md](../docs/history/teyes-cc3l-handoff.md); its product scope predates radio, music and phone pages. Semantic state and command planning live in `app/src/main/java/dev/crown/headunit/model`.

## Validation

Gradle tests cover amplifier 255, profile-specific mappings, press/release payloads, temperature conversion/endpoints, side reversal, FRONT independence, fan range and feedback-driven fan selection. Emulator checks validate native layout/navigation, not actual CAN or receiver behavior.

Verified locally on 7 October 2026: debug APK assembly, lint with no errors, and the unit tests of that date passed. Installed and launched on a 1280×720/API 30 ARM64 emulator. Native accessibility hierarchy exposed all seven fan controls; fan level 7 and independent passenger +0.5 adjustment were exercised. Climate/settings/menu/diagnostics navigation and missing-FYT-service handling were checked without runtime crashes. Remaining lint warnings concern the deliberately fixed landscape headunit layout, backup configuration and reusable high-detail vectors. The current suite has 452 JVM tests; see `HANDOFF.md` for the latest verification baseline.

Live CC3L verification on 7 October 2026: ADB connected, API 29 and 1280×720 confirmed, app installed and FYT callbacks received under IS300 profile 3146167. Installed com.syu.ms version 25.1107 (2125110709), CANBUS version 1.0 (2125110717). Fan-up changed 4→7 and fan-down restored 7→4; AUTO was subsequently restored. Installed stock `Air_0439_Luz_LexusIS` confirms the temperature-index conversion above, correcting the earlier handoff's tenths assumption. Debug builds log callback and command payloads under `CrownFyt` for ADB inspection.

Updated APK installed successfully on the live CC3L after Wi-Fi returned. Native hierarchy confirms exactly five fan buttons and 20.0°C on both sides. Temperature-up produced callbacks 5→6 (20.0→20.5°C) on both sides with DUAL off; temperature-down restored 5 (20.0°C). Selecting M confirmed fan 7→4→3; selecting HI confirmed 3→4→7. Final state restored to the pre-test setpoints and HI. `docs/previews/headunit-climate.png` is a physical-headunit screenshot.

## Replacement overlays

`ClimateOsdService` keeps a foreground FYT listener while Crown is closed and starts at boot. Grant display-over-other-apps permission through Diagnostics or `adb shell appops set dev.crown.headunit SYSTEM_ALERT_WINDOW allow`. Diagnostics has separate climate and call popup switches.

The climate popup is the same collapsible climate strip used on the main screen: an 88px-tall row at 720p along the bottom of the display, which expands to 176px for airflow and fan controls. Controls share the main screen's command adapter; selections follow confirmed feedback. It stays hidden while Crown is foreground, ignores initial/reconnect snapshots and amplifier changes, and dismisses eight seconds after the last change or touch. The heading opens Crown. Climate and phone overlays stack instead of overlapping.

Installed MS `i0.gt.N2` command 1009 calls `ft.B` / `ft.C`, stores popup preference 137 and emits callback 1001. Sending `[0]` disables the stock climate popup. The original setting is saved and restored when the custom popup is disabled. Callback 1001 confirmed 1→0 live; the user confirmed our popup works, and its temperature button commands and returned setpoints were observed. No DUDU property or CANBUS package disabling is used.

`FytPhoneSource` reads Toolkit module 2: strings at 8 are the caller number, 9 is call phase (3 dialing, 4 ringing, 5 talking, 7 conference), 12 is elapsed milliseconds, 18 is HFP audio route and 42 is mute when supported. The call popup includes answer (command 9), end/reject (10), audio switch (14 `[2]`) and optional mute (42). Unknown mute feedback disables that control. Phone numbers are not logged.

Installed MS receives `com.android.ecar.send` / `ecarSendKey=BluetoothMakeCall`. Its `app.Receiver.Y` only disables automatic stock call UI; it does not place a call or change audio. `HideCallUI` restores the flag. Ownership is reapplied after MS resets it at call end, and stock behavior is restored on disconnect or when disabled. An already-visible stock call popup is not forcibly closed. Module 2 connection and idle state 2 are verified; ringing/active-call display and controls still need a live test call.

A stopped listener was restarted during testing. Android battery exemption was applied with `dumpsys deviceidle whitelist +dev.crown.headunit`. This does not cover FYT's separate force-stop cleanup; vendor cleanup and ignition sleep/wake persistence still need testing.

## Install and setup

Install the APK and open Crown once. Launcher settings lists the display-over-other-apps permission first and opens Android's permission screen; there is no first-run prompt. After granting permission and returning to Crown, the foreground listener starts and applies OEM climate/call popup suppression itself. No separate shell commands or modified FYT APKs are needed for popup suppression. Settings → Launcher settings repeats setup; Diagnostics can disable either popup and restore its stock behavior. Boot startup is implemented, but FYT force-stop cleanup and ignition sleep/wake persistence still need live verification.

Settings → Launcher settings → Default launcher requests Android's Home role (with Home settings as fallback). The manifest already declares HOME/DEFAULT. Home links to the phone receiver, Climate, Radio, Apps, and Settings; Phone is in the header. Setup options are nested under Settings. Diagnostics opens from Launcher settings or by holding a page heading; protocol status, raw bytes and climate flag text are absent from ordinary pages.

Wireless ADB is not enabled by this build. On this Android 10 headunit, an ordinary sideloaded APK has no standard API to start network adbd. An OEM privileged route, root, or an already-authorized ADB connection is needed; no working vendor enabling API has been recovered yet. Runtime climate and phone functionality does not depend on ADB.

## Projection receiver integration

The native receiver is integrated in a foreground service, with a Home interface and permanent climate controls around wired CarPlay. See [projection integration evidence](docs/projection-integration.md) for live test results and remaining coverage.

The current launcher supports wired and wireless CarPlay at 1280×632 with an 88px climate strip that expands to 176px after one-time ADB disabling of the OEM Java app. Wired CarPlay was tested on the headunit, and wireless CarPlay connected there after the October 11 Bluetooth identity replay fix; CarPlay audio stability and Now Playing text remain open. Wired and wireless Android Auto are implemented; JNI startup, wireless discovery messages, the Wi-Fi endpoint, native TCP transport and H.264 rendering passed emulator checks. Android Auto phone video, Bluetooth negotiation, Wi-Fi association, touch, audio, microphone and calls still need headunit testing. See the integration evidence above for tested behavior and limitations.

One-time provisioning (APK installation is optional if already installed):

```sh
python3 scripts/sign-cc3l-apk.py --serial HEADUNIT
python3 scripts/setup-launcher.py --serial HEADUNIT --apk android/app/build/outputs/apk/platform-release/Crown-platform-release.apk
```

With `--apk`, the script installs with `adb install --no-streaming -r`, compiles Crown ahead of time with `cmd package compile -m speed -f` (skipped with `--no-compile`) and restarts Crown. Setup then selects Crown as Home, grants the overlay app-op, exempts it from Android idle cleanup, and disables the OEM Java Car Link package. It keeps that package's files and native engine installed. `--restore-stock` stops Crown, re-enables Car Link, and restores the known CC3L factory launcher; climate/call popup preferences are stored separately and stay as they are.

The CC3L uses a platform-signed Crown APK for privileged hotspot access.
Device updates go through the signing helper, which verifies the actual
firmware certificate. The car runs the non-debuggable release build. Probe
sessions use the debug build signed with `--variant debug` and installed with
`adb install --no-streaming -r app/build/outputs/apk/platform-debug/Crown-platform-debug.apk`;
afterwards reinstall the release build. Both builds share the package, certificate
and `versionCode`, so either update keeps app data. The ordinary debug-signed APK
is for the emulator only. Changing signing identity requires backing up app data
and reinstalling; it is not an ordinary `-r` update. See [projection provisioning](docs/projection-coordinator.md).

### Expandable climate strip

The permanent climate row is 88 pixels tall at 720p. Its arrow expands
mode/fan controls upward over the existing content, then collapses them
after eight seconds without interaction. CarPlay negotiates 1280×632
and stays that size during expansion; the shared popup uses the same
collapsible controls. Both use a solid background. Menu buttons use 37.8px text with a hard 4px letter shadow; the full climate page retains its larger labels.

Settings → Launcher settings → Title language selects English/Japanese page headings and the outside-temperature caption. The selection is saved; Japanese is the default. Control labels retain their existing language.

Launcher settings also holds the phone projection and Wi-Fi choices. **CarPlay frame rate** selects 60 fps (default) or 30 fps and applies from the next phone connection. **Wi-Fi region** sets the head unit's Wi-Fi country for all Wi-Fi (default United States); Crown applies it at startup and when it changes, and the projection hotspot uses a 5 GHz channel legal there. Its row shows the region and the resulting channel. See [projection coordinator](docs/projection-coordinator.md) for the channel lists.

Home has no top bar. Its outside-temperature readout sits above the clock/date; Home has no climate control panel. Ambient temperature appears only on Home and Climate. Launcher Settings uses language radio controls and independent climate/call popup switches, plus navigation to Android overlay and default Home configuration. The Settings hub only navigates.

Launcher Settings lists overlay permission first and directs the user to Android settings. Climate and Bluetooth call popup switches are visible only when overlay permission is granted. The call popup is for Bluetooth calls, not CarPlay. Settings rows are 136px tall with a 12px title/subtitle gap and a clipped scroll viewport.


### Native Radio, Bluetooth, and Link Phone

Home → Radio now opens Crown's native tuner screen. Six presets are available per band; tap to tune and hold to save. Direct tuning validates the hardware's range and channel spacing. Scan previews stations every five seconds; tap Scan again to stop. Autostore confirms replacement of Crown's current-band presets. Radio Settings contains region, sensitivity, local/stereo, and supported RDS controls.

On this CC3L, module 1 forwards several controls to the OEM radio UI and does not supply complete settings or preset feedback. Crown therefore loads the installed `com.android.fmradio.FmNative` wrapper through the stock package's class loader. The system FM service and vendor libraries stay installed. Native command 20 with a **null input** reads the current region/ranges without changing them; commands 22/26 read RDS settings. Crown owns its saved presets and sensitivity preferences. Existing private presets in the OEM radio app are not imported; hardware default presets are used until saved. Neither the FYT system APK nor radio APK is replaced. Captured RDS callbacks are intercepted inside Crown’s loaded radio class loader before stock UI/persistence effects, while unrelated handler messages retain their original route. Supported TP/TA/PTY, configuration, AF, PS and text events trigger guarded native reads. AF switches update the reported/remembered station without a duplicate tune. Source generations retire queued events; bursts coalesce, and polling remains available. Missing reads, disabled RDS and AM clear station name/text. Captured Java callback/Handler and synthetic controller checks pass; actual FM JNI binding and tuner-delivered RDS still need headunit acceptance.

Link Phone offers Bluetooth Audio and Phone Projection. USB detection and wireless Bluetooth discovery select CarPlay or Android Auto automatically. Bluetooth pages provide music controls/metadata, device discovery/pairing/forgetting, a dial pad and active-call controls, searchable contacts/recents with explicit sync, and nested Bluetooth settings. Contacts and history are cached in app-private storage per Bluetooth MAC and removed when the device is forgotten. The shared Bluetooth listener works without overlay permission; only the optional external call popup needs that permission.

Phone modes are saved using Bluetooth MAC or USB serial. Android may ask for USB permission to read the serial. Explicitly confirm that the USB and Bluetooth connections are the same phone before associating them. Unidentified phones use a session choice. Choosing Bluetooth stops phone projection and blocks USB auto-start for that phone/session. Radio remains selected during phone reconnects. Calls temporarily block source/mode changes and restore the selected source afterward. Wireless CarPlay network/receiver handoff has connected with an iPhone on the headunit. Wired and wireless Android Auto are implemented with emulator receiver checks; phone video, Bluetooth/Wi-Fi association, touch, audio, microphone and calls still require a headunit test.

Validation: Android build, unit tests, and lint; live 720p layout checks, FYT Bluetooth name/PIN feedback, native region/range/RDS reads, FM direct tune at 101.70 MHz, 50 kHz tuning steps, FM/AM band changes, and saving/recalling a preset. Pairing/playback, contact sharing, calls, and CarPlay-to-Bluetooth handoff need a connected phone for end-to-end validation.

## Everyday headunit controls

Settings now contains Audio, Display, Connectivity, and Launcher settings. Audio uses FYT Toolkit module 4 for hardware-reported equalizer bands/presets, balance/fade, loudness/beep, per-source levels, navigation mixing, and available subwoofer controls. Audio opens directly to the tabbed EQ, headunit fader, vehicle amplifier and subwoofer screens. Unsupported or absent hardware actions are hidden; no setting is written at startup. AKM7604 low-pass control is gated on the reported chip identifier. Advanced DSP controls are exposed only for the captured C7604/chip-11 profile with confirmed parameter feedback.

Display provides current/day/night brightness and a tap-to-return black screen that leaves audio running. CarPlay day/night follows reported vehicle illumination. Connectivity exposes Android Wi-Fi/hotspot setup and Crown's phone/Bluetooth pages. These Android panels remain system settings, rather than replicas of Teyes factory configuration.

The optional Crown volume/mute popup is controlled in Launcher settings and requires display-over-other-apps permission. It reads module 4 volume/mute and dismisses the stock popup using the recovered nonpersistent `VOL_HIDE_UI` command, 0 `[-7]`; the factory has no setting that turns its volume bar off. Captured callback 25 can precede the stock window, so Crown hides it at once, then re-checks every 16 ms for the first 144 ms and again at 250 and 400 ms while callback 25 still reports it visible. Each queued command checks that Crown still owns a permitted replacement window; disable, close, disconnect and stock dismissal retire pending attempts. A brief stock frame can still appear on each volume step. Without overlay permission or with Crown's popup disabled, the stock volume popup is left alone.

New headunit command mappings, sound changes and brightness behavior await live testing. The final build passes unit tests/lint and screen checks on the 1280×720 emulator.

### Crown telephone design reference

Android Auto advertises headunit GPS location and satellite feeds when precise location permission and an enabled GPS provider are available; otherwise it advertises night mode only. The collector rejects mock/stale/invalid fixes, removes invalid optional fields, and stops its own listeners when the session closes. It uses an owned location foreground-service type while collecting and keeps location values out of Crown files/logs. Wired Android Auto can request optional precise GPS access and continues after denial. Driving status and other vehicle sensors are omitted until backed by verified sources. Framework and captured OEM JNI checks pass on the emulator; real fixes, phone receipt, background behavior and permission/provider transitions still need headunit acceptance.

Android Auto uses the retained navigation focus manager and gives HFP calls priority over projected audio and microphone capture. Continuous phone media remains gated by source selection, with guidance following native focus policy. Pairing requires the requested phone's idle live FYT Bluetooth link; otherwise Crown shows setup advice without failing projection or hiding climate controls. The call, focus and pairing paths pass unit, captured GAL/JNI and emulator UI checks. Real phone/headunit behavior and actual device switching remain open; see `HANDOFF.md` for current acceptance work.

Native radio failures now retire API readiness and show Retry, with three bounded recovery opens per explicit selection. Source/call/module retirement cancels recovery, and late results cannot change a replacement source. A known native backend does not fall back to module 1 for unavailable settings. Controller scheduling and the Retry UI pass synthetic emulator checks; retained tuner power ownership, force-use routing, audible output and ignition sleep/wake still need physical validation.

Reported C7604/chip-11 DSP bands expose factory center-frequency choices and Q editing once actual parameter feedback is available. Native saved EQ slots follow confirmed multi-custom capability. Flatten preserves frequency/Q; a separate confirmed Reset EQ erases saved native EQ presets. Edits to a custom preset also autosave. Chip/profile changes retire stale parameter tasks and query fresh feedback. Unit, Binder and emulator UI checks pass; actual acoustic effects, reset and persistence still need headunit acceptance. The DSP controls page under Subwoofer adds guarded front/rear filters and bass enhancement, four-channel delay and stereo enhancement. Each group has a confirmed native restore; timing restores the factory asymmetric delays and enables delay. Edits require valid parameter feedback and the relevant confirmed enable state. C7604 source trim is limited to its traced 0–10 applied range while retaining and explaining larger stored reports. Factory audio access is provided when the OEM app is installed and launchable. Other DSP profiles and physical callback, acoustic, reset/persistence and prompt-routing acceptance remain in `HANDOFF.md`.

Phone settings → Bluetooth power follows the headunit's reported state. A change requires known power and idle-call feedback and no call, projection or transfer in progress. The reported value remains visible during a pending request; missing confirmation after eight seconds does not change it. Power-off retires the old phone connection, and power-on waits for fresh phone feedback. Factory Bluetooth opens the installed OEM app for its ringtone and maintenance controls; missing apps and busy sessions disable that entry. Physical power recovery and OEM launch/return still need headunit acceptance.

Hold a Phone book or Call log entry to add/remove a favorite or assign one of nine speed-dial slots. The Phone book filter switches between all contacts and favorites; holding a dial-pad digit 1–9 opens its saved contact with Call/Clear slot choices. Favorites, slots and contact-sync policy are saved separately for each phone. Call confirmation remains bound to the selected phone, and fails if that phone changes or a call is already active. Forgetting a phone removes its saved contact choices and cache.

Phone settings → Contact sync offers Manual (default), When no contacts are saved, or Each connection. Automatic transfer waits for an identified, connected phone and an idle call/transfer state, runs at most once per connection, and still needs the phone's contact-sharing permission. An empty transfer keeps the saved cache; bounded native transfers report partial results above 10,000 contacts or 5,000 call records. The Call log filter selects all, missed, incoming or outgoing calls. Recognized factory timestamps sort newest first across categories; unknown dates remain unknown. These contact features pass synthetic emulator checks; physical PBAP, call audio and phone-switch callback ordering remain unverified.

The Bluetooth pages use the [S180 Crown telephone and phone-settings photos](https://minkara.carview.co.jp/userid/213842/car/1081757/1891574/note.aspx): the shared dark blue-green/cream/yellow palette, bordered controls, hard shadows, recessed number display, side menu and central keypad. Device registration uses explicit Connect/Disconnect/Delete actions. Bluetooth settings expose Device name and PASS-KEY as labelled rows with Change buttons. Music retains Title/Artist/Album fields in the same style; this is a styling adaptation, not a claim that the reference car had Bluetooth audio streaming. Instructional empty-state paragraphs are removed.

Settings, device lists and phone books use native drag/fling scrolling with a custom 20px cream thumb and dark rail. Android scrollbars are disabled; dragging the thumb also scrolls the content. Rails reserve space beside the rows and hide when all content fits. The scroll area is clipped between the header and the permanent climate strip. The fixed keypad does not intercept scroll gestures from these lists. Emulator checks cover dialer alignment, settings drag scrolling/clipping, and empty states. Hardware Bluetooth/call tests remain pending. The reusable telephone glyph lives in `android/drawable/telephone_call.xml`.

### Emulator vehicle preview and shared buttons

Debug builds on a detected Android emulator automatically use `MockVehicleSource`; climate temperatures, ambient temperature, toggles, fan, vent modes and original-car amplifier controls update an in-memory vehicle. This requires no emulator setup or Android permissions. Physical headunits default to FYT even in debug builds, and release builds always use FYT. The emulator also mocks headunit DSP bands, balance/fade, source levels, navigation mixing, subwoofer and display settings with interactive feedback. Bluetooth and radio also have interactive emulator feedback: track controls, device discovery/pairing/disconnect, phone settings, dialing and calls, contacts/history sync, tuning, scan, presets, and radio options. Launcher settings → Preview scenario selects Bluetooth music, disconnected, incoming call, active call, CarPlay preview, or Android Auto preview. Projection previews are interactive stand-ins for layout and climate-overlay review; they do not run phone protocols or produce audio. These mocks are gated by the debug emulator detector; physical headunits and release builds retain their hardware services.

Buttons always draw opaque, regardless of whether an action is currently available. Hardware availability still gates commands. Home, climate, phone, radio, popup and native menu controls share the blue-green face gradient, cream borders, 5px corners and 8px hard shadow. Bluetooth pages borrow the S180 layout while retaining this common palette and yellow title gradient.

Source-level and subwoofer controls use Crown plus/minus buttons and segmented feedback bars. Source-level changes are sent immediately; they apply to their corresponding FYT source. The FYT constants distinguish player, Bluetooth calls, Bluetooth audio, radio and Android navigation. CarPlay navigation requests Android navigation focus in Crown, but the effect of FYT navigation/player trims on its native receiver remains unverified on the headunit; the UI does not label those trims as confirmed CarPlay settings.

Emulator scenarios can also be selected through ADB for repeatable UI checks:

```sh
adb shell am start -n dev.crown.headunit/.MainActivity --es preview-scenario BLUETOOTH --es preview-page BT_MUSIC
adb shell am start -n dev.crown.headunit/.MainActivity --es preview-scenario INCOMING --es preview-page BT_PHONE
adb shell am start -n dev.crown.headunit/.MainActivity --es preview-scenario CARPLAY --es preview-page PROJECTION
```

Scenario names: `BLUETOOTH`, `DISCONNECTED`, `INCOMING`, `CALL`, `WAITING`, `HELD`, `CONFERENCE`, `CARPLAY`, `ANDROID_AUTO`. These intent extras are ignored outside debug emulator builds.

### Navigation inventory and Back behavior

Back follows a saved breadcrumb path to the screen that opened the current page. Page refreshes do not add entries. Selecting an existing ancestor trims the path to it; Home clears the path. Audio tabs and the Bluetooth sidebar replace the current screen rather than adding every tab visited to Back. Android-owned settings/permission screens and external apps use their own navigation. Crown choices, forms and confirmations use full screens, with Back returning to the caller.

| Entry | Destinations |
| --- | --- |
| Home | Link Phone, connected Bluetooth audio/telephone or projection, Climate, Apps, Radio, Settings |
| Apps | External apps; stock radio/EQ shortcuts route into Crown Radio/Audio |
| Settings | Audio, Display, Connectivity, Launcher settings; external Android settings |
| Audio tabs | Headunit EQ, Headunit fader, Vehicle amp, Subwoofer |
| EQ, fader, vehicle amp | Source level; Back returns to the originating audio tab |
| Link Phone | Bluetooth audio, Select phone when disconnected, Projection |
| Bluetooth audio | Select phone, Phone settings, Audio; Audio Back returns to Bluetooth audio |
| Bluetooth sidebar | Audio, Telephone, Phone book, Call log, Phone settings |
| Phone settings | Select phone; Done/Back returns to the actual entry screen |
| Connectivity | Select phone, Link Phone; external Wi-Fi/hotspot settings |
| Radio | Radio settings; band, direct tune and Autostore use full screens |
| Header phone shortcut | Link Phone on screens that expose the shortcut |
| Header long press | Diagnostics; Back returns to the invoking screen |
| Choices / forms / confirmations | Radio, Bluetooth, presets and emulator scenario tasks; Back returns through nested tasks to the calling page |
| Expanded climate bar / projection preview Home | Home, clearing the path |

The audio tabs, Bluetooth sidebar and header phone shortcut create cross-links in the screen graph. They cannot create Back loops: the path contains each screen at most once and each Back removes an entry. The path survives activity recreation. Direct entry without a saved path uses canonical parents, ending at Home. The complete in-app route inventory is `navigation/LauncherNavigation.kt`; tests verify reachability, every fallback chain, caller-specific returns, tab replacement, restore behavior, and thousands of cyclic route sequences.

### No app-owned modals

Band selection, direct tuning, radio region/programme/sensitivity options, Autostore confirmation, phone association/device/delete/call actions, device name/PASS-KEY/ring volume entry, microphone selection, sound presets and emulator scenarios use full-page Crown controls. Long-holding a radio preset saves directly. Text validation stays inline; Android keyboard Done also submits forms. Nested task screens and drafts are saved with the activity state. The first-run setup dialog is removed; Launcher settings exposes overlay permission and default launcher setup. Android may still show its own permission, USB access or Home-role prompt. A regression test prohibits app-owned modal APIs.

Bluetooth headers use phone-reported cellular signal and battery icons instead of the device name. FYT module 2 callbacks 44 (battery) and 45 (signal) accept integer/string levels 0–5; unavailable values stay unfilled. The emulator supplies battery 4/5 and signal 3/5. Real-phone reporting still needs hardware verification.

## Wireless CarPlay transition history

The October 10 polling flow, with its Wi-Fi switching and the reliability gaps found
in live use, is preserved in [docs/history/bt-to-carplay.md](../docs/history/bt-to-carplay.md).
The event-driven coordinator below replaced it. Live wireless sessions have worked;
CarPlay audio cut-outs and blank Now Playing text remain open.

### Event-driven projection connection

The connection coordinator serializes generation-tagged events and enforces
progress deadlines. After an established wireless CarPlay connection fails,
automatic recovery has one shared 30-second window across attempts. Expiry
stops retries and restores ordinary Wi-Fi after teardown. Explicit Retry,
selection off/on, a different phone, a Bluetooth reconnect, or wired attachment
can resume preparation. Initial connection and Android Auto retain their existing
retry policy. Wireless projection requires verified privileged SoftAP/tethering
provisioning and never uses local-only hotspots. See
[connection policy, setup verification and remaining CC3L validation](docs/projection-coordinator.md).
Debug emulator phase fixtures accept `--es preview-projection-phase PHASE`; run
`python3 scripts/verify-projection-coordinator.py --install` for all phases, Retry,
climate interaction, Binder framing and privilege rejection.

Android Auto CarInfo reads reported Android headunit manufacturer/model/firmware build and installed launcher version/name. Unknown vehicle make/model/year remain empty, with no CAN-profile or headunit-to-car identity inference. The app-scoped Android ID is used only in the native identity argument and omitted from Crown diagnostics. Driver-side feedback gating is retained, and unsupported native-media-during-VR capability is not advertised. Actual CarLink JNI initialization and retained GPS/focus/pairing/wireless loopback checks pass locally; physical phone/headunit acceptance remains open.
