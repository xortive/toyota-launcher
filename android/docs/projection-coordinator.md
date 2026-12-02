# Event-driven phone connection

Implementation date: 11 October 2026. This replaces the service's two-second
connection loop and the USB/wireless receiver `tick()` paths. Existing CarPlay and
Android Auto engines, video geometry, climate controls and FYT audio commands are
preserved. The October 10 CC3L wireless CarPlay success predates this refactor.
The user later confirmed wireless CarPlay connects with this coordinator after the
Bluetooth identity replay fix (see the audio focus correction below). The always-5 GHz
hotspot, frame-rate setting, callback-mode decoder and touch thread have not yet run
with a phone on the CC3L.

## Ownership and inputs

`ProjectionCoordinator` is an Android-independent state machine. Its typed events,
state snapshots and effects run on `ProjectionService`'s single scheduled executor.
The native Binder command lane is separate so a stuck native operation cannot block
negotiation or teardown deadlines. Binder callbacks, USB broadcasts, repository
observers and transport threads enqueue generation-tagged results. Retired native
clients unlink their death recipients; stale accepted RFCOMM/TCP sockets close.
Receiver rebinds and every protocol timer are cancellable one-shot tasks.
CarPlay touches bypass both the coordinator executor and the native command lane.
A dedicated display-priority thread sends command 202 after checking the volatile
session state, and merges drag samples that queue behind a slow Binder call. A
failed touch is logged rather than failing the session.

Observers and USB broadcasts are registered before startup reconciliation. A
persisted owned-AP marker permits cleanup after process recreation. Service
recreation waits for the previous service to release ownership, and shares the
native command lane and CarPlay cooldown history within the process.

The remembered choice belongs to the current phone/session. Explicit Bluetooth
selection cancels projection and restores the original ordinary-Wi-Fi state. USB
outranks pending wireless discovery, but does not interrupt a connected wireless
session. A call cancels a pending negotiation; the end of the call permits a fresh
attempt. Connected projection keeps navigation, voice and calls available while FM remains the selected entertainment source.

The OEM Java frontend must remain disabled. The existing FYT module 0 command
`166 [0]` suppresses stock projection autoconnect. Receiver readiness now outlives
phone attempts and explicit Bluetooth selection. Missing Binder/death supervision
continues indefinitely while the service is alive; healthy receivers are not polled.
CC3L CarPlay retains external FYT Bluetooth. Other FYT units using Android Bluetooth
(type 0) have the factory RFCOMM control/data bridge described below.

## CarPlay sequence

1. Locate the native receiver. If Binder is missing, match the factory supervision:
   `sys.fyt.carplay=0`, wait **20 ms**, then `=1`; recheck in **800 ms**, repeating
   while the service remains alive. An existing Binder is left running. Register
   the listener and Binder-death recipient; configure the existing 1280×632 viewport
   and the headunit driver-side setting (FYT CAN module 7, value 1003). Lookup, property access, listener registration, viewport,
   Bluetooth identity, illumination and surface failures are reported separately.
   Explicit lookup/property access failures do not masquerade as an absent service.
   Factory-disabled or alternate projection mode fails without taking it over.
   Stop `201`, uninitialize `220`, and wait the OEM **100 ms** before verifying idle
   and applying the viewport. Configuration failures identify the native command.
2. Supply local Bluetooth name/address using command `226` when available. For an
   idle wireless attempt with an already connected Bluetooth phone, schedule a
   second refresh 900ms after readiness. Meaningful Bluetooth identity/link changes
   coalesce a 600ms refresh. Cancel this one-shot work on phone choice/call changes,
   native wireless request, Android Auto ownership, teardown or an adopted session.
   These refreshes replay native readiness; they do not count as progress.
3. Wired: after receiver readiness and eligible USB attachment, perform the factory
   idle-start check `227 [0]` with `sys.fyt.carplay=1`. Native results below 128
   (including unsupported-transaction `-1`) normalize to 129; only 129 permits
   `200 [0]`. Other results remain opaque numeric setup statuses, not inferred
   activation diagnoses. Binder exceptions and missing accepted replies fail
   explicitly. Wireless and adopted sessions do not run this wired-only check.
4. Wireless: notification `109 = 1`, or native hotspot-open control, requests the
   owned AP. Phone choice, call state, ownership and the OEM ten-second cooldown
   gate preparation. An AP association or phone-capability bundle is not a
   projection connection.
5. After ordinary Wi-Fi is disabled, SoftAP is enabled, tethering is active and the
   actual tethered interface has IPv4/BSSID, supply `225 [channel, 2, band]` with the
   resulting SSID/password. Configuration values never enter coordinator logs.
6. Replace the pending start timer on duplicate readiness. Wait 800 ms after the
   successful configuration handoff; conditionally pause Bluetooth music, copy
   `persist.lsec.cp.audiooff` to `sys.lsec.cp.audiooff`, then issue `200 [1]`.
7. Connection notification `100 = 4` marks connected. States 1–3 are distinct
   progress milestones. Native hotspot-close during preparation/negotiation or an
   active session releases the AP through ordered recovery. A close before any AP
   request does not consume the retry budget.

Bundle decoding keeps `$CarPlay.WifiApCtl`, `$CarPlay.ConnectState`,
`$CarPlay.PhoneCpState` and `$CarPlay.AudioState` distinct. Only the native session
connection notification establishes CarPlay's connected state.

Native supervision runs on the serialized native command lane with a separate
receiver epoch, independent of phone-attempt generation. `ReceiverLiveness` has
STOPPED/FINDING/WAITING/READY states. Service startup finds/configures the receiver
without starting a phone or switching Wi-Fi. Missing Binder triggers the factory
property edge and an 800 ms one-shot lookup, indefinitely. Explicit access/setup
failures are shown to a waiting attempt and background capability checks are spaced
by ten seconds. Death retires its client/video/bridge and schedules lookup in 800 ms.
Healthy READY receivers have no lookup timer. Service shutdown cancels supervision.

A phone selection uses the already prepared receiver. Each attempt still has
progress/cap deadlines. Initial connection and Android Auto recoverable failures
keep reconnecting after clean release while projection remains selected.
Established wireless CarPlay has a shared 30-second recovery window after failure;
expiry stops retries and restores ordinary Wi-Fi after teardown. Bluetooth selection
stops phone attempts but keeps the receiver ready. The ten-second cooldown gates
command `200`, not Binder lookup. User RETRY restarts preparation immediately
subject to ownership cleanup. No receiver restart is attempted merely because
a healthy phone negotiation stalls.

### Wireless bootstrap regression and fix (11 October)

The first installed parity build stalled at WAITING_FOR_PHONE: FYT Bluetooth was
linked, local identity was available, the native receiver was idle (`215=0`), and
no wireless request reached the current attempt. Repeated clean stops returned to
the same state. This was observed before tethering prevented a phone connection.

The missing behavior was the factory's delayed Bluetooth-info refresh after idle
receiver activation and on each meaningful Bluetooth change. Crown sent 226 at
initial setup/identity changes but retained the identity cache across clean retry;
it did not request the replay on a new attempt.

Recovered native code explains why retry needs it. The external UUID monitor sets
its CarPlay-ready flag on a matching UUID and emits 109 only when that flag first
becomes true. Repeated UUID lists do not reemit it; stop 201 does not clear it.
Command 226 sends the stored flag to the currently registered listener, through
the same notification target as the first wireless-ready event. The coordinator
now schedules that replay after receiver readiness even when identity is unchanged.
It still waits for native 109/hotspot control before opening the AP.

Factory Java evidence: `CarLinkService` activation observer (800ms), `c.b` case 8
and `checkDevice` (100ms), `c.b` case 6 (226), and Bluetooth callbacks (600ms debounce).
Native evidence in the retained `libcps_7862.so` disassembly:
`0x49b1c–0x49d58` UUID handling; `0x3d90c–0x3d954` 226 replay;
`0x3da84–0x3dae0` wireless notification; `0x3ab14–0x3abcc` stop behavior.
The complete focused disassembly is `/tmp/crown-cps7862-disassembly.txt`.

This adds no forced Bluetooth disconnect, periodic connection polling, arbitrary
native restart or unverified Android Auto claim. The replay is attempt/client
checked, idle-only, and skipped during a native call or competing transport.
Only credential-free attempt/time/command/wireless-request fields are logged.

The fixed APK was installed and its exact checksum verified on the CC3L through
`172.20.10.11:5555`. After launch, that tethered connection went offline; this is
consistent with projection AP takeover, not proof of a completed CarPlay session.
An iPhone hosting the tethering hotspot must stop hosting it for the wireless
CarPlay test. Actual post-fix phone negotiation remains unverified.

Existing native states 1–3 adopt negotiation without issuing another `200`; state
4 adopts connection without stop/uninitialize/configure/start. Startup preserves an
active AP rather than treating its persisted marker as an abandoned AP. Actual
AP/tether/interface readiness permits adoption of a live network; an unowned AP
is borrowed and is not shut down by Crown. Existing native geometry is retained
on adoption. If video reports incompatible geometry/decoding, ordered recovery
reconnects with Crown's viewport. This cannot promise uninterrupted adoption of a
factory fullscreen session. A new idle session refreshes driver side from the
headunit; an active session retains its negotiated settings until reconnect.

CarPlay video sockets retain the owning attempt ID. EOF/I/O loss allows a 2s
replacement grace; a new socket cancels the loss timer, while an unreplaced loss
enters ordered recovery only for its original live attempt. Intentional close or
idle sockets do not report phone failure. This is Crown's bounded recovery policy;
actual firmware replacement timing still needs phone traces. Decoder input waiting
is also bounded, and surface detachment cancels waiting without failing the session.

FYT module 0 key events 133 use an event subscription without initial snapshots,
so service bind/reconnect cannot replay a stale button. Panel blanking feedback 3
(1 = blanked) and Android screen feedback 168 (1 = on) jointly control video
visibility; either off observation detaches video while audio/session survive.
Display settings submits native panel-off command 16 `[1]`, without replacing
the page or reducing window brightness. MainServer owns hardware-key wake; touch
wake and physical panel/backlight behavior still need headunit acceptance.
MCU power state 1 stops a
phone attempt on power-off and re-reconciles the remembered choice on wake. Volume,
Home, Back and the working fascia volume knob remain with the headunit.

## Factory CarPlay parity audit (11 October 2026)

Compared against the extracted installed `com.syu.carlink` 2.25.1023.1625
(2125102316) and this CC3L's `lsec.carplay.rc`/`cps.sh`. This is a source comparison;
it does not establish successful phone sessions or exhaust every OEM feature.
The init service is `disabled`/`oneshot`. Boot/property triggers launch it; the
factory Java frontend supplies runtime missing-Binder/death supervision. Its
wrapper waits for the installed factory package's library directory, then runs
the native binary without a restart loop. Keep the factory packages installed.

Matched protocol behavior: missing-Binder property edge and 20/800 ms timing
(`f.c.run`); listener transaction 3 and Binder-death notification (`f.c`);
Bluetooth identity `226`; wireless notification `109=1`; hotspot-control bundles;
network handoff `225` then 800 ms then `200 [1]`; wired `200 [0]`; audio-off property;
external FYT Bluetooth on this CC3L. Crown always uses 5 GHz for projection, on a
channel legal in the head unit's current Wi-Fi country.

| Current parity / deliberate difference | Behavior |
| --- | --- |
| Receiver supervision | Factory property edge, 20/800 ms timings, death notifications and indefinite readiness supervision are implemented independently of phone attempts. |
| Existing sessions and driver side | Live native state is adopted without duplicate start or receiver reinitialization; idle initialization uses CAN 7/1003 for driver side. Fresh initialization supplies command 213 with a Home label and generated local Home icon; factory fullscreen geometry is replaced by Crown's climate viewport. |
| AP country/channel | Projection never changes the Wi-Fi country. It reads the head unit's current country (set from Launcher settings → Wi-Fi region, default United States), always uses 5 GHz, keeps the factory preferred channel when it is legal there without radar detection, and otherwise uses channel 36. |
| Bluetooth | All discovered incoming control prefixes and outgoing Android-bridge states/data are implemented for this APK; CC3L external FYT transport remains native-owned. |
| Keys/screen/power | Recovered native key mappings are forwarded; screen-off preserves audio; power wake reconciles the preferred phone mode. Volume is not duplicated. |
| Audio | Factory mixer/focus routes and three-second route-release grace are implemented. FM remains selected during navigation instead of copying the factory's possible source/UI takeover. |
| Metadata/Home | Native metadata/readiness and Home return are decoded. FYT media publication plus a dedicated Now Playing page support leaving projection without stopping it. |
| Phone advice and native event envelopes | Phone capability states produce factory-equivalent advisories without taking ownership or extending deadlines. Notification 105 dispatches recovered wireless, hotspot, Bluetooth, Home and USB actions; unknown 105/106 events retain numeric diagnostics only. |
| Firmware publication and wired preflight | Detailed call states (170), transport/link status (182), projection-family and shared media properties are published with latest-status replay on toolkit reconnect. Wired-only 227 checking matches the factory normalization and gate. |
| Retry policy | After established wireless CarPlay fails, recoverable retries share a 30-second window, then pause and restore ordinary Wi-Fi. Initial connection and Android Auto retain selected-mode retries. Capability failures and unclean ownership require resolution instead of blind takeover. |

Source identity: installed factory APK SHA-256
`65c970a06013ec5515b4361116c16f0759b7f32bb8ac9e5669d3b11c2a94570e`;
extracted `classes4.dex` matches its APK member exactly (SHA-256
`2e4b898021e7768a0cf629a2c84059d11ad44dcccdc9e6fe0106fbfde8515476`).
REA Android package inspection reported a missing caller-supplied JADX MCP JAR;
existing matching JADX decompilation was reused. This ledger is static evidence,
not an observation of phone/hardware execution.

### Remaining protocol and firmware details

Native `$CarPlay.PhoneCpState` values -2, -1 and 0 show advice for interrupted
communication/reconnection, unsupported iOS, and checking the phone's Bluetooth
settings. Other explicit values clear the advice. The factory resource name
`iphone_signal_low_layout` is misleading: its text describes a communication
exception, not verified weak Wi-Fi signal. Crown shows the advice in its immutable
status snapshot, a deduplicated notification and the phone-selection page. Advice
does not mark connected, request teardown, or count as progress. If negotiation
subsequently expires, its failure retains the useful phone advice.

Notification 105 is a structured factory event envelope rather than merely a log:
code 3/value 1 requests wireless connection; code 4 values 10/11/12/14/16/17 request
Home, Bluetooth open/close/cut and hotspot open/close; code 7/value 1 enters the
eligible USB path. All use the existing coordinator and ownership checks. Code
4/value 15 reasserts video visibility only for an already visible, connected
guidance session; it cannot take FM's source or bring projection over Home.
Notification 106 has no recovered action subscriber. Unknown events carry numeric
metadata only; supplied diagnostic strings are discarded and never logged.

Fresh idle configuration supplies command 213 after 218 and before 214/219:
`Home`, an app-generated 180×180 local PNG pathname, then width and height.
PNG creation and command errors produce sanitized warnings and essential receiver
initialization continues, matching the factory's best-effort logo handling.
Existing sessions retain their negotiated branding. The native process's actual
access to this PNG and its appearance on the phone remain hardware checks.

[Firmware status evidence and compatibility limits](projection-firmware-status.md)
documents call-state clamping, all four 182 transport modes, both shared-media
property inputs and toolkit reconnection. Size properties are read-only factory
configuration inputs and are left untouched. The separately captured MainServer
has package-identity-dependent family resets; applicability to the installed
firmware is unverified. Crown does not impersonate the disabled OEM frontend or
force source 10 to work around them.

### Bluetooth control state machine

`sys.fyt.bluetooth_type == 0` selects Android Bluetooth; other types retain the
native external FYT path. Incoming `_btcmd` prefixes `AT#SP` open the current
bonded phone's bridge, `AT#SH` close it, and `AT#CD` request the FYT cut operation.
The factory UUID is `00000000-deca-fade-deca-deafdecacafe`; SDP also accepts
`fecacade-afde-cade-defa-cade00000000`. UUID validation prevents selecting arbitrary
paired Bluetooth devices.

For Android Bluetooth, identity advertisement emits `IB`, `US`, each advertised
UUID as `UU` plus its uppercase hyphenless form, then `UE`. Disconnect emits `IA`.
RFCOMM connection emits `SV`; closure/EOF emits `SS`. These states go to native
command 229 as `PersistableBundle("_btcmd")`. Native notification 111 writes exact
bytes to the bridge; received bytes go to command 230 as length plus byte array.
Connect/read/write jobs are generation checked, close stale sockets, and enforce a
15-second connect deadline. Identifiers and bytes never enter Crown logs.

The FYT cut path uses module 2 command 13 `[1]`, with the current phone address in
its factory multi-device form when feedback 62 selects multi-device operation.
Release uses 13 `[0]` or multi-device 24 with the factory empty-string payload.
Explicit Bluetooth selection, phone teardown and service shutdown close/release
owned bridge work. Unknown prefixes report an explicit capability error.

Sources: factory `f.e`, `j.a`, `j.b`, `c.b`, `c.i`, and `CarLinkService`; outgoing
binary payload framing is additionally exercised with real Android Parcels.

### Audio state machine

Entertainment selection (FM/Bluetooth/projection) is independent of temporary
navigation, voice and call channels. Sets of active channels prevent one channel
ending from prematurely releasing another. Focus priority is call/voice, then
guidance, then projected entertainment. A prompt never changes the chosen source.

| Input | State/effect |
| --- | --- |
| Native 107 > 0 / 0 | Add/remove projected call; FYT 0/159 on/off, transient speech focus, restore the chosen source on call end without playback commands. Independently publish detailed state 1/2, otherwise 0, with FYT 0/170. |
| Native 108 == 1 / other | Add/remove voice; FYT 0/156 on/off and transient speech focus. |
| Audio low 12 bits 0/1 | Native media-audio/mixing off/on. Selected projection uses OEM SYSTEM/MAY_DUCK and 157. Actual repeat on callbacks repost 157; off rearms the factory 3s release. Unselected media does not take FM. |
| Audio low 12 bits 2048/2049 | Playback status off/on. Publish recovered media status; do not request guidance focus or write 157. |
| Navigation/selected projected media begins | Cancel release timer and enable 157 immediately. Enable headunit navigation mixing if previously disabled so FM is attenuated rather than silenced. |
| Last navigation/selected media ends | Release guidance focus immediately; release 157 after the factory three-second grace. A new prompt cancels that release. |
| Radio selected | Pause native continuous CarPlay media with 216 `[0]`; retain prompt/voice/call handling and the phone session. |
| Teardown/cancel | Clear channels and cancel the grace timer; release all owned focus/mixer routes immediately. |

Factory firmware mixer exclusions (`8830`, `persist.lsec.cp.audiooff`,
`persist.lsec.cp.nomix`) are respected. Native/physical amplifier audibility is
still a hardware validation item; Android focus alone was insufficient evidence.

The factory observer labels are misleading: media field `f922y` uses observer
branch 10 and drives 157 immediately on / three seconds off. Navigation field `A`
uses branch 0, writes `sys.carlink.7731_cp_media`, and can select source 10/open its
UI. The factory suppression flag `B` is **now-playing readiness from 113 kind 2,
not Siri activity**. Crown preserves explicit navigation processing to meet FM
mixing, instead of reproducing that suppression/source takeover. Sources:
`f.e`, `c.x`, `CarLinkService` observer subscriptions/constants and `com.syu.carlink.a`.

Android Auto guidance, system/assistant and media callbacks feed the same channel
policy. Its media-only focus gate disables continuous media when FM is chosen,
while retaining guidance/system streams; actual GAL class linkage is tested.

### Now Playing and Home

Native 113 kind 1 carries a direct PersistableBundle; kind 2 signals metadata
readiness. Partial title/artist/album, artwork, duration/elapsed, playback,
shuffle/repeat updates merge into an immutable session snapshot. Metadata is also
published through factory FYT module 0 command 23 fields for existing OEM media
consumers. Disconnect clears the snapshot and published metadata.

Home's connected-phone tile opens a dedicated **CarPlay Now Playing** (or Android
Auto Now Playing) page modeled on Bluetooth Audio. Artist/title/album, bounded
local artwork with fallback, elapsed/duration, previous/play/pause/next, Open
CarPlay and Home are available with the unchanged climate strip. Returning Home
or opening other pages detaches video without disconnecting the session. Native
101 returns directly to Home; Android Auto native video-focus return does likewise.

## Android Auto sequence

Wired startup responds to USB attach and permission results. Android accessory
switching preserves the session choice across detach/re-enumeration, and has a
10-second re-enumeration deadline. Permission denial fails immediately and can be
retried explicitly. Session callbacks establish progress and connection.

Wireless discovery uses the external FYT serial device on the CC3L or the existing
RFCOMM listener elsewhere. Only a response from the selected Bluetooth peer with
successful discovery status and a compatible 4.x version can claim wireless
ownership. The advertised band matches the planned AP band. A valid Android Auto
claim cancels a pending CarPlay start, including negotiation before connection.
The adapter stops CarPlay and waits for confirmed native idle before advertising
Android Auto credentials. Unavailable optional discovery infrastructure cannot
abort an otherwise eligible CarPlay attempt.

Actual network readiness opens the TCP listener. Accepted peers must belong to
its subnet. TCP acceptance and verified protocol responses are progress
milestones; the session/video callback establishes connected. The eight-second
start-message retransmission is an explicit timer based on the last start message,
so incoming pings cannot postpone it. Connection or cancellation cancels it.
GAL teardown waits for native session retirement before releasing ownership.

## Privileged deployment

Crown needs `NETWORK_STACK`, `TETHER_PRIVILEGED`, `WRITE_SETTINGS`,
`OVERRIDE_WIFI_CONFIG`, and accessible Android 8–11 hidden SoftAP/tethering APIs.
On Android 10, `NETWORK_STACK` is **signature-only**: a privileged-app allowlist
cannot grant it. The APK must use the matching platform signing certificate.
The manifest declarations alone do **not** grant access. There is no runtime
dependency on ADB, and `pm grant` cannot supply signature permissions.

This CC3L's actual framework certificate matches the public AOSP Android 10
development platform certificate (SHA-256
`c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8`).
The signing helper checks the connected device's framework certificate before
signing; it is specific to firmware using this certificate. The car runs the
non-debuggable release build, platform-signed. Future CC3L updates must retain
this signing identity:

```sh
python3 scripts/sign-cc3l-apk.py --serial HEADUNIT
python3 scripts/setup-launcher.py --serial HEADUNIT --verify-projection \
  --apk android/app/build/outputs/apk/platform-release/Crown-platform-release.apk
```

`setup-launcher.py --apk` installs with `adb install --no-streaming -r`,
compiles Crown ahead of time (`cmd package compile -m speed -f`), restarts it and
runs the read-only check below. Probe sessions need the debug build: sign it with
`sign-cc3l-apk.py --serial HEADUNIT --variant debug`, install
`android/app/build/outputs/apk/platform-debug/Crown-platform-debug.apk` with
`adb install --no-streaming -r`, run the probes, then reinstall the release build
with the command above.

The initial debug-to-platform signing change required app-data backup, reinstall,
and restoration. Platform-signed updates use `-r` and preserve data, in either
direction between the debug and release builds: both share the package,
certificate and `versionCode`.
Android 10's tethering implementation checks `WRITE_SETTINGS` when no carrier
provisioning app is configured; missing access can appear as unsupported tethering.
Saved AP configuration reads/writes separately require `OVERRIDE_WIFI_CONFIG`.
The capability check reports these prerequisites explicitly.

Run the read-only check after installing/provisioning the APK:

```sh
python3 scripts/setup-launcher.py --serial HEADUNIT --verify-projection
```

Normal setup runs that same check before changing Home or disabling the stock
frontend. The DUMP-protected provisioning receiver verifies framework capability
without switching Wi-Fi. An ordinary sideload/emulator fails with an actionable
setup message. There is no local-only hotspot fallback.

The controller preserves valid saved SSID/password and writes WPA2/CCMP settings.
**Launcher settings → Wi-Fi region** (default United States) sets the head unit's
Wi-Fi country for all Wi-Fi. Android 10 keeps it in memory, so Crown applies it when
its projection service starts at boot and whenever the setting changes. Projection
never changes the country: it reads the current one, picks a 5 GHz channel legal there
(36–48 for countries outside the list) and always configures the projection AP for
5 GHz. `CONNECTIVITY_INTERNAL` permission provides country-code access.
Android 10's `is5GHzBandSupported()` reads the ordinary Wi-Fi interface and reports
false whenever ordinary Wi-Fi is off, which is the state Crown keeps between
projection attempts, so the band is not derived from it. The factory
`persist.lsec.carlink.apband` preference is not consulted. If the AP cannot start on
5 GHz, Android rejects the start and the attempt fails instead of moving to 2.4 GHz.
Each region lists its 5 GHz channels that need no radar detection (DFS): 36–48
everywhere, plus 149–165 in the United States, Canada, Mexico, China, Hong Kong,
Singapore, Australia and New Zealand, and 149–161 in South Korea.
`syu.wifi.apChannel` is retained when it is in that list; otherwise Crown uses the
region's first channel, 36. The settings row shows the region and resulting channel.
A region change applies when the next hotspot is created. Both projection adapters
use the resulting saved configuration. An existing native session keeps its adopted
hotspot until reconnect.

The Android 10 contracts used here are documented in the primary framework source:
[WifiManager SoftAP and saved configuration](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-10.0.0_r1/wifi/java/android/net/wifi/WifiManager.java)
and [ConnectivityManager tethering callbacks and broadcasts](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-10.0.0_r1/core/java/android/net/ConnectivityManager.java).
The tiny callback subclass uses a compile-only framework contract; framework stubs
are not packaged in the APK.

## Drive diagnostics

The projection service writes timestamped logs to `projection-logs` in its app
external-files directory, normally
`/sdcard/Android/data/dev.crown.headunit/files/projection-logs`.
If external storage is unavailable, it uses the app's internal files directory.
`diagnostics-storage external=true|false` records the destination.
The current file and three rotated files each hold up to 2 MiB. Logging uses a
bounded queue and a background writer; queue overflow is counted in
`diagnostics-dropped`.

Open **Launcher settings → Diagnostics → Save log snapshot** to preserve the
current buffer. The writer flushes all queued events preceding the request and
copies the current and rotated files into `projection-logs/snapshots/<timestamp>/`.
Recording continues, and later rotation leaves saved snapshots unchanged.
Each tap creates a separate snapshot. Saved snapshots remain until manually removed.

Logs include connection attempts, native audio/voice/call events, audio-focus plans
and changes, mixer routes, configured Wi-Fi band/channel and Wi-Fi region.
The configured channel comes from Android's hotspot configuration.
Every ten seconds during an active attempt, `process`, `system-cpu` and `network`
samples record CPU, memory and available interface traffic/error/drop counters.
Idle sampling runs every five minutes. `network-counters` names the available
source and `network-interfaces` lists the interfaces. App-UID traffic is explicitly
scoped to Crown when system interface counters are unavailable.

`Video stats` aggregates packet sizes, local-socket read waits, decoder input waits,
queued/presented buffers, surface changes and decoder failures over ten-second
windows. `readMaxMs` includes waiting on the phone, Wi-Fi and factory receiver;
`inputWaitMaxMs` measures the decoder side. `pending`/`pendingMax` count frames
queued to the decoder that its callbacks have not yet presented. Windows close
on the next packet or socket closure, so a blocked read delays its summary. Audio
underruns inside the factory receiver require that receiver's own diagnostics.

Messages use numeric state and timing fields. Credential and phone-identity
payloads are excluded, and persistent logs redact network addresses.

## Deadlines and recovery

| Deadline | Behavior |
| --- | --- |
| Hotspot preparation | 15 seconds from actual preparation |
| Phone negotiation progress | 60 seconds without a new phase/verified milestone |
| Negotiation cap | 120 seconds per attempt, independent of progress resets |
| Accessory re-enumeration | 10 seconds |
| Ordered teardown | 10 seconds; unclear ownership abandons automatic retry |
| CarPlay start/open cooldown | 10 seconds |
| CarPlay configuration-to-start delay | 800 ms |
| Android Auto start retransmission | 8 seconds until connected/canceled |
| Established wireless CarPlay recovery | 30 seconds shared across retries; final teardown retains its separate allowance |

Duplicate callbacks and diagnostics do not extend progress or recovery deadlines.
Recovery stops discovery/session work, confirms native shutdown and releases the
owned AP. Ordinary Wi-Fi stays disabled between retry attempts. After an
established wireless CarPlay connection fails, retries share one absolute
30-second window; reconnecting successfully clears it. Expiry pauses recovery,
finishes teardown and restores ordinary Wi-Fi. Unchanged inputs, native wireless
request echoes and disappearance/reappearance of the same phone identity cannot
restart paused recovery. Explicit Retry, selection off/on, a different phone,
a physical Bluetooth reconnect or wired attachment can resume it.

Initial connection and Android Auto retain recoverable retries while selected.
Bluetooth selection, final cancellation and capability/ownership failures restore
the original Wi-Fi state and routing. Capability/ownership failures retain the
failed phase and offer RETRY. Recovery does not force playback. Native
`PhoneCpState=-2` reports a communication problem without identifying whether
the user intentionally disconnected.

Originally disabled Wi-Fi remains disabled. An enabled-Wi-Fi recovery marker is
persisted until enabled is observed, including cancellation while disable is in
flight. Native teardown timeout never authorizes a new owner; explicit retry must
first establish clean ownership.

## Verified evidence and remaining validation

The JVM test suite (452 tests passing) exercises all four successful transport paths, command sequencing,
duplicate/stale/out-of-order events, wired arbitration, explicit cancellation,
calls, AP/native transport loss, deadlines, indefinite clean retries, cooldowns, failed teardown,
and originally enabled/disabled Wi-Fi restoration.
Receiver-supervision regressions additionally cover factory property order and
20/800 ms timing, stop/uninitialize/100 ms settle/configuration order, busy receiver
protection, command-specific failures, repeated absence without the old startup throttle, existing
receiver preservation, cancellation during lookup, disabled/alternate modes,
denied Binder/property access, Binder death, start cooldown and explicit Retry.

Representative virtual-clock traces:

- Missing native receiver: lookup absent → property `0` → 20 ms → property `1` →
  recheck 800 ms later. A still-missing Binder repeats the edge; an available Binder
  receives no startup property writes. Rechecks do not reset the 60-second deadline.
- Binder death after wired start at time 0: clean teardown → rebind at 800 ms →
  receiver ready; no second `200` before 10,000 ms. Further recoverable deaths keep
  reconnecting; explicit Bluetooth selection cancels the phone attempts.
- Initialization: `201 [0]` → `220` → 100 ms settle → idle check `215` → `218` →
  best-effort `213` → `214 [1]` → `219` → `223 [0]`. A still-busy receiver fails idle verification
  without sending viewport configuration.
- CarPlay wireless: receiver ready → `109=1` → owned AP ready → configuration
  effect (`225`) → no start at 799 ms → one `200 [1]` at 800 ms. Duplicate readiness
  replaces the timer and never adds a second start.
- No hotspot readiness: PREPARING_WIFI at 14,999 ms → STOPPING at 15,000 ms → clean
  release → RETRYING → attempt 2. Further clean failures keep retrying; Bluetooth
  selection stops that loop and restores Wi-Fi.
- Negotiation: a distinct milestone resets the 60-second deadline; a duplicate
  does not. Two late, distinct milestones still cannot exceed the 120-second cap.
- Unsuccessful teardown: STOPPING → FAILED after 10 seconds; no automatic retry.

Run the reproducible emulator check:

```sh
python3 scripts/verify-projection-coordinator.py --install
```

[Recorded emulator results](projection-coordinator-emulator-results.json) cover all
nine phases, immediate Retry feedback, interactive unchanged climate controls,
real Parcel/Binder framing for 105/106/109/bundles/111/113, detailed call states,
phone-advice fixtures, receiver command order, branding 213, wired 227 including
its unsupported fallback, Bluetooth-info 226 readiness replay, and driver-side/229/230 payloads,
the dedicated Now Playing page and direct Home return, callback-class linkage, clean provisioning-receiver rejection and missing
privileged capability rejection with unchanged Wi-Fi. Preview phases are UI
fixtures; they do not imply successful phone negotiation. Existing Android Auto
engine emulator evidence remains separate in [android-auto.md](android-auto.md).
The [post-refactor Android Auto regression](android-auto-coordinator-regression.json)
passed JNI startup, compatible-version verification, Wi-Fi endpoint registration,
native TCP exchange, metadata/key linkage and the media-only focus gate retaining
guidance; it did not connect a phone.

The separate [CC3L hotspot probe](projection-hotspot-cc3l-results.json) passed
privileged AP/tether/interface readiness, clean teardown and restoration of
initially enabled ordinary Wi-Fi on 11 October. It ran under the earlier band policy
and recorded 2.4 GHz channel 1.
It did not connect a phone or verify native CarPlay Binder/property access after
platform signing.

Required CC3L validation remains: wired/wireless iPhone and Android phones; cold
boot and remembered autoconnect; repeated Bluetooth/projection selection; Wi-Fi
initially enabled and disabled; USB permission denial and accessory switching;
AP loss, native Binder death, calls during negotiation; disconnect/reconnect;
and sleep/wake. Validate privileged API acceptance **and actual readiness**, audio,
voice, navigation and viewport behavior. The emulator results claim neither
physical headunit/phone sessions nor privileged AP success.


### Audio focus correction (11 October 2026)

The user confirmed wireless CarPlay connects after the Bluetooth identity replay
fix, but music cuts while CarPlay stays connected. Factory `f/c.m()` owns full
STREAM_MUSIC/GAIN across native audio 0/1 changes; `CarLinkService` branch 10
separately requests STREAM_SYSTEM/MAY_DUCK for those signals. Crown had conflated
this temporary owner with navigation and never acquired full music focus.

Crown now holds full music ownership for connected, selected CarPlay independently
of the temporary signals, while retaining separate auxiliary, guidance, and
VOICE_CALL/TRANSIENT speech focus. Full ownership ends on source departure or
disconnect; Android Auto retains its GAL music owner. The native-off immediate
auxiliary release and 3-second mixer grace are unchanged. Focus gain never sends
an unconditional Play command. Focus callbacks check attempt and request identity.
Signal changes and focus requests/results/releases/changes are logged without
phone identifiers or credentials. The new 207-test suite passes; physical audio
stability remains unverified until the signed update is installed and tested.

13 October correction: the factory native listener sends 0/1 to LiveData y,
observed by H (selector10), which controls temporary mixing. It sends2048/2049
to LiveData A, observed by N (selector0), which publishes playback status and
performs guarded source/status handling, without directly writing157. Crown
previously misclassified2049 as navigation-on; a later0 could not release157.
The periodic20s lease refresh experiment was withdrawn. Preserve native repeat
callback behavior and the60s backend failsafe rather than sustaining false
navigation state. See carplay-loudness-source-results.json and the state probe.
