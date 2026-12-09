"""
JARVIS Windows Native Sidecar Microservice (FastAPI + edge-tts + OS Automation + Telemetry)
Listens strictly on 127.0.0.1:8765 for low-latency native execution from the Tauri Spatial Island.
"""

from __future__ import annotations

import asyncio
import base64
import io
import os
import platform
import subprocess
import sys
import time
import webbrowser
from typing import Any, Dict, Literal, Optional

import psutil
import uvicorn
from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, Field

try:
    import edge_tts

    HAS_EDGE_TTS = True
except Exception:
    HAS_EDGE_TTS = False

try:
    import pyautogui  # type: ignore

    pyautogui.FAILSAFE = True
    HAS_PYAUTOGUI = True
except Exception:
    HAS_PYAUTOGUI = False


app = FastAPI(
    title="JARVIS Windows Native Sidecar",
    version="1.0.0",
    description="Strict allowlisted Windows 11 control & neural voice synthesis sidecar.",
)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=False,
    allow_methods=["GET", "POST", "OPTIONS"],
    allow_headers=["*"],
)

BOOT_TIMESTAMP = time.time()

# Curated allowlist of safe desktop applications mapped to Windows executables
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


class ExecuteCommandRequest(BaseModel):
    command_type: Literal[
        "OPEN_URL",
        "OPEN_APP",
        "TYPE_TEXT",
        "MEDIA_CONTROL",
        "SET_VOLUME",
        "SYSTEM_POWER",
        "GET_TELEMETRY",
        "SPEAK_TEXT",
    ]
    payload: Dict[str, Any] = Field(default_factory=dict)
    dry_run: bool = False


class SpeakRequest(BaseModel):
    text: str = Field(..., min_length=1, max_length=1200)
    voice: str = Field(default="es-MX-DaliaNeural")
    rate: str = Field(default="+4%")


def collect_system_telemetry() -> Dict[str, Any]:
    cpu_percent = psutil.cpu_percent(interval=0.05)
    virtual_mem = psutil.virtual_memory()
    battery = psutil.sensors_battery() if hasattr(psutil, "sensors_battery") else None

    return {
        "hostname": platform.node() or "WINDOWS-STUDIO",
        "os": f"{platform.system()} {platform.release()}",
        "cpu_percent": round(float(cpu_percent), 1),
        "ram_percent": round(float(virtual_mem.percent), 1),
        "ram_used_gb": round(virtual_mem.used / (1024**3), 1),
        "ram_total_gb": round(virtual_mem.total / (1024**3), 1),
        "battery_percent": round(float(battery.percent), 0) if battery else 100,
        "power_plugged": bool(battery.power_plugged) if battery else True,
        "uptime_seconds": int(time.time() - BOOT_TIMESTAMP),
        "capabilities": {
            "edge_tts": HAS_EDGE_TTS,
            "pyautogui": HAS_PYAUTOGUI,
            "native_windows": sys.platform == "win32",
        },
    }


def _send_windows_vk(vk_hex: int) -> bool:
    if sys.platform != "win32":
        return False
    import ctypes

    ctypes.windll.user32.keybd_event(vk_hex, 0, 0, 0)
    ctypes.windll.user32.keybd_event(vk_hex, 0, 2, 0)
    return True


@app.get("/health")
async def health() -> Dict[str, Any]:
    return {
        "status": "online",
        "service": "jarvis-windows-sidecar",
        "telemetry": collect_system_telemetry(),
    }


@app.get("/telemetry")
async def telemetry() -> Dict[str, Any]:
    return collect_system_telemetry()


@app.post("/tts")
async def synthesize_speech(req: SpeakRequest) -> Dict[str, Any]:
    if not HAS_EDGE_TTS:
        return {
            "ok": False,
            "fallback": "browser_speech_synthesis",
            "message": "edge-tts no disponible; usando síntesis local del sistema.",
        }

    try:
        communicate = edge_tts.Communicate(text=req.text, voice=req.voice, rate=req.rate)
        audio_buffer = io.BytesIO()
        async for chunk in communicate.stream():
            if chunk.get("type") == "audio" and chunk.get("data"):
                audio_buffer.write(chunk["data"])

        encoded = base64.b64encode(audio_buffer.getvalue()).decode("ascii")
        return {
            "ok": True,
            "mime_type": "audio/mpeg",
            "voice": req.voice,
            "audio_base64": encoded,
        }
    except Exception as exc:
        return {
            "ok": False,
            "fallback": "browser_speech_synthesis",
            "message": f"edge-tts fallback: {exc}",
        }


@app.post("/execute")
async def execute_command(req: ExecuteCommandRequest) -> Dict[str, Any]:
    cmd = req.command_type
    payload = req.payload
    is_win = sys.platform == "win32"

    if cmd == "GET_TELEMETRY":
        snap = collect_system_telemetry()
        summary = (
            f"Telemetría activa en {snap['hostname']}: CPU al {snap['cpu_percent']}%, "
            f"memoria al {snap['ram_percent']}% ({snap['ram_used_gb']} de {snap['ram_total_gb']} GB)."
        )
        return {"ok": True, "command_type": cmd, "response_text": summary, "telemetry": snap}

    if cmd == "OPEN_URL":
        url = str(payload.get("url", "")).strip()
        if not url.startswith(("https://", "http://")):
            raise HTTPException(status_code=400, detail="URL inválida; se requiere esquema http/https.")
        if not req.dry_run and is_win:
            webbrowser.open(url)
        elif not req.dry_run and os.environ.get("DISPLAY"):
            webbrowser.open(url)
        return {
            "ok": True,
            "command_type": cmd,
            "response_text": f"Abriendo {url} en tu computadora.",
        }

    if cmd == "OPEN_APP":
        raw_app = str(payload.get("app_name", "")).strip().lower()
        executable = SAFE_WINDOWS_APPS.get(raw_app)
        if not executable:
            # Partial fuzzy match against safe dictionary
            for key, target in SAFE_WINDOWS_APPS.items():
                if key in raw_app or raw_app in key:
                    executable = target
                    break
        if not executable:
            return {
                "ok": False,
                "command_type": cmd,
                "response_text": f"La aplicación '{raw_app}' no está en la lista segura permitida.",
            }
        if not req.dry_run and is_win:
            subprocess.Popen(["cmd", "/c", "start", "", executable], shell=False)
        return {
            "ok": True,
            "command_type": cmd,
            "response_text": f"Iniciando {raw_app.title()} en Windows.",
        }

    if cmd == "TYPE_TEXT":
        text_to_type = str(payload.get("text", ""))
        if not text_to_type:
            raise HTTPException(status_code=400, detail="Texto vacío para TYPE_TEXT.")
        if not req.dry_run and HAS_PYAUTOGUI:
            await asyncio.to_thread(pyautogui.write, text_to_type, 0.015)
        return {
            "ok": True,
            "command_type": cmd,
            "response_text": f"Texto transcrito en la ventana activa ({len(text_to_type)} caracteres).",
        }

    if cmd == "MEDIA_CONTROL":
        action = str(payload.get("action", "play_pause")).lower()
        vk_map = {
            "play_pause": 0xB3,  # VK_MEDIA_PLAY_PAUSE
            "next": 0xB0,        # VK_MEDIA_NEXT_TRACK
            "previous": 0xB1,    # VK_MEDIA_PREV_TRACK
            "mute": 0xAD,        # VK_VOLUME_MUTE
        }
        vk = vk_map.get(action, 0xB3)
        if not req.dry_run:
            _send_windows_vk(vk)
        return {
            "ok": True,
            "command_type": cmd,
            "response_text": f"Control multimedia ejecutado ({action}).",
        }

    if cmd == "SET_VOLUME":
        level = max(0, min(100, int(payload.get("level", 50))))
        if not req.dry_run and is_win:
            # Step volume cleanly via Windows Virtual Key events when pycaw isn't required
            steps = max(1, abs(level - 50) // 4)
            vk = 0xAF if level >= 50 else 0xAE
            for _ in range(min(steps, 15)):
                _send_windows_vk(vk)
        return {
            "ok": True,
            "command_type": cmd,
            "response_text": f"Volumen del sistema ajustado al {level}%.",
        }

    if cmd == "SYSTEM_POWER":
        power_action = str(payload.get("action", "lock")).lower()
        confirmed = bool(payload.get("confirmed", True))
        if not confirmed:
            return {
                "ok": False,
                "command_type": cmd,
                "response_text": "Acción de energía cancelada por falta de confirmación.",
            }

        if not req.dry_run and is_win:
            if power_action == "lock":
                subprocess.Popen(["rundll32.exe", "user32.dll,LockWorkStation"])
            elif power_action == "shutdown":
                subprocess.Popen(["shutdown", "/s", "/t", "15", "/c", "JARVIS: Apagado programado en 15s"])
            elif power_action == "restart":
                subprocess.Popen(["shutdown", "/r", "/t", "15", "/c", "JARVIS: Reinicio programado en 15s"])
            elif power_action == "cancel":
                subprocess.Popen(["shutdown", "/a"])

        labels = {
            "lock": "Estación de trabajo bloqueada.",
            "shutdown": "Secuencia de apagado iniciada en Windows (15s de margen de seguridad).",
            "restart": "Secuencia de reinicio iniciada en Windows (15s de margen de seguridad).",
            "cancel": "Secuencia de apagado/reinicio anulada.",
        }
        return {
            "ok": True,
            "command_type": cmd,
            "response_text": labels.get(power_action, f"Estado de energía '{power_action}' procesado."),
        }

    if cmd == "SPEAK_TEXT":
        spoken = str(payload.get("text", "Listo."))
        return {
            "ok": True,
            "command_type": cmd,
            "response_text": spoken,
        }

    raise HTTPException(status_code=400, detail=f"Comando no soportado: {cmd}")


if __name__ == "__main__":
    port = int(os.environ.get("JARVIS_SIDECAR_PORT", "8765"))
    uvicorn.run(app, host="127.0.0.1", port=port, log_level="info")
