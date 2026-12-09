@echo off
chcp 65001 >nul
title Instalador de Aplicacion JARVIS — Windows 11
echo ============================================================
echo   JARVIS — Instalacion de Aplicacion de Escritorio Windows
echo ============================================================
echo.

cd /d "%~dp0"

echo [1/4] Compilando interfaz grafica Spatial Glass...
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
echo [3/4] Creando iconos en Escritorio y habilitando puente Wi-Fi local...
call .venv\Scripts\python.exe create_shortcuts.py
netsh advfirewall firewall add rule name="JARVIS Wi-Fi Local Bridge" dir=in action=allow protocol=TCP localport=8765 profile=private >nul 2>&1

echo.
echo [4/4] Reiniciando motor actualizado y abriendo aplicacion JARVIS...
taskkill /F /IM pythonw.exe >nul 2>&1
set "PYTHONW_EXE=%~dp0python-sidecar\.venv\Scripts\pythonw.exe"
set "APP_SCRIPT=%~dp0python-sidecar\jarvis_app.pyw"
start "" "%PYTHONW_EXE%" "%APP_SCRIPT%"

echo.
echo ============================================================
echo   LISTO: Ya tienes el icono JARVIS en tu Escritorio y Menu Inicio.
echo   JARVIS también arranca solo al encender el PC (carpeta Startup):
echo   el sidecar queda activo y la escucha en segundo plano solo responde tras "Jarvis".
echo   Usa el botón JARVIS EN 2º PLANO si quieres apagar esa escucha.
echo   Puedes cerrar esta consola y abrirlo siempre desde el icono.
echo ============================================================
pause
