# XM5

A small, modern control app for the Sony WH-1000XM5 headphones. It does a handful of things and
needs no account, no internet and no Sony app.

## What it does

- **Noise cancelling** on or off, from the app, a Quick Settings tile and the ongoing notification.
  Off is the headset's own off mode, not ambient sound.
- **Battery** level and charging state, also in the notification.
- **Keep Speak-to-Chat off:** a watchdog, on by default, that turns Speak-to-Chat off again whenever
  the headset turns it on, and counts how often it did. Switch the watchdog off to get a plain
  Speak-to-Chat switch instead.
- **Equalizer:** the headset's presets, your own 5-band curve and Clear Bass.
- **Automatic power off** when you take the headset off, as one switch.
- Only features your headset reports are shown.

The Speak-to-Chat messages follow Sony's app and PairFree's tests. PairFree has a capture of the
read from the WF-1000XM5 earbuds, not from the WH-1000XM5, so this part is the least proven.

## Pairing

On first start XM5 asks for the Nearby devices and notification permissions, then lets Android
find your WH-1000XM5 through the companion device dialog. After that it connects by itself whenever
the headset connects to the phone, and runs a small foreground service while it is connected.

XM5 has its own application ID, so it installs next to Sony's app. Only one app can talk to the
headset's control channel at a time.

## Backups

Settings (the watchdog, its count) are included in Seedvault and other Android backups. The
pairing with the headset is not: after a restore, XM5 shows the pairing step again.

## Build

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest
./gradlew :app:assembleRelease
```

Every push to `my-main` builds a signed release through `.github/workflows/release.yml`.

## Licence and credit

XM5 is free software under the GNU General Public License version 3 or later (see `LICENSE`).

The Sony protocol code comes from [PairFree](https://github.com/Omega-Destroyer/PairFree)
(GPL-3.0-or-later), commit `401e377`. Copied and adapted files keep PairFree's headers:

- Copied: `sony/SonyFrame.kt`, `sony/SonyNoise.kt`, `sony/SonyEq.kt`, the Sony data files in
  `app/src/test/resources/sony/`.
- Trimmed or adapted: `sony/SonyControls.kt`, `sony/Xm5Session.kt`, `bluetooth/SppLink.kt`,
  `bluetooth/SonyGattLink.kt`, `bluetooth/HeadsetLinks.kt`, `bluetooth/Conversation.kt`.
- Generated from PairFree's data: `sony/SonyTables.kt` (by `tools/gen_sony_tables.py`, a port of
  PairFree's generator).
- Tests ported from PairFree's `SonyTest.kt`: `SonyProtocolTest`, `Xm5SessionTest`.

XM5 is not made by or affiliated with Sony.
