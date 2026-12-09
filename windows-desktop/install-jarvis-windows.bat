@echo off
chcp 65001 >nul
title Instalador de Aplicacion JARVIS — Windows 11
echo ============================================================
echo   JARVIS — Instalacion de Aplicacion de Escritorio Windows
echo ============================================================
echo.

cd /d "%~dp0"

echo [1/4] Compilando interfaz grafica Spatial Glass (una sola vez)...
call npm install
if errorlevel 1 (
    echo Error instalando paquetes de interfaz. Verifica tener Node.js instalado.
    pause
    exit /b 1
)
call npm run build
if errorlevel 1 (
    echo Error compilando la interfaz.
    pause
    exit /b 1
)

echo.
echo [2/4] Configurando motor nativo de Windows y voz neuronal...
cd /d "%~dp0python-sidecar"
if not exist ".venv\Scripts\python.exe" (
    python -m venv .venv
)
call .venv\Scripts\pip.exe install -q -r requirements.txt

echo.
echo [3/4] Creando accesos directos en Escritorio y Menu Inicio de Windows...
set "PYTHONW_EXE=%~dp0python-sidecar\.venv\Scripts\pythonw.exe"
set "APP_SCRIPT=%~dp0python-sidecar\jarvis_app.pyw"
set "ICON_FILE=%~dp0src-tauri\icons\icon.ico"

powershell -NoProfile -ExecutionPolicy Bypass -Command ^
  "$ws = New-Object -ComObject WScript.Shell; ^
   $desktop = [Environment]::GetFolderPath('Desktop'); ^
   $startMenu = [Environment]::GetFolderPath('Programs'); ^
   foreach ($dir in @($desktop, $startMenu)) { ^
     $lnk = $ws.CreateShortcut((Join-Path $dir 'JARVIS.lnk')); ^
     $lnk.TargetPath = '%PYTHONW_EXE%'; ^
     $lnk.Arguments = '\"%APP_SCRIPT%\"'; ^
     $lnk.WorkingDirectory = '%~dp0python-sidecar'; ^
     $lnk.IconLocation = '%ICON_FILE%'; ^
     $lnk.Description = 'JARVIS — Spatial Voice Assistant'; ^
     $lnk.Save(); ^
   }"

echo.
echo [4/4] Iniciando aplicacion JARVIS...
start "" "%PYTHONW_EXE%" "%APP_SCRIPT%"

echo.
echo ============================================================
echo   LISTO: JARVIS quedo instalado en tu Escritorio y Menu Inicio.
echo   Ya puedes cerrar esta ventana y abrirlo siempre desde el icono JARVIS.
echo ============================================================
pause
