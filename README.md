# Parnevis (پَرنویس)

Persian (fa-IR) voice typing for macOS, Windows and Android. Since 2.1.0 (Windows: 2.1.5) the apps recognize speech
**on the device**, with Telegram's open-source [tinyasr](https://github.com/dkaraush/tinyasr) (Apache-2.0).

- **macOS** — menu-bar app: press ⌃⌥Space, speak, and the text is pasted into any app.
- **Windows** — notification-area app: press Ctrl+Alt+Space, speak, and the text is pasted into any app.
- **Android** — a full Persian keyboard with a mic key (from 2.1.0; based on HeliBoard), also on [Cafe Bazaar](https://cafebazaar.ir/app/ir.boorghany.persiandictation).

The apps punctuate by themselves; say «خط بعد», «پاراگراف بعد» or «اینتر» for new lines and Enter.

## Download

Get the latest builds from [Releases](../../releases). The Windows installer and the Mac app are not signed by a
known publisher; the release notes explain how to open them.

## How it works

tinyasr's Persian model (~40 MB, INT4, CPU only) runs inside the app; audio never leaves the device. It commits a
sentence at each pause. (The Android keyboard keeps the internet permission only for the optional download of Google's
gesture-typing library, which it asks about first.) On Windows, tinyasr runs in a small helper process
(`tinyasr-host.exe`) next to the app.

Windows 1.0.x and Mac/Android before 2.1.0 used Google's unofficial Web Speech endpoint instead (see `CLAUDE.md`).

## Building

- macOS (Swift package, macOS 13+, rustup for tinyasr): `./scripts/build-app.sh --install`
- Android (Gradle, JDK 17; first `android/offline/build-native.sh` with rustup + NDK): in `android/keyboard`,
  `./gradlew :app:assembleRelease -PbuildNumber=N`
- Windows (Kotlin/JVM; built on Linux: tinyasr with MinGW-w64, jpackage and Inno Setup under Wine): `windows/build.sh`

`CLAUDE.md` holds detailed development notes (design, workarounds for Google bugs, testing).

## License

[MIT](LICENSE), except `android/keyboard/`: the Android keyboard is a fork of
[HeliBoard](https://github.com/Helium314/HeliBoard) and is GPL-3.0 (see `android/keyboard/LICENSE`). Its bundled Persian
dictionary comes from [Helium314/aosp-dictionaries](https://codeberg.org/Helium314/aosp-dictionaries) (CC BY 4.0).
