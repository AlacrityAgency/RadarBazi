"""
RadarBazi Windows — Storage Layer (SQLite Archive + Live RAM-only + Windows DPAPI Secrets).
Mirrors the Android Room schema (Contract Articles 7, 10, 11, 13):
  - matches, match_quarters, scoring_events, odds_history, observations,
    monitoring_sessions, ai_providers, chat_messages
  - Append-only scoring events and odds history (never overwrites prior records)
  - API keys encrypted locally via Windows DPAPI (CryptProtectData), never stored in SQLite
"""

from __future__ import annotations

import base64
import ctypes
import ctypes.wintypes
import json
import os
import sqlite3
import threading
import time
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional


APP_DATA_DIR = Path(os.environ.get("LOCALAPPDATA", str(Path.home()))) / "RadarBazi"
APP_DATA_DIR.mkdir(parents=True, exist_ok=True)
ARCHIVE_DB_PATH = APP_DATA_DIR / "radarbazi_archive.db"
SECRETS_FILE = APP_DATA_DIR / "secrets.dpapi.json"
PREFS_FILE = APP_DATA_DIR / "prefs.json"


class _DataBlob(ctypes.Structure):
    _fields_ = [("cbData", ctypes.wintypes.DWORD), ("pbData", ctypes.POINTER(ctypes.c_char))]


def _dpapi_encrypt(plaintext: str) -> str:
    raw = plaintext.encode("utf-8")
    in_blob = _DataBlob(len(raw), ctypes.create_string_buffer(raw, len(raw)))
    out_blob = _DataBlob()
    if not ctypes.windll.crypt32.CryptProtectData(
        ctypes.byref(in_blob), "RadarBaziSecret", None, None, None, 0, ctypes.byref(out_blob)
    ):
        raise OSError("Windows DPAPI CryptProtectData failed")
    try:
        buf = ctypes.string_at(out_blob.pbData, out_blob.cbData)
        return base64.b64encode(buf).decode("ascii")
    finally:
        ctypes.windll.kernel32.LocalFree(out_blob.pbData)


def _dpapi_decrypt(encoded: str) -> str:
    raw = base64.b64decode(encoded.encode("ascii"))
    in_blob = _DataBlob(len(raw), ctypes.create_string_buffer(raw, len(raw)))
    out_blob = _DataBlob()
    if not ctypes.windll.crypt32.CryptUnprotectData(
        ctypes.byref(in_blob), None, None, None, None, 0, ctypes.byref(out_blob)
    ):
        raise OSError("Windows DPAPI CryptUnprotectData failed")
    try:
        return ctypes.string_at(out_blob.pbData, out_blob.cbData).decode("utf-8")
    finally:
        ctypes.windll.kernel32.LocalFree(out_blob.pbData)


class DpapiSecretStore:
    """Encrypts API keys per-Windows-user via native Windows DPAPI."""

    def __init__(self, path: Path = SECRETS_FILE):
        self._path = path
        self._lock = threading.RLock()

    def _read_all(self) -> Dict[str, str]:
        if not self._path.exists():
            return {}
        try:
            return json.loads(self._path.read_text(encoding="utf-8"))
        except Exception:
            return {}

    def _write_all(self, data: Dict[str, str]) -> None:
        self._path.parent.mkdir(parents=True, exist_ok=True)
        self._path.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")

    def save_secret(self, alias: str, plain_value: str) -> None:
        if not alias or not plain_value:
            return
        with self._lock:
            data = self._read_all()
            data[alias] = _dpapi_encrypt(plain_value.strip())
            self._write_all(data)

    def get_secret(self, alias: str) -> Optional[str]:
        if not alias:
            return None
        with self._lock:
            enc = self._read_all().get(alias)
            if not enc:
                return None
            try:
                return _dpapi_decrypt(enc)
            except Exception:
                return None

    def has_secret(self, alias: str) -> bool:
        return bool(self.get_secret(alias))

    def delete_secret(self, alias: str) -> None:
        with self._lock:
            data = self._read_all()
            if alias in data:
                del data[alias]
                self._write_all(data)


def now_time_snapshot() -> Dict[str, Any]:
    wall_ms = int(time.time() * 1000)
    wall_iso = datetime.fromtimestamp(wall_ms / 1000.0, tz=timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.") + f"{wall_ms % 1000:03d}Z"
    mono_ns = time.monotonic_ns()
    return {"wallMs": wall_ms, "wallIso": wall_iso, "monoNs": mono_ns}


def load_optional_default_kaya_key() -> str:
    """
    Reads optional local gitignored build key (`keystore/default_ai.properties` or bundled `_default_ai.json`).
    Never hardcoded in public git source.
    """
    candidates = [
        Path(__file__).resolve().parent / "_bundled_ai_seed.json",
        Path(__file__).resolve().parent.parent / "keystore" / "default_ai.properties",
    ]
    # Also check PyInstaller _MEIPASS bundle directory if frozen
    meipass = getattr(__import__("sys"), "_MEIPASS", None)
    if meipass:
        candidates.insert(0, Path(meipass) / "_bundled_ai_seed.json")

    for path in candidates:
        if not path.exists():
            continue
        try:
            text = path.read_text(encoding="utf-8").strip()
            if path.suffix == ".json":
                key = json.loads(text).get("kayaApiKey", "").strip()
                if key:
                    return key
            else:
                for line in text.splitlines():
                    if line.strip().startswith("kayaApiKey="):
                        key = line.split("=", 1)[1].strip()
                        if key:
                            return key
        except Exception:
            pass
    return ""


SCHEMA_SQL = """
CREATE TABLE IF NOT EXISTS matches (
    match_id TEXT PRIMARY KEY,
    canonical_key TEXT NOT NULL,
    session_id TEXT NOT NULL,
    source_app TEXT NOT NULL,
    title TEXT NOT NULL,
    home_team TEXT NOT NULL,
    away_team TEXT NOT NULL,
    status TEXT NOT NULL,
    current_quarter TEXT NOT NULL,
    home_score INTEGER,
    away_score INTEGER,
    source_reported_date TEXT,
    source_reported_clock TEXT,
    started_wall_ms INTEGER NOT NULL,
    started_wall_iso TEXT NOT NULL,
    started_mono_ns INTEGER NOT NULL,
    last_observed_wall_ms INTEGER NOT NULL,
    last_observed_wall_iso TEXT NOT NULL,
    last_observed_mono_ns INTEGER NOT NULL,
    ended_wall_ms INTEGER,
    ended_wall_iso TEXT,
    ended_mono_ns INTEGER
);

CREATE TABLE IF NOT EXISTS match_quarters (
    id TEXT PRIMARY KEY,
    match_id TEXT NOT NULL,
    quarter TEXT NOT NULL,
    home_quarter_score INTEGER,
    away_quarter_score INTEGER,
    started_wall_ms INTEGER NOT NULL,
    started_wall_iso TEXT NOT NULL,
    started_mono_ns INTEGER NOT NULL,
    last_observed_wall_ms INTEGER NOT NULL,
    last_observed_wall_iso TEXT NOT NULL,
    last_observed_mono_ns INTEGER NOT NULL,
    ended_wall_ms INTEGER,
    ended_wall_iso TEXT,
    ended_mono_ns INTEGER
);

CREATE TABLE IF NOT EXISTS scoring_events (
    event_id TEXT PRIMARY KEY,
    match_id TEXT NOT NULL,
    session_id TEXT NOT NULL,
    quarter TEXT NOT NULL,
    scoring_team_name TEXT NOT NULL,
    team_side TEXT NOT NULL,
    match_minute INTEGER,
    match_second INTEGER,
    points_scored INTEGER,
    home_score_after INTEGER,
    away_score_after INTEGER,
    sequence_index INTEGER NOT NULL,
    observed_wall_ms INTEGER NOT NULL,
    observed_wall_iso TEXT NOT NULL,
    observed_mono_ns INTEGER NOT NULL,
    source_reported_time TEXT,
    raw_source_text TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS odds_history (
    odds_id TEXT PRIMARY KEY,
    match_id TEXT NOT NULL,
    session_id TEXT NOT NULL,
    quarter TEXT NOT NULL,
    market_name TEXT NOT NULL,
    selection_name TEXT NOT NULL,
    odds_value_raw TEXT NOT NULL,
    odds_value_numeric REAL,
    previous_odds_raw TEXT,
    previous_odds_numeric REAL,
    new_odds_raw TEXT NOT NULL,
    new_odds_numeric REAL,
    sequence_index INTEGER NOT NULL,
    observed_wall_ms INTEGER NOT NULL,
    observed_wall_iso TEXT NOT NULL,
    observed_mono_ns INTEGER NOT NULL,
    source_reported_time TEXT
);

CREATE TABLE IF NOT EXISTS observations (
    observation_id TEXT PRIMARY KEY,
    session_id TEXT NOT NULL,
    match_id TEXT,
    quarter TEXT NOT NULL,
    source_method TEXT NOT NULL,
    source_app TEXT NOT NULL,
    raw_text TEXT NOT NULL,
    observed_wall_ms INTEGER NOT NULL,
    observed_wall_iso TEXT NOT NULL,
    observed_mono_ns INTEGER NOT NULL,
    source_reported_time TEXT
);

CREATE TABLE IF NOT EXISTS monitoring_sessions (
    session_id TEXT PRIMARY KEY,
    retention_mode TEXT NOT NULL,
    target_filter TEXT NOT NULL,
    status TEXT NOT NULL,
    started_wall_ms INTEGER NOT NULL,
    started_wall_iso TEXT NOT NULL,
    started_mono_ns INTEGER NOT NULL,
    ended_wall_ms INTEGER,
    ended_wall_iso TEXT
);

CREATE TABLE IF NOT EXISTS chat_messages (
    message_id TEXT PRIMARY KEY,
    role TEXT NOT NULL,
    content TEXT NOT NULL,
    provider_used TEXT,
    batch_count INTEGER DEFAULT 0,
    created_wall_ms INTEGER NOT NULL,
    created_wall_iso TEXT NOT NULL
);
"""

AI_PROVIDERS_SQL = """
CREATE TABLE IF NOT EXISTS ai_providers (
    id TEXT PRIMARY KEY,
    provider_type TEXT NOT NULL,
    display_name TEXT NOT NULL,
    base_url TEXT NOT NULL,
    model_id TEXT NOT NULL,
    endpoint_path TEXT NOT NULL,
    auth_header_name TEXT NOT NULL,
    auth_scheme TEXT NOT NULL,
    temperature REAL NOT NULL DEFAULT 0.1,
    max_tokens INTEGER NOT NULL DEFAULT 4096,
    timeout_seconds INTEGER NOT NULL DEFAULT 60,
    is_enabled INTEGER NOT NULL DEFAULT 1,
    is_default INTEGER NOT NULL DEFAULT 0,
    api_key_alias TEXT NOT NULL
);
"""

DEFAULT_KAYA_ID = "kayaai-deepseek"
DEFAULT_KAYA_ALIAS = "ai_key_kayaai-deepseek"


class RadarBaziStorage:
    """Thread-safe dual-mode storage: Archive (SQLite on disk) vs Live (pure RAM :memory:)."""

    def __init__(self, db_path: Path = ARCHIVE_DB_PATH, prefs_path: Path = PREFS_FILE, secrets: Optional[DpapiSecretStore] = None):
        self._lock = threading.RLock()
        self._db_path = db_path
        self._prefs_path = prefs_path
        self.secrets = secrets or DpapiSecretStore()
        self._prefs = self._load_prefs()

        # Config/providers DB always persisted on disk (never holds page data in LIVE mode!)
        self._meta_conn = sqlite3.connect(str(self._db_path), check_same_thread=False)
        self._meta_conn.row_factory = sqlite3.Row
        self._meta_conn.executescript(SCHEMA_SQL + AI_PROVIDERS_SQL)
        self._meta_conn.commit()

        # Live RAM-only connection (zero disk writes when mode == LIVE!)
        self._live_conn: Optional[sqlite3.Connection] = None
        if self._prefs["retentionMode"] == "LIVE":
            self._init_live_conn()

        self._seed_default_ai_provider()
        self.purge_expired_archive()

    def _init_live_conn(self) -> None:
        self._live_conn = sqlite3.connect(":memory:", check_same_thread=False)
        self._live_conn.row_factory = sqlite3.Row
        self._live_conn.executescript(SCHEMA_SQL)
        self._live_conn.commit()

    def _active_conn(self) -> sqlite3.Connection:
        if self._prefs["retentionMode"] == "LIVE":
            if self._live_conn is None:
                self._init_live_conn()
            return self._live_conn
        return self._meta_conn

    def _load_prefs(self) -> Dict[str, Any]:
        defaults = {
            "themeMode": "DARK",          # DARK | LIGHT | SYSTEM
            "retentionMode": "ARCHIVE",   # ARCHIVE | LIVE
            "archiveRetentionDays": 14,
            "targetWindowFilter": "1xBet",
            "debounceMs": 500,
        }
        if self._prefs_path.exists():
            try:
                loaded = json.loads(self._prefs_path.read_text(encoding="utf-8"))
                defaults.update(loaded)
            except Exception:
                pass
        return defaults

    def _save_prefs(self) -> None:
        self._prefs_path.parent.mkdir(parents=True, exist_ok=True)
        self._prefs_path.write_text(json.dumps(self._prefs, ensure_ascii=False, indent=2), encoding="utf-8")

    def get_prefs(self) -> Dict[str, Any]:
        with self._lock:
            return dict(self._prefs)

    def update_prefs(self, updates: Dict[str, Any]) -> Dict[str, Any]:
        with self._lock:
            prev_mode = self._prefs["retentionMode"]
            for k in ("themeMode", "retentionMode", "archiveRetentionDays", "targetWindowFilter", "debounceMs"):
                if k in updates and updates[k] is not None:
                    self._prefs[k] = updates[k]
            if self._prefs["retentionMode"] == "LIVE" and prev_mode != "LIVE":
                self._init_live_conn()
            elif self._prefs["retentionMode"] == "ARCHIVE" and self._live_conn is not None:
                self._live_conn.close()
                self._live_conn = None
            self._save_prefs()
            return dict(self._prefs)

    def _seed_default_ai_provider(self) -> None:
        with self._lock:
            cur = self._meta_conn.execute("SELECT COUNT(*) FROM ai_providers")
            count = cur.fetchone()[0]
            if count == 0:
                self._meta_conn.execute(
                    """
                    INSERT INTO ai_providers
                    (id, provider_type, display_name, base_url, model_id, endpoint_path,
                     auth_header_name, auth_scheme, temperature, max_tokens, timeout_seconds,
                     is_enabled, is_default, api_key_alias)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        DEFAULT_KAYA_ID,
                        "CUSTOM",
                        "KayaAI — DeepSeek v4.1 Flash",
                        "https://kayaai.ir/api/v1",
                        "deepseek/deepseek-v4.1-flash-1214",
                        "v1/chat/completions",
                        "Authorization",
                        "Bearer",
                        0.1,
                        4096,
                        60,
                        1,
                        1,
                        DEFAULT_KAYA_ALIAS,
                    ),
                )
                self._meta_conn.commit()
            default_key = load_optional_default_kaya_key()
            if default_key and not self.secrets.has_secret(DEFAULT_KAYA_ALIAS):
                self.secrets.save_secret(DEFAULT_KAYA_ALIAS, default_key)

    # ---- AI Providers ----
    def list_ai_providers(self) -> List[Dict[str, Any]]:
        with self._lock:
            rows = self._meta_conn.execute("SELECT * FROM ai_providers ORDER BY is_default DESC, display_name ASC").fetchall()
            result = []
            for r in rows:
                d = dict(r)
                d["isEnabled"] = bool(d.pop("is_enabled"))
                d["isDefault"] = bool(d.pop("is_default"))
                d["providerType"] = d.pop("provider_type")
                d["displayName"] = d.pop("display_name")
                d["baseUrl"] = d.pop("base_url")
                d["modelId"] = d.pop("model_id")
                d["endpointPath"] = d.pop("endpoint_path")
                d["authHeaderName"] = d.pop("auth_header_name")
                d["authScheme"] = d.pop("auth_scheme")
                d["maxTokens"] = d.pop("max_tokens")
                d["timeoutSeconds"] = d.pop("timeout_seconds")
                alias = d.pop("api_key_alias")
                d["apiKeyAlias"] = alias
                secret = self.secrets.get_secret(alias)
                d["hasApiKey"] = bool(secret)
                d["maskedApiKey"] = (secret[:7] + "••••" + secret[-4:]) if (secret and len(secret) > 12) else ("ذخیره‌شده" if secret else "")
                result.append(d)
            return result

    def get_default_active_provider(self) -> Optional[Dict[str, Any]]:
        providers = self.list_ai_providers()
        for p in providers:
            if p["isDefault"] and p["isEnabled"]:
                return p
        for p in providers:
            if p["isEnabled"]:
                return p
        return None

    def upsert_ai_provider(self, payload: Dict[str, Any], plain_api_key: Optional[str] = None) -> Dict[str, Any]:
        with self._lock:
            pid = (payload.get("id") or "").strip() or f"custom-{uuid.uuid4().hex[:8]}"
            alias = (payload.get("apiKeyAlias") or "").strip() or f"ai_key_{pid}"
            is_default = 1 if payload.get("isDefault") else 0
            if is_default:
                self._meta_conn.execute("UPDATE ai_providers SET is_default = 0")
            self._meta_conn.execute(
                """
                INSERT INTO ai_providers
                (id, provider_type, display_name, base_url, model_id, endpoint_path,
                 auth_header_name, auth_scheme, temperature, max_tokens, timeout_seconds,
                 is_enabled, is_default, api_key_alias)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                    provider_type=excluded.provider_type,
                    display_name=excluded.display_name,
                    base_url=excluded.base_url,
                    model_id=excluded.model_id,
                    endpoint_path=excluded.endpoint_path,
                    auth_header_name=excluded.auth_header_name,
                    auth_scheme=excluded.auth_scheme,
                    temperature=excluded.temperature,
                    max_tokens=excluded.max_tokens,
                    timeout_seconds=excluded.timeout_seconds,
                    is_enabled=excluded.is_enabled,
                    is_default=excluded.is_default
                """,
                (
                    pid,
                    (payload.get("providerType") or "CUSTOM").upper(),
                    (payload.get("displayName") or "مدل جدید").strip(),
                    (payload.get("baseUrl") or "https://kayaai.ir/api/v1").strip(),
                    (payload.get("modelId") or "").strip(),
                    (payload.get("endpointPath") or "v1/chat/completions").strip(),
                    (payload.get("authHeaderName") or "Authorization").strip(),
                    (payload.get("authScheme") if payload.get("authScheme") is not None else "Bearer").strip(),
                    float(payload.get("temperature", 0.1)),
                    int(payload.get("maxTokens", 4096)),
                    int(payload.get("timeoutSeconds", 60)),
                    1 if payload.get("isEnabled", True) else 0,
                    is_default,
                    alias,
                ),
            )
            self._meta_conn.commit()
            if plain_api_key and plain_api_key.strip():
                self.secrets.save_secret(alias, plain_api_key.strip())
            return next(p for p in self.list_ai_providers() if p["id"] == pid)

    def set_default_provider(self, provider_id: str) -> None:
        with self._lock:
            self._meta_conn.execute("UPDATE ai_providers SET is_default = 0")
            self._meta_conn.execute("UPDATE ai_providers SET is_default = 1, is_enabled = 1 WHERE id = ?", (provider_id,))
            self._meta_conn.commit()

    def delete_ai_provider(self, provider_id: str) -> None:
        with self._lock:
            row = self._meta_conn.execute("SELECT api_key_alias FROM ai_providers WHERE id = ?", (provider_id,)).fetchone()
            if row:
                self.secrets.delete_secret(row["api_key_alias"])
            self._meta_conn.execute("DELETE FROM ai_providers WHERE id = ?", (provider_id,))
            self._meta_conn.commit()

    # ---- Matches, Quarters, Scoring Events, Odds History ----
    def get_all_matches(self) -> List[Dict[str, Any]]:
        with self._lock:
            conn = self._active_conn()
            rows = conn.execute("SELECT * FROM matches ORDER BY last_observed_wall_ms DESC").fetchall()
            out = []
            for r in rows:
                mid = r["match_id"]
                ev_cnt = conn.execute("SELECT COUNT(*) FROM scoring_events WHERE match_id = ?", (mid,)).fetchone()[0]
                od_cnt = conn.execute("SELECT COUNT(*) FROM odds_history WHERE match_id = ?", (mid,)).fetchone()[0]
                qs = [dict(q) for q in conn.execute("SELECT * FROM match_quarters WHERE match_id = ? ORDER BY quarter ASC", (mid,)).fetchall()]
                item = dict(r)
                item["scoringEventCount"] = ev_cnt
                item["oddsChangeCount"] = od_cnt
                item["quarters"] = qs
                out.append(item)
            return out

    def get_match_detail(self, match_id: str) -> Optional[Dict[str, Any]]:
        with self._lock:
            conn = self._active_conn()
            m = conn.execute("SELECT * FROM matches WHERE match_id = ?", (match_id,)).fetchone()
            if not m:
                return None
            quarters = [dict(q) for q in conn.execute("SELECT * FROM match_quarters WHERE match_id = ? ORDER BY quarter ASC", (match_id,)).fetchall()]
            events = [dict(e) for e in conn.execute("SELECT * FROM scoring_events WHERE match_id = ? ORDER BY sequence_index ASC", (match_id,)).fetchall()]
            odds = [dict(o) for o in conn.execute("SELECT * FROM odds_history WHERE match_id = ? ORDER BY sequence_index ASC", (match_id,)).fetchall()]
            return {
                "match": dict(m),
                "quarters": quarters,
                "scoringEvents": events,
                "oddsHistory": odds,
            }

    def get_stats_summary(self) -> Dict[str, Any]:
        with self._lock:
            conn = self._active_conn()
            return {
                "matches": conn.execute("SELECT COUNT(*) FROM matches").fetchone()[0],
                "scoringEvents": conn.execute("SELECT COUNT(*) FROM scoring_events").fetchone()[0],
                "oddsHistory": conn.execute("SELECT COUNT(*) FROM odds_history").fetchone()[0],
                "observations": conn.execute("SELECT COUNT(*) FROM observations").fetchone()[0],
            }

    def upsert_match(self, rec: Dict[str, Any]) -> None:
        with self._lock:
            conn = self._active_conn()
            conn.execute(
                """
                INSERT INTO matches (
                    match_id, canonical_key, session_id, source_app, title,
                    home_team, away_team, status, current_quarter, home_score, away_score,
                    source_reported_date, source_reported_clock,
                    started_wall_ms, started_wall_iso, started_mono_ns,
                    last_observed_wall_ms, last_observed_wall_iso, last_observed_mono_ns,
                    ended_wall_ms, ended_wall_iso, ended_mono_ns
                ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(match_id) DO UPDATE SET
                    title=excluded.title,
                    status=excluded.status,
                    current_quarter=excluded.current_quarter,
                    home_score=excluded.home_score,
                    away_score=excluded.away_score,
                    source_reported_date=excluded.source_reported_date,
                    source_reported_clock=excluded.source_reported_clock,
                    last_observed_wall_ms=excluded.last_observed_wall_ms,
                    last_observed_wall_iso=excluded.last_observed_wall_iso,
                    last_observed_mono_ns=excluded.last_observed_mono_ns,
                    ended_wall_ms=excluded.ended_wall_ms,
                    ended_wall_iso=excluded.ended_wall_iso,
                    ended_mono_ns=excluded.ended_mono_ns
                """,
                (
                    rec["match_id"], rec["canonical_key"], rec["session_id"], rec["source_app"], rec["title"],
                    rec["home_team"], rec["away_team"], rec["status"], rec["current_quarter"],
                    rec.get("home_score"), rec.get("away_score"),
                    rec.get("source_reported_date"), rec.get("source_reported_clock"),
                    rec["started_wall_ms"], rec["started_wall_iso"], rec["started_mono_ns"],
                    rec["last_observed_wall_ms"], rec["last_observed_wall_iso"], rec["last_observed_mono_ns"],
                    rec.get("ended_wall_ms"), rec.get("ended_wall_iso"), rec.get("ended_mono_ns"),
                ),
            )
            conn.commit()

    def upsert_quarter(self, rec: Dict[str, Any]) -> None:
        with self._lock:
            conn = self._active_conn()
            conn.execute(
                """
                INSERT INTO match_quarters (
                    id, match_id, quarter, home_quarter_score, away_quarter_score,
                    started_wall_ms, started_wall_iso, started_mono_ns,
                    last_observed_wall_ms, last_observed_wall_iso, last_observed_mono_ns,
                    ended_wall_ms, ended_wall_iso, ended_mono_ns
                ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                ON CONFLICT(id) DO UPDATE SET
                    home_quarter_score=excluded.home_quarter_score,
                    away_quarter_score=excluded.away_quarter_score,
                    last_observed_wall_ms=excluded.last_observed_wall_ms,
                    last_observed_wall_iso=excluded.last_observed_wall_iso,
                    last_observed_mono_ns=excluded.last_observed_mono_ns,
                    ended_wall_ms=excluded.ended_wall_ms,
                    ended_wall_iso=excluded.ended_wall_iso,
                    ended_mono_ns=excluded.ended_mono_ns
                """,
                (
                    rec["id"], rec["match_id"], rec["quarter"],
                    rec.get("home_quarter_score"), rec.get("away_quarter_score"),
                    rec["started_wall_ms"], rec["started_wall_iso"], rec["started_mono_ns"],
                    rec["last_observed_wall_ms"], rec["last_observed_wall_iso"], rec["last_observed_mono_ns"],
                    rec.get("ended_wall_ms"), rec.get("ended_wall_iso"), rec.get("ended_mono_ns"),
                ),
            )
            conn.commit()

    def append_scoring_event(self, rec: Dict[str, Any]) -> None:
        with self._lock:
            conn = self._active_conn()
            conn.execute(
                """
                INSERT OR IGNORE INTO scoring_events (
                    event_id, match_id, session_id, quarter, scoring_team_name, team_side,
                    match_minute, match_second, points_scored, home_score_after, away_score_after,
                    sequence_index, observed_wall_ms, observed_wall_iso, observed_mono_ns,
                    source_reported_time, raw_source_text
                ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                (
                    rec["event_id"], rec["match_id"], rec["session_id"], rec["quarter"],
                    rec["scoring_team_name"], rec["team_side"],
                    rec.get("match_minute"), rec.get("match_second"), rec.get("points_scored"),
                    rec.get("home_score_after"), rec.get("away_score_after"),
                    rec["sequence_index"], rec["observed_wall_ms"], rec["observed_wall_iso"], rec["observed_mono_ns"],
                    rec.get("source_reported_time"), rec["raw_source_text"],
                ),
            )
            conn.commit()

    def get_latest_odds(self, match_id: str, quarter: str, market_name: str, selection_name: str) -> Optional[Dict[str, Any]]:
        with self._lock:
            conn = self._active_conn()
            row = conn.execute(
                """
                SELECT * FROM odds_history
                WHERE match_id = ? AND quarter = ? AND market_name = ? AND selection_name = ?
                ORDER BY sequence_index DESC LIMIT 1
                """,
                (match_id, quarter, market_name, selection_name),
            ).fetchone()
            return dict(row) if row else None

    def append_odds(self, rec: Dict[str, Any]) -> None:
        with self._lock:
            conn = self._active_conn()
            conn.execute(
                """
                INSERT OR IGNORE INTO odds_history (
                    odds_id, match_id, session_id, quarter, market_name, selection_name,
                    odds_value_raw, odds_value_numeric, previous_odds_raw, previous_odds_numeric,
                    new_odds_raw, new_odds_numeric, sequence_index,
                    observed_wall_ms, observed_wall_iso, observed_mono_ns, source_reported_time
                ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """,
                (
                    rec["odds_id"], rec["match_id"], rec["session_id"], rec["quarter"],
                    rec["market_name"], rec["selection_name"],
                    rec["odds_value_raw"], rec.get("odds_value_numeric"),
                    rec.get("previous_odds_raw"), rec.get("previous_odds_numeric"),
                    rec["new_odds_raw"], rec.get("new_odds_numeric"),
                    rec["sequence_index"], rec["observed_wall_ms"], rec["observed_wall_iso"], rec["observed_mono_ns"],
                    rec.get("source_reported_time"),
                ),
            )
            conn.commit()

    def append_observation(self, rec: Dict[str, Any]) -> None:
        with self._lock:
            conn = self._active_conn()
            conn.execute(
                """
                INSERT OR IGNORE INTO observations (
                    observation_id, session_id, match_id, quarter, source_method, source_app,
                    raw_text, observed_wall_ms, observed_wall_iso, observed_mono_ns, source_reported_time
                ) VALUES (?,?,?,?,?,?,?,?,?,?,?)
                """,
                (
                    rec["observation_id"], rec["session_id"], rec.get("match_id"), rec["quarter"],
                    rec["source_method"], rec["source_app"], rec["raw_text"],
                    rec["observed_wall_ms"], rec["observed_wall_iso"], rec["observed_mono_ns"],
                    rec.get("source_reported_time"),
                ),
            )
            conn.commit()

    def delete_match(self, match_id: str) -> None:
        with self._lock:
            conn = self._active_conn()
            for tbl in ("matches", "match_quarters", "scoring_events", "odds_history", "observations"):
                conn.execute(f"DELETE FROM {tbl} WHERE match_id = ?", (match_id,))
            conn.commit()

    def delete_all_monitoring_data(self) -> None:
        with self._lock:
            conn = self._active_conn()
            for tbl in ("matches", "match_quarters", "scoring_events", "odds_history", "observations", "monitoring_sessions"):
                conn.execute(f"DELETE FROM {tbl}")
            conn.commit()

    def purge_expired_archive(self) -> int:
        with self._lock:
            days = int(self._prefs.get("archiveRetentionDays", 14))
            cutoff_ms = int((time.time() - days * 86400) * 1000)
            old_ids = [r[0] for r in self._meta_conn.execute("SELECT match_id FROM matches WHERE last_observed_wall_ms < ?", (cutoff_ms,)).fetchall()]
            for mid in old_ids:
                for tbl in ("matches", "match_quarters", "scoring_events", "odds_history", "observations"):
                    self._meta_conn.execute(f"DELETE FROM {tbl} WHERE match_id = ?", (mid,))
            self._meta_conn.commit()
            return len(old_ids)

    # ---- Chat Messages ----
    def list_chat_messages(self) -> List[Dict[str, Any]]:
        with self._lock:
            conn = self._active_conn()
            rows = conn.execute("SELECT * FROM chat_messages ORDER BY created_wall_ms ASC").fetchall()
            return [dict(r) for r in rows]

    def append_chat_message(self, role: str, content: str, provider_used: Optional[str] = None, batch_count: int = 0) -> Dict[str, Any]:
        with self._lock:
            now = now_time_snapshot()
            rec = {
                "message_id": str(uuid.uuid4()),
                "role": role,
                "content": content,
                "provider_used": provider_used,
                "batch_count": batch_count,
                "created_wall_ms": now["wallMs"],
                "created_wall_iso": now["wallIso"],
            }
            conn = self._active_conn()
            conn.execute(
                """
                INSERT INTO chat_messages (message_id, role, content, provider_used, batch_count, created_wall_ms, created_wall_iso)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                (rec["message_id"], role, content, provider_used, batch_count, now["wallMs"], now["wallIso"]),
            )
            conn.commit()
            return rec

    def clear_chat_messages(self) -> None:
        with self._lock:
            conn = self._active_conn()
            conn.execute("DELETE FROM chat_messages")
            conn.commit()

    # ---- JSON Import (Android RadarBazi JSON compatible!) & Export ----
    def export_json(self, match_id: Optional[str] = None) -> str:
        with self._lock:
            if match_id:
                detail = self.get_match_detail(match_id)
                matches_payload = [detail] if detail else []
            else:
                matches_payload = [self.get_match_detail(m["match_id"]) for m in self.get_all_matches()]
            payload = {
                "app": "RadarBazi-Windows",
                "exportedAtIso": now_time_snapshot()["wallIso"],
                "matches": [m for m in matches_payload if m],
            }
            return json.dumps(payload, ensure_ascii=False, indent=2)

    def import_android_or_windows_json(self, raw_json: str) -> int:
        """Imports RadarBazi JSON exported from either Android APK or Windows app."""
        data = json.loads(raw_json)
        items = data.get("matches") if isinstance(data, dict) else (data if isinstance(data, list) else [])
        if isinstance(data, dict) and "match" in data and not items:
            items = [data]

        imported = 0
        now = now_time_snapshot()
        for entry in items:
            m = entry.get("match") or entry
            mid = m.get("matchId") or m.get("match_id") or str(uuid.uuid4())
            self.upsert_match({
                "match_id": mid,
                "canonical_key": m.get("canonicalMatchKey") or m.get("canonical_key") or mid,
                "session_id": m.get("sessionId") or m.get("session_id") or "imported",
                "source_app": m.get("packageName") or m.get("source_app") or "imported-json",
                "title": m.get("title") or f"{m.get('homeTeamName') or m.get('home_team', '')} - {m.get('awayTeamName') or m.get('away_team', '')}",
                "home_team": m.get("homeTeamName") or m.get("home_team") or "میزبان",
                "away_team": m.get("awayTeamName") or m.get("away_team") or "میهمان",
                "status": m.get("status") or "UNKNOWN",
                "current_quarter": m.get("currentQuarter") or m.get("current_quarter") or "UNKNOWN",
                "home_score": m.get("homeScore") if "homeScore" in m else m.get("home_score"),
                "away_score": m.get("awayScore") if "awayScore" in m else m.get("away_score"),
                "source_reported_date": m.get("sourceReportedDate") or m.get("source_reported_date"),
                "source_reported_clock": m.get("sourceReportedClock") or m.get("source_reported_clock"),
                "started_wall_ms": m.get("startedWallMs") or m.get("started_wall_ms") or now["wallMs"],
                "started_wall_iso": m.get("startedWallIso") or m.get("started_wall_iso") or now["wallIso"],
                "started_mono_ns": m.get("startedMonoNs") or m.get("started_mono_ns") or now["monoNs"],
                "last_observed_wall_ms": m.get("lastObservedWallMs") or m.get("last_observed_wall_ms") or now["wallMs"],
                "last_observed_wall_iso": m.get("lastObservedWallIso") or m.get("last_observed_wall_iso") or now["wallIso"],
                "last_observed_mono_ns": m.get("lastObservedMonoNs") or m.get("last_observed_mono_ns") or now["monoNs"],
                "ended_wall_ms": m.get("endedWallMs") if "endedWallMs" in m else m.get("ended_wall_ms"),
                "ended_wall_iso": m.get("endedWallIso") if "endedWallIso" in m else m.get("ended_wall_iso"),
                "ended_mono_ns": m.get("endedMonoNs") if "endedMonoNs" in m else m.get("ended_mono_ns"),
            })
            for q in (entry.get("quarters") or entry.get("quarterSummaries") or []):
                qname = q.get("quarter") or "UNKNOWN"
                self.upsert_quarter({
                    "id": q.get("id") or f"{mid}::{qname}",
                    "match_id": mid,
                    "quarter": qname,
                    "home_quarter_score": q.get("homeQuarterScore") if "homeQuarterScore" in q else q.get("home_quarter_score"),
                    "away_quarter_score": q.get("awayQuarterScore") if "awayQuarterScore" in q else q.get("away_quarter_score"),
                    "started_wall_ms": q.get("startedWallMs") or q.get("started_wall_ms") or now["wallMs"],
                    "started_wall_iso": q.get("startedWallIso") or q.get("started_wall_iso") or now["wallIso"],
                    "started_mono_ns": q.get("startedMonoNs") or q.get("started_mono_ns") or now["monoNs"],
                    "last_observed_wall_ms": q.get("lastObservedWallMs") or q.get("last_observed_wall_ms") or now["wallMs"],
                    "last_observed_wall_iso": q.get("lastObservedWallIso") or q.get("last_observed_wall_iso") or now["wallIso"],
                    "last_observed_mono_ns": q.get("lastObservedMonoNs") or q.get("last_observed_mono_ns") or now["monoNs"],
                    "ended_wall_ms": q.get("endedWallMs") if "endedWallMs" in q else q.get("ended_wall_ms"),
                    "ended_wall_iso": q.get("endedWallIso") if "endedWallIso" in q else q.get("ended_wall_iso"),
                    "ended_mono_ns": q.get("endedMonoNs") if "endedMonoNs" in q else q.get("ended_mono_ns"),
                })
            for idx, ev in enumerate(entry.get("scoringEvents") or [], start=1):
                self.append_scoring_event({
                    "event_id": ev.get("eventId") or ev.get("event_id") or str(uuid.uuid4()),
                    "match_id": mid,
                    "session_id": ev.get("sessionId") or ev.get("session_id") or "imported",
                    "quarter": ev.get("quarter") or "UNKNOWN",
                    "scoring_team_name": ev.get("scoringTeamName") or ev.get("scoring_team_name") or "نامشخص",
                    "team_side": ev.get("teamSide") or ev.get("team_side") or "UNKNOWN",
                    "match_minute": ev.get("matchMinute") if "matchMinute" in ev else ev.get("match_minute"),
                    "match_second": ev.get("matchSecond") if "matchSecond" in ev else ev.get("match_second"),
                    "points_scored": ev.get("pointsScored") if "pointsScored" in ev else ev.get("points_scored"),
                    "home_score_after": ev.get("homeScoreAfter") if "homeScoreAfter" in ev else ev.get("home_score_after"),
                    "away_score_after": ev.get("awayScoreAfter") if "awayScoreAfter" in ev else ev.get("away_score_after"),
                    "sequence_index": ev.get("sequenceIndex") or ev.get("sequence_index") or idx,
                    "observed_wall_ms": ev.get("observedWallMs") or ev.get("observed_wall_ms") or now["wallMs"],
                    "observed_wall_iso": ev.get("observedWallIso") or ev.get("observed_wall_iso") or now["wallIso"],
                    "observed_mono_ns": ev.get("observedMonoNs") or ev.get("observed_mono_ns") or now["monoNs"],
                    "source_reported_time": ev.get("sourceReportedTime") or ev.get("source_reported_time"),
                    "raw_source_text": ev.get("rawSourceText") or ev.get("raw_source_text") or "",
                })
            for idx, od in enumerate(entry.get("oddsHistory") or [], start=1):
                self.append_odds({
                    "odds_id": od.get("oddsId") or od.get("odds_id") or str(uuid.uuid4()),
                    "match_id": mid,
                    "session_id": od.get("sessionId") or od.get("session_id") or "imported",
                    "quarter": od.get("quarter") or "OVERALL",
                    "market_name": od.get("marketName") or od.get("market_name") or "ضریب",
                    "selection_name": od.get("selectionName") or od.get("selection_name") or "",
                    "odds_value_raw": str(od.get("oddsValueRaw") or od.get("odds_value_raw") or ""),
                    "odds_value_numeric": od.get("oddsValueNumeric") if "oddsValueNumeric" in od else od.get("odds_value_numeric"),
                    "previous_odds_raw": od.get("previousOddsRaw") if "previousOddsRaw" in od else od.get("previous_odds_raw"),
                    "previous_odds_numeric": od.get("previousOddsNumeric") if "previousOddsNumeric" in od else od.get("previous_odds_numeric"),
                    "new_odds_raw": str(od.get("newOddsRaw") or od.get("new_odds_raw") or od.get("oddsValueRaw") or ""),
                    "new_odds_numeric": od.get("newOddsNumeric") if "newOddsNumeric" in od else od.get("new_odds_numeric"),
                    "sequence_index": od.get("sequenceIndex") or od.get("sequence_index") or idx,
                    "observed_wall_ms": od.get("observedWallMs") or od.get("observed_wall_ms") or now["wallMs"],
                    "observed_wall_iso": od.get("observedWallIso") or od.get("observed_wall_iso") or now["wallIso"],
                    "observed_mono_ns": od.get("observedMonoNs") or od.get("observed_mono_ns") or now["monoNs"],
                    "source_reported_time": od.get("sourceReportedTime") or od.get("source_reported_time"),
                })
            imported += 1
        return imported
