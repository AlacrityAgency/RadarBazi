# Database Schema & Retention Specification — Match Monitor

**Database Class:** `MatchMonitorDatabase` (`:core:data`)  
**Engine:** `Room` `2.8.5` (`SQLite`), `version = 1`, `exportSchema = true`  
**Schema Export Location:** `match_monitor/core/data/schemas`  
**Keystore Separation:** API keys are **never** stored in SQLite (see §4).

---

## 1. Entity-Relationship Overview

```text
monitoring_sessions (session_id PK)
   │  (logical session_id reference; cleaned after child rows in ArchiveCleanupWorker)
   │
matches (match_id PK, canonical_match_key UNIQUE)
   ├──< match_quarters  (id PK, FK match_id -> matches.match_id ON DELETE CASCADE, UNIQUE(match_id, quarter))
   ├──< scoring_events  (event_id PK, FK match_id -> matches.match_id ON DELETE CASCADE)
   └──< odds_history    (odds_id PK, FK match_id -> matches.match_id ON DELETE CASCADE)

observations (observation_id PK; nullable match_id, session_id)
chat_messages (message_id PK; nullable session_id, JSON scope_match_ids)
ai_provider_configs (id PK; stores api_key_alias ONLY — never plaintext keys)
```

---

## 2. Table-by-Table Column Specification

### 2.1 `matches` (`MatchEntity`)

Stores one canonical record per detected match. Leaving Match A and returning later resolves the same `canonical_match_key` / `match_id` and updates `last_observed_*` / `status` / `current_quarter` / scores without overwriting child history tables.

| Column | SQLite Type | Kotlin Type | Nullable | Constraints / Notes |
|---|---|---|---|---|
| `match_id` | `TEXT` | `String` | NO | **Primary Key** (`DeterministicUuid.fromCanonicalKey(canonicalMatchKey)`) |
| `canonical_match_key` | `TEXT` | `String` | NO | **Unique Index** (`home::away[::sourceMatchId][::date]`) |
| `session_id` | `TEXT` | `String` | NO | Indexed; most recent/originating monitoring session ID |
| `package_name` | `TEXT` | `String` | NO | Target app package name |
| `title` | `TEXT` | `String` | NO | Visible match/league title |
| `home_team_name` | `TEXT` | `String` | NO | Preserved raw display name (Persian or English) |
| `away_team_name` | `TEXT` | `String` | NO | Preserved raw display name (Persian or English) |
| `status` | `TEXT` | `String` | NO | `MatchStatus.name` (`IN_PROGRESS`, `FINISHED`, `UNKNOWN`) |
| `current_quarter` | `TEXT` | `String` | NO | `QuarterSegment.name` (`Q1..Q4`, `OVERALL`, `UNKNOWN`) |
| `home_score` | `INTEGER` | `Int?` | YES | `null` if unobserved |
| `away_score` | `INTEGER` | `Int?` | YES | `null` if unobserved |
| `source_reported_date` | `TEXT` | `String?` | YES | Raw date text as shown by target app |
| `source_reported_clock` | `TEXT` | `String?` | YES | Raw clock text as shown by target app |
| `started_wall_ms` | `INTEGER` | `Long` | NO | First observation epoch ms |
| `started_wall_iso` | `TEXT` | `String` | NO | UTC ISO-8601 with ms (`yyyy-MM-dd'T'HH:mm:ss.SSSXXX`) |
| `started_mono_ns` | `INTEGER` | `Long` | NO | `SystemClock.elapsedRealtimeNanos()` at start |
| `last_observed_wall_ms` | `INTEGER` | `Long` | NO | Indexed; used for 14-day retention cutoff |
| `last_observed_wall_iso` | `TEXT` | `String` | NO | ISO-8601 ms timestamp |
| `last_observed_mono_ns` | `INTEGER` | `Long` | NO | Monotonic timestamp at last update |
| `ended_wall_ms` | `INTEGER` | `Long?` | YES | Set only when `FINISHED` is observed |
| `ended_wall_iso` | `TEXT` | `String?` | YES | `null` if match not observed finished |
| `ended_mono_ns` | `INTEGER` | `Long?` | YES | `null` if match not observed finished |

**Indices on `matches`:**
- `UNIQUE INDEX` on `(canonical_match_key)`
- `INDEX` on `(session_id)`
- `INDEX` on `(status)`
- `INDEX` on `(last_observed_wall_ms)`

---

### 2.2 `match_quarters` (`MatchQuarterEntity`)

Segments each match into independent `Q1`, `Q2`, `Q3`, `Q4` summaries alongside the parent `matches` overall record.

| Column | SQLite Type | Kotlin Type | Nullable | Constraints / Notes |
|---|---|---|---|---|
| `id` | `TEXT` | `String` | NO | **Primary Key** (`"${matchId}_${quarter.name}"`) |
| `match_id` | `TEXT` | `String` | NO | **FK** -> `matches(match_id)` `ON DELETE CASCADE` |
| `quarter` | `TEXT` | `String` | NO | `QuarterSegment.name` (`Q1`, `Q2`, `Q3`, `Q4`) |
| `home_quarter_score` | `INTEGER` | `Int?` | YES | Populated **only** if per-quarter score is explicitly visible; never guessed |
| `away_quarter_score` | `INTEGER` | `Int?` | YES | Populated **only** if per-quarter score is explicitly visible; never guessed |
| `started_wall_ms` | `INTEGER` | `Long` | NO | First observation in this quarter |
| `started_wall_iso` | `TEXT` | `String` | NO | ISO-8601 ms |
| `started_mono_ns` | `INTEGER` | `Long` | NO | Monotonic ns |
| `last_observed_wall_ms` | `INTEGER` | `Long` | NO | Most recent observation in this quarter |
| `last_observed_wall_iso` | `TEXT` | `String` | NO | ISO-8601 ms |
| `last_observed_mono_ns` | `INTEGER` | `Long` | NO | Monotonic ns |
| `ended_wall_ms` | `INTEGER` | `Long?` | YES | `null` until quarter transition/finish observed |
| `ended_wall_iso` | `TEXT` | `String?` | YES | ISO-8601 ms |
| `ended_mono_ns` | `INTEGER` | `Long?` | YES | Monotonic ns |

**Indices on `match_quarters`:**
- `UNIQUE INDEX` on `(match_id, quarter)`

---

### 2.3 `scoring_events` (`ScoringEventEntity`)

Strictly **append-only** ledger of every observed scoring event per match and quarter.

| Column | SQLite Type | Kotlin Type | Nullable | Constraints / Notes |
|---|---|---|---|---|
| `event_id` | `TEXT` | `String` | NO | **Primary Key** (UUID) |
| `match_id` | `TEXT` | `String` | NO | **FK** -> `matches(match_id)` `ON DELETE CASCADE` |
| `session_id` | `TEXT` | `String` | NO | Indexed; used to guard monotonic delta validity |
| `quarter` | `TEXT` | `String` | NO | `Q1..Q4`, `OVERALL`, or `UNKNOWN` |
| `scoring_team_name` | `TEXT` | `String` | NO | Raw team name |
| `team_side` | `TEXT` | `String` | NO | `TeamSide.name` (`HOME`, `AWAY`, `UNKNOWN`) |
| `match_minute` | `INTEGER` | `Int?` | YES | `null` if clock unobserved |
| `match_second` | `INTEGER` | `Int?` | YES | `null` if clock unobserved |
| `points_scored` | `INTEGER` | `Int?` | YES | e.g., `2`, `3`, `1`, or `null` if unobserved |
| `home_score_after` | `INTEGER` | `Int?` | YES | Visible home score snapshot |
| `away_score_after` | `INTEGER` | `Int?` | YES | Visible away score snapshot |
| `sequence_index` | `INTEGER` | `Int` | NO | Monotonically increasing per-match sequence |
| `observed_wall_ms` | `INTEGER` | `Long` | NO | Epoch ms |
| `observed_wall_iso` | `TEXT` | `String` | NO | ISO-8601 ms |
| `observed_mono_ns` | `INTEGER` | `Long` | NO | Indexed; monotonic ns |
| `source_reported_time` | `TEXT` | `String?` | YES | Raw time string from target app, never mixed with observation time |
| `raw_source_text` | `TEXT` | `String` | NO | Raw extracted line/context |

**Indices on `scoring_events`:**
- `INDEX` on `(match_id, quarter, sequence_index)`
- `INDEX` on `(session_id)`
- `INDEX` on `(observed_mono_ns)`

---

### 2.4 `odds_history` (`OddsHistoryEntity`)

Strictly **append-only** history of market/option odds changes. Returning to a match appends new changes without altering prior rows.

| Column | SQLite Type | Kotlin Type | Nullable | Constraints / Notes |
|---|---|---|---|---|
| `odds_id` | `TEXT` | `String` | NO | **Primary Key** (UUID) |
| `match_id` | `TEXT` | `String` | NO | **FK** -> `matches(match_id)` `ON DELETE CASCADE` |
| `session_id` | `TEXT` | `String` | NO | Indexed; monotonic session boundary |
| `quarter` | `TEXT` | `String` | NO | `OVERALL`, `Q1..Q4`, or `UNKNOWN` |
| `market_name` | `TEXT` | `String` | NO | e.g., `"Winner"`, `"Total"`, `"برنده"` |
| `selection_name` | `TEXT` | `String` | NO | e.g., `"Home"`, `"Over 154.5"` |
| `odds_value_raw` | `TEXT` | `String` | NO | Exact visible odds string |
| `odds_value_numeric` | `REAL` | `Double?` | YES | Parsed numeric value (`null` if non-decimal format) |
| `previous_odds_raw` | `TEXT` | `String?` | YES | `null` on first observation of this option |
| `previous_odds_numeric` | `REAL` | `Double?` | YES | `null` on first observation |
| `new_odds_raw` | `TEXT` | `String` | NO | Current visible odds string |
| `new_odds_numeric` | `REAL` | `Double?` | YES | Parsed numeric value |
| `sequence_index` | `INTEGER` | `Int` | NO | Per-match/option sequence |
| `observed_wall_ms` | `INTEGER` | `Long` | NO | Epoch ms |
| `observed_wall_iso` | `TEXT` | `String` | NO | ISO-8601 ms |
| `observed_mono_ns` | `INTEGER` | `Long` | NO | Indexed; monotonic ns |
| `source_reported_time` | `TEXT` | `String?` | YES | Separate target-reported timestamp |

**Indices on `odds_history`:**
- `INDEX` on `(match_id, quarter, market_name, selection_name, sequence_index)`
- `INDEX` on `(session_id)`
- `INDEX` on `(observed_mono_ns)`

---

### 2.5 `observations` (`ObservationEntity`)

Raw screen snapshots (Accessibility, ML Kit OCR, or Simulation) preserving unparsed text and `LabeledPair` JSON.

| Column | SQLite Type | Kotlin Type | Nullable | Constraints / Notes |
|---|---|---|---|---|
| `observation_id` | `TEXT` | `String` | NO | **Primary Key** (UUID) |
| `session_id` | `TEXT` | `String` | NO | Indexed |
| `match_id` | `TEXT` | `String?` | YES | Indexed; `null` for unidentifiable target screens |
| `quarter` | `TEXT` | `String` | NO | `QuarterSegment.name` |
| `source_method` | `TEXT` | `String` | NO | `ObservationSource.name` (`ACCESSIBILITY`, `OCR_MLKIT`, `SIMULATION`) |
| `package_name` | `TEXT` | `String` | NO | Target app package name |
| `raw_text` | `TEXT` | `String` | NO | Concatenated visible raw text |
| `labeled_pairs` | `TEXT` | `String` | NO | JSON-serialized `List<LabeledPair>` |
| `observed_wall_ms` | `INTEGER` | `Long` | NO | Used by `ArchiveCleanupWorker` cutoff |
| `observed_wall_iso` | `TEXT` | `String` | NO | ISO-8601 ms |
| `observed_mono_ns` | `INTEGER` | `Long` | NO | Indexed; monotonic ns |
| `source_reported_time` | `TEXT` | `String?` | YES | Separate target-reported time |

**Indices on `observations`:**
- `INDEX` on `(session_id)`
- `INDEX` on `(match_id)`
- `INDEX` on `(observed_mono_ns)`

---

### 2.6 `monitoring_sessions` (`MonitoringSessionEntity`)

| Column | SQLite Type | Kotlin Type | Nullable | Constraints / Notes |
|---|---|---|---|---|
| `session_id` | `TEXT` | `String` | NO | **Primary Key** (UUID) |
| `retention_mode` | `TEXT` | `String` | NO | `ARCHIVE` (in Room; `LIVE` sessions stay in RAM only) |
| `target_packages` | `TEXT` | `String` | NO | JSON-serialized `List<String>` |
| `status` | `TEXT` | `String` | NO | Indexed (`ACTIVE`, `PAUSED`, `STOPPED`, `INTERRUPTED_PROCESS_KILL`) |
| `started_wall_ms` | `INTEGER` | `Long` | NO | Indexed |
| `started_wall_iso` | `TEXT` | `String` | NO | ISO-8601 ms |
| `started_mono_ns` | `INTEGER` | `Long` | NO | Monotonic ns |
| `ended_wall_ms` | `INTEGER` | `Long?` | YES | Set on stop/interrupt |
| `ended_wall_iso` | `TEXT` | `String?` | YES | ISO-8601 ms |
| `ended_mono_ns` | `INTEGER` | `Long?` | YES | Monotonic ns |
| `observed_screen_count` | `INTEGER` | `Int` | NO | Total captured screens in session |

**Indices on `monitoring_sessions`:**
- `INDEX` on `(started_wall_ms)`
- `INDEX` on `(status)`

---

### 2.7 `chat_messages` (`ChatMessageEntity`)

| Column | SQLite Type | Kotlin Type | Nullable | Constraints / Notes |
|---|---|---|---|---|
| `message_id` | `TEXT` | `String` | NO | **Primary Key** (UUID) |
| `session_id` | `TEXT` | `String?` | YES | Optional active monitoring session ID |
| `scope_match_ids` | `TEXT` | `String` | NO | JSON-serialized `List<String>` (empty = all matches) |
| `role` | `TEXT` | `String` | NO | `ChatRole.name` (`USER`, `ASSISTANT`, `SYSTEM_ERROR`) |
| `content` | `TEXT` | `String` | NO | Message body |
| `provider_used` | `TEXT` | `String?` | YES | Provider display name or `"تحلیلگر محلی قطعی"` |
| `batch_count` | `INTEGER` | `Int` | NO | Number of batches executed (`0` for user prompts) |
| `created_wall_ms` | `INTEGER` | `Long` | NO | Used by `ArchiveCleanupWorker` cutoff |
| `created_wall_iso` | `TEXT` | `String` | NO | ISO-8601 ms |
| `created_mono_ns` | `INTEGER` | `Long` | NO | Indexed |

**Indices on `chat_messages`:**
- `INDEX` on `(created_mono_ns)`

---

### 2.8 `ai_provider_configs` (`AiProviderConfigEntity`)

Stores non-secret runtime AI provider metadata. **Never wiped by `ArchiveCleanupWorker` or `deleteAllMonitoringData()`.**

| Column | SQLite Type | Kotlin Type | Nullable | Constraints / Notes |
|---|---|---|---|---|
| `id` | `TEXT` | `String` | NO | **Primary Key** |
| `provider_type` | `TEXT` | `String` | NO | `AiProviderType.name` (`OPENAI`, `GEMINI`, `CLAUDE`, `CUSTOM`) |
| `display_name` | `TEXT` | `String` | NO | User-visible label |
| `base_url` | `TEXT` | `String` | NO | e.g., `https://api.openai.com` |
| `model_id` | `TEXT` | `String` | NO | e.g., `gpt-4o-mini`, `gemini-2.5-flash`, `claude-sonnet-4-20250514` |
| `endpoint_path` | `TEXT` | `String` | NO | Supports `{modelId}` placeholder |
| `auth_header_name` | `TEXT` | `String` | NO | e.g., `Authorization`, `x-goog-api-key`, `x-api-key` |
| `auth_scheme` | `TEXT` | `String` | NO | e.g., `Bearer` or empty |
| `custom_headers` | `TEXT` | `String` | NO | JSON-serialized `Map<String, String>` |
| `temperature` | `REAL` | `Double` | NO | Default `0.1` |
| `max_tokens` | `INTEGER` | `Int` | NO | Default `2048` |
| `timeout_seconds` | `INTEGER` | `Int` | NO | Default `45` |
| `is_enabled` | `INTEGER` | `Boolean` | NO | `1` or `0` |
| `is_default` | `INTEGER` | `Boolean` | NO | `1` or `0` |
| `api_key_alias` | `TEXT` | `String` | NO | Keystore lookup alias ONLY (no secret material) |

---

## 3. Q1–Q4 Segmentation & Query Access Patterns

- **Overall vs. Quarters:** Every match has one row in `matches` (`current_quarter` reflects the most recently observed segment) and up to four child rows in `match_quarters` (`Q1`, `Q2`, `Q3`, `Q4`) keyed by `"${matchId}_${quarter.name}"`.
- **Event & Odds Attribution:** `scoring_events` and `odds_history` each carry a `quarter` column (`Q1..Q4`, `OVERALL`, or `UNKNOWN`), enabling both match-wide queries and quarter-filtered queries without duplicating records.
- **Batched Multi-Match Reads (`AnalyticsReadStore`):**
  - `getOrderedMatchIds(scopeMatchIds)` queries `SELECT match_id FROM matches ORDER BY started_wall_ms ASC, match_id ASC` once, eliminating `LIMIT/OFFSET` drift if live captures arrive during an 86–100 match AI batch run.
  - Each batch (`chunked(15)`) executes 4 bulk `WHERE match_id IN (:ids)` queries across `matches`, `match_quarters`, `scoring_events`, and `odds_history`.

---

## 4. `AndroidKeystoreSecretStore` Separation

1. `ai_provider_configs` holds **only** `api_key_alias` (e.g., `"ai_key_<providerId>"`).
2. Plaintext API keys entered in `AiProvidersScreen` are passed to `AndroidKeystoreSecretStore.saveSecret(alias, secret)`.
3. `AndroidKeystoreSecretStore` generates/retrieves a 256-bit `AES` key (`PURPOSE_ENCRYPT | PURPOSE_DECRYPT`, `BLOCK_MODE_GCM`, `ENCRYPTION_PADDING_NONE`) inside `"AndroidKeyStore"`.
4. Each save generates a fresh 12-byte GCM IV, encrypts the key, and writes `iv + ciphertext` to private `EncryptedSecrets` `SharedPreferences` (`Context.MODE_PRIVATE`).
5. `android:allowBackup="false"` in `AndroidManifest.xml` prevents Auto Backup from exporting either `MatchMonitorDatabase` or `EncryptedSecrets`.

---

## 5. Retention Policies, 14-Day Cleanup & `Live` Zero-Disk Guarantee

### 5.1 `ArchiveCleanupWorker` (`ARCHIVE` Mode)

Scheduled periodically (every 24 hours via `WorkManager`) and triggered on Archive startup or retention-day updates. Given `cutoffWallMs = nowWallMs - retentionDays * 86_400_000L` (default `14` days = `1,209,600,000 ms`), cleanup executes inside a single Room `@Transaction` in deterministic FK-safe order:

1. **Matches (and cascaded children):** Delete from `matches` where `last_observed_wall_ms < cutoffWallMs` AND `session_id NOT IN (SELECT session_id FROM monitoring_sessions WHERE status = 'ACTIVE')`.  
   *(Room `ON DELETE CASCADE` automatically deletes linked `match_quarters`, `scoring_events`, and `odds_history` rows.)*
2. **Observations:** Delete from `observations` where `observed_wall_ms < cutoffWallMs` AND `session_id NOT IN (SELECT session_id FROM monitoring_sessions WHERE status = 'ACTIVE')`.
3. **Chat Messages:** Delete from `chat_messages` where `created_wall_ms < cutoffWallMs`.
4. **Monitoring Sessions:** Delete from `monitoring_sessions` where `status != 'ACTIVE'` AND `COALESCE(ended_wall_ms, started_wall_ms) < cutoffWallMs` (executed **after** steps 1–3 so no dangling `session_id` remains).
5. **Preserved Table:** `ai_provider_configs` is **never** deleted by retention cleanup.

### 5.2 Full User Wipe (`deleteAllMonitoringData()`)
Atomically deletes all rows from `matches` (cascading to `match_quarters`, `scoring_events`, `odds_history`), `observations`, `chat_messages`, and `monitoring_sessions` inside a Room `@Transaction`, and clears `LiveMemoryStore`. `ai_provider_configs` and Keystore secrets remain intact unless the user explicitly deletes a provider.

### 5.3 `RetentionMode.LIVE` Zero-Disk Guarantee
- When `RetentionMode.LIVE` is selected, `DualModeMatchRepository` routes **100%** of `startSession`, `upsertMatch`, `upsertQuarterSummary`, `appendScoringEvent`, `appendOddsIfChanged`, `appendObservation`, and `appendChatMessage` writes to `LiveMemoryStore` (in-memory `Mutex`-guarded collections).
- **Zero SQLite/Room database writes** and **zero temporary image/text files** are created for screen observations, matches, events, odds, or chat logs.
- `markInterruptedArchiveSessionsOnBoot()` explicitly checks retention mode and returns immediately without opening or writing Room when `LIVE` mode is active.
- Eviction when RAM caps (`liveMaxObservations`, `liveMaxMatches`, `liveMaxChatMessages`) are exceeded drops oldest raw observations from RAM only—never flushing to disk.
- `stopCapturePauseSession()` stops capture while keeping `LiveMemoryStore` intact for review and chatbot queries; `endSessionAndClearLiveMemory()` wipes `LiveMemoryStore` immediately.
