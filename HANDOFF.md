# Crown FYT parity and reliability handoff

Updated: 13 October 2026. Repository: `/Users/malonso/Code/toyota-launcher`.
Branch at handoff: `main`.

## Objective and current state

Current priorities (13 October): CarPlay audio stability and blank Now Playing
metadata, ahead of any DSP work. The user deprioritized
much of the broad feature backlog and reported both skipping and sudden loudness
changes. The displayed volume did not change; no navigation, Siri, call or other
obvious trigger was observed. DSP remains paused. Do not expand optional feature
work ahead of investigating these actual playback symptoms.

The persistent CarPlay music-focus correction is in the current signed APK, but
installation and iPhone playback acceptance remain unconfirmed. Treat the loudness
symptom as unresolved: unchanged master volume suggests downstream gain/mixing,
not proof of a particular cause. Current source separates native media states 0/1
from playback status 2048/2049 and voice/call notices. FYT route 157 and auxiliary focus
still follow native media transitions; captured source shows source-10 media can
participate in navigation-active ducking. Correlate native audio states, mixer-route
writes and focus events during real playback before further routing changes. A proven playback/mixer mapping error is now
corrected as described below; the earlier periodic renewal experiment was withdrawn. Credential-free `CrownProjection` logs cover those transitions
and actual mixer/volume/mix-setting feedback. Never
claim the focus correction fixes loudness swings without an installed-build test.

The broader FYT parity backlog is retained for reference but deprioritized by the
user. Factory radio preset import is explicitly excluded. Resume broader features
only when the user makes them a priority, with capability checks for actual hardware.
The recent projection work closed an audited set of gaps; it did not establish
exhaustive parity with every factory application or FYT unit.

The broader audit findings below remain open and parked. The 12 October continuation
implemented the startup ownership fix and made partial progress on panel control
and radio feedback; subsequent work implemented video failure reporting/recovery
and truthful readiness. Multi-call framing, controls and caller lookup are now
implemented too. Physical acceptance and the other feature areas remain open.

### Latest investigation: blank CarPlay Now Playing metadata

- User reports all title/artist/album fields blank / No track information on the
  last physical check. Keep this issue open; the metadata-ready authority fix
  does not establish delivery of track text. Factory notification113 kind1 Parcel
  framing and known field names/types match Crown's parser. No confirmed missing
  metadata-enable command was found in the available factory Java paths.
- Found a validation gap: previous UI checks used the canned preview song. Added
  an emulator-only live metadata mode and a debug fixture that parses real Binder
  Parcel shapes, dispatches to the actual service metadata handler on its worker,
  then checks the real screen/observers. It bypasses native receiver ownership
  acceptance via debug reflection; it is NOT a real iPhone/receiver delivery test.
- Live-service GUI checks pass full title/artist/album/timing/status, partial title
  and pause updates while retaining other fields, and clearing back to placeholders.
  Report: `android/docs/carplay-metadata-live-ui-emulator-results.json`. That report
  retains its exact APK hash. Script: `scripts/verify-carplay-metadata-live-ui.py`.
  The separate434-unit-test state/command checkpoint remains valid; this continuation
  adds read-only diagnostics and debug validation. Debug/release builds and lint pass.
- Added payload-free native callback receipt, accepted field/present-text and
  ignored phase/attempt diagnostics. They record no song text, phone identifier or
  artwork path. Investigation/scope:
  `android/docs/carplay-metadata-investigation-results.json`.
- Next physical check must distinguish absent113 packets, empty text, connection
  guard rejection, and service/UI lifetime. ADB currently exposes only the owned
  emulator; no phone-delivered metadata or physical fix is claimed. CarPlay audio
  stability and this blank metadata issue remain priorities. DSP stays paused.

### Previous audit: CarPlay command payloads and metadata ownership

- Audited the factory compiled native listener, state observers, call/voice
  handlers and f.c button dispatch against Crown. Native call107 (active>0,
  detailed1/2), voice108 (active only1), Bluetooth SP/SH/CD actions and hotspot
  0/1 match. Native207 play/pause/toggle/next/previous payloads,208 call pulses,
  205 Siri polarity, and203 rotary/select/home payloads also match. This is a
  focused audio/control audit, not exhaustive parity across all APK/FYT profiles.
- Found an additional missed transition:113 kind2 sets factory LiveDataB to
  Now Playing ready. It is NOT a call/voice flag. Once ready, the factory ignores
  native high playback flags2048/2049; metadata playback1/2 owns the shared status.
  Crown ignored the readiness event, allowing older flags to overwrite newer
  metadata. Wired the event to firmware status and reset ownership at native
  disconnect, cleanup and new attempt. Corrected whole-value high-flag comparison
  by reusing the independently traced decoder. These are status corrections;
  they are not established causes of the audible loudness change.
- **434 JVM tests**, debug/release builds and lint pass. Added metadata-ready
  authority, lifetime reset and exact raw-value regression checks. The production
  listener/firmware policy probe uses real Binder frames for113-ready,113-metadata
  and110-audio status, alongside the earlier real-Handler mixing regressions.
  Both real-Binder metadata ownership and real-Handler mixing checks pass on the
  current debug APK: `android/docs/carplay-audio-state-emulator-results.json` has
  its matching hash. Current APK is platform-signed and certificate-verified; no
  physical deployment/test is claimed.
- Report/source hashes: `android/docs/carplay-command-audit-results.json`.
  The previous playback/mixer mapping correction remains in place; periodic
  refresh remains removed. DSP and optional feature expansion remain paused.

### Previous correction: playback status was incorrectly holding CarPlay mixing

- The user's challenge to the trigger exposed a real state-transition bug. Factory
  `$CarPlay.AudioState`0/1 goes to LiveData y -> service observer H (selector10),
  which requests SYSTEM/MAY_DUCK and posts mixer runnable I immediately on1 or
  after3s on0. That runnable rereads y and sends157[1/0]. 2048/2049 instead goes to
  LiveData A -> observer N (selector0), publishing playback status and guarded
  source/status handling. Metadata playback1/2 also writes A. This observer does
  not directly send157 or request guidance focus. The native listener's B guard
  can suppress high playback flags; it does not turn them into mixing commands.
- Crown incorrectly mapped2049/2048 to navigation-on/off. In sequence
  **1 ->2049 ->0**, audio stopped but phantom navigation kept157 enabled, so FYT
  could remain quiet until its backend countdown expired. Playback2049 could also
  auto-enable the headunit Navigation mixing setting if callback14 had reportedoff.
  That possible historical setting change is unconfirmed; no original value is
  known, so do not blindly overwrite it.
- Corrected native dispatch: only0/1 changes mixing;2048/2049 stays in recovered
  playback status. Actual repeat native1 reposts157, and native0 rearms the factory
  3s grace. Playback notifications cannot start, stop or prolong mixing. Continuous
  CarPlay music focus remains separate and persistent. Radio/source ownership and
  Android Auto's own guidance inputs retain their existing guards.
- **Withdrawn:** the earlier20s periodic refresh experiment. It could perpetuate
  the incorrectly enabled attenuation and bypass the backend failsafe. Its five
  lease tests and debug probe/script were replaced by six transition regressions
  and a production-dispatcher/real-Handler probe. The old lease report is marked
  superseded; earlier narrative below is historical and must not guide new work.
- **431 JVM tests**, debug/release builds and lint pass. The emulator production
  dispatcher passes playback-only no-mix,1->2049->0 release after3s, no release
  cancellation from later2049, actual mixing surviving playback2048, and repeat-on
  framing. Report: `android/docs/carplay-audio-state-emulator-results.json`.
  Source/bytecode path and corrected interpretations:
  `android/docs/carplay-loudness-source-results.json`. Current signed APK contains
  this correction; physical headunit/iPhone symptoms remain unverified. Optional
  parity work and DSP stay parked.

### Historical follow-up: confirmed Android music-stream gain path

- Used the SDK's exact-method DEX disassembly to corroborate the previously
  reconstructed mixer. AudioDevice.S modes 8/9/10 select the same branch, apply
  b0 when Q0 is active, and pass its result to a.d.p. Independently readable
  a.d/base.a methods show that this writes Android STREAM_MUSIC volume. When
  mixing clears, it can restore that stream to its configured maximum. This
  explains how perceived music gain can change with unchanged FYT master feedback;
  the actual event on the user's unit is still unobserved.
- Factory CarPlay's compiled native-media observer requests legacy
  STREAM_SYSTEM/MAY_DUCK and sends157 immediately on on, after3s on off. Its
  auxiliary listener is a no-op; full STREAM_MUSIC/GAIN is separate. Crown's
  current separation matches this. Do not simply remove157 or force Android
  music volume to maximum: those actions would bypass the traced prompt path.
- Added passive Android stream-volume change observations (voice/system/music)
  to credential-free projection logs, including old/new stream index and reported
  headunit volume. These broadcasts only aid diagnosis; they never drive routing
  or volume commands. Existing callback111/mix/focus/native-state logs remain.
- Evidence/hash/bytecode coordinates are appended to
  `android/docs/carplay-loudness-source-results.json`. The timer regression report
  below remains scoped to its matching APK; this follow-up changes diagnostics
  only. Debug/release builds and lint pass; the 430-test lease/policy checkpoint
  remains applicable. The updated debug APK is platform-signed and certificate-
  verified. Its new passive broadcast logging is compiled, with physical callback
  delivery still unverified.
- Next real test: correlate any mid-song quiet-to-louder jump with the actual
  Android stream index and Q0 feedback around the60-second expiry. Determine
  whether the initial lower gain is appropriate, rather than merely retaining it.
  The saved ADB endpoint was unreachable at the last bounded check; no new
  physical test or deployment is claimed. DSP and optional parity work stay parked.

### Previous continuation: CarPlay loudness investigation and native mixer lease

- User reports unchanged displayed volume, no apparent prompt/call, and a jump
  within the same song. CarPlay was initially quieter and became louder at the
  jump. The timing relative to playback start remains unknown. This strengthens
  the mixer-expiry hypothesis; it does not prove the cause on the headunit.
- Found a concrete contract mismatch: MS command 157 sets a navigation/mixing
  countdown to 60 and its one-second timer expires/recalculates it. Crown treated
  submitted routes as permanent latches and coalesced repeats. The reconstructed
  native mixer includes CarPlay/source-10 media in a navigation-active gain branch;
  its independently readable b0 applies the configured mix ratio. Expiry can
  therefore remove attenuation without changing master-volume feedback. Other
  navigation owners and stream-activity logic can also affect the actual flag.
- Corrected active Crown-owned 156/157 leases with a 20-second refresh. Refresh
  stops on media/prompt end, owner reset/close, or unavailable mixer capability.
  Navigation release keeps its existing three-second grace without renewal. Call
  command 159 is not renewed. Mix levels, source choice and master volume are not
  altered. Added read-only callback-111 actual navigation-active feedback and
  reported volume/mix-level diagnostics alongside existing focus/route logs.
- **430 JVM tests**, debug/release builds and lint pass. Tests simulate three
  minutes of uninterrupted media across the native lease boundaries, and verify
  bounded writes, voice/call distinctions, grace, radio prompts and capability loss.
  The real Android Handler emulator probe also passed renewal at ~20 seconds,
  media stop at ~22 seconds, release at ~25 seconds and no later renewal. Report:
  `android/docs/carplay-audio-lease-emulator-results.json`. The final build with
  additional read-only feedback logging passed the same focused check; its debug
  APK hash matches the report.
- Source hashes, precise source coordinates and limitations:
  `android/docs/carplay-loudness-source-results.json`. The earlier persistent
  CarPlay music-focus correction is retained. No headunit/iPhone playback test or
  audible-volume fix is claimed. The signed APK is prepared, not installed there.
- **Important remaining distinction:** keeping a lease alive can keep an existing
  quieter mix active. It fixes unexpected expiry, but does not establish that the
  initial attenuation is appropriate. Do not blindly remove the factory 157 route:
  captured CarLink also uses it for media. Next headunit test should play the same
  track for over two minutes and correlate actual mixer feedback, volume/mix values,
  native media states and focus events; then verify prompt/call return behavior.
  Resolve any persistent quietness separately, using the observed gain path.

### Previous continuation: wired Android Auto phone identity and HFP re-link

- Added per-GAL peer identity from the captured Bluetooth endpoint's pairing
  callback. The captured listener explicitly calls the string `phoneAddress`.
  Only normalized non-placeholder identities authorize wired re-link; changed or
  malformed reports after identity retire trust for that session. Closing the GAL
  retires identity. The currently linked HFP phone never substitutes for this.
- AUTO_USB now permits re-linking that same paired phone, waits for confirmed
  live HFP feedback, and preserves the USB/GAL session. Different-phone wired
  transfer returns unavailable without staging discovery, submitting a Bluetooth
  connect or retiring the wired session. Wireless-origin transfer retains its
  existing readiness/response/cleanup gates, including queued capability rechecks.
- **425 JVM tests**, debug/release builds and lint pass. Captured Java/JNI checks
  pass callback identity/conflict retirement plus existing registration, request,
  focus, loopback transport and response-before-MD_BYEBYE cleanup contracts.
  Reports: `android/docs/android-auto-wired-peer-jni-results.json` and
  `android/docs/android-auto-peer-wireless-jni-results.json`; both launcher hashes
  match this debug build. This is direct synthetic Java callback evidence,
  not an actual phone-delivered pairing or HFP test. Source hashes and scope:
  `android/docs/android-auto-session-peer-source-results.json`.
- Actual USB phone identity/callback delivery and HFP re-link need headunit/phone
  acceptance. Different-phone wired transfer, external FYT inventory completeness
  and broader physical acceptance remain open. DSP remains paused.
- Bluetooth follow-up confirmed that saved `ringtype` references are selector and
  preference operations only; no audible consumer was established. Backend-specific
  SMS ingress, ringtone playback, phone-owned photos and maintenance semantics
  remain open. OEM Bluetooth access is preserved.

### Current TODO order: CarPlay before DSP

1. **CarPlay audio physical acceptance:** install the current signed APK and test
   iPhone playback for skipping and mid-song quiet-to-louder changes. Persistent
   music focus and the incorrect playback-to-mixing mapping are corrected locally;
   neither reported symptom is confirmed resolved on the headunit. Correlate native
   states, focus, route157, mixer callback111 and Android music-stream volume if a
   loudness jump recurs. Do not restore the withdrawn periodic mixer refresh.
2. **CarPlay Now Playing metadata:** investigate all-blank title/artist/album on
   the actual headunit before resuming DSP. Capture113 kind2 readiness and kind1
   metadata with the signed diagnostic APK. Distinguish missing callbacks, empty
   text, connection-state rejection and service/page observer lifetime; fix the
   evidenced cause and verify actual phone-delivered track updates. Controlled
   native-format Binder/live-service UI checks pass, but bypass receiver ownership
   and do not close this issue. See the latest metadata investigation above and
   `android/docs/carplay-metadata-investigation-results.json`.
3. **DSP remains paused:** use the resume checklist below when the user reprioritizes
   it. Broader parity features remain parked; preset import stays excluded.

### Work priority: DSP paused at the user’s request

On 12 October the user directed work to move to the other handoff items and
return to DSP later. Do not expand DSP work until that priority changes. Factory
preset import remains excluded. Complete the prioritized CarPlay checks above
before resuming DSP. Bluetooth optional/settings and broader capability gaps stay
parked. Keep physical acceptance separate.

DSP resume checklist:

1. Finish the existing C7738 timing GUI verification before adding more controls.
   `python3 scripts/verify-dsp-effects.py --serial emulator-5554 --timing-only --install`
   The latest run passed synthetic repository/Binder and queued-disable checks,
   enable display, individual/group delay changes and disabled controls. It stopped
   at script line 199, immediately checking the restore confirmation text
   `current on/off state is kept`. This is an assertion failure, not established
   evidence of a production defect. Observe the current confirmation/readiness
   before changing code. No successful timing UI JSON was emitted; reset and
   re-enable GUI steps after that assertion were not run. The verifier exited.
   Partial results and matching APK identity are preserved in
   `android/docs/dsp-timing-c7738-paused-results.json`.
2. Remaining profile-13 controls include speaker gains, surround mode and
   sound-field position editing. Position feedback/reset is modeled; editing is not.
3. Legacy chips 6/7/10 need profile-specific EQ parameter parsing/display and
   command validation. Their band counts and Q scaling differ. The chip-10 gain
   bound is fixed, but frequency/Q editing remains unavailable. Other effects on
   profiles 14–18 and non-C7604 source trim still require native-source tracing.
4. Test actual hardware coefficients, audible behavior, native slot persistence,
   reset side effects, power/wake and callback delivery. Emulator/source evidence
   does not establish these. DU561NEW profiles 17/18 intentionally reject frequency
   edits because the traced register path does not apply them; do not enable them
   simply to expose a control.

Resume files: `DspEffects.kt`, `DspEq.kt`, `DspSubwoofer.kt`, `HeadunitState.kt`,
`HeadunitRepository.kt`, `ui/HeadunitPages.kt`, `MainActivity.kt`, debug
`DspEffectsProbeActivity.kt`/`DspEqProbeActivity.kt`, and their verification scripts.
Source evidence and historical emulator reports are in `android/docs/`; each
report retains its own APK hash. Saved sources are under
`/Users/malonso/Library/CrownAndroid/headunit/ms-installed-src/sources` and
`/tmp/crown-eq-src/sources`. Latest build: 418 passing JVM tests, debug/release and
lint pass; platform-signed debug APK certificate verified. The debug-only probe
wait adjustment was rebuilt and linted. Signed APK path/hash are recorded below.
The physical headunit was unavailable at the last check; only the owned emulator
was used. Preserve existing work in the dirty checkout; no reset/cleanup is needed.

### Previous continuation: C7738 surround and timing

- Added profile-13 surround enable via command 30/callback 32 and six timing faces:
  four channels plus front/rear groups. Command 32/callback 34 uses bounded 0–100
  raw values; the UI follows the factory's nominal 0–8 ms labels. C7604's separate
  callback-64 enable remains unchanged. Writes require actual reported enable and
  delay values, and queued dispatch rechecks enable/profile ownership.
- Restore timing requires all six delays and sound-field callback 70. The captured
  group-3 routine restores individual delays 25/12/12/0, both groups to zero and
  sound-field coordinates to 25/25, while clearing saved surround settings and
  preserving the current runtime surround enable. Confirmation explains these
  side effects. Native EQ saves, filters and bass are preserved.
- **418 JVM tests**, debug/release builds and lint pass. Synthetic repository and
  real Binder framing/queued-disable checks pass. Focused rendered UI acceptance
  stopped at the restore-confirmation assertion; see the paused-work checklist. The software-rendered emulator exceeded the probe's former four-second
  worker barrier; debug-only waits are now bounded at 30 seconds, with stack traces.
- Source evidence: `android/docs/dsp-eq-profile-source-results.json`. Physical
  timing/coefficient response and saved-setting persistence remain unverified.
  Other DSP profiles/effects and broader handoff work remain open; preset import
  stays excluded.

### Previous continuation: truthful EQ save eligibility and autosave

- Split native preset recall availability from save eligibility. Multi-custom save
  73 is offered/dispatched only with confirmed pending EQ changes (callback 72=1);
  otherwise the retained M0 routine would do nothing. Callback 74 still determines
  the available custom-slot layout. Recall does not depend on pending changes, and
  single-custom saves ignore that flag just as the captured native routine does.
- Save menus and final/queued dispatch recheck eligibility, so a lost modification
  flag cannot silently produce a success. Existing custom edits autosave their
  current slot without manufacturing a pending-change flag. Synthetic single-custom
  edits to a factory preset autosave/select Custom, matching the captured delayed
  routine's destination; its 300 ms persistence timing is not claimed by preview.
- **416 JVM tests**, debug/release builds and lint pass. The focused UI sequence
  passed unavailable/available Save states, recall after save, custom autosave,
  stale confirmation rejection and single-custom behavior. The final fresh run also
  passed. Report: `android/docs/dsp-eq-save-emulator-results.json`; its debug APK
  hash matches that build. Earlier profile reports retain their own hashes.
- Factory persistence/ordering, acoustic effects and the broader handoff features
  remain open. Factory radio preset import stays excluded.

### Previous continuation: shared profile-15 NOR/TDM EQ controls

- Added confirmed frequency/Q editing, capability-gated native saved slots and
  EQ-only reset for profile 15. The captured service selects C7738NOR7870 or
  C7738NOR7870TDM according to both TDM properties; both variants' M/P→l2→J1
  paths use frequency and Q in coefficient writes and share the 36-band public
  interface. The gain table has 21 indices with neutral 10, so the launcher uses 20.
- Standard/reset uses its distinct frequency centers and Q 3.2. Public gain values
  remain FYT steps: normal/TDM native paths apply different corrections including
  ×1.5, so dB/acoustic equivalence is not invented. Other variant-specific controls
  and resets remain separately gated. Crown keeps its existing exposed Q operating
  range 0.7–8.0, without claiming exhaustive native range validation.
- **415 JVM tests**, debug/release builds and lint pass. Repository/Binder checks
  cover profile-15 edits, native-save/recall and the complete default table. Focused
  GUI editing/save/recall/reset checks passed. Report:
  `android/docs/dsp-eq-nor-emulator-results.json`; its debug APK hash matches the
  current build. These fixtures use synthetic profile state and do not execute
  either native TDM/non-TDM implementation. Earlier DSP reports retain their hashes.
- Other DSP features, variant-specific hardware behavior and physical callback,
  persistence and acoustic acceptance remain open. Factory radio preset import
  remains excluded.

### Previous continuation: C7739/profile-16 EQ controls

- Added confirmed 36-band frequency/Q editing, capability-gated native saved slots
  and EQ-only reset for profile 16/C7739. Its M/P→l2→I1 path uses both frequency
  and Q in coefficient writes. Gain is bounded to the 21-entry table (0–20,
  neutral 10). Crown keeps the existing exposed Q operating range 0.7–8.0;
  native range extremes/acoustic effects remain unverified.
- Preview Standard/reset uses its own Q 4.7 and FC-like frequency centers,
  preserving the distinction from C7738FC's Q 5.0. Other C7739 effect/reset groups
  remain separately gated. Source evidence is in
  `android/docs/dsp-eq-profile-source-results.json`.
- **414 JVM tests**, debug/release builds and lint pass. Repository/Binder checks
  cover profile-16 editing, save/recall and complete reset defaults. Focused GUI
  parameter/save/recall/reset checks passed. Report:
  `android/docs/dsp-eq-c7739-emulator-results.json`; its debug APK hash matches
  the current build. Earlier DSP reports retain their original APK hashes.
- Other DSP features/profiles and physical callback/persistence/acoustic acceptance
  remain open. Factory radio preset import remains excluded.

### Previous continuation: DU561NEW/NEW2 applied EQ paths

- Corrected profiles 17/DU561NEW and 18/DU561NEW2 from a 24-step gain range to
  their explicit 20-step range and neutral midpoint 10. Added confirmed Q editing,
  capability-gated native saved slots and EQ-only reset with 36-band/Q-4.0 defaults.
  The existing exposed Q operating range is 0.7–8.0; no exhaustive native maximum
  or hardware/acoustic acceptance is claimed.
- Their captured b2 register path applies Q and gain, but never uses frequency;
  inherited M only updates reported/stored frequency and autosave. Frequency edits
  are therefore rejected by the backend and absent from their band detail menus.
  Acknowledged/echoed frequency metadata is not presented as proof of DSP application.
  The other profiles keep their independently traced frequency controls.
- **413 JVM tests**, debug/release builds and lint pass. Repository/Binder checks
  cover these profiles' Q/save/recall/reset and explicit frequency-write rejection.
  Focused GUI checks passed both Q-only menus, edits, native-save/recall and reset.
  Report: `android/docs/dsp-eq-du-new-emulator-results.json`; its debug APK hash
  matches the current build. Earlier DSP reports retain their own APK hashes.
- Other effects/profiles, full applied frequency semantics where unresolved, and
  physical callback/persistence/acoustic acceptance remain open. Factory radio
  preset import remains excluded.

### Previous continuation: C7738FC/profile-14 EQ controls

- Added observed 36-band frequency/Q editing, capability-gated native saved slots
  and EQ-only reset for chip 14/C7738FC. Its captured M/P paths pass frequency and
  Q/10 to the native coefficient path; gain uses 21 indices with neutral 10, so the
  launcher now uses maximum 20 for this profile. Crown retains the existing exposed
  Q operating range 0.7–8.0; an exhaustive native maximum/acoustic range is not claimed.
- Preview Standard/reset now use the FC-specific frequency table and Q 5.0 rather
  than borrowing C7738 defaults. The decompiler's numeric aliases in the Standard
  table were resolved from captured h/a.java and tagged AOSP SpellChecker constants.
  Native save 73 and reset 24 `[1]` are traced; other FC effect/reset groups stay
  behind separate gates.
- **411 JVM tests**, debug/release builds and lint pass. Repository/Binder checks
  cover profile-14 edits, save/recall and reset defaults including all 36 Q/gain
  values and distinct frequency centers. Focused GUI editing/save/recall/reset checks
  passed. Report: `android/docs/dsp-eq-fc-emulator-results.json`; its debug APK hash
  matches the current build. Verification continued from the same live profile-14
  screen after an initial failed hierarchy observation; app/emulator were not
  restarted for that observation failure. Older DSP reports keep their own hashes.
- Remaining DSP profiles/effects and physical callback, persistence and acoustic
  acceptance remain open. Factory radio preset import remains excluded.

### Previous continuation: portable subwoofer cutoffs and corrected amplifier control

- Added the modern DU561 face-0 cutoff (20–250 Hz) and separate C7738 factory
  high-pass face 0 (20–250 Hz) / low-pass face 256 (20–200 Hz). Both C7738 fields
  remain independent and use the factory Hz contract, not the speaker-filter
  low-pass ×100 scale. Missing/invalid/profile-retired feedback cannot authorize
  edits; queued cutoff and level writes recheck current state. Scalar callback 27
  HIGH_FREQ_LIMITE events are kept separate from two-value cutoff reports.
- Replaced the misleading stored-only command-36 Subwoofer toggle with Amplifier
  output: factory command 7, confirmed callback 13. This is a global MCU amp
  control, independent of the DSP profile. The UI waits for real feedback in
  production; command 36 is rejected through this API. No physical output change
  is claimed solely from a stored or echoed flag.
- **410 JVM tests**, debug/release builds and lint pass. Fresh focused checks
  passed both cutoffs, invalid-feedback hiding, the amp toggle and independent
  global-amp/profile behavior. Report: `android/docs/dsp-subwoofer-emulator-results.json`;
  its debug APK hash matches the current build. Earlier DSP reports retain their
  original hashes and are not fresh full-suite results for this artifact.
- Remaining: DU561's older raw 0–11 threshold selector interpretation, complete
  C7738 coefficient semantics (saved f.a decompilation failed), other DSP profiles
  and physical MCU/callback/persistence/acoustic acceptance. Factory radio preset
  import remains excluded.

### Previous continuation: DU561 stereo widening and spatial level

- Added confirmed DU561/chip-12 stereo widening on command/callback 64 and spatial
  intensity 0–10 on command/callback 65. The captured register paths distinguish
  these from C7604's channel-delay enable; Crown never uses DU561 callback 64 to
  enable delay controls. Zero spatial level is Off. Production displays only
  observed feedback and rechecks the current profile/revision before queued writes.
- Existing DU561 group-4 bass reset also disables both enhancements, with those
  related effects named in confirmation. Missing, malformed, disconnected or
  other-profile state cannot authorize these controls.
- **405 JVM tests**, debug/release builds and lint pass. Repository/Binder checks
  cover both controls, reset behavior, exact command 65 framing and a queued write
  rejected after invalid spatial feedback. Focused UI checks passed the stereo toggle,
  spatial 8–10/boundary, reset-to-Off, malformed-state hiding and other-profile gates.
  Report: `android/docs/dsp-spatial-profile-emulator-results.json`; its debug APK hash
  matches the current build. One failed ADB swipe interrupted the UI run after the
  reset; after confirming the same app/emulator remained live, fresh observations
  and the remaining checks completed without restarting them. The report records
  that continuation. Earlier DSP reports retain their original APK hashes.
- The owned Crown720 emulator developed native EGL crashes in app render threads
  and System UI. After confirming the probe process had exited, it was cold-booted
  with the SDK SwiftShader renderer; app data was preserved. Fresh repository/Binder
  checks pass on the restored emulator. This does not establish physical DSP effects.
- Subwoofer, other profiles/effects and physical callback/persistence/acoustic
  acceptance remain open. Factory radio preset import remains excluded.

### Previous continuation: DU561/C7738 bass controls

- Added front bass frequency/level and a confirmed boost toggle for DU561 (chip 12),
  plus front/rear bass frequency/level for C7738 (chip 13). DU561 uses direct Hz
  30–300 with 30 Off, and applied level steps 0–10; raw 11/12 gain feedback is
  retained and labeled while writes stop at 10. C7738 uses frequency indices 0–7
  and levels 0–12. The service's unsafe table-length index 8 is excluded.
- Bass-only reset sends the captured group 4. C7738 resets its two bass pairs.
  DU561 also disables bass/stereo/spatial, reloads configured subwoofer level and
  resets its cutoff; the confirmation names those related changes. Synthetic
  preview leaves the firmware-configured subwoofer level unknown. EQ saved slots,
  filters and filter types remain intact. Profile changes cannot reuse the other
  profile's Hz/index editor or gain limit.
- **403 JVM tests**, debug/release builds and lint pass. Repository/Binder checks
  verify profile units/limits, reset behavior and saved-EQ preservation. Fresh focused
  bass UI checks passed both profiles, including DU561 boost/saturation and explicit
  reset side effects. Report: `android/docs/dsp-bass-profile-emulator-results.json`;
  its debug APK hash matches the current build. Older filter/type and C7604 effects
  reports retain their own hashes; no fresh full-effects UI suite is claimed.
- Remaining work includes stereo/spatial, subwoofer and other DSP profiles/effects,
  plus hardware callback, persistence and acoustic acceptance. Factory radio
  preset import remains excluded.

### Previous continuation: DU561/C7738 filter-type controls

- Added independent high-pass/low-pass type selectors for chips 12/DU561 and
  13/C7738. Crown observes and refreshes callback 56, preserving both face IDs
  (16 high-pass, 0 low-pass). Choices use the captured 0/2/3 mapping and labels
  Butterworth, Bessel and Nink; no unsupported mathematical identity is invented
  for the factory's third label.
- Type changes keep the existing cutoff frequencies and saved EQ. Filter-only
  reset restores both types to Butterworth in the preview and sends the captured
  group-5 reset in production. Missing/invalid type or filter feedback hides the
  controls. Chip changes clear type feedback and invalidate open selections;
  queued Binder writes recheck revision, profile and current capabilities.
- **400 JVM tests**, debug/release builds and lint pass. Repository/Binder probes
  cover exact type command frames, cutoff/saved-EQ preservation, reset defaults
  and rejection of a queued type write after malformed feedback. Fresh focused UI
  checks passed both profiles' type selection, cutoff preservation, reset defaults,
  invalid-feedback hiding and stale-selection rejection. Report:
  `android/docs/dsp-filter-profile-emulator-results.json`; its debug APK hash is
  verified against the current build. Existing C7604 and EQ reports retain their
  recorded hashes and are not claimed as fresh full-suite results for this APK.
- Hardware callback ordering/delivery, persistence, acoustic behavior and other
  DSP profiles/effects remain open. Radio preset import remains excluded.

### Previous continuation: DU561/C7738 filter controls

- Added observed-feedback high-pass/low-pass filters for chips 12/DU561 and
  13/C7738. DU561 exposes its captured front filter pair; C7738 supports the
  front/rear pairs. Front/rear face IDs are checked at enqueue and Binder dispatch.
  High-pass uses 20–250 Hz; low-pass uses 30–200 in hundreds of Hz. Full uses
  the traced bypass sentinels 20 and 200.
- Filter-only reset sends 24 `[5]` and requires the complete supported filter
  feedback. It also resets filter types in the retained service, without deleting
  native saved EQ. Other profiles' bass, timing and enhancement stay gated to their
  separately traced controls. Invalid/stale/missing reports cannot authorize writes.
- **397 JVM tests**, debug/release builds and lint pass. Synthetic repository
  probes verify the new profile writes/reset and saved-EQ isolation. The focused
  emulator UI checks passed editing and filter reset on both new profiles, including
  hiding unsupported rear filters on DU561 and the untraced effects on both.
  Report: `android/docs/dsp-filter-profile-emulator-results.json`; its APK hash is
  verified against the current debug build. The older C7604 effects report retains
  its original hash; it is not a fresh full-suite result for this artifact.
  Source evidence is in `android/docs/dsp-eq-profile-source-results.json`.
- Still required: filter-type controls (captured command/callback 56), other DSP
  effects/profiles and hardware callback, persistence and acoustic acceptance.
  The broad handoff objective stays open; factory radio preset import is excluded.

### Previous continuation: DU561/C7738 EQ controls and C32107S gain range

- Added frequency/Q editing, capability-gated native saved slots and EQ-only reset
  for reported chip 12 (DU561) and 13 (C7738). Their captured factory pages and
  service use commands 15/16, save 73 and reset 24 `[1]`. Public Q is 7–80;
  Crown sends that public value without applying the factory GUI offset twice.
- Preview reset and Standard presets now use the captured 36-band defaults for
  these profiles. Saved frequency/gain/Q recall and reset erasure are modeled;
  capability flags 72/74 still determine which native slots can be offered.
- Corrected chip 10 (C32107S) gain maximum from 24 to the captured 20, giving
  Flatten a neutral midpoint of 10 and rejecting out-of-range writes/feedback.
  Advanced parameter/effect controls remain gated to traced supported profiles.
- **396 JVM tests**, debug/release builds and lint pass. The expanded emulator
  verification passed frequency/Q editing, save/recall and EQ reset on both new
  profiles, along with existing C7604 tests and Binder framing/replay checks.
  That UI report records the preceding 395-test APK; the subsequent chip-10-only
  range correction has JVM coverage and a fresh build, not a repeated UI run.
  Reports: `android/docs/dsp-eq-emulator-results.json` and
  `android/docs/dsp-eq-profile-source-results.json`.
- Source tracing and synthetic emulator feedback do not establish native I2C,
  physical callback delivery, persistence across power loss or acoustic behavior.
  Other DSP profiles/effects, physical acceptance and the remaining handoff work
  remain open. Factory radio preset import remains excluded.

### Previous continuation: restore HFP for the current projection peer

- A switch request for the phone already running wireless Android Auto can now
  restore its Bluetooth calling link without staging discovery, closing TCP or
  replacing GAL. The coordinator sends the guarded connect command, waits for
  confirmed target HFP feedback, then responds on the same live receiver. A queued
  command, changed projection peer, lost pairing/power, call or deadline cannot
  produce success. Existing already-linked/current-peer requests remain nondisruptive.
- Failed/canceled preparation now restores the previously confirmed HFP phone,
  independently of the projection peer; it no longer assumes those phones were the
  same. Unknown prior calling links are not invented. Restoration writes require
  the same attempt/projection peer and idle state, and are retired by a newer operation.
- **393 JVM tests**, debug/release builds and lint pass. Three new tests cover HFP
  relink without GAL retirement, timeout with prior-HFP restoration and projection-peer
  invalidation before reply. Fresh ordinary/wireless JNI fixtures submit OK through
  the actual session/actor path while its original socket and receiver ownership stay
  live; no replacement is allocated for relink. Ordinary cleanup is performed only
  after asserting the preserved session. Full handover and competing-stop regression
  fixtures remain passing. Reports: `android/docs/android-auto-hfp-relink-jni-results.json`
  and `android/docs/android-auto-hfp-relink-wireless-jni-results.json`.
- Scope: HFP/discovery feedback remains synthetic in these fixtures; actual reconnect,
  restoration, authenticated response receipt and physical phone identity remain
  unverified. Wired-origin switching, full external-FYT inventory and the other
  handoff features/physical acceptance are still open. Preset import remains excluded.

### Previous continuation: production wireless Android Auto phone-switch coordinator

- Wired session device requests through AndroidAutoUsbReceiver to a serialized
  AutoPhoneHandover owned by ProjectionService. The current supported origin is an
  established AUTO_WIFI session with confirmed powered FYT Bluetooth and a known
  vendor-paired target. Wired-origin and framework-only/different-adapter targets
  remain unsupported and receive guarded errors; they are not silently connected.
- The coordinator stages wireless discovery without closing the old TCP session,
  submits guarded FYT command 24 for the target, and waits for accepted discovery,
  a connected candidate TCP socket and a live target Bluetooth link. A queued command
  never yields OK. Preparation has a 30-second deadline. Calls, lost source/power,
  target removal, overlap, stale completions and cancellation are guarded, including
  the queued Binder write. The projection peer is tracked independently of the
  current HFP phone; HFP changes alone cannot yield an already-selected success.
  Failed preparation closes the candidate and requests
  old-phone Bluetooth restoration only while idle/current/known; restoration is not
  claimed without feedback. Ready-but-invalidated completions are downgraded before
  response submission rather than leaking a queued success.
- A ready response is submitted on the old receiver before MD_BYEBYE. ObservedTransport
  delegates every I/O/TCP-configuration method and records successful transport closure.
  Switch retirement requires observed MD_BYEBYE closure as well as actual thread/latch
  termination and native/player cleanup. A competing stop that never runs the flush
  path cannot authorize a replacement for that handover. Verified native ownership
  release is tracked separately from response-flush success: a rejected flush
  reports handover failure, while actually freed resources permit a later explicit
  retry. Unknown/live threads or failed destroy/player cleanup still retain the lease.
  Runtime assets contain only eight Crown bridge
  class definitions; compile-only Transport/receiver stubs remain excluded.
- After clean retirement and old-socket closure, the coordinator commits the candidate,
  binds the projection choice to the new phone without selecting its audio source,
  and initializes the next GAL session. UI returns to Negotiating with fresh progress/
  overall deadlines and does not publish Connected until the existing video readiness
  checks pass. Selecting Radio is preserved. A late call or lost target link after the
  old response prevents new startup and reports failure; no old/new GAL overlap is allowed.
- **390 JVM tests**, debug/release builds and lint pass. Thirteen new tests cover readiness/
  response/retirement ordering, timeout, calls, target/link invalidation, canceled/failed
  retirement, unrelated/overlap replies, guarded restoration and coordinator readiness.
  Fresh ordinary and wireless probes run the actual actor/session callbacks with
  synthetic FYT/discovery state, submit captured JNI OK, observe MD_BYEBYE cleanup,
  then initialize/start/retire a second actual GAL on real loopback TCP. TCP configuration
  delegation is checked in the wireless probe. An actual competing HU_BYEBYE stop
  proves the subsequent ignored MD stop is rejected as a flush while verified
  native cleanup releases ownership. Reports:
  `android/docs/android-auto-phone-handover-jni-results.json` and
  `android/docs/android-auto-phone-handover-wireless-jni-results.json`.
- **Item 7 remains incomplete:** physical native request delivery, target HFP/discovery
  transfer and restoration, authenticated response receipt and actual selected-phone
  identity/readiness. The captured native serializer still does not establish whether
  STATUS_OK means acceptance or completed transfer; Crown's current implementation
  sends it at confirmed prepared transport, and verifies new video separately. The
  loopback fixtures do not settle that protocol interpretation. Wired-origin handover,
  confirmed complete external-FYT inventory, and actual headunit/phone acceptance remain.

### Previous continuation: retained wireless sockets during handover

- Added separate current/candidate socket ownership to AndroidAutoWirelessReceiver.
  prepareNext changes the discovery target while retaining the old native TCP socket,
  the single serial reader/RFCOMM listener and the existing TCP listener. No second
  device-node reader is opened. Candidate acceptance rejects the old peer address;
  duplicate candidate connections are closed. This peer check is not proof of the
  selected phone's identity and does not cover an old phone changing its IP.
- cancelNext closes only the candidate and preserves a usable old TCP connection;
  it does not assert that old HFP calling was restored. commitNext requires both a
  clean retirement result and actual closure of the old socket, and refuses a closed
  candidate. Ordinary stop closes both socket slots. Queued RFCOMM packets now check
  the exact source socket before updating negotiation, preventing retired readers'
  packets from crossing into the new discovery target.
- **377 JVM tests**, debug/release builds and lint pass. Five real loopback socket
  tests cover retained traffic during staging/rollback, old-peer reconnect rejection,
  duplicate/closed candidates, actual-close commit gating and full stop cleanup.
  A new debug fixture calls the actual receiver's prepare/cancel/commit methods with
  synthetic discovery state and real IPv4/IPv6 loopback sockets. Fresh ordinary and
  wireless JNI regression probes pass that fixture and the existing native response-
  flush, thread-retirement, identity, registration, GPS, focus and pairing checks.
  Reports: `android/docs/android-auto-wireless-handover-jni-results.json` and
  `android/docs/android-auto-wireless-handover-wireless-jni-results.json`.
- **Item 7 remains incomplete:** these methods are not yet called by the production
  transfer coordinator. Target HFP connection/restore, serial/RFCOMM negotiation,
  phone identity, deadlines/call/cancellation handling, response-before-retirement
  sequencing and new GAL startup/readiness still need coordinator wiring and physical
  acceptance. Production user-switch requests still receive truthful guarded errors.
  No real phone transfer or pending Bluetooth-reader retirement is verified here.

### Previous continuation: response-before-flush Android Auto retirement

- Added an owner-only closeAfterResponse session primitive. It requires a started,
  live session, submits the supplied response before beginning retirement, and uses
  captured MD_BYEBYE so the native controller queue flushes before transport stop.
  A failed response does not close the old session or release its process lease.
  Ordinary close continues to use HU_BYEBYE. This primitive is not yet wired into
  the production phone-transfer coordinator and does not establish target readiness.
- Stop invocation failures now prevent clean retirement from being reported even
  if thread observation permits cleanup. Actual thread/latch/notification checks
  and process-wide ownership remain required before a replacement receiver.
- **372 JVM tests**, debug/release builds and lint pass. Fresh ordinary and wireless
  switch-flush probes submit an actual captured JNI error response, observe the
  MD_BYEBYE stop request, actual transport closure/thread exit, and clean cleanup
  releasing process ownership. A synthetic response exception leaves callback
  delivery and the old lease live. Reports:
  `android/docs/android-auto-switch-flush-jni-results.json` and
  `android/docs/android-auto-switch-flush-wireless-jni-results.json`.
  The ordinary blocking probe transport records its received stop reason; wireless
  uses a real loopback TCP transport/socket. No authenticated phone, response receipt,
  STATUS_OK acceptance/completion meaning or successful transfer is claimed.
- **Item 7 remains incomplete:** coordinator wiring, preparing a verified target
  without closing the old TCP transport, response/flush completion and single-owner
  handover sequencing, external-FYT complete inventory and physical acceptance.
  Existing service teardown closes autoWireless sockets before session close; it
  must not be reused unchanged for a user-switch response flush.

### Previous continuation: verified Android Auto receiver retirement

- Replaced the fixed three-second delay before native destroy with actual captured
  I/O-thread observation. The factory watchdog can report termination after its
  2500ms timeout and 250ms interrupt wait even when threads remain live. Crown now
  requires both threads to be TERMINATED, the actual stop latch to reach zero and
  the termination-notified flag to be set before destroying services/native state.
  Read/layout failures and the 3500ms observation deadline never authorize destroy.
- A process-wide receiver lease prevents another production GAL allocation while
  the old session is active or retiring. Failed observation, destroy or audio-player
  cleanup retains ownership, including across service recreation. The USB/wireless
  receiver also preserves failed retirement across repeated stop requests; an empty
  local session reference cannot turn a failed stop into a successful one. A failed
  retirement currently blocks replacement for that process lifetime; automatic late
  reinspection/recovery is not implemented.
- **372 JVM tests**, debug/release builds and lint pass. Six new tests cover watchdog
  notification with live threads, actual exit/latch/notification requirements,
  delayed completion, missing layouts, failed ownership release and stale owners.
  Fresh ordinary and wireless captured JNI probes observe real I/O thread termination
  and clean native cleanup releasing process ownership; existing registration,
  list/errors, identity, GPS, focus, microphone and pairing checks remain passing.
  Reports: `android/docs/android-auto-retirement-jni-results.json`,
  `android/docs/android-auto-retirement-wireless-jni-results.json` and
  `android/docs/android-auto-retirement-source-results.json`.
- Scope: no stuck native thread is injected in JNI, no phone is connected and no
  physical shutdown/transfer is claimed. Ordinary close still uses HU_BYEBYE.
  **Item 7 remains incomplete:** coordinator-driven phone transfer, response-before-
  MD_BYEBYE flush ordering, confirmed external-FYT inventory and physical acceptance.

### Previous continuation: Android Auto bond inventory reconciliation

- Production device-list requests now read Android framework bonds on a dedicated
  worker, with permission checks before adapter access and a two-second observation
  deadline. Only one read runs at a time: timeout retires its result without starting
  a replacement while the original read remains live. Close retires queued results.
- Framework and FYT lists are authoritative for the same adapter only when their
  genuine local addresses match. A confirmed framework roster then removes stale
  FYT records and can establish a complete empty list. Different, masked or missing
  adapter identities produce partial combined candidates; framework reads never
  manufacture FYT power, connection or calling state.
- The legacy public getter can return an empty set when its service is unavailable.
  Empty framework snapshots therefore require a successful read-only Binder call,
  gated to Android 10/11 and a verified platform signing certificate. Unsupported
  reflection, permissions, adapter state, Binder failures and deadlines stay unknown.
  LOCAL_MAC_ADDRESS is requested for identity comparison; no discovery, pairing,
  power changes or hidden-API policy changes are performed. The private layout and
  permission grant still require physical headunit verification.
- Removed the 64-candidate clipping. All known candidates are returned within the
  existing 8192 per-session ID pool; pool exhaustion remains nonfinal. IDs retain
  their address binding and Unicode names remain bounded without splitting code points.
- **366 JVM tests**, debug/release builds and lint pass. New tests cover same/different
  adapter authorities, stale removal, confirmed empty versus unknown, privacy addresses,
  more than 64 records, timeout without replacement and retired completions. Fresh
  ordinary and wireless JNI probes verify permission denial avoids adapter access,
  plus the existing registration, list/error, overlap, identity, GPS, focus, microphone
  and pairing checks. Reports: `android/docs/android-auto-bond-inventory-jni-results.json`
  and `android/docs/android-auto-bond-inventory-wireless-jni-results.json`.
  Probe lists are fixtures; real bond enumeration, private Binder access, phone-delivered
  callbacks, response receipt and transfer remain unverified.
- **Item 7 remains incomplete:** a confirmed complete external-FYT inventory where
  framework and vendor adapters differ; coordinator-driven transfer with old-response
  flush and single-owner retirement; physical phone/headunit acceptance.

Primary source basis: [Android BluetoothAdapter API](https://developer.android.com/reference/android/bluetooth/BluetoothAdapter#getBondedDevices()),
[Android 11 adapter implementation](https://android.googlesource.com/platform/frameworks/base/+/android-11.0.0_r48/core/java/android/bluetooth/BluetoothAdapter.java),
and [Android 10 ApplicationInfo platform-signature hidden-API exemption](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android10-release/core/java/android/content/pm/ApplicationInfo.java).
FYT callback 5 supplies indexed paired records but the captured forwarding path provides
no verified paired-list completion/removal marker; discovery-end callback 24 is unrelated.

### Previous continuation: Android Auto paired candidates and guarded responses

- Active sessions now return Crown’s last-known FYT paired candidates through the
  captured sendCarConnectedDevices API. Unpaired discovery results are excluded.
  Per-session IDs bind to normalized addresses, survive ordering/name changes and
  are not reused for another address. Duplicate display names receive an ID suffix;
  connection identity never comes from a display name. Unknown source inventory is
  nonfinal, and removed/unissued IDs cannot resolve. Framework/bond inventory
  reconciliation and fresh complete vendor enumeration remain open.
- Names preserve whole Unicode code points within Crown’s 128-code-point bound.
  Replies include at most 64 candidates and keep final=false on truncation; the
  session ID pool is bounded at 8192. These are Crown input/lifetime bounds, not
  claims about hardware capacity. Full large-inventory continuation remains open.
- Switch requests validate the issued target and preserve the original native
  request object for error replies. Calls, unknown/off Bluetooth, overlapping work,
  removed targets and retired completions are guarded. A reported backend success
  is downgraded unless the live target link, pairing, power and idle-call state still
  agree. Production transfer is not wired yet: valid requests receive an internal
  error with Crown phone-selection advice, never a fabricated success.
- **361 JVM tests**, debug/release builds and lint pass. Direct Java requests on
  captured JNI test list/error signatures, overlap and unconfirmed-target rejection
  in ordinary and wireless configurations; existing registration, identity, GPS,
  focus, microphone and pairing probes pass. Reports:
  `android/docs/android-auto-device-responses-jni-results.json` and
  `android/docs/android-auto-device-responses-wireless-jni-results.json`.
  The probes use paired fixtures; no real paired inventory, phone-delivered requests
  or phone protocol receipt/transfer is claimed.
- Native protocol tracing confirms the response method only serializes supplied
  status/name/id; it performs no transfer and does not establish whether STATUS_OK
  denotes acceptance versus completion. A queued Bluetooth connect command is not
  success. InputOutputThreads MD_BYEBYE flushes messages before transport stop;
  ordinary HU_BYEBYE stops transport first. The future transfer must preserve the
  old response/flush order, then obtain clean single-owner retirement before starting
  the next GAL session. Report: `android/docs/android-auto-user-switch-native-results.json`.
- **Item 7 remains incomplete:** complete inventory reconciliation/continuation,
  coordinator-driven transfer and verified success/error sequencing, plus physical
  phone/headunit acceptance. Preset import stays excluded from the overall scope.

Static scope: captured CarLink APK SHA-256
`65c970a06013ec5515b4361116c16f0759b7f32bb8ac9e5669d3b11c2a94570e`;
Controller request 0x280cf4, response 0x281cf8, JNI response wrapper 0x26c958.
`Protos.UserSwitchStatus` defines statuses 0/-1..-9;
`InputOutputThreads.java:280–298` defines the response-flush ordering.
Focused assembly and library digest are retained in the native report.

### Previous continuation: Android Auto callback receiver initialization

- Production AndroidAutoSession now constructs UserReceiver before creating any
  native providers. AutoReceiverBootstrap preserves Crown’s current captured
  GalIntegration service configuration and display counter/map, and checks every
  registerCarService result. A registration failure now fails preparation rather
  than silently advertising an initialized session. No second receiver is allocated
  and swapped after provider creation; partial preparation retains cleanup ownership.
- The captured main input injector is not a publicly accessible class despite its
  public constructor. Reflective construction now explicitly enables access to the
  selected compatible constructor; the initial failed integration run was corrected
  and fresh JNI probes pass. Factory APK bytes remain untouched.
- Device callbacks post through the session’s serialized owner and recheck closing.
  close retires the adapter immediately before asynchronous transport destruction.
  The production service has not yet supplied its enumeration/switch response
  handler; full device switching remains unfinished.
- 355 JVM tests, debug/release builds and lint pass. Captured JNI probes verify all
  14 current services, 15 with the optional Wi-Fi endpoint; direct Java requests reach
  the actual session owner and stop on close before native destruction. Existing
  identity, metadata, GPS, focus, microphone/call and pairing checks pass. Wireless
  bootstrap verifies discovery, Wi-Fi registration and real loopback TCP native
  startup; denied GPS registers only real night-mode sensor 10. Reports:
  `android/docs/android-auto-user-bootstrap-jni-results.json`,
  `android/docs/android-auto-user-bootstrap-wireless-jni-results.json`, and
  `android/docs/android-auto-user-bootstrap-denied-gps-jni-results.json`.
- **Item 7 remains incomplete:** stable device ID/address enumeration, truthful
  responses and coordinator-controlled transfer, plus actual phone/headunit callback
  delivery and teardown acceptance. No phone was connected to these probes.

### Previous continuation: Android Auto device callback adapter

- Added `dev.crown.auto.UserReceiver`, a subclass of the retained receiver that
  forwards device-list and user-switch callbacks with the exact ConnectedDevice
  object, tolerates an unbound constructor-time listener and retires callbacks
  before native shutdown. Only adapter code is shipped; compile-time contracts
  are excluded from the runtime APK. No receiver or credentials are redistributed.
- Captured ARM64 JNI statically resolves these methods against GetObjectClass of
  the actual receiver and invokes CallVoidMethod on its retained jobject. Callback
  entries 0x25a220/0x25a384 call Java at 0x25a2c4/0x25a4b0. Constructor 0x26a244
  caches `carConnectedDevicesRequestCallback()V` and
  `userSwitchRequestCallback(ConnectedDevice)V` at offsets 104/112. This supports
  subclass delivery; no actual phone/native request execution is claimed.
- The emulator probe passes actual JNI allocation/credential/CarInfo initialization
  and shutdown, plus direct Java device identity/null/retirement callbacks. Existing
  receiver initialization, metadata, identity, GPS, focus, call/microphone and pairing
  checks pass. 355 JVM tests, debug/release builds and lint pass. Reports:
  `android/docs/android-auto-user-receiver-jni-results.json` and
  `android/docs/android-auto-user-receiver-native-results.json`.
- **Item 7 remains incomplete:** the adapter is not yet used by production session
  initialization. Construct it before registering providers, check every native
  registration result, then add stable ID-to-address enumeration and attempt-scoped
  responses/clean ownership transfer through the coordinator. Do not swap receivers
  after GalIntegration.init: service creation binds providers to the native receiver.
  Captured d/b0 merely enumerates bonded names and republishes a name-filtered list;
  it neither sends a successful transfer response nor establishes an ownership change.

Static scope: captured CarLink APK SHA-256
`65c970a06013ec5515b4361116c16f0759b7f32bb8ac9e5669d3b11c2a94570e`;
`GalReceiver.java:318/432` drops requests; constructor :442 and registration :353
establish lifetime; `GalIntegration.java:164–219` drops the listener and registers
services. Required current-session IDs are video/input 15/16, sensors 3, BT 8,
audio 4/5/6, mic 7, nav/media/browser/phone 9/10/11/12, optional Wi-Fi 2,
verification/echo 13/14 (optional radio 1 is not currently configured by Crown).
The native report retains the library digest and complete focused objdump assembly.

### Previous continuation: volume popup race and dismissal ownership

- Captured MainServer reports callback 25=1 immediately before showing its volume
  window. Its UI-only hide can see no window and do nothing if Crown responds early.
  Crown now sends its immediate hide after attaching the replacement, with at most
  three further attempts at 50/150/350 ms while stock visibility remains reported.
- Every command rechecks Crown window ownership on the serialized Toolkit worker.
  Disabling/closing Crown, disconnecting, stock dismissal and replacement generations
  retire scheduled and already queued dismissals. No volume or mute writes are used.
- No exported persistent suppression control was established. The captured global
  `ro.syu.enableVolBar` property is read-only; the in-process suppression method is
  used by CAN implementations inside MainServer. Crown does not change either.
  This is bounded reactive dismissal; no-flash/physical popup acceptance remains open.
- **355 JVM tests**, debug/release builds and lint pass. Timing/retirement tests
  and the emulator Handler/Toolkit worker/Parcel probe
  cover delayed dismissal, bounded attempts, queued disable and confirmed stock hide.
  Existing volume UI regression also passes 31/36/40 boundaries and usable
  unreported-range volume 37 with relative commands. Reports:
  `android/docs/volume-dismissal-emulator-results.json` and
  `android/docs/volume-capability-emulator-results.json`. Real OEM windows,
  actual volume callbacks and audible behavior still require the headunit.

Static saved-source scope: installed MS APK SHA-256
`b9cb43d1d34b7255b723947ffec4798822388873e03d6b697a82e38919eb0f00`;
`w0/g.java:1649` routes -7 to `Q():692`, `T():711` reports callback 25;
`ui/d.java:125` reports visibility before show and :430 checks isShowing before
queuing dismissal; `ui/b.java:16–21` defines the read-only property/in-process gate.
The same callback-before-show order appears in `ui/a`, `ui/c` and `ui/e`.
The bounded retry times are Crown policy, not measured factory timing.

### Previous scope change: factory preset import removed

- Removed unfinished preset import, file-picker/review/undo screens, supporting
  parser/controller APIs and dedicated probe/tests at the user’s request.
  Crown’s normal preset saving and factory storage remain separate.
- 352 JVM tests, debug/release builds and lint pass after removal. A fresh
  platform-signed APK is verified and prepared; it is not installed on the car.

### Previous continuation: retained radio RDS callback lifecycle

- Added an in-process bridge for the captured FmService.Rdscallback path. It resolves
  the factory callback signature and Runnable_RdsHandle fields before loading FM JNI,
  then intercepts only those runnables on the loaded radio APK's mutable UI handler.
  Other messages delegate to the original handler. No stock service/application is
  created, no essential process/package is disabled, and no new tuner power or
  routing operation is introduced. Incompatible callback layouts retain polling.
- The bridge covers captured IDs 0/1/2 (TP/TA/PTY), 6/7/8 (TA/PTY/AF configuration),
  9 (AF switch), and 10/11 (PS/text); ignored factory seeking IDs 3–5 stay ignored.
  It avoids the stock AF path's FmStation.saveCurrentStation dependency on an
  uninitialized MyApplication.myApp and does not write factory-private preferences.
  AF frequency uses captured FmUtils units, requires confirmed FM/RDS and current
  region bounds, updates Crown's remembered frequency and refreshes actual native
  reads without sending a duplicate tune command. Config/reception values are read
  from their native queries rather than copied from stale stock UI statics.
- Callback ownership is registration- and source-generation-bound. Queued retired
  events are discarded; inactive/searching sources do not accept callbacks. Fail,
  leave and close retire the listener. A passive interceptor remains to discard
  late native events instead of running uninitialized OEM UI. Bursts coalesce by
  event at handler dispatch and into one queued controller refresh, retaining the
  latest AF frequency. Replacement sources/engines cannot inherit the old AF batch.
- Station name/text now clear on missing reads, AM or disabled RDS. Factory
  TextSize=0 means no text; returned strings use bounded (256-byte) ASCII buffers.
  The 256-byte cap is Crown's input bound, not a claimed hardware buffer length.
- **352 JVM tests**, debug/release builds and lint pass. Captured APK Java callback
  entry/Handler tests cover all supported IDs, AF without stock application creation,
  per-event coalescing, stale/retired generations and unrelated messages. The real
  controller with a synthetic tuner verifies AF refresh without retuning and source
  retirement. Reports: `android/docs/radio-rds-emulator-results.json` and
  `android/docs/radio-recovery-emulator-results.json`. Native FM JNI callback binding
  and actual tuner-delivered RDS remain unverified; the probe never loads FM JNI or
  opens/powers a tuner. One initial recovery regression timed out; subsequent
  diagnostic validation passed, with no established cause for the first timeout.
- **Items 2/3 remain incomplete:** physical callback delivery/lifetime, tuner power/
  force-use/wake ownership and physical preset coexistence still need work.
  Factory preset import is excluded at the user’s request; its unfinished code,
  file picker, review/undo UI and dedicated tests/probe have been removed.

Static saved-source scope: radio APK SHA-256
`b6c254765276fc256bfa181b4907d2a24a02c7acb06074ff80f65eae6b2b4b7c`;
`/tmp/crown-radio-src/sources/com/android/fmradio/FmService.java:483` posts
`Runnable_RdsHandle`; its switch at :37–118 defines event handling.
`com/lsec/core/ipc/module/main/Main.java:302` reads UiNotifyEvent.HANDLER_UI;
`com/lsec/core/util/UiNotifyEvent.java:8` declares that mutable main-loop handler.
`FmStation.java:49` is the AF persistence dependency; `FmUtils.java:24/36` establish
station units/defaults. Native library strings name FmService/Rdscallback, but that
is static linkage evidence and does not establish a runtime callback registration.

### Previous continuation: reported Android Auto receiver identity

- Android Auto now reads headunit manufacturer/model/firmware build from Android
  Build metadata, and launcher software version/display name from its installed
  package. Fixed Toyota/Crown/2001 and CC3L metadata are removed from CarInfo.
  Unknown Android markers, failed reads and absent metadata stay empty. Vehicle
  make/model/year remain unknown: no actual source was established in the bounded
  saved-source trace, and a CAN profile is not converted into guessed vehicle data.
- The vehicleId argument uses the app-scoped Secure Android ID, following the
  captured frontend's source choice. It is not a VIN. Crown emits no actual ID or
  identity object contents in the probe report. Driver-side feedback gating remains;
  no default side is substituted. Native-media-during-VR is now advertised false,
  matching the captured frontend and avoiding the previous unestablished capability.
  Session configuration stays at the captured default zero. Full capability discovery
  and actual vehicle metadata remain open.
- **346 JVM tests**, debug/release builds and lint pass. New tests cover exact native
  constructor field ordering, unknown metadata and invalid driver-side rejection.
  `AndroidAutoProbeActivity` checks both driver positions against the real captured
  CarInfo class, then initializes GAL with the production identity provider. The
  emulator's actual JNI accepted the empty vehicle metadata and reported identity;
  retained GPS, focus/call/microphone, pairing notice, discovery and native loopback
  checks also passed. Report: `android/docs/android-auto-identity-jni-results.json`.
  `phoneConnected=false`: no vehicle/headunit/phone protocol acceptance is claimed.

Static scope: saved CarLink APK SHA-256
`65c970a06013ec5515b4361116c16f0759b7f32bb8ac9e5669d3b11c2a94570e`;
`/tmp/crown-carlink-full/sources/com/google/android/projection/protocol/GalReceiver.java:76/114`
sets the 12 CarInfo fields. `/tmp/crown-carlink-full/sources/d/t.java:169/178`
uses Secure Android ID/package version but hardcodes Google/GalReceiver/2014/AHU/
Projected, with false native-media-during-VR and configuration zero. Saved MS
`android/os/Build.java:9/15/17` maps DISPLAY/MANUFACTURER/MODEL to Android properties;
`ro.build.fytmanufacturer` is a numeric FYT vendor identifier, not a car manufacturer.
No live vehicle make/model/year source was established.

### Previous continuation: C7604 filters, bass, timing and stereo enhancement

- Added a DSP controls page under Subwoofer for confirmed chip 11/C7604 feedback.
  High-pass uses command 29/callback 31 with front/rear faces 65552/131088 and
  raw 20–250 Hz; 20 is bypass (Full). Low-pass faces 65568/131104 use raw 30–200,
  scaled by 100 Hz; 200 is bypass. Bass gain uses 27/29, faces 65536/131072 and
  0–12 steps. Bass center uses 28/30 with indices 0–7; index 0 is Off, then
  68, 86, 108, 134, 172, 214 and 260 Hz. Native index 8 can overrun the table
  despite the backend's inclusive clamp, so Crown rejects it.
- Four-channel delay uses 32/34, faces 69632/73728/135168/139264 and raw 0–100.
  Labels use factory nominal 0–8 ms in 0.08 ms increments; actual coefficients
  quantize to samples. Delay writes require confirmed enable feedback 64=1.
  Enable uses command 64. Confirmed Restore timing sends 24 [3], which enables
  delay and restores front left/right 2.00/0.96 and rear left/right 0.96/0.00 ms.
- Stereo enhancement enable uses 30/32. Parameter 63 [index,raw] requires actual
  feedback and confirmed enable 32=1, indices 0–4 and raw 0–20. The first four
  fields are FYT steps; crossover uses the captured 21-entry 100–4000 Hz table.
  Native index 21 can overrun this table and is rejected. Factory command 33 is
  an empty C7604 override and is excluded, as is the inherited bass toggle 26
  whose C7604 coefficient application was not established.
- Confirmed group restores use 24 [4] for bass (both Off/0), [5] for filters
  (all Full) and [6] for enhancement (off, raw 0/17/17/10/4). They preserve native
  saved EQ slots. Actions bind to the current DSP revision; queued writes also
  recheck field capability and enable feedback. Missing/malformed feedback retires
  controls, with explicit read-only reasons for unavailable/disabled enable states.
  A guarded Factory audio row opens an installed/resolvable com.syu.eq launcher.
- C7604 source trim writes now stop at 10 FYT steps. The global service stores
  and echoes 0–20, but the chip's coefficient path saturates at 10. A larger
  reported value is retained and explained while the editable bar stops at 10.
  Other chips retain the global bounds with a hardware-clamping caveat; their
  actual applied maximum has not been established. No linear dB claim is made.
- **343 JVM tests**, debug/release builds and lint pass. Synthetic repository,
  real Binder Parcel/replay and emulator UI checks cover bounds, independent
  enables, reset isolation, malformed feedback, stale queued writes/confirmations,
  unsupported chips and source saturation. Reports:
  `android/docs/dsp-effects-emulator-results.json`,
  `android/docs/dsp-eq-emulator-results.json`, and
  `android/docs/volume-capability-emulator-results.json`. Visual review confirmed
  readable DSP rows and the complete timing-restore confirmation at 1280×720.
- **Item 9 remains incomplete:** other chip profiles and physical callback,
  acoustic, persistence/reset and prompt-routing acceptance remain open. The saved
  ADB address is unreachable; this signed APK is prepared, not installed.

Static saved-source evidence (not live headunit execution): installed-MS APK SHA-256
`b9cb43d1d34b7255b723947ffec4798822388873e03d6b697a82e38919eb0f00`,
`/Users/malonso/Library/CrownAndroid/headunit/ms-installed-src/sources/module/sound/C7604.java`
methods E/e1/k1/i2/v2, F0/F1/E0, h0/N1/W1/s2, m1/h2/u2/f2, H and I1/T1;
`AudioDevice.java` callback publishers and `w0/g.java` setters i0/e0/f0.
The native prompt consumer `AudioDevice.S` failed saved decompilation; prompt
command acceptance or echo does not prove acoustic application. Music-under-prompts
has a traced volume × setting / 20 calculation when the native mixing flag is on,
but complete physical routing remains unverified.

### Previous continuation: C7604 EQ editing, saved presets and explicit reset

- Added center-frequency and Q editing for reported chip 11 (captured C7604). Both
  require actual band/gain/frequency/Q feedback; other profiles remain gated. Center
  choices use the captured 36 factory centers plus the current confirmed frequency.
  No arbitrary frequency is sent to the unclamped native setter. Q uses command 16
  `[band,raw]`, callback 20 and the factory UI's 7–80 range (display 0.7–8.0). Fractional
  raw values/out-of-range input are rejected without rounding. Frequency uses 15
  `[band,Hz]` and callback 18. Chip 7's frequency setter only publishes state without
  updating coefficients, so it is deliberately excluded from the new editor.
- Saved EQ uses native save 73 `[slot]` and recall 2 `[slot]`; save selects its slot and
  captures frequency/gain/Q. Confirmed capability 74 enables slots 0 and 9–13, or
  slot 0 alone when false. Missing capability/modified-state 72 does not enable save.
  The UI confirms overwrite and explains that editing a selected custom preset also
  saves automatically. Crown uses fixed slot labels and does not alter OEM app-private
  preset-name preferences. Actual persistence/recall across headunit restart is open.
- The existing gain-only operation is now explicitly **Flatten**. It preserves frequency
  and Q and does not erase other saved slots; the current custom slot can autosave.
  **Reset EQ** is a separate confirmed chip-11 command 24 `[1]`: it restores EQ defaults,
  clears saved native EQ presets and selects the default mode. This is an EQ reset,
  not a reset of balance/surround or the vehicle amplifier. Submission is labeled
  requested; production state changes only from returned feedback. Fader's former
  Reset label is now Center.
- Chip/EQ-profile changes retire parameter feedback and stale task confirmations;
  fresh registered-state queries restore the actual snapshot. Popup-event 25 is not
  replayed by this refresh. Binder generations reject retired refreshes, and queued
  writes recheck the DSP revision and current advanced capability before dispatch.
- **335 JVM tests**, debug/release builds and lint pass. The synthetic repository and
  real Binder Parcel/replay probe passes triplet save/recall, custom autosave, flatten
  preservation, reset erasure, capability/chip retirement, exact command framing and
  stale-module query rejection. The emulator verifier covers the actual editing,
  validation, overwrite/reset confirmation and capability UI:
  `scripts/verify-dsp-eq.py --install`; report `android/docs/dsp-eq-emulator-results.json`.
  These checks do not execute hardware DSP coefficients or establish acoustic effects.
- **Item 9 remained incomplete at this EQ checkpoint.** The latest continuation above
  adds chip-11 filters, bass enhancement, delay and stereo enhancement controls and
  traces the C7604 source-trim limit. Other profiles, live callback replay, acoustic
  and persistent reset behavior, and prompt mixing still require acceptance. The known headunit address did not respond to the
  latest bounded ADB connection check; the signed APK is prepared, not installed.

Static saved-source evidence: captured EQ `/tmp/crown-eq.apk` SHA-256
`e87ab059bf571fce26085d5e9fb8700de788238023b321dcf8fdc58df3edebfe`;
`/tmp/crown-eq-src/sources/com/syu/eq/sound/SoundFragmentAKM.java:480/517` and
`QLayoutAKM.java:86` establish reset/Q UI framing. Installed-MS saved sources under
`/Users/malonso/Library/CrownAndroid/headunit/ms-installed-src/sources`:
`w0/g.java:814`, `module/sound/C7604.java:693/974/1126/1200/1928`, and
`module/sound/AudioDevice.java:674/824/1006/1206/1351` establish profile selection,
factory centers, coefficient setters, save/reset and autosave. MS artifact identity
remains `b9cb43d1d34b7255b723947ffec4798822388873e03d6b697a82e38919eb0f00`.
`C7604.V` has a failed saved-source decompilation; its snapshot replay is not claimed
proven from that method. REA's missing JADX provider was not retried and no new REA
Evidence IDs are claimed. Static paths are not physical headunit acceptance.

### Previous continuation: native radio readiness and bounded recovery

- Native startup now reports wrapper/open/area/tune failures, including reflection/JNI
  exception classes without raw exception text. Failed mandatory area/range queries
  and rejected tuning retire native readiness and clear stale reception feedback.
  An active module-1 connection and old band values cannot mask failed native readiness.
  Optional missing stereo/RDS/text replies alone do not retire the tuner.
- One worker serializes initialization, polling and commands. An explicit source
  selection owns a recovery lease with at most three additional opens, 2s apart;
  successful intervening queries do not replenish a flapping failure's retry budget.
  Source exit, calls, module loss and close invalidate queued recovery/publication.
  A late query from an old source cannot retire its replacement. Only one poll task
  is created. Re-entry/call completion restores the remembered frequency after open
  and area validation; native tuning/publication rechecks source epochs.
- Known native backend 4 and previously established native paths consume unavailable
  commands rather than silently using module 1 as a settings fallback. Known other
  backends retain module commands. Radio exposes Retry while its native path is
  unavailable; stale tuning controls are hidden, and calls hide Retry too.
- **330 JVM tests**, debug/release builds and lint pass. New tests cover bounded/flapping
  recovery, source retirement/replacement, readiness independent of Binder connectivity
  and native/other-backend command policy. An actual controller/executor/Android Bundle
  probe with a synthetic tuner passes open failure/retry/remembered tuning, mandatory
  query and tune retirement, canceled recovery, late-old-source query rejection and
  close. The emulator UI passes Retry, retired controls and call guards. Report:
  `android/docs/radio-recovery-emulator-results.json`; repeat with
  `scripts/verify-radio-recovery.py --install`. Existing synthetic autostore UI passes
  again. Neither probe invokes radio JNI, powers a tuner or proves physical sound.
- **Item 2 remains incomplete:** native readiness means the wrapper/open/settings
  path is usable, not confirmed tuner power or audible output. Live retained-owner,
  power/force-use routing, cold boot, process recreation and ignition sleep/wake still
  require headunit evidence. Crown does not power down or close a potentially shared
  device. The correctly signed current APK is prepared, not installed on the car.
- Additional Android Auto evidence: retained `GalReceiver.carConnectedDevicesRequestCallback`
  and `userSwitchRequestCallback` both discard their requests. `GalIntegration.init`
  constructs that receiver without passing the supplied user-switch listener. Factory
  `d/b0` alone therefore does not prove a reachable switching path. Restoring callback
  delivery requires a receiver integration change with native service-registration
  lifecycle checks; implementing only listener behavior would leave switching broken.

### Previous continuation: Android Auto navigation focus, call priority and pairing setup

- Navigation requests now use the retained `NavigationFocusManager`, including its
  listener state and native/projected policy. Unsupported values preserve the known
  state. Close unregisters the listener and restores native navigation focus.
  Navigation requests do not select the media source.
- The retained audio manager receives car high-priority start/end notifications for
  HFP calls. A live call predicate also gates every phone audio stream and microphone
  start, closing the window before the next serialized input update. Call handling
  pauses the reusable microphone thread rather than destroying it. Native stream
  activity remains recorded while suppressed, so ended streams cannot resume after
  the call. FM selection still blocks continuous phone media while allowing guidance
  when the retained focus policy permits it. Queued audio feedback carries its attempt.
- Pairing readiness now requires the requested phone's actual idle FYT Bluetooth link,
  valid matching address and no uncertain/active call. Otherwise the phone receives
  unavailable readiness and Crown shows explicit manual setup advice. Connected
  projection displays this as a nonfatal banner; climate controls remain usable.
  Matching live-link feedback clears the advice without inventing another pairing reply.
  Pairing methods remain unadvertised until actual firmware support is established.
- **326 JVM tests**, debug/release builds and lint pass. New tests cover pairing
  readiness, suppressed/ended audio streams and attempt-bound nonfatal advice.
  Captured GAL/JNI checks pass navigation focus/invalid requests, high-priority focus,
  live call/microphone gates, reusable microphone pause and setup/link-clear callbacks.
  Report: `android/docs/android-auto-focus-pairing-jni-results.json`. The emulator UI
  check passes connected/negotiating advice, clearing it and working climate controls:
  `android/docs/auto-pairing-ui-emulator-results.json`; repeat with
  `scripts/verify-auto-pairing-ui.py --install`. The emulator required a restart after
  an EGL/HWUI graphics-driver crash; no app rendering workaround was applied.
- The signed APK is prepared and certificate-verified, but not installed on the car.
  Physical call/audio ordering, microphone recovery, phone pairing and navigation
  behavior remain acceptance items. Device enumeration and actual switching remain
  open. Static factory `d/b0` enumerates bonded names with unstable index IDs and its
  switch callback sends a filtered deprecated device list; that does not prove a
  successful transfer. The list booleans are unsolicited/final-list flags. Do not
  report switch success before the coordinator establishes the requested owner.

### Previous continuation: real Android Auto GPS collection

- Both Android Auto transports now discover and advertise actual GPS location (1)
  and satellite (21) feeds when precise location permission and an enabled GPS provider
  are present, alongside night mode (10). Otherwise only night mode is advertised.
  The retained `SensorSource` continues to own native sensor registration/protocol
  handling. No `FakeSensors` collector, guessed CAN speed/gear or fabricated driving
  status (13) was added. Other vehicle sensor feeds still require verified sources.
- `AutoGpsFeed` registers its own Android GPS listeners on main and submits copied
  data through the owning session worker. Fixes must be GPS, non-mock, finite/in-range
  and no more than 10s old; invalid optional accuracy/altitude/speed/bearing fields lose
  their presence flags. Satellite arrays have one aligned slot per valid satellite,
  bounded/deduplicated entries and correct used/view counts. Crown does not persist
  or log location values. Registration epochs reject queued data after re-registration,
  provider loss and close; close removes location/status listeners and the provider
  receiver before GAL retirement. Provider changes can restart an advertised feed.
- Projection declares the location foreground-service type and permission, promotes
  that type only for the GPS collector's owner and removes it on matching release.
  A second/stale owner cannot release or replace it. Permission/foreground/provider
  failures report unavailable feedback without making GPS a projection prerequisite.
  This follows [Android foreground location guidance](https://developer.android.com/develop/sensors-and-location/location/permissions).
- Wired Android Auto offers precise GPS access when the hardware has a GPS provider.
  Permission result 44 continues phone selection after either grant or denial;
  denial omits GPS rather than blocking wired projection. The existing wireless
  location requirement remains. Actual permission UI/USB sequencing is still a
  physical acceptance item, as are background collection and provider toggle recovery.
- **320 JVM tests**, debug/release builds and lint pass. Four new tests cover capability
  advertisement, non-mock/fresh/bounded fixes and correct/filtered satellite arrays.
  The framework emulator probe passes actual listener registration/removal, synthetic
  copied/sanitized fixes, stale and old-registration/closed queue rejection, denied
  permission and actual foreground type/owner operations. Report:
  `android/docs/auto-gps-emulator-results.json`; repeat with
  `scripts/verify-auto-gps.py --install` (emulator GPS enabled, precise permission granted).
- Captured OEM GAL/JNI probes pass GPS sensor configuration `[1,10,21]` and both GPS
  report-method linkages; a denied-permission session initializes successfully with
  `[10]`. Both retain metadata/key/focus, discovery, Wi-Fi endpoint and native loopback
  TCP checks. Reports: `android/docs/android-auto-gps-jni-results.json` and
  `android/docs/android-auto-gps-denied-jni-results.json`. Repeat with
  `scripts/probe-android-auto.py --serial emulator-5554 --factory-apk /tmp/crown-carlink-installed.apk --wireless`
  and add `--deny-gps` for denial. These are framework/synthetic callbacks and captured
  Java/JNI contract checks, not real headunit fixes, phone sensor requests or receipt.
  Reports record the final launcher/factory APK identities without coordinates.
- The updated platform-signed APK is certificate-verified and prepared. ADB still
  exposes only the emulator. Physical GPS quality/timing/background behavior, provider
  recovery, phone request/receipt and all other remaining handoff areas remain open.

Static sensor evidence: `d/t` configures collectors; retained `LocationSensors` uses
GPS but includes an unrestricted-driving fallback when speed is absent, and its
satellite loop overwrites index zero. Crown avoids those behaviors. Retained
`SensorSource` exposes sensor IDs/report APIs and registers supported sensors natively.
Matching source observations do not establish real phone behavior.

### Previous continuation: Bluetooth power and factory settings access

- Added the confirmed Bluetooth power row using module 2 command 29 `[0/1]` and
  callback 31. Absent/nonbinary power feedback and unknown/active call state block
  writes. Calls, any live projection setup/session and contact/history transfers also
  block changes. Power confirmation captures a revision of module/phone/power ownership;
  changed state rejects the old confirmation. No command 29 `[2]` toggle is used.
- Pending requests keep the reported On/Off value visible with Turning on/off.
  An 8s deadline reports No confirmation without inventing an applied state. Matching
  late feedback can clear that indication. Module loss or a phone change retires the
  request. Queued Toolkit writes recheck module binder, generation and the power
  request's ownership/usage predicates immediately before dispatch; expired work is
  not replayed. Transfers defer while a power request is pending.
- Confirmed power-off retires media and the old connected-phone phase. Re-enabling
  power requires fresh phone connection feedback. Unexpected power loss during a call
  preserves uncertain call ownership until a real phone-state callback resolves it.
- Added Factory Bluetooth access in Phone settings, gated by an installed/resolvable
  `com.syu.bt` launcher and no call/projection/transfer. The entry reports Not installed
  when unavailable. This opens the installed app; it does not guess a settings-page
  extra or send reset 17, firmware-update 38 or OBD-pair 25 as ordinary phone commands.
  Actual OEM launch/return and ringtone/maintenance behavior still need headunit testing.
- **316 JVM tests**, debug/release builds and lint pass. Six new tests cover valid
  arguments, invalid/call/projection/transfer guards, confirmation and timeout/late
  feedback, phone retirement and uncertain active-call ownership. The actual emulator
  power page passes On/Off controls, stale confirmation rejection, unavailable/call/
  projection states, pending/timeout without an optimistic Off value and absent OEM
  app display. Report: `android/docs/bluetooth-power-emulator-results.json`; repeat
  with `scripts/verify-bluetooth-power.py --install`. Physical power/backend recovery,
  queued Binder timing and installed OEM access are still unverified.
  The existing contact/favorites/speed-dial/history/automatic-sync UI regression also
  passes on this final APK; `android/docs/phone-contacts-emulator-results.json` matches
  its debug APK identity.
- A fresh platform-signed APK is prepared and certificate-verified. ADB exposes only
  the emulator. SMS, Crown ringtone selection, contact photos and the other required
  areas remain open; this does not establish exhaustive Bluetooth parity.

Static power evidence: installed MS `f0.g:194` forwards command 29 to backend `w`,
`f0.g:602` reports `c.P` on callback 31; `f0.e.s:590` publishes power feedback.
Installed Bluetooth `Ipc_New.setBtSwitch:754` uses `[1/0]`.

SMS/ringtone trace for subsequent implementation (no native SMS flow observed):

- `Ipc_New:947–953`: command 50 connects SMS, command 49 reads an opaque handle.
  `f0.g:254–262` dispatches those requests; `f0.b.m/o:587–598` sends `YI`/`YG<handle>`.
  The corresponding `f0.a.m/o:418–428` methods are no-ops, so generic command acceptance
  is not proof of backend SMS support. Do not label 49 as a verified incoming callback.
- `Ipc_New.notify_Bt:624–635` handles callback 50 as sender name/number and message
  body at strings 0/1/2. Its factory length check is too weak for accessing index 2;
  Crown must require the complete shape and bounded data before displaying it.
- `MyService.onStartCommand:384–391` receives action `com.syu.bt.phone.sms` with
  extra `handle`, queues it for customer-specific variants, then reads via command 49.
  Current Crown does not receive that OEM service ingress. Routing, message-sharing
  permission, handle attribution across phone changes and actual backend delivery
  need a verified contract; do not guess them from subscribed numbers alone.
- `Page_Set:599–609` stores ringtone choices as local OEM preference `ringtype` 1/2/3.
  No native ringtone setter or proven audible consumer was found in the focused
  source reads. A follow-up full saved-source search on 12 October found `ringtype`
  only in Page_Set (the selector read and three preference writes), across the
  captured BT and MS sources. No Crown ringtone control was added from this UI-only
  evidence. Retain OEM access while tracing the actual audible consumer.

Captured Bluetooth APK: `com.syu.bt` 1.0 / 2119010940;
SHA-256 `313da9c647b9f64813631778f808dd44c2a901cda8102e2546f0121be75a084b`.
These are matching saved-source observations, not new runtime/REA evidence.

### Previous continuation: per-phone contact choices and automatic sync

- Added per-phone persistent favorites (up to 100), nine assignable/replaceable
  speed-dial slots and Manual/When empty/Each connection contact-sync policies.
  Holding a contact/history entry opens favorite and slot choices; the Phone book
  filter shows favorites. Holding dial-pad 1–9 opens Call/Clear slot choices.
  Forgetting a phone removes its contact choices along with its cache.
- Contact edits and call confirmations retain the selected phone identity and
  reject a different/disconnected phone or an active call. Sync refreshes uniquely
  matched names without erasing saved favorites/slots or choosing an ambiguous name.
- Automatic sync defaults to Manual, waits for a live identified phone and an idle
  call/transfer state, and attempts at most once per connection. It still requires
  phone contact-sharing permission. Native callbacks remain guarded by the current
  transfer phone; emulator completion timers now carry a generation/phone guard and
  are canceled on phone changes/disconnection. Manual transfers also use that
  connection's attempt. No guessed factory auto-sync command was added.
- Empty native transfers retain existing contacts/history rather than interpreting
  absent data as a successful empty book. Ordered/deduplicated buffers are bounded
  at 10,000 contacts/5,000 records and explicitly report partial transfers above those
  limits. History offers all/missed/incoming/outgoing filters, unique cached/favorite
  caller-name fallback and strict sorting across categories for recognized factory
  timestamps. Unknown/invalid dates stay unknown and keep their relative order.
- **310 JVM tests**, debug/release builds and lint pass. Seventeen new tests cover
  favorites/slots, limits, malformed targets, reconciliation/ambiguity, policy defaults,
  connection attempts/deferrals, strict dates/order and bounded-transfer overflow.
  Eight actual emulator checks pass UI assignment, phone isolation, stale call
  confirmation rejection, synthetic dialing, history filters, automatic policy,
  pending-sync cancellation and persistence after process restart. Report:
  `android/docs/phone-contacts-emulator-results.json`; repeat with
  `scripts/verify-phone-contacts.py --install`. Report APK identity matches the final
  debug build. Synthetic fixtures are cleaned up and reports contain no identifiers.
- The updated platform-signed APK is prepared and certificate-verified; ADB currently
  exposes only the emulator. Physical PBAP/permission denial, phone-switch callback
  ordering, cache recovery and call/audio regression remain required. Contact photos,
  SMS/settings and the broader remaining feature areas are still open.

Static evidence: installed Bluetooth `Page_Favorite` stores local favorite/slot choices;
`Bt_Info:864–866` downloads when enabled and its saved book is empty;
`BTUtil.replaceFormatTime:390` parses factory `yyyyMMddHHmmss` after removing separators.
Crown uses strict parsing and does not copy the factory fallback to the current time.
`BTUtil.getHeadIco:951` looks for `/data/blink/<number>.JPEG`, while callback 22 carries
name/number only. That global pathname alone does not establish current-phone photo
ownership or current file permissions; photo support still needs a verified owner.

### Previous continuation: ordinary Bluetooth media feedback

- Subscribed to artwork 51, codec 47 and assistant 43 alongside total/current
  timing 2/28. Timing is factory milliseconds. The BT Audio page displays valid
  elapsed/total time and progress, captured codec names (unknown positive IDs stay
  numeric) and confirmed voice-assistant activity. Missing or invalid timing does
  not produce a guessed duration or progress.
- BT and projection now share the bounded local-file artwork loader: maximum
  4 MiB and 4096-pixel dimensions, sampled decoding, one worker and one queued
  request. Track/phone changes and disconnection retire timing/artwork; same-path
  callback refreshes are supported. Canceled or closed-page loads cannot replace
  current artwork. Inaccessible/invalid/oversized images retain the placeholder.
- Initial Bluetooth identity/status queries precede media queries so identifying
  the initial phone does not erase earlier queried metadata. This is not proof of
  attribution for arbitrarily delayed native callbacks during a physical phone swap.
- **293 JVM tests**, debug/release builds and lint pass. Eight new tests cover
  units/bounds, repeated/new titles, phone changes, disconnect/late metadata,
  artwork paths/refresh versions, codecs, assistant state and A2DP-loss retirement.
  The actual emulator BT page passes rendered timing/progress/codec/assistant,
  red-to-blue same-path bitmap replacement, track/disconnect retirement and invalid/
  oversized artwork fallback. Projection preview still renders after loader close.
  Report: `android/docs/bluetooth-media-emulator-results.json`; repeat with
  `scripts/verify-bluetooth-media.py --install` using a Python environment with Pillow
  (this run used `/tmp/crown-ui-verify-venv/bin/python`). Screenshot inspected locally.
- A fresh platform-signed APK is certificate-verified and prepared, not installed
  on the headunit. Real phones, factory image paths/permissions, timing/codec/assistant
  callbacks, rapid track/phone swaps and ordinary BT audio still require car testing.
  The subsequent continuation implements favorites/slots/sync/history; item 10
  photo/SMS/settings work and physical acceptance remain open.

Static evidence: captured installed Bluetooth `Page_Av.handleSeekPos/updateSeekbar`
use milliseconds; `Page_Av.dispAlmup` decodes a bitmap pathname. `FinalServerBt.Coding`
defines IDs 1–8. These are saved-source observations, not a new hardware trace.

### Previous continuation: capability failures and volume observations

- Bluetooth backend capability is explicit Internal/External/Unknown. Absent,
  malformed, negative or denied type reads never default to Android RFCOMM. Unknown
  required capability reports a setup failure and retires Crown's bridge. Advertising
  is only required for a linked wireless CarPlay phone; wired/unlinked sessions do
  not fail because an unused advertisement capability is unavailable. Stale open/write
  calls cannot affect a replacement owner. Known external routing remains native-owned.
- Mixer capability is explicit Enabled/Disabled/Unknown, retaining factory board,
  audio-off and no-mix exclusions. Unknown reads cannot enable proprietary routes.
  Crown can release only routes it previously submitted. Recovery reconciles the
  current desired snapshot, so a route skipped during an unknown capability is not
  permanently lost just because the original delta was consumed. Duplicates remain
  coalesced; source selection, focus ownership and no-forced-playback policy are intact.
  Property-read/configuration failures emit a credential-free actionable diagnostic.
- Volume feedback 37–40 is no longer discarded. An explicitly known maximum (31/36/40)
  bounds controls and the graph. Without one, relative `0 [-1/-2]` commands delegate
  clamping to FYT, bounded by the captured supported ceiling 40; the display says
  Range not reported instead of implying the exact maximum is 36. Invalid feedback
  disables controls. No physical knob listener or duplicate volume write was added.
  **Exact live maximum discovery remains open:** captured Toolkit getters do not
  expose `sVolSrcMax`; a current value of 31/36 is not proof of the unit's maximum.
  The new known-maximum model is not populated from a guessed Android stream range.
- **285 JVM tests**, debug/release builds and lint pass. Eleven new cases cover
  denied/absent/malformed capability reads, factory exclusions, route ownership and
  recovery, wired advertisement eligibility, 31/36/40 boundaries, unknown-range
  feedback and unchanged popup baselines. Actual emulator volume views pass known
  boundaries and relative stepping at 37 with unknown range. Report:
  `android/docs/volume-capability-emulator-results.json`; repeat with
  `scripts/verify-volume-capabilities.py --install`. These are synthetic volume models,
  not physical knob/audio or live capability-discovery results.
- A fresh platform-signed APK is prepared and certificate-verified, not installed on
  the headunit. Physical regression for each transport, FM guidance/calls, property
  failures/recovery, volume variants and native maximum discovery remains required.

Static range evidence: installed MS `w0.e.f17947g` default 36 and `l0.o0.R3`
31/40 variants; `w0.i` Toolkit getters lack that scalar. Keep configured range,
observed volume and actual audible effects distinct. Other item 8 portability/status
requirements and the remaining radio/AA/DSP/Bluetooth/popup work remain open.

### Previous continuation: truthful airflow transitions

- Removed the optimistic outlet-flag rewrite from `FytVehicleSource.publish`.
  `VehicleState.requestedAirflow` carries the pending request independently of the
  reported windshield/face/feet flags. Confirmed/intermediate feedback remains visible.
- The climate page, expanded permanent strip and external popup share one presentation:
  filled selection follows reported airflow; the requested target has an amber outline,
  `CHANGING` caption and explicit requested/changing accessibility text. Completion,
  timeout/cancellation and unknown feedback do not paint the target as confirmed.
- The existing MODE-key order, debounce, per-step timeout, three-step bound, shared
  request owner and cancellation behavior are unchanged. No CAN mappings or writes
  were added. A request-only update does not summon a climate popup before actual
  outlet feedback changes.
- **274 JVM tests pass**, including five new presentation/feedback/cancellation/popup
  cases. Debug/release builds and lint pass. The actual emulator strip and popup pass
  all four synthetic confirmed stages while keeping the requested marker separate;
  source/report and final APK identity are recorded in
  `android/docs/airflow-feedback-emulator-results.json`. Synthetic fixtures emit no CAN
  commands. `scripts/verify-airflow-feedback.py --install` repeats the check. Rendered
  requested/confirmed views were visually inspected.
- A fresh platform-signed APK is prepared, but not installed on the headunit. Physical
  cycling, timeout/cancel and simultaneous launcher/popup acceptance still require the
  car. Item 11's volume-popup suppression investigation remains open, as do the other
  outstanding software/hardware items below.

### Previous continuation: native autostore and tuner-owner evidence

- Autostore decodes frequency and RSSI arrays using the factory command-33 return
  check, including unsupported `-1` legacy format. Mismatched/missing arrays and
  failed format/region queries preserve presets with an actionable issue. Frequencies
  must satisfy the observed range and channel spacing; duplicate stations retain the
  strongest signed RSSI. Crown now offers persisted Strength/Frequency ordering.
- Native autostore fills up to 18 FM or 12 AM slots across compatible banks. Factory
  minimum-frequency padding is explicit for unfilled slots. Other families and banks
  with a different range are preserved; OIRT FM1 cannot overwrite normal FM2/FM3.
  Slot names are retired on replacement, and the first stored bank/station is selected.
  This changes Crown's private presets only; factory storage remains untouched.
- Scan commits require the original epoch, selected source, band, region and range.
  Region/ranges are queried again after scanning. Source loss/calls/Cancel retire the
  epoch and use the existing native abort lane; late results cannot replace presets.
  The Scan control cancels searches, and incompatible editing is hidden while busy.
  Actual JNI abort timing/behavior is still untested on the headunit.
- Sensitivity adjustment reads `ro.fyt.sensstep` with the factory default 10 and
  existing returned min/max clamps. No physical knob handling was added.
- Installed MS evidence establishes **configuration-dependent** ownership: type 4
  with `persist.lsec.radio.ms_handler=true` uses `u0.h` → native `com.android.fmradio.b`,
  whose power loop uses open/power-up and close/power-down; false uses `u0.b`, which
  publishes stock-frontend notifications. The stock `FmService` separately owns its
  power/force-use lifecycle. This does not establish the live CC3L's current/exclusive
  owner. `HeadunitProbeActivity` now reads owner configuration, support bits and
  sensitivity step without changing them. Unknown/failed reads do not assign an owner.
  **Item 2 remains required**: typed startup/runtime failure retirement, serialized
  recovery and live ownership/power/audio-routing validation are not implemented yet.
- **269 JVM tests**, debug/release builds and lint pass. Twelve new cases cover native
  format/strength data, ordering, full capacities, OIRT, padding, coexistence, scan
  invalidation, configured-owner uncertainty and synthetic family-wide preview.
  `scripts/verify-radio-autostore.py --install` passes persisted ordering, bank-scope
  confirmation and synthetic 18-FM-slot UI. Report:
  `android/docs/radio-autostore-emulator-results.json`. No real scan/strength/power
  success is claimed. A fresh platform-signed APK is prepared but not installed.

Static evidence: `FmService.autoScan/getRdsConf/RunnableHandleScanFinish`,
`App_Radio.getStableList/comparatorFmStrength` and `ro.fyt.sensstep` initialization;
installed MS `u0.f.l/u0.h/u0.b`, `Configure.Property.MS_HANDLE_RADIO` and native
`com.android.fmradio.b.c/m0/Q`. Remaining item 3 work includes the RDS callback
lifecycle and physical reception/scan acceptance. Factory preset import was
subsequently removed from scope at the user’s request.

### Previous continuation: Bluetooth multi-call state and controls

- Callback 8 preserves both numbers in factory order `[waiting/held, current]`,
  including blank/null private caller IDs. A one-number callback retires the other
  call; confirmed idle/disconnect clears the pair. Pairing phase 6 is not a call.
  Unknown raw phases remain visible and retain active-call source ownership until
  confirmed feedback. Unknown number framing disables controls until known framing
  returns. Late numbers while disconnected cannot resurrect a call.
- Explicit actions use factory no-argument commands: swap/answer-waiting 32, merge
  39, hang-held/reject-waiting 33, hang-current 34. They require the observed two-call
  framing and non-conference call states 3/4/5, matching the retained third-call
  frontend. Generic Answer/End do not substitute for these. Conference uses ordinary
  End-all; unsupported split/swap controls are absent. Production commands wait for
  actual feedback and do not optimistically swap/merge/end local state.
- Both the phone page and external popup show the current and waiting/held callers,
  with exact normalized, unique cached-contact name lookup. Ambiguous or unmatched
  names remain numbers/unknown. The phone page can toggle its multi-call panel and
  DTMF keypad. DTMF framing, route transfer and mute remain available for supported
  call states. Overlap keeps the selected entertainment source guarded until the
  last call is confirmed ended. Changing the reported phone retires old call IDs
  while preserving an unresolved source guard until the new call-state snapshot.
- Fixed shared Toolkit callback registration: each Binder callback retains its
  registration epoch and module owner. A retired callback cannot update a replacement
  connection even when the same module Binder is reused. No callback/command logging
  was added for phone numbers, names or contact content.
- **257 JVM tests pass**, with debug/release builds and lint passing. New tests cover
  framing (including null IDs), waiting/held/conference transitions, exact command
  payloads, hang paths, route/mute, DTMF, contact ambiguity, source protection and stale
  disconnected/unknown feedback. `scripts/verify-multi-call.py --install` passes the
  actual phone page and popup View controls using synthetic calls: waiting→swap→
  mute→audio→merge→end, separate current/held hang paths, both cached names, and
  keypad/panel separation. Its real Parcel callback probe confirms a retired epoch
  cannot update a replacement connection even with a reused Binder. Report:
  `android/docs/multi-call-emulator-results.json` records the installed debug APK
  checksum. Hierarchy exports must succeed and create fresh files; a paused
  emulator-only timer permits deterministic call UI checks, then is restored.
  These tests do not exercise real HFP phone control or audible DTMF.
- Current signed APK SHA-256 is listed under Current artifact. It is not installed
  on the headunit. Full live incoming-while-talking, swap/merge/end, mute/route, DTMF,
  disconnect and contact-sharing acceptance is still required.

Saved source evidence: installed Bluetooth `Bt.phoneNumber` establishes array order;
`Ipc_New.merge3rdPhone/switch3rdPhone/hang3rdPhoneHold/hang3rdPhoneCurrent` establishes
no-argument commands; `Page_Pop3rdPhone.ResponseClick`, caller-name selection and
conference view establish UI semantics. These are ordinary static source observations,
not evidence that a phone/car executed the operations.

### Previous continuation: video failures, readiness and recovery

- Android Auto codec configure/input/output failures now report to the bound
  session/attempt and enter ordered teardown/retry. The failed pipeline retires
  once; stale session/surface callbacks cannot affect its replacement. Input wait
  is approximately 260ms maximum; visible configuration/frames without actual
  rendering fail after 8s. Hidden video and close cancel that deadline. No codec
  exception payload is logged.
- Transport start, negotiated video, incoming frames and actual rendering have
  separate milestones. Negotiated size alone never publishes Connected. Visible
  startup requires actual MediaCodec frame-rendered feedback plus incoming frames;
  hidden startup requires negotiated incoming frames and makes no rendering claim.
  Home/screen-off leaves an established session/audio alive. Each surface epoch
  recreates the codec with cached configuration and ignores released-codec feedback.
- The bounded 16-frame queue returns one credit for accepted, dropped, failed,
  rejected-dispatch and canceled work. Invalid callback payloads also return their
  credit when a session ID can be read. GAL ACKs are suppressed once that instance
  is retiring; none are sent to a replacement session.
- CarPlay EOF/I/O loss gets a designed 2s replacement grace. A replacement socket
  cancels pending loss; unreplaced loss reports the original attempt, not whichever
  attempt is current later. Intentional close/idle sockets do not fail a phone.
  Decoder input wait is bounded, and intentional surface changes cancel input
  waiting without reporting decoder failure. This grace is Crown policy, not a
  claim that OEM firmware specifies a 2s window.
- **246 JVM tests pass** (23 new video/queue/socket/coordinator cases), with
  debug/release builds and lint passing. The actual emulator GAL/JNI and MediaCodec
  probe passed rendered feedback, hidden ACKs, recreated-surface rendering, closed
  ACKs and normal-lifecycle error suppression. AUD-only data (no picture) emitted
  `Android Auto video first rendered frame timed out`. `phoneConnected=false`.
  Reports: `android/docs/android-auto-video-regression.json` and
  `android/docs/video-recovery-emulator-results.json`. The latter exercises real
  LocalSockets at a synthetic address, EOF replacement/grace, original-attempt
  failure and close/rebind. Both record the final installed debug APK checksum.
- New `scripts/verify-video-recovery.py` repeats those emulator checks sequentially.
  A fresh platform-signed APK was prepared and certificate-verified. It is not
  installed on the headunit; ADB still lists only the emulator.

Remaining acceptance for item 5: real phones on USB/wireless AA and CarPlay,
hardware configure/output faults, physical Home/screen-off/wake, actual native
socket replacement traces and continuous audible playback. Model/synthetic tests
do not establish those physical effects. Remaining areas 2–4 and 7–11 are still
required; item 4 is superseded by the latest continuation and retains physical
acceptance. Items 1/3/6 retain the explicitly listed open physical/feature checks.

### Previous continuation: startup ownership, native panel control and radio feedback

- Startup queries now distinguish missing Binder, confirmed idle, active 1–4 and
  unknown ownership (including denied lookup, descriptor/query errors and unexpected
  status). Only confirmed idle authorizes abandoned-AP cleanup. Missing Binder with
  a persisted owned AP fails explicitly and preserves it; without that marker it
  permits receiver bootstrap without AP cleanup or Wi-Fi restoration. Previous
  unclean service retirement requires confirmed idle. Timeout/retirement gates
  reject late lookup/cleanup callbacks. Hardware service recreation remains untested.
- Display settings now submits module 0 command 16 `[1]`. Removed the black-view /
  brightness shortcut and retains the current page for wake. Projection video uses
  both panel-blank callback 3 and Android-screen callback 168; either off observation
  hides video without stopping the session. Hardware keys wake through MainServer's
  retained implementation. Touch wake, panel/backlight, audio while blanked and
  ignition acceptance remain open; no physical result is claimed.
- Native RDS command 26 uses `PTYconfig`, with explicit `type=0` framing. Command 9
  `monostero` supplies actual reception, separately from command 19 force-mono
  preference (UI now says Allow stereo). Command 27 TP/TA/PTY reception is separate
  from configured AF/TA/PTY search options. Failed/unsupported reception queries
  and station changes clear received status. Radio settings shows actual reception.
  Callback lifecycle, autostore, capability/coexistence policy and physical checks remain
  open; this is polling feedback, not a completed native callback port.
- 223 JVM tests pass, including 16 new startup, panel and radio feedback cases.
  Debug/release builds and lint pass. Emulator projection verifier passes nine
  phases, Retry, climate, Now Playing, Binder framing and privileged preflight.
  Targeted settings verification passes actual reception/unavailable rows and
  page preservation after Screen off; the installed emulator APK checksum matches
  that continuation's debug build. Report: `android/docs/handoff-reliability-emulator-results.json`.
  These do not establish physical radio/panel/phone behavior.
- Signing helper now accepts a previously captured framework APK and cached key
  directory, checking both certificates before signing and verifying the result.
  A new platform-signed APK was prepared; it is **not installed on the headunit**.
  ADB lists only the emulator; connection to `172.20.10.11:5555` timed out.

Static evidence reused: installed MS `s0/i` command 16 and callbacks 3/168,
`s0/d.N`, `s0/d.M` and `e/g.G`/`e/g.d` for retained hardware-key wake.
MS APK SHA-256 `b9cb43d1d34b7255b723947ffec4798822388873e03d6b697a82e38919eb0f00`.
Radio `FmService.getRdsConf/getRdsState` and
`App_Radio.isRadioArmExternalSt_6025/isRadioArmExternalStOpen_6025` establish keys.
Retained radio APK SHA-256 `b6c254765276fc256bfa181b4907d2a24a02c7acb06074ff80f65eae6b2b4b7c`.
REA's JADX provider remains unavailable (caller-supplied MCP JAR missing); these
are ordinary saved-source observations, not REA Evidence or hardware execution.

### Previous continuation: wireless bootstrap fix installed

The earlier parity APK was installed at the user's new headunit address,
`172.20.10.11:5555`. It stalled at WAITING_FOR_PHONE with Bluetooth linked, valid
local identity and native state 0. Native serial diagnostics showed the phone's
CarPlay UUID had been recognized, but the current attempt lacked a wireless request.

Factory/native tracing established that repeated UUID lists do not repeat 109 once
the native wireless-ready flag is true; stop 201 retains that flag. Native 226
replays it to the current listener. Added the missing factory delayed refresh:
900ms after idle receiver readiness, with 600ms debounce for meaningful Bluetooth
changes, repeated for each new wireless attempt despite unchanged local identity.
It remains canceled by selection/calls/AA ownership/progress/teardown, skips wired
and adopted sessions, and does not extend deadlines. No forced BT reconnect or
blind receiver restart was added. See the updated coordinator document.

**The wireless bootstrap fix was installed and checksum verified.** The user
subsequently confirmed wireless CarPlay connects, but music cuts while video and
the session remain connected. This confirms bootstrap recovery, not audio stability.

### Previous continuation: audio focus correction built, awaiting installation

Factory tracing found separate persistent STREAM_MUSIC/GAIN ownership and native
media-on/off STREAM_SYSTEM/MAY_DUCK ownership. Crown previously conflated native
music with navigation and never requested full music focus. The new APK holds
full CarPlay music focus while connected and selected, independently of native
0/1 changes. Auxiliary focus is separate; its immediate release and the 3-second
route-157 grace match the factory. Voice/call use legacy STREAM_VOICE_CALL.
Explicit guidance still mixes over FM without selecting CarPlay; selecting FM/BT
or disconnecting releases full music ownership. Android Auto GAL remains its sole
full-music focus owner. Focus return never forces playback. Abandoned or stale
focus callbacks cannot pause a replacement owner/session. Denied requests are
logged and not recorded as granted; duplicate signal snapshots are coalesced.

All **207 JVM tests**, debug/release builds, lint, and the emulator checks for
9 phases, Retry, climate, Now Playing and Binder framing pass. New tests cover media
signal churn, guidance over FM, voice overlap, disconnect, and Android Auto focus
ownership. Added credential-free audio signal/focus request/result/change logs.
The correction addresses a proven factory mismatch; without live audio logs it
has not established that this is the sole cause of the cuts. Headunit ADB at
172.20.10.11:5555 is currently unreachable. **This audio APK is not installed or
phone-tested yet.**

The working tree has extensive pre-existing modified and untracked files,
including the projection refactor and Android Auto modules. Preserve all of it.
Do not reset, clean, discard untracked files, or assume an untracked implementation
is disposable. No commit was made for this work. No applicable `AGENTS.md` was
found during the audit; check again when resuming.

## User requirements to preserve

- All four transports must work: wired/wireless CarPlay and wired/wireless Android
  Auto. Actual Android phone validation remains outstanding.
- Crown may be used on other FYT/TEYES units. Decode the recovered Bluetooth
  messages and use hardware/firmware capabilities rather than assuming every
  unit is the CC3L.
- Keep the native engines, permanent climate strip and existing audio routing.
  The negotiated CarPlay viewport is 1280×632 with an 88px climate strip; Android
  Auto uses a 1280×720 coded frame with 88px total vertical margin.
- The fascia rotary volume knob already works. Preserve it and avoid duplicate
  volume handling. Some bezel buttons are obscured by the installation.
- **Screen off should actually turn the panel off**, while audio/session continue.
  Ignition sleep/wake should restore the remembered BT/projection choice promptly.
- CarPlay navigation must be audible over FM, with FM lowered during prompts.
  Temporary navigation, assistant and call channels must not take over the
  user's chosen entertainment source. Do not force music playback on recovery.
- Adopt existing sessions where compatible. Use the headunit's driver-side
  setting, not fixed RHD. Reconnect as quickly as the protocol/cooldown allows.
- Preserve current headunit Wi-Fi country settings; do not force the OEM `CN`.
- Keep the CarPlay native receiver supervised and ready while Bluetooth is
  selected. Recoverable phone failures retry indefinitely while projection is
  preferred, with bounded individual attempts and clean ownership. This supersedes
  the original plan's single automatic retry.
- Explicit Bluetooth selection suppresses projection until the preference changes.
  Wired attachment outranks pending discovery but does not interrupt connected
  wireless projection. Calls guard unsafe source/phone changes.
- Native return-to-interface goes directly to **Home**. Home's connected-phone
  tile opens a dedicated **CarPlay Now Playing** / Android Auto Now Playing page,
  modeled on BT Audio, with Home and Open Projection buttons. Returning Home
  leaves the session running.
- Privileged SoftAP/tethering access is an agreed deployment assumption. Probe it
  before changing Wi-Fi; do not silently fall back to local-only hotspots or
  require an ongoing ADB connection.

## Already implemented: do not redo as missing work

| Area | Current implementation |
| --- | --- |
| Connection ownership | Typed events/states/effects, serialized coordinator, attempt IDs, stale-resource cleanup, one-shot protocol deadlines and ordered teardown. |
| Native receiver supervision | Missing-Binder factory property edge `sys.fyt.carplay=0` → 20ms → `1`; 800ms recheck; Binder-death handling; independent receiver epoch; healthy receivers are not periodically looked up. |
| CarPlay handshake | Listener registration, Bluetooth identity 226, wireless 109/hotspot requests, actual network 225 → 800ms → 200 `[1]`; wired 200 `[0]`; audio-off property. |
| Wireless readiness replay | Factory-style 226 refresh after receiver readiness and on each new idle wireless attempt; Bluetooth changes debounce at 600ms. Replays the native cached 109 state rather than requiring a fresh BT connection/UUID notification. |
| Wired preflight | Native 227 `[0]` only for eligible idle wired starts. Factory normalization maps replies below 128, including unsupported transaction `-1`, to 129; other statuses stay opaque. Binder exceptions/missing accepted replies fail explicitly. Wireless/adopted sessions skip it. |
| Branding/adoption | Fresh idle initialization sends best-effort 213 with Home label and generated 180×180 PNG. Branding errors do not block essential initialization. Live native states 1–4 are adopted without duplicate start/reinitialization. Actual native PNG access/display is unverified. |
| Android Auto transport | Event-driven USB permission/accessory re-enumeration; verified wireless discovery, actual network/TCP readiness, cancellable 8s start retransmission; existing OEM GAL/JNI engine reused. |
| Privileged hotspot | Saved AP credentials, ordinary Wi-Fi disable, SoftAP/tethering/interface readiness, AP ownership, restoration markers, current-country/band/channel policy. |
| Projection Bluetooth | External FYT path retained on CC3L type 8; type 0 RFCOMM bridge handles recovered open/close/cut, UUID advertisement, 229 state and 230 bytes. Unsupported messages/writes report explicit capability errors. |
| Projection controls/audio | Recovered keys; separate screen/power observations; driver-side CAN 7/1003; navigation/voice/call routes 157/156/159; factory 3s route-release grace; source-preserving FM guidance. |
| Notifications/status | Phone capability advisories; recovered 105 action envelopes; numeric-only unknown 105/106 diagnostics; raw call states retained; FYT 170/182 and projection-family/shared-media properties; latest status republished after Toolkit reconnect. |
| Metadata/UI | Native 113 metadata/readiness, partial immutable merge, FYT metadata publication, dedicated Now Playing page, Home return and unchanged climate controls. |

Current deadlines: AP preparation 15s; negotiation 60s without meaningful progress;
120s attempt cap; accessory re-enumeration 10s; teardown 10s; CarPlay start/open
cooldown 10s. Duplicate callbacks and phone advice do not extend progress deadlines.
Capability failures and unclean teardown require resolution rather than blind retry.

See [connection state machine](android/docs/projection-coordinator.md),
[firmware status evidence](android/docs/projection-firmware-status.md), and
[Android Auto integration](android/docs/android-auto.md).

## Next work: reliability and truthful state first

This is the retained broader backlog, currently parked behind the CarPlay TODOs
above. Its historical numbering does not override the current priority order.
Source line numbers below are audit coordinates and may move. Re-read the files
before editing.

### 1. Real panel off and wake — software wiring implemented, physical checks open

- The UI now submits real FYT panel-off 16 `[1]`, leaves the current page intact,
  and no longer draws black or reduces window brightness. Callback 3/168 visibility
  is tested. Retained MainServer handles physical-key wake and panel toggling.
- Verify actual panel control and wake behavior. Keep the projection session/audio
  alive. Determine whether touch wakes this unit; no invisible wake view is used.
- Verify menu screen-off, physical screen-off, panel/backlight behavior, navigation
  audio while off, wake into Home/projection and subsequent ignition sleep/wake.

### 2. Native radio power, ownership and recovery

- **Confirmed omission, hardware consequence unverified:**
  `media/StockRadioEngine.kt:23` opens the device and tunes. It does not reproduce
  the factory tuner power-up/down, force-use/audio-routing and retry lifecycle.
- **Implemented and locally verified:** explicit wrapper/open/area/tune failures,
  native readiness retirement, bounded serialized recovery, source/call/module/close
  guards and Retry UI. Captured exception classes and failed operation stages replace
  silent initialization. See the latest continuation for the exact scope and limits.
- Compare OEM `FmNative.test_powerUp`, `FmService.powerUp` and `App_Radio` retry
  behavior. Establish which retained process owns tuner power before adding writes;
  avoid powering down a shared tuner or duplicating existing ownership.
- Complete owner-aware power/force-use lifecycle and ignition sleep/wake behavior.
  Startup/source-change/recovery is now serialized with actionable API readiness.
  Module 1 remains unavailable as a settings fallback for the established native path.
- Verify cold boot, radio selection after BT/projection, source exit/re-entry,
  native failure, process recreation and wake. Earlier tuning/band/preset checks
  passed; this omission is not proof current FM is silent.

### 3. Radio decoding, RDS, stereo and autostore

- **Fixed and tested:** command 26 reads `PTYconfig` with factory `type=0` framing.
- **Implemented and tested locally:** actual stereo uses command 9 `monostero`;
  force-mono preference is separately labeled Allow stereo. Hardware remains open.
- Configured AF/TA/PTY is separate from polled command 27 TP/TA/PTY reception. The
  native Java callback dispatch now has a guarded in-process bridge, with native
  reads on callback and retained polling. Verify actual FM JNI registration and
  tuner-delivered callback lifetime before claiming live callback acceptance.
- **Implemented and locally tested:** strength/frequency ordering, command-33 format,
  up to 18 FM/12 AM compatible slots, default padding, source/cancel/region guards,
  OIRT separation and `ro.fyt.sensstep`. Physical scan and native abort behavior still
  need acceptance. See the latest continuation for the exact scope and evidence.
- Crown presets/sensitivity are private and do not import factory private presets.
  Factory preset import is excluded at the user’s request. Keep Crown saves and
  factory storage separate; verify coexistence on the physical headunit.

### 4. Full Bluetooth multi-call state and controls — implemented; physical acceptance open

- `PhoneState` preserves both numbers, conference and unknown raw states; explicit
  factory multi-call actions use zero-argument payloads. Phone page and popup expose
  current/other callers and cached names. Source ownership persists across overlap
  and unknown call feedback. Toolkit callbacks are registration-epoch/owner tagged.
- Unit tests cover framing/commands, transitions, each hang-up, audio/mute/DTMF,
  name lookup, source guards, disconnect and unknown feedback. Synthetic popup/Binder
  and phone-page UI checks use fake calls only.
- Complete real-phone acceptance: incoming while talking, waiting/held transitions,
  swap/merge, both hang paths, conference end, route/mute/DTMF, disconnect, source
  restoration and cached/permission-gated contact names. No completed phone test is
  claimed from modeled or emulator behavior.

### 5. Android Auto video failures and recovery — implemented and locally verified; physical acceptance open

- `AutoVideoPipeline` reports codec failures once to the bound session/attempt;
  `AutoVideoFrames` tests bounded queue ownership and exact credit return.
  Coordinator integration tests require clean teardown before retry and ignore
  retired-attempt faults. `AutoVideoReadiness` separates negotiation, streaming and
  actual rendering; no size callback alone establishes Connected.
- Unit tests cover configure/input/output errors, first-render timeout, surface
  recreation, stale callbacks, hidden video and close. Actual emulator probes cover
  positive rendering/recreation/ACK and negative no-picture timeout.
- CarPlay socket loss is attempt-tagged and reports after a bounded replacement
  grace; normal close/idle/rebind is distinct. Real LocalSocket emulator checks pass.
- Complete the physical acceptance listed in the latest continuation. In particular
  verify hardware output/configure errors and native EOF/rebind traces with phones;
  synthetic tests do not classify every possible firmware transition.

### 6. Startup recovery must preserve unknown ownership — implemented and locally tested

- `StartupReceiverOwnership` replaces the exception-to-idle assumption. Failed or
  unknown queries cannot authorize cleanup; missing Binder preserves a persisted
  owned AP. Previous failed retirement requires a confirmed idle reply.
- Seven new tests cover absence, denied lookup, descriptor mismatch, query error,
  every adoptable state, unknown status, probe close, timeout and stale completion.
  Service code gates asynchronous work on current startup ownership/lifetime.
- Physical Binder/service recreation and retained AP adoption still need acceptance.
  An actual AP loss from the original bug was not observed.

## Next work: complete feature and hardware coverage

### 7. Android Auto sensors, device switching, pairing and focus

- **Implemented and locally verified:** real GPS location/satellite collection plus
  night mode, capability/permission gating, foreground ownership and session cleanup.
  Verify actual headunit/phone sensor requests, delivery, background behavior and
  provider recovery; add other supported real vehicle feeds when their sources are
  established. **Do not copy simulated/fake collectors into production as real data.**
- **Callback initialization implemented and locally JNI-verified:** production now
  constructs UserReceiver before providers, checks registration, forwards requests
  through the session owner and retires callbacks at close. Device enumeration and
  switching remain open. Stable IDs/address lookup and guarded list/error responses
  now cover known paired candidates with framework/FYT reconciliation and all-record
  replies. Completeness is established only for matching genuine adapter identities.
  Production AUTO_WIFI-origin switching now stages a known FYT-paired target, guards
  Bluetooth commands, submits the response before observed MD_BYEBYE closure, verifies
  native retirement and starts the next GAL without claiming video readiness early.
  Wired-origin same-phone HFP re-link now uses the GAL-reported peer and preserves
  USB projection. Different-phone wired transfer, complete external-FYT inventory
  and physical transfer remain.
  Actual phone-delivered requests remain
  unverified. Factory `d/b0` sends lists but does not establish a
  successful ownership transfer; default captured GalReceiver/GalIntegration still
  drop these requests/listener, so Crown supplies its own initialization.
- **Implemented and locally verified:** pairing checks the actual idle current FYT
  phone and shows clear setup feedback while retaining an empty pairing-method array.
  Factory `d/j0` posts manual pairing controls; default method settings alone do not
  establish firmware support. Verify real pairing and establish supported methods.
  Wired projection starting does not itself establish HFP calling.
- **Implemented and locally verified:** retained `NavigationFocusManager` state,
  invalid-request handling, FM source preservation and HFP high-priority audio/mic
  gating. Verify actual phone/headunit focus ordering and microphone recovery.
- **Implemented and locally JNI-verified:** actual Android headunit metadata and
  launcher software identity replace fixed Toyota/Crown/2001/CC3L CarInfo values.
  Unknown vehicle metadata stays empty; Android ID follows the captured frontend
  and is omitted from diagnostics. Driver-side gating remains. Actual vehicle
  metadata, full capability discovery and real-phone/headunit acceptance remain.

### 8. Capability-driven FYT portability and status interoperability

- **Observed-range bug fixed and locally tested:** volume 37–40 remains usable;
  relative stepping delegates hardware clamps without changing the physical knob.
  Exact maximum discovery is still required. The model represents a known maximum
  separately and the UI truthfully labels an unreported range.
- Radio backend selection, sensitivity steps, RDS support, DSP profiles, decoder
  configuration and panel geometry need capability coverage. Keep the existing
  CC3L climate geometry while adding supported variants deliberately.
- **Implemented and locally tested:** Bluetooth and mixer reads now have explicit
  Unknown states; no failed read enables a bridge or proprietary route. Required
  Bluetooth failures are actionable; mixer recovery reconciles current desired
  routes, and cleanup releases only Crown-submitted routes. Complete physical
  transport/audio/property-failure regression before claiming hardware acceptance.
- Investigate the captured MainServer's package-dependent reset of
  `sys.carlink.type`. Its applicability to the currently installed firmware and
  actual consumers of `sys.carlink.7731_cp_media` remain unverified. Do not
  impersonate `com.syu.carlink`, overwrite third-player preferences or force
  source 10 to hide this uncertainty. See the firmware-status evidence document.
- Reconcile driver side and passenger/driver labels for other vehicle profiles.
  OEM CAN drivers already apply some reverse-temperature transformations; avoid
  blindly swapping commands/feedback twice.

### 9. Full supported DSP controls and reset behavior

- **Implemented and locally verified:** chips 11/C7604, 12/DU561, 13/C7738, 14/C7738FC, 15/NOR7870 and 16/C7739 EQ
  frequency/Q editing and native saved custom slots, with feedback/capability gating.
  Chip 13 now has surround enable, individual/group timing and confirmed timing
  restore with its own callback/reset semantics; physical acceptance remains open.
  Chips 12/13 now also have guarded subwoofer cutoffs and a corrected global amp
  control. Chip 12 has stereo widening and spatial level with its own command semantics.
  Chips 12/13 now also have guarded filters, high-pass/low-pass type selectors
  and separate filter/bass resets with explicit profile-specific behavior.
  Chip-11 filters, bass, delay and stereo enhancement have guarded controls and
  separate group restores. Chip-10 C32107S gain range is corrected to 0–20.
  Profiles 17/18 now have gain/Q editing, native saves and EQ-only reset; frequency
  writes are excluded because the captured register path does not apply them.
  Other chip variants/effects and physical acceptance remain.
- Trace commands and returned ranges for each reported chip/profile before
  exposing controls; not every CC3L/FYT has every recovered feature.
- **Implemented and locally verified:** explicit Flatten versus confirmed
  Reset EQ semantics for chips 11–18. Reset sends 24 `[1]` and erases saved native EQ slots; Flatten
  changes gains while preserving Q/frequency and can autosave the current custom slot.
  Complete actual reset/recall/persistence/acoustic acceptance before claiming parity.
- Source trim values are FYT steps, not established dB. C7604 now limits writes to its traced
  0–10 applied range while retaining larger raw reports. Other profiles and actual
  audible effects still need verification.
- Navigation prompt-level control is accepted by the service, but its audible
  consumer remains unproven in the installed mixer. Do not claim volume changed
  solely from command acceptance or echoed feedback.

### 10. Bluetooth metadata, contacts, assistant and optional features

- **Implemented and locally verified:** ordinary BT Audio handles artwork 51,
  total/current milliseconds 2/28 and codec 47, using the shared bounded projection
  artwork loader. Confirm native callback delivery, file readability and playback
  transitions on the headunit; emulator synthetic feedback is not phone validation.
- **Implemented and locally verified:** unique cached caller-name lookup, per-phone
  favorites/nine speed-dial slots, automatic contact-sync policy and filtered/sorted
  history with retained caches. Real PBAP/permission and phone-switch behavior still
  need acceptance. Supported contact photos remain open: callback 22 supplies no photo
  reference and the captured global `/data/blink/<number>.JPEG` needs verified ownership.
- **Implemented and locally verified:** ordinary Bluetooth assistant indication
  follows tri-state feedback 43. Confirm native delivery with actual phones; audio
  still uses the retained stack and no assistant-audio validation is claimed.
- **Implemented and locally verified:** feedback-confirmed Bluetooth power and
  guarded access to the installed OEM Bluetooth app. Physical/backend behavior still
  needs acceptance. SMS connect/read 50/49 and Crown ringtone selection remain open;
  see the latest source trace above. Do not log contact/message/phone identifiers.
- Trace remaining maintenance/OBD settings separately: factory reset, Bluetooth
  firmware update and OBD-specific pairing are not generic phone-pairing commands.
  Preserve access to needed installed OEM settings while implementing safe,
  capability-aware Crown controls. Firmware flashing is separate deployment work.

### 11. Popup ownership and truthful climate transitions

- **Implemented and locally verified:** bounded reactive volume-window dismissal
  handles callback-before-show ordering and retires queued hides when Crown loses
  popup ownership. No exported persistent suppression API was established in the
  captured MS source. A brief OEM frame can still appear; physical no-flash and
  disabled/permission-off acceptance remain open. Do not disable MainServer or
  essential driver packages. See the latest continuation for evidence and limits.
- Climate popup suppression is different: recovered module 7 command 1009 `[0]`
  persists the setting, and Crown stores/restores the original value.
- **Implemented and locally verified:** IS300 airflow requests are separate from
  reported outlet flags. All climate views keep confirmed/intermediate selection and
  mark the pending target as Changing, with timeout/cancel guards retained. Complete
  physical CAN/popup acceptance; the latest continuation records the local scope.
- Vehicle support is deliberately narrow: IS300 profiles 3080631/3146167 and
  Alphard direct-airflow profiles 4063687/4129223/4719047. Add additional drivers
  only from recovered mappings; never guess generic CAN writes.

## Important distinctions and corrections

- FYT still supplies the actual CAN driver, amplifier/DSP processing, HFP/A2DP/
  AVRCP transport and projection engines. Missing Crown controls do not mean those
  OEM backends were removed. Driver amplifier-wake/profile initialization remains
  in MainServer; do not duplicate it without evidence.
- The vehicle amplifier's current 0–127 attenuation range, inversion and quiet-side
  limit 40 are later explicit user choices, with tests. Older notes saying 0–63
  are historical; do not revert based on them.
- Crown Fahrenheit setpoint labels follow its discrete 66–95 scale deliberately;
  ambient uses normal conversion. Do not classify that as an accidental formula bug.
- Ambient input now exists via system module 0 callback 40. Older README statements
  that no ambient callback is established are stale; reconcile documentation with
  `FytVehicleSource` and current evidence.
- Phone capability -2 means the factory reports communication interruption and
  reconnection. Its resource filename mentions low signal, but that is **not proof
  of weak Wi-Fi**. -1 reports unsupported iOS; 0 asks to check phone Bluetooth settings.
- Native 105 is an action envelope, not all plain diagnostics. Unknown events
  must remain unknown, not guessed errors or connection progress.
- Advanced factory BT/DSP features can be reseller/phone/hardware gated. Recovered
  source establishes a path, not that this CC3L exposes every feature.
- Historical polling/local-only-hotspot descriptions in older integration docs
  are superseded by the current coordinator/provisioning document.

## Verification and deployment baseline

Historical verification before the 12 October continuation (current checks above):

- **202 JVM tests, zero failures/errors/skips.** Debug/release builds and debug lint
  pass. This tests modeled behavior, not physical phone/amp operation.
- Emulator verifier passed nine connection phases, immediate Retry, climate
  interaction, Now Playing/Home, phone advice, real Parcel framing for recovered
  actions/calls, branding 213 and wired 227 including its unsupported fallback.
  Report: [projection-coordinator-emulator-results.json](android/docs/projection-coordinator-emulator-results.json).
- The separate actual OEM GAL/JNI emulator probe passed startup, compatible
  discovery, Wi-Fi endpoint/native TCP exchange and metadata/key/media-focus
  linkage. `phoneConnected=false`. Report:
  [android-auto-coordinator-regression.json](android/docs/android-auto-coordinator-regression.json).
- The CC3L hotspot probe passed privileged AP/tether/interface readiness, teardown
  and restoration of initially enabled Wi-Fi. It did not establish a phone session
  or verify every native property/Binder operation after signing. Report:
  [projection-hotspot-cc3l-results.json](android/docs/projection-hotspot-cc3l-results.json).
- Earlier wired/wireless CarPlay success and radio/CAN hardware checks predate
  these latest changes. Do not describe the latest APK as phone-validated.

Current artifact:

```text
android/app/build/outputs/apk/platform-debug/Crown-platform-debug.apk
SHA-256: a431877613275f0f50f13fc8905af7d97994f4e911dcd1395b894cd5312d363a
Platform certificate SHA-256:
4dd271a014e4abc6909325054a6cdfcd5e1b536eeb65c16c9c4ff891eae8a827
```

The current APK was signed and certificate-verified using the saved actual CC3L
framework certificate and cached matching key. **The signed APK is not installed on
the physical headunit.** Its corresponding debug build was installed on the owned
emulator for the focused EQ save-eligibility/autosave UI and repository/Binder checks; Home
was restored afterward. The preceding EQ report records its own APK hash. Historical HFP-relink/native-handover
JNI reports retain their original APK hashes.
The previous bootstrap APK (SHA-256 beginning 634f0c86) was installed and verified;
the user confirmed wireless connection afterward. Headunit IPs may change with
network mode. Reconnect to a reachable network to install the audio update.
Preserve app data and active-call/session boundaries for future updates.

The earlier Lexar `Crown-2026-10-11.apk` flash-drive copy contains the pre-bootstrap
fix build (`a02f42e…`). It was safely ejected. Recopy the current artifact if a USB
installation is needed; that earlier file is no longer the newest build.

Future CC3L updates need the same platform certificate. Do not install the normal
debug-signed emulator APK over the platform-signed car install or uninstall just
to bypass a signature mismatch. The signing helper verifies the actual firmware.
Secrets/keys are outside the repo; never paste their contents into logs or handoffs.

The OEM Java `com.syu.carlink` frontend remains disabled, and stock projection
autoconnect is suppressed with FYT 166 `[0]`. **Keep its package/native library
files installed.** Do not run both video frontends simultaneously. The system
receiver wrapper depends on those library paths. Preserve existing Home, overlay,
battery and privileged-hotspot provisioning.

### Local commands

Run from the repository root. Current JDK/tool paths are local to this workstation.

```sh
env JAVA_HOME=/Users/malonso/Library/CrownAndroid/tooling/jdk-17.0.20.1+1/Contents/Home \
  android/gradlew -p android :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug

python3 scripts/verify-projection-coordinator.py --install

python3 scripts/verify-handoff-settings.py --install

python3 scripts/verify-multi-call.py --install

python3 scripts/verify-radio-autostore.py --install

python3 scripts/verify-airflow-feedback.py --install

python3 scripts/verify-volume-capabilities.py --install

python3 scripts/verify-video-recovery.py --install \
  --factory-apk /tmp/crown-carlink-installed.apk \
  --decoder-sample /tmp/toyota-auto-decoder.h264

python3 scripts/probe-android-auto.py --serial emulator-5554 \
  --factory-apk /tmp/crown-carlink-installed.apk --wireless \
  --output android/docs/android-auto-coordinator-regression.json
```

Run UI and GAL probes sequentially: both control the same emulator. Re-run or
extend checks for meaningful new behavior, not merely to repeat a passing baseline.
For signing with a connected, verified CC3L:

```sh
python3 scripts/sign-cc3l-apk.py --serial ACTUAL_CC3L_SERIAL
```

With the previously captured actual framework APK and cached matching signing
material, the helper also supports offline signing:

```sh
python3 scripts/sign-cc3l-apk.py --framework-apk PATH_TO_CAPTURED_FRAMEWORK_APK \
  --key-directory PATH_TO_CACHED_PLATFORM_KEY_DIRECTORY
```

Both firmware and signing certificate must match the pinned CC3L certificate;
this does not claim live device reachability or authorize another firmware's key.

Review [setup helper](scripts/setup-launcher.py) before provisioning; it changes
Home/permissions/package state. An ordinary update uses the correctly signed APK
with `adb install -r`. Do not disable Play Protect globally to install it.

### Required physical acceptance matrix

- Each of the four phone transports: cold boot, remembered autoconnect, unplug/
  reconnect, Bluetooth ↔ projection, Home/Now Playing ↔ video, screen-off/wake.
- Wi-Fi initially enabled and disabled: success, timeout, cancellation while
  switching, AP loss, recovery, final restoration and retained credentials/country.
- FM music with navigation prompts, Siri/assistant, calls and overlapping channels:
  actual audibility, ducking level, restored source and no forced playback.
- Calls while negotiating, incoming/held/waiting/conference calls, swap/merge/end,
  Bluetooth audio transfer, caller names and contact sharing.
- Native Binder death, failed teardown, service/process recreation, USB permission
  denial and Android accessory re-enumeration. No competing owner or false Connected.
- Radio cold start, power/wake, region spacing, RDS/stereo, seek/scan/autostore,
  saved presets and source transitions.
- Physical knob/bezel keys, DSP capability/ranges, climate commands and confirmed
  feedback. Keep existing fan/temperature/airflow behavior intact.
- FYT vendor force-stop cleanup and ignition sleep/wake. Android battery exemption
  does not establish immunity from the separate vendor cleanup policy.

Record timestamped/elapsed transitions, attempt/receiver IDs and command results;
exclude credentials, MACs, phone numbers, contact/message contents and binary BT data.
Update docs with observed traces and remaining limits after actual tests.

## Evidence map for the next agent

### Repository entry points

- Projection: `android/app/src/main/java/dev/crown/headunit/projection/`;
  especially `ProjectionService`, `ProjectionCoordinator`, `ReceiverLiveness`,
  `AndroidAutoSession`, both video receivers and `ProjectionFirmwareStatus`.
- FYT core: `media/FytModule.kt`, `media/MediaRepository.kt`,
  `media/NativeRadioController.kt`, `media/StockRadioEngine.kt`,
  `headunit/HeadunitRepository.kt`, `headunit/HeadunitState.kt`.
- Calls/climate: `model/PhoneState.kt`, `data/FytPhoneSource.kt`,
  `data/FytVehicleSource.kt`, `model/FytCommands.kt`, `ui/PhoneOsdView.kt`,
  `ui/MediaPages.kt`, `ui/HeadunitPages.kt` and popup services.
- Historical evidence: [projection integration](android/docs/projection-integration.md),
  [CC3L handoff](android/docs/teyes-cc3l-handoff.md),
  [airflow investigation](android/docs/lz-airflow.md),
  [command reference](android/docs/toyo-is300-command-reference.md),
  and [Android README](android/README.md). These mix historical/current findings;
  resolve conflicts against current code, artifact identity and newer live traces.

### Saved factory artifacts and decompilation

Local `/tmp` paths are reusable evidence, but may disappear. Verify target identity
and re-extract from the known factory APK when needed rather than inventing results.

| Target | Evidence locations and useful classes |
| --- | --- |
| Installed CarLink 2.25.1023.1625 / 2125102316 | `/tmp/crown-carlink-installed.apk`; `/tmp/crown-carlink-full/sources`; selected bad-code extraction `/tmp/crown-oem-events/sources`. `f/c`, `f/e`, `c/m`, `c/i`, `c/l`, `com/syu/carlink/CarLinkService`; AA `d/t`, `d/b0`, `d/j0`, `d/w`. |
| CarLink retained artifact | `/Users/malonso/Documents/Codex/2026-10-06/w/work/lz-protocol/teyes-projection/vital-app/190000000_com.syu.carlink.apk`. APK SHA-256 `65c970a06013ec5515b4361116c16f0759b7f32bb8ac9e5669d3b11c2a94570e`; matching `classes4.dex` SHA-256 `2e4b898021e7768a0cf629a2c84059d11ad44dcccdc9e6fe0106fbfde8515476`. |
| Actual installed MS source | `/Users/malonso/Library/CrownAndroid/headunit/ms-installed-src/sources`. `w0/g`, `module/sound/AudioDevice`, `s0/i`, `e/f`, `l0/o0`, vehicle driver `i0/fh`. Earlier captured installed version is 25.1107 / 2125110709. |
| Other captured MainServer | `/Users/malonso/Documents/Codex/2026-10-06/w/work/lz-protocol/ms-decompiled/sources`; `module/i/a`, `module/i/h` identity resets. Do not assume it is the currently installed build. |
| Radio factory sources | `/tmp/crown-radio-src/sources`; `com/android/fmradio/FmNative.java`, `FmService.java`, `com/syu/radio/App_Radio.java`. Reconfirm APK/version identity for device-specific claims. |
| Installed Bluetooth 1.0 / 2119010940 | `/Users/malonso/Library/CrownAndroid/headunit/bt-installed-src/sources`; `com/lsec/core/ipc/module/main/Bt`, `com/syu/app/ipc/Ipc_New`, `Ipc_NewNotifyPage`; pages `Page_Pop3rdPhone`, `Page_Dial`, `Page_Av`, `Page_Favorite`, `Page_Set`. |
| EQ factory sources | `/tmp/crown-eq-src/sources`; `com/syu/eq/jar/finl/FinalSound`, `com/syu/eq/sound/QLayoutAKM`, `SoundFragmentAKM` reset. Reconfirm chip/version applicability. |
| Native receiver boot | Retained `teyes-projection/vendor-files/etc/init/hw/lsec.carplay.rc` and `cps.sh`. Service is disabled/oneshot; runtime frontend supervision is needed. |

Useful audit coordinates: radio factory `FmNative:112`, `FmService:159,424,483,521,735`,
`App_Radio:216,662,880,1300,1507`; BT `Bt:50`, `Ipc_New:599,624,851,947`,
`Ipc_NewNotifyPage:456`, `Page_Pop3rdPhone:112`; EQ `SoundFragmentAKM:477`.

The reverse-engineer-anything skill was used for evidence workflow and independent
read-only audits. REA Android package inspection previously failed because the
caller-supplied JADX MCP JAR was unavailable (`/tmp/crown-rea-carlink-package.json`).
Existing matching JADX decompilation was reused. Do not repeat that identical
blocked call without repairing the provider, fabricate REA Evidence IDs, or claim
static source inspection observed hardware execution.

Some factory GAL initialization source embeds certificate/key blobs. Inspect
focused surrounding code and avoid dumping those blobs or other secrets into tool
output. Retain credential-free source coordinates and artifact hashes instead.

## Definition of completion

Close each issue with implemented behavior, appropriate tests, capability/ownership
guards and its validation evidence. Keep untested hardware effects explicitly open.
The user wants these gaps addressed, not repeatedly relabeled optional. Complete
software work that can be done locally, prepare a correctly signed APK, then use
the physical headunit/phones to establish the remaining behavior. Update this
handoff as work proceeds so completed fixes and unresolved evidence stay distinct.
