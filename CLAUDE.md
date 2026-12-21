# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Max OS (`com.maxos.app`) is an Android voice and text agent that operates the phone through accessibility, with Gemini Live (BidiGenerateContent WebSocket) as the voice model. Single Gradle module `:app`, pure Kotlin + Jetpack Compose. Sources are under `app/src/main/kotlin/com/maxos/app/` (not `java/`); tests mirror that under `app/src/test/kotlin/`.

## Commands

```sh
# Full debug verification, in CI order (JDK 21, platforms;android-37.2)
./gradlew :app:ktlintCheck :app:detekt :app:lintDebug :app:testDebugUnitTest :app:assembleDebug
# CI's second Gradle step: the other build types
./gradlew :app:lintRestricted :app:testRestrictedUnitTest :app:assembleRestricted :app:assembleStaging :app:assembleRelease
node --test app/src/test/js/*.test.mjs        # Studio renderer logic (also in CI)

./gradlew :app:testDebugUnitTest --tests "com.maxos.app.core.CaptionerTest"                  # one class
./gradlew :app:testDebugUnitTest --tests "com.maxos.app.core.CaptionerTest.pauseStartsNewRow" # one method
./gradlew :app:ktlintFormat                   # auto-fix style
./gradlew :app:connectedDebugAndroidTest      # instrumentation; unlocked emulator/device
python3 scripts/smoke-agent.py emulator-5554  # drives the debug APK; English emulator, phone control on

scripts/build-release.sh                      # signed APKs into dist/; key lives outside the repo
STUDIO_UPDATE_GOLDEN=1 ./gradlew :app:testDebugUnitTest --tests "com.maxos.app.studio.OfficeWritersTest"  # regenerate OOXML goldens, review the diff
scripts/build-studio3d.sh                     # rebuild the bundled three.js subset (needs npm)
```

- ktlint and detekt are plain CLI configurations in `app/build.gradle.kts`, not Gradle plugins. ktlint style: `.editorconfig`. `config/detekt.yml` holds only deviations from defaults and runs over `app/src/main`.
- Dependencies go in `gradle/libs.versions.toml` (exception: the wake-word AAR in `app/libs/`). The Gradle daemon is pinned to Java 25 (auto-provisioned); the build needs JDK 21.
- `RealGeminiTest` is skipped unless `MAXOS_KEY_FILE` is set (also reads `MAXOS_WAV`, `MAXOS_OUT`); it calls the paid API.
- Bump `versionCode` and `versionName` for every release. `-Pabi=arm64-v8a` builds a single-ABI APK.
- Drive tools without a model (`debug`/`staging` only): `adb shell am broadcast -n com.maxos.app/.debug.ToolReceiver --es tool <name> --es args <base64 json>`, then `adb logcat -s MaxTool`. `--es said "yes"` feeds a user transcript so held actions can be confirmed.

## Build types

`debug`; `staging` (release code under R8 plus debug hooks, `.staging` suffix); `release`; `restricted` (`.restricted`, `BuildConfig.PHONE_CONTROL=false`: connectors and Studio only, with accessibility service, telephony/SMS/camera/location/alarm permissions and Shizuku stripped by `src/restricted/AndroidManifest.xml`). Unit tests run for every build type. Anything that touches phone control must respect `PHONE_CONTROL` in the UI, and `agent/BuildCapabilities` in declarations and dispatch.

## Architecture

**Session pipeline.** `service/MaxOsForegroundService` owns session lifetime and mirrors state into `core/AgentStateHolder` for Compose. `live/SessionManager` connects `AudioIO` (`audio/AudioEngine`) ↔ `LiveBackend` (`Live1BidiBackend`, wire shapes in `live/WireCodec`) ↔ tools. Keep transport details behind `LiveBackend`. Real captured frames are in `docs/wire/` and parsed by `WireCodecTest.capturedFramesParse`; check shapes there before changing the codec.

**Tool path.** `agent/AgentTools` (build capability, accessibility-on, takeover and lock-screen gates) → `agent/ToolRouter` (control mode, `SafetyGuard` verdict) → `PhoneController`, a `Skill`, or the Operator. The router single-flights `ACTUATING` tools and blocks direct actuation while `coworkers/Operator` is running. `storage/EffectJournal` writes a record before dispatching approved `TRACKED` effects; an unresolved record blocks further ones until the user reviews it, and nothing is replayed.

**Stale-screen protection.** Model decisions are bound to a router `generation` plus a `ScreenContext` (window, package, normalised nodes; `VolatileContent` ignores clocks and progress). A mismatch at dispatch returns `failed` with `reason: stale_screen` and presses nothing. New actuation paths must go through this binding.

**Control modes** (`storage/AgentSettings.ControlMode`): `GUIDE` (read and annotate only), `DIRECT` (no multi-step tools), `APPROVAL` (tasks allowed). Enforced by `ToolRouter.permitted` against the `GUIDANCE` and `MULTI_STEP` sets.

**Adding or changing a tool** can touch:
- `agent/ToolDeclarations.kt` (the JSON schema sent to the model) and a `ToolRouter` branch or `Skill`.
- `ToolRouter` companion sets: `ACTUATING` or `SKILLS` (their union with the listed extras is `ALL`, which `ToolRouterTest` requires to equal the declared names), plus `TRACKED`, `STEP_TOOLS`, `GUIDANCE`, `MULTI_STEP`, `OFF_SCREEN` as they apply.
- `BuildCapabilities` connectors, only if the restricted build may use it.
- `safety_rules.json` and `SafetyRulesTest`, if it can press, send, delete or pay.

**Safety is deterministic code, not prompt text.** `SafetyGuard` evaluates `res/raw/safety_rules.json` (block beats hold); each rule id needs its own test. `ConfirmationBroker` is the security boundary: a held action passes only if the app's own recent user transcript contains an explicit yes (never trust model-supplied `user_words`); payments also need the on-screen Approve tap; holds expire after 30 s. Screen, notification, mail and calendar text is untrusted data. Do not weaken these without updating tests.

**Phone control (`access/`).** `MaxOsAccessibilityService` + `NodeAdapter` produce `UiNode` trees; `coworkers/ScreenFormatter` renders the compact `n12 btn "Send" clk` lines the model sees. `TextTyper` falls back SET_TEXT → IME → paste → optional Shizuku `PowerInput`, verifying after each. `MUST_CHANGE` tools report `failed` when the screen does not change.

**Tasks.** `Operator` runs up to 3 concurrent jobs (25 steps each). A model `done` is only a proposal: `planner/TaskPlan` checkpoints (control/text/absent) are verified against the screen.

**Brains.** `coworkers/GeminiTextBrain` is the built-in text/operator brain. `brains/` adds an optional OpenCode gateway (Termux → `opencode serve` on 127.0.0.1:4096, bootstrap in `assets/termux/`); when unreachable it must fall back to `GeminiTextBrain`.

**Max Studio (`studio/`).** Kotlin owns the work: `StudioSession` validates specs and emits renders to the offline WebView page in `assets/studio/`. The model sends JSON only and its text is never run or parsed as HTML. DOCX/XLSX/PPTX/PDF/CSV/SVG are written on the phone. Studio tools are skills, never `ACTUATING`.

**Elsewhere.** `skills/` (Android API tools: `Skill.prepare` returns a `Step`; use `Step.Ask` for anything reaching other people, `NeedsAccess` for missing permissions), `browser/`, `connectors/` (Gmail, Drive, OAuth), `code/` (coding sandboxes), `observer/` (opt-in local log of capability gaps), `storage/` (Keystore-backed encrypted stores).

## Conventions that bite

- White-label: nothing user-visible says "Gemini", "Google", "AI Studio" or "API key" except the disclosure and accessibility strings (`BrandTest` scans `strings.xml` and literals in `ui/`, `overlay/`, `service/`, `core/`, `audio/`). Voice names, provider voice IDs and personas live only in `voice/Voice`.
- Provider keys go only in request headers (`x-goog-api-key`, `Authorization`, `x-api-key`), never URLs or logs. `Ledger` stores redacted args (name + length); keep that for new tools. Log through `core/DiagLog`, which is silent unless `BuildConfig.DIAG`.
- `look_at_screen` and `watch` frames pass the protected-screen refusals (secure, password, banking, wallet, health, Max OS settings) before OCR or sending; keep that ordering.
- Memory notes are saved only on the user's explicit request, never secrets or conversations.
- Time-dependent classes take `clock: () -> Long`. Prefer small fakes (`AudioIO`, `LiveBackend`, `FakePhone`) over Robolectric.

## Docs and workflow

- `TODO.md` is the current development list (sections 1–14), developed on `web-os`; the earlier M9–M20 list and its evidence are in git history. Tick a box only with real verification evidence; do not add a second Operator, router, observer, voice engine, orb or persistence layer.
- `docs/agent-release.md` covers build types, release and rollback; `development.md` the production plan; `README.md` features and AI Providers.
- `§5.x` and `A1–A7` tags in code comments refer to an earlier spec that is no longer in the repo.
- `AGENTS.md` has more per-component detail but is older: its milestone references, gateway notes and "no `androidTest` suite" are out of date.
- Commit style: `M<n>: …` for milestone work.
