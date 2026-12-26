# Hex for Android (personal fork)

This repository is a fork of Hex reduced to the Android app: a keyboard (`InputMethodService`) with on-device
and optional cloud dictation. The desktop, iOS, site and SDK trees were removed. The owner types and dictates
mostly in Spanish and English, with some Portuguese and French, on a Samsung Galaxy.

## Layout

- `app/` — the only Gradle module (`com.hex.droid`). Kotlin in `app/src/main/java/com/hex/droid/`:
  `keyboard/` (IME, key views, strip, clipboard), `typing/` (word models, tap and swipe decoders),
  `speech/` (recording, whisper.cpp, cloud transcription, language choice), `words/` (Hex words files),
  `feedback/`, `diagnostics/`. Native code in `app/src/main/cpp/`. Unit tests in `app/src/test/`.
- `shared/` — files the build reads that used to live elsewhere in the upstream repo: dictation sounds,
  Hex words test cases, the emoji index the emoji assets are generated from.
- `benchmark/` — speech and typing benchmarks, the typing-model builders and the quality gate
  (`benchmark/typing/README.md`); `benchmark/lingoboard/` holds the Lingoboard model evaluation.
- `docs/` — `samsung-keyboard.md` (how Samsung Keyboard behaves; the reference for "like Samsung"),
  `speech-models.md` (on-device speech model survey), `hex-words.md` (the `.hexwords` format).
- `README.md` — the behaviour of every feature, in detail. Keep it true when behaviour changes.

## Build and test

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home   # JDK 21; 17 fails two emoji tests
export ANDROID_HOME=$HOME/Library/Android/sdk
./gradlew :app:testDebugUnitTest      # all unit tests (JVM)
./gradlew :app:assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleDroid && adb install -r app/build/outputs/apk/droid/app-droid.apk
benchmark/typing/quality-gate.py all  # typing accuracy gate, after any change under typing/ or its assets
```

Install `droid` for daily use. It is non-debuggable, with R8, resource shrinking and Diagnostics.
It updates `debug` in place using the same app ID and local debug keystore. Keep that key.

## Rules

- Typing changes are measured, not eyeballed: run the quality gate and keep the single-language results
  unchanged unless the change is meant to move them.
- Pure logic stays separate from Android classes so it is testable on the JVM; add tests with every change.
- Every user-visible string goes in `res/values/strings.xml` and the four full translations
  (`values-de`, `values-ru`, `values-tr`, `values-zh-rCN`).
- Privacy: the keyboard never types in or keeps anything from password fields; clipboard history skips
  clips marked sensitive; nothing typed or said is logged; cloud transcription is off unless the owner
  turns it on with their own API key, and the key is stored encrypted and never logged.
- Typing-model assets are pinned in `app/src/main/assets/typing/SHA256SUMS` and checked by the build.
- Every native library in the APK must pass `app/src/main/cpp/check-imports.cmake`.
- Say plainly when something was not tried on a phone.
