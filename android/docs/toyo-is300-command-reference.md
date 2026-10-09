# TOYO firmware and installed IS300 driver command reference

Research date: 2026-10-08. This is an offline comparison, not a compatibility
claim or a firmware flashing procedure. Numbers prefixed with 0x are hexadecimal;
FYT Binder command numbers, parameter numbers and key numbers are decimal.

## Result and scope

The TOYO application has nine registered headunit-command handlers. It has an
absolute mode setter at opcode 0x83 / parameter 6 / value 0–4. The installed
IS300 driver already exposes opcode 0x83 through module 7 command 5. However,
TOYO's registered table does not cover all opcodes emitted by that driver,
including vehicle selection 0xE2. **A superset relationship is not established.**
No TOYO firmware was flashed and no new live commands were sent for this report.
The live Crown box previously identified itself as `crown-V10-240719`, whereas
this image actively reports `TOYO-V2.0-230915`.

“All handlers” here means all nine entries in the recovered application dispatcher,
plus their decoded parameter/key switches. It does not include the missing
bootloader, unproven alternate serial parsers, or every internal vehicle-side
callback. Unidentified functions retain their literal code behavior below.

## Sources and addressing

- Encoded image: `~/Downloads/can_app.bin`, 65024 bytes, SHA-256
  `f1dd084c7c7cfa986511a1d5fcf790782a7476388ca08c39c8c52b6ef30788ae`.
- Decode: `((byte ^ 0x6D) - 0xAC) & 0xFF`. Re-encoding reproduces the source.
- Decoded image: `~/Downloads/can_app.decoded.bin`, SHA-256
  `3cd98204205052ef3f256a84fea89bad64f4a88b57545e183b7f9d96c43ba739`.
- Linked base: 0x08002000; file offset = address minus base. Initial SP
  0x20002168, reset handler 0x080021C9. First 8 KiB of flash are absent.
- Installed APK: `~/Library/CrownAndroid/headunit/teyes-ms-installed.apk`, SHA-256
  `b9cb43d1d34b7255b723947ffec4798822388873e03d6b697a82e38919eb0f00`.
- Decompiled driver: `ms-installed-src/sources/i0/fh.java` beneath the same directory.
  This is the installed `com.syu.ms` driver, not merely a stock UI activity.
- Board photographs: `~/Downloads/IMG_6720.jpg` and `IMG_6721.jpg`: LEX-BOX V2.1,
  2020-03-16, Geehy APM32 with apparent FEPSCBT6 marking; TCK/GND/TMS/3V3 pads,
  IEBUS+/− and CAN-H/L connector labels. Exact MCU part and image compatibility
  remain unconfirmed; do not substitute the earlier F103 guess for the marking.

TOYO dispatcher 0x08005A28 searches nine eight-byte opcode/pointer records at
0x08011B28 and calls a matching pointer. Receive buffer R = 0x200008C8:
R[0] opcode, R[1] length, R[2] parameter/key, R[3] value/pressed. State base
S = 0x200007DC. F = byte at 0x20000066. Q(g,e,v) below denotes the internal
queue call at 0x0800910C, not a wire packet.

## All registered TOYO application handlers

| Opcode | Entry (Thumb bit cleared) | Observed behavior | Interpretation / limits |
| --- | --- | --- | --- |
| 0x81 | 0x08010550 | If R[2] != 0, Q(0,16,0), then Q(0,11,0) | Enable/initialization request; exact physical effect unverified |
| 0x90 | 0x08010574 | Switch on request code R[2]; queue predefined report events | Queries, not a memory-address read API |
| 0x83 | 0x08010044 | Switch on parameter R[2], write state fields from R[3], sometimes queue vehicle events | Climate/control setters; parameter 6 is absolute mode |
| 0x84 | 0x0800FF24 | Always Q(3,1,(parameter<<8)|value); secondary path gated by F bit 5 | Amplifier/audio settings; separate branches below |
| 0x85 | 0x08010810 | Bounds-check and copy R[2..6] to S[0x15..0x19] | Date/time-shaped fields, no flash read |
| 0x86 | 0x08010880 | Copy two coordinate-like bytes, invert second as 255−value, set state flags | Touch forwarding; IS300 command 1029 supplies scaled coordinates |
| 0xC0 | 0x08010668 | Five cases update S[0x70..0x92], copy tuning-like fields to another state block and set dirty flags | Radio/source configuration suggested by fields; exact labels unverified |
| 0xE0 | 0x0800FCBC | Key press/release conversion to internal key codes; call 0x080092B8 | Climate/key events; direct-mode-like keys 26–29 also present |
| 0xEA | 0x0800CB78 | Write 0x87654321 to 0x20004004 and loop | Inferred watchdog/bootloader handoff; not a firmware-read handler |

The version-report builder 0x08010AD8 sets opcode 0x30 and payload length 16,
copies the exact string at 0x08010B14 and calls framing routine 0x08005A60.
The printable space at file offset 0xEB13 belongs to the adjacent address literal;
the identifier starts at 0xEB14. Its framed report is:

```text
2E 30 10 54 4F 59 4F 2D 56 32 2E 30 2D 32 33 30 39 31 35 00
```

### 0x83 parameter switch

Entry requires F bit 0. “Boolean” means zero clears a bit, any nonzero value
sets it. State names are deliberately not invented from a bit offset alone.
Unless an explicit queue operation is listed, the common tail attempts
Q(1,2,event<<8), or Q(1,3,event<<8) for events 0x81/0x82. This requires a
nonzero send flag, F bit 4, and S[0xDC] != 0xFF. Parameters 21–34 suppress
that common transmission; some still perform their own explicit queue calls.

| Parameter | Case address | Verified state action | Event / qualification |
| --- | --- | --- | --- |
| 0 | 0x08010090 | Boolean S[0xCA] bit 0 | 0x11 |
| 1 | 0x080100BE | Boolean S[0xCA] bit 1 | 0x11 |
| 2 | 0x080100EC | Boolean S[0xCA] bit 2 | 0x11 |
| 3 | 0x0801011A | Boolean S[0xCC] bit 0 | Sets r5=0x14, leaving event register r4=0; do not assume intended event 0x14 |
| 4 | 0x0801014A | No state action | Suppress common send |
| 5 | 0x0801014E | Value ≤7 → S[0xCA] bits 3–5 | Sets r5=0x14, r4 remains 0; invalid value suppresses send |
| 6 | 0x08010172 | Value ≤4 → S[0xCB] bits 0–2 | 0x15; absolute mode candidate |
| 7 | 0x08010196 | Value ≤3 → S[0xCB] bits 3–4 | 0x15 |
| 8 | 0x080101BA | Set S[0xD7] bit 6 | Event register remains 0 |
| 9 | 0x080101CE | Clear 12 bytes starting S+0x2E | Event register remains 0 |
| 10 | 0x080101DC | Clear 30 bytes starting S+0x3A; Q(0,13,0) | Event register remains 0 |
| 11 | 0x08010148 | No action / default branch | Suppress common send |
| 12 | 0x080101F4 | Value ≤3: zero clears S[0xCB] bit 7; nonzero sets bit 7 and bits 5–6 | Zero →0x17; nonzero →0x12 |
| 13 | 0x0801024A | Boolean S[0xCC] bit 1 | 0x11 |
| 14 | 0x08010248 | Boolean S[0xCC] bit 2 | 0x11 |
| 15 | 0x08010246 | Boolean S[0xCC] bit 6 | 0xB5 |
| 16 | 0x08010244 | Boolean S[0xCD] bit 2 | 0xB5 |
| 17 | 0x08010242 | Boolean S[0xCA] bit 6 | 0x14 |
| 18 | 0x08010240 | Boolean S[0xCD] bit 3 | 0x81 |
| 19 | 0x0801023E | Boolean S[0xCD] bit 4 | 0x81 |
| 20 | 0x08010148 | No action / default branch | Suppress common send |
| 21 | 0x0801023C | Values 1–5 set a 0xAA marker and Q(1,1,((value<<2)&0xFF)<<8) | Explicit queue only; common send suppressed |
| 22 | 0x0801023A | Set 0xAA marker; Q(1,1,0x300) | Explicit queue only; common send suppressed |
| 23 | 0x08010238 | Set 0xAA marker; Q(1,1,10) | Explicit queue only; common send suppressed |
| 24 | 0x08010148 | No action / default branch | Suppress common send |
| 25 | 0x08010148 | No action / default branch | Suppress common send |
| 26 | 0x08010148 | No action / default branch | Suppress common send |
| 27 | 0x08010148 | No action / default branch | Suppress common send |
| 28 | 0x08010148 | No action / default branch | Suppress common send |
| 29 | 0x08010148 | No action / default branch | Suppress common send |
| 30 | 0x08010148 | No action / default branch | Suppress common send |
| 31 | 0x08010148 | No action / default branch | Suppress common send |
| 32 | 0x08010148 | No action / default branch | Suppress common send |
| 33 | 0x08010148 | No action / default branch | Suppress common send |
| 34 | 0x08010148 | No action / default branch | Suppress common send |
| 35 | 0x08010236 | Value ≤5 → S[0xCE] bits 3–5 | 0x41 |
| 36 | 0x08010148 | No action / default branch | Suppress common send |
| 37 | 0x08010234 | Value ≤2 → S[0xCC] bits 3–4 | 0x5E |
| 38 | 0x08010232 | Value ≤6 → S[0xCF] bits 0–2 | 0x82 |
| 39 | 0x08010230 | Value ≤8 stored in S[0xDE] and word at 0x2000000C | Suppress common send |
| 40 | 0x08010148 | No action / default branch | Suppress common send |
| 41 | 0x0801022E | No state action | Default common tail, event register remains 0 |
| 42 | 0x08010148 | No action / default branch | Suppress common send |
| 43 | 0x0801022C | Value ≤3: zero clears S[0xCF] bit 5; nonzero sets bit 5 and bits 3–4 | 0x17 |

Parameters ≥44 take the default branch. Non-boolean range checks operate on
unsigned received bytes, so “≤4” means 0–4, not signed negative numbers.

For parameter 6 the exact setter is at 0x08010172; it uses BFI to insert value
into three bits, sets r4=0x15, and enters the common tail. This is absolute
selection inside this image, not repeated mode-key cycling.

CAN builder 0x0800F094 has a standard-ID 0x770 event-0x15 branch. With its
low event byte zero it builds DLC 8, prefix `40 06 3B 15`; byte 4 gets mode
contributions 0→0x10, 1→0x20, 2→0x00, 3→0x30, 4→0x40. Other state contributes
additional bytes. It calls the bxCAN transmitter at 0x08002EEA on 0x40006400.
Queue-to-builder reachability is not proven; these are not recovered Crown BEAN
or AVC-LAN packets, and outlet names for mode values remain unverified.

### 0xE0 key switch

F bit 0 gates the handler. Nonzero R[3] is a press; zero goes to release
processing without selecting a new key. Below, “special” cases also set S[0xD7]
bit 4. Mapped keys are stored at 0x200000E8. The common path uses another
state byte at 0x20000155 as a gate, sets a timer/flag, and invokes 0x080092B8.
Names derive from the existing app mappings/live results, not solely this image.

| Key | Case address | Internal code | Known interpretation |
| --- | --- | --- | --- |
| 0 | 0x0800FED0 | Clear / default | No mapped key |
| 1 | 0x0800FD28 | 0x8C | Power |
| 2 | 0x0800FD30 | 0x81 | Left temperature down |
| 3 | 0x0800FD38 | 0x80 | Left temperature up |
| 4 | 0x0800FD40 | 0x83 | Right temperature down |
| 5 | 0x0800FD48 | 0x82 | Right temperature up |
| 6 | 0x0800FED0 | Clear / default | No mapped key |
| 7 | 0x0800FED0 | Clear / default | No mapped key |
| 8 | 0x0800FED0 | Clear / default | No mapped key |
| 9 | 0x0800FD50 | 0x89 | Fan down |
| 10 | 0x0800FD58 | 0x88 | Fan up |
| 11 | 0x0800FED0 | Clear / default | No mapped key |
| 12 | 0x0800FED0 | Clear / default | No mapped key |
| 13 | 0x0800FED0 | Clear / default | No mapped key |
| 14 | 0x0800FED0 | Clear / default | No mapped key |
| 15 | 0x0800FED0 | Clear / default | No mapped key |
| 16 | 0x0800FD60 | 0x8B | DUAL |
| 17 | 0x0800FED0 | Clear / default | No mapped key |
| 18 | 0x0800FD68 | 0x90 | Front defrost |
| 19 | 0x0800FED0 | Clear / default | No mapped key |
| 20 | 0x0800FD70 | 0x92 | Rear defrost |
| 21 | 0x0800FD78 | 0x8A | AUTO |
| 22 | 0x0800FED0 | Clear / default | No mapped key |
| 23 | 0x0800FD80 | 0x8D | A/C |
| 24 | 0x0800FED0 | Clear / default | No mapped key |
| 25 | 0x0800FD88 | 0x8E | Recirculation |
| 26 | 0x0800FD90 | 0x95 | Direct mode candidate; outlet unverified in this image |
| 27 | 0x0800FD98 | 0x94 | Direct mode candidate; outlet unverified in this image |
| 28 | 0x0800FDA0 | 0x96 | Direct mode candidate; outlet unverified in this image |
| 29 | 0x0800FDA8 | 0x97 | Direct mode candidate; outlet unverified in this image |
| 30 | 0x0800FED0 | Clear / default | No mapped key |
| 31 | 0x0800FED0 | Clear / default | No mapped key |
| 32 | 0x0800FDB0 | 0x91 | Unidentified |
| 33 | 0x0800FED0 | Clear / default | No mapped key |
| 34 | 0x0800FED0 | Clear / default | No mapped key |
| 35 | 0x0800FED0 | Clear / default | No mapped key |
| 36 | 0x0800FDB8 | 0x8F | Mode cycle; live Crown confirmed |
| 37 | 0x0800FDC2 | 0x93 | Unidentified |
| 38 | 0x0800FDCA | 0x98 (special) | Unidentified special key |
| 39 | 0x0800FDE6 | 0x99 (special) | Unidentified |
| 40 | 0x0800FE00 | 0x9C (special) | Unidentified |
| 41 | 0x0800FE1A | 0x9D (special) | Unidentified |
| 42 | 0x0800FE34 | 0x9E (special) | Unidentified |
| 43 | 0x0800FE4E | 0x9F (special) | Unidentified |
| 44 | 0x0800FE68 | 0xA0 (special) | Unidentified |
| 45 | 0x0800FE82 | 0xA1 (special) | Unidentified |
| 46 | 0x0800FE9C | 0x9B (special) | Unidentified |
| 47 | 0x0800FEB6 | 0x9A (special) | Unidentified |

Keys ≥48 take the default clear path. The TOYO internal codes for keys 26–29
are distinct from the mode-cycle key 36, but accepting a key and emitting a
working vehicle request are separate questions. Those keys were already tried
against the live Crown firmware without airflow feedback changes.

### Other handler subcommands

**0x84 amplifier/audio:** every invocation first queues Q(3,1,(p<<8)|v),
even if the secondary F-bit-5 path is disabled. The secondary switch has:

| Parameter | Secondary action |
| --- | --- |
| 0, 7, 8 | No mapped secondary setting |
| 1 | If value ≤14 use value+9, else 0; call 0x08004EBC with setting 0x23 |
| 2 | Same range/transform; setting 0x24 |
| 3 | Value 8 →0xB0, other values →0xB1; setting 0x1F |
| 4 | Value 2–12 →value+9, else 0; setting 0x20 |
| 5 | Same range/transform; setting 0x22 |
| 6 | Same range/transform; setting 0x21 |
| 9 | Nonzero →1, zero →0; setting 0x27 |
| ≥10 | No mapped secondary setting |

Do not infer unsupported volume/wake commands from the absence of a secondary
case: all parameters were first queued through group 3. The APK uses parameter
7 for volume and parameter 8 for amplifier enable/wake.

**0x90 queries:** all mapped request codes below queue group 0; unlisted
codes take the no-action branch. Event numbers are internal queue identifiers.

| Request code | Event | Value | Case address |
| --- | --- | --- | --- |
| 29 | 5 | 1 | 0x080105E6 |
| 30 | 5 | 0 | 0x080105F2 |
| 35 | 12 | 0 | 0x0801063A |
| 36 | 11 | 0 | 0x080105C2 |
| 38 | 8 | 0 | 0x0801062E |
| 39 | 13 | 0 | 0x08010646 |
| 40 | 3 | 0 | 0x080105FE |
| 42 | 6 | 0 | 0x080105CE |
| 43 | 7 | 0 | 0x080105DA |
| 48 | 16 | 0 | 0x08010616 |
| 49 | 10 | 0 | 0x0801060A |
| 50 | 9 | 0 | 0x08010622 |
| 53 | 4 | 0 | 0x080105B6 |
| 98 | 14 | 0 | 0x08010652 |

The version-report builder exists, but a 0x90/48 query queues event 16: do
not equate the request code with a response opcode without tracing dispatch.

**0x85 date/time-shaped input:** R[2] ≤99 →S[0x15]; R[3] 1–12 →S[0x16];
R[4] 1–31 →S[0x17]; R[5]&0x7F in 1–12 →S[0x18]; R[6] ≤59 →S[0x19].
These bounds are literal observations; do not assume the hour field is 0–23.

**0x86 touch input:** if both input bytes are zero, clear S[0xD0..0xD2].
Otherwise store first byte, set S[0xD2]=1, store 255−second byte in S[0xD1]
(with zero changed to one), mirror to S[0xD3..0xD5], and set S[0xD8] bit 2.

**0xC0:** parameter 0 sets S[0x92]=0x18 and S[0x91]=0; parameter 1 accepts
R[3]≤2 or 16 as S[0x70], stores big-endian R[4:5] in S[0x72] (divided by 10
for modes ≤2), stores R[6] in S[0x78], and chooses state 0x92/0x91 as 3/2 or
1/1; parameter 2 copies R[3] to S[0x74] and sets 9/3; parameter 3 sets 15/5;
parameter 4 copies R[3] to S[0x74] and sets 13/4. Out-of-range parameters
use the 15/5 fallback. Common code copies changed values and sets dirty flags.
No incoming arbitrary memory address is interpreted here.

**0xEA:** marker write and infinite loop, no payload-dependent flash read.
The watchdog and missing initial flash region make bootloader handoff likely,
but the bootloader's readback support is unknown. Installed FYT uploader k0/o
uses EA start, EB status, EC 128-byte block uploads, ED block acknowledgments;
it implements no firmware download. Never treat an update initiation as a query.

## Installed IS300 APK driver

`i0/fh.java:340` implements module 7 driver commands. V0 has no command-33
branch; the Alphard direct-mode command 33 is not dispatched here.

| Module 7 command | Box opcode / payload | Notes |
| --- | --- | --- |
| 0 | 0xE0, [key,pressed] | Keys 2↔4 and 3↔5 swapped when persist.fyt.reversetemp=true |
| 1 | 0xC5, [argument0,0] | Other vehicle controls; names unverified |
| 2 | 0x84, [parameter,value] | Amplifier controls |
| 3 | 0x90, [request,value] | Queries |
| 4 | 0xE5, [parameter,value] | Other controls; names unverified |
| 5 | 0x83, [parameter,value] | Generic climate/control setter; no per-parameter validation in V0 |
| 30 | No box packet | Publish callback 158 from argument0 |
| 1029 | 0x86, [scaledX,scaledY], or [0,0] | Touch forwarding; dimensions scaled to 0–255, portrait has a special height |
| 33 | No branch in V0 | Do not assume Alphard behavior |

Transport calls are `y.k.t(227, opcode, length, payload...)`; 227 is the MCU
route byte, not part of a bare 2E box frame. Toolkit command 1030 is an outer
raw route used in previous probes; it is distinct from driver command 5.
The helper currently restricts allowed command IDs and **does not permit 5**;
a native-command-5 retest requires a bounded debug-helper change first.

### Initialization and auxiliary transmissions

`fh.e.run()` sends 0x81 [s0.b.Z]; when enabled, 0x90 [48,0], then
profile-specific 0xE2 [variant]. For profile 3146167 (and 12321223/12452295),
variant is **33 = 0x21**. Profile 3080631 and related variants use 32=0x20.
These are initialization choices, not airflow values. Many other profiles share
this class and send other 0xE2 values; they do not establish TOYO support.

- Volume task: 0x84 [7,table[clamp(volume,0,36)]]. Table:
  0,3,6,9,12,14,16,18,20,22,24,26,28,30,32,34,36,38,40,42,44,46,48,50,
  51,52,53,54,55,56,57,58,59,60,61,62,63.
- Some profiles register an audio task sending 0x88 [audioState|128]; not all
  profiles enable this task.
- Time task: 0x87 [hour,minute].
- Source-change task: source 11/13 sends 0xE3 [1]; otherwise 0x84 [48,5],
  then 0xE3 [0].
- For selected initialization profiles, 0x84 [8,1] is also sent.
- Live amplifier recovery was observed after wake/enable [8,1] and volume
  [7,5]. Do not attribute recovery exclusively to one of those packets.

### IS300 amplifier meanings used by the app

| Parameter | Meaning | App range / values |
| --- | --- | --- |
| 1 | Fade | 0–14 |
| 2 | Balance | 0–14 |
| 3 | ASL | 8 on, 1 off |
| 4 | Bass | 2–12 |
| 5 | Treble | 2–12 |
| 6 | Mid | 2–12 |
| 7 | Volume | 0–63 on wire, UI volume maps through the table |
| 8 | Enable/wake candidate | 1 observed in stock initialization / live recovery |

### Receive handlers in fh.V2

Offsets here are relative to the first payload byte, excluding opcode/length.
The callbacks' field numbers are authoritative; names follow our app where known.

| Incoming opcode | Interpretation in APK |
| --- | --- |
| 0x24 | Door/state bits →fields 1–5; first two swap according to ct.X; additional bits feed j0.b0.f2 |
| 0x26 | Vehicle personalization bitfields →159–180 |
| 0x35 | Five multi-byte vehicle measurements →143–147, plus composite callback 1049 |
| 0x50 | Two-byte value →1032 |
| 0x28 | Main climate report; details below |
| 0x29 | Two bytes to ft.k, including timeout 380 |
| 0x61 | Bitfields / nibble status →106–113 |
| 0x62 | OEM radio/CD state; fields 114–135, can launch stock radio/CD activities |
| 0x64 | Key events translated through f5161j; keys 20/21 handle repeated volume events |
| 0x65 | Key events translated through f5158g |
| 0x1D | Four parking values →j0.b0 / parking OSD |
| 0x1E | Four parking values plus bits →151–154 |
| 0x1F | Packed state →148–150, composite callback 1049 |
| 0x20 | Key events translated through f5155d; source-specific amplifier actions for keys 19/20 |
| 0x21 | Vehicle data →100–105 |
| 0x30 | String →ft.L, live version callback 1005 |
| 0x31 | Amp status nibbles →136,137,139,140,141,138; final byte →142 |
| 0x32 | Amp-related status: may send 0x84 [8,1]; publish field 1013 / adjust audio |

Climate 0x28 payload: byte 0 bits 7/6/5/4/3/2/1/0 →fields
10(power),11(A/C),12,59,13(AUTO),14(DUAL),15,38. Byte 1 bits 7/6/5
→18(windshield),19(face),20(feet); low nibble →21(fan). Bytes 2/3 →27/28
(zone temperatures), swapped for reversetemp; zero maps to −2, 31 maps to −3.
Byte 4 contributes fields 33,16,54,76,17. Byte 5 is ambient conversion input.
Bytes 6/8 are additional zone values →40/41 with the same sentinels. Byte 7
contributes 86,85,63,43,35,44. Byte 9 contributes 22,23,24,75. Byte 10 nibbles
→29/30. Avoid treating temperature field values as direct Celsius without the
app's established decoding; the stock service performs other conversions.

## Superset comparison and next test

Shared registered opcodes: 0x81,0x83,0x84,0x86,0x90,0xE0. TOYO also registers
0x85,0xC0,0xEA. IS300 emits 0xC5,0xE5,0xE2,0x87,0x88,0xE3, none of which
appear in this nine-entry table. Some are profile-conditional. Alternative paths
or a bootloader could handle additional commands, but that is unproven.
**Do not flash TOYO on the assumption it implements all Crown/IS300 functions.**

The direct-mode candidate on the live firmware is:

```text
Native Binder: module 7, command 5, values [6, mode]   # mode 0..4
Previously tested raw route: command 1030, [227,131,2,6,mode]
Bare box frame: 2E 83 02 06 mode checksum
checksum = (~(0x83 + 2 + 6 + mode)) & 0xFF
```

The five bare frames are 2E 83 02 06 00 74, ...01 73, ...02 72, ...03 71,
...04 70. The bare frames must not be passed to Binder command 5 as its values;
that command takes only [6,mode]. These setters have no press/release pair.

The prior 17-candidate batch already sent all five 0x83/6 values through command
1030 on IS300 3146167, climate on, AUTO off, manual fan LO, Face initial mode.
None changed airflow fields 18/19/20. A positive-control E0 DUAL command using
that route toggled and restored DUAL, so the raw transport was functional.
That rules out success under the tested conditions, not every possible mode or
configuration. It also means the firmware discovery is not a new packet candidate.

A narrowly useful retest would compare **native command 5** with the prior raw
route, while retaining IS300, fan LO and reliable climate feedback. First permit
only command 5 / parameter 6 / values 0–4 in the debug helper. Capture baseline
profile, version, AUTO, fan, mode bits, temperatures and amplifier feedback;
send one value, wait for feedback, and stop on a profile change or unrelated
state change. If it works, repeat from different initial modes to prove absolute
selection. Do not guess outlet labels or force TOYO's internal flags / vehicle
selection byte into the Crown firmware.

Live Crown cycling is separately proven: E0 key 36 press/release wraps
Face →Face+feet →Feet →Feet+windshield →Face. It does not bounce back and forth.

Prior test evidence: [lz-airflow-results.json](lz-airflow-results.json).
Related transport/history: [lz-airflow.md](lz-airflow.md) and
[raw-airflow-route.md](raw-airflow-route.md). The latter describes an earlier
Alphard candidate and is not live proof that its direct path works on IS300.
Offline firmware listing: `~/Library/CrownAndroid/firmware-analysis/can_app.thumb-linear.txt`.
Selected handler evidence: [toyo-handler-evidence.txt](toyo-handler-evidence.txt).

## APK key-translation tables

These map received box key codes to FYT key codes; they are not outgoing
climate commands. Preserve the numeric mapping where key names are unknown.

| Receive opcode | Driver table | Box key → FYT key |
| --- | --- | --- |
| 0x20 | f5155d | 1→7, 2→8, 7→2, 8→13, 9→18, 10→26, 19→4, 20→3, 21→21, 22→52, 23→22, 24→-1, 25→3, 26→4, 27→1, 28→75, 29→74, 30→64, 135→12 |
| 0x65 | f5158g | 1→34, 2→34, 3→33, 4→33, 5→35, 6→35, 7→32, 8→32, 16→31, 17→30, 18→29, 19→6, 20→5, 21→38, 22→1 |
| 0x64 | f5161j | 1→75, 2→74, 3→74, 4→53, 5→1, 6→25, 7→5, 8→58, 9→25, 10→56, 11→72, 12→38, 13→11, 14→15, 16→38, 17→62, 18→6, 19→0, 20→31, 21→30, 22→55, 23→5, 24→32, 25→32, 26→35, 27→35, 28→33, 29→33 |

## Live startup read and ambient temperature (2026-10-08)

The live Crown box (`crown-V10-240719`, IS300 profile 3146167) answered
module 7 command **3 `[40,0]`**, which the installed driver translates to
`0x90 [0x28,0]`. The initial FYT cache after headunit reboot was all zero;
the query returned power=1, A/C=1, face=1, fan=1, zones=5 (20.0°C), without
changing climate settings. Raw command 1030 `[227,144,2,40,0]` also succeeded.
The earlier request 36 did not refresh climate status. Production requests
this report on connection/profile feedback, with a shared one-second guard
against duplicate activity/overlay requests.

Ambient is **module 0 callback 40**, not module 7 callback 40 (another zone).
Installed `i0.fh.V2` feeds byte 5 of the 0x28 payload to `s0.d.A3`;
`s0.d.A3` publishes system field 40, gated by
`persist.syu.isshowouttemp`. This was false on the live unit and returned
zero. Enabling it and querying climate returned **1220**, displayed as
22°C. The encoded value is temperature tenths plus 1000; bit 28 marks
Fahrenheit. Zero is unavailable, not 0°C. The installer enables this setting.
