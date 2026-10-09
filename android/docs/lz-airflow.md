# LZ direct airflow investigation

Complete recovered TOYO application command table, parameter/key switches,
installed IS300 driver mappings, and comparison:
[TOYO / IS300 command reference](toyo-is300-command-reference.md).

## Supplied firmware image, 2026-10-08

`~/Downloads/can_app.bin` is 65,024 bytes (0xFE00), SHA-256
`f1dd084c7c7cfa986511a1d5fcf790782a7476388ca08c39c8c52b6ef30788ae`.
The reversible byte encoding is:

```python
plain = ((encoded ^ 0x6D) - 0xAC) & 0xFF
encoded = ((plain + 0xAC) & 0xFF) ^ 0x6D
```

`scripts/decode-can-app.py` validates the known reset stub and writes a separate
decoded file, refusing to overwrite the source or an existing output. Run:

```sh
python3 scripts/decode-can-app.py ~/Downloads/can_app.bin ~/Downloads/can_app.decoded.bin
```

The decoded SHA-256 is
`3cd98204205052ef3f256a84fea89bad64f4a88b57545e183b7f9d96c43ba739`.
It is ARM Thumb firmware linked at `0x08002000`, with initial SP `0x20002168`
and reset vector `0x080021C9`. File offset `0x1C8` contains the coherent Keil
reset stub; its targets include SystemInit at `0x0800A049` and the runtime
entry at `0x080020ED`. All 58 subsequent vector entries are zero or odd
addresses inside this image. Re-encoding reproduces the original exactly.
The erased tail decodes to 0xFF. Peripheral access includes the STM32 F1-style
RCC, flash and bxCAN register maps; this alone does not identify the exact MCU
or exclude compatible clones.

The readable identifier at file offset `0xEB14` is `TOYO-V2.0-230915`.
This differs from the live box's `crown-V10-240719`. Neither vendor identity
nor compatibility with the live Crown hardware has been established. No image
has been flashed.

The identifier is actively transmitted, not merely embedded metadata.
Routine `0x08010AD8` sets outgoing opcode 0x30 and length 0x10, obtains the
string at `0x08010B14` with a PC-relative ADR, copies all 16 bytes into the
outgoing payload, and calls the packet-framing routine at `0x08005A60`.
The preceding printable space in a generic strings scan belongs to the
adjacent RAM-address literal; it is not part of the identifier. The framed
version report is:

```text
2E 30 10 54 4F 59 4F 2D 56 32 2E 30 2D 32 33 30 39 31 35 00
```

No ASCII Crown, IS300, Alphard or Toyota model-name string was found in the
decoded image. The TOYO abbreviation suggests a Toyota family image, and
230915 plausibly denotes 2023-09-15, but neither establishes the intended
box model or Crown compatibility. Version reports from this image and the
live box are different. CAN transmit routines for IDs 0x770 and 0x7C6 are
present; they are not proof of compatibility with the JZS171's older networks.

### Confirmed headunit-side command dispatch

The routine at `0x08005A28` searches nine eight-byte opcode/function entries at
`0x08011B28`, comparing the opcode with byte zero of the receive buffer at
`0x200008C8`, then calls the matching handler.

| Opcode | Handler address, Thumb bit included |
| --- | --- |
| 0x81 | 0x08010551 |
| 0x90 | 0x08010575 |
| 0x83 | 0x08010045 |
| 0x84 | 0x0800FF25 |
| 0x85 | 0x08010811 |
| 0x86 | 0x08010881 |
| 0xC0 | 0x08010669 |
| 0xE0 | 0x0800FCBD |
| 0xEA | 0x0800CB79 |

The `0x83` handler switches on receive-buffer byte two (parameter).
**Parameter 6 has an absolute value handler** at `0x08010172`:
it accepts byte-three values 0–4, writes the value to bits 0–2 of state byte
`0x200007DC + 0xCB`, and selects internal event `0x15`. This is concrete
support for an absolute setter in this image, rather than evidence derived
only from the Android UI. The outlet names corresponding to the five values
are not yet established for the Crown.

There are important dispatch conditions. Entry requires bit zero of the byte
at `0x20000066`. The common tail at `0x080104FC` requires bit four of that byte
and state byte `0x200007DC + 0xDC` not equal to 0xFF before enqueueing event
`0x15` via `0x0800910C`. Those flags' meanings have not yet been identified.
This does not prove that the same setter exists or can be enabled in the live
`crown-V10` firmware; the earlier 0x83/6 live batch produced no airflow change.

A separate CAN transmit builder at `0x0800F094` builds standard-ID `0x770`
frames. Its event-0x15 branch encodes the same mode field into byte four's
high nibble as 0→0x10, 1→0x20, 2→0x00, 3→0x30, 4→0x40, with prefix
`40 06 3B 15`, and submits through the bxCAN routine at `0x08002EEA` using
peripheral base `0x40006400`. The queue-to-builder reachability is not yet
proven. These CAN bytes are not a recovered Crown BEAN/AVC-LAN command.

Offline metadata and a preliminary linear Thumb listing are saved under
`~/Library/CrownAndroid/firmware-analysis/`. The listing contains embedded
literal pools and switch tables interpreted as instructions; use function
boundaries and control flow, not the linear listing alone, as evidence.

### Firmware readback investigation

No flash-read or arbitrary-memory-read command has been identified in the
nine-entry application opcode table. The inspected 0x90 handler queues
predefined state-report requests, rather than accepting a memory address.

The 0xEA handler at `0x0800CB78` loads constant `0x87654321`, stores it at
RAM address `0x20004004`, and loops indefinitely. Watchdog initialization is
present at `0x0800C97C`. This is consistent with a watchdog-driven bootloader
handoff, but the destination code and its protocol are not in this image.
The application also checks a word at `0x20004000` against `0x20171012` at
`0x0800C954`, using the same marker/loop path if it does not match.

The supplied image begins at `0x08002000`: it does not contain the first
8 KiB at `0x08000000–0x08001FFF`, where a custom bootloader is a plausible
explanation for the handoff. Its command set therefore remains unknown;
the absence of a read command in the application cannot rule out bootloader
readback. The installed FYT updater's EA/EB/EC/ED path uploads blocks and
receives status/block acknowledgments; it does not implement firmware download.
No bootloader-entry command was sent during this analysis.

Recovered from the installed `com.syu.canbus` APK, specifically
`Air_Activity_All_NewAdd_HP` and `Air_Activity_WC_YL_Toyota_UI`.
These are software mappings, not proof of compatibility with the Crown box.

| LZ profile family | Face | Face + feet | Feet | Feet + windshield | Other |
| --- | --- | --- | --- | --- | --- |
| Toyota / Alphard WC climate handlers | 26 | 27 | 29 | 28 | Front-mode handlers are not wired in the inspected class's `init()` |
| Camaro 2017 (2163141), Equinox 2017 (2294213) | 15 | 16 | 17 | 18 | The automatic variants instead expose mode up/down 23/24 |
| Dodge RAM1500 (6357447, 6422983) | 15 | 16 | 17 | 18 | |
| GMC Sierra / Silverado 2019, Cadillac CT5 screen profiles | 14 | — | 15 | — | Windshield 16; individual outlet controls |
| Alfa Romeo (7930309) | 13 | — | 14 | — | Windshield 15; right outlets 17/18/19 |
| Geely Boyue 2018 (8782277, 8847813) | 9 | 11 | 10 | 12 | |

The Terrain profile (2228677) shares the Camaro/Equinox block, but the nested
switch does **not** assign its four direct mode keys. Do not infer support.

## Packet evidence

Installed MS driver `i0.gp.V0(0)` (GM) and `i0.zr.V0(0)` (RAM) emit
`y.k.t(227, 0xC6, 2, key, pressed)`.

Toyota driver `i0.hh` additionally has an absolute setter:
`y.k.t(227, 0x83, 2, 6, value)` with value clamped to 0–4.
The mapping from these values to Crown outlets is unverified.
Its command 33 sends a separate UART `5A A5 02 3D key pressed checksum`
frame. The 2621894 checksum differs from the three Alpha-screen profiles
previously investigated.

The IS300 driver uses opcode `0xE0` for keys. GM mode keys 15–18 and Boyue
keys 9–12 must not simply be submitted as IS300 keys: they overlap other
functions. Alfa/Boyue/Sierra mappings need their MS driver transport traced
before adding them to a live batch.

## Bounded live runner

Build and install the debug APK, select IS300, and turn the climate/fan on.
`FytProbeService` is debug-only and protected by `android.permission.DUMP`.

```sh
python3 scripts/probe-airflow.py        # snapshot only
python3 scripts/probe-airflow.py --run # fixed 17-candidate batch
```

The batch keeps the selected profile. It tries Toyota 3D keys 26–29,
GM/RAM C6 keys 15–18, Toyota 83 parameter 6 values 0–4, and Toyota E0
keys 26–29 using module 7 command 1030. Every button press has a release;
absolute setters do not. Snapshots record airflow and other climate fields.
It stops on missing snapshots, a profile change, or a non-airflow setting
change. It does not automatically restore modes using an unverified command.
Results default to `/private/tmp/crown-airflow-probes.json`.

A changed airflow callback is a candidate result, not final proof: repeat the
same command from different starting modes while no one touches the controls.
## Live results, 2026-10-08

All 17 candidates completed on profile 3146167 with climate and A/C on,
manual fan LO (1), and initial Face mode. None changed airflow callbacks
18/19/20. A separate positive control using the same command 1030 transport,
`[227, 0xE0, 2, 16, 1]`, changed DUAL 0→1; a second paired press restored
DUAL to 0. Thus the transport works for a known command, while these candidate
mode packets produced no observed airflow response from this starting mode.
This does not establish that every LZ protocol or physical box lacks support.

The first attempt stopped when AUTO adjusted the fan; a second attempt at a
higher manual fan level was interrupted for the user's request to use LO.
Only the complete LO run is the result reported here.

`lz-airflow-results.json` contains compact snapshots from the complete LO run
and transport check. The headunit was left at LO, Face, 20°C both sides, A/C
on, and DUAL off. Stock OSD suppression can be changed by the running app;
callback 1001 is recorded alongside the climate fields.

For a standalone positive control:

```sh
python3 scripts/probe-airflow.py --check-transport
```

Optional `--power-on` uses verified IS300 power/fan keys to prepare an off
system. Optional `--manual-fan` increases fan one step to leave AUTO; omit
both when the user has already set LO.

## MCU receive path and firmware extraction, 2026-10-08

The box reports `crown-V10-240719` through module 7 field 1005 (string).
This is a firmware version, not a dump or a hardware/chip identification.

The installed MS APK exposes raw MCU-forwarded CAN-box data through module 7
field **1019**. In `i0.gt.q1`, subscribing with initial-update flag 1 sets
`f5584h`; `y.i.f` handling MCU opcode `0xE9` publishes the bytes after the
MCU opcode to that callback. The original driver still receives the packet.
This avoids opening a second reader on the MCU serial device, which could
consume bytes intended for MS. Other MCU paths also publish to 1019, so retain
raw chunks rather than assuming every callback is an LZ frame.

The debug-only `FytProbeService` now supports `rawCan=true` and
`captureSeconds=1..60`, and requires command -1 in this mode. The host tool
preserves chunks/logs and extracts checksum-valid LZ frames, including frames
split across callbacks:

```sh
python3 scripts/capture-canbox.py --seconds 30 --output /private/tmp/crown-canbox.json
```

The host grants a temporary background-service allowance and subscribes only;
it sends no CAN-box commands. MS's raw-publication flag remains enabled after
unsubscribe until MS restarts; no APK modification or service restart is used.
The initial `[0]` callback is a placeholder, not a received box frame.

Live capture received `2E 24 02 00 00 D9` and
`2E 28 0B 00 50 05 05 00 7A 00 00 00 00 00 F8` with valid checksums.
The current profile reported **8126903**, listed as Toyota all-compatible
2.0 air conditioning in the reference profile database. It was already selected
before this investigation; this tool did not select it. An earlier 15-second
capture received only the placeholder and cannot establish absent readback
support. Temporary `persist.lsec.debug_mcu=1` logging corroborated incoming
MCU `E9` frames; it was restored to its original empty value.

The LZ updater (`k0.o`) uses the same MCU bridge for:

| Opcode | Direction | Meaning established by updater |
| --- | --- | --- |
| EA | Headunit → box | Begin update, two-byte count of 128-byte blocks |
| EB | Box → headunit | Update status: 0 failure, 1 ready, 2 complete |
| EC | Headunit → box | Two-byte block index plus 128 firmware bytes |
| ED | Box → headunit | Acknowledged block index; uploader sends next EC |

It reads a local file up to 2 MiB; no memory-address/read-length request or
firmware-byte return handler was found. Its `P2` also sends MCU commands
`[1,86,170]` and `[1,86,85]` before starting an update; those are update setup,
not established read requests. None of these update commands were sent live.
The receive path is now proven, but flash readback remains unestablished. A
bootloader protocol, hardware/chip identification, or analysis of a matching
box firmware image is still needed to identify a supported read operation.

Amplifier recovery: the user confirmed working sound after raw opcode 84
parameter `[8,1]` followed by `[7,5]`. The installed IS driver automatically
emits `[8,1]` in response to an amplifier status flag. Attribution to either
command alone is unverified; callback 142 previously remained 255 despite the
user-confirmed recovery.

## Public BEAN/MPX message references

Source: [specadmin/toyota-mpx MPX-codes.md](https://github.com/specadmin/toyota-mpx/blob/master/MPX-codes.md).
These are experimentally derived messages, not a Crown/IS300 compatibility
guarantee. The repository also includes an AVR driver, interface schematics,
and examples; related implementations are
[fiztech-code/BeanMPX](https://github.com/fiztech-code/BeanMPX) (Arduino) and
[aselafernando/BeanMPX-STM32](https://github.com/aselafernando/BeanMPX-STM32).

* Message ID 15: first payload byte bit 1 is MODE-button pressed; bit 0
  identifies any control-panel button press. Combining them gives 03.
  From the documented `D2 15 81` AUTO example, `D2 15 03` is an **inferred
  MODE-press candidate**, not an observed Crown frame or an absolute setter.
* Message ID FC: first payload byte bit 0 indicates face+feet; second payload
  byte bit 7 face, bit 6 feet+windshield, and bit 5 feet. Windshield-only is
  first payload byte bit 4. These describe reported state; writing these bits
  back is not established as a control operation.
* The examples omit the complete wire framing. `mpx.cpp` separately encodes
  priority/length, destination, message/data, CRC, and EOM. These byte strings
  are not FYT command arrays and must not be submitted as LZ opcode payloads.

No direct airflow-setting BEAN message was recovered from these repositories.
The Crown EWD page 229 shows the display/control-panel path to the instrument
panel ECU over **TX3+/TX3− → TX+/TX−**, separate from the five-wire S1 servo.
This two-wire interface warrants checking AVC-LAN rather than assuming the
touchscreen command uses single-wire BEAN. The analogous
[GX470 A/C reverse-engineering project](https://github.com/0xAl3xH/gx470-ac-reverse-engineering)
explicitly investigates AVC-LAN between its display and A/C gateway; it is a
transport lead, not a Crown message mapping.

[KostyaSha/bean-cracker](https://github.com/KostyaSha/bean-cracker) supplies
monitor/logger/sender/replay tooling and a Prius capture, not an IS300/Crown
direct-mode command. Do not conflate the decoder's UART traffic, BEAN traffic,
and AVC-LAN traffic merely because the product is sold as a CAN box.
