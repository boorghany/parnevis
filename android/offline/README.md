# Parnevis Offline (پَرنویس آفلاین)

A fork of the Android voice keyboard that recognizes speech **on the phone**, with Telegram's open-source
[tinyasr](https://github.com/dkaraush/tinyasr) (Apache-2.0, INT4 Zipformer, Persian model `fa.tzf`, ~40 MB, CPU only)
instead of Google's streaming endpoint. The app has no internet permission.

- Separate app id `ir.boorghany.persiandictation.offline`, so it installs next to the online keyboard.
- `app/src/main/cpp/tinyasr_jni.c`: JNI bridge; `TinyAsr.kt` loads the model once on a thread pinned to the big cores;
  `TinyAsrRecognizer.kt` has the same interface the keyboard used for `ContinuousRecognizer`.
- tinyasr's end-of-turn head commits a sentence at a pause (→ final); open words come as partials (→ interim).
  Its own punctuation next to a spoken command («علامت سوال», «نقطه»…) is dropped.

Build (on Linux with rustup, the NDK and the SDK):

```bash
android/offline/build-native.sh        # tinyasr for arm64-v8a + x86_64, the JNI .so, the model into assets
cd android && ./gradlew :app:assembleRelease -PbuildNumber=N
```
