# Max OS release and evaluation guide

Max OS is a voice- and text-operated Android agent (package `com.maxos.app`) driven by an
accessibility service. It is built with Kotlin, Jetpack Compose and a single Gradle module (`:app`).
The `web-os` branch carries the production-hardening milestones tracked in [TODO.md](../TODO.md).

## Build types

| Build type | Application ID | Code | Phone control | ADB debug hooks | Signing |
|---|---|---|---|---|---|
| `debug` | `com.maxos.app` | Debug | Yes (`PHONE_CONTROL=true`, `DIAG=true`) | Yes (`ToolReceiver`) | Debug key |
| `staging` | `com.maxos.app.staging` | Release code (R8 minified) | Yes | Yes (`ToolReceiver`) | Debug key |
| `restricted` | `com.maxos.app.restricted` | Release code (R8 minified) | No (`PHONE_CONTROL=false`, `DIAG=false`) | No | Release key if supplied, otherwise unsigned |
| `release` | `com.maxos.app` | Release code (R8 minified) | Yes | No | Release key if supplied, otherwise unsigned |

The `restricted` build is a connector-only evaluation build. Its manifest removes the
accessibility service, debug receiver, Power input provider, reminder receiver and the
telephony, SMS, camera, location, exact-alarm, boot-completed and Shizuku permissions.
`BuildCapabilities` also filters the Gemini tool declarations and dispatch to the connector
allowlist, so restricted builds cannot reach phone control or indirect automation tools even if
the UI sends an unknown tool name.

`release` and `staging` enable R8 with `app/proguard-rules.pro` and produce mapping files under
`app/build/outputs/mapping/<variant>/mapping.txt`.

## Verification commands

Run from the repository root with JDK 21 and Android SDK platform `android-37.2` installed.
Locally the Gradle daemon uses the pinned Java 25 toolchain.

```sh
# Full debug verification, in CI order
./gradlew :app:ktlintCheck :app:detekt :app:lintDebug :app:testDebugUnitTest :app:assembleDebug

# Other build variants and restricted unit tests
./gradlew :app:lintRestricted :app:testRestrictedUnitTest :app:assembleRestricted
./gradlew :app:testStagingUnitTest :app:assembleStaging :app:assembleRelease

# Studio renderer tests (Node 22)
node --test app/src/test/js/*.test.mjs

# Unit tests for one build type
./gradlew :app:testDebugUnitTest --tests "com.maxos.app.coworkers.OperatorTest"

# Instrumentation tests on a connected emulator or device
./gradlew :app:connectedDebugAndroidTest
```

`.github/workflows/ci.yml` runs the same checks on Ubuntu, plus an API 35 emulator job for
instrumentation tests. Artifacts upload only after the required checks pass; CI does not publish
a release automatically.

## Onboarding and permissions

1. First launch shows the disclosure screen, then the voice picker, then setup.
2. The user enters a Gemini API key (service key) or configures the optional OpenCode gateway.
   The key is stored through Android Keystore-backed `EncryptedSharedPreferences`
   (`SecureApiKeyStore`) and sent only in the `x-goog-api-key` header.
3. Microphone and notification permissions are requested when voice is first used. Optional
   permissions are requested only when the matching skill is used.
4. Phone control requires enabling the **Max OS** accessibility service in Android Settings.
   Until it is enabled, actuating tools are refused with a plain explanation.
5. Optional Power input (Shizuku) is off by default and can be enabled from Settings › Phone
   control. Notifications access and calendar/contacts permissions are optional connectors.

## Model-provider configuration

- **Gemini Live** (`Live1BidiBackend`) carries realtime voice over the BidiGenerateContent
  WebSocket. **GeminiTextBrain** is the built-in fallback for typed turns and planning.
- **OpenCode gateway** (optional): install Termux, run `opencode serve --hostname 127.0.0.1
  --port 4096`, and let Max start it through the bootstrap script. Provider keys stay with
  OpenCode; role routing (`BrainRole`) selects models for chat, planning and coding.
- No API key is ever written to logs or exported reports. Observer and ledger records redact
  arguments to names and lengths.

## Execution modes

Settings exposes three control modes. Switching modes stops current work and cancels pending
approvals:

- **Show me** — guidance only; MAX highlights controls without tapping.
- **Do this** — individual tools with safety checks.
- **Work on this** — bounded multi-step tasks run by the Operator (up to 25 steps within five
  minutes, up to three concurrent tasks; screen actions are serialized).

Destructive, payment, send and account actions are held by `ConfirmationBroker` and
`res/raw/safety_rules.json`. Holds expire after 30 seconds. Spoken confirmation only counts from
the user's own recent transcript; payment approvals additionally require the on-screen Approve
tap.

## Orb and captions

- The floating orb is an accessibility overlay. Tap it to start a voice session or interrupt
  MAX; hold it to open the private steering editor. Drag it to reposition within the screen
  bounds.
- The orb steps aside for gestures and hides its activity chip during screen snapshots so it
  does not become a target or appear in captured content.
- Live captions are optional and toggled from the orb bar (on by default; the toggle is kept
  across configuration changes). Captions show streamed user and MAX transcript fragments and
  split into short rows on pauses or word limits. The toggle is saved, and captions clear
  themselves 8 seconds after MAX goes quiet (typed conversations keep their text).
- The orb snaps to the nearer side, remembers where it was left and shows its state: listening,
  thinking, speaking, acting, paused, disconnected or error.

## Observer diagnostics

The Capability Observer lives under Settings › Developer and is locked by default.

- Unlock uses a short-lived code gate (UI gate only, not strong authentication), PBKDF2-SHA256
  storage, attempt limiting and automatic relocking after 15 minutes or app restart. Where the
  phone has a screen lock, it is asked for after the code.
- While unlocked it can show recorded capability gaps, failed tool calls, slow paths and
  suggested TODOs, plus a redacted activity log and failed operations since the app started.
  The observer runs asynchronously and never delays or changes the agent.
- History is stored locally in SQLite (`CapabilityDb`) with redacted evidence, timestamps and
  task IDs. Retention is configurable (7/30/90 days or keep all, default 30 days) and pruning
  runs on open.
- Reports can be exported as text, as JSON ("Download JSON" writes to the Downloads folder) or
  copied to the clipboard. Clearing history is explicit.

## Device compatibility and limitations

- Supported range: minSdk 26, targetSdk 35, compileSdk 37. Built for `arm64-v8a`,
  `armeabi-v7a` and `x86_64` by default; `-Pabi=arm64-v8a` builds a smaller APK.
- Verified locally on a Pixel 8 AVD running Android 17 (API 37.2, `google_apis_playstore`,
  arm64) with 6 instrumentation tests and the full JVM test suite. The signed release APK
  also installs, launches to onboarding and runs with no `MaxDiag`/`MaxTool` output; text
  scaling at 1.3 and landscape rotation reflow correctly.
- CI is configured to run instrumentation on an API 35 `google_apis` x86_64 emulator.
- Physical-device testing (Pixel, Samsung, another OEM, lower-memory devices across API
  levels), sustained 15/30/60-minute voice and phone-use sessions, and real-speech latency
  measurements have **not** been completed in this environment. They remain open in TODO.md
  until run on hardware.
- Signed release APK/AAB artifacts are not produced without the operator's keystore; CI
  verifies unsigned release output and R8 mapping generation.

## Release procedure

1. Run the full debug verification line, the restricted/staging/release build checks and the
   JavaScript tests. Run `connectedDebugAndroidTest` on at least one emulator.
2. Update `versionName` and bump `versionCode` in `app/build.gradle.kts`.
3. Build signed APKs with `scripts/build-release.sh` (macOS login keychain) or set
   `MAXOS_KEYSTORE` and `MAXOS_KEYSTORE_PASSWORD` for another machine. The script writes
   `dist/MaxOS-<version>-arm64.apk` and `dist/MaxOS-<version>.apk`.
4. Build the restricted evaluation APK with `./gradlew :app:assembleRestricted` (or supply the
   release key variables to sign it). The unsigned output is
   `app/build/outputs/apk/restricted/app-restricted-unsigned.apk`.
5. Record checksums (`shasum -a 256 dist/*.apk`), keep the R8 mapping files from
   `app/build/outputs/mapping/`, and attach the test/lint reports.
6. Verify the signed APK installs over the previous version (`adb install -r`) on a test device
   and that onboarding, permissions and a basic voice/text turn work.
7. Keep the previous signed release artifacts and mapping files for rollback.

## Rollback procedure

- Install the previous signed APK over the current build (`adb install -r`). Release builds use
  the same signing key, so data-compatible downgrades are possible when the encrypted storage
  schema has not changed.
- If a release is bad, halt rollout, publish the previous stable APK, and record the incident.
  For interrupted or uncertain tool effects, open Settings and review the effect journal
  warning; clearing the warning never repeats the action.
- Never rotate or delete the release keystore without backing it up first; every update must be
  signed with the same key.

## Troubleshooting

| Symptom | Likely cause | Fix |
|---|---|---|
| "Phone control is off…" | Accessibility service not enabled or disabled by system | Settings › Accessibility › Max OS, turn the switch on |
| Tools refuse with `private-app` | Banking, wallet, health or password screen | Switch to a normal screen; these screens are intentionally never read |
| Action held for confirmation | Safety rule requires approval | Confirm in the on-screen prompt or say an explicit yes; payments also need Approve tap |
| "Interrupted action" warning | App or process died after dispatch | Check the destination app, then clear the warning; clearing never replays the action |
| Restricted build has no phone tools | Evaluation build has `PHONE_CONTROL=false` | Use `staging` or `release` for phone control |
| Release APK is unsigned | `MAXOS_KEYSTORE` not set | Run `scripts/build-release.sh` on the signing machine or set both key variables |
| OpenCode gateway unreachable | Termux/`opencode serve` not running | Start it in Termux; Max falls back to the built-in text brain |
| Phone control turned itself off | Android force-stopped Max OS (e.g. `adb shell am force-stop` or a crash loop), which disables the accessibility service | Re-enable Max OS under Settings › Accessibility, then reopen Max |
| Instrumented tests fail on a locked emulator | Credential storage unavailable before first unlock | Unlock the emulator or create a fresh AVD without a screen lock |
