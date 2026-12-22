"""
RadarBazi Windows — Strictly Read-Only Windows UI Automation (UIA) Screen Monitor.
Desktop equivalent of Android's read-only AccessibilityService:
  - Lists open top-level desktop/browser windows (Chrome, Edge, Firefox, 1xBet, Scrcpy, etc.)
  - Reads visible text nodes from the selected window without sending ANY click, touch, or keystroke
  - Filters strictly by user-selected window title / keyword
"""

from __future__ import annotations

import threading
import time
from typing import Any, Callable, Dict, List, Optional


class WindowsUiaMonitor:
    def __init__(self, on_lines: Callable[[List[str], str], None]):
        self._on_lines = on_lines
        self._running = False
        self._thread: Optional[threading.Thread] = None
        self._target_filter = "1xBet"
        self._debounce_ms = 600
        self._last_error: Optional[str] = None
        self._last_window_title: Optional[str] = None
        self._last_lines_count: int = 0
        self._lock = threading.RLock()

    def status(self) -> Dict[str, Any]:
        with self._lock:
            return {
                "isRunning": self._running,
                "targetFilter": self._target_filter,
                "debounceMs": self._debounce_ms,
                "lastWindowTitle": self._last_window_title,
                "lastLinesCount": self._last_lines_count,
                "lastError": self._last_error,
            }

    def list_open_windows(self) -> List[Dict[str, str]]:
        """Lists visible top-level windows so user can pick their Chrome/Edge/1xBet window."""
        results: List[Dict[str, str]] = []
        try:
            import uiautomation as auto

            with auto.UIAutomationInitializerInThread():
                root = auto.GetRootControl()
                for win in root.GetChildren():
                    name = (win.Name or "").strip()
                    if not name or name.startswith("رادار بازی"):
                        continue
                    cls = (win.ClassName or "").strip()
                    results.append({"title": name, "className": cls})
        except Exception as exc:
            self._last_error = str(exc)
        return results[:40]

    def start(self, target_filter: str = "1xBet", debounce_ms: int = 600) -> Dict[str, Any]:
        with self._lock:
            self._target_filter = (target_filter or "1xBet").strip()
            self._debounce_ms = max(250, min(5000, int(debounce_ms)))
            if self._running:
                return self.status()
            self._running = True
            self._last_error = None
            self._thread = threading.Thread(target=self._loop, daemon=True)
            self._thread.start()
            return self.status()

    def stop(self) -> Dict[str, Any]:
        with self._lock:
            self._running = False
        return self.status()

    def _loop(self) -> None:
        try:
            import uiautomation as auto
        except Exception as exc:
            with self._lock:
                self._last_error = f"uiautomation unavailable: {exc}"
                self._running = False
            return

        with auto.UIAutomationInitializerInThread():
            while True:
                with self._lock:
                    if not self._running:
                        break
                    flt = self._target_filter.lower()
                    delay_s = self._debounce_ms / 1000.0

                try:
                    root = auto.GetRootControl()
                    matched_win = None
                    for win in root.GetChildren():
                        wname = (win.Name or "").strip()
                        if not wname or wname.startswith("رادار بازی"):
                            continue
                        if flt in wname.lower():
                            matched_win = win
                            break

                    if matched_win is not None:
                        lines: List[str] = []
                        self._walk_read_only(matched_win, lines, depth=0, max_depth=16, max_nodes=350)
                        with self._lock:
                            self._last_window_title = matched_win.Name
                            self._last_lines_count = len(lines)
                            self._last_error = None
                        if lines:
                            self._on_lines(lines, matched_win.Name or "Windows Window")
                except Exception as exc:
                    with self._lock:
                        self._last_error = str(exc)

                time.sleep(delay_s)

    def _walk_read_only(self, ctrl: Any, out: List[str], depth: int, max_depth: int, max_nodes: int) -> None:
        if depth > max_depth or len(out) >= max_nodes:
            return
        try:
            if getattr(ctrl, "IsPassword", False):
                return
            name = (ctrl.Name or "").strip()
            if name and (not out or out[-1] != name):
                out.append(name)
            for child in ctrl.GetChildren():
                if len(out) >= max_nodes:
                    break
                self._walk_read_only(child, out, depth + 1, max_depth, max_nodes)
        except Exception:
            return
