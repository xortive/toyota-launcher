# Profile-independent airflow forwarding candidate

Recovered from the January 2026 Teyes MS APK:

- Local source: `teyes-ms-20260113-src/sources/` under the handoff research root.
- APK SHA-256: `d5fc9fffb2a4ee5453effd9dbb98e72d081bc984aa6dfa644cf54f4d4ed8955e`.
- `a/j.java`: toolkit module 7 resolves to `j0.jt`.
- `base/b.java`: Binder `Z0` queues command dispatch into `N2`.
- `j0/jt.java`, `N2`: commands below 1000 go through `X2` to the selected driver's `Z0`; command 1042 instead copies the whole integer array into bytes and calls `z.k.r`, without consulting the profile.
- `j0/hh.java`, `Z0` case 33: Alphard mode keys construct `5A A5 02 3D key pressed 00` and pass it to `T3`.
- `T3` for profiles 4063687, 4129223, 4719047 computes the low byte of the sum of preceding bytes, then calls the same `z.k.r`.
- `z/k.java`, `r`: sends the supplied byte array through `z.a.f18232i.i`.

Therefore the proposed Binder call for Face press is:

```text
CAN module 7 · cmd(1042, [90,165,2,61,26,1,89], null, null)
Face release:       [90,165,2,61,26,0,88]
```

Keys: Face 26, Face+Feet 27, Feet+Windshield 28, Feet 29. Both press and release frames include their own sum checksum. No E3 prefix or additional guessed framing is added.

The user confirmed direct modes by selecting Alphard on the live head unit and tapping its stock climate controls. That proves decoder acceptance through that route, not yet command-1042 forwarding with an IS300 profile. The app now uses this static-evidence-backed candidate for direct modes while IS300 supplies standard HVAC/amplifier controls and callbacks. No custom profile or modified service APK is required **if the installed service retains this forwarding path and exposes the Binder service**. Validate on the CC3L; no live result is claimed here.
