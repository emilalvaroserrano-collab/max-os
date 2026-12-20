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
2. Read the privacy note, pick a voice, and enter a Gemini API key (called the service key in the app).
3. Send a typed request, or tap the orb and grant microphone access for voice. Notifications add a Stop shortcut.
4. For cross-app control, enable Max OS under Android Accessibility.

## Work with Max across apps

- **Type or talk.** Try “Open Settings and show me where Apps is.” Text sessions use the same Live connection and display transcripts without starting the microphone or speaker. Use Start voice or Text only to switch in place. Connected sessions can use quota even during silence.
- **Steer.** Hold the floating orb to open a private editor above another app. Send a correction to replace the current work. Close leaves Max paused. Resume asks Max to reassess the current screen. A typed message never counts as spoken payment approval.
- **Take over.** Tap Take over or touch the other app while Max is working. Outside touch detection is best effort and suspended during dispatched gestures and confirmation prompts. Takeover cancels work and approvals, stops sharing and suspends audio forwarding. It cannot undo actions already sent to Android. Tap the orb or Stop to end the session.
- **Share.** During a session on Android 11+, choose Share screen and confirm, then switch apps. The red dot marks sharing. Changed screenshots and OCR are sent about every two seconds for at most five minutes. Private screens are skipped. End share stops the feed. Camera is separate.
- **Guide.** With Action trail enabled, ask Max to point out a visible control. A temporary outline and short hint appear without tapping. Under Settings → Working together, adjust the pause before actions or save custom instructions for future unlocked sessions.
- **Continue a voice conversation.** Unlocked voice sessions keep recent turns, a short summary, paused task descriptions and a resumption handle encrypted on this phone. Text-started sessions skip this store. Clear conversation ends the associated voice session and deletes its local history. Auto-clear is checked when starting an unlocked voice session. Approvals never carry over.

Max can also draw continuous strokes (`draw_path`) in canvas apps, read on-screen text with on-device OCR (snapshots and screen share), and run up to three background tasks in parallel.

Optional: under Settings › Phone control, **Power input** lets Max tap, swipe, drag and type
through Shizuku (a helper you install and start yourself) in apps that ignore accessibility
actions. It is off by default and never used on banking/wallet/health screens or Max's own screen.

## Drive the tools without a model (debug builds)

```sh
adb shell am broadcast -n com.maxos.app/.debug.ToolReceiver --es tool open_app --es args "$(printf '{"name":"settings"}' | base64)"
adb shell am broadcast -n com.maxos.app/.debug.ToolReceiver --es tool do_steps --es args "$(printf '{"steps":[{"tool":"open_app","args":{"name":"Settings"}},{"tool":"wait_for","args":{"text":"Settings"}}]}' | base64 | tr -d '\n')"
adb shell am broadcast -n com.maxos.app/.debug.ToolReceiver --es tool whats_happening --es args e30=
adb logcat -s MaxTool
```

### More debug hooks
- `--es wake <dir>` runs every 16 kHz mono WAV in the app's `files/<dir>` through the wake word detector.
- `--es chat "Hi Max|How are you?"` holds a text conversation with the real model, using the saved key and notes (costs a little).
- `--es plan DEEP` (or `QUICK`, `BALANCED`) times one planning step at that thinking style.
- `--es clip "Leda|kiara|Hi!"` has a voice say a line into the app's external `files/kiara.pcm` (24 kHz mono), for the samples in `res/raw`.
- `--es said "yes"` before a tool call feeds the user transcript, so a held action can be confirmed without a model.
- Debug and staging builds also have a **LOW thinking** switch (Settings › Diagnostics) that tries the live model with `thinkingLevel: LOW` instead of the usual minimal; that getter is always off in release builds.

Real BidiGenerateContent frames from a model exchange live in [docs/wire/](docs/wire/README.md); the full-control test runs are recorded in [docs/diag.md](docs/diag.md).

## Release builds

`scripts/build-release.sh` writes signed APKs to `dist/`. The signing key is `~/MaxOS-signing/maxos-release.jks` and its password is the `maxos-release-keystore` item in the macOS login keychain; neither belongs in the repo. Every update must be signed with the same key, so keep a backup of both. Set `MAXOS_KEYSTORE` and `MAXOS_KEYSTORE_PASSWORD` to build elsewhere.

To test what R8 did to the code, install `./gradlew :app:assembleStaging`: the release code plus the debug `ToolReceiver`, as a separate app (`com.maxos.app.staging`).
