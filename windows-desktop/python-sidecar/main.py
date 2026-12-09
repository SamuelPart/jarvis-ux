"""
JARVIS Windows Native Sidecar Microservice (Zero-Compile Pure Python Edition)
Compatible out-of-the-box with Python 3.11 -> 3.15+ on Windows 11 (including Smart App Control / WDAC).
Requires ZERO C/Rust compilation: uses Python's native `asyncio` HTTP server, Win32 `ctypes` APIs
for real CPU/RAM/Battery telemetry, keyboard typing (`SendInput`), volume/media keys, OS apps,
and `edge-tts` for neural Spanish voice synthesis.
"""

from __future__ import annotations

import asyncio
import base64
import ctypes
from ctypes import wintypes
import io
import json
import mimetypes
import os
from pathlib import Path
import platform
import secrets
import socket
import ssl
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import webbrowser
from typing import Any, Dict, List

try:
    import psutil  # Optional: used on Linux/macOS or if wheel is installed
    HAS_PSUTIL = True
except Exception:
    HAS_PSUTIL = False

try:
    import edge_tts  # Pure-Python neural TTS
    HAS_EDGE_TTS = True
except Exception:
    HAS_EDGE_TTS = False

BOOT_TIMESTAMP = time.time()

# Optional Windows Guardian (toast notifications). Loaded from the same directory; safe on Linux.
sys.path.insert(0, str(Path(__file__).resolve().parent))
try:
    from windows_guardian import (
        guardian_status,
        get_alerts as guardian_get_alerts,
        clear_alerts as guardian_clear_alerts,
        add_alert as guardian_add_alert,
        poll_notifications_once,
        set_guardian_enabled,
        update_guardian_config,
        speak_sequence as guardian_speak_sequence,
    )
    HAS_WINDOWS_GUARDIAN = True
except Exception:
    HAS_WINDOWS_GUARDIAN = False

    def guardian_status() -> Dict[str, Any]:
        return {"enabled": False, "access": "unavailable", "pending_alerts": 0, "platform": sys.platform}

    def guardian_get_alerts(limit: int = 10) -> List[Dict[str, Any]]:
        return []

    def poll_notifications_once() -> Dict[str, Any]:
        return {"ok": False, "enabled": False, "access": "unavailable"}

    def set_guardian_enabled(enabled: bool) -> Dict[str, Any]:
        return guardian_status()

    def update_guardian_config(patch: Dict[str, Any]) -> Dict[str, Any]:
        return guardian_status()

    def guardian_clear_alerts() -> int:
        return 0

    def guardian_add_alert(app_name: str, title: str, body: str, assessment: Dict[str, Any]):
        return None

    def guardian_speak_sequence(text: str, repeats: int = 3, interval_seconds: int = 45) -> bool:
        return False

# ---------------------------------------------------------------------------
# Zero-Config Instant Wi-Fi Pairing State (6-Digit PIN — No Supabase Needed!)
# ---------------------------------------------------------------------------
PAIRING_CONFIG_PATH = Path(__file__).resolve().parent / ".jarvis_lan_pair.json"


def _load_or_create_pin() -> str:
    if PAIRING_CONFIG_PATH.exists():
        try:
            saved = json.loads(PAIRING_CONFIG_PATH.read_text(encoding="utf-8"))
            pin = str(saved.get("pin", "")).strip()
            if len(pin) == 6 and pin.isdigit():
                return pin
        except Exception:
            pass
    pin = f"{secrets.randbelow(900000) + 100000}"
    try:
        PAIRING_CONFIG_PATH.write_text(json.dumps({"pin": pin}), encoding="utf-8")
    except Exception:
        pass
    return pin


PAIRING_PIN: str = _load_or_create_pin()
PENDING_ANDROID_QUEUE: List[Dict[str, Any]] = []
PAIRED_ANDROID_INFO: Dict[str, Any] = {"device_name": None, "last_seen": 0.0}


def get_lan_ip() -> str:
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 80))
            return str(s.getsockname()[0])
    except Exception:
        return "127.0.0.1"


def get_lan_pairing_status() -> Dict[str, Any]:
    now = time.time()
    android_online = bool(PAIRED_ANDROID_INFO["device_name"]) and (now - float(PAIRED_ANDROID_INFO["last_seen"])) < 25.0
    port = int(os.environ.get("JARVIS_SIDECAR_PORT", "8765"))
    lan_ip = get_lan_ip()
    return {
        "lan_ip": lan_ip,
        "port": port,
        "pin": PAIRING_PIN,
        "qr_payload": json.dumps({
            "v": 2,
            "mode": "jarvis-lan-direct",
            "ip": lan_ip,
            "port": port,
            "pin": PAIRING_PIN,
            "host": platform.node() or "Windows-PC",
        }),
        "android_connected": android_online,
        "android_device_name": PAIRED_ANDROID_INFO["device_name"] or "Celular Android",
    }

# Curated allowlist of safe Windows desktop applications
SAFE_WINDOWS_APPS: Dict[str, str] = {
    "chrome": "chrome",
    "google chrome": "chrome",
    "edge": "msedge",
    "microsoft edge": "msedge",
    "brave": "brave",
    "firefox": "firefox",
    "spotify": "spotify",
    "vscode": "code",
    "visual studio code": "code",
    "code": "code",
    "notepad": "notepad",
    "bloc de notas": "notepad",
    "calculator": "calc",
    "calculadora": "calc",
    "explorer": "explorer",
    "explorador": "explorer",
    "terminal": "wt",
    "cmd": "cmd",
    "discord": "discord",
    "steam": "steam",
    "task manager": "taskmgr",
}


# ---------------------------------------------------------------------------
# Native Win32 Telemetry & Input via `ctypes` (Zero external C extensions!)
# ---------------------------------------------------------------------------
if sys.platform == "win32":
    class MEMORYSTATUSEX(ctypes.Structure):
        _fields_ = [
            ("dwLength", wintypes.DWORD),
            ("dwMemoryLoad", wintypes.DWORD),
            ("ullTotalPhys", ctypes.c_ulonglong),
            ("ullAvailPhys", ctypes.c_ulonglong),
            ("ullTotalPageFile", ctypes.c_ulonglong),
            ("ullAvailPageFile", ctypes.c_ulonglong),
            ("ullTotalVirtual", ctypes.c_ulonglong),
            ("ullAvailVirtual", ctypes.c_ulonglong),
            ("ullAvailExtendedVirtual", ctypes.c_ulonglong),
        ]

    class SYSTEM_POWER_STATUS(ctypes.Structure):
        _fields_ = [
            ("ACLineStatus", ctypes.c_byte),
            ("BatteryFlag", ctypes.c_byte),
            ("BatteryLifePercent", ctypes.c_byte),
            ("SystemStatusFlag", ctypes.c_byte),
            ("BatteryLifeTime", wintypes.DWORD),
            ("BatteryFullLifeTime", wintypes.DWORD),
        ]

    class FILETIME(ctypes.Structure):
        _fields_ = [
            ("dwLowDateTime", wintypes.DWORD),
            ("dwHighDateTime", wintypes.DWORD),
        ]

    _prev_idle = 0
    _prev_total = 0

    def _filetime_to_int(ft: FILETIME) -> int:
        return (ft.dwHighDateTime << 32) | ft.dwLowDateTime

    def _win32_cpu_percent() -> float:
        global _prev_idle, _prev_total
        idle_ft, kernel_ft, user_ft = FILETIME(), FILETIME(), FILETIME()
        if not ctypes.windll.kernel32.GetSystemTimes(
            ctypes.byref(idle_ft), ctypes.byref(kernel_ft), ctypes.byref(user_ft)
        ):
            return 6.0
        idle = _filetime_to_int(idle_ft)
        total = _filetime_to_int(kernel_ft) + _filetime_to_int(user_ft)
        diff_idle = idle - _prev_idle
        diff_total = total - _prev_total
        _prev_idle, _prev_total = idle, total
        if diff_total <= 0:
            return 5.0
        usage = (1.0 - (diff_idle / diff_total)) * 100.0
        return round(max(0.5, min(100.0, usage)), 1)

    def _win32_memory_stats() -> tuple[float, float, float]:
        mem = MEMORYSTATUSEX()
        mem.dwLength = ctypes.sizeof(MEMORYSTATUSEX)
        ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(mem))
        total_gb = mem.ullTotalPhys / (1024 ** 3)
        used_gb = (mem.ullTotalPhys - mem.ullAvailPhys) / (1024 ** 3)
        return float(mem.dwMemoryLoad), round(used_gb, 1), round(total_gb, 1)

    def _win32_battery_stats() -> tuple[int, bool]:
        pwr = SYSTEM_POWER_STATUS()
        if ctypes.windll.kernel32.GetSystemPowerStatus(ctypes.byref(pwr)):
            pct = 100 if pwr.BatteryLifePercent > 100 or pwr.BatteryLifePercent < 0 else int(pwr.BatteryLifePercent)
            plugged = pwr.ACLineStatus == 1
            return pct, plugged
        return 100, True


def collect_system_telemetry() -> Dict[str, Any]:
    if sys.platform == "win32":
        cpu_pct = _win32_cpu_percent()
        ram_pct, ram_used, ram_total = _win32_memory_stats()
        bat_pct, plugged = _win32_battery_stats()
    elif HAS_PSUTIL:
        cpu_pct = round(float(psutil.cpu_percent(interval=0.03)), 1)
        vm = psutil.virtual_memory()
        ram_pct = round(float(vm.percent), 1)
        ram_used = round(vm.used / (1024 ** 3), 1)
        ram_total = round(vm.total / (1024 ** 3), 1)
        bat = psutil.sensors_battery() if hasattr(psutil, "sensors_battery") else None
        bat_pct = int(round(bat.percent)) if bat else 100
        plugged = bool(bat.power_plugged) if bat else True
    else:
        cpu_pct, ram_pct, ram_used, ram_total, bat_pct, plugged = 4.2, 36.0, 5.8, 16.0, 100, True

    return {
        "hostname": platform.node() or "WINDOWS-11-PC",
        "os": f"{platform.system()} {platform.release()}",
        "cpu_percent": cpu_pct,
        "ram_percent": ram_pct,
        "ram_used_gb": ram_used,
        "ram_total_gb": ram_total,
        "battery_percent": bat_pct,
        "power_plugged": plugged,
        "uptime_seconds": int(time.time() - BOOT_TIMESTAMP),
        "capabilities": {
            "edge_tts": HAS_EDGE_TTS,
            "native_win32_input": sys.platform == "win32",
            "native_windows": sys.platform == "win32",
        },
    }


def _send_windows_vk(vk_hex: int) -> None:
    if sys.platform == "win32":
        ctypes.windll.user32.keybd_event(vk_hex, 0, 0, 0)
        ctypes.windll.user32.keybd_event(vk_hex, 0, 2, 0)


def _send_windows_combo(*vk_codes: int) -> None:
    """Presses a multi-key shortcut (e.g. Win+D, Win+Shift+S, Alt+Left) cleanly on Windows."""
    if sys.platform != "win32":
        return
    for vk in vk_codes:
        ctypes.windll.user32.keybd_event(vk, 0, 0, 0)
        time.sleep(0.015)
    for vk in reversed(vk_codes):
        ctypes.windll.user32.keybd_event(vk, 0, 2, 0)
        time.sleep(0.015)


def _click_element_by_text_uia(target_text: str) -> tuple[bool, str]:
    """
    Uses Windows Native UI Automation (`System.Windows.Automation`) via PowerShell to find
    any visible button/link/tab matching `target_text` on the PC screen and click it!
    """
    if sys.platform != "win32" or not target_text.strip():
        return False, "Búsqueda UIA no disponible."

    safe_query = target_text.replace("'", "''").strip()
    ps_script = f"""
Add-Type -AssemblyName UIAutomationClient
Add-Type -AssemblyName UIAutomationTypes
$root = [System.Windows.Automation.AutomationElement]::RootElement
$q = '{safe_query}'.ToLower()
$walker = [System.Windows.Automation.TreeWalker]::ControlViewWalker
function Find-Match($el, $depth) {{
    if ($null -eq $el -or $depth -gt 5) {{ return $null }}
    $child = $walker.GetFirstChild($el)
    while ($null -ne $child) {{
        try {{
            $name = $child.Current.Name
            if (-not [string]::IsNullOrWhiteSpace($name) -and $name.ToLower().Contains($q)) {{
                $rect = $child.Current.BoundingRectangle
                if (-not $rect.IsEmpty -and $rect.Width -gt 2 -and $rect.Height -gt 2) {{
                    $cx = [int]($rect.Left + ($rect.Width / 2))
                    $cy = [int]($rect.Top + ($rect.Height / 2))
                    Write-Output "FOUND|$cx|$cy|$name"
                    return $child
                }}
            }}
        }} catch {{}}
        $sub = Find-Match $child ($depth + 1)
        if ($null -ne $sub) {{ return $sub }}
        $child = $walker.GetNextSibling($child)
    }}
    return $null
}}
$fg = [System.Windows.Automation.AutomationElement]::FocusedElement
$res = Find-Match $root 0
"""
    try:
        proc = subprocess.run(
            ["powershell", "-NoProfile", "-NonInteractive", "-Command", ps_script],
            capture_output=True,
            text=True,
            timeout=4.5,
            creationflags=0x08000000,
        )
        for line in (proc.stdout or "").splitlines():
            if line.startswith("FOUND|"):
                parts = line.split("|", 3)
                cx, cy, matched_name = int(parts[1]), int(parts[2]), parts[3]
                _win32_mouse_click(cx, cy)
                return True, f"Hice clic en “{matched_name}” en tu PC ({cx}, {cy})."
    except Exception:
        pass
    return False, f"No encontré el botón “{target_text}” en la pantalla de tu PC."


def _win32_mouse_click(x: float, y: float, double_click: bool = False, right_click: bool = False) -> str:
    """Moves mouse cursor and performs a physical human click on Windows 11."""
    if sys.platform != "win32":
        return f"Clic simulado en ({int(x)}, {int(y)})."

    sw = ctypes.windll.user32.GetSystemMetrics(0)
    sh = ctypes.windll.user32.GetSystemMetrics(1)
    px = int(x * sw) if (0.01 <= x <= 1.0 and 0.01 <= y <= 1.0) else int(x)
    py = int(y * sh) if (0.01 <= x <= 1.0 and 0.01 <= y <= 1.0) else int(y)
    px = max(2, min(sw - 3, px))
    py = max(2, min(sh - 3, py))

    ctypes.windll.user32.SetCursorPos(px, py)
    time.sleep(0.03)
    MOUSEEVENTF_LEFTDOWN, MOUSEEVENTF_LEFTUP = 0x0002, 0x0004
    MOUSEEVENTF_RIGHTDOWN, MOUSEEVENTF_RIGHTUP = 0x0008, 0x0010

    if right_click:
        ctypes.windll.user32.mouse_event(MOUSEEVENTF_RIGHTDOWN, 0, 0, 0, 0)
        ctypes.windll.user32.mouse_event(MOUSEEVENTF_RIGHTUP, 0, 0, 0, 0)
        return f"Clic derecho realizado en tu PC ({px}, {py})."

    clicks = 2 if double_click else 1
    for _ in range(clicks):
        ctypes.windll.user32.mouse_event(MOUSEEVENTF_LEFTDOWN, 0, 0, 0, 0)
        time.sleep(0.02)
        ctypes.windll.user32.mouse_event(MOUSEEVENTF_LEFTUP, 0, 0, 0, 0)
        time.sleep(0.04)
    return f"{'Doble clic' if double_click else 'Clic'} realizado en la pantalla de tu PC ({px}, {py})."


def _win32_mouse_scroll(direction: str) -> str:
    """
    Scrolls/swipes the active Windows window using mouse-wheel events.
    Supports both literal touch gestures (`swipe_up`, `swipe_down`) and content semantics
    (`scroll_up`, `scroll_down`) so Android and Windows behave consistently.
    """
    if sys.platform != "win32":
        return f"Scroll ({direction}) simulado."

    MOUSEEVENTF_WHEEL = 0x0800
    MOUSEEVENTF_HWHEEL = 0x01000
    d = direction.lower().strip().replace("-", "_")

    def wheel(delta: int) -> None:
        for _ in range(5):
            ctypes.windll.user32.mouse_event(MOUSEEVENTF_WHEEL, 0, 0, delta, 0)
            time.sleep(0.025)

    # Literal touch semantics: finger follows the requested direction.
    if d in ("swipe_up", "gesture_up") or "hacia arriba" in d:
        wheel(-120)  # Touch swipe upward scrolls content downward.
        return "Deslicé hacia arriba en tu PC."
    if d in ("swipe_down", "gesture_down") or "hacia abajo" in d:
        wheel(120)   # Touch swipe downward scrolls content upward.
        return "Deslicé hacia abajo en tu PC."

    # Content/page semantics.
    if d in ("scroll_down", "down", "abajo", "baja", "siguiente", "page_down"):
        wheel(-120)
        return "Bajé la página en tu PC."
    if d in ("scroll_up", "up", "arriba", "sube", "page_up"):
        wheel(120)
        return "Subí la página en tu PC."

    if any(w in d for w in ("left", "izquierda")):
        ctypes.windll.user32.mouse_event(MOUSEEVENTF_HWHEEL, 0, 0, -240, 0)
        return "Deslicé a la izquierda en tu PC."
    if any(w in d for w in ("right", "derecha")):
        ctypes.windll.user32.mouse_event(MOUSEEVENTF_HWHEEL, 0, 0, 240, 0)
        return "Deslicé a la derecha en tu PC."

    wheel(-120)
    return "Bajé la página en tu PC."


def _win32_read_active_screen() -> str:
    """Reads the active Windows foreground window title and visible controls."""
    if sys.platform != "win32":
        return "Ventana activa: Entorno de escritorio."
    hwnd = ctypes.windll.user32.GetForegroundWindow()
    length = ctypes.windll.user32.GetWindowTextLengthW(hwnd)
    buf = ctypes.create_unicode_buffer(length + 1)
    ctypes.windll.user32.GetWindowTextW(hwnd, buf, length + 1)
    title = buf.value.strip() or "Escritorio de Windows"
    return f"En la pantalla de tu PC tienes abierta la ventana: “{title}”."


def _type_unicode_text_win32(text: str) -> None:
    """Types arbitrary Unicode text cleanly into the active Windows window using Win32 SendInput."""
    if sys.platform != "win32":
        return

    KEYEVENTF_UNICODE = 0x0004
    KEYEVENTF_KEYUP = 0x0002
    INPUT_KEYBOARD = 1

    class KEYBDINPUT(ctypes.Structure):
        _fields_ = [
            ("wVk", wintypes.WORD),
            ("wScan", wintypes.WORD),
            ("dwFlags", wintypes.DWORD),
            ("time", wintypes.DWORD),
            ("dwExtraInfo", ctypes.c_ulonglong),
        ]

    class INPUT_UNION(ctypes.Union):
        _fields_ = [("ki", KEYBDINPUT), ("pad", ctypes.c_byte * 32)]

    class INPUT(ctypes.Structure):
        _fields_ = [("type", wintypes.DWORD), ("u", INPUT_UNION)]

    for ch in text:
        code = ord(ch)
        down = INPUT(type=INPUT_KEYBOARD)
        down.u.ki = KEYBDINPUT(0, code, KEYEVENTF_UNICODE, 0, 0)
        up = INPUT(type=INPUT_KEYBOARD)
        up.u.ki = KEYBDINPUT(0, code, KEYEVENTF_UNICODE | KEYEVENTF_KEYUP, 0, 0)
        ctypes.windll.user32.SendInput(1, ctypes.byref(down), ctypes.sizeof(INPUT))
        ctypes.windll.user32.SendInput(1, ctypes.byref(up), ctypes.sizeof(INPUT))
        time.sleep(0.012)


ALLOWED_LLM_HOSTS = {
    "api.groq.com",
    "generativelanguage.googleapis.com",
    "api.cerebras.ai",
    "openrouter.ai",
    "api.mistral.ai",
}


def _sync_llm_proxy(req_data: Dict[str, Any]) -> tuple[int, Dict[str, Any]]:
    """
    Executes HTTPS calls (GET `/models` discovery + POST `/chat/completions`)
    directly from Python so browser CORS restrictions never interfere.
    """
    target_url = str(req_data.get("url", "")).strip()
    http_method = str(req_data.get("method", "POST")).strip().upper()
    if http_method not in ("GET", "POST"):
        http_method = "POST"

    parsed = urllib.parse.urlparse(target_url)
    if parsed.scheme != "https" or parsed.hostname not in ALLOWED_LLM_HOSTS:
        return 400, {"ok": False, "error": f"Host no permitido: {parsed.hostname}"}

    headers_in = req_data.get("headers") if isinstance(req_data.get("headers"), dict) else {}
    body_obj = req_data.get("body")
    body_bytes = (
        json.dumps(body_obj).encode("utf-8")
        if (http_method == "POST" and body_obj is not None)
        else None
    )

    out_headers = {
        "Accept": "application/json",
        "User-Agent": "JARVIS-Spatial-Desktop/1.0",
    }
    if http_method == "POST":
        out_headers["Content-Type"] = "application/json"

    for k, v in headers_in.items():
        if isinstance(v, str) and v.strip():
            out_headers[k] = v.strip()

    req = urllib.request.Request(
        target_url,
        data=body_bytes,
        headers=out_headers,
        method=http_method,
    )

    ctx = ssl.create_default_context()
    try:
        with urllib.request.urlopen(req, timeout=14, context=ctx) as resp:
            raw_text = resp.read().decode("utf-8", errors="replace")
            try:
                parsed_json = json.loads(raw_text)
            except Exception:
                parsed_json = {"raw": raw_text}
            return 200, {"ok": True, "status": resp.status, "data": parsed_json}
    except urllib.error.HTTPError as http_err:
        err_body = http_err.read().decode("utf-8", errors="replace")
        short_msg = err_body[:240]
        try:
            err_json = json.loads(err_body)
            if isinstance(err_json, dict):
                err_obj = err_json.get("error")
                if isinstance(err_obj, dict) and err_obj.get("message"):
                    short_msg = str(err_obj["message"])
                elif err_json.get("message"):
                    short_msg = str(err_json["message"])
        except Exception:
            pass
        return 200, {
            "ok": False,
            "status": http_err.code,
            "error": f"HTTP {http_err.code}: {short_msg}",
        }
    except Exception as exc:
        return 200, {"ok": False, "status": 502, "error": str(exc)}


async def handle_llm_proxy(body: Dict[str, Any]) -> tuple[int, Dict[str, Any]]:
    return await asyncio.to_thread(_sync_llm_proxy, body)


async def handle_tts(body: Dict[str, Any]) -> Dict[str, Any]:
    text = str(body.get("text", "")).strip()
    voice = str(body.get("voice", "es-PE-CamilaNeural") or "es-MX-DaliaNeural")
    rate = str(body.get("rate", "+4%"))

    if not text or not HAS_EDGE_TTS:
        return {
            "ok": False,
            "fallback": "browser_speech_synthesis",
            "message": "Usando síntesis de voz integrada del sistema.",
        }

    try:
        communicate = edge_tts.Communicate(text=text[:1200], voice=voice, rate=rate)
        audio_buffer = io.BytesIO()
        async for chunk in communicate.stream():
            if chunk.get("type") == "audio" and chunk.get("data"):
                audio_buffer.write(chunk["data"])

        encoded = base64.b64encode(audio_buffer.getvalue()).decode("ascii")
        return {
            "ok": True,
            "mime_type": "audio/mpeg",
            "voice": voice,
            "audio_base64": encoded,
        }
    except Exception as exc:
        return {
            "ok": False,
            "fallback": "browser_speech_synthesis",
            "message": f"Fallback TTS: {exc}",
        }


async def handle_execute(body: Dict[str, Any]) -> tuple[int, Dict[str, Any]]:
    cmd = str(body.get("command_type", "")).strip()
    payload = body.get("payload") if isinstance(body.get("payload"), dict) else {}
    dry_run = bool(body.get("dry_run", False))
    is_win = sys.platform == "win32"

    if cmd == "GET_TELEMETRY":
        snap = collect_system_telemetry()
        summary = (
            f"Telemetría activa en {snap['hostname']}: CPU al {snap['cpu_percent']}%, "
            f"memoria al {snap['ram_percent']}% ({snap['ram_used_gb']} de {snap['ram_total_gb']} GB)."
        )
        return 200, {"ok": True, "command_type": cmd, "response_text": summary, "telemetry": snap}

    if cmd == "OPEN_URL":
        url = str(payload.get("url", "")).strip()
        if not url.startswith(("https://", "http://")):
            return 400, {"ok": False, "detail": "URL inválida; requiere http/https."}
        if not dry_run and (is_win or os.environ.get("DISPLAY")):
            webbrowser.open(url)
        return 200, {"ok": True, "command_type": cmd, "response_text": f"Abriendo {url} en tu computadora."}

    if cmd == "OPEN_APP":
        raw_app = str(payload.get("app_name", "")).strip().lower()
        executable = SAFE_WINDOWS_APPS.get(raw_app)
        if not executable:
            for key, target in SAFE_WINDOWS_APPS.items():
                if key in raw_app or (raw_app and raw_app in key):
                    executable = target
                    break
        if not executable:
            return 200, {
                "ok": False,
                "command_type": cmd,
                "response_text": f"La aplicación '{raw_app}' no está en la lista segura permitida.",
            }
        if not dry_run and is_win:
            subprocess.Popen(["cmd", "/c", "start", "", executable], shell=False)
        return 200, {"ok": True, "command_type": cmd, "response_text": f"Iniciando {raw_app.title()} en Windows."}

    if cmd == "TYPE_TEXT":
        text_to_type = str(payload.get("text", ""))
        auto_submit = bool(payload.get("submit", False))
        if not text_to_type:
            return 400, {"ok": False, "detail": "Texto vacío para TYPE_TEXT."}
        if not dry_run and is_win:
            await asyncio.to_thread(_type_unicode_text_win32, text_to_type)
            if auto_submit:
                _send_windows_vk(0x0D)  # VK_RETURN (Enter)
        return 200, {
            "ok": True,
            "command_type": cmd,
            "response_text": f"Texto escrito en tu PC ({len(text_to_type)} caracteres){' y enviado con Enter' if auto_submit else ''}.",
        }

    if cmd == "SCREEN_TAP":
        target_text = str(payload.get("target_text") or payload.get("text") or "").strip()
        double_click = bool(payload.get("double_click", False))
        right_click = bool(payload.get("right_click", False))
        if target_text:
            if dry_run:
                return 200, {"ok": True, "command_type": cmd, "response_text": f"Clic simulado en {target_text}."}
            ok, msg = await asyncio.to_thread(_click_element_by_text_uia, target_text)
            return 200, {"ok": ok, "command_type": cmd, "response_text": msg}

        x = float(payload.get("x", 0.5))
        y = float(payload.get("y", 0.5))
        msg = await asyncio.to_thread(_win32_mouse_click, x, y, double_click, right_click)
        return 200, {"ok": True, "command_type": cmd, "response_text": msg}

    if cmd == "SCREEN_SWIPE":
        direction = str(payload.get("direction", "down"))
        msg = await asyncio.to_thread(_win32_mouse_scroll, direction)
        return 200, {"ok": True, "command_type": cmd, "response_text": msg}

    if cmd == "SYSTEM_NAV":
        nav = str(payload.get("action", "back")).lower().strip()
        if not dry_run and is_win:
            if nav in ("back", "atras", "atrás", "volver"):
                _send_windows_combo(0x12, 0x25)  # Alt + Left Arrow
                msg = "Regresé atrás en tu PC."
            elif nav in ("home", "inicio", "escritorio", "desktop"):
                _send_windows_combo(0x5B, 0x44)  # Win + D (Show Desktop)
                msg = "Mostrando el escritorio de tu PC."
            elif nav in ("recents", "recientes", "apps"):
                _send_windows_combo(0x5B, 0x09)  # Win + Tab (Task View)
                msg = "Abrí la vista de tareas en tu PC."
            elif nav in ("notifications", "notificaciones"):
                _send_windows_combo(0x5B, 0x4E)  # Win + N
                msg = "Abrí las notificaciones de Windows."
            elif nav in ("quick_settings", "ajustes_rapidos", "panel_control"):
                _send_windows_combo(0x5B, 0x41)  # Win + A (Quick Settings)
                msg = "Abrí el panel de ajuste rápido de Windows."
            elif nav in ("screenshot", "captura"):
                _send_windows_combo(0x5B, 0x2C)  # Win + PrintScreen (saves straight to Pictures/Screenshots)
                msg = "Captura de pantalla guardada en tu PC."
            elif nav in ("close", "cerrar"):
                _send_windows_combo(0x12, 0x73)  # Alt + F4
                msg = "Cerré la ventana actual."
            elif nav in ("lock", "bloquear"):
                subprocess.Popen(["rundll32.exe", "user32.dll,LockWorkStation"])
                msg = "PC bloqueada."
            else:
                _send_windows_combo(0x12, 0x25)
                msg = "Acción de sistema ejecutada en tu PC."
        else:
            msg = f"Navegación {nav} procesada."
        return 200, {"ok": True, "command_type": cmd, "response_text": msg}

    if cmd == "READ_SCREEN":
        msg = _win32_read_active_screen()
        return 200, {"ok": True, "command_type": cmd, "response_text": msg}

    if cmd == "MEDIA_CONTROL":
        action = str(payload.get("action", "play_pause")).lower()
        vk_map = {"play_pause": 0xB3, "next": 0xB0, "previous": 0xB1, "mute": 0xAD}
        if not dry_run:
            _send_windows_vk(vk_map.get(action, 0xB3))
        return 200, {"ok": True, "command_type": cmd, "response_text": f"Control multimedia ejecutado ({action})."}

    if cmd == "SET_VOLUME":
        level = max(0, min(100, int(payload.get("level", 50))))
        if not dry_run and is_win:
            steps = max(1, abs(level - 50) // 4)
            vk = 0xAF if level >= 50 else 0xAE
            for _ in range(min(steps, 15)):
                _send_windows_vk(vk)
        return 200, {"ok": True, "command_type": cmd, "response_text": f"Volumen ajustado al {level}%."}

    if cmd == "SYSTEM_POWER":
        power_action = str(payload.get("action", "lock")).lower()
        confirmed = bool(payload.get("confirmed", True))
        if not confirmed:
            return 200, {"ok": False, "command_type": cmd, "response_text": "Acción cancelada."}

        if not dry_run and is_win:
            if power_action == "lock":
                subprocess.Popen(["rundll32.exe", "user32.dll,LockWorkStation"])
            elif power_action == "shutdown":
                subprocess.Popen(["shutdown", "/s", "/t", "15", "/c", "JARVIS: Apagado en 15s"])
            elif power_action == "restart":
                subprocess.Popen(["shutdown", "/r", "/t", "15", "/c", "JARVIS: Reinicio en 15s"])
            elif power_action == "cancel":
                subprocess.Popen(["shutdown", "/a"])

        labels = {
            "lock": "Estación de trabajo bloqueada.",
            "shutdown": "Secuencia de apagado iniciada en Windows (15s de margen).",
            "restart": "Secuencia de reinicio iniciada en Windows (15s de margen).",
            "cancel": "Secuencia de apagado anulada.",
        }
        return 200, {"ok": True, "command_type": cmd, "response_text": labels.get(power_action, "Listo.")}

    if cmd == "SPEAK_TEXT":
        text = str(payload.get("text", "Listo."))[:1200]
        # Android Guardian sends source=guardian with delivery=windows_native so the tray/background PC can speak.
        if str(payload.get("source", "")).lower() == "guardian":
            try:
                repeats = int(payload.get("repeats", 3))
                interval_seconds = int(payload.get("interval_seconds", 45))
            except Exception:
                repeats, interval_seconds = 3, 45
            if not dry_run and str(payload.get("__ui", "")).lower() != "react":
                # LAN path from Android: enqueue so the orb/station can surface it.
                # React already renders its own alert for the Supabase path.
                try:
                    guardian_add_alert(
                        "Android",
                        "Vigía Android · urgente",
                        text,
                        {"advice": "Aviso urgente desde tu Android: atiende el mensaje o la llamada.", "priority": "URGENT"},
                    )
                except Exception:
                    pass
                asyncio.create_task(asyncio.to_thread(guardian_speak_sequence, text, repeats, interval_seconds))
            return 200, {"ok": True, "command_type": cmd, "response_text": "Vigía Windows: 3 avisos calmados programados (o silencio si son horas de quietud)."}
        return 200, {"ok": True, "command_type": cmd, "response_text": text}

    return 400, {"ok": False, "detail": f"Comando no soportado: {cmd}"}


# ---------------------------------------------------------------------------
# Lightweight Pure-Python Asyncio HTTP Server (Zero FastAPI/Pydantic Rust deps)
# ---------------------------------------------------------------------------
STATUS_TEXT = {
    200: "OK",
    204: "No Content",
    400: "Bad Request",
    403: "Forbidden",
    404: "Not Found",
    500: "Internal Server Error",
}


# Static UI directory produced by `npm run build` (`windows-desktop/dist`)
DIST_DIR = (Path(__file__).resolve().parent.parent / "dist").resolve()


def _build_raw_response(status: int, content_type: str, body_bytes: bytes) -> bytes:
    headers = [
        f"HTTP/1.1 {status} {STATUS_TEXT.get(status, 'OK')}",
        f"Content-Type: {content_type}",
        f"Content-Length: {len(body_bytes)}",
        "Access-Control-Allow-Origin: *",
        "Access-Control-Allow-Methods: GET, POST, OPTIONS",
        "Access-Control-Allow-Headers: Content-Type, Authorization",
        "Cache-Control: no-cache",
        "Connection: close",
        "",
        "",
    ]
    return "\r\n".join(headers).encode("ascii") + body_bytes


def _build_http_response(status: int, payload: Dict[str, Any] | None = None) -> bytes:
    body_bytes = json.dumps(payload).encode("utf-8") if payload is not None else b""
    return _build_raw_response(status, "application/json; charset=utf-8", body_bytes)


def _serve_static_ui(path: str) -> bytes | None:
    if not DIST_DIR.exists():
        return None
    rel = path.lstrip("/") or "index.html"
    candidate = (DIST_DIR / rel).resolve()
    if not str(candidate).startswith(str(DIST_DIR)) or not candidate.is_file():
        candidate = DIST_DIR / "index.html"
    if not candidate.is_file():
        return None

    mime, _ = mimetypes.guess_type(str(candidate))
    if candidate.suffix == ".js":
        mime = "application/javascript; charset=utf-8"
    elif candidate.suffix == ".css":
        mime = "text/css; charset=utf-8"
    elif candidate.suffix == ".svg":
        mime = "image/svg+xml"
    elif not mime:
        mime = "text/html; charset=utf-8"

    return _build_raw_response(200, mime, candidate.read_bytes())


async def _handle_client(reader: asyncio.StreamReader, writer: asyncio.StreamWriter) -> None:
    try:
        header_block = await asyncio.wait_for(reader.readuntil(b"\r\n\r\n"), timeout=10.0)
        header_text = header_block.decode("iso-8859-1")
        lines = header_text.split("\r\n")
        request_line = lines[0].split(" ")
        if len(request_line) < 2:
            writer.write(_build_http_response(400, {"ok": False}))
            await writer.drain()
            return

        method = request_line[0].upper()
        raw_path = request_line[1].split("?", 1)[0]
        # Normalize optional `/sidecar` prefix so compiled UI & dev UI share one backend seamlessly
        path = raw_path[8:] if raw_path.startswith("/sidecar/") else raw_path
        peer = writer.get_extra_info("peername")
        client_ip = str(peer[0]) if isinstance(peer, tuple) and peer else "127.0.0.1"
        is_loopback = client_ip in ("127.0.0.1", "::1", "localhost")

        # Non-PIN endpoints are strictly restricted to local loopback on this PC
        if not is_loopback and not path.startswith("/lan/"):
            writer.write(_build_http_response(403, {"ok": False, "detail": "Solo permitido vía puente PIN /lan/*"}))
            await writer.drain()
            return

        content_length = 0
        for line in lines[1:]:
            if line.lower().startswith("content-length:"):
                content_length = int(line.split(":", 1)[1].strip())

        body_raw = b""
        if content_length > 0:
            body_raw = await asyncio.wait_for(reader.readexactly(content_length), timeout=10.0)

        if method == "OPTIONS":
            writer.write(_build_http_response(204, None))
            await writer.drain()
            return

        if method == "GET" and path == "/health":
            resp = _build_http_response(
                200,
                {"status": "online", "service": "jarvis-windows-sidecar", "telemetry": collect_system_telemetry()},
            )
        elif method == "GET" and path == "/telemetry":
            snap = collect_system_telemetry()
            snap["lan_bridge"] = get_lan_pairing_status()
            resp = _build_http_response(200, snap)
        elif method == "GET" and path == "/lan/info":
            resp = _build_http_response(200, get_lan_pairing_status())
        elif method == "GET" and path == "/guardian/status":
            resp = _build_http_response(200, guardian_status())
        elif method == "POST" and path == "/guardian/toggle":
            data = json.loads(body_raw.decode("utf-8") or "{}")
            resp = _build_http_response(200, set_guardian_enabled(bool(data.get("enabled", False))))
        elif method == "POST" and path == "/guardian/config":
            data = json.loads(body_raw.decode("utf-8") or "{}")
            resp = _build_http_response(200, update_guardian_config(data if isinstance(data, dict) else {}))
        elif method == "GET" and path == "/guardian/alerts":
            resp = _build_http_response(200, {"alerts": guardian_get_alerts(10), "guardian": guardian_status()})
        elif method == "POST" and path == "/guardian/ack":
            resp = _build_http_response(200, {"ok": True, "cleared": guardian_clear_alerts()})
        elif method == "POST" and path == "/lan/pair":
            data = json.loads(body_raw.decode("utf-8") or "{}")
            pin = str(data.get("pin", "")).strip()
            if pin != PAIRING_PIN:
                resp = _build_http_response(403, {"ok": False, "error": "Código PIN incorrecto."})
            else:
                PAIRED_ANDROID_INFO["device_name"] = str(data.get("device_name", "Android"))
                PAIRED_ANDROID_INFO["last_seen"] = time.time()
                resp = _build_http_response(
                    200,
                    {
                        "ok": True,
                        "host_name": platform.node() or "Windows-11-PC",
                        "message": "Vinculación directa completada.",
                    },
                )
        elif method == "POST" and path == "/lan/command-to-pc":
            data = json.loads(body_raw.decode("utf-8") or "{}")
            pin = str(data.get("pin", "")).strip()
            if pin != PAIRING_PIN:
                resp = _build_http_response(403, {"ok": False, "error": "PIN inválido."})
            else:
                PAIRED_ANDROID_INFO["device_name"] = str(data.get("device_name", PAIRED_ANDROID_INFO["device_name"] or "Android"))
                PAIRED_ANDROID_INFO["last_seen"] = time.time()
                status_code, result = await handle_execute(data)
                resp = _build_http_response(status_code, result)
        elif method == "POST" and path == "/lan/queue-for-android":
            data = json.loads(body_raw.decode("utf-8") or "{}")
            cmd_item = {
                "id": f"lan-{int(time.time() * 1000)}",
                "command_type": str(data.get("command_type", "SPEAK_TEXT")),
                "payload": data.get("payload") if isinstance(data.get("payload"), dict) else {},
                "created_at": time.time(),
            }
            PENDING_ANDROID_QUEUE.append(cmd_item)
            del PENDING_ANDROID_QUEUE[:-20]
            resp = _build_http_response(200, {"ok": True, "queued": cmd_item})
        elif method == "GET" and path == "/lan/poll-android":
            # Read query param ?pin=XXXXXX&device=...
            raw_query = request_line[1].split("?", 1)[1] if "?" in request_line[1] else ""
            q = urllib.parse.parse_qs(raw_query)
            pin = (q.get("pin") or [""])[0].strip()
            dev_name = (q.get("device") or ["Android"])[0].strip()
            if pin != PAIRING_PIN:
                resp = _build_http_response(403, {"ok": False, "error": "PIN inválido."})
            else:
                PAIRED_ANDROID_INFO["device_name"] = dev_name
                PAIRED_ANDROID_INFO["last_seen"] = time.time()
                items = list(PENDING_ANDROID_QUEUE)
                PENDING_ANDROID_QUEUE.clear()
                resp = _build_http_response(200, {"ok": True, "commands": items})
        elif method == "POST" and path == "/tts":
            data = json.loads(body_raw.decode("utf-8") or "{}")
            result = await handle_tts(data)
            resp = _build_http_response(200, result)
        elif method == "POST" and path == "/llm-proxy":
            data = json.loads(body_raw.decode("utf-8") or "{}")
            status_code, result = await handle_llm_proxy(data)
            resp = _build_http_response(status_code, result)
        elif method == "POST" and path == "/execute":
            data = json.loads(body_raw.decode("utf-8") or "{}")
            status_code, result = await handle_execute(data)
            resp = _build_http_response(status_code, result)
        elif method in ("GET", "HEAD"):
            static_resp = _serve_static_ui(raw_path)
            if static_resp is not None:
                resp = static_resp
            else:
                resp = _build_http_response(404, {"ok": False, "detail": f"Ruta no encontrada: {path}"})
        else:
            resp = _build_http_response(404, {"ok": False, "detail": f"Ruta no encontrada: {path}"})

        writer.write(resp)
        await writer.drain()
    except Exception as exc:
        try:
            writer.write(_build_http_response(500, {"ok": False, "detail": str(exc)}))
            await writer.drain()
        except Exception:
            pass
    finally:
        writer.close()
        try:
            await writer.wait_closed()
        except Exception:
            pass


async def _guardian_loop() -> None:
    # Poll Windows toast notifications only when the user explicitly enables Guardian.
    while True:
        try:
            await asyncio.to_thread(poll_notifications_once)
        except Exception:
            pass
        await asyncio.sleep(5.0)


async def run_server() -> None:
    if sys.platform == "win32":
        # Prime initial CPU delta measurement
        _win32_cpu_percent()

    asyncio.create_task(_guardian_loop())
    port = int(os.environ.get("JARVIS_SIDECAR_PORT", "8765"))
    # Bind 0.0.0.0 so paired Android phones on the same Wi-Fi can connect via 6-digit PIN
    server = await asyncio.start_server(_handle_client, host="0.0.0.0", port=port)
    print(f"JARVIS Windows Native Sidecar activo en http://127.0.0.1:{port} | LAN {get_lan_ip()}:{port} | PIN: {PAIRING_PIN}")
    print(f"Capacidades: edge-tts={'ACTIVO' if HAS_EDGE_TTS else 'FALLBACK SISTEMA'} | Win32 API={'ACTIVO' if sys.platform == 'win32' else 'LINUX SANDBOX'}")
    async with server:
        await server.serve_forever()


if __name__ == "__main__":
    try:
        asyncio.run(run_server())
    except KeyboardInterrupt:
        print("\nJARVIS Sidecar detenido.")
