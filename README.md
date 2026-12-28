# XM5

A small, modern control app for the Sony WH-1000XM5 headphones. It shows every setting the headset
offers and needs no account and no internet.

## What it does

- **Noise cancelling, ambient sound or off**, from the app, the notification (also on the lock
  screen) and a home screen widget. Off is the headset's own off mode, not ambient sound.
- **Quick Settings tile:** a tap switches noise cancelling on and off. Holding it opens a small sheet
  with the battery, the three noise modes, the sound presets and the devices.
- **Battery** level and charging state, in all of those places.
- **Keep Speak-to-Chat off:** a watchdog, on by default, that turns Speak-to-Chat off again whenever
  the headset turns it on, and counts how often it did. Switch the watchdog off to get a plain
  Speak-to-Chat switch instead.
- **Equalizer:** the headset's presets, its custom slots, five bands and Clear Bass. Moving a slider
  on a preset saves the changed sound over the custom slot you used last.
- **Every other setting the headset lists**, on its own page: wind noise reduction, NC Optimizer,
  DSEE Extreme, what the buttons do, pause when taken off, connection quality, LE Audio, automatic
  power off, voice guidance, the volume limit, the general switches such as connecting to two devices
  and the touch panel, and turning the headset off.
- **Devices:** the phones and computers the headset has paired, as a row of buttons on the first
  screen. A tap connects a device or plays from it. With two devices connected, a third one takes the
  place of the one that is not playing. Disconnecting, forgetting and pairing sit on their own page.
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
the headset connects to the phone, and runs a small foreground service while it is connected. When
the headset stops answering, XM5 hangs up after about ten seconds and connects again. While the
headset is off or with another device, XM5 waits for Android to report it back.

XM5 has its own application ID, so it installs next to Sony's app. Only one app can talk to the
headset's control channel at a time.

## Backups

Settings (the watchdog, its count, the custom equalizer slot used last) are included in Seedvault and
other Android backups. The pairing with the headset is not: after a restore, XM5 shows the pairing
step again.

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

The noise mode, device and menu icons are [Material Symbols](https://github.com/google/material-design-icons) (Apache License 2.0).

XM5 is not made by or affiliated with Sony.
