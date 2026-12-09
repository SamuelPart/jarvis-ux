"""
JARVIS Windows Desktop App Launcher (Zero-Terminal / Smart App Control Safe)
Starts the background Win32 OS controller if not already running and opens JARVIS
as a clean frameless native Windows 11 App Window (Edge/Chrome `--app` shell — no URL bar, no tabs, no terminal).
"""

from __future__ import annotations

import os
from pathlib import Path
import shutil
import socket
import subprocess
import sys
import time


APP_PORT = int(os.environ.get("JARVIS_SIDECAR_PORT", "8765"))
APP_URL = f"http://127.0.0.1:{APP_PORT}"


def is_port_listening(port: int) -> bool:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        sock.settimeout(0.35)
        return sock.connect_ex(("127.0.0.1", port)) == 0


def find_native_app_host() -> str | None:
    candidates = [
        os.path.expandvars(r"%ProgramFiles(x86)%\Microsoft\Edge\Application\msedge.exe"),
        os.path.expandvars(r"%ProgramFiles%\Microsoft\Edge\Application\msedge.exe"),
        os.path.expandvars(r"%ProgramFiles%\Google\Chrome\Application\chrome.exe"),
        os.path.expandvars(r"%LocalAppData%\Google\Chrome\Application\chrome.exe"),
        shutil.which("msedge"),
        shutil.which("chrome"),
    ]
    for path in candidates:
        if path and os.path.isfile(path):
            return path
    return None


def main() -> None:
    sidecar_dir = Path(__file__).resolve().parent
    main_py = sidecar_dir / "main.py"

    # 1. Start silent background daemon (`pythonw.exe`) if not already active
    if not is_port_listening(APP_PORT):
        pythonw = Path(sys.executable).with_name("pythonw.exe")
        interpreter = str(pythonw if pythonw.exists() else Path(sys.executable))
        creation_flags = 0x08000000 if sys.platform == "win32" else 0  # CREATE_NO_WINDOW
        subprocess.Popen(
            [interpreter, str(main_py)],
            cwd=str(sidecar_dir),
            creationflags=creation_flags,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        for _ in range(25):
            if is_port_listening(APP_PORT):
                break
            time.sleep(0.15)

    # 2. Launch native Windows 11 App Window (no address bar, own taskbar icon & window size)
    host_exe = find_native_app_host()
    profile_dir = sidecar_dir / ".jarvis-window-profile"
    if host_exe:
        subprocess.Popen(
            [
                host_exe,
                f"--app={APP_URL}",
                "--window-size=1380,860",
                f"--user-data-dir={profile_dir}",
                "--no-first-run",
                "--no-default-browser-check",
                "--use-fake-ui-for-media-stream",  # Auto-grant mic permission: background Jarvis listener (Edge/Chrome never shows the getUserMedia prompt)
            ],
            creationflags=0x08000000 if sys.platform == "win32" else 0,
        )
    else:
        import webbrowser
        webbrowser.open(APP_URL)


if __name__ == "__main__":
    main()
