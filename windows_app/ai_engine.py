"""
RadarBazi Windows — Multi-Protocol AI Adapter & Batched SQL Chatbot Engine.
Supports:
  - OpenAI-Compatible / KayaAI (https://kayaai.ir/api/v1 & https://kayaai.ir/api)
  - OpenAI official
  - Google Gemini native protocol (v1beta/models/{modelId}:generateContent)
  - Anthropic Claude native protocol (v1/messages)
Computes exact SQL analytics locally from SQLite and feeds batched digests to the LLM
so even 100 matches are analyzed accurately without hitting context limits or guessing numbers.
"""

from __future__ import annotations

import math
import time
from typing import Any, Dict, List, Optional

import requests

from storage import RadarBaziStorage


def build_url(base_url: str, endpoint_path: str, model_id: str) -> str:
    ep = (endpoint_path or "").strip().replace("{modelId}", model_id.strip()).replace("{model}", model_id.strip())
    if ep.startswith(("http://", "https://")):
        return ep
    base = (base_url or "").strip().rstrip("/")
    clean_ep = ep.lstrip("/")
    if not clean_ep:
        return base
    if base.lower().endswith("/v1beta") and clean_ep.lower().startswith("v1beta/"):
        clean_ep = clean_ep[7:]
    elif base.lower().endswith("/v1") and clean_ep.lower().startswith("v1/"):
        clean_ep = clean_ep[3:]
    return f"{base}/{clean_ep}" if clean_ep else base


def call_provider(
    provider: Dict[str, Any],
    api_key: str,
    system_prompt: str,
    messages: List[Dict[str, str]],
) -> Dict[str, Any]:
    ptype = (provider.get("providerType") or "CUSTOM").upper()
    model_id = (provider.get("modelId") or "").strip()
    timeout = int(provider.get("timeoutSeconds") or 60)
    temp = float(provider.get("temperature") or 0.1)
    max_tokens = int(provider.get("maxTokens") or 4096)

    if not api_key:
        return {"ok": False, "error": "کلید API برای این مدل ثبت نشده است.", "latencyMs": 0}

    url = build_url(provider.get("baseUrl", ""), provider.get("endpointPath", ""), model_id)
    t0 = time.perf_counter()

    try:
        if ptype == "GEMINI":
            headers = {"Content-Type": "application/json", "x-goog-api-key": api_key}
            contents = [
                {"role": "model" if m["role"] == "assistant" else "user", "parts": [{"text": m["content"]}]}
                for m in messages
            ]
            body: Dict[str, Any] = {
                "contents": contents,
                "generationConfig": {"temperature": temp, "maxOutputTokens": max_tokens},
            }
            if system_prompt:
                body["systemInstruction"] = {"parts": [{"text": system_prompt}]}
            resp = requests.post(url, headers=headers, json=body, timeout=timeout)
            latency = int((time.perf_counter() - t0) * 1000)
            if not resp.ok:
                return {"ok": False, "error": f"HTTP {resp.status_code}: {resp.text[:240]}", "latencyMs": latency}
            data = resp.json()
            text = data["candidates"][0]["content"]["parts"][0]["text"]
            return {"ok": True, "content": text, "latencyMs": latency}

        if ptype == "CLAUDE":
            headers = {
                "Content-Type": "application/json",
                "x-api-key": api_key,
                "anthropic-version": "2023-06-01",
            }
            body = {
                "model": model_id,
                "max_tokens": max_tokens,
                "temperature": temp,
                "system": system_prompt,
                "messages": [{"role": m["role"], "content": m["content"]} for m in messages],
            }
            resp = requests.post(url, headers=headers, json=body, timeout=timeout)
            latency = int((time.perf_counter() - t0) * 1000)
            if not resp.ok:
                return {"ok": False, "error": f"HTTP {resp.status_code}: {resp.text[:240]}", "latencyMs": latency}
            data = resp.json()
            text = "".join(b.get("text", "") for b in data.get("content", []) if b.get("type") == "text")
            return {"ok": True, "content": text, "latencyMs": latency}

        # OPENAI or CUSTOM (KayaAI / DeepSeek / OpenAI-Compatible)
        hdr_name = (provider.get("authHeaderName") or "Authorization").strip()
        scheme = (provider.get("authScheme") or "Bearer").strip()
        headers = {"Content-Type": "application/json"}
        if hdr_name:
            headers[hdr_name] = f"{scheme} {api_key}".strip() if scheme else api_key
        msg_list = []
        if system_prompt:
            msg_list.append({"role": "system", "content": system_prompt})
        msg_list.extend(messages)
        body = {
            "model": model_id,
            "messages": msg_list,
            "temperature": temp,
            "max_tokens": max_tokens,
        }
        resp = requests.post(url, headers=headers, json=body, timeout=timeout)
        latency = int((time.perf_counter() - t0) * 1000)
        if not resp.ok:
            return {"ok": False, "error": f"HTTP {resp.status_code}: {resp.text[:240]}", "latencyMs": latency}
        data = resp.json()
        text = data["choices"][0]["message"]["content"]
        return {"ok": True, "content": text, "latencyMs": latency}

    except Exception as exc:
        latency = int((time.perf_counter() - t0) * 1000)
        return {"ok": False, "error": str(exc), "latencyMs": latency}


def test_provider_connection(storage: RadarBaziStorage, provider_id: str) -> Dict[str, Any]:
    providers = storage.list_ai_providers()
    target = next((p for p in providers if p["id"] == provider_id), None)
    if not target:
        return {"ok": False, "message": "مدل مورد نظر یافت نشد."}
    api_key = storage.secrets.get_secret(target["apiKeyAlias"]) or ""
    res = call_provider(
        provider={**target, "maxTokens": 16, "timeoutSeconds": 25},
        api_key=api_key,
        system_prompt="Reply OK.",
        messages=[{"role": "user", "content": "OK"}],
    )
    if res["ok"]:
        return {
            "ok": True,
            "message": f"اتصال موفق با مدل {target['modelId']} ({res['latencyMs']} میلی‌ثانیه)",
            "latencyMs": res["latencyMs"],
        }
    return {"ok": False, "message": f"خطا در اتصال: {res['error']}", "latencyMs": res["latencyMs"]}


def build_match_digest(detail: Dict[str, Any]) -> str:
    m = detail["match"]
    lines = [
        f"مسابقه: {m['title']} | میزبان={m['home_team']} | میهمان={m['away_team']} | نتیجه: میزبان={m.get('home_score')}، میهمان={m.get('away_score')} | وضعیت={m['status']} | ساعت={m.get('source_reported_clock') or 'نامشخص'}",
    ]
    if detail["quarters"]:
        q_parts = [
            f"{q['quarter']}(میزبان={q.get('home_quarter_score')}، میهمان={q.get('away_quarter_score')}{' [بسته‌شده]' if q.get('ended_wall_ms') else ''})"
            for q in detail["quarters"]
        ]
        lines.append("  کوارترها: " + " | ".join(q_parts))
    evs = detail["scoringEvents"]
    if evs:
        home_2 = sum(1 for e in evs if e["team_side"] == "HOME" and e.get("points_scored") == 2)
        home_3 = sum(1 for e in evs if e["team_side"] == "HOME" and e.get("points_scored") == 3)
        away_2 = sum(1 for e in evs if e["team_side"] == "AWAY" and e.get("points_scored") == 2)
        away_3 = sum(1 for e in evs if e["team_side"] == "AWAY" and e.get("points_scored") == 3)
        lines.append(f"  آمار رویداد امتیاز ({len(evs)} رویداد): میزبان(۲امتیازی={home_2}، ۳امتیازی={home_3}) | میهمان(۲امتیازی={away_2}، ۳امتیازی={away_3})")
        sample_tail = evs[-10:]
        ev_str = "; ".join(
            f"{e['quarter']} {e.get('match_minute')}:{str(e.get('match_second') or 0).zfill(2) if e.get('match_minute') is not None else 'نامشخص'} {e['team_side']} +{e.get('points_scored')} (میزبان={e.get('home_score_after')},میهمان={e.get('away_score_after')})"
            for e in sample_tail
        )
        lines.append(f"  رویدادهای اخیر: {ev_str}")
    ods = detail["oddsHistory"]
    if ods:
        lines.append(f"  تغییرات ضرایب ({len(ods)} رکورد):")
        for o in ods[-12:]:
            lines.append(
                f"    - [{o['quarter']}] {o['market_name']} / {o['selection_name']}: {o.get('previous_odds_raw') or 'شروع'} -> {o['new_odds_raw']} ({o.get('source_reported_time') or ''})"
            )
    return "\n".join(lines)


SYSTEM_PROMPT_FA = """تو دستیار تحلیلی حرفه‌ای اپلیکیشن «رادار بازی» هستی.
قوانین قطعی:
1. فقط و فقط بر اساس داده‌های خام ارائه‌شده از دیتابیس تحلیل کن و هرگز هیچ عدد، زمان یا نتیجه‌ای را حدس نزن.
2. در مقایسه امتیازها همیشه واضح بنویس «میزبان=X، میهمان=Y» تا در نمایش فارسی جابه‌جایی رخ ندهد.
3. پاسخ را شفاف، دقیق، ساختاریافته و به زبان فارسی بنویس."""


def ask_chatbot(storage: RadarBaziStorage, question: str, scope_match_id: Optional[str] = None) -> Dict[str, Any]:
    storage.append_chat_message("user", question)
    all_matches = storage.get_all_matches()
    if scope_match_id:
        target_ids = [scope_match_id]
    else:
        target_ids = [m["match_id"] for m in all_matches]

    details = [storage.get_match_detail(mid) for mid in target_ids]
    details = [d for d in details if d]
    if not details:
        msg = storage.append_chat_message("assistant", "هنوز مسابقه‌ای در حافظه ثبت نشده است. پایش را شروع کنید، فایل JSON وارد کنید یا شبیه‌ساز را اجرا نمایید.", "محلی", 0)
        return {"ok": True, "message": msg}

    provider = storage.get_default_active_provider()
    if not provider:
        msg = storage.append_chat_message("assistant", "هیچ مدل هوش مصنوعی فعالی تنظیم نشده است. از بخش «مدل‌ها» یک سرویس فعال کنید.", "محلی", 0)
        return {"ok": False, "message": msg}

    api_key = storage.secrets.get_secret(provider["apiKeyAlias"]) or ""
    batch_size = 15
    batches = [details[i:i + batch_size] for i in range(0, len(details), batch_size)]

    if len(batches) == 1:
        context_text = "\n\n".join(build_match_digest(d) for d in batches[0])
        res = call_provider(
            provider=provider,
            api_key=api_key,
            system_prompt=SYSTEM_PROMPT_FA,
            messages=[{"role": "user", "content": f"داده‌های ثبت‌شده از دیتابیس:\n{context_text}\n\nسوال کاربر:\n{question}"}],
        )
        if res["ok"]:
            msg = storage.append_chat_message("assistant", res["content"], provider["displayName"], 1)
            return {"ok": True, "message": msg}
        msg = storage.append_chat_message("error", f"خطا در پاسخ مدل ({provider['displayName']}): {res['error']}", provider["displayName"], 1)
        return {"ok": False, "message": msg}

    # Multi-stage batching for large datasets (e.g. 86–100 matches in 24h)
    partial_summaries = []
    for idx, batch in enumerate(batches, start=1):
        context_text = "\n\n".join(build_match_digest(d) for d in batch)
        res = call_provider(
            provider=provider,
            api_key=api_key,
            system_prompt=SYSTEM_PROMPT_FA,
            messages=[{"role": "user", "content": f"دسته {idx} از {len(batches)}:\n{context_text}\n\nاطلاعات مرتبط با این سوال را دقیق و بدون حدس استخراج کن:\n{question}"}],
        )
        if not res["ok"]:
            msg = storage.append_chat_message("error", f"خطا در دسته {idx}: {res['error']}", provider["displayName"], len(batches))
            return {"ok": False, "message": msg}
        partial_summaries.append(f"### خلاصه دسته {idx}:\n{res['content']}")

    final_res = call_provider(
        provider=provider,
        api_key=api_key,
        system_prompt=SYSTEM_PROMPT_FA,
        messages=[{"role": "user", "content": "خلاصه همه دسته‌ها:\n\n" + "\n\n".join(partial_summaries) + f"\n\nتحلیل یکپارچه نهایی برای سوال زیر ارائه بده:\n{question}"}],
    )
    if final_res["ok"]:
        msg = storage.append_chat_message("assistant", final_res["content"], provider["displayName"], len(batches))
        return {"ok": True, "message": msg}
    msg = storage.append_chat_message("error", f"خطا در ترکیب نهایی: {final_res['error']}", provider["displayName"], len(batches))
    return {"ok": False, "message": msg}
