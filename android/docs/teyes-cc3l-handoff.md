> Live validation correction (7 October 2026): the installed stock Teyes IS300 renderer uses `(raw + 35) / 2.0f` Celsius and `(raw * 9 + 635) / 10` integer Fahrenheit for callbacks 27/28. Raw 5 is 20.0°C. The tenths-of-degree statements below are superseded by this installed-APK evidence. The Crown fan reports 4↔7 on adjacent high-speed changes; the app now exposes five targets 1, 2, 3, 4, 7.

# Teyes CC3L custom launcher technical handover

## Goal and hardware

Build a custom launcher for a Teyes CC3L that keeps AC controls visible continuously and displays CarPlay or Android Auto in an interactive inset window. Match the vehicle’s OEM radio appearance rather than the supplied modern theme. The user will use this head unit exclusively for phone projection; native music, navigation, radio browsing, CD and app grids are outside the product scope.

The preferred architecture is a custom presentation layer over the existing FYT hardware service and existing phone projection receiver. A replacement CAN box or a decoder firmware dump is a separate research option, not an established prerequisite for the launcher.

Hardware confirmed by the user: Teyes CC3L, UIS8581A / SC9863, FYT platform 6316, and a 720p screen. Treat 1280 × 720 as the provisional panel geometry until `wm size` confirms it. The user reports using a Crown decoder, testing through the IS300 app, and retaining a physical FRONT defrost button. Record the vehicle year/configuration, decoder label/revision, installed profile ID, MCU version and installed APK versions before finalizing the device adapter.

Updated 7 October 2026. Most findings are static APK/native-code analysis. The user has now confirmed in the car that the Crown box accepts Alphard direct airflow-selection commands, and has reported the IS300 amplifier display becoming stuck at 255. The exact direct-mode test transport/profile and the amplifier recovery outcome have not been recorded. No custom launcher APK or modified projection receiver has been installed or validated.

FYT’s Android firmware is processor specific: UIS8581A uses `6316_1.zip` and `lsec6316update`; UIS7862 uses 6315. Its application layer, commonly packaged as `AllAppUpdate.bin`, is shared across these processors, with reseller and display differences. The head unit MCU and external CAN decoder have separate firmware. [XDA firmware explanation](https://xdaforums.com/t/general-fyt-based-spreadtrum-uis7862-s-unisoc-ums512-uis8581a-sc9863-q-a-mods-tips-firmware.4396339/post-86349161)

The official CC3L December 2025 package was downloaded and unpacked. Its outer archive contains LOGO.bmp, config.txt, lsec6316update and 6316_1.zip, confirming the correct processor target. [Official CC3L download page](https://www.teyes.com.au/pages/cc3l-dec-2025-firmware-05-12-2025)

Use the actual SDK/API level from the device to choose Android APIs. The XDA thread documents older builds with misleading Android version labels; the installed CC3L’s API level has not been measured.

## Application architecture

The extracted FYT CANBUS app is a client of a Binder service supplied by `com.syu.ms`. It obtains a CAN module, sends commands and registers callbacks. The UI does not need to implement vehicle CAN framing to use this interface.

The service binding in the June 2026 CANBUS APK is explicit:

```text
Action:    com.syu.ms.toolkit
Component: com.syu.ms / app.ToolkitService
Interface: com.syu.ipc.IRemoteToolkit
CAN module: getRemoteModule(7)
Main module: 0
Sound module: 4
CAN updater module: 14
```

The module interface is:

```java
void cmd(int command, int[] ints, float[] floats, String[] strings);
ModuleObject get(int query, int[] ints, float[] floats, String[] strings);
void register(IModuleCallback callback, int updateCode, int update);
void unregister(IModuleCallback callback, int updateCode);
```

Binder descriptors and transaction layouts are available in the decompiled `IRemoteToolkit`, `IRemoteModule`, `IModuleCallback` and `ModuleObject` classes. Reconstruct compatible interfaces rather than assuming arbitrary Android broadcasts will control the hardware. Whether an ordinary third-party APK can bind on this Teyes build, including exported-service and permission restrictions, requires testing.

The intended command path is:

```text
Custom HVAC UI
  → FYT Binder CAN module
  → com.syu.ms profile driver
  → head unit MCU transport
  → external CAN decoder
  → vehicle network / HVAC controller

Vehicle status returns through the decoder and service callbacks.
```

This is an inferred overall architecture supported by the client and driver code; exact MCU wiring and serial settings remain unmeasured on the CC3L.

Keep hardware communication in a small adapter, separate from the OEM-style UI. Represent temperature, fan, AC, auto, recirculation, airflow and defrost as semantic state. Map profile-specific update codes in that adapter. Reconnect after service death and repopulate state after resume. Display confirmed vehicle feedback, with a pending indication if needed, rather than treating a sent command as proof that the car changed.

### HVAC renderer starting point

The June CANBUS APK includes `com.syu.ui.air.Air_0439_Luz_LexusIS`, extending `AirBase`. AirBase uses `DataCanbus.DATA`. This Lexus renderer has a 1024 × 173 logical content area and selects highlighted portions of bitmap assets; it is useful as a state-decoding reference, not a required layout.

Concrete observations from its drawing code:

- Index 21 supplies the displayed fan level, clamped to 0–7.

- Indices 27 and 28 supply the two displayed temperature values. Sentinel values −1, −2 and −3 render “NO”, “LOW” and “HI”.

- Numeric Celsius display divides by 10. The alternate display uses integer division by 10 and is selected by `persist.fyt.temperature`.

- Callback indices 10–16 mean power, AC, intake, AUTO, DUAL, FRONT and REAR respectively. Indices 18, 19 and 20 are windshield, face and feet airflow flags; 21 is fan, and 27/28 are left/right temperatures.

- Index 1000 is used elsewhere in the CANBUS app to identify the selected profile.

The matching service driver and interactive Teyes controls have now been traced; the command tables below supersede the earlier incomplete mappings. Direct airflow selection is supported by the user's Crown box according to their test. Profile dispatch still matters: a key number that works through one driver cannot be sent through an unrelated module command without checking its dispatcher.

The stock CANBUS app also handles popup behavior. The custom UI should avoid duplicate HVAC popups while preserving the service and other needed vehicle integration. A thread script for disabling a Tesla-style aircondition app is not yet a verified solution for this CC3L.

### Standard IS300 HVAC commands

The Teyes IS300 driver is `j0.fh`; the June FYT equivalent is `j0.eh`. Module 7 command 0 takes `[key, pressed]`, with 1 for press and 0 for release, and produces decoder opcode 0xE0. Implement paired press/release and verify the installed behavior. These keys are events, not absolute setpoints.

| Key | Function |
| --- | --- |
| 1 | HVAC power |
| 2 / 3 | Left temperature down / up |
| 4 / 5 | Right temperature down / up |
| 9 / 10 | Fan down / up |
| 16 | DUAL |
| 18 | FRONT defrost |
| 20 | REAR defogger |
| 21 | AUTO |
| 23 | AC |
| 25 | Intake / recirculation |
| 36 | Cycle airflow mode |

| Callback | Meaning |
| --- | --- |
| 10 | HVAC power |
| 11 / 12 | AC / intake |
| 13 / 14 | AUTO / DUAL |
| 15 / 16 | FRONT / REAR |
| 18 / 19 / 20 | Windshield / face / feet airflow flags |
| 21 | Fan, renderer range 0–7 |
| 27 / 28 | Left / right temperature |
| 1000 | Selected profile ID |

For decoder type 0x28, payload P0 bit 1 carries FRONT, P1 bits 7/6/5 carry windshield/face/feet airflow, P1 low four bits carry fan, and P4 bit 6 carries REAR. The standard airflow triplets (windshield, face, feet) are face `010`, face+feet `011`, feet `001`, and feet+windshield `101`.

Feet+windshield is an airflow mode. FRONT is a separate defrost function, and its status must use callback 15; do not infer it solely from the windshield airflow flag. Keep the retained physical FRONT button and its feedback integrated. Property `persist.fyt.reversetemp` can reverse temperature sides.

### Direct airflow mode selection: confirmed box capability

The user tested the Crown box in the car and confirmed it understands Alphard direct mode commands. This makes direct selection the desired implementation; cycling through modes is no longer the default plan. The exact selected profile, API and transport used in that test still need recording.

The Teyes class `Air_Activity_WC_YL_Toyota_UI` supplies these keys through module 7 command **33**, payload `[key, pressed]`:

| Direct key | Mode |
| --- | --- |
| 26 | Face |
| 27 | Face + feet |
| 28 | Feet + windshield |
| 29 | Feet |

Its relevant profiles are 4063687 (15Alpha_H), 4129223 (15Alpha), and 4719047 (Alpha_Screen_3), all in the LZ/WC Toyota family. Teyes driver `j0.hh.Z0`, case 33, constructs `5A A5 02 3D key pressed 00`, then `T3` applies a sum-of-preceding-bytes checksum for these profiles and sends through `z.k.r`, logged as WR OBD. Physical port routing has not been measured.

The IS300 driver `j0.fh` does **not** dispatch command 33. Therefore the successful box test does not prove that `module7.cmd(33,...)` works while the IS300 driver is selected. Reproduce the user's successful route before wiring these four UI buttons. Keep it as a profile-specific adapter rather than changing the car profile automatically.

Do not reuse all Alphard keys: AC, AUTO, FRONT, fan and temperature mappings differ there. Other LZ families also differ; for example Equinox mode keys 15–18 collide with IS300 functions. Shared branding alone does not establish protocol compatibility.

### Temperature endpoints and display units

In the recovered standard IS driver, raw temperature byte 0 means LO/max cool and 31 means HI/max heat; these become callback sentinels −2 and −3. Raw 1–30 maps nominally to 18–32.5 °C by `17.5 + 0.5 × raw`. LO and HI are endpoint states, not numeric 18 °C and 32.5 °C labels. The actual Crown controller's accepted numeric range still needs observation.

The MS driver's numeric callback calculation is `175 + 5 × raw` for tenths Celsius, or `635 + 9 × raw` for tenths Fahrenheit when `persist.fyt.temperature=1`. Some CAN UI variants also apply raw-byte conversion, so verify what the installed Binder callback actually supplies before implementing display conversion. Do not apply a raw-byte formula twice.

No absolute numeric temperature setter was established. Use up/down events and feedback, stop adjustment at LO/HI, and never derive endpoint limits from an arbitrary number of repeated presses. Absolute fan selection is also unproven; the OEM five-button fan layout does not establish a mapping to this box's seven feedback steps.

## CarPlay and Android Auto windowing

The projection region must be fully interactive, with permanent AC controls beside it. The user requires the correct viewport to be advertised to the iPhone so that the phone renders for that region. Scaling, stretching or cropping a fullscreen CarPlay image does not meet the requirement. Choose a fixed viewport before connection; layout and session configuration must use the same dimensions.

Android’s standard PiP requires cooperation from the activity being displayed: it must declare support and enter PiP. Its interaction model uses system window controls and app-supplied actions. Setting PiP support in the custom launcher does not make the existing projection app enter PiP, and an ordinary fully interactive inset cannot be assumed. [Android PiP documentation](https://developer.android.com/develop/ui/views/picture-in-picture)

Android also supports split-screen and manufacturer-enabled windowing. Availability depends on OS version, device implementation and activity resize support. [Android multi-window documentation](https://developer.android.com/develop/ui/views/layout/support-multi-window-mode)

The official CC3L 6316 December 2025 firmware includes `vital-app/190000000_com.syu.carlink.apk`: package com.syu.carlink, version 2.25.1023.1625, code 2125102316, compiled 23 October 2025. Its manifest uses android.uid.systemui and disables activity resizing. The installed unit’s receiver version still needs confirming.

A recent readable comparison is Car Link 2.26.0618.1624, code 2126061816, extracted from official Mekede June 2026 firmware. It retains the same width/height configuration command. It is a reference for analysis, not a verified replacement APK for the CC3L.

### Recovered native viewport configuration

The Teyes Java path is MainActivity.b → CarLinkService.s → CarLinkService.n → c.m.a → f.c.n. It calculates a projection size from the container, then configures the native backend. Service startup also reads sys.carlink.size.width and sys.carlink.size.height; those alone do not establish a complete layout solution because activity measurements can override them.

The backend is a ServiceManager Binder service named CarplayServer, descriptor CarplayServer.ICarplayService. Commands use transaction (command << 8) | 2. Command 218, transaction 0xDA02, receives eleven raw integers, individually written to the Parcel:

```text
0, 0, W, H, W, H, physicalW, physicalH, 0, 1399222387, fps
```

Both size pairs equal the intended projection size in the stock client. The last magic value and opaque field should be preserved until their semantics are fully traced. Pixel, physical-size and frame-rate fields should not be treated as interchangeable.

AArch64 disassembly confirms command 218 writes the native CarPlay screen configuration. The configured pixel width and height are stored at offsets 0x7058 and 0x705C; the backend reads these into AirPlayMainScreenDictCreate and supplies a view area through AirPlayScreenDictSetViewAreas. This provides a real session display-description route, beyond changing the Android rendering surface. Acceptance by an actual iPhone remains untested.

libcps_8581.so is a small wrapper that depends on libcps_7862.so. The latter contains the real backend even for this 6316 image. The system cps.sh sets a library path into the installed Car Link APK before starting CarplayService; both the APK backend and system fallback were inspected.

### Dimensions and reconnect behavior

The user confirmed 720p. Provisionally use 1280 × 720, with a 176-pixel permanent HVAC region and an exact 1280 × 544 projection region; this is a prototype layout, not a chosen final design. The stock client aligns dimensions downward to multiples of eight. Keep the surface, advertised viewport and touch coordinate space identical, and confirm the actual panel geometry/insets on-device.

DEX instructions confirm the physical-height calculation uses floating-point aspect ratio; JADX incorrectly displayed integer division in one decompiled expression. The stock physical width is 221, but that value should not automatically be assumed correct for the user’s panel.

Native display configuration rejects a connected session. The stock reinitialization path sends stop command 201, uninit 220, then display configuration 218 and init 219, with logo, drive-side and auto-connect setup around it. Use the stock lifecycle rather than sending configuration during an active session and assuming it succeeded.

### Rendering and first implementation

CarplayView is a SurfaceView. Platform 6316 defaults to the APK’s Java MediaCodec path via the local socket named /proc/mysocket, unless persist.lsec.cp.nativecodec overrides it. A separate native Surface Binder transaction 4 exists, but support on this exact build must be tested before relying on it.

The recovered touch handler maps local view coordinates into configured display coordinates and sends command 202. With an exact viewport-sized surface the coordinate scale should be one; confirm finger tracking and edge behavior on-device.

The first candidate implementation is to adapt or hook Car Link’s existing activity: carve out a fixed projection container, add the permanent HVAC region beside it, and ensure every CarPlay initialization receives that container’s dimensions. This preserves the existing phone connection, audio, Bluetooth and video decoding paths. Runtime hooks or a properly privileged integration are options; a re-signed APK cannot be assumed to retain its shared UID and permissions. A separate launcher can evolve from that validated frontend/backend split.

Simply enabling activity resizing is insufficient. System windowing may help place the activity, but initialization must advertise the chosen dimensions and the video surface must match.

### Evidence and acceptance

New local artifacts under the research root:

- teyes-projection/vital-app/190000000_com.syu.carlink.apk and AndroidManifest.xml

- teyes-carlink-src/ and carlink-20260618-src/

- teyes-projection/apk-native-viewport-disassembly.txt

- teyes-projection/analyze_native_viewport.py — reproducible static disassembly

- teyes-projection/display-setup-dex.txt — physical-size arithmetic

- teyes-projection/CarplayFragment-recovered.java — touch path

- outputs/fyt-carplay-viewport-evidence.json is under the workspace outputs directory, outside the research root.

The APK contains a video recording path enabled by an existing /sdcard/cprecord directory, writing receiver.h264 and handled.h264. On-device validation should inspect the received stream’s SPS and visible crop dimensions or decoder output format, confirm the iPhone UI renders for the selected aspect ratio, and verify exact touch alignment. Encoded padding must be distinguished from the visible viewport.

These are static findings. No patched APK has been installed, no phone session has been exercised, and no working launcher is claimed.

First prove a functional window arrangement with the installed receiver:

1. Identify its package, launcher activity, version, manifest resize/PiP flags and any vendor windowing interfaces.

2. Test projection beside a simple HVAC test activity using the unit’s existing multi-window features.

3. Test touch input, maps, keyboard, calls, media audio and resize behavior for both CarPlay and Android Auto.

4. Check whether the arrangement survives phone reconnection, cold boot and ignition sleep/wake.

5. If stock windowing cannot provide the requested inset, investigate a vendor-supported integration or privileged window management. Treat those as additional implementation work, not an available capability.

A working split-screen test would establish concurrent use, but would not by itself fulfill a fixed custom inset design. A screenshot or screen mirror also does not prove interactive projection.

The launcher should present a connection/retry state when no phone is connected while keeping HVAC usable. Native phone projection should retain its USB/Wi-Fi, Bluetooth, microphone and audio services. Restricting the user-facing app scope does not justify disabling those dependencies.

## CAN protocol findings

### APK baseline and confidence

The main readable recent baseline is official Mekede M300–700 UIS7862 firmware dated 23 June 2026, obtained through [Mekede’s software page](https://mekede.com/SoftwareAddress1/). Extracted versions:

| Package | Version |
| --- | --- |
| com.syu.ms | Name 26.0615, code 2126061515 |
| com.syu.canbus | Code 2126062214 |
| com.syu.settings | Code 2126061711 |

These APKs are useful because FYT shares the application architecture across 7862 and 8581A, but compatibility must be checked against the installed CC3L. Teyes' live catalog was rechecked on 7 October 2026 and still served the January 2026 CANBUS APK, code 2126011314. The matching January Teyes MS APK was also downloaded and decompiled; `j0.fh` contains IS300 dispatch and `j0.hh` contains the relevant Alphard route. This is the latest readable Teyes version actually obtained, not a claim that a newer Teyes build exists or was analyzed. The June 2026 FYT build remains the newer readable comparison.

September 2026 Dudu APKs were downloaded but contain protected native packing; their stub decompilation does not provide an equivalent readable protocol baseline. An XDA post also advertises September 2026 application files, but those files were not analyzed.

### Meaning of the IS300 choices

The database identifies company LZ(HZ), Chinese 路征(豪正), with these Lexus IS variants:

| Profile ID | English label | Chinese label and interpretation |
| --- | --- | --- |
| 3080631 | NO AIR | 拆面板 不拆CD — remove the panel, retain the CD unit |
| 3146167 | NO AIR AMP | 拆面板 不拆CD 带功放 — same arrangement, with amplifier |

“NO AIR” is a misleading English label; the Chinese text does not mean the vehicle lacks AC. The physical meaning of retaining the CD unit should be checked against the actual installation.

### Difference sent to the box

In the June `com.syu.ms` driver `j0.eh`, the first profile initializes mode 0x20 and the amplifier profile initializes mode 0x21. The corresponding reconstructed decoder frames are:

```text
NO AIR:     2E E2 01 20 FC
NO AIR AMP: 2E E2 01 21 FB
```

This proves a mode byte changes in that driver. The complete behavioral difference inside the box cannot be derived without its firmware or observations.

### Amplifier control

The Lexus IS settings activity supplies separate original-car amplifier controls. For volume:

```java
DataCanbus.PROXY.cmd(2, new int[]{7, value}, null, null);
```

Amplifier volume uses an absolute value through module 7 command 2, payload `[7, value]`. Its intended UI range is 0–63, but the displayed feedback is not clamped: callback 142 can contain 255. The driver maps command 2 to decoder opcode 0x84 with payload `[parameter, value]`.

| Parameter | Function | Intended values | Feedback callback |
| --- | --- | --- | --- |
| 1 | Fade | 0–14; neutral 7 | 136 |
| 2 | Balance | 0–14; neutral 7 | 137 |
| 3 | ASL | Off 1; on 8 | 138 |
| 4 | Bass | 2–12; neutral 7 | 139 |
| 5 | Treble | 2–12; neutral 7 | 140 |
| 6 | Mid | 2–12; neutral 7 | 141 |
| 7 | Original-car amplifier volume | 0–63 | 142 |

Both variants use the shared settings UI. An automatic main-volume-to-amplifier routine exists in the June driver, mapping head unit levels 0–36 to amplifier levels 0–63, but its runnable field has no further references in the decompiled code. No registration or invocation was established. **Do not claim that selecting AMP automatically makes normal head unit volume control the factory amp.** Verify this on the installed build.

ASL is Toyota/Lexus Automatic Sound Levelizer: automatic compensation for changes in road/noise conditions, separate from a manual amplifier volume command. The recovered IS300 UI sends 1 for off and 8 for on, and considers callback 138 equal to 8 enabled. Do not model this control as a continuous gain value. [Lexus description of ASL](https://pressroom.lexus.com/lexus-is-sport-sedan-line-features-awd-rwd-models/)

### Why the amplifier display can get stuck at 255

The user's observation matches an input-validation flaw in Teyes `LZLexusISCarSet`. Incoming decoder message type 0x31 passes payload byte P3 as an unsigned byte to callback 142, and the UI displays it verbatim. The plus handler reads that feedback value, increments only if it is below 63, then always sends it. At 255, plus sends 255. The minus handler decrements when above zero, then always sends it: at 255 it sends 254. If feedback remains 255, repeated minus presses keep sending 254; they do not count down through a local value.

This explains the UI behavior without establishing what 0xFF means inside this particular box. It could be an unavailable/invalid status or a stored state; it does not by itself establish damage. No recovery has been confirmed. An explicit low absolute volume such as 5 was a possible diagnostic recovery action, not an established repair.

For our APK, accept amplifier writes only in 0–63. Treat out-of-range feedback as unknown; never use it as the starting value for an outgoing adjustment. Show an unavailable state, retain last valid feedback separately, and require an explicit action for any absolute recovery write. Do not send amplifier settings automatically during startup/reconnect. Test the 255 case as a regression: plus/minus must never produce 255 or 254. Normal Android audio volume and factory amplifier gain remain separate controls until synchronization is measured.

### Serial framing

The reconstructed LZ/HZ decoder frame format is:

```text
2E | TYPE | LENGTH | PAYLOAD | CHECKSUM

CHECKSUM = (~sum(TYPE, LENGTH, PAYLOAD bytes)) & 0xFF
```

This is head unit ↔ decoder serial framing, not a vehicle CAN arbitration-ID format. Transport markers 0xE3 and 0xE9 found in FYT’s internal forwarding path should not be confused with the external 0x2E frame header.

Standard LZ Toyota/Lexus HVAC and amplifier mappings are now available below. A complete decoder protocol specification, baud rate, electrical levels and physical routing have not been measured. Passive capture can resolve transport gaps. The Alphard direct-mode route uses a different wrapper, so consistency of the LZ brand name does not prove universal framing or key meanings.

## Decoder firmware and update servers

### Local decoder flashing is implemented

Teyes documents a CANBOX UPGRADE flow through factory settings and a local file picker. [Teyes flashing instructions](https://www.teyes.com.au/pages/how-to-update-canbus-with-custom-software)

Both recovered IS variants select updater type 11 in the June service. The path launches action `com.syu.canbus.update`; the CANBUS APK routes type 11 to `XpUpdateActi`. The class name is shared UI plumbing and does not mean an LZ box speaks the XP protocol.

The file manager supplies `update_file`. The app passes the path through CAN updater module 14 using command 0 and a string array. The actual LZ updater is `l0.o` in the June service:

| Opcode | Recovered role |
| --- | --- |
| EA | Start request with two-byte count of 128-byte blocks |
| EB | Status: 1 start, 0 failure, 2 completion |
| EC | Data: two-byte block ID followed by 128 firmware bytes |
| ED | Acknowledged block ID |

EC payload length is 0x82. The updater reads a local file directly, rejects files over 2 MiB and computes the block count with integer division by 128. Exact final-block behavior and live bootloader compatibility need verification.

No flash-readback or firmware-dump operation was found in this updater. Knowing how to upload an image does not establish how to extract the existing one. An update payload may omit bootloader or configuration areas.

### Live Teyes API recovered

The TEYES APK extracted from the official CC3L firmware opens `https://cc3.teyes.cn/newapk/`. Its JavaScript calls:

```text
POST https://api.teyesos.com/api/Yfcanbuscn/apk
Form fields: lang=en, imei=, type=cc3l, channer=
```

An anonymous request succeeded and returned four Android APKs:

- [MS.apk](https://cdn.teyes.cn/system/cc3canbus/1768356430696_ms.apk)

- [Update.apk](https://cdn.teyes.cn/system/cc3canbus/1768356422500_Update.apk)

- [US.apk](https://cdn.teyes.cn/system/cc3canbus/1768356413688_us.apk)

- [CANBUS.apk](https://cdn.teyes.cn/system/cc3canbus/1768356443725_canbus.apk)

Update.apk is `com.syu.protocolupdate` and contains profile databases, including canbus.db. It is not an LZ decoder firmware image. The additional `/apks` catalog returned seven apps, without a decoder image. TEYES app self-update uses `https://apiv2.teyes.ru/api/yfteyesapk/configv3`.

FYT settings also contains:

```text
http://apk.carsql.com/Online/findNewAllapp.action?loginnum=%d&uinum=%d&platform=%s
http://apk.carsql.com/Online/findappid.action?appid=
http://apk.carsql.com/Online/downapp.action?appid=
http://apk.carsql.com/CarMarke/downMcuAction.action?loginId=<customer>&platId=<platform>
```

The last path concerns the head unit MCU, not an established decoder endpoint. The research machine could not resolve apk.carsql.com at probe time; that does not prove the server is permanently unavailable.

No public Toyota/Lexus LZ/HZ firmware image or decoder-specific download API was recovered. The unpacked official CC3L package did not supply such an image. A [Dudu support discussion](https://forum.dudu-auto.com/d/2373-toyotalexus-lz-hz-luzheng-canbus-decoder-box-bin-file) distinguishes FYT app updates from supplier decoder firmware and directs requests to the box seller/manufacturer.

Teyes publishes an [XP Jeep-specific decoder update](https://www.teyes.com.au/pages/heated-steering-wheel-canbus-update-jeep-grand-cherokee-wk2-2013-2020), demonstrating distribution of some decoder files. That image is not an LZ Toyota/Lexus candidate.

## OEM Crown EMV appearance and launcher references

A usable visual source is the photographed HVAC screen in a [2002 Crown Estate listing](https://www.jcars-global.com/toyota-crown-athlete-v-premium-estate-for-sale), including this [screen close-up](https://images.squarespace-cdn.com/content/v1/5bcb061852395847046b4456/1715496424381-AJJ4E7HPRTSN5W2XU4AZ/www.jcars.co.nz%2BMedP5097775.jpg). It shows a beige background, blue beveled controls, green active indicators, four airflow modes, and five fan controls labeled LO, a square, M, a square and HI. Physical FRONT/REAR buttons sit beside the screen. Use this as a style/layout reference, while mapping only supported car functions.

A [Crown Royal retrofit article](https://minkara.carview.co.jp/userid/572959/car/492170/2293709/note.aspx) supplies another [clear EMV image](https://cdn.snsimg.carview.co.jp/minkara/note/000/002/293/709/2293709/p2.jpg?ct=cc3555cfc28f). Extra rear-AC/air-purifier functions belong to that owner's configuration and should not be assumed present here. The [2002 Crown Royal brochure](https://automobilisto.de/toyota/Crown/toyota-Crown-Royal-2002--jp.pdf) is useful background but less useful than these photos for recreating the HVAC screen.

No exact early-2000s Crown EMV firmware dump was obtained. Later Toyota/Lexus LOADING.KWI work shows graphics can be extracted from some navigation generations, but is not evidence of matching Crown climate assets. [KarpelesLab/kwi](https://github.com/KarpelesLab/kwi) concerns a different generation; do not depend on it to recreate this screen. The available photographs are sufficient to begin the UI.

The [FYT Launcher Mod repository](https://github.com/vasyl91/FYT-Launcher-Mod) and its [XDA thread](https://xdaforums.com/t/reverse-engineered-launcher-for-fyt-7862-8581.4702542) provide useful framework/windowing examples. Local snapshot commit: `64e387728c84ee478dd9660bb7c607de5d57973c` (7 October 2026).

- `WindowHostSinglePane.java` resizes a VirtualDisplay to pane dimensions.

- `WindowHostActivityView.java` uses freeform launch bounds/windowing mode 5.

- Bundled FYT framework `android.app.ActivityView` creates and resizes a virtual display at pane geometry.

- `AppListPipDialogFragment.java` explicitly excludes `com.syu.carlink`. This repository does not demonstrate working embedded CarPlay, nor prove iPhone viewport negotiation.

- `CanbusCommandLogger.java` includes active `cmdAsync` probing, not merely passive logging. Do not run a broad command scan against the car.

4PDA references in the local launcher evidence include `sys.lsec.pip_rect`, `persist.lsec.radius` and NPSLauncher windowing reports. These are window placement leads, not proof of a correctly negotiated CarPlay viewport. Preserve the recovered Car Link/native configuration route as the projection integration basis.

## Research files and sources

Local research root:

```text
/Users/malonso/Documents/Codex/2026-10-06/w/work/lz-protocol/
```

These files reside in the original research workspace and are not bundled into this Page. Preserve the workspace or transfer the relevant evidence to the next developer.

| Relative path under the research root | Purpose |
| --- | --- |
| mekede-20260623/ | Recent extracted service, CANBUS, settings and protocol-update APKs |
| ms-20260623/sources/j0/eh.java | Lexus IS service driver and command dispatch |
| ms-20260623/sources/k0/v.java | Decoder serial framing |
| ms-20260623/sources/l0/o.java | LZ firmware uploader |
| ms-20260623/sources/l0/d.java | Updater selection |
| ms-20260623/updater-selector-recovered.java | Recovered selector code where JADX had difficulties |
| canbus-20260622/sources/com/syu/carinfo/lz/lexusis/LZLexusISCarSet.java | Original-car amplifier UI commands |
| canbus-20260622/sources/com/syu/ui/air/Air_0439_Luz_LexusIS.java | HVAC renderer and state indices |
| canbus-20260622/sources/com/syu/ui/air/AirBase.java | Shared HVAC data source |
| canbus-20260622/sources/com/syu/module/MsToolkitConnection.java | Explicit Binder service binding |
| canbus-20260622/sources/com/syu/module/canbus/ConnectionCanbus.java | CAN module acquisition and callbacks |
| canbus-20260622/sources/com/syu/ipc/ | Binder contracts and proxies |
| teyes-cc3l-20251205.zip | Original official 6316 system archive, approximately 1.93 GB |
| teyes-firmware-apps/ | APKs extracted from that archive |
| teyes-main-src/ | Decompiled TEYES app |
| teyes-canbus-src/ | Decompiled January 2026 Teyes CANBUS APK |
| teyes-newapk-app.js and teyes-newapk-request.js | Web catalog API code |
| teyes-api-cc3l-apk.json | Saved live CC3L catalog response |
| teyes-api-apks.json | Saved additional app catalog |
| jadx/ and jdk-17.0.20.1+1-jre/ | Local decompilation tools |
| teyes-ms-20260113.apk and teyes-ms-20260113-src/ | Matching Teyes service; IS driver j0/fh.java and Alphard driver j0/hh.java |
| teyes-canbus-apk.apk | Teyes CANBUS code 2126011314 |
| teyes-canbus-src/sources/com/syu/carinfo/lz/lexusis/LZLexusISCarSet.java | Teyes amplifier UI, including invalid-feedback bug |
| teyes-canbus-src/sources/com/syu/ui/air/Air_Activity_WC_YL_Toyota_UI.java | Alphard direct mode keys and module command 33 |
| teyes-projection/vital-app/190000000_com.syu.carlink.apk | Actual CC3L projection APK |
| teyes-carlink-src/ and carlink-20260618-src/ | Projection Java, Binder and lifecycle references |
| teyes-projection/ | Native viewport disassembly and recovered touch code |
| FYT-Launcher-Mod/ | Launcher/window-host reference, commit 64e387728c84ee478dd9660bb7c607de5d57973c |

Evidence manifests are outside that root:

```text
/Users/malonso/Documents/Codex/2026-10-06/w/outputs/fyt-is-profile-evidence.json
/Users/malonso/Documents/Codex/2026-10-06/w/outputs/fyt-update-server-evidence.json
/Users/malonso/Documents/Codex/2026-10-06/w/outputs/fyt-carplay-viewport-evidence.json
/Users/malonso/Documents/Codex/2026-10-06/w/outputs/fyt-launcher-research-evidence.json
/Users/malonso/Documents/Codex/2026-10-06/w/outputs/fyt-is300-hvac-evidence.json
/Users/malonso/Documents/Codex/2026-10-06/w/outputs/teyes-lz-amplifier-evidence.json
```

The IS profile manifest includes APK hashes, versions and exact database labels. Decompiled names such as j0.eh are build specific and should not be treated as stable API names.

### Community references

The user supplied these Drive2 articles about a Toyota Crown S170 installation, IS300 profile behavior and an alternative KravtLab decoder. The author’s exact protocol-discovery procedure was not established; do not attribute sniffing or decompilation methods to him without a passage supporting them.

- [Drive2 article 721793100824971148](https://www.drive2.ru/l/721793100824971148/)

- [Drive2 article 721890132726130484](https://www.drive2.ru/l/721890132726130484/)

- [Drive2 article 722245549859810686](https://www.drive2.ru/l/722245549859810686/)

- [Drive2 article 722440438295824998](https://www.drive2.ru/l/722440438295824998/)

- [Smartgauges CAN box source](https://github.com/smartgauges/canbox/tree/main/cars) — reference implementation to inspect, not established LZ/HZ Toyota compatibility.

- [General FYT XDA thread](https://xdaforums.com/t/general-fyt-based-spreadtrum-uis7862-s-unisoc-ums512-uis8581a-sc9863-q-a-mods-tips-firmware.4396339/) — firmware structure, scripts, backups and modifications.

- [FYT lsec script repository](https://github.com/hvdwolf/FYTuis7862BinRepo/tree/main/lsec_scripts) — includes getinfo; inspect scripts before using them on this build.

A head unit backup or getinfo script does not dump the external CAN decoder. Community firmware projects include PeaceOS and DuduOS. Gordgelin appears in the XDA modification references, but was not identified conclusively as the Russian Facebook seller mentioned by the user.

## Implementation sequence and open questions

### First device evidence

Record the vehicle, installed profile ID, decoder label/version, head unit MCU version, screen resolution, Android SDK level and build properties. Obtain the installed service, CANBUS and projection APKs, including split APKs if present. Hash them and compare with the reference APKs before reusing command mappings.

Use the June 2026 readable FYT baseline and the January 2026 Teyes code together. Teyes' catalog still returned January on 7 October. Compare the actual installed service/CANBUS/Car Link APKs before applying build-specific assumptions; this should not block creating an offline launcher scaffold.

### First two working prototypes

**Projection prototype:** adapt Car Link’s container and session initialization to a fixed viewport alongside a plain HVAC panel. Capture the incoming video or decoder output to confirm the iPhone renders for that viewport. Scaling a larger image is not a successful prototype. Verify touch alignment, phone connection, calls and audio; investigate Android Auto’s separate configuration path independently.

**Read-only HVAC prototype:** bind to the installed ToolkitService, acquire module 7 and log initial state plus callbacks. Operate existing car controls and correlate temperatures, fan and indicators. Confirm access permissions, reconnect behavior and whether state arrives while projection owns focus.

These are independent feasibility checks. Failure of either should change the integration approach before a polished launcher is built.

### Command mapping and launcher implementation

Use the recovered standard IS command/callback tables as the initial semantic adapter, with a separate validated direct-mode transport. Record which profile and tool/API produced the user's successful Crown direct-mode test. Verify installed temperature encoding and press/release handling. Absolute fan selection and absolute numeric temperature writes have not been established; implement confirmed increment/decrement commands and use observed feedback rather than inventing setters.

Build a minimal Kotlin HOME APK with separate HVAC state, FYT Binder adapter and projection host components. Provide a mock adapter for developing the OEM panel without the car, plus diagnostics for SDK level, panel size, profile ID, package versions and raw callbacks. Start with the provisional 720p pane layout and the Crown EMV photo references below. Add hardware writes only through explicit controls; binding/reconnection must not resend previous settings. Preserve access to stock settings and a phone-disconnected/retry view. Retain FYT and Car Link dependencies while proving the projection integration.

### Development milestones for the next Codex session

1. Create the Kotlin APK scaffold, HOME activity, provisional 720p two-pane layout, semantic HVAC state, mock data source and diagnostics. Keep UI code independent of profile numeric codes.

2. Reconstruct FYT Binder interfaces and validate read-only binding/callback delivery. Record installed versions, service permissions and profile ID. Handle service death without automatic hardware writes.

3. Connect confirmed HVAC event controls and reproduce the successful direct-mode route. Verify temperature units/endpoints and FRONT versus feet+windshield feedback. Add meaningful adapter tests for invalid temperature/fan feedback and the amplifier 255 regression.

4. Prove a projection host by adapting the installed Car Link frontend/lifecycle. Set the exact pane dimensions before native initialization, retain phone/audio/microphone dependencies, and verify received video dimensions, iPhone UI aspect ratio and touch alignment. Determine privilege/signing requirements rather than assuming a re-signed APK retains its shared UID.

5. Apply the OEM Crown appearance and verify device lifecycle, calls and camera interruptions. Validate Android Auto independently; CarPlay findings do not establish its display configuration.

No firmware flash or decoder replacement is required to start the scaffold. Preserve access to stock settings and the existing receiver throughout the prototype.

Acceptance checks should cover cold boot, ignition sleep/wake, service restart, physical HVAC changes, repeated touch input, reconnecting each phone platform, calls/audio routing, reverse camera interruption and return to the intended layout. Confirm the launcher does not change profile selection or send duplicate commands during reconnect.

### Questions that remain open

- What is the exact vehicle year/HVAC configuration, Crown decoder revision and currently selected numeric profile ID? What profile and command transport were used for the successful direct-mode test?

- Can an ordinary APK bind to this CC3L’s ToolkitService, or is a privileged install or firmware modification required?

- What is the installed temperature callback encoding and initial-state delivery behavior? Can absolute fan or temperature selection be established for this box? Has the stuck amplifier feedback recovered?

- Does the installed receiver match the recovered Car Link build, and does an iPhone accept its display description for the chosen viewport?

- Can the unit restore that window arrangement automatically after wake?

- How can stock HVAC popups be suppressed without losing needed CAN integration?

- Does normal head unit volume synchronize with the factory amplifier on this exact build?

- Is a matching LZ/HZ firmware payload obtainable, and does its bootloader support reading flash?

The next session should begin the APK scaffold and semantic HVAC adapter using this evidence. Decoder firmware recovery is optional research and should not delay development. The main integration gates are ToolkitService access, reproducing the confirmed direct-mode route, projection privileges/lifecycle, and on-device proof of the iPhone's negotiated viewport. Android Auto needs its own viewport validation. No working projection inset or completed launcher is claimed.

