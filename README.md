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
2. Read the privacy note, pick a voice, then enter a Gemini API key (the app calls it the service key) and grant the microphone and notification permissions.
3. Turn on Max OS under Accessibility so it can read and tap the screen.
4. Tap the orb and talk.

## Drive the tools without a model (debug builds)

```sh
adb shell am broadcast -n com.maxos.app/.debug.ToolReceiver --es tool open_app --es args "$(printf '{"name":"settings"}' | base64)"
adb logcat -s MaxTool
```

### More debug hooks
- `--es wake <dir>` runs every 16 kHz mono WAV in the app's `files/<dir>` through the wake word detector.
- `--es chat "Hi Max|How are you?"` holds a text conversation with the real model, using the saved key and notes (costs a little).
- `--es plan DEEP` (or `QUICK`, `BALANCED`) times one planning step at that thinking style.
- `--es clip "Leda|kiara|Hi!"` has a voice say a line into the app's external `files/kiara.pcm` (24 kHz mono), for the samples in `res/raw`.

## Release builds

`scripts/build-release.sh` writes signed APKs to `dist/`. The signing key is `~/MaxOS-signing/maxos-release.jks` and its password is the `maxos-release-keystore` item in the macOS login keychain; neither belongs in the repo. Every update must be signed with the same key, so keep a backup of both. Set `MAXOS_KEYSTORE` and `MAXOS_KEYSTORE_PASSWORD` to build elsewhere.

To test what R8 did to the code, install `./gradlew :app:assembleStaging`: the release code plus the debug `ToolReceiver`, as a separate app (`com.maxos.app.staging`).
