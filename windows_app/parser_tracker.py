"""
RadarBazi Windows — 1xBet Live Screen Parser, Sequential Match Tracker & Paired Market Table Builder.
Faithful port of the battle-tested Android v1.0.10/v1.1.0 extraction engine:
  - Persian & English 1xBet support
  - Closed-markets late-Q4 banner pruning (never loses 46:15..48:00 clock or leaks recommended cards)
  - Standalone "Similar events / رویدادهای مشابه" list page rejection
  - Strict monotonic quarter locking (Q1..Q4), closed-quarter freeze, delta +1..+4 scoring events
  - 2-column paired market table builder (Team 1 LEFT vs Team 2 RIGHT, matching 1xBet)
"""

from __future__ import annotations

import hashlib
import re
import threading
import uuid
from typing import Any, Dict, List, Optional, Tuple

from storage import RadarBaziStorage, now_time_snapshot


BIDI_RE = re.compile(r"[\u200e\u200f\u202a-\u202e\u2066-\u2069\ufeff]")
PERSIAN_DIGITS = str.maketrans("۰۱۲۳۴۵۶۷۸۹٠١٢٣٤٥٦٧٨٩٫", "01234567890123456789.")
QUARTER_PAREN_RE = re.compile(r"\(\s*(\d{1,3}\s*[-:–]\s*\d{1,3}(?:\s*,\s*\d{1,3}\s*[-:–]\s*\d{1,3}){0,4})\s*\)")
SCORE_PAIR_RE = re.compile(r"^(\d{1,3})\s*[-:–]\s*(\d{1,3})$")
CLOCK_RE = re.compile(r"(?<!\d)(\d{1,2})\s*:\s*(\d{2})(?!\d)")
STANDALONE_ODDS_RE = re.compile(r"^\d{1,3}(?:\.\d{1,3})?$")

HANDICAP_EN_RE = re.compile(r"^[12]\s*\([+\-]?\d+(?:\.\d+)?\)$")
HANDICAP_FA_RE = re.compile(r"^هندیکپ\s*(?:\([+\-]?\d+(?:\.\d+)?\)\s*تیم\s*[12]|[12]\s*\([+\-]?\d+(?:\.\d+)?\))$")
TOTAL_EN_RE = re.compile(r"^(?:(?:Over|Under|Total\s+Over|Total\s+Under)\s*\(?\d+(?:\.\d+)?\)?|\(?\d+(?:\.\d+)?\)?\s*(?:Over|Under))$", re.I)
TOTAL_FA_RE = re.compile(r"^(?:بیشتر|کمتر)\s+از\s*\(\d+(?:\.\d+)?\)(?:\s*است)?$")
OUTCOME_EN_RE = re.compile(r"^(?:W1|W2|X|1X|2X|12)$", re.I)
OUTCOME_FA_RE = re.compile(r"^(?:برد\s+تیم\s+[12]|مساوی|برد\s+تیم\s+[12]\s+یا\s+(?:مساوی|تیم\s+[12]))$")

GENERIC_UI = {
    "all markets", "popular", "total", "handicap", "points", "special", "players",
    "including overtime", "overtime", "regular time", "1st half", "2nd half", "team wins",
    "1x2", "1x2 in regular time", "favorites", "bet slip", "history", "menu", "live",
    "همه بازارها", "محبوب ها", "محبوب‌ها", "مجموع", "هندیکپ", "امتیازات", "بازیکنان",
    "شا مل وقت اضافه", "شامل وقت اضافه", "وقت اضافه", "1 نیمه", "2 نیمه", "تیم برنده",
    "نتیجه در زمان اصلی", "نتیجه", "دابل شانس", "مشهور", "برگه شرط", "تاریخچه", "منو", "زنده", "به پایان رسید",
}


def clean_line(s: str) -> str:
    return BIDI_RE.sub("", s).replace("ي", "ی").replace("ك", "ک").strip()


def norm_num(s: str) -> str:
    return clean_line(s).translate(PERSIAN_DIGITS)


def _is_closed_markets_banner(norm_lower: str) -> bool:
    return any(
        kw in norm_lower
        for kw in (
            "شرط های در دسترسی ندارید", "شرط‌های در دسترسی ندارید", "رویدادهای دیگری را انتخاب",
            "مورد علاقه شما باشند", "no bets available", "no available bets", "selected other events",
            "might interest you", "may interest you", "similar events", "رویدادهای مشابه",
        )
    )


def _detect_market_header(line: str) -> Optional[str]:
    low = norm_num(line).lower()
    mapping = {
        "handicap": "Handicap", "هندیکپ": "هندیکپ",
        "total": "Total", "مجموع": "مجموع",
        "total 1": "Total 1", "مجموع تیم 1": "مجموع تیم 1",
        "total 2": "Total 2", "مجموع تیم 2": "مجموع تیم 2",
        "team wins": "Team Wins", "تیم برنده": "تیم برنده",
        "1x2": "1X2", "1x2 in regular time": "1X2 In Regular Time",
        "نتیجه در زمان اصلی": "نتیجه در زمان اصلی", "نتیجه": "نتیجه",
        "double chance": "Double Chance", "دابل شانس": "دابل شانس",
    }
    return mapping.get(low)


def _is_selection_token(line: str) -> bool:
    n = norm_num(line)
    return bool(
        HANDICAP_EN_RE.match(n) or HANDICAP_FA_RE.match(n)
        or TOTAL_EN_RE.match(n) or TOTAL_FA_RE.match(n)
        or OUTCOME_EN_RE.match(n) or OUTCOME_FA_RE.match(n)
    )


def _infer_quarter_from_clock(minute: int, second: int) -> str:
    sec = minute * 60 + second
    if sec <= 12 * 60:
        return "Q1"
    if sec <= 24 * 60:
        return "Q2"
    if sec <= 36 * 60:
        return "Q3"
    return "Q4"


def _quarter_rank(q: str) -> int:
    return {"Q1": 1, "Q2": 2, "Q3": 3, "Q4": 4}.get(q, 0)


def parse_1xbet_lines(raw_lines: List[str], source_app: str = "Windows UIA") -> Optional[Dict[str, Any]]:
    cleaned = [clean_line(x) for x in raw_lines if clean_line(x)]
    if not cleaned:
        return None

    # Skip standalone "Similar events / رویدادهای مشابه" list screens
    if any(norm_num(l).lower() in ("similar events", "رویدادهای مشابه", "live events", "رویدادهای زنده") for l in cleaned[:3]):
        return None

    # Prune at embedded closed-markets recommendation banner (idx >= 5)
    lines = cleaned
    for idx, line in enumerate(cleaned):
        low = norm_num(line).lower()
        if idx >= 5 and _is_closed_markets_banner(low):
            lines = cleaned[:idx]
            break

    # Extract elapsed clock (inline or split 3-node: "زمان سپری شده:", "46", ":", "29")
    match_min, match_sec, source_clock = None, None, None
    clock_indices = set()
    for idx, line in enumerate(lines):
        low = norm_num(line).lower()
        if "time elapsed" in low or "زمان سپری" in low:
            m = CLOCK_RE.search(low)
            if m:
                match_min, match_sec = int(m.group(1)), int(m.group(2))
                source_clock = f"{match_min:02d}:{match_sec:02d}"
                clock_indices.add(idx)
                break
            if idx + 1 < len(lines):
                m2 = CLOCK_RE.search(norm_num(lines[idx + 1]))
                if m2:
                    match_min, match_sec = int(m2.group(1)), int(m2.group(2))
                    source_clock = f"{match_min:02d}:{match_sec:02d}"
                    clock_indices.update({idx, idx + 1})
                    break
            if idx + 3 < len(lines):
                a, sep, b = norm_num(lines[idx + 1]), lines[idx + 2].strip(), norm_num(lines[idx + 3])
                if sep == ":" and a.isdigit() and b.isdigit() and len(b) == 2:
                    match_min, match_sec = int(a), int(b)
                    source_clock = f"{match_min:02d}:{match_sec:02d}"
                    clock_indices.update({idx, idx + 1, idx + 2, idx + 3})
                    break

    # Extract total score & flanking teams
    home_score, away_score, score_idx = None, None, -1
    for idx, line in enumerate(lines):
        if idx in clock_indices:
            continue
        m = SCORE_PAIR_RE.match(norm_num(line))
        if m:
            home_score, away_score = int(m.group(1)), int(m.group(2))
            score_idx = idx
            break
    if score_idx < 0:
        # Split score: "105", ":", "128"
        for idx in range(len(lines) - 2):
            if idx in clock_indices:
                continue
            a, sep, b = norm_num(lines[idx]), lines[idx + 1].strip(), norm_num(lines[idx + 2])
            if sep in (":", "-") and a.isdigit() and b.isdigit() and int(a) <= 250 and int(b) <= 250:
                home_score, away_score, score_idx = int(a), int(b), idx
                break

    def is_team_candidate(s: str) -> bool:
        n = norm_num(s).lower()
        if len(s) < 2 or len(s) > 56 or n in GENERIC_UI:
            return False
        if _detect_market_header(s) or _is_selection_token(s):
            return False
        if re.match(r"^[\d\s:.\-+()/]+$", n):
            return False
        if n.startswith(("basketball.", "بسکتبال.", "time elapsed", "زمان سپری", "including overtime", "شا مل وقت")):
            return False
        return bool(re.search(r"[A-Za-z\u0600-\u06FF]{2,}", s))

    home_team, away_team = None, None
    if score_idx >= 0:
        for i in range(score_idx - 1, max(-1, score_idx - 6), -1):
            if i not in clock_indices and is_team_candidate(lines[i]):
                home_team = lines[i]
                break
        for i in range(score_idx + 1, min(len(lines), score_idx + 8)):
            if i not in clock_indices and is_team_candidate(lines[i]) and lines[i] != home_team:
                away_team = lines[i]
                break

    # Explicit quarter scores from "(23-35, 32-28, 22-32, 28-33)"
    explicit_quarters: Dict[str, Tuple[int, int]] = {}
    for line in lines:
        m = QUARTER_PAREN_RE.search(norm_num(line))
        if m:
            pairs = [p.strip() for p in m.group(1).split(",")]
            if len(pairs) >= 2 or any(k in norm_num(line).lower() for k in ("quarter", "کوارتر", "overtime", "وقت اضافه")):
                for q_idx, tok in enumerate(pairs[:4]):
                    sm = SCORE_PAIR_RE.match(tok)
                    if sm:
                        explicit_quarters[f"Q{q_idx + 1}"] = (int(sm.group(1)), int(sm.group(2)))
                break

    # Status (FINISHED overrides IN_PROGRESS!)
    status = "UNKNOWN"
    for line in lines:
        low = norm_num(line).lower()
        if any(k in low for k in ("به پایان رسید", "پایان یافته", "پایان یافت", "finished", "ended", "game over", "final")):
            status = "FINISHED"
            break
        if status == "UNKNOWN" and any(k in low for k in ("time elapsed", "زمان سپری", "live", "زنده", "quarter", "کوارتر")):
            status = "IN_PROGRESS"

    quarter = "UNKNOWN"
    if match_min is not None:
        quarter = _infer_quarter_from_clock(match_min, match_sec or 0)
    if explicit_quarters:
        highest_q = max(explicit_quarters.keys(), key=_quarter_rank)
        if _quarter_rank(highest_q) > _quarter_rank(quarter):
            quarter = highest_q

    # Title
    title = next((l for l in lines[:4] if l not in (home_team, away_team) and len(l) >= 5), None)
    if not title and home_team and away_team:
        title = f"{home_team} - {away_team}"

    # Odds entries
    odds_entries: List[Dict[str, Any]] = []
    cur_market = None
    i = 0
    while i < len(lines):
        hdr = _detect_market_header(lines[i])
        if hdr:
            cur_market = hdr
            i += 1
            continue
        if i + 1 < len(lines) and _is_selection_token(lines[i]):
            nxt = norm_num(lines[i + 1])
            if STANDALONE_ODDS_RE.match(nxt):
                val = float(nxt)
                if 1.001 <= val <= 500.0:
                    eff_market = cur_market
                    n_sel = norm_num(lines[i])
                    if HANDICAP_FA_RE.match(n_sel):
                        eff_market = "هندیکپ"
                    elif HANDICAP_EN_RE.match(n_sel):
                        eff_market = "Handicap"
                    elif TOTAL_FA_RE.match(n_sel) and eff_market not in ("مجموع تیم 1", "مجموع تیم 2"):
                        eff_market = "مجموع"
                    elif TOTAL_EN_RE.match(n_sel) and eff_market not in ("Total 1", "Total 2"):
                        eff_market = "Total"
                    elif OUTCOME_FA_RE.match(n_sel) and not eff_market:
                        eff_market = "تیم برنده"
                    elif OUTCOME_EN_RE.match(n_sel) and not eff_market:
                        eff_market = "Team Wins"
                    if eff_market:
                        odds_entries.append({
                            "market_name": eff_market,
                            "selection_name": lines[i],
                            "odds_value_raw": nxt,
                            "odds_value_numeric": val,
                            "quarter": "OVERALL",
                        })
                    i += 2
                    continue
        i += 1

    if not home_team or not away_team:
        return None

    return {
        "source_app": source_app,
        "title": title or f"{home_team} - {away_team}",
        "home_team": home_team,
        "away_team": away_team,
        "home_score": home_score,
        "away_score": away_score,
        "quarter": quarter,
        "status": status,
        "source_reported_clock": source_clock,
        "match_minute": match_min,
        "match_second": match_sec,
        "explicit_quarters": explicit_quarters,
        "odds_entries": odds_entries,
        "raw_text": "\n".join(lines),
    }


class WindowsMatchTracker:
    """Sequential match tracker preserving independent append-only files per match."""

    def __init__(self, storage: RadarBaziStorage):
        self.storage = storage
        self._lock = threading.RLock()
        self._state: Dict[str, Dict[str, Any]] = {}
        self.session_id = str(uuid.uuid4())

    def reset_cache(self) -> None:
        with self._lock:
            self._state.clear()

    def ingest_lines(self, raw_lines: List[str], source_app: str = "Windows UIA") -> Optional[Dict[str, Any]]:
        parsed = parse_1xbet_lines(raw_lines, source_app)
        if not parsed:
            return None
        return self.ingest_parsed(parsed)

    def ingest_parsed(self, parsed: Dict[str, Any]) -> Dict[str, Any]:
        with self._lock:
            now = now_time_snapshot()
            canon = f"{norm_num(parsed['home_team']).lower()}::{norm_num(parsed['away_team']).lower()}"
            match_id = str(uuid.UUID(hashlib.md5(canon.encode("utf-8")).hexdigest()))

            st = self._state.get(match_id)
            if st is None:
                existing = self.storage.get_match_detail(match_id)
                if existing:
                    m = existing["match"]
                    st = {
                        "home_score": m.get("home_score"),
                        "away_score": m.get("away_score"),
                        "quarter": m.get("current_quarter", "UNKNOWN"),
                        "max_sec": None,
                        "ev_seq": len(existing["scoringEvents"]),
                        "od_seq": len(existing["oddsHistory"]),
                        "started_wall_ms": m["started_wall_ms"],
                        "started_wall_iso": m["started_wall_iso"],
                        "started_mono_ns": m["started_mono_ns"],
                        "ended_wall_ms": m.get("ended_wall_ms"),
                        "ended_wall_iso": m.get("ended_wall_iso"),
                        "ended_mono_ns": m.get("ended_mono_ns"),
                        "status": m.get("status", "UNKNOWN"),
                    }
                else:
                    st = {
                        "home_score": None,
                        "away_score": None,
                        "quarter": parsed["quarter"],
                        "max_sec": None,
                        "ev_seq": 0,
                        "od_seq": 0,
                        "started_wall_ms": now["wallMs"],
                        "started_wall_iso": now["wallIso"],
                        "started_mono_ns": now["monoNs"],
                        "ended_wall_ms": None,
                        "ended_wall_iso": None,
                        "ended_mono_ns": None,
                        "status": parsed["status"],
                    }
                self._state[match_id] = st

            # Monotonic quarter guard
            resolved_q = parsed["quarter"]
            if _quarter_rank(st["quarter"]) > _quarter_rank(resolved_q):
                resolved_q = st["quarter"]

            merged_status = "FINISHED" if (parsed["status"] == "FINISHED" or st["status"] == "FINISHED") else (
                "IN_PROGRESS" if parsed["status"] == "IN_PROGRESS" else st["status"]
            )
            if merged_status == "FINISHED" and not st["ended_wall_ms"]:
                st["ended_wall_ms"] = now["wallMs"]
                st["ended_wall_iso"] = now["wallIso"]
                st["ended_mono_ns"] = now["monoNs"]

            # Monotonic clock guard
            m_min, m_sec, clk = parsed["match_minute"], parsed["match_second"], parsed["source_reported_clock"]
            if m_min is not None:
                in_sec = m_min * 60 + (m_sec or 0)
                if st["max_sec"] is not None and in_sec + 15 < st["max_sec"]:
                    m_min, m_sec, clk = None, None, None
                elif st["max_sec"] is None or in_sec >= st["max_sec"]:
                    st["max_sec"] = in_sec

            new_h, new_a = parsed["home_score"], parsed["away_score"]
            self.storage.upsert_match({
                "match_id": match_id,
                "canonical_key": canon,
                "session_id": self.session_id,
                "source_app": parsed["source_app"],
                "title": parsed["title"],
                "home_team": parsed["home_team"],
                "away_team": parsed["away_team"],
                "status": merged_status,
                "current_quarter": resolved_q,
                "home_score": new_h if new_h is not None else st["home_score"],
                "away_score": new_a if new_a is not None else st["away_score"],
                "source_reported_date": None,
                "source_reported_clock": clk,
                "started_wall_ms": st["started_wall_ms"],
                "started_wall_iso": st["started_wall_iso"],
                "started_mono_ns": st["started_mono_ns"],
                "last_observed_wall_ms": now["wallMs"],
                "last_observed_wall_iso": now["wallIso"],
                "last_observed_mono_ns": now["monoNs"],
                "ended_wall_ms": st["ended_wall_ms"],
                "ended_wall_iso": st["ended_wall_iso"],
                "ended_mono_ns": st["ended_mono_ns"],
            })

            # Quarters (strictly close past quarters + close all on FINISHED)
            resolved_rank = _quarter_rank(resolved_q)
            is_finished = merged_status == "FINISHED"
            for qname, (hq, aq) in parsed["explicit_quarters"].items():
                q_rank = _quarter_rank(qname)
                should_close = is_finished or (resolved_rank > 0 and 1 <= q_rank < resolved_rank)
                self.storage.upsert_quarter({
                    "id": f"{match_id}::{qname}",
                    "match_id": match_id,
                    "quarter": qname,
                    "home_quarter_score": hq,
                    "away_quarter_score": aq,
                    "started_wall_ms": now["wallMs"],
                    "started_wall_iso": now["wallIso"],
                    "started_mono_ns": now["monoNs"],
                    "last_observed_wall_ms": now["wallMs"],
                    "last_observed_wall_iso": now["wallIso"],
                    "last_observed_mono_ns": now["monoNs"],
                    "ended_wall_ms": now["wallMs"] if should_close else None,
                    "ended_wall_iso": now["wallIso"] if should_close else None,
                    "ended_mono_ns": now["monoNs"] if should_close else None,
                })

            # Delta scoring events (+1..+4)
            if st["home_score"] is not None and new_h is not None and 1 <= (new_h - st["home_score"]) <= 4:
                delta = new_h - st["home_score"]
                st["ev_seq"] += 1
                self.storage.append_scoring_event({
                    "event_id": str(uuid.uuid4()),
                    "match_id": match_id,
                    "session_id": self.session_id,
                    "quarter": resolved_q,
                    "scoring_team_name": parsed["home_team"],
                    "team_side": "HOME",
                    "match_minute": m_min,
                    "match_second": m_sec,
                    "points_scored": delta,
                    "home_score_after": new_h,
                    "away_score_after": new_a if new_a is not None else st["away_score"],
                    "sequence_index": st["ev_seq"],
                    "observed_wall_ms": now["wallMs"],
                    "observed_wall_iso": now["wallIso"],
                    "observed_mono_ns": now["monoNs"],
                    "source_reported_time": clk,
                    "raw_source_text": f"{parsed['home_team']} +{delta} ({new_h}-{new_a})",
                })

            if st["away_score"] is not None and new_a is not None and 1 <= (new_a - st["away_score"]) <= 4:
                delta = new_a - st["away_score"]
                st["ev_seq"] += 1
                self.storage.append_scoring_event({
                    "event_id": str(uuid.uuid4()),
                    "match_id": match_id,
                    "session_id": self.session_id,
                    "quarter": resolved_q,
                    "scoring_team_name": parsed["away_team"],
                    "team_side": "AWAY",
                    "match_minute": m_min,
                    "match_second": m_sec,
                    "points_scored": delta,
                    "home_score_after": new_h if new_h is not None else st["home_score"],
                    "away_score_after": new_a,
                    "sequence_index": st["ev_seq"],
                    "observed_wall_ms": now["wallMs"],
                    "observed_wall_iso": now["wallIso"],
                    "observed_mono_ns": now["monoNs"],
                    "source_reported_time": clk,
                    "raw_source_text": f"{parsed['away_team']} +{delta} ({new_h}-{new_a})",
                })

            # Append-only odds history
            score_ctx = f"{clk or ''} | امتیاز {new_h}:{new_a}" if (new_h is not None and new_a is not None) else clk
            for od in parsed["odds_entries"]:
                q_scope = od["quarter"]
                latest = self.storage.get_latest_odds(match_id, q_scope, od["market_name"], od["selection_name"])
                if latest and latest["odds_value_raw"] == od["odds_value_raw"]:
                    continue
                st["od_seq"] += 1
                self.storage.append_odds({
                    "odds_id": str(uuid.uuid4()),
                    "match_id": match_id,
                    "session_id": self.session_id,
                    "quarter": q_scope,
                    "market_name": od["market_name"],
                    "selection_name": od["selection_name"],
                    "odds_value_raw": od["odds_value_raw"],
                    "odds_value_numeric": od["odds_value_numeric"],
                    "previous_odds_raw": latest["odds_value_raw"] if latest else None,
                    "previous_odds_numeric": latest["odds_value_numeric"] if latest else None,
                    "new_odds_raw": od["odds_value_raw"],
                    "new_odds_numeric": od["odds_value_numeric"],
                    "sequence_index": st["od_seq"],
                    "observed_wall_ms": now["wallMs"],
                    "observed_wall_iso": now["wallIso"],
                    "observed_mono_ns": now["monoNs"],
                    "source_reported_time": score_ctx,
                })

            if new_h is not None:
                st["home_score"] = new_h
            if new_a is not None:
                st["away_score"] = new_a
            st["quarter"] = resolved_q
            st["status"] = merged_status

            self.storage.append_observation({
                "observation_id": str(uuid.uuid4()),
                "session_id": self.session_id,
                "match_id": match_id,
                "quarter": resolved_q,
                "source_method": "WINDOWS_UIA",
                "source_app": parsed["source_app"],
                "raw_text": parsed["raw_text"],
                "observed_wall_ms": now["wallMs"],
                "observed_wall_iso": now["wallIso"],
                "observed_mono_ns": now["monoNs"],
                "source_reported_time": clk,
            })
            return {"matchId": match_id, "home": parsed["home_team"], "away": parsed["away_team"], "score": f"{new_h}-{new_a}"}


def run_realistic_simulation(tracker: WindowsMatchTracker) -> Dict[str, Any]:
    """Seeds 2 real-layout 1xBet NBA 2K26 matches (including late-Q4 events + odds changes) for instant verification."""
    frames = [
        # Match 1 — NY Knicks vs Boston Celtics (Q4 progressing to 47:57 finish)
        [
            "بسکتبال. NBA 2K26. Cyber League. №13", "شا مل وقت اضافه",
            "نیویورک نیکس (سایبری)", "100 : 122", "زمان سپری شده:", "45", ":", "20",
            "بوستون سلتیکس (سایبری)", "شا مل وقت اضافه, کوارتر 4ام, (23-35, 32-28, 22-32, 23-27)",
            "هندیکپ", "هندیکپ (18.5) تیم 1", "2.89", "هندیکپ (-18.5) تیم 2", "1.375",
            "مجموع", "بیشتر از (230.5) است", "1.45", "کمتر از (230.5) است", "2.55",
        ],
        [
            "بسکتبال. NBA 2K26. Cyber League. №13", "شا مل وقت اضافه",
            "نیویورک نیکس (سایبری)", "100 : 124", "زمان سپری شده:", "46", ":", "10",
            "بوستون سلتیکس (سایبری)", "شا مل وقت اضافه, کوارتر 4ام, (23-35, 32-28, 22-32, 23-29)",
            "هندیکپ", "هندیکپ (18.5) تیم 1", "3.53", "هندیکپ (-18.5) تیم 2", "1.245",
            "مجموع", "بیشتر از (230.5) است", "1.28", "کمتر از (230.5) است", "3.275",
        ],
        [
            "بسکتبال. NBA 2K26. Cyber League. №13", "شا مل وقت اضافه",
            "نیویورک نیکس (سایبری)", "103 : 124", "زمان سپری شده:", "46", ":", "29",
            "بوستون سلتیکس (سایبری)", "شا مل وقت اضافه, کوارتر 4ام, (23-35, 32-28, 22-32, 26-29)",
            "شما شرط های در دسترسی ندارید. ما رویدادهای دیگری را انتخاب کرده ایم که ممکن است مورد علاقه شما باشند",
            "NBA 2K26. Cyber League. №14", "زمان سپری شده: 19:22 (30-26, 16-21)",
        ],
        [
            "بسکتبال. NBA 2K26. Cyber League. №13", "شا مل وقت اضافه",
            "نیویورک نیکس (سایبری)", "105 : 126", "زمان سپری شده:", "46", ":", "57",
            "بوستون سلتیکس (سایبری)", "شا مل وقت اضافه, کوارتر 4ام, (23-35, 32-28, 22-32, 28-31)",
        ],
        [
            "بسکتبال. NBA 2K26. Cyber League. №13", "شا مل وقت اضافه",
            "نیویورک نیکس (سایبری)", "105 : 128", "زمان سپری شده:", "47", ":", "47",
            "بوستون سلتیکس (سایبری)", "شا مل وقت اضافه, کوارتر 4ام, (23-35, 32-28, 22-32, 28-33)",
        ],
        [
            "بسکتبال. NBA 2K26. Cyber League. №13", "شا مل وقت اضافه",
            "نیویورک نیکس (سایبری)", "105 : 128", "زمان سپری شده:", "47", ":", "57",
            "بوستون سلتیکس (سایبری)", "به پایان رسید",
        ],
        # Match 2 — Atlanta Hawks vs LA Clippers (live Q3)
        [
            "بسکتبال. NBA 2K26. Cyber League. №14", "شا مل وقت اضافه",
            "آتلانتا هاوکس (cyber)", "58 : 79", "زمان سپری شده:", "29", ":", "40",
            "لس‌آنجلس کلیپرز (سایبری)", "شا مل وقت اضافه, کوارتر 3ام, (30-26, 21-33, 7-20)",
            "مجموع", "بیشتر از (211.5) است", "1.925", "کمتر از (211.5) است", "1.875",
            "هندیکپ", "هندیکپ (17.5) تیم 1", "3.10", "هندیکپ (-17.5) تیم 2", "1.34",
        ],
        [
            "بسکتبال. NBA 2K26. Cyber League. №14", "شا مل وقت اضافه",
            "آتلانتا هاوکس (cyber)", "61 : 81", "زمان سپری شده:", "30", ":", "20",
            "لس‌آنجلس کلیپرز (سایبری)", "شا مل وقت اضافه, کوارتر 3ام, (30-26, 21-33, 10-22)",
            "مجموع", "بیشتر از (211.5) است", "1.86", "کمتر از (211.5) است", "1.94",
            "هندیکپ", "هندیکپ (17.5) تیم 1", "3.32", "هندیکپ (-17.5) تیم 2", "1.27",
        ],
    ]
    for f in frames:
        tracker.ingest_lines(f, source_app="شبیه‌ساز زنده")
    return {"simulatedFrames": len(frames), "matches": len(tracker.storage.get_all_matches())}
