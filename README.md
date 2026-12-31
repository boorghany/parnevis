# Parnevis (پَرنویس)

Persian (fa-IR) voice typing for macOS, Windows and Android. Since 2.1.0 the Mac and Android apps recognize speech
**on the device**, with Telegram's open-source [tinyasr](https://github.com/dkaraush/tinyasr) (Apache-2.0); the
Windows app still uses Google's speech recognizer.

- **macOS** — menu-bar app: press ⌃⌥Space, speak, and the text is pasted into any app.
- **Windows** — notification-area app: press Ctrl+Alt+Space, speak, and the text is pasted into any app.
- **Android** — a full Persian keyboard with a mic key (from 2.1.0; based on HeliBoard), also on [Cafe Bazaar](https://cafebazaar.ir/app/ir.boorghany.persiandictation).

Mac and Android punctuate by themselves; say «خط بعد», «پاراگراف بعد» or «اینتر» for new lines and Enter. (Windows:
also «نقطه», «ویرگول», «علامت سوال» for punctuation.)

## Download

Get the latest builds from [Releases](../../releases). The Windows installer and the Mac app are not signed by a
known publisher; the release notes explain how to open them.

## How it works

**Mac and Android (2.1.0+):** tinyasr's Persian model (~40 MB, INT4, CPU only) runs inside the app; audio never
leaves the device. It commits a sentence at each pause. (The Android keyboard keeps the internet permission only for
the optional download of Google's gesture-typing library, which it asks about first.)

**Windows:** the app streams audio to the same Google endpoint that Chrome uses for the Web Speech API, with Chromium's public
API key. This endpoint is **unofficial and undocumented**: Google may change or block it at any time. Audio is sent
only while you are dictating. This project is not affiliated with or endorsed by Google.

## Building

- macOS (Swift package, macOS 13+, rustup for tinyasr): `./scripts/build-app.sh --install`
- Android (Gradle, JDK 17; first `android/offline/build-native.sh` with rustup + NDK): in `android/keyboard`,
  `./gradlew :app:assembleRelease -PbuildNumber=N`
- Windows (Kotlin/JVM, packaged in a Windows VM): `windows/build.sh`

`CLAUDE.md` holds detailed development notes (design, workarounds for Google bugs, testing).

## License

[MIT](LICENSE), except `android/keyboard/`: the Android keyboard is a fork of
[HeliBoard](https://github.com/Helium314/HeliBoard) and is GPL-3.0 (see `android/keyboard/LICENSE`). Its bundled Persian
dictionary comes from [Helium314/aosp-dictionaries](https://codeberg.org/Helium314/aosp-dictionaries) (CC BY 4.0).
