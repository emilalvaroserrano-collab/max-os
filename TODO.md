# MAX-OS ANDROID — FINAL DEVELOPMENT TODO

Branch: web-os
Platform: Native Android
Delivery: Signed APK + AAB
Termux: DEPRECATED

## 1. Engineering Rules

- [x] Inspect existing code before modifying.
- [x] Reuse existing implementations and dependencies. (providers extend the OperatorBrain/LiveBackend seams)
- [x] Avoid duplicate engines, agents, and services.
- [ ] Preserve working functionality.
- [x] Fix root causes.
- [ ] Test and verify every implementation.
- [x] Commit each completed milestone.
- [x] Update TODO.md with verification evidence.

## 2. Remove Termux Dependencies

- [x] Deprecate Termux installation completely. (brains/, Termux runners, RUN_COMMAND permission and bootstrap removed)
- [x] Remove Termux onboarding and configuration. (Brains screen removed)
- [x] Remove mandatory terminal commands.
- [x] Remove mandatory Python and Node.js dependencies. (non-web code projects are saved, not run)
- [x] Remove mandatory localhost server dependencies. (OpenCode gateway removed)
- [ ] Replace shell integrations with native Android services. (coding uses the native model router; nothing replaces running Python/Node/shell)
- [ ] Verify standalone APK installation and operation.

## 3. Multi-Model Providers

- [x] Extend existing provider architecture. (providers/ behind OperatorBrain and LiveBackend)
- [x] Implement unified provider and model registry. (Providers, ProviderSettings; WireTest)
- [x] Support Google Gemini and Gemini Live. (existing Live1BidiBackend and GeminiTextBrain, now selectable)
- [ ] Support OpenAI and Realtime API. (implemented and protocol-tested; not run against the live service)
- [ ] Support Anthropic Claude. (implemented, version 2026-10-21; not run against the live service)
- [ ] Support OpenRouter. (implemented; not run against the live service)
- [ ] Support Groq. (implemented; not run against the live service)
- [ ] Support DeepSeek. (implemented; not run against the live service)
- [ ] Support xAI Grok. (implemented; not run against the live service)
- [ ] Support Mistral. (implemented; not run against the live service)
- [ ] Support Qwen. (implemented (international endpoint; workspace address can be pasted); not run against the live service)
- [ ] Support Kimi. (implemented; not run against the live service)
- [ ] Support GLM. (implemented; not run against the live service)
- [ ] Support MiniMax. (implemented; not run against the live service)
- [ ] Support MOSS. (no public hosted API found; usable through its OpenAI-compatible address)
- [ ] Support private MAX-LIVE-1. (implemented as a private OpenAI/Realtime-compatible address; not tested)
- [ ] Support custom OpenAI-compatible endpoints. (implemented; not tested against a server)
- [ ] Support remote Ollama, LM Studio, MLX and vLLM. (implemented, plain HTTP on private networks only; not tested against a server)
- [x] Implement dynamic model discovery. (ModelRouter.discover; ModelRouterTest)
- [x] Implement model capability detection. (vision/tools/context/price from model lists; WireTest)
- [x] Implement automatic provider fallback. (ModelRouterTest.aFailedModelFallsBackAndRests)
- [x] Implement free-only and private-only modes. (ModelRouterTest; also gates image maker and voice)
- [x] Implement secure API-key storage. (Keystore-sealed prefs; header-only; no redirects)
- [x] Implement connection testing. (Save and test runs discovery; ModelRouterTest)
- [x] Implement usage and cost monitoring. (per-model usage, counts toward spending cap; ModelRouterTest)

## 4. Dedicated Model Roles

- [ ] Conversation model. (typed conversation uses the live voice connection, so it follows the voice choice)
- [ ] Live voice model. (Gemini Live or Realtime provider and model chosen in AI Providers; Realtime not tested live)
- [x] Reasoning model. (used when thinking is Deep; ModelRouterTest)
- [x] Phone-use operator model. (ModelRouterTest)
- [x] Vision model. (used for screenshot steps; blind models skip them; ModelRouterTest)
- [ ] Speech-to-Text model. (not separate: the live voice model transcribes)
- [ ] Text-to-Speech model. (not separate: the live voice model speaks)
- [x] Observer model. (AgentTools observerBrain)
- [x] Fallback model. (ModelRouterTest)
- [x] Support independent provider selection per role. (ModelRouterTest.rolesPickTheirOwnModelAndBlindModelsSkipScreenshots)

## 5. Phone-Use Engine

- [ ] Finalize native Android phone control.
- [ ] Verify tap, swipe, scroll, drag and long press.
- [ ] Verify typing, keyboard and clipboard operations.
- [ ] Verify application launching and switching.
- [ ] Verify browser and WebView interaction.
- [ ] Verify Android settings navigation.
- [ ] Optimize action execution latency.
- [x] Prevent stale actions and infinite loops. (JVM: stale_screen and repeated_no_effect guards)
- [x] Verify actual results after execution. (JVM: no-change check, verified checkpoints)

## 6. Screen Intelligence

- [ ] Implement continuous screen awareness.
- [ ] Optimize accessibility-tree analysis.
- [ ] Integrate screenshot and vision analysis.
- [ ] Implement OCR fallback.
- [ ] Detect dialogs, keyboards and overlays.
- [ ] Detect meaningful screen changes.
- [ ] Optimize visual target identification.
- [ ] Reduce redundant screenshot and model requests.

## 7. Autonomous Operator

- [ ] Finalize objective-driven task planning.
- [ ] Implement automatic tool selection.
- [ ] Support multi-step and multi-app workflows.
- [ ] Implement intelligent recovery and replanning.
- [x] Implement task checkpoints and resumption. (JVM: OperatorTest restart and checkpoints)
- [x] Support spoken corrections and interruptions. (JVM: barge-in and correction tests)
- [x] Preserve Guide, Direct and Approval modes. (JVM: ToolRouterTest, OperatorTest)
- [ ] Verify actual task completion.
- [x] Prevent duplicate external actions. (JVM: EffectJournalTest, replayed tool calls refused)
- [x] Never fabricate successful results. (JVM: unverified goals fail; unrun code reported as not run)

## 8. Real-Time Voice

- [ ] Finalize bidirectional audio streaming.
- [ ] Optimize live conversation latency.
- [ ] Implement echo and noise cancellation.
- [ ] Support simultaneous conversation and execution.
- [ ] Support natural interruption and barge-in.
- [x] Support configurable voices. (5 voices, each mapped for Gemini and Realtime)
- [ ] Support English, Filipino and Taglish.
- [x] Implement automatic session reconnection. (Gemini: Live1BidiBackendTest (Gradle run 2026-12-21); Realtime reconnect untested)
- [ ] Preserve conversation during provider switching.

## 9. Premium UI/UX

- [ ] Refine existing MAX visual identity.
- [ ] Simplify onboarding.
- [ ] Add AI Providers settings. (implemented; needs device check)
- [ ] Add searchable model selection. (implemented; needs device check)
- [ ] Add API-key and custom endpoint configuration. (implemented; needs device check)
- [ ] Add voice selection and preview.
- [ ] Finalize compact floating orb.
- [ ] Implement draggable orb and edge snapping. (implemented, JVM-tested placement; needs device check)
- [ ] Implement state-driven orb animations. (implemented, JVM-tested mood mapping; needs device check)
- [ ] Implement optional real-time captions. (toggle saved, auto-dismiss JVM-tested; needs device check)
- [ ] Support dark and light themes. (follows the system theme; needs device check)
- [ ] Support Android phones and tablets. (content width capped at 640 dp; needs device check)
- [ ] Keep active mode limited to orb and optional captions.

## 10. Observer Agent

- [x] Extend existing observer implementation.
- [x] Monitor conversation and activity logs. (JVM: DetectionTest, ActivityLogTest)
- [x] Identify unsupported user requests. (JVM: DetectionTest)
- [x] Identify failed operations and capability gaps. (JVM: DetectionTest)
- [x] Identify model and provider failures. (JVM: DetectionTest.modelAndProviderFailuresAreRecordedAsSuch)
- [x] Generate actionable development TODOs. (recommended solution per record)
- [x] Store findings in the existing database. (SQLite CapabilityLedger)
- [x] Implement deduplication and severity classification. (JVM: CapabilityLedgerTest)
- [x] Implement TXT and JSON export. (JVM: CapabilityLedgerTest)
- [x] Implement copy-to-clipboard.
- [x] Keep diagnostics locked by default.
- [x] Retain developer access code 120221.
- [x] Protect sensitive diagnostic information. (JVM: redactor tests; ledger keeps argument sizes only)

## 11. Memory and Recovery

- [x] Finalize persistent conversation memory. (JVM: ConversationStoreTest)
- [x] Preserve user preferences. (JVM: MemoryStoreTest)
- [x] Implement reusable workflow skills. (JVM: routines in SkillsTest)
- [x] Preserve verified application navigation patterns. (JVM: AppMapStoreTest)
- [x] Finalize durable effect journal. (JVM: EffectJournalTest)
- [ ] Implement crash recovery.
- [ ] Resume from verified checkpoints.
- [ ] Preserve context across model providers. (the saved recap is sent to whichever voice backend starts; not tested)
- [x] Prevent duplicate execution after recovery. (JVM: unresolved records block new effects)

## 12. Stability and Performance

- [ ] Finalize Android foreground service lifecycle.
- [ ] Prevent duplicate services and model sessions.
- [ ] Eliminate memory and resource leaks.
- [ ] Optimize CPU, GPU, battery and network usage.
- [ ] Optimize audio and screenshot processing.
- [ ] Optimize model requests and token consumption.
- [ ] Handle connectivity and permission changes.
- [ ] Benchmark P50, P95 and P99 latency.

Performance targets:

- [ ] Screen processing below 100 ms P95.
- [ ] Local tool dispatch below 100 ms P95.
- [ ] Interruption handling below 250 ms P95.
- [ ] Simple action cycle below 1 second.
- [ ] First conversational audio below 1 second.
- [ ] Zero ANR events and unbounded loops.

## 13. Testing and QA

- [ ] Run all Kotlin and JavaScript tests. (JS 9/9; Kotlin 465/508, the other 43 need local sockets the sandbox blocks)
- [x] Expand unit and instrumentation tests. (unit: providers, Realtime, vault, observer)
- [ ] Test every implemented model provider.
- [ ] Test provider switching and fallback.
- [ ] Test real-world phone-use workflows.
- [ ] Test voice and phone control simultaneously.
- [ ] Test clean installation without Termux.
- [ ] Test Pixel, Samsung and additional OEM devices.
- [ ] Test sustained 60-minute sessions.
- [ ] Achieve 95% verified core-task completion.
- [ ] Achieve 90% recoverable-failure recovery.
- [ ] Resolve all P0 defects.

## 14. Production Release

- [ ] Verify debug, staging, restricted and release builds.
- [ ] Verify R8, ProGuard and signing configuration.
- [ ] Finalize GitHub Actions CI/CD.
- [x] Remove obsolete code and dependencies. (Termux, gateway and dead code removed)
- [x] Remove hardcoded credentials and development endpoints. (grep found none; only vendor hosts in Providers)
- [x] Update README.md and development documentation. (README, CLAUDE.md)
- [ ] Generate signed production APK.
- [ ] Generate signed Android App Bundle.
- [ ] Generate SHA-256 checksums.
- [ ] Generate test and benchmark reports.
- [ ] Generate provider compatibility report.
- [ ] Commit and push completed web-os branch.
- [ ] Create release pull request.
- [ ] Publish approved production release.

## FINAL PRODUCT EXPERIENCE

1. Install MAX-OS.
2. Select AI provider.
3. Enter API key.
4. Select model and voice.
5. Grant required permissions.
6. Activate floating orb.
7. Speak naturally.
8. MAX observes, understands, executes and verifies.

No Termux.
No terminal commands.
No mandatory external runtime.
No manual dependency installation.

Standalone, multi-provider, real-time Android
AI phone-use agent.

Inspect → Reuse → Integrate → Optimize → Test → Verify → Ship.