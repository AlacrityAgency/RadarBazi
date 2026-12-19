# Client Handoff & Real-Device Verification Checklist (چک‌لیست تحویل و تنظیم روی اپلیکیشن واقعی)

Because Match Monitor operates strictly on-screen (`AccessibilityService` + optional local `ML Kit` OCR fallback) without reverse-engineering or private API hooks into the target application, tuning `MonitoringConfig` and `ParserRuleConfig` for the client's real target app requires collecting the exact UI artifacts and running the device verification steps below.

---

## 1. Target Application Identity & Build Metadata (اطلاعات پایه اپلیکیشن هدف)

Please request and record the following from the client:

- [ ] **Exact Android `packageName`(s):** (e.g., `com.vendor.sportsapp`; check via `adb shell dumpsys window | findstr mCurrentFocus` while the target app is open).
- [ ] **App Version Name & Version Code:** (e.g., `v4.12.0 (41200)` — UI layouts frequently change between minor releases).
- [ ] **Distribution Source / Build Type:** Google Play, Cafe Bazaar / Myket, direct APK, or enterprise build.
- [ ] **UI Rendering Technology:** Native Android `View` / `RecyclerView`, `Jetpack Compose`, `WebView` / Hybrid (Cordova/Capacitor/Ionic), `Flutter`, or `React Native` (determines whether Accessibility tree is sufficient or `MediaProjection` + OCR fallback is triggered).
- [ ] **Supported Languages & Numerals:** Confirm whether team names, quarters, markets, and statuses appear in Persian (`فارسی` + `۰-۹`), English (`0-9`), or mixed bilingual rows.

---

## 2. UI Hierarchy Dumps (`uiautomator` & Layout Inspector)

Capture UI hierarchy XML dumps while navigating through **every target screen** of the real target app (with an active match open):

```powershell
# Run from host PC with USB Debugging enabled while each screen is visible on the phone:
adb shell uiautomator dump /sdcard/window_dump.xml
adb pull /sdcard/window_dump.xml .\target_screen_dump.xml
```

*(If `uiautomator dump` returns an empty hierarchy or `ERROR: null root node returned` due to dynamic animations or `FLAG_SECURE`, capture using **Android Studio -> Tools -> Layout Inspector** or test `MatchMonitor` directly in Accessibility diagnostic mode.)*

Collect dumps for all 6 screen states:
- [ ] **Screen 1 — Matches List (لیست مسابقات):** Shows multiple live/finished/upcoming matches.
- [ ] **Screen 2 — Live Match Scoreboard (صفحه اصلی مسابقه زنده):** Shows Home vs Away teams, total score, match status, current quarter, match clock, and date.
- [ ] **Screen 3 — Quarter Tabs / Breakdown (بخش کوارترهای ۱ تا ۴):** Shows `Q1`, `Q2`, `Q3`, `Q4` individual quarter scores (if available in target app).
- [ ] **Screen 4 — Play-by-Play / Scoring Events Feed (روند امتیازات):** Shows chronological scoring actions (`+2`, `+3`, free throws, timestamps, team attribution).
- [ ] **Screen 5 — Odds & Markets Panel (ضرایب و آپشن‌ها):** Shows market titles (`Winner`, `Total`, `Handicap`, `برنده`, `مجموع`, etc.), selection names, and changing decimal/fractional odds.
- [ ] **Screen 6 — Finished Match View (مسابقه پایان یافته):** Shows final status badge/label and final score.

---

## 3. Reference Screenshots & Visual State Matrix (اسکرین‌شات‌های مرجع)

Collect full-resolution phone screenshots alongside each XML dump above:

- [ ] **Match Status States:**
  - [ ] `in-progress` (`در حال برگزاری` / `Live` / pulsing badge)
  - [ ] `finished` (`پایان یافته` / `Final` / `FT`)
  - [ ] `unknown` / loading / halftime / timeout state
- [ ] **Team Names & Layout Direction:**
  - [ ] Persian team names (e.g., `شهرداری گرگان` vs `ذوب‌آهن اصفهان`) — verify which side (left vs right in RTL) represents **Home (`میزبان`)** vs **Away (`میهمان`)**.
  - [ ] English team names (e.g., `Lakers` vs `Celtics`) and mixed Persian/English rows.
- [ ] **Quarter & Clock Formats:**
  - [ ] Exact Q1–Q4 headers/badges (`Q1`, `1st Qtr`, `کوارتر ۱`, `ربع اول`, etc.).
  - [ ] Clock format (`07:42`, `۰۷:۴۲`, count-down vs count-up, `12'`, or `Q2 04:15`).
  - [ ] Date format (Gregorian `2026-12-18` vs Jalali/Shamsi `۱۴۰۵/۰۹/۲۷` vs relative `"امروز"`).
- [ ] **Odds Formats:**
  - [ ] Decimal odds (`1.85`, `۱.۸۵`, `۱٫۸۵` with Arabic decimal separator).
  - [ ] Suspended/locked odds markers (`-`, `🔒`, `بسته`).

---

## 4. Exact Sample Strings Worksheet -> `ParserRuleConfig` Mapping

Fill this table with exact copy-pasted strings from the target app's XML dumps before tuning `MonitoringSettingsScreen`:

| Config Field in `ParserRuleConfig` | Sample Strings from Real Target App | Notes |
|---|---|---|
| `MonitoringConfig.targetPackages` | `________________________` | Exact `packageName` |
| `quarterKeywords[Q1..Q4]` | Q1: `_____` Q2: `_____` Q3: `_____` Q4: `_____` | Add exact Persian & English variants |
| `statusInProgressKeywords` | `________________________` | Exact live badge text |
| `statusFinishedKeywords` | `________________________` | Exact finished badge text |
| `oddsMarketKeywords` | `________________________` | Market headers (Winner, Total, Handicap, etc.) |
| `scoreEventKeywords` | `________________________` | Scoring feed tokens (`+2`, `2pt`, `سه امتیازی`, etc.) |
| `scoreSeparatorRegex` | e.g., `74 - 68` or separate Home/Away score boxes | Note if scores are in two separate `TextView`s without `-` |
| `clockRegex` | e.g., `07:42` or `07:42:15` | Note count-up vs count-down |
| `oddsNumericRegex` | e.g., `1.85`, `2.05` | Note decimal separator `.` vs `٫` |

> **Important OCR Note (Article 16):** If the target app renders **Persian** text on a `Canvas`/`Flutter` surface with empty Accessibility nodes, `ML Kit` v16 OCR fallback extracts digits, clocks, decimal odds, and Latin team names, **not** Persian glyphs. Confirm during Step 2 (`uiautomator dump`) that Persian team names and labels appear in `AccessibilityNodeInfo.text` or `contentDescription`.

---

## 5. Real-Device Installation, Permissions & Verification Steps

### Step 1 — Install & Grant Core Permissions
1. Install the signed debug/release APK onto a physical Android device (`Android 8.0+ / API 26+`, recommended `Android 13–15`).
2. Open **رادار بازی (`Match Monitor`)** and grant **`POST_NOTIFICATIONS`** when prompted so the persistent `ForegroundService` status notification remains visible.
3. Open **تنظیمات پایش و شبیه‌ساز (`MonitoringSettingsScreen`)** and configure:
   - Confirm native 1xBet packages (`org.xbet.client1`, `org.xbet.vac.ir`) and/or Android browsers (**گوگل کروم `com.android.chrome`** enabled by default; Firefox, Samsung Internet, Edge, Brave, Opera selectable in one tap).
   - If monitoring the live 1xBet website inside Chrome/Firefox, review **دامنه‌های مجاز مرورگر (`allowedBrowserDomains`)** and add any custom regional mirror domain so unrelated browser tabs remain strictly blocked per Contract Article 13.
   - Review/update `ParserRuleConfig` keywords from §4.

### Step 2 — Enable Read-Only Accessibility Service
1. Tap **تنظیم Accessibility فقط‌خواندنی** on `HomeScreen` (or **تنظیم Accessibility** in `MonitoringSettingsScreen`) and read the explicit disclosure dialog (read-only, target-package allowlist only, zero clicks/inputs).
2. In Android **Settings -> Accessibility -> Installed Services -> Match Monitor**, toggle **ON**.
3. *(Android 13+ sideloaded APK note)*: If Android blocks enabling Accessibility with *"Restricted setting"*, open **Settings -> Apps -> Match Monitor -> ⋮ (top-right) -> Allow restricted settings**, authenticate, and re-enable Accessibility.
4. Confirm `HomeScreen` displays the **دسترسی‌پذیری متصل** status badge.

### Step 3 — Configure OEM Battery & Background Exemptions (Required for 24h Runs)
Disable aggressive OEM killers **before** running extended or 24-hour monitoring sessions:
- **Stock Android / Pixel:** Settings -> Apps -> Match Monitor -> App battery usage -> **Unrestricted**.
- **Xiaomi (MIUI / HyperOS):** App Info -> Battery saver -> **No restrictions** + enable **Autostart (شروع خودکار)** + lock app in Recents.
- **Samsung (OneUI):** App Info -> Battery -> **Unrestricted** + Device Care -> Background usage limits -> add Match Monitor to **Never auto sleeping apps**.
- **Oppo / Realme (ColorOS):** App Info -> Battery usage -> enable **Allow background activity** & **Allow auto launch**.
- **Huawei (EMUI):** Settings -> Battery -> App launch -> set Match Monitor to **Manage manually** (enable Auto-launch, Secondary launch, Run in background).

### Step 4 — Optional OCR Fallback (`MediaProjection`) Test
1. Only if the target app uses Canvas/non-accessible views, enable **استفاده از ML Kit OCR در صورت عدم خوانایی Accessibility** in `MonitoringSettingsScreen`, then tap **مجوز MediaProjection** (or **فعال‌سازی OCR (MediaProjection)** on `HomeScreen`).
2. Accept the explicit consent dialog and Android's *"Start recording or casting?"* system prompt (`MediaProjection`).
3. Verify `HomeScreen` displays the **OCR فعال** status badge and confirm the persistent notification stays active without crashing on Android 14/15.
4. Lock/unlock the screen to verify graceful `MediaProjection.Callback.onStop()` downgrade back to `DATA_SYNC` (without crashing the service).

### Step 5 — Functional & Retention Mode Verification
- [ ] **Live Mode (`حالت زنده (فقط RAM)`):**
  1. Switch to **حالت زنده (فقط RAM)** in `RetentionSettingsScreen` (acknowledge the OS process-kill RAM warning).
  2. Start monitoring (**شروع پایش**), open Match A on the target app (`Q1`), record score & odds changes, switch to Match B, then return to Match A (`Q2`/`Q3`).
  3. Tap **توقف موقت پایش** on `HomeScreen` and verify Match A and Match B remain inspectable in `MatchesListScreen` and `MatchDetailScreen` (Overall + Q1–Q4) with no overwritten data.
  4. Verify via `adb` / Database Inspector that **zero** rows were written to `MatchMonitorDatabase` during `Live` mode.
  5. Tap **پایان نشست و پاک‌سازی RAM** and confirm `LiveMemoryStore` clears cleanly.
- [ ] **Archive Mode (`حالت آرشیو (SQLite / Room)`):**
  1. Switch to **حالت آرشیو (SQLite / Room)** (`14` days default retention).
  2. Run a real target-app session covering Q1–Q4, force-stop and reopen Match Monitor, and verify all matches, quarter summaries, scoring events, and append-only odds history persist cleanly.
  3. Test **پاک‌سازی کامل داده‌ها** (Delete All Data) and confirm all match/event/odds/observation/chat rows clear while AI provider settings remain intact.

### Step 6 — AI Provider & Multi-Match Chatbot Verification
1. Open **مدل‌های هوش مصنوعی (`AiProvidersScreen`)**, add the client's API provider (`OpenAI`, `Gemini`, `Claude`, or `Custom`), paste the API key (stored in `Android Keystore`), and tap **تست اتصال**. Confirm `HTTP 200` / latency feedback.
2. Open **چت‌بات تحلیل مسابقات (`ChatbotScreen`)**:
   - Run a **Single-Match** query (e.g., *"ترتیب امتیازات، اولین و آخرین امتیازآور، و تغییرات ضرایب این مسابقه را گزارش کن"*).
   - Run the **92-Match Simulation** (`MonitoringSettingsScreen` -> `تولید ۹۲ مسابقه آزمایشی ۸۶–۱۰۰`) and submit a **Multi-Match Batched Query** across all matches; verify batch progress (`1..7`), accurate cross-match statistics, and zero mutation of raw database tables.
