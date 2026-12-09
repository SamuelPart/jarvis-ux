"""
Create Windows Desktop & Start Menu shortcuts cleanly using VBScript via `cscript`
(compatible with 100% of Windows versions without PowerShell quoting issues).
"""

from __future__ import annotations

import os
from pathlib import Path
import subprocess
import sys
import tempfile


def create_windows_shortcuts() -> None:
    if sys.platform != "win32":
        return

    sidecar_dir = Path(__file__).resolve().parent
    desktop_root = sidecar_dir.parent
    pythonw = sidecar_dir / ".venv" / "Scripts" / "pythonw.exe"
    if not pythonw.exists():
        pythonw = Path(sys.executable).with_name("pythonw.exe")
    if not pythonw.exists():
        pythonw = Path(sys.executable)

    app_script = sidecar_dir / "jarvis_app.pyw"
    icon_file = desktop_root / "src-tauri" / "icons" / "icon.ico"

    vbs_content = f'''
Set oWS = WScript.CreateObject("WScript.Shell")
sDesktop = oWS.SpecialFolders("Desktop")
sPrograms = oWS.SpecialFolders("Programs")

Sub MakeShortcut(folderPath)
    Set oLink = oWS.CreateShortcut(folderPath & "\\JARVIS.lnk")
    oLink.TargetPath = "{pythonw}"
    oLink.Arguments = """{app_script}"""
    oLink.WorkingDirectory = "{sidecar_dir}"
    oLink.IconLocation = "{icon_file}, 0"
    oLink.Description = "JARVIS — Spatial Voice Ecosystem"
    oLink.Save
End Sub

MakeShortcut sDesktop
MakeShortcut sPrograms
'''

    with tempfile.NamedTemporaryFile("w", suffix=".vbs", delete=False, encoding="mbcs") as tmp:
        tmp.write(vbs_content)
        vbs_path = tmp.name

    try:
        subprocess.run(["cscript.exe", "//NoLogo", vbs_path], check=True)
        print("Accesos directos 'JARVIS' creados en tu Escritorio y Menu Inicio.")
    finally:
        try:
            os.remove(vbs_path)
        except OSError:
            pass


if __name__ == "__main__":
    create_windows_shortcuts()
