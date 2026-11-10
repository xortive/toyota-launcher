# Projection firmware status publication

Crown publishes the status outputs recovered from the installed CC3L factory
CarLink APK. These writes describe projection; they do not choose an entertainment
source, launch the disabled factory frontend, or issue playback commands.

| Output | Recovered factory behavior | Crown behavior |
| --- | --- | --- |
| FYT system module 0 command 170 | Native call notification 107 preserves raw state 1 or 2; every other state becomes 0. Call audio remains active for any raw state greater than zero. | Preserve detailed publication separately from the active-call audio boolean; reset on actual session release. |
| `sys.carlink.type` | 0 means no active projection family, 1 CarPlay, 2 Android Auto. Factory UI resume and media events also write the family. | Publish the owned family at protocol start, native progress and adoption; restore 0 after release. Returning Home retains the live family. |
| `sys.carlink.7731_cp_media` | The same factory LiveData field receives native audio 2048/2049 and Now Playing playback status 2/1; the observer writes the strings `false`/`true`. | Reproduce both event paths, including their shared last-event behavior. The property name is not evidence that this represents only a music stream. |
| FYT system module 0 command 182 | `[linkMode, linkState]`. Modes are CarPlay USB 0, CarPlay Wi-Fi 1, Android Auto USB 2, Android Auto Wi-Fi 3; disconnected is -1. Native connection states 0/1/2/3/4 map to 3/4/6/7/5. The explicit CarPlay start sets link state 254. Android Auto negotiating/connected map to 4/5. | Publish the recovered values; precise native progress takes precedence over Crown's broader negotiation phase. Clean release publishes `[-1,3]`. |
| `sys.carlink.size.width`, `sys.carlink.size.height` | Read with display dimensions as defaults during factory service startup. These are configuration inputs, not status outputs. | Leave untouched. Crown continues to configure its 1280×632 viewport and preserve the climate strip. |

The publisher owns a separate FYT module connection. On toolkit bind or rebind,
it republishes only its latest status snapshot. It never queues old source or
playback actions. Property write failures produce a named, credential-free
diagnostic. The factory mixer exclusions (`8830`, `cp.audiooff`, `cp.nomix`) affect
audio routing, not these status publications.

## Evidence and limits

Recovered installed APK source locations under `/tmp/crown-carlink-full/sources`:

- `f/e.java`: native 107, native connection-state mapping, audio 2048/2049, and
  Now Playing playback status.
- `c/x.java`, branch 1: detailed call-state clamp versus separate active boolean.
- `CarLinkService.java` under `com/syu/carlink`: `onCreate` call observer sends
  170; observer branch 0 writes `7731_cp_media`; startup reads size overrides.
- `c/b.java`, branch 5: sends 182 using the current transport and link state.
  Branches 10/11 establish CarPlay wireless/wired mode 1/0.
- `f/c.java`, `h(int)`: initial native start publishes link state 254.
- `d/a.java`: Android Auto family 2 and negotiating/connected link state 4/5.
- `d/k.java` and `android/accessibilityservice/b.java`: Android Auto wireless/USB
  transport modes 3/2.

A separately captured MainServer decompilation under
`Documents/Codex/2026-10-06/w/work/lz-protocol/ms-decompiled/sources` contains an
additional compatibility constraint: `module/i/a.java`, `a(String)`, updates
`persist.sys.syu.thirdplayer` and resets `sys.carlink.type` to 0 unless the string
equals `com.syu.carlink`. Its source-switch method can clear this identity when
leaving source 10; `module/i/h.java` also clears it in particular radio-switch and
MCU-off paths. This applies to that implementation (selected by `h.a(int)` case
1), not necessarily every FYT unit or the current installed MainServer version.

Crown does not impersonate `com.syu.carlink`, overwrite the third-player
preference, or force source 10 to work around that coupling. Those changes would
conflict with Home and FM navigation behavior. The actual firmware consumers of
`7731_cp_media` and the full consequences of external type resets remain
unverified. No reader for that media property was found in the selected
MainServer sound/Bluetooth/main sources or the extracted native projection
libraries. This is a bounded search result, not proof of no consumer.

Eleven pure policy tests cover all four modes, exact call states, native link-state
mapping, status reset, repeated callbacks, stale CarPlay notifications during
Android Auto ownership, rebind publication, receiver preparation and native
progress preservation, and retaining status until an unsuccessful teardown's
ownership is actually released. Audible and cross-application effects still require the
headunit; emulator status tests cannot establish them.
