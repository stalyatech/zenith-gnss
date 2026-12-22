# Zenith

A field tool for the u-blox ZED-F9P GNSS receiver on Android tablets and phones (and HarmonyOS devices that run APKs). Plug the receiver into USB and get configuration, data-quality measurement, NTRIP corrections, raw logging and firmware updates in one app.

## Features
- **Status, Sky, Quality**: fix, accuracy, DOP, satellites and signals, C/N0, jamming and antenna state, position scatter, repeatability and a field report card.
- **RTK**: solution state, NTRIP v1 client with GGA and sourcetable, RTCM corrections received.
- **Config**: every CFG key (all 1352 documented ones by name) read and written by layer (RAM, BBR, Flash), profiles (monitor, RTK rover, survey-in base, PPK logging), signals, message rates per port, base station, key explorer, save/reset.
- **Files**: import and export u-center configuration files (u-center 1 dumps and "config changes" files for u-center 1 Gen 9 and u-center 2).
- **Firmware**: version check, configuration backup, and an **experimental** in-app update over the receiver's native USB port (HPG 1.50/1.51 on ZED-F9P L1/L2).
- **Streams**: UBX/NMEA/RTCM console, message traffic, `.ubx` recording to Downloads.
- **Diag**: USB and protocol counters, event log, raw bytes and a shareable report.
- A built-in simulated receiver (Demo) to try the app without hardware.

Runs on Android 7.0+ and on HarmonyOS versions that install APKs (HarmonyOS 2–4). HarmonyOS NEXT does not run APKs; `core/` is plain Kotlin to ease an ArkTS port.

## Firmware update (experimental)
The u-blox update protocol is not published. Zenith follows the sequence of u-blox's `ubxfwupdate` as reimplemented by [ubx-fwupdate](https://github.com/stevenlovegrove/ubx-fwupdate). You supply the firmware `.bin` (from u-blox) and `flash.xml` (shipped with u-center). Back up your configuration first. If an update fails, the receiver stays in its ROM and can be flashed again, from the app or from u-center. Use at your own risk.

## Build
Requires JDK 17+ and the Android SDK (platform 35).

    ./gradlew assembleRelease      # app/build/outputs/apk/release/app-release.apk
    ./gradlew testDebugUnitTest    # unit tests, firmware updater against a simulated ROM, screenshots (Roborazzi)

## Layout
- `core/` pure Kotlin, no Android dependencies: UBX/NMEA/RTCM3 parser, message decoders, CFG-VAL* codec, key catalogue, profiles, statistics, firmware updater. Usable as a reference for a HarmonyOS NEXT (ArkTS) port.
- `io/` USB CDC-ACM driver (plus CP210x/FTDI/CH34x bridges), NTRIP client, recorder, simulator.
- `Receiver.kt` link handling, command/ACK matching, session state. `Flasher.kt` runs the firmware update on the device.
- `ui/` Jetpack Compose screens.
- `tools/` generators for the key-name table and the launcher icon.

Signed APKs are in [releases/](releases/). To sign your own build, point `ZENITH_KEYSTORE_PROPS` at a properties file with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`; without it, release builds use the debug key.

## License
MIT, see [LICENSE](LICENSE). Third-party notices in [NOTICE.md](NOTICE.md).
