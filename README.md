# XM5

A small, modern control app for the Sony WH-1000XM5 headphones. It shows every setting the headset
offers and needs no account and no internet.

## What it does

- **Noise cancelling** on or off, from the app, a Quick Settings tile and the ongoing notification.
  Off is the headset's own off mode, not ambient sound.
- **Battery** level and charging state, also in the notification.
- **Keep Speak-to-Chat off:** a watchdog, on by default, that turns Speak-to-Chat off again whenever
  the headset turns it on, and counts how often it did. Switch the watchdog off to get a plain
  Speak-to-Chat switch instead.
- **Equalizer:** the headset's presets, your own 5-band curve and Clear Bass.
- **Every other setting the headset lists**, in the same list: ambient sound level, voice focus,
  wind noise reduction, NC Optimizer, DSEE Extreme, what the buttons do, pause when taken off,
  connection quality, LE Audio, automatic power off, voice guidance, the volume limit, the general
  switches such as connecting to two devices and the touch panel, and turning the headset off.
- **Devices:** the phones and computers the headset has paired. Connect or disconnect one, choose
  which connected device plays, forget a device, or put the headset in pairing mode for a new one.
- Only features your headset reports are shown. Sony's own logging and telemetry commands are
  never sent.
- **Log:** every message XM5 and the headset exchange, named by Sony's command name. It stays in
  the phone's memory until you share it or close the app.

Firmware updates need Sony's app: the update files come from Sony's servers, XM5 has no internet
access, and a failed update can break the headset.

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

- Copied: `sony/SonyFrame.kt`, `sony/SonyNoise.kt`, `sony/SonyEq.kt`, `sony/SonyControls.kt`,
  `sony/SonyEffects.kt`, `sony/SonySettings.kt`, the Sony data files in `app/src/test/resources/sony/`.
- Adapted: `sony/Xm5Session.kt`, `bluetooth/SppLink.kt`,
  `bluetooth/SonyGattLink.kt`, `bluetooth/HeadsetLinks.kt`, `bluetooth/Conversation.kt`.
- Generated from PairFree's data: `sony/SonyTables.kt` (by `tools/gen_sony_tables.py`, a port of
  PairFree's generator).
- Tests ported from PairFree's `SonyTest.kt`: `SonyProtocolTest`, `Xm5SessionTest`.

The device management messages follow the layouts documented by
[libmdr](https://github.com/mos9527/SonyHeadphonesClient) (MIT); `sony/SonyDevices.kt` is XM5's own code.

XM5 is not made by or affiliated with Sony.
