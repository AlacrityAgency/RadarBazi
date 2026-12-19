# Match Monitor (پایشگر مسابقات)

Native Android application for continuous, read-only on-screen monitoring of a configurable target application, structured raw persistence of matches (overall and segmented by Quarters Q1–Q4), scoring events, and append-only odds history, paired with an in-app multi-provider AI chatbot for unified single-match and batched (86–100 matches) analysis.

## Modules
- `:core:model` — Pure Kotlin domain models, enums, dual-clock contract, Persian/English text normalizers, canonical match key builder, and module-boundary interfaces.
- `:core:data` — Room/SQLite persistence, `LiveMemoryStore` (zero-disk RAM mode), `ArchiveCleanupWorker` (14-day default retention), and `AndroidKeystoreSecretStore`.
- `:core:extraction` — Read-only `AccessibilityService`, optional `MediaProjection` + `ML Kit` OCR fallback, label-to-value extraction, `SequentialMatchTracker`, `MonitoringForegroundService`, and simulation harness.
- `:core:ai` — Multi-provider AI adapters (OpenAI, Gemini, Claude, Custom), deterministic `MatchAnalyticsCalculator`, and `BatchedChatbotQueryEngine`.
- `:app` — RTL Persian Jetpack Compose UI, ViewModels, Hilt DI wiring, and navigation.

## Build & Verification Commands
Run from `d:\project\Alacrity\match_monitor`:

```powershell
# Module unit tests
.\gradlew.bat :core:model:testDebugUnitTest

# Full unit test suite + Debug APK
.\gradlew.bat testDebugUnitTest assembleDebug

# Instrumentation APK compilation check + Lint
.\gradlew.bat assembleDebugAndroidTest :app:lintDebug
```

## Documentation
See `docs/` (populated in M2D) for `TECHNICAL_ARCHITECTURE.md`, `DATABASE_SCHEMA.md`, and `CLIENT_HANDOFF_CHECKLIST.md`.
