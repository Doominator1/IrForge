# IrForge

Android app (Kotlin + Jetpack Compose) for the Tiqiaa USB IR blaster (USB ID `10c4:8468`),
with the [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB) remote database built in.

Requires Android 7.0 (API 24) or newer.

Download the APK from [Releases](https://github.com/Doominator1/IrForge/releases/latest).

## Build

You need JDK 17 or 21, the Android SDK (platform 35).

```bash
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`.

### Release signing

Put your keystore at `irforge.jks` in the project root (key alias `irforge`) and set
`irforge.storePassword` (and `irforge.keyPassword` if different) in `~/.gradle/gradle.properties`.
Without these the release APK is unsigned.

## Remote database

`app/src/main/assets/irdb.bin` is generated from a Flipper-IRDB checkout:

```bash
python3 tools/build_db.py path/to/Flipper-IRDB app/src/main/assets/irdb.bin
```

## Credits

- Remote codes: [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB) and its contributors (CC0-1.0).
- USB protocol: `Tiqiaa.kt` is a Kotlin port of
  [tiqiaa-usb-ir-py](https://gitlab.com/normanr/tiqiaa-usb-ir-py) by Norman Rasmussen, which is based on
  work by [XenRE](https://gitlab.com/XenRE/tiqiaa-usb-ir). The upstream Python project does not state a
  license, so the MIT license here does not grant rights to their work.

## License

[MIT](LICENSE), except as noted in Credits.
