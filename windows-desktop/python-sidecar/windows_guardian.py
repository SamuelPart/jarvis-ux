"""
JARVIS Windows Guardian — opt-in listener for Windows toast notifications.

The user must enable this explicitly and grant Windows notification access.
Full notification text is used only for local urgency triage; alerts stay in memory.
Nothing is written to disk except the tiny enabled/disabled preference.
"""

from __future__ import annotations

import base64
import datetime
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import time
import unicodedata
from typing import Any, Dict, List

CONFIG_PATH = Path(__file__).resolve().parent / ".jarvis_guardian.json"
ALERTS: List[Dict[str, Any]] = []
SEEN: Dict[str, float] = {}
MAX_ALERTS = 20
SEEN_TTL_SECONDS = 300

URGENT_PATTERNS = (
    "urgente", "urgencia", "emergencia", "critico", "critica", "ahora mismo",
    "ven ya", "ven ahora", "necesito ayuda", "no puedo respirar", "ambulancia",
    "hospital", "infarto", "accidente", "911", "responde ya", "contesta ahora",
    "asap", "emergency", "critical", "need help", "call me now", "answer now",
)
IMPORTANT_PATTERNS = (
    "importante", "prioridad", "hoy mismo", "para ya", "cliente", "entrega",
    "fecha limite", "deadline", "junta", "reunion", "llamada", "meeting", "now", "today",
)
FINANCIAL_PATTERNS = ("otp", "codigo", "verification code", "cvv", "pin", "clave", "password", "banco", "tarjeta", "fraude")
MEDICAL_PATTERNS = ("hospital", "ambulancia", "doctor", "infarto", "accidente", "911", "no puedo respirar", "sobredosis")
WORK_PATTERNS = ("cliente", "entrega", "deadline", "fecha limite", "junta", "reunion", "jefe", "oficina", "proyecto")


def _normalize(value: str) -> str:
    decomposed = unicodedata.normalize("NFD", (value or "").lower())
    return "".join(ch for ch in decomposed if unicodedata.category(ch) != "Mn").replace("_", " ").strip()


def _redact(value: str) -> str:
    value = re.sub(r"\b\d{4,8}\b", "código oculto", value or "")
    value = re.sub(r"(?i)(otp|pin|cvv|código)\s*[:=-]?\s*\d+", r"\1: código oculto", value)
    return value[:900]


def _advice_for(kind: str) -> str:
    return {
        "llamada": "Contesta ahora si puedes; si no puedes, devuelve la llamada en cuanto termines.",
        "salud": "Llama ahora a emergencias o a un profesional. No conduzcas mientras escribes.",
        "seguridad_financiera": "No compartas códigos, PIN ni claves. Verifica por el canal oficial de tu banco.",
        "trabajo": "Responde con una confirmación breve y propón el siguiente paso o una hora concreta.",
        "calendario": "Revisa la hora y prepara lo necesario; confirma o avisa si vas tarde.",
        "entrega": "Revisa dirección y horario; confirma solo por el canal oficial.",
    }.get(kind, "Atiéndela primero. Si no puedes responder, avisa cuándo lo harás.")


def triage(app_name: str, title: str, body: str) -> Dict[str, Any]:
    combined = _normalize(f"{title} {body}")
    app = _normalize(app_name)
    is_call = any(token in app for token in ("telefono", "phone", "telecom", "dialer", "call")) or any(
        token in combined for token in ("llamada entrante", "incoming call", "te esta llamando")
    )
    score = 7 if is_call else 0
    score += sum(5 for token in URGENT_PATTERNS if _normalize(token) in combined)
    score += sum(2 for token in IMPORTANT_PATTERNS if _normalize(token) in combined)
    score += sum(3 for token in FINANCIAL_PATTERNS if _normalize(token) in combined)
    score += sum(5 for token in MEDICAL_PATTERNS if _normalize(token) in combined)
    score += sum(2 for token in WORK_PATTERNS if _normalize(token) in combined)

    if is_call:
        kind = "llamada"
    elif any(_normalize(token) in combined for token in MEDICAL_PATTERNS):
        kind = "salud"
    elif any(_normalize(token) in combined for token in FINANCIAL_PATTERNS):
        kind = "seguridad_financiera"
    elif any(_normalize(token) in combined for token in WORK_PATTERNS):
        kind = "trabajo"
    elif "calendario" in combined or "calendar" in combined or "evento" in combined:
        kind = "calendario"
    elif "pedido" in combined or "delivery" in combined or "entrega" in combined:
        kind = "entrega"
    else:
        kind = "mensaje"

    if score >= 6:
        priority = "URGENT"
    elif score >= 3:
        priority = "IMPORTANT"
    else:
        priority = "NORMAL"

    return {
        "priority": priority,
        "kind": kind,
        "score": score,
        "is_call": is_call,
        "advice": _advice_for(kind),
    }


def _default_config() -> Dict[str, Any]:
    return {
        "enabled": False,
        "quiet_hours_enabled": True,
        "quiet_start_minutes": 23 * 60,
        "quiet_end_minutes": 7 * 60,
        "repeat_interval_seconds": 45,
    }


def load_guardian_config() -> Dict[str, Any]:
    cfg = _default_config()
    try:
        raw = json.loads(CONFIG_PATH.read_text(encoding="utf-8"))
        if isinstance(raw, dict):
            cfg.update({k: v for k, v in raw.items() if k in cfg})
    except Exception:
        pass
    cfg["enabled"] = bool(cfg.get("enabled", False))
    cfg["quiet_hours_enabled"] = bool(cfg.get("quiet_hours_enabled", True))
    try:
        cfg["quiet_start_minutes"] = int(cfg.get("quiet_start_minutes", 23 * 60)) % 1440
        cfg["quiet_end_minutes"] = int(cfg.get("quiet_end_minutes", 7 * 60)) % 1440
        cfg["repeat_interval_seconds"] = max(15, min(int(cfg.get("repeat_interval_seconds", 45)), 300))
    except Exception:
        cfg["quiet_start_minutes"], cfg["quiet_end_minutes"], cfg["repeat_interval_seconds"] = 23 * 60, 7 * 60, 45
    return cfg


def save_guardian_config(cfg: Dict[str, Any]) -> None:
    try:
        CONFIG_PATH.write_text(json.dumps(cfg), encoding="utf-8")
    except Exception:
        pass


def load_guardian_enabled() -> bool:
    return bool(load_guardian_config().get("enabled", False))


def set_guardian_enabled(enabled: bool) -> Dict[str, Any]:
    cfg = load_guardian_config()
    cfg["enabled"] = bool(enabled)
    save_guardian_config(cfg)
    if enabled:
        _request_notification_access()
    return guardian_status()


def set_quiet_hours(enabled: bool, start_minutes: int | None = None, end_minutes: int | None = None) -> Dict[str, Any]:
    cfg = load_guardian_config()
    cfg["quiet_hours_enabled"] = bool(enabled)
    if start_minutes is not None:
        cfg["quiet_start_minutes"] = int(start_minutes) % 1440
    if end_minutes is not None:
        cfg["quiet_end_minutes"] = int(end_minutes) % 1440
    save_guardian_config(cfg)
    return guardian_status()


def update_guardian_config(patch: Dict[str, Any]) -> Dict[str, Any]:
    cfg = load_guardian_config()
    for key in ("quiet_hours_enabled",):
        if key in patch:
            cfg[key] = bool(patch[key])
    for key in ("quiet_start_minutes", "quiet_end_minutes"):
        if key in patch and patch[key] is not None:
            cfg[key] = int(patch[key]) % 1440
    if "repeat_interval_seconds" in patch and patch["repeat_interval_seconds"] is not None:
        cfg["repeat_interval_seconds"] = max(15, min(int(patch["repeat_interval_seconds"]), 300))
    save_guardian_config(cfg)
    return guardian_status()


def set_repeat_interval(seconds: int) -> Dict[str, Any]:
    cfg = load_guardian_config()
    cfg["repeat_interval_seconds"] = max(15, min(int(seconds), 300))
    save_guardian_config(cfg)
    return guardian_status()


def in_quiet_hours(now: datetime.datetime | None = None) -> bool:
    cfg = load_guardian_config()
    if not cfg["quiet_hours_enabled"]:
        return False
    moment = now or datetime.datetime.now()
    now_minutes = moment.hour * 60 + moment.minute
    start, end = cfg["quiet_start_minutes"], cfg["quiet_end_minutes"]
    if start <= end:
        return start <= now_minutes < end
    return now_minutes >= start or now_minutes < end


def guardian_status() -> Dict[str, Any]:
    cfg = load_guardian_config()
    return {
        "enabled": bool(cfg["enabled"]),
        "access": _notification_access(),
        "pending_alerts": len(ALERTS),
        "platform": sys.platform,
        "quiet_hours_enabled": bool(cfg["quiet_hours_enabled"]),
        "quiet_start_minutes": cfg["quiet_start_minutes"],
        "quiet_end_minutes": cfg["quiet_end_minutes"],
        "repeat_interval_seconds": cfg["repeat_interval_seconds"],
        "quiet_hours_now": in_quiet_hours(),
    }


def clear_alerts() -> int:
    count = len(ALERTS)
    ALERTS.clear()
    return count


def get_alerts(limit: int = 10) -> List[Dict[str, Any]]:
    return list(reversed(ALERTS[-max(1, min(limit, MAX_ALERTS)):]))


def add_alert(app_name: str, title: str, body: str, assessment: Dict[str, Any]) -> Dict[str, Any]:
    alert = {
        "id": f"win-{int(time.time() * 1000)}-{len(ALERTS)}",
        "source": app_name or "Windows",
        "title": _redact(title)[:120],
        "body": _redact(body)[:240],
        "advice": assessment.get("advice", "Atiéndela primero."),
        "priority": assessment.get("priority", "URGENT"),
        "created_at": time.time(),
    }
    ALERTS.append(alert)
    del ALERTS[:-MAX_ALERTS]
    return alert


def speak_sequence(text: str, repeats: int = 3, interval_seconds: int = 45) -> bool:
    """Use Windows System.Speech through PowerShell. No shell=True; text is single-quote escaped."""
    if sys.platform != "win32":
        return False
    if in_quiet_hours():
        # Horas de silencio: no voz, ninguna. La alerta queda visible en la UI sin sonido.
        return True
    cfg = load_guardian_config()
    base = _redact(text).replace("\r", " ").replace("\n", " ").strip()[:900]
    repeats = max(1, min(int(repeats or 1), 3))
    if not interval_seconds or int(interval_seconds) == 45:
        interval_seconds = int(cfg.get("repeat_interval_seconds", 45))
    interval_seconds = max(5, min(int(interval_seconds or 45), 300))
    # Numbered variants so the three calm announcements say 1, 2, 3 de tres.
    variants: List[str] = []
    for i in range(1, repeats + 1):
        variant = base.replace("Aviso 1 de tres.", f"Aviso {i} de tres.") if i > 1 else base
        variants.append(variant.replace("'", "''"))
    joined = ",\n    ".join(f"'{v}'" for v in variants)
    script = f"""
Add-Type -AssemblyName System.Speech
$voice = New-Object System.Speech.Synthesis.SpeechSynthesizer
$voice.Rate = -1
$voice.Volume = 82
$texts = @(
    {joined}
)
for ($i = 0; $i -lt $texts.Length; $i++) {{
    $voice.Speak($texts[$i])
    if ($i -lt $texts.Length - 1) {{ Start-Sleep -Seconds {interval_seconds} }}
}}
"""
    encoded = base64.b64encode(script.encode("utf-16-le")).decode("ascii")
    creationflags = 0x08000000 if sys.platform == "win32" else 0
    try:
        subprocess.Popen(
            ["powershell.exe", "-NoProfile", "-WindowStyle", "Hidden", "-EncodedCommand", encoded],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            creationflags=creationflags,
        )
        return True
    except Exception:
        return False


def _notification_access() -> str:
    if sys.platform != "win32":
        return "unsupported"
    try:
        from winsdk.windows.ui.notifications.management import UserNotificationListener
        status = str(UserNotificationListener.current.get_access_status()).lower()
        if "authorized" in status or status.endswith("1"):
            return "authorized"
        if "denied" in status or status.endswith("2"):
            return "denied"
        return "unspecified"
    except Exception:
        return "unavailable"


def _request_notification_access() -> None:
    if sys.platform != "win32":
        return
    try:
        from winsdk.windows.ui.notifications.management import UserNotificationListener
        # Best-effort user prompt. Windows may ignore this outside an eligible app context.
        UserNotificationListener.current.request_access_async()
    except Exception:
        pass


def _binding_texts(notification: Any) -> List[str]:
    texts: List[str] = []
    try:
        visual = notification.notification.visual
        bindings = [getattr(visual, "get_binding", None), getattr(visual, "GetBinding", None)]
        for getter in bindings:
            if callable(getter):
                try:
                    from winsdk.windows.ui.notifications import KnownNotificationBindings
                    binding = getter(KnownNotificationBindings.toast_generic)
                    if binding is not None:
                        elements = binding.get_text_elements()
                        for element in elements:
                            text = getattr(element, "text", None)
                            if text:
                                texts.append(str(text))
                        if texts:
                            return texts
                except Exception:
                    continue
    except Exception:
        pass
    return texts


def _friendly_app(notification: Any) -> str:
    try:
        app_info = notification.app_info
        if app_info is None:
            return "Windows"
        display = getattr(app_info.display_info, "display_name", None) or getattr(app_info, "display_info", None)
        if callable(display):
            display = display()
        return str(display or "Windows")
    except Exception:
        return "Windows"


def poll_notifications_once() -> Dict[str, Any]:
    if not load_guardian_enabled():
        return {"ok": True, "enabled": False}
    if sys.platform != "win32":
        return {"ok": False, "enabled": True, "access": "unsupported"}

    try:
        from winsdk.windows.ui.notifications import NotificationKinds
        from winsdk.windows.ui.notifications.management import UserNotificationListener
    except Exception as exc:
        return {"ok": False, "enabled": True, "access": "unavailable", "detail": str(exc)[:120]}

    try:
        listener = UserNotificationListener.current
        access_name = str(listener.get_access_status()).lower()
        authorized = "authorized" in access_name or access_name.endswith("1")
        if not authorized:
            denied = "denied" in access_name or access_name.endswith("2")
            return {"ok": False, "enabled": True, "access": "denied" if denied else "unspecified"}

        notifications = listener.get_notifications_async(NotificationKinds.TOAST).get()
        now = time.time()
        for key, timestamp in list(SEEN.items()):
            if now - timestamp > SEEN_TTL_SECONDS:
                SEEN.pop(key, None)

        emitted = 0
        for item in notifications:
            try:
                key = f"{getattr(item, 'id', 'notif')}:{getattr(item, 'creation_time', '')}"
                if key in SEEN:
                    continue
                app_name = _friendly_app(item)
                texts = _binding_texts(item)
                title = texts[0] if texts else app_name
                body = " ".join(texts[1:]) if len(texts) > 1 else title
                assessment = triage(app_name, title, body)
                SEEN[key] = now
                if assessment["priority"] != "URGENT":
                    continue
                alert = add_alert(app_name, title, body, assessment)
                repeat = f"Aviso 1 de tres. {assessment['advice']} Mantén la calma."
                cfg = load_guardian_config()
                speak_sequence(f"Alerta urgente de {app_name}. {repeat}", repeats=3, interval_seconds=int(cfg.get("repeat_interval_seconds", 45)))
                emitted += 1
            except Exception:
                continue
        return {"ok": True, "enabled": True, "access": "authorized", "emitted": emitted, "pending_alerts": len(ALERTS)}
    except Exception as exc:
        return {"ok": False, "enabled": True, "access": "error", "detail": str(exc)[:160]}
