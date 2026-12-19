# Technical Architecture — Match Monitor (پایشگر مسابقات)

**Project Root:** `d:\project\Alacrity\match_monitor`  
**Platform:** Native Android (`minSdk = 26`, `targetSdk = 35`, `compileSdk = 37`)  
**Language & Tooling:** Kotlin `2.2.10` (AGP `9.3.3` built-in Kotlin), Gradle `9.5.1`, JDK `21` (JVM bytecode target `17`), Jetpack Compose, Hilt, Room/SQLite, WorkManager, Retrofit/OkHttp, Kotlinx Serialization, ML Kit, Android `AccessibilityService`.

---

## 1. System Overview & Architectural Goals

Match Monitor is a privacy-focused, read-only native Android application designed to observe a configurable target application **sequentially on screen** (only what the user opens and views), persist structured raw match telemetry segmented **Overall + Quarters 1–4 (`Q1..Q4`)**, and provide an **in-app AI chatbot** capable of unified multi-match analytical queries across a single match or **86–100 sequential matches** without mutating raw records or fabricating unobserved fields.

Core design principles:
1. **Sequential Screen-Only Monitoring:** Tracks whichever match is currently visible on the target app's screen—never polling 86–100 matches concurrently in the background. Leaving Match A for Match B isolates B under its own record, and returning to Match A resumes appending to A's existing record.
2. **Raw-Only Capture:** No capture-time AI inference or precomputed derived statistics are executed during observation. Secondary analytics are computed strictly on demand inside `:core:ai`.
3. **Never Guess Unobserved Data:** Unknown statuses, missing clocks, missing quarter scores, or ambiguous point increments remain `null` or `UNKNOWN`.
4. **Strict Read-Only & Minimal Permissions:** `AccessibilityService` operates strictly on an explicit target-package allowlist with zero input injection (`performAction` is never called). Optional OCR fallback uses `MediaProjection` + on-device `ML Kit` strictly in RAM with explicit user consent.
5. **Dual Retention Modes:** `RetentionMode.LIVE` keeps all session data strictly in bounded RAM with zero disk writes; `RetentionMode.ARCHIVE` persists locally in `Room`/`SQLite` with configurable retention (14 days default) and full user deletion.

---

## 2. Modular Architecture & Dependency DAG

```text
          :app  (Persian RTL Compose UI, ViewModels, Navigation, MainActivity, Hilt App)
        /   |   \
       v    v    v
:core:data  :core:extraction  :core:ai
       \    |    /
        v   v   v
       :core:model  (Pure Kotlin Domain Models, Enums, Dual-Clock, Normalizers, Interfaces)
```

### 2.1 Module Responsibilities & Coupling Invariants

| Module | Plugin / Build Role | Allowed Dependencies | Strict Boundary Invariants |
|---|---|---|---|
| `:core:model` | `com.android.library` | Kotlin stdlib, `kotlinx-coroutines-core`, `kotlinx-serialization-json` | **Zero** Android SDK (`android.*`), Room, Retrofit, or Compose imports/dependencies. Holds shared contracts, `ClockProvider`, `PersianTextNormalizer`, `CanonicalMatchKeyBuilder`, and repository/engine interfaces. |
| `:core:data` | `com.android.library` + KSP + Hilt | `:core:model`, Room (`2.8.5`), WorkManager (`2.11.2`), Hilt (`2.61`), Kotlinx Serialization | Owns `MatchMonitorDatabase`, `LiveMemoryStore`, `DualModeMatchRepository`, `ArchiveCleanupWorker`, `AndroidClockProvider`, and `AndroidKeystoreSecretStore`. Never exposes API keys in Room or logs. |
| `:core:extraction` | `com.android.library` + Hilt | `:core:model`, `lifecycle-service`, ML Kit `text-recognition` (`16.0.1`), Hilt | **Zero compile-time dependency on `:core:data` or `:app`.** Consumes `MatchRepository`, `MonitoringConfigRepository`, `MonitoringStateController`, and `ClockProvider` via Hilt. Launches `:app` via `packageManager.getLaunchIntentForPackage(packageName)` on notification tap. |
| `:core:ai` | `com.android.library` + Hilt | `:core:model`, Retrofit (`2.11.0`), OkHttp (`4.12.0`), Kotlinx Serialization, Hilt | **Strictly read-only database access** via `AnalyticsReadStore` (never receives `MatchRepository` write methods). Disables OkHttp disk cache (`cache(null)`) and disables HTTP header/body Logcat logging. |
| `:app` | `com.android.application` + Compose + Hilt | `:core:model`, `:core:data`, `:core:extraction`, `:core:ai`, Compose BOM (`2026.12.00`), Navigation Compose (`2.10.2`) | Hosts `MatchMonitorApplication` (`Configuration.Provider` with `HiltWorkerFactory`), RTL Persian Material 3 UI (9 screens), ViewModels, runtime consent dialogs, and end-to-end integration tests. |

### 2.2 Technology Stack & Verified Versions

| Component | Library / Platform API | Version |
|---|---|---|
| Build Toolchain | AGP `9.3.3`, Gradle `9.5.1`, Kotlin `2.2.10`, KSP `2.2.10-2.0.2` | Pinned in `gradle/libs.versions.toml` |
| SDK Targets | `minSdk = 26`, `targetSdk = 35`, `compileSdk = 37`, `buildToolsVersion = "35.0.0"` | `build.gradle.kts` |
| UI & Navigation | Jetpack Compose BOM `2026.12.00`, Material 3, Navigation Compose `2.10.2` | RTL Persian UI |
| DI & Async | Hilt `2.61`, AndroidX Hilt `1.3.0`, Coroutines `1.10.2`, Lifecycle `2.10.0` | MVVM + `StateFlow` |
| Persistence & Jobs | Room `2.8.5` (with KSP schema export), WorkManager `2.11.2`, Android Keystore | `exportSchema = true` |
| Networking & JSON | Retrofit `2.11.0`, OkHttp `4.12.0`, Kotlinx Serialization JSON `1.9.0` | Native JSON converter |
| On-Screen Capture | `android.accessibilityservice.AccessibilityService`, `MediaProjection`, ML Kit `16.0.1` | Read-only + in-memory OCR |

---

## 3. Contract Articles 1–16 Traceability Matrix

| Article(s) | Requirement Summary | Implementing Module(s) | Key Components & Mechanism |
|---|---|---|---|
| **Art. 1–2** | Native Android; monitor only current target screen sequentially (not 86–100 concurrent background feeds) | `:core:extraction`, `:core:model` | `MatchMonitorAccessibilityService`, `SequentialMatchTracker`, `MonitoringConfig.targetPackages` |
| **Art. 3–4** | Extract all visible text & numbers (integers, decimals, %, odds, ratios, scores, teams, titles, status, dates, clock) in Persian/English preserving label-to-value relationships; configurable parser rules + realistic simulation | `:core:model`, `:core:extraction` | `PersianTextNormalizer`, `ParserRuleConfig`, `LabelValueExtractor`, `MatchScreenParser`, `SimulationEngine`, `SimulationFixtures` |
| **Art. 5–6** | Strictly read-only `AccessibilityService` limited to target package (zero clicks/touches/keylogging); local `ML Kit` OCR + `MediaProjection` fallback with explicit consent | `:core:extraction`, `:app` | `accessibility_service_config.xml` (`canPerformGestures="false"`), dual package allowlist check, `isPassword` skip, `MediaProjectionController`, `MlKitOcrRecognizer`, `OcrFallbackEngine` |
| **Art. 7–8** | Auto-detect matches with unique IDs, separated Home/Away names, status (`in-progress`/`finished`/`unknown`), start/end timestamps; leave & return resumes appending without overwriting | `:core:model`, `:core:extraction` | `CanonicalMatchKeyBuilder`, `DeterministicUuid`, `MatchStatus`, `SequentialMatchTracker` state hydration from `MatchRepository` |
| **Art. 9–10** | Raw-only capture (no capture-time AI); Overall + Q1–Q4 segmentation; independent append-only `ScoringEventRecord` and `OddsHistoryRecord` | `:core:model`, `:core:data`, `:core:extraction` | `QuarterSegment` (`Q1..Q4`, `OVERALL`, `UNKNOWN`), `MatchQuarterSummary`, `appendScoringEvent`, `appendOddsIfChanged` |
| **Art. 11** | Millisecond precision timestamps (`wallMs` + `wallIso`), separate `sourceReportedTime`/`Clock`, `Monotonic Clock` (`monoNs`) for internal intervals, no guessing | `:core:model`, `:core:data`, `:core:ai` | `TimeSnapshot`, `ClockProvider`, `AndroidClockProvider`, `IsoTimeFormatter`, `IntervalPrecision`, `MatchAnalyticsCalculator` |
| **Art. 12–13** | Structured `Room`/`SQLite` schema, restart-resilient `ForegroundService`, `Live` RAM-only mode (zero disk writes + OS kill warning) vs `Archive` mode (14-day default + full delete) | `:core:data`, `:core:extraction`, `:app` | `MatchMonitorDatabase`, `LiveMemoryStore`, `DualModeMatchRepository`, `ArchiveCleanupWorker`, `MonitoringForegroundService`, `BootCompletedReceiver` |
| **Art. 14** | In-app AI chatbot with read-only DB access & multi-step batching (1 or 86–100 matches); multi-provider adapters (`OpenAI`, `Gemini`, `Claude`, `Custom`), Keystore keys, connection test | `:core:ai`, `:core:data`, `:core:model` | `AnalyticsReadStore`, `BatchedChatbotQueryEngine`, `MatchAnalyticsCalculator`, `OpenAiAdapter`, `GeminiAdapter`, `ClaudeAdapter`, `CustomEndpointAdapter`, `AndroidKeystoreSecretStore` |
| **Art. 15** | Simple Persian RTL UI (9 screens, tabular numbers, no charts required); minimal permissions, `allowBackup=false`, zero analytics/ads/third-party servers | `:app` | Compose RTL `Theme`, `HomeScreen`, `MatchesListScreen`, `MatchDetailScreen`, `ScoringEventsScreen`, `OddsHistoryScreen`, `ChatbotScreen`, `AiProvidersScreen`, `RetentionSettingsScreen`, `MonitoringSettingsScreen` |
| **Art. 16** | Honest technical limitations & accuracy disclosures (no 100% guarantee) + practical client-handoff checklist | `docs/` | `TECHNICAL_ARCHITECTURE.md` §9, `DATABASE_SCHEMA.md`, `CLIENT_HANDOFF_CHECKLIST.md` |

---

## 4. On-Screen Extraction & Sequential Match Isolation (`:core:extraction`)

### 4.1 Strictly Read-Only `AccessibilityService` (`MatchMonitorAccessibilityService`)

Configured in `core/extraction/src/main/res/xml/accessibility_service_config.xml`:
- `android:accessibilityEventTypes="typeWindowStateChanged|typeWindowContentChanged|typeViewScrolled"`
- `android:accessibilityFeedbackType="feedbackGeneric"`
- `android:accessibilityFlags="flagReportViewIds|flagRetrieveInteractiveWindows"`
- `android:canRetrieveWindowContent="true"`
- `android:canPerformGestures="false"`
- `android:notificationTimeout="150"`

Runtime enforcement:
1. **Dual Package Allowlist Filter:** Both `event.packageName?.toString()` and `rootInActiveWindow?.packageName?.toString()` are checked against `MonitoringConfig.targetPackages` (defaults include native 1xBet packages `org.xbet.client1` / `org.xbet.vac.ir` and `com.android.chrome`, plus selectable presets for Firefox, Samsung Internet, Edge, Brave, and Opera). Events from the device launcher, SystemUI, soft keyboards, non-allowlisted apps, or Match Monitor itself are immediately discarded.
2. **Browser URL Host Privacy Guard (`BrowserPageFilter`, Article 13):** Whenever an allowlisted Android browser (`com.android.chrome`, `org.mozilla.firefox`, etc.) is in the foreground, `BrowserPageFilter` extracts the active URL strictly from browser address-bar nodes (`url_bar`, `mozac_browser_toolbar_url_view`, `location_bar_edit_text`, etc.) and validates **only the URL host/authority** against `MonitoringConfig.allowedBrowserDomains` (default: `1xbet`, `1x-bet`, `xbet`, `melbet`, `betwinner`, `linebet`, `megapari`, `22bet`, `888starz`). Unrelated pages (banking, email, Google search queries like `google.com/search?q=1xbet`, `chrome://`) are blocked before OCR fallback and before tracker storage. Approved browser pages have their toolbar/omnibox stripped (isolating the `WebView` subtree) and traverse with expanded DOM depth/node budgets (`48` / `800`).
3. **Sensitive Field Protection:** Any `AccessibilityNodeInfo` where `node.isPassword == true` is skipped before text extraction.
4. **Zero Input Injection:** There are **zero** `performAction(...)`, `dispatchGesture(...)`, or synthetic key/touch event calls anywhere in the project.
5. **Bounded Traversal & Safe Node Handling:** Traverses with `maxNodeDepth` (default `24`, expanded to `48` for browsers) and `maxNodesPerSnapshot` (default `400`, expanded to `800` for browsers) on a coroutine background dispatcher debounced by `debounceMs` (default `350L`). On `< API 34`, child nodes obtained via `getChild()` are recycled exactly once in a `finally` block without double-recycling; on API `34+`, `recycle()` is a no-op.

### 4.2 Local `ML Kit` OCR & `MediaProjection` Fallback

OCR fallback (`OcrFallbackEngine`, `MlKitOcrRecognizer`, `MediaProjectionController`) engages **only** when all three preconditions hold:
1. `MonitoringConfig.ocrFallbackEnabled == true`.
2. The Accessibility tree yields zero or insufficient readable nodes for an active target-package window (e.g., Canvas, WebView without semantics, Flutter/Unity custom surfaces).
3. The user has explicitly granted `MediaProjection` consent (`RESULT_OK` + `Intent` token retained strictly in memory for the active session).

**Android 14+ / 15+ Foreground Service Compliance:**
- `MonitoringForegroundService` always starts initially with `FOREGROUND_SERVICE_TYPE_DATA_SYNC`.
- It promotes to `FOREGROUND_SERVICE_TYPE_DATA_SYNC or FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION` **only after** `MediaProjection` consent (`RESULT_OK`) is obtained.
- `MediaProjectionController` registers `MediaProjection.Callback.onStop()` **before** invoking `createVirtualDisplay(...)`. When the OS or user revokes projection, `onStop()` immediately tears down `VirtualDisplay` and `ImageReader`, downgrades the service back to `FOREGROUND_SERVICE_TYPE_DATA_SYNC`, and updates `MonitoringStateController.updateOcrConsentGranted(false)`.
- **Zero-Disk Frame Handling:** `ImageReader` frames are converted in RAM to `Bitmap` -> `InputImage.fromBitmap(bitmap, 0)` and immediately freed via `bitmap.recycle()` in `finally`. No screenshot image is ever written to `cacheDir` or `filesDir`.
- `MlKitOcrRecognizer` groups ML Kit `Text.Line` bounding boxes by Y-band tolerance and X-distance into synthetic `UiNodeSnapshot` nodes so `LabelValueExtractor` and `MatchScreenParser` process OCR and Accessibility trees uniformly.

### 4.3 Label-to-Value Extraction & Persian/English Normalization

`PersianTextNormalizer` (`:core:model`) converts Persian (`۰-۹`) and Eastern Arabic (`٠-٩`) digits to ASCII `0-9`, normalizes Arabic `ي`/`ى` -> `ی` and `ك` -> `ک`, and strips zero-width non-joiner/tatweel characters in comparison keys while **preserving raw original display strings**.

`LabelValueExtractor` creates `LabeledPair(label, value, relationType)` using four deterministic strategies:
1. **`INLINE_COLON`:** Splits inline delimiters such as `"امتیاز میزبان: 74"` or `"Odds: 1.85"`.
2. **`SIBLING_CONTAINER`:** Pairs non-numeric label child `0` with numeric/odds/status/team value child `1` inside 2-child rows.
3. **`RESOURCE_ID`:** Maps `viewIdResourceName` suffixes (e.g., `tv_home_score`, `tv_quarter`, `odds_home`) to their node text.
4. **`SPATIAL_PROXIMITY`:** Pairs adjacent elements in the same horizontal band for flat OCR or unstructured layouts, supporting both RTL (Persian) and LTR (English) reading directions.

`ParserRuleConfig` exposes runtime-configurable regexes and keyword lists (`scoreSeparatorRegex`, `quarterKeywords`, `statusInProgressKeywords`, `statusFinishedKeywords`, `oddsMarketKeywords`, `clockRegex`, `oddsNumericRegex`, `percentageRegex`, `ratioRegex`, `scoreEventKeywords`).

### 4.4 `SequentialMatchTracker` & Match Isolation Invariants

1. **Canonical Key Resolution (`CanonicalMatchKeyBuilder`):**
   - Builds `baseKey = "$home::$away"` (plus `"::$sourceMatchId"` if present).
   - Omitting `sourceReportedDate` on a sub-screen (such as an odds tab or play-by-play panel) resolves to the existing match record.
   - Splits into a new dated key (`"$baseKey::$normIncomingDate"`) **only** when every candidate on the base key already carries a conflicting non-null date.
   - `matchId` is generated deterministically via `DeterministicUuid.fromCanonicalKey(canonicalMatchKey)`.
2. **Unidentifiable Screens:** Target-package screens lacking identifiable Home and Away team names still record a raw `ObservationRecord` (`matchId = activeMatchId` if viewing a sub-screen of an active match, else `null`) without creating invalid empty-team `MatchRecord` rows.
3. **Leave & Return Resume:** Switching from Match A to Match B updates `activeMatchId` to `matchId_B` without marking Match A `FINISHED` (unless an explicit finish keyword is observed). Returning to Match A resolves `matchId_A`, hydrates prior scores, quarter state, and latest odds from `MatchRepository`, and **appends** subsequent events/odds without overwriting prior rows.
4. **Quarter Segmentation & No-Guess Scoring Detection:**
   - `MatchQuarterSummary` scores (`homeQuarterScore`, `awayQuarterScore`) are populated **only** when per-quarter scores are explicitly visible on screen.
   - Cumulative-score increments emit a `ScoringEventRecord` with `pointsScored = delta` **only** when `prevScore != null` and `delta in 1..4` (or when an explicit play-by-play line is parsed). Returning after missed quarters with `delta > 4` updates the `MatchRecord` score snapshot without fabricating a bogus single `+34` scoring event.
   - `matchMinute` and `matchSecond` remain `null` whenever no clock is visible on screen.
5. **Append-Only Odds History:** Compares normalized numeric/string representations (`normalizeDigits`) against `getLatestOddsForOption(...)`. Writes a new `OddsHistoryRecord` (`previousOddsRaw` -> `newOddsRaw`) only on initial observation or genuine value change.

### 4.5 Foreground Service Resilience & Simulation Harness

- `MonitoringForegroundService` runs as `START_STICKY` with a persistent low-importance Persian notification (`"وضعیت پایش مسابقه"`), scheduling restart via `onTaskRemoved()` if capture was active.
- `BootCompletedReceiver` handles `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`: in `ARCHIVE` mode it calls `markInterruptedArchiveSessionsOnBoot()` (never opening Room in `LIVE` mode), and restarts `MonitoringForegroundService` only if `MonitoringConfig.autoStartOnBoot == true`.
- `SimulationEngine` generates realistic `UiNodeSnapshot` screen frames (`ObservationSource.SIMULATION`) and routes them through the **exact same** `MatchScreenParser` -> `SequentialMatchTracker` -> `MatchRepository` pipeline (two-match leave/return scenario + configurable 86–100 sequential matches generator defaulting to `92` matches).

---

## 5. Dual-Clock Precision Time & Raw Capture Invariants

Every captured record captures `TimeSnapshot` from `ClockProvider`:
- `wallMs: Long` — `System.currentTimeMillis()` (millisecond epoch).
- `wallIso: String` — UTC ISO-8601 with milliseconds (`yyyy-MM-dd'T'HH:mm:ss.SSSXXX`).
- `monoNs: Long` — `SystemClock.elapsedRealtimeNanos()` (strictly monotonic within a device boot).

**Ordering & Interval Rules:**
1. **Source vs. Observation Separation:** `sourceReportedDate`, `sourceReportedClock`, and `sourceReportedTime` are stored strictly in their own columns and never mixed into `observedWallMs` or `observedMonoNs`.
2. **Continuous Session Intervals (`MONOTONIC_EXACT`):** When comparing two events from the **same `sessionId`** with `laterMonoNs >= earlierMonoNs`, durations use `((laterMonoNs - earlierMonoNs) / 1_000_000L)`.
3. **Cross-Session / Cross-Boot Fallback (`WALL_APPROXIMATE`):** Across separate sessions or device reboots (where `elapsedRealtimeNanos()` resets to `0`), ordering uses `observedWallMs` and intervals fall back to `wallMs` deltas explicitly tagged `IntervalPrecision.WALL_APPROXIMATE` (or `UNKNOWN` / `"نامشخص"` if invalid/inverted).
4. **Match-Clock Order (`MATCH_CLOCK`):** Match-clock chronology (`(quarter, matchMinute, matchSecond)`) is evaluated independently from observation-time chronology.

---

## 6. Dual-Mode Persistence (`Live` RAM vs `Archive` SQLite) & Security (`:core:data`)

### 6.1 `RetentionMode.LIVE` (Zero-Disk RAM Mode)
- All `MatchRecord`, `MatchQuarterSummary`, `ScoringEventRecord`, `OddsHistoryRecord`, `ObservationRecord`, `MonitoringSessionRecord`, and `ChatMessageRecord` instances live exclusively inside `LiveMemoryStore` (`Mutex` + `MutableStateFlow`).
- **Zero Disk Writes:** Room/SQLite is neither written to nor initialized for session ingestion, chat logging, or boot-interruption marking while `LIVE` is active.
- **Bounded Memory:** Configurable caps (`liveMaxObservations = 2000`, `liveMaxMatches = 200`, `liveMaxChatMessages = 200`) evict oldest raw observations first without spilling to disk.
- **Pause vs. End Session:**
  - `stopCapturePauseSession()` stops foreground capture and sets session status to `STOPPED`/`PAUSED` while **keeping `LiveMemoryStore` readable** for immediate inspection and chatbot queries.
  - `endSessionAndClearLiveMemory()` explicitly clears `LiveMemoryStore`.
- **User Disclosure:** UI displays an explicit warning banner and confirmation dialog explaining that OS process termination (`LMK` / swipe-away / reboot) permanently erases `LIVE` RAM data.

### 6.2 `RetentionMode.ARCHIVE` (SQLite Mode)
- Persists to `MatchMonitorDatabase` (`Room`, `version = 1`, `exportSchema = true`).
- Default retention is **14 days** (configurable `1..365`), enforced every 24 hours by `ArchiveCleanupWorker` (`@HiltWorker` `CoroutineWorker` via `WorkManager`) in an atomic FK-safe `@Transaction` that excludes `ACTIVE` sessions and never touches `ai_provider_configs`.
- `deleteAllMonitoringData()` clears all 7 monitoring/chat tables atomically and clears `LiveMemoryStore`.

### 6.3 Secret Isolation (`AndroidKeystoreSecretStore`)
- API keys are encrypted with `AES/GCM/NoPadding` (`256`-bit key in `AndroidKeyStore`, 12-byte random IV per encryption) and stored only as ciphertext + IV in `EncryptedSecrets` `MODE_PRIVATE` SharedPreferences.
- Room (`ai_provider_configs`) stores only `api_key_alias`.

---

## 7. Multi-Provider AI Adapters & Batched Chatbot Engine (`:core:ai`)

### 7.1 Provider Adapters & Network Security
All adapters share a single Retrofit dynamic-URL JSON call backed by an OkHttp client with **`cache(null)`** (no HTTP disk cache) and **zero header/body Logcat logging**:
- **`OpenAiAdapter` (`OPENAI`):** `POST {baseUrl}/{endpointPath}` (default `v1/chat/completions`), `Authorization: Bearer {key}`.
- **`GeminiAdapter` (`GEMINI`):** `POST {baseUrl}/{endpointPath}` (default `v1beta/models/{modelId}:generateContent` with `{modelId}` substitution), `x-goog-api-key: {key}`, `systemInstruction` + `contents` + `generationConfig`.
- **`ClaudeAdapter` (`CLAUDE`):** `POST {baseUrl}/{endpointPath}` (default `v1/messages`), `x-api-key: {key}`, `anthropic-version: 2023-06-01`, `system` + `messages`.
- **`CustomEndpointAdapter` (`CUSTOM`):** Configurable `authHeaderName`, `authScheme`, `customHeaders`, `{modelId}` path substitution, and multi-schema response extraction (OpenAI, Claude, Gemini, or generic `output_text`/`text`/`response`/`message`).

URL normalization removes trailing/duplicate slashes and prevents overlapping `/v1` or `/v1beta` path duplication. Every provider supports runtime enable/disable, default switching, and live `testConnection(...)`.

### 7.2 Deterministic Analytics & Multi-Step Batching (`BatchedChatbotQueryEngine`)

1. **Read-Only Access:** `BatchedChatbotQueryEngine` and `MatchAnalyticsCalculator` depend only on `AnalyticsReadStore`.
2. **Zero-Drift Snapshot Fetching:** Calls `getOrderedMatchIds(scopeMatchIds)` once (`ORDER BY started_wall_ms ASC, match_id ASC`), partitions IDs into `chunked(batchSize)` (default `15` -> e.g. 7 batches for 92 matches), and executes 4 bulk `IN (...)` queries per batch (`getMatchesByIds`, `getQuarterSummariesForMatches`, `getScoringEventsForMatches`, `getOddsHistoryForMatches`).
3. **Deterministic Metrics (`MatchAnalyticsCalculator`):** Computes scoring order (both `MATCH_CLOCK` and observation order), global & per-match earliest/latest scorers, inter-score intervals (`MONOTONIC_EXACT` within session / `WALL_APPROXIMATE` across sessions), Q1–Q4 points trends, `2pt`/`3pt`/`other`/`unknown` counts (never guessing `null` points as 2 or 3), chronological odds deltas/intervals, and scoring-vs-odds proximity correlations (`60_000L` ms window).
4. **Multi-Step Execution:**
   - Single-match or `<= batchSize` requests run a single structured completion with exact digest + up to 4 recent `ChatMessageRecord` turns + strict anti-fabrication system prompt.
   - Multi-batch requests (86–100 matches) execute per-batch AI reduction calls reporting `onBatchProgress(current, total)` followed by a final synthesis call combining all batch digests and `GlobalAnalyticsRollup`.
   - **Deterministic Local Fallback:** If no AI provider is enabled/configured or an HTTP/network error occurs, the engine returns a structured Persian analytical summary derived directly from `GlobalAnalyticsRollup`, clearly labeled `isLocalFallback = true`.

---

## 8. Privacy & Minimal Permissions (`:app`)

- `android:allowBackup="false"` prevents Android Auto Backup from copying SQLite databases or preferences off-device.
- Declared permissions are strictly scoped: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `FOREGROUND_SERVICE_MEDIA_PROJECTION`, `POST_NOTIFICATIONS`, `INTERNET`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`.
- No analytics SDKs, crash-telemetry uploaders, advertising libraries, or hidden backend servers exist. Network traffic goes **exclusively** to the user-configured AI provider endpoint.

---

## 9. Article 16 — Technical Limitations & Honesty Disclosures

**No 100% Accuracy or Zero-Drop Guarantee:** In compliance with Contract Article 16, this system explicitly discloses real-world Android platform constraints that affect extraction completeness and 24-hour runtime continuity:

1. **Android Doze, App Standby & OEM Aggressive Process Killers (24-Hour Runs):**
   - Stock Android Doze/App Standby and vendor-specific background managers (**Xiaomi MIUI/HyperOS**, **Samsung OneUI**, **Oppo/Realme ColorOS**, **Huawei EMUI/HarmonyOS**, **Vivo FuntouchOS**) frequently throttle or terminate long-running `ForegroundService` and `AccessibilityService` bindings after screen-off periods or memory pressure—even with `START_STICKY`.
   - Mitigation requires manual user battery-optimization exemption ("No restrictions" / "Unrestricted" + autostart permission on OEM ROMs), documented in `CLIENT_HANDOFF_CHECKLIST.md`.
   - In `RetentionMode.LIVE`, any OS process kill permanently destroys in-RAM session data.

2. **Accessibility Tree Limitations:**
   - Target applications built with **Canvas**, **Flutter**, **Unity**, **OpenGL/WebGL**, or custom-drawn views without semantic accessibility nodes expose little or no text in `AccessibilityNodeInfo`.
   - **WebViews** may load asynchronously, omit `viewIdResourceName`, or suppress subtree updates without triggering `typeWindowContentChanged`.
   - **Obfuscated / Dynamic View IDs** (ProGuard/R8 or Jetpack Compose dynamic layouts) prevent stable ID-based matching, forcing reliance on text/label/spatial heuristics that break if the target app rearranges columns.
   - **Node Recycling & Stale Windows:** Rapidly scrolling lists or live odds tickers can recycle nodes mid-traversal (`rootInActiveWindow` returning `null` or stale text), causing occasional missed intermediate ticks between the `350 ms` debounce intervals.

3. **ML Kit `text-recognition` v16 Script Limitation:**
   - The bundled `com.google.mlkit:text-recognition:16.0.1` model supports **Latin script and ASCII digits out of the box**.
   - **Persian/Arabic script (`ف-ی`)** is extracted natively with full Unicode fidelity by `MatchMonitorAccessibilityService` whenever the target app exposes standard Android/WebView accessibility text nodes; however, **if the target app renders Persian text solely as non-accessible bitmaps/Canvas**, ML Kit `text-recognition` v16 will accurately read numeric scores/clocks/odds and Latin team names, **not** Persian glyphs, unless a dedicated custom Persian OCR model (e.g., Tesseract `fas` or custom TFLite) is integrated in a future release.

4. **`MediaProjection` Token Revocation:**
   - On Android 14+ (`targetSdk 35`), `MediaProjection` consent tokens are single-use and are automatically revoked by the OS upon device reboot, app process kill, lock-screen policy enforcement, or user revocation in Quick Settings / status bar.
   - Once `MediaProjection.Callback.onStop()` fires, OCR fallback automatically disables until the user re-grants projection consent in the foreground UI; `AccessibilityService` continues operating independently.

5. **Target Application Layout Drift & Rule Tuning:**
   - Because Match Monitor has no backend API access to the target app and parses strictly from on-screen UI structure, target-app updates (new quarter labels, changed score delimiters, renamed odds markets, or RTL/LTR layout changes) require updating `ParserRuleConfig` keywords/regexes in `MonitoringSettingsScreen` using real target-app dumps per `CLIENT_HANDOFF_CHECKLIST.md`.
