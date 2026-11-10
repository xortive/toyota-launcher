# Android Auto receiver

Toyota Launcher now hosts the installed CarLink Android Auto receiver directly. USB and wireless transports feed the same receiver and climate viewport. This is a receiver implementation, not an Android Auto app launcher/deep link or the emulator UI mock. The ordinary debug emulator still uses the existing mock for interface previews.

## Integration

The installed CC3L APK `com.syu.carlink` 2.25.1023.1625 contains two separate receivers:

- CarPlay: the `CarplayServer` Binder service and `/proc/mysocket` video stream.
- Android Auto: `com.google.android.projection.sink.GalIntegration`, USB host transport and `libgalreceiver_jni.so`, owned by the Java frontend.

The new adapter loads the installed APK with `DexClassLoader`, prepares its ABI-compatible JNI libraries in app-private code cache, and loads our small video callback subclass through `InMemoryDexClassLoader`. Class loaders are reused across sessions because JNI libraries cannot be loaded twice into different loaders in one process. The `auto-contract` module contains compile-only signatures; the `auto-bridge` module packages Crown callbacks, platform adapters and transport wrappers. No OEM APK, Google receiver classes, receiver libraries, certificates or private keys are distributed in the repository or APK. The adapter reads the factory receiver's existing credential strings from its installed DEX tables, checks their fingerprints, and passes them directly to that same receiver. Unsupported factory versions/configurations fail with a connection diagnostic rather than substituting credentials.

The existing one-time disabling of the stock CarLink frontend is still required. Disabling a package leaves its APK installed and readable; do not uninstall it. The adapter does not launch its activity or service, replace a factory APK, or change headunit firmware.

## Receiver identity

Each session reads the headunit manufacturer, model and firmware build from Android
Build metadata, and the launcher software version/display name from its installed
package. Android unknown markers and unavailable reads remain empty. The vehicle
make, model and year remain empty because no verified vehicle metadata source is
available; a CAN profile or headunit model is not used as a vehicle identity.
The receiver receives the app-scoped Android ID in the vehicleId field, matching
the factory frontend's source choice. It is not a VIN and is omitted from Crown
probe results and diagnostic messages. Driver-side gating is retained. Native-media
playback during voice recognition is not advertised without established support;
this matches the captured frontend's false flag. Session configuration remains the
captured default zero. These changes need real-phone/headunit acceptance.

## USB and phone selection

Use Link Phone → Phone Projection for either platform. Apple USB devices take the existing CarPlay path. Android accessory IDs and candidate Android MTP/ADB devices take the Android Auto path. Storage, HID, hubs, audio and wireless adapter interfaces are excluded from accessory negotiation. USB permission uses the existing shared Android permission request, so USB identity/association and the receiver do not present duplicate requests.

For an Android phone that has not entered accessory mode, the adapter performs AOA GET_PROTOCOL (51), sends the accessory identification strings (52), and starts accessory mode (53). The strings are NUL terminated and each transfer must complete before the next one proceeds. It closes the initial USB connection and waits for the phone to re-enumerate before opening the factory `UsbHostTransport`. Phone-projection preference survives that detach/re-enumeration window. This follows the [Android Open Accessory protocol](https://source.android.com/docs/core/interaction/accessories/aoa); USB transport support is independently documented for Google's [Android Auto Desktop Head Unit](https://developer.android.com/training/cars/testing/dhu).

Bluetooth Audio remains a separate user choice. Selecting it stops projection. Explicit Disconnect stops automatic retries until Phone Projection is chosen again. Radio selection does not disconnect video or allow a phone reconnect to reclaim its audio source. USB devices with no readable serial use the existing session-only choice.

## Display, touch and audio

Android Auto advertises 1280×720 at 30 fps, with width margin 0 and height margin 88, advertised density 160 and real density 144. The margins reserve 44 pixels above and below the visible 1280×632 content. The Surface renders at the full encoded size with those margins clipped, preserving the content's aspect ratio. Expansion of the climate strip overlays another 88 pixels without renegotiating the phone or changing touch coordinates. Driver position follows confirmed module-7 feedback; startup waits for it rather than choosing a side.

Touch forwarding preserves MotionEvent pointer IDs and gestures in the encoded 1280×720 coordinate space. The adapter verifies the selected configuration before accepting video, copies factory frame buffers, decodes H.264 through MediaCodec, and acknowledges both decoded and discarded frames. When another launcher page is open, video focus becomes native and buffers continue to be consumed; the phone session and selected audio source remain alive. Returning recreates the decoder Surface and reapplies cached codec configuration.

Crown constructs its UserReceiver callback adapter before creating the captured
native services and checks every registration result. The current service IDs and
configuration are preserved, including the optional Wi-Fi endpoint. Device requests
post through the session owner and are retired as soon as close begins. Captured
JNI initialization/startup and direct Java callback/lifetime checks pass for ordinary,
wireless and denied-GPS configurations. Active sessions return known paired candidates
with stable address-bound IDs, distinguish duplicate names and send guarded errors
for invalid or blocked switch requests. Framework bonds are read off the session owner
with permission checks, a two-second observation deadline and one live read at a time.
Only a confirmed roster with matching genuine FYT/framework adapter identities is
complete; different or unavailable identities remain partial. A confirmed same-adapter
roster removes stale FYT records. All known candidates are returned within the bounded
8192-ID session pool. Empty legacy framework reads require a successful read-only Binder
query on platform-signed Android 10/11; unsupported layouts and service failures remain
unknown. No Bluetooth discovery, pairing or power changes are made by this reader.
Production coordinator-controlled switching is now wired for established wireless
Android Auto sessions and known FYT-paired targets. It waits for target discovery,
confirmed Bluetooth link and a staged TCP connection before submitting the old
response and retiring that GAL. Wired-origin switching and complete external-FYT
enumeration remain unfinished. No connected-phone
switching result is claimed. See HANDOFF.md for the probe reports and native trace.

Receiver retirement verifies the captured reader/writer thread terminal states,
zero stop latch and a set termination-notified flag before native destruction.
The factory watchdog's callback alone is insufficient. Observation is bounded to
3500ms off the session owner; an unavailable layout or live thread preserves ownership.
A process-wide receiver lease blocks overlapping allocation and survives service
recreation. Failed native/player cleanup also retains it; failed stop requests cannot
become successful merely because the receiver's local session reference is empty.
Clean ordinary and wireless JNI shutdown releases the lease. The owner-only
closeAfterResponse primitive submits its response while the old GAL is live, then
uses MD_BYEBYE to flush the controller queue before closing transport. A failed
response leaves the old session and lease live; stop invocation failure prevents
clean retirement. Ordinary close retains HU_BYEBYE. Captured JNI error-response
submission, MD_BYEBYE transport closure and thread retirement pass both ordinary
and wireless loopback probes. Production wireless transfer now uses its dedicated response/retirement path;
ordinary teardown still closes sockets first and is not used for switch flushing.

The wireless receiver now has prepareNext/cancelNext/commitNext methods for staging
one candidate socket while retaining the old TCP connection and the single discovery
reader/listeners. Rollback closes the candidate; commit requires confirmed retirement
and actual old-socket closure. An old peer address cannot claim the candidate slot,
and queued RFCOMM packets are checked against the exact source socket. Real loopback
socket tests and an Android receiver fixture cover these methods. The production wireless coordinator now uses them. Target identity, HFP restore
and physical serial/RFCOMM behavior remain unverified. IP comparison alone does not verify a phone's Bluetooth identity. Preparation is bounded to 30 seconds, with
queued Bluetooth writes guarded against calls, stale ownership and target removal.
The projection peer is tracked separately from HFP, so a Bluetooth-phone change
cannot establish an already-selected projection result. Actual submitted error
responses keep failure feedback visible even when a queued readiness result was OK. A request for the current projection peer can restore
its HFP calling link without discovery/TCP staging or GAL replacement. The existing
receiver responds only after the target calling link is confirmed. Failed preparation
restores the prior confirmed HFP phone, which can differ from the projection peer;
unknown prior links are not assumed. Restoration requires the same projection peer/
attempt, an idle call state and a current operation guard.
Ready-but-invalidated responses are downgraded before submission. After observed
MD_BYEBYE transport closure and verified native retirement, the projection choice
is bound to the new phone without changing the selected audio source. New startup
returns the UI to Negotiating and waits for its own video readiness before Connected.
The current OK response is sent for confirmed prepared transport; authenticated
phone receipt and acceptance-versus-completion protocol semantics require physical
verification. Synthetic FYT/discovery fixtures exercise actual sequential GAL JNI
startup/shutdown on loopback, not actual phone switching. A competing native stop
that prevents MD flushing reports transfer failure; verified resource cleanup still
releases ownership for a later explicit retry. Unknown or failed resource cleanup
retains the lease. Physical stuck-thread
recovery and phone-transfer response/flush ordering remain unverified.

Transport startup, negotiated video, incoming frames and rendered video are separate
milestones. A size callback alone never publishes Connected. Visible startup requires
negotiation, an incoming frame and MediaCodec's actual frame-rendered callback;
intentionally hidden startup requires negotiated incoming frames and does not claim
rendering. Home/screen-off detaches the decoder without failing an established session.
Returning to video creates a new surface epoch and rejects released-codec callbacks.

Configure/input/output failures notify the owning attempt and enter the coordinator's
ordered teardown/retry path. Input waiting is bounded to approximately 260ms; a visible
decoder receiving configuration or frames must render within 8 seconds. This deadline
does not extend on duplicate packets and is canceled by intentional detachment or
teardown. Each accepted, dropped, failed or canceled frame returns one queue credit;
no ACK is sent into a GAL instance after its transport is retiring. Failed ownership
release blocks automatic restart. Decoder faults are logged by stage/type without
exception payloads.

The receiver exposes three PCM sinks: media at 48 kHz stereo, guidance and system audio at 16 kHz mono. The factory AudioPlayer and MicrophoneRecorder implement playback and microphone delivery. Toyota Launcher routes FYT source 10 and Android audio focus using its existing projection audio policy. Overlapping guidance/system/assistant signals retain voice routing until all channels finish. Headunit illumination feeds the Android Auto night-mode sensor. Calls use the headunit's existing Bluetooth/HFP integration; pair the Android phone in Bluetooth devices for calls. These phone-level behaviors still need physical validation.

Android asks for microphone permission when an Android phone is selected. Denial leaves video/media usable; voice recording requests are rejected until permission is enabled. Session shutdown stops transport and microphone, waits for the factory transport's asynchronous shutdown, then releases native services and audio players.

## Emulator evidence

The shell-only `AndroidAutoProbeActivity` is debug-only and requires `android.permission.DUMP`. It initializes the real installed APK's Java/JNI engine, registers video/input/audio/microphone services, starts GAL using a blocking diagnostic transport, and closes it without claiming a connected phone or sending any USB commands. An optional synthetic 720p Annex B sample also exercises our real MediaCodec path.

On the arm64 emulator, startup/configuration passed, repeated initialization passed, and the decoder rendered a synthetic H.264 frame with `crop-right=1279`, `crop-bottom=719`. See [recorded result](android-auto-emulator-results.json). This proves runtime linkage and decoder operation, not phone protocol negotiation, USB permission on the CC3L, or audible playback on the car.

Build/install the debug APK, then run against a real headunit's installed receiver:

```sh
python3 scripts/probe-android-auto.py --serial HEADUNIT_SERIAL
```

For an emulator, supply a local copy of the user's installed receiver APK:

```sh
python3 scripts/probe-android-auto.py --serial emulator-5554 \
  --factory-apk /path/to/installed-carlink.apk
```

Optional decoder check:

```sh
ffmpeg -y -f lavfi -i color=c=blue:s=1280x720:r=30 -frames:v 1 \
  -c:v libx264 -preset ultrafast -pix_fmt yuv420p -f h264 /tmp/auto-sample.h264
python3 scripts/probe-android-auto.py --serial emulator-5554 \
  --factory-apk /path/to/installed-carlink.apk --decoder-sample /tmp/auto-sample.h264
```

The diagnostic primes codecs that buffer output before rendering. Use `--output FILE` to save the result. Do not run the probe during a real Android Auto session.

## Headunit validation still required

Connect an Android phone by USB and select Phone Projection. Allow USB access and microphone permission. Verify video negotiation/crop, touchscreen gestures, audio and volume knob, voice input, navigation prompts, Bluetooth calls, page changes with continuing playback, expandable climate controls, explicit disconnect/reconnect, USB re-enumeration and ignition wake. Repeat a CarPlay connection to check shared-service regression. The car was unavailable during implementation, so no completed Android Auto phone session is claimed.

## Wireless Android Auto

Select Phone Projection for a phone paired with the headunit. The receiver listens for Android Auto discovery on the stock UUID `4de17a00-52cb-11e6-bdf4-0800200c9a66`. On a FYT device with `/dev/auto_serial`, it uses the stock external Bluetooth route: query phone information with `AT#QI`, associate `JH`/`AA` records with the selected Bluetooth MAC, decode `ZB` discovery data and send `AT#ZA` hexadecimal chunks. On devices without that node it uses the standard Android RFCOMM listener. The serial parser is bounded, supports partial/coalesced records, and closes both streams on stop. Device-node permissions are not changed by the app; if the CC3L denies access, that provisioning requirement must be resolved during headunit testing.

The discovery exchange uses the installed APK's `WifiDiscoveryProtos` definitions: version 4.3, Wi-Fi start request/response, WPA2 credentials/BSSID, connection status and ping. It claims the Android Auto path only after the selected phone accepts discovery. Credential replies wait for a live access point and a bound TCP listener. SSID/password stay in memory and are not printed in our diagnostics. The existing LocalOnlyHotspot reservation supplies both projection platforms; Android Auto advertises its actual network/channel rather than a hardcoded AP. It does not reuse the CarPlay Binder handshake or invoke the OEM Java frontend.

The TCP listener binds to the access-point address on port 3333, restricts peers to its actual subnet and accepts one active projection connection. The accepted socket becomes the installed `TcpTransport`, which starts the same GAL session as USB. A real `CarWifi` callback supplies current hotspot credentials to GAL's Wi-Fi projection endpoint. USB has priority. Explicit disconnect and Bluetooth Audio selection stop wireless discovery, TCP and the hotspot. Radio remains selected across reconnects, and an active Bluetooth call does not tear down an existing wireless session. Network changes retire the old socket/bootstrap; connection requests retry every eight seconds while waiting, stop during projection, and resume after disconnect. An unsuccessful connection attempt expires after a minute.

On Android 12+, standard RFCOMM requests Bluetooth Connect permission. Location permission/location services are needed for automatic LocalOnlyHotspot setup; microphone access is requested for projection voice input. Pairing remains in the existing Bluetooth devices screen. Permission handling follows the [Android Bluetooth permissions documentation](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions).

Run the additional emulator diagnostic with:

```sh
python3 scripts/probe-android-auto.py --serial emulator-5554 \
  --factory-apk /path/to/installed-carlink.apk --wireless \
  --decoder-sample /tmp/auto-sample.h264
```

The probe validates the real factory protobuf classes, Wi-Fi endpoint registration and native GAL startup over a loopback TCP socket, without using Bluetooth or starting a hotspot. See [wireless emulator result](android-auto-wireless-emulator-results.json). Unit tests cover deferred Wi-Fi replies, version rejection, retry/connected/disconnected transitions, framing, serial fragmentation, malformed input and subnet checks. These checks do **not** prove a phone-to-headunit wireless session. The emulator lacks the CC3L's external Bluetooth hardware.

When the car is available, test a previously paired Android phone with USB unplugged: discovery, permission prompts, hotspot/BSSID access, phone Wi-Fi association, projection, touch/audio/microphone/calls, ignition reconnection, radio/source preservation, explicit disconnect, changing to BT Audio, and USB takeover. Repeat wireless CarPlay afterward to verify shared-hotspot handoff.

## OEM parity update (11 October 2026)

Both USB and wireless sessions now use the headunit driver-side setting from FYT
CAN 7/1003. A compile-only contract and small runtime subclasses consume the
installed GAL media metadata/status callbacks and forward key press/release pairs.
The dedicated Now Playing page also supports Android Auto. Media is gated
independently of guidance/system/assistant audio, so choosing FM does not disable
projected navigation prompts. Native return-to-interface opens Crown Home.

The updated emulator probe verifies subclass linkage against the real factory APK,
metadata callback signatures, key-event signature, media-only focus restriction,
verified wireless discovery, Wi-Fi endpoint registration and native TCP bytes.
These are engine/adapter checks; no completed Android phone session is claimed.
Detailed transport, Bluetooth, audio and UI state machines are in
[projection-coordinator.md](projection-coordinator.md).
