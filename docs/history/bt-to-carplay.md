# Bluetooth audio → wireless CarPlay: October 10 implementation

Superseded on October 11 by the [event-driven coordinator](../../android/docs/projection-coordinator.md).
The polling/local-only flow below is historical test evidence, not the current implementation.

This documents the code currently installed on the CC3L, following the October 10,
2026 live tests. It describes what the launcher actually does, not an idealized
connection flow. Wireless CarPlay has connected successfully, but automatic
connection, repeated mode switching, and recovery are **not yet reliable**.

## The two uses of Bluetooth

Bluetooth audio uses the headunit's FYT Bluetooth module. Wireless CarPlay also
starts over Bluetooth, but uses it to authenticate the phone and negotiate a Wi-Fi
connection. CarPlay video and its projection session subsequently use the
headunit's hotspot. Choosing CarPlay pauses Bluetooth music; it does not explicitly
unpair or disconnect the phone's Bluetooth link.

Ordinary Wi-Fi means the headunit joining a router. Projection Wi-Fi means the
headunit hosting an access point for the phone. Live testing showed that ordinary
Wi-Fi must be explicitly disabled before starting our projection hotspot on this
headunit. A hotspot existing or a phone joining it does not prove CarPlay connected.

## Flow after pressing PHONE PROJECTION

```mermaid
sequenceDiagram
    participant U as User
    participant L as Launcher UI / MediaRepository
    participant P as ProjectionService
    participant W as Android Wi-Fi
    participant N as Factory CarplayServer
    participant I as iPhone
    U->>L: Select PHONE PROJECTION
    L->>L: Check permissions/call state; remember projection mode
    L->>L: Pause BT music; select FYT audio source 10
    L->>P: Resume session; record connection requested
    L->>U: Show CONNECTING immediately
    P->>N: Locate/recover receiver; register listener
    P->>N: Configure 1280×632 viewport and RHD
    P->>N: Supply local Bluetooth identity (226)
    P->>W: Disable ordinary Wi-Fi; wait for disabled state
    P->>W: Reserve local-only hotspot
    W-->>P: AP started; provide configuration
    P->>N: Supply AP configuration (225)
    P->>N: Start wireless CarPlay (200 [1])
    N->>I: Bluetooth/iAP2 negotiation and authentication
    I->>W: Join projection access point
    I->>N: Establish Wi-Fi projection session
    N-->>P: Connection state 4; audio/video
    P->>U: Display decoded CarPlay video; retain climate strip
```

The last four arrows describe the successful path. The launcher currently has no
complete timeout/recovery state machine enforcing their completion.

### 1. Accept the user's selection

`MediaPages.chooseCarPlay()` rejects a source change during a call. For wireless
projection it requests microphone and location permissions if missing. The system
location switch is checked later by the hotspot controller. On Android 12+ there
is also a Bluetooth permission branch; the actual CC3L runs Android 10.

If both USB and Bluetooth identities are present, the UI may first ask whether
they represent the same phone. A USB Apple computer is excluded from iPhone
projection detection.

`MediaRepository.choosePhone(CARPLAY)`:

- Records the current session choice and saves it by Bluetooth address, USB
  identity, or an explicitly associated identity when available.
- Selects FYT audio source **10** using module **0**, command **0**, `[10]`.
- Pauses Bluetooth music through module **2**, command **3**; leaves native radio.
- Starts/resumes `ProjectionService` with `resumePhone=true`.
- Navigates to the projection page.

This switches the audio source **before** a working CarPlay session exists. Silence
while connecting can therefore occur even though Bluetooth remains paired.

### 2. Start the coordinator and update the UI

The service records `connectionRequested=true` and publishes a preparation event.
Its start handler sets `sessionRequested=true` and resets the start cooldown.
`ProjectionHostView` immediately shows CONNECTING, including while native state is
still zero. It attaches its video surface to the service.

The coordinator runs on one worker with a **2-second fixed delay after each tick**.
This is not a hard two-second deadline: a blocking native call can delay the next
tick. Wi-Fi callbacks run on Android's main thread, then post configuration back to
the worker.

### 3. Choose and prepare the receiver

The stock Java package `com.syu.carlink` must be disabled-user. Its installed native
libraries and `CarplayServer` service remain dependencies. The launcher is replacing
the frontend, not implementing Apple's protocol itself.

The worker examines USB and remembered phone mode. A genuine USB iPhone takes the
wired path, command `200 [0]`. Wireless Android Auto discovery can also listen; it
only takes projection ownership after a verified Android Auto negotiation. Without
such a claim, the CarPlay path proceeds.

The CarPlay client obtains the `CarplayServer` Binder. If absent, it requests the
factory restart sequence: `sys.fyt.carplay=0`, wait **20 ms**, then `=1`, provided
factory projection is enabled and `sys.lsec.cp.mode=normal`. Restart attempts are
limited to one per **10 seconds**. The next worker tick attempts lookup again.

Once bound, it registers its listener with Binder transaction **3** and sends
`201 [0]` to stop an abandoned session. When native state is idle and configuration
has not been applied, it opens the abstract video socket `/proc/mysocket` and sends:

| Native command | Purpose |
| --- | --- |
| `201 [0]` | Stop previous session before configuration |
| `220` | Uninitialize receiver |
| `218` | Set 1280×632 display/viewport, physical dimensions, 25 FPS |
| `214 [1]` | Right-hand-drive configuration |
| `219` | Initialize receiver |
| `223 [0]` | Initial day appearance; later follows illumination feedback |
| `210 [3]` / `[2]` | Display surface attached / detached |

These are native CarPlay Binder commands, **not FYT Toolkit module commands**.
Their Binder transaction ID is `(command << 8) | 2`.

### 4. Transfer the headunit's Bluetooth identity

The FYT Bluetooth module supplies local name and MAC in feedback **15** and **14**.
When both are available, the launcher sends native command **226**, with the local
name and MAC as strings. This is the headunit's identity, not the phone's name.

The start gate uses `bluetooth.linked`: the FYT module is available and phone phase
is one of `2,3,4,5,7`. A2DP/music feedback `34 == 2` is a separate condition and is
not required by this start gate. There is currently no explicit gate requiring
successful command 226 before starting the session.

### 5. Switch Wi-Fi and create the hotspot

`WirelessHotspot.ensure()`:

1. Reuses an existing reservation if present; otherwise checks location permission
   and the Android location switch. New attempts have a **15-second cooldown**.
2. If ordinary Wi-Fi is enabled, remembers that it should be restored and calls
   `WifiManager.setWifiEnabled(false)`.
3. Polls every **100 ms**, for roughly **4 seconds**, until the Wi-Fi state is
   `WIFI_STATE_DISABLED`. A rejected request or timeout publishes an error.
4. Calls `startLocalOnlyHotspot()`. Android supplies the AP configuration in its
   asynchronous `onStarted` callback.
5. Extracts SSID/password and hidden band/channel fields. Sends native **225** with
   integers `[channel, 2, band]` and strings `[SSID, password]`; `2` is WPA2.
6. Marks `wirelessReady=true` if the native handoff returns a nonnegative result.

There is **no timeout for a hotspot request that never calls back**. Readiness means
Android returned a reservation and native accepted configuration; it does not mean
a phone associated, obtained an address, or reached the receiver.

The sideloaded APK compiles against API 35 but targets API **28** so Android 10's
legacy ordinary-app Wi-Fi toggle is permitted. This is deliberate compatibility
for the headunit, not Google Play distribution. No root or ADB command is intended
for each connection. The framework behavior is described in the
[WifiManager contract](https://developer.android.com/reference/android/net/wifi/WifiManager#setWifiEnabled(boolean)).

### 6. Ask the native engine to connect

Native **200 `[1]`** is sent only when all these conditions hold:

- Projection mode is selected and no call is active.
- Receiver configuration has completed and native state is **0**.
- No genuine USB iPhone is detected.
- `wirelessReady` is true and FYT reports the Bluetooth phone linked.
- More than **10 seconds** have elapsed since the last start attempt. Selecting
  projection explicitly resets this cooldown.

The native engine handles the Bluetooth/iAP2 exchange and subsequent Wi-Fi session.
Observed native logs establish **1 = starting/connecting**, **2 = authenticated**,
and **4 = connected**. State **0** is idle/disconnected. This investigation has not
established the precise semantics of state 3, so it should not be given an invented
stage name.

Live captures showed Bluetooth authentication, the phone reporting CarPlay enabled,
and a Wi-Fi client joining the AP while video still did not start. The receiver
listened on port **7000**, and the hotspot used **192.168.43.1**. Those are observations
from these captures, not hardcoded launcher addresses or a guarantee of success.

### 7. Display video and route audio

Receiver state **4** hides the connection overlay. H.264 packets arrive over the
local video socket and are decoded to the attached surface at 1280×632. An 88px
climate row remains outside that negotiated viewport. The UI currently trusts state
4; it does not wait for the first successfully rendered frame.

When projection owns the selected source, the app selects FYT source 10 and requests
media audio focus. Native audio notifications also manage navigation ducking,
voice, and calls. Connection callbacks do not override an explicitly selected radio
or Bluetooth source.

## Switching back to BT AUDIO

`choosePhone(BLUETOOTH)` remembers BT mode and selects FYT source **3**. It releases
projection audio focus and invokes `stopSession()`:

- Sets `sessionRequested=false` and `connectionRequested=false`.
- Releases the hotspot, clears wireless readiness and cached network configuration.
- Posts worker cleanup for Android Auto discovery/session and native **201 `[0]`**.
- Resets the start cooldown.
- If this hotspot controller switched ordinary Wi-Fi off, requests Wi-Fi on after
  **300 ms**, or **600 ms** when cancellation occurred during Wi-Fi disable.

The delay is not an acknowledgement that hotspot teardown completed. The restore
callback is cancelled if a newer hotspot generation supersedes it. The restore flag
is held only in memory and cleared when Android accepts the enable request; actual
router reconnection is not awaited. Process death can lose the original Wi-Fi state.

The native client/configuration/video socket are normally retained for reuse. This
path does **not** explicitly reconnect A2DP or resume Bluetooth playback. Selecting
BT source and successfully restoring BT audio connectivity are different things.

## Automatic connection and why it can appear stuck

Remembered projection mode can allow startup connection without pressing a button:
the service starts with the launcher, its session is initially requested, and ticks
can proceed once the Bluetooth address resolves to a saved projection choice.
However, this is polling with several independent flags, not a reliable connection
state machine. Selecting BT intentionally stops attempts until projection is
selected again. A Bluetooth arrival does not itself select CarPlay audio.

The launcher also sends FYT module **0**, command **166 `[0]`** when the system module
connects, suppressing the stock wireless automatic-connect behavior so the two
frontends do not compete. The replacement therefore has to provide the complete
reconnect behavior itself; it cannot assume the disabled OEM frontend will do it.

| Current gap | Consequence |
| --- | --- |
| No CarPlay phase watchdog | States 1/2 can persist indefinitely. The start condition requires state 0, so the 10-second cooldown does not recover those stalls. |
| `connectionRequested` remains true until explicit stop | CONNECTING can stay visible at state 0 or after an error. It proves intent, not ongoing progress. |
| Only four setup-error prefixes are shown in the overlay | Native/Binder, AP callback, and network-handoff failures can be logged while the UI still says CONNECTING. |
| No hotspot callback deadline | `pending=true` can block further AP creation indefinitely if Android never calls back. |
| Restore/teardown use delays and separate threads | Rapid BT ↔ projection changes can overlap native stop, AP release, and Wi-Fi restoration. There is no single transaction coordinating them. |
| Wi-Fi restore state is not persisted | App termination/update can leave Wi-Fi off with no remembered restoration obligation. |
| No Bluetooth-identity acknowledgement gate | Starting before usable identity feedback is possible. Its role in observed failures is unproven. |
| AP cache identity excludes password | A changed password with identical SSID/channel/band would not trigger a new 225 handoff. Not established as the cause here. |
| Native control notifications are incomplete | `$CarPlay.WifiApCtl`, `$CarPlay.PhoneCpState`, and `$CarPlay.ConnectState` are logged, but only `$CarPlay.AudioState` is acted on in the bundle callback. Alternate BT write notification 111 is explicitly unimplemented. Their necessity on this box remains to be established. |
| No explicit discovery-daemon lifecycle management | `ilink`/`lmdnsd` was started manually during diagnosis. Adding it alone did not fix the stall; cold-start dependency is still unverified. |

A failed Binder call triggers a reset of client, ownership, configuration, AP, and
video socket **only if a subsequent state query also fails**. A responsive receiver
that simply stops progressing is not reset. Manual Wi-Fi manipulation may repair
an AP/STA transition or force native/network state to change, but the present
captures do not prove which of these is responsible for every intermittent failure.

## What is verified, and what remains open

Verified: stock wireless CarPlay connected; our app also connected after ordinary
Wi-Fi was explicitly disabled first; the updated app contains that disable/wait/AP
sequence and was installed. The user subsequently reported intermittent automatic
connection and mode switching. This supersedes any earlier suggestion that wireless
connection is fully solved.

Not verified: reliable cold boot autoconnect, repeated BT ↔ CarPlay cycles, Wi-Fi
restoration on every exit, recovery from a stuck authenticated receiver, and whether
all native network-control notifications must be implemented on this CC3L.

The next implementation should have explicit phases with deadlines: stop old
session → release old AP → disable STA and confirm → start AP and confirm → provide
identity/network → request native connection → authenticate → establish Wi-Fi →
render video. It should record the last confirmed phase, bound retries, serialize
cancellation/teardown, and persist Wi-Fi ownership. A stage timeout should stop and
reset the attempt before retrying, rather than leave CONNECTING indefinitely.

## Source map

- [Phone selection and source ownership](../../android/app/src/main/java/dev/crown/headunit/media/MediaRepository.kt)
- [Link Phone UI and permissions](../../android/app/src/main/java/dev/crown/headunit/ui/MediaPages.kt)
- [Coordinator, start gates, and callbacks](../../android/app/src/main/java/dev/crown/headunit/projection/ProjectionService.kt)
- [Wi-Fi switch, hotspot, and restoration](../../android/app/src/main/java/dev/crown/headunit/projection/WirelessHotspot.kt)
- [Native Binder command serialization](../../android/app/src/main/java/dev/crown/headunit/projection/NativeProjectionClient.kt)
- [Factory native service recovery](../../android/app/src/main/java/dev/crown/headunit/projection/NativeProjectionStartup.kt)
- [Native notification parsing](../../android/app/src/main/java/dev/crown/headunit/projection/ProjectionListener.kt)
- [Connection overlay](../../android/app/src/main/java/dev/crown/headunit/ui/ProjectionHostView.kt)
- [Video socket and decoder](../../android/app/src/main/java/dev/crown/headunit/projection/ProjectionVideoReceiver.kt)
