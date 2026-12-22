"""
RadarBazi Windows Desktop Application (v1.1.0)
Native Edge WebView2 Desktop Window via pywebview + SQLite + Windows DPAPI + Read-Only UIA Monitor + KayaAI.
"""

from __future__ import annotations

import os
import sys
from pathlib import Path
from typing import Any, Dict, List, Optional

import webview

from ai_engine import ask_chatbot, test_provider_connection
from monitor_uia import WindowsUiaMonitor
from parser_tracker import WindowsMatchTracker, run_realistic_simulation
from storage import RadarBaziStorage


def resource_path(rel: str) -> Path:
    base = Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent))
    return base / rel


class RadarBaziDesktopApi:
    """Exposed to UI via `window.pywebview.api`."""

    def __init__(self) -> None:
        self.storage = RadarBaziStorage()
        self.tracker = WindowsMatchTracker(self.storage)
        self.monitor = WindowsUiaMonitor(on_lines=self._on_uia_lines)
        self.window: Optional[webview.Window] = None

    def _on_uia_lines(self, lines: List[str], window_title: str) -> None:
        try:
            self.tracker.ingest_lines(lines, source_app=window_title)
        except Exception:
            pass

    def get_state(self) -> Dict[str, Any]:
        return {
            "prefs": self.storage.get_prefs(),
            "monitor": self.monitor.status(),
            "stats": self.storage.get_stats_summary(),
            "matches": self.storage.get_all_matches(),
            "providers": self.storage.list_ai_providers(),
            "chatMessages": self.storage.list_chat_messages(),
            "openWindows": [],
        }

    def get_match_detail(self, match_id: str) -> Optional[Dict[str, Any]]:
        return self.storage.get_match_detail(match_id)

    def update_prefs(self, updates: Dict[str, Any]) -> Dict[str, Any]:
        res = self.storage.update_prefs(updates)
        self.tracker.reset_cache()
        return res

    def list_open_windows(self) -> List[Dict[str, str]]:
        return self.monitor.list_open_windows()

    def start_monitoring(self, target_filter: str = "1xBet") -> Dict[str, Any]:
        prefs = self.storage.update_prefs({"targetWindowFilter": target_filter})
        return self.monitor.start(target_filter=prefs["targetWindowFilter"], debounce_ms=prefs["debounceMs"])

    def stop_monitoring(self) -> Dict[str, Any]:
        return self.monitor.stop()

    def run_simulation(self) -> Dict[str, Any]:
        return run_realistic_simulation(self.tracker)

    def delete_match(self, match_id: str) -> Dict[str, Any]:
        self.storage.delete_match(match_id)
        self.tracker.reset_cache()
        return {"ok": True}

    def delete_all_data(self) -> Dict[str, Any]:
        self.storage.delete_all_monitoring_data()
        self.tracker.reset_cache()
        return {"ok": True}

    def export_json_dialog(self, match_id: Optional[str] = None) -> Dict[str, Any]:
        if not self.window:
            return {"ok": False, "message": "پنجره آماده نیست."}
        default_name = "RadarBazi_Match_Export.json" if match_id else "RadarBazi_All_Matches.json"
        save_path = self.window.create_file_dialog(
            webview.SAVE_DIALOG,
            save_filename=default_name,
            file_types=("JSON Files (*.json)",),
        )
        if not save_path:
            return {"ok": False, "message": ""}
        target = save_path[0] if isinstance(save_path, (list, tuple)) else save_path
        Path(target).write_text(self.storage.export_json(match_id), encoding="utf-8")
        return {"ok": True, "path": str(target)}

    def import_json_dialog(self) -> Dict[str, Any]:
        if not self.window:
            return {"ok": False, "message": "پنجره آماده نیست."}
        chosen = self.window.create_file_dialog(
            webview.OPEN_DIALOG,
            allow_multiple=False,
            file_types=("JSON Files (*.json)",),
        )
        if not chosen:
            return {"ok": False, "message": ""}
        path = chosen[0] if isinstance(chosen, (list, tuple)) else chosen
        raw = Path(path).read_text(encoding="utf-8")
        count = self.storage.import_android_or_windows_json(raw)
        return {"ok": True, "imported": count}

    def save_ai_provider(self, payload: Dict[str, Any], plain_api_key: Optional[str] = None) -> Dict[str, Any]:
        return self.storage.upsert_ai_provider(payload, plain_api_key)

    def set_default_ai_provider(self, provider_id: str) -> Dict[str, Any]:
        self.storage.set_default_provider(provider_id)
        return {"ok": True}

    def delete_ai_provider(self, provider_id: str) -> Dict[str, Any]:
        self.storage.delete_ai_provider(provider_id)
        return {"ok": True}

    def test_ai_provider(self, provider_id: str) -> Dict[str, Any]:
        return test_provider_connection(self.storage, provider_id)

    def ask_chatbot(self, question: str, scope_match_id: Optional[str] = None) -> Dict[str, Any]:
        return ask_chatbot(self.storage, question, scope_match_id)

    def clear_chat(self) -> Dict[str, Any]:
        self.storage.clear_chat_messages()
        return {"ok": True}


def main() -> None:
    api = RadarBaziDesktopApi()
    index_url = resource_path("ui/index.html").as_uri()
    window = webview.create_window(
        title="رادار بازی — پایشگر و تحلیلگر هوشمند مسابقات (نسخه ویندوز)",
        url=index_url,
        js_api=api,
        width=1240,
        height=820,
        min_size=(960, 660),
        background_color="#0B111C",
    )
    api.window = window
    webview.start(gui="edgechromium", debug=False)


if __name__ == "__main__":
    main()
