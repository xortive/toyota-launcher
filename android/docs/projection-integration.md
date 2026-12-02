# Native receiver integration gate

Current connection policy and recovery: [event-driven coordinator](projection-coordinator.md).
Earlier polling and local-only hotspot descriptions below document pre-refactor evidence.

## Source levels and native navigation — installed service trace, 9 October 2026

Inspected the actual `teyes-ms-installed.apk`, extracted under
`~/Library/CrownAndroid/headunit/ms-installed-src/sources`. These are static
findings; audible levels and navigation mixing have not been tested on the car.

| Control | Module / command | What the installed service does |
|---|---|---|
| Source level | 4 / 6 `[source,level]` | `w0/g.i0` clamps to 0–20, saves to persistent key `82+source`, publishes callback 12, calls the active audio driver and recalculates audio. Changes apply when that source is active and survive restarting the page. |
| Navigation mixing | 4 / 9 `[0 or 1]` | `w0/g.d0` selects MCU keys 144/145 or local state `J`, depending on the device's ARM-control flag. In `AudioDevice.b0`, enabled means retain a fraction of music; disabled means zero music during recognized navigation. |
| Music under prompts | 4 / 10 `[0..20]` | Saves `L` and callback 15. `AudioDevice.b0(volume)` returns `(volume*L+10)/20` when mixing is enabled, otherwise zero. Thus 0 means no music under prompts, 10 roughly half, 20 full music, before hardware volume curves. |
| Navigation prompts | 4 / 11 `[0..20]` | Saves `O`, persists key 134, publishes callback 16 and requests a recalculation. **No consumer of this value was found in the installed Java mixer or its stream wrappers.** Its audible effect is unproven, even for native navigation; do not equate an accepted command/callback with changed prompt volume. |

`w0/g.h0` identifies source indices: 0 radio, 2 Bluetooth calls, 3 Bluetooth
music, 6 player, 7 navigation. `w0/g.B` maps main playback modes 7, 8, 9 and
**10 to source 6**. Crown selects mode 10 for phone projection, so its media
shares the player trim with Android media apps. Source 10 itself is labelled
`car.usb`: source indices and main playback mode IDs are different namespaces.

The global setter accepts 0–20, but the default source range in `w0/e` is
0–10 with default 5, and individual hardware profiles override some defaults
and ranges. For example, `C7604.I1` clamps source gain to 0–10. The previous
UI's `storedValue-10` display and “0 is unchanged” claim were unsupported;
the UI now displays stored FYT steps without claiming dB or a universal neutral.
Values beyond a hardware driver's range can plateau despite being stored.

Native navigation is explicitly recognized, rather than being all Android
audio with navigation attributes. `a/k.p` accepts a navigation category bit,
the configured navigation package (`s0/b.H1`), or a `cld.navi` package prefix.
`a/c` loads `assets/property/navi_app.txt`; the installed list includes Google
Maps, Waze, iGO, Navitel, Sygic and Yandex Navigator, among others. `e/f.h`
uses recognized packages' audio-focus events; `e/f.i` additionally uses playback
events for packages matching `audio_from_playstatus.txt`. These set navigation
state `w0/e.Q0`. `e/f.g` also classifies focus usage through package categories,
so requesting navigation audio attributes alone does not prove FYT recognizes
a package as navigation. `AudioDevice.S` and `w0/j.S` use source 7 to adjust
the navigation mix path, separately from source 6 media.

FYT also exposes an explicit navigation-active signal: module 0 command
**157 `[1/0]`**, dispatched by `s0/i` to `e/f.j`, updates the navigation-active
timer/state and recalculates audio. The October 9 implementation only requested
Android navigation focus. The October 11 OEM-parity update now sends 157 and
retains the factory three-second mixer-release grace, allowing prompts over FM
without changing the selected source. See the audio state machine in
[projection-coordinator.md](projection-coordinator.md). Separate CarPlay prompt
trim and audible mixing still need a real amplifier/phone check. Mode 10
does participate in the Java music-ducking branch when FYT's navigation flag
is active, but the native receiver's prompt stream and audible separation
still require a live test.

The older January service has code writing `sys.lsec.volume_duck` from music
mix settings. The installed service only declares that property; its current
setters do not write it. Conclusions about this unit must use the installed
version rather than extrapolating that older system-ducking implementation.

Recovered the installed `module.sound.AudioDevice` class with JADX
`--single-class module.sound.AudioDevice --show-bad-code` because its main
mix routine was skipped in the first extraction. That reconstruction has
control-flow warnings; corroborating setters, mode mapping, package detection
and the simple `b0` helper above are independently readable. No new navigation
routing commands were sent to the physical unit during this investigation.

The implementation replaces Car Link's visible UI and reuses its installed native engine. The initial APK-only takeover gate failed. The user subsequently authorized continuing with one-time ADB provisioning to disable the OEM Java frontend. Root and factory APK replacement have not been used. Wired CarPlay has passed live testing. Wireless CarPlay passed a live phone test with ordinary Wi-Fi explicitly disabled before AP startup; automatic APK Wi-Fi switching is being verified; Wired and wireless Android Auto are now implemented; see [its implementation and emulator evidence](android-auto.md). Real Android phone sessions over USB and wireless remain unverified.

## Live evidence — 8 October 2026

- CC3L API 29; installed `com.syu.carlink` 2.25.1023.1625 (2125102316).
- Crown UID 10128 resolves `CarplayServer` and its `CarplayServer.ICarplayService` descriptor. Command 215 returns a raw state integer; no Java exception prefix is present.
- Before stock Car Link's activity opened, Crown could bind the abstract video socket named `/proc/mysocket` while the stock background service remained bound to MS.
- Native Surface transaction 4 returned `false`. The inspected native implementation likewise has no handler for transaction 4. It cannot be used as the video path on this build.
- Crown's disconnected-session test submitted stop (201), uninitialize (220), display configuration (218), RHD (214), initialize (219), and day/night mode (223). These calls were accepted from the ordinary application UID. This proves transport acceptance, not phone-negotiated dimensions.
- Command 220 is exceptional: it returns an empty reply. The native disassembly confirms `CarPlayUninit` branches to completion without writing a result. Other implemented commands require a result integer.
- Initial USB attempt showed no phone enumeration and state 0. The stock activity was restored and reapplied its original 1280×720 display configuration.
- After the user restarted the unit/connection, stock Car Link decoded an active projection session. Crown observed native state 4.
- During that session, Crown's independent video socket probe failed with `Address already in use`. Stock Car Link's activity creates the Java socket receiver; its exported background service is also bound by `com.syu.ms`.
- The disconnected handoff test returned `stockStopRequested=true`, but the initialized stock receiver retained the socket. Native Surface transaction 4 remained unsupported. Evidence: [normal-stop result](projection-ownership-results.json).
- Repeated the test with the normal `KILL_BACKGROUND_PROCESSES` permission and `ActivityManager.killBackgroundProcesses`. A control probe first confirmed that stock Car Link held the socket; the combined normal-stop/background-kill test still returned `Address already in use`. Evidence: [background-kill result](projection-background-kill-results.json). A preceding idle test had shown a free socket without a confirmed stock-owner baseline; that is not evidence of successful takeover.
- At the user's suggestion, a diagnostic `adb shell am force-stop com.syu.carlink` freed the socket. The stock background client was then restarted without opening its activity, and Crown reconfigured the native engine.
- USB enumeration subsequently showed an Apple iPhone. An explicit native wired-start command 200 with parameter 0 returned 1. This particular start command was sent through ADB, not from Crown's UID; it remains to be integrated into the application client.
- Crown decoded a real H.264 stream with output crop `(0,0)–(1279,543)`, visible **1280×544**. The user confirmed the smaller CarPlay image. This proves negotiated visible dimensions, not just transport acceptance or scaling.
- The stock Java client then attempted to create its own receiver socket, crashed with `Address already in use` in `CarLinkService.o` / `f.i`, and the projection session disconnected. The retained final frame is not a stable working session. Touch commands reached the native handler after disconnection, but successful interactive touch and audio are not yet verified.
- **Gate outcome: blocked for the tested APK-only takeover routes.** Stable video ownership with the factory client present has not been achieved. Stop before full launcher implementation, per the selected access policy. No root, package disabling, modified factory APK or privileged bridge has been used.

## One-time ADB provisioning and owned receiver

Following the user's authorization, ran `pm disable-user --user 0 com.syu.carlink`. The stock Java process stopped, the native `CarplayServer` remained available, and its state returned to 0. Crown registered its own Binder listener with native transaction 3 (result 1), configured the 1280×544 display, and issued wired start command 200 `[0]` from its ordinary app UID. Callback 100 reported states 1, 2, 3, 4; the decoder confirmed visible 1280×544 output. The session remained connected without the OEM socket collision.

The released-source `ProjectionService` now owns the native listener and video socket in a foreground service. It detects an attached Apple USB device and starts wired CarPlay while idle. It keeps consuming video packets when its Surface is detached, and sends the original video pause/resume command 210 `[2]` / `[3]` across page changes. `ProjectionHostView` attaches a Surface and forwards touch coordinates. `ClimateStripView` adds native temperature, DUAL, A/C, four outlet, five fan, and menu controls in the bottom 176 pixels. MainActivity adds Home, Phone, Radio and an installed-app drawer. The first live reboot confirmed that the stock Java package stays disabled, the native receiver starts independently, and Crown's foreground services start at boot. Android's HOME resolver retained Crown, but FYT explicitly launched its factory Home anyway. A single delayed boot handoff now opens Crown only if it remains the selected HOME; the follow-up live reboot passed: Crown opened automatically, wired CarPlay reconnected, and the permanent climate strip appeared.

The recovered audio path selects FYT module 0 command 0 `[10]`, voice command 156, and call command 159, with Android media/voice/navigation focus. After an accidentally disconnected CAN box was reconnected, the user confirmed both the volume OSD and CarPlay audio work. Do not attribute the earlier missing volume OSD solely to receiver integration; the CAN box was disconnected during that observation. Call, Siri and navigation mixing remain unverified.

Command 223 was initially mislabeled as auto-connect. Further inspection of the stock Java client identifies it as **night mode**. Current configuration sends `[0]` (day); there is no verified auto-connect command in that sequence.

Rollback first stops Crown (`adb shell am force-stop dev.crown.headunit`), then uses `adb shell pm enable --user 0 com.syu.carlink` and reopens stock Car Link so it reapplies its display configuration. Do not run both video frontends simultaneously. The installed factory package and native library files are retained.

## Test implementation

Debug-only activities require `android.permission.DUMP` to launch, so shell can start them. Their code nevertheless runs as Crown's ordinary UID; the shell launch does not grant native receiver privileges.

`ProjectionProbeActivity` supports passive access, socket binding, and disconnected service-stop/ownership checks. The ownership test restores the stock service in a finally block. It does not configure a display or register another native listener.

`ProjectionSessionProbeActivity` is a temporary decoder/viewport test, not the launcher UI. It keeps the stock native listener for transport/audio, opens the Java video socket, submits the recovered display initialization sequence, decodes length-prefixed H.264, and forwards single-finger touch through command 202. It requires a disconnected phone before configuration. Closing the test stops the temporary session and opens stock Car Link to reapply its configuration.

The probe takes its surface size, touch mapping and receiver configuration from the launcher's `ProjectionViewport` (1280×632, 60 fps). The decoder rejects a visible size other than the configured viewport instead of accepting a stretched fullscreen stream, and reports crop dimensions from MediaCodec output. Wire packet parsing and viewport serialization have unit tests.

## Reproduction

Install the debug APK, then use `scripts/probe-projection.py --mode access`, `--mode socket`, or `--mode ownership`. The ownership mode requires a disconnected phone. `--output` saves its JSON report.

For a live session: disconnect the phone, run `scripts/probe-projection.py --mode session`, wait for configuration, then connect a phone. Read the test log with `adb shell run-as dev.crown.headunit cat files/projection-session.txt`.

Do not run another ownership probe during an active session. Do not register a competing native callback: the recovered native `setCarplayListener` replaces a single listener pointer rather than adding a subscriber.

## Source references

Existing static evidence is in [the original handoff](../../docs/history/teyes-cc3l-handoff.md). Local extracted sources include `f/c.java`, `f/e.java`, `f/i.java`, `c/m.java`, `com/syu/carlink/CarLinkService.java`, and `com/syu/carlink/carplay/a.java`. The source APK version matches the installed receiver. Decoder routines that JADX initially skipped were inspected using a fresh single-class decompile with `--show-bad-code`; the stream length is a little-endian integer immediately preceding the Annex B start code.

## Expanded viewport and collapsible controls

The current viewport is **1280×632**, leaving a single 88px climate row. The frame
rate sent in command 218 is chosen in **Launcher settings → CarPlay frame rate**:
60 fps by default, or 30 fps. Both divide a 60 Hz panel evenly. A change is applied
through the full idle configuration sequence when the next connection attempt starts.
The receive thread reads packets and owns the decoder. The decoder runs in MediaCodec
callback mode on a display-priority thread, which presents each decoded frame as soon
as it is ready instead of waiting for the next packet.
Live decoder output confirmed `crop-right=1279`, `crop-bottom=631`
(coded height 640). Expanding the row overlays another 88px above it;
the projection Surface and negotiated size remain unchanged. The controls
auto-collapse after eight seconds of inactivity. Earlier 1280×544
results above describe the original two-row prototype.

## Automatic wireless setup recovered from the installed APK

The installed `com.syu.carlink` version 2.25.1023.1625 (version code 2125102316) creates its CarPlay network automatically. Its omitted JADX handler was recovered with `--show-bad-code`; this is an APK trace, not an inference from wired playback.

- `com.syu.carlink.b` and `j.d` obtain/start the Wi-Fi AP with `getWifiApConfiguration`, `startSoftAp`, and `ConnectivityManager.startTethering`.
- After AP readiness, native command 225 receives integers `[channel, security, band]`, then strings `[SSID, password]`. WPA2 security is 2; band 0 is 2.4 GHz and 1 is 5 GHz.
- The handler schedules the start runnable after 800 ms. `c.b` case 10 calls the wireless start wrapper, command 200 `[1]`; case 11 is wired start 200 `[0]`.
- Native command 226 supplies the headunit Bluetooth name and MAC. On this headunit, `sys.fyt.bluetooth_type=8` selects the external FYT Bluetooth branch. The stock Android RFCOMM bridge belongs to the internal-Bluetooth branch and is not used here.
- `f.c.n` serializes integer values followed by individual strings into the receiver Binder parcel, matching Crown's new commands.

Crown starts its own SoftAP hotspot through the privileged Android 10 tethering APIs, passes the actual network credentials to the same native receiver, supplies FYT Bluetooth identity, and starts the wireless session when the paired phone is connected and CarPlay is the chosen phone mode. The hotspot always uses 5 GHz on a channel that needs no radar detection in the head unit's current Wi-Fi country, which Launcher settings sets (United States by default); projection never changes the country. Credentials are not logged. Wireless projection does not request Android location permission. The APK must be platform-signed for these APIs; see [Privileged deployment](projection-coordinator.md#privileged-deployment). There is no local-only hotspot fallback.

Live testing confirmed wireless CarPlay connects when ordinary Wi-Fi is explicitly disabled first. See the live findings below.

## Live wireless CarPlay findings (2026-10-10)

On the CC3L, starting the earlier local-only hotspot while ordinary Wi-Fi remained enabled
reached Bluetooth/iAP2 authentication but did not establish a CarPlay video session.
The stock CarLink app connected successfully. Repeating Crown's connection with
ordinary Wi-Fi explicitly disabled first also connected successfully, as confirmed
on the headunit by the user. Starting the discovery daemon alone did not fix it.

`WirelessHotspot` now disables ordinary Wi-Fi, waits for the disabled state, and then
starts the projection hotspot. Leaving projection releases that hotspot and restores
Wi-Fi when Crown switched it off. Native receiver recovery follows the stock app's
`sys.fyt.carplay` restart sequence. Apple computer USB devices no longer count as
projection phones, and video socket shutdown wakes a blocked accept so reconnects
can bind the socket again.

The sideloaded headunit APK targets API 28 while compiling against API 35, so that
`WifiManager.setWifiEnabled` keeps working for the ordinary-Wi-Fi transition on
Android 10. See the
[Android Wi-Fi API contract](https://developer.android.com/reference/android/net/wifi/WifiManager#setWifiEnabled(boolean)).
This build targets the Android 10 FYT headunit rather than Google Play distribution.

The connection screen immediately displays CONNECTING when projection is selected,
including during receiver and network preparation, and uses the launcher's striped
background, Noto Sans JP typography, and yellow gradient heading. Emulator inspection:
`adb shell am start -n dev.crown.headunit/.MainActivity --es preview-page PROJECTION --ez preview-connecting true`.

## Connection reliability

Wireless connection has succeeded, but live use of the October 10 build showed
intermittent automatic connection and repeated mode switching. The current
event-driven startup/teardown sequence, native commands, deadlines and recovery are
described in [Event-driven phone connection](projection-coordinator.md); the
superseded October 10 polling flow is preserved in
[docs/history/bt-to-carplay.md](../../docs/history/bt-to-carplay.md). Successful
individual sessions do not establish that automatic reconnection is reliable.
