# XM5: droid app

An original app (no upstream fork): a small control app for the Sony WH-1000XM5, built on Sony
protocol code copied from PairFree. It is maintained as a droid app and shipped as signed GitHub
releases. The full conventions and workflows (change, build, release) live in the droid skill: load
it with `/droid` before any branch, signing or release work. When it isn't available, the ground
rules below are enough to work safely.

## This repo

- `origin` is Staninna/XM5. There is no `upstream` remote: PairFree is ported by hand (below).
- `my-main` holds all work and is the GitHub default branch.
- Application ID `io.github.staninna.xm5`. It installs next to Sony's app.
- Release build: `:app:assembleRelease`, JDK 21. `.github/workflows/release.yml` is the only release
  path. Tags are `v<versionName>`, or `v<versionName>-<n>` when that version was already released.
- Verify: `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:assembleRelease`.
- Debug builds install as `io.github.staninna.xm5.dev`, next to the release, with their own data.

## Ground rules

- **Commit to `my-main`**, directly or through a short-lived branch merged into it. `my-main` is
  published, so its history only grows: merge, never rebase.
- **A push to `my-main` is a release.** CI tags it and publishes a signed APK. Raise `versionName`
  and `versionCode` in `app/build.gradle.kts` for each new release. Pushes that only touch the
  `paths-ignore` list in `release.yml` (docs, `*.md`, `tools/`) or carry `[skip ci]` don't release.
- **Cloud sessions** (no `~/code/android-apps/release-keys` folder) have no signing keys, but CI
  signs releases with the secrets on GitHub: commit on `my-main` and push it once the work is
  verified. If the environment has no Android SDK, install one in `/opt/android-sdk`; if that's
  impossible, say so and don't push.
- **Verify before committing:** build the debug variant and run the unit tests. Before pushing, also
  build the minified release: R8 problems only show up there.
- **Tags:** pushed tags stay where they are; a failed release is fixed by pushing a fix.
- **Signing keys are hands-off.** Only the droid scripts (`signing-key.sh`, `build-signed.sh`) touch
  them. Never read, print or create keystores (`*.jks`, `*.keystore`, `keystore.properties`) or
  anything in the release-keys folder.
- **Commit identity:** the GitHub noreply address in the repo's local git config. Before committing,
  confirm `git config --local user.email` ends in `@users.noreply.github.com`.
- **Small, focused changes** in the app's own style.

## App rules

- **No INTERNET permission.** Check the merged manifest after adding a dependency.
- The touch panel switch is shown only when the headset describes a general setting titled
  `TOUCH_PANEL_SETTING`. With it off the headset ignores touches, so the switch is the way back on.
- Show only what the headset lists in its support tables. Never send Sony's LOG or UPDT commands.
- The log (`HeadsetRepository.log`) is in memory only; it leaves the phone only when the user shares it.
- No firmware updates: the files come from Sony's servers, and a failed flash can brick the headset.
- Setting labels live in `ui/SettingLabels.kt`; a key it doesn't know shows as readable text.
- `service/Connector.kt` decides when to connect, hang up and try again. Keep it pure Kotlin, so
  `ConnectorTest` covers it. XM5 stays quiet while Android has no headset connected.
- Everything Android knows about the headset goes through `bluetooth/HeadsetAccess.kt`. The debug build
  puts `fake/FakeHeadset.kt` behind it, so each state can be seen on an emulator:
  `adb shell am broadcast -n io.github.staninna.xm5.dev/io.github.staninna.xm5.fake.FakeReceiver --es state connected`
  (or `connecting`, `silent`, `no_channel`, `away`, `bluetooth_off`, `unpaired`, `real`). It stays in
  `src/debug`, out of the release.
- The notification and the widget share their buttons (`HeadsetService.noiseIntent`), and with the tile
  their words and icons (`service/NoiseWords.kt`).
- New icons come from Material Symbols Rounded (Apache License 2.0); name the symbol in the file's first line.
- Settings live in `shared_prefs/xm5_settings.xml` and go into Seedvault backups
  (`res/xml/data_extraction_rules.xml`). The CompanionDeviceManager association does not survive a
  restore; the app shows the pairing step again when there is none.

## PairFree provenance (GPL-3.0-or-later)

The Sony protocol code comes from PairFree, https://github.com/Omega-Destroyer/PairFree, at commit
`401e377`. Treat that project as reference data. Copied files keep their licence headers and stay
close to the original, so PairFree fixes can be ported by hand: diff the PairFree file against the
commit above and apply the change here.

| XM5 file | PairFree source |
|---|---|
| `sony/SonyFrame.kt`, `SonyNoise.kt`, `SonyEq.kt` | `android/protocol/.../protocol/sony/`, copied, package changed |
| `sony/SonyControls.kt`, `SonyEffects.kt` | same folder, copied; every key preset is selectable |
| `sony/SonySettings.kt` | `Settings.kt` (the settings model), copied without `Setting.Text` and restart |
| `sony/SonyTables.kt` | generated from PairFree's `data/sony` JSON by `tools/gen_sony_tables.py` (a port of its table generator) |
| `sony/Xm5Session.kt` | adapted from `SonySession`: every setting it offers, as one list of groups |
| `bluetooth/SppLink.kt` | `android/app/.../bluetooth/SppLink.kt` |
| `bluetooth/SonyGattLink.kt` | `GattLink.kt` plus the Sony `GattSpec` |
| `bluetooth/HeadsetLinks.kt`, `Conversation.kt` | route choice and conversation adapted from `SonySpec.open` / `SonyModels.identify` |
| `src/test/resources/sony/*.json` | `data/sony` and the test vectors, copied |
| `SonyProtocolTest`, `Xm5SessionTest` | ported from `SonyTest.kt` |

Regenerate the tables after updating the JSON:

    python3 -I tools/gen_sony_tables.py app/src/test/resources/sony app/src/main/kotlin/io/github/staninna/xm5/sony/SonyTables.kt

`sony/SonyEq.kt` and `sony/Xm5Session.kt` carry XM5's own additions: a slot to write a curve into, and
moving the headset to another device step by step.

`SpeakToChatWatchdog.kt`, `SonyDevices.kt`, `SonyNames.kt`, `HeadsetAccess.kt` and the UI and service code are XM5's own.
`SonyDevices.kt` (multipoint: the paired-device list, connect, disconnect, unpair, play from, pairing
mode) follows the table 2 PERI layouts in libmdr (mos9527/SonyHeadphonesClient,
`libmdr/include/mdr/Generated/ProtocolV2T2.hpp`, MIT); PairFree doesn't implement them.
