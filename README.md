# Max OS

A voice assistant that operates an Android phone, built on Gemini Live 1. The spec and progress are in [TODO.md](TODO.md).

## Build

Needs JDK 21 and Android SDK platform 37.2.

```sh
./gradlew :app:assembleDebug
./gradlew :app:ktlintCheck :app:detekt :app:lintDebug :app:testDebugUnitTest
```

## Run

1. Install `app/build/outputs/apk/debug/app-debug.apk`.
2. Enter a Gemini API key and grant the microphone and notification permissions.
3. Turn on Max OS under Accessibility so it can read and tap the screen.
4. Tap the orb and talk.

## Drive the tools without a model (debug builds)

```sh
adb shell am broadcast -n com.maxos.app/.debug.ToolReceiver --es tool open_app --es args "$(printf '{"name":"settings"}' | base64)"
adb logcat -s MaxTool
```

### More debug hooks
- `--es wake <dir>` runs every 16 kHz mono WAV in the app's `files/<dir>` through the wake word detector.
- `--es chat "Hi Max|How are you?"` holds a text conversation with the real model, using the saved key and memory (costs a little).
