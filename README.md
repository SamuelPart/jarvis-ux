# JARVIS — Spatial Voice Ecosystem (Android + Windows)

> **Quiet Luxury · Spatial Glass & Anodized Titanium · Zero Neon**  
> Asistente de voz inteligente multiplataforma con motor de IA multi-proveedor **BYOK (Bring Your Own Key)** y puente de sincronización en tiempo real entre **Android (Kotlin + Jetpack Compose + AGSL Shaders)** y **Windows 11 (Tauri v2 + React + Framer Motion + Python Native Sidecar)** respaldado por **Supabase Realtime**.

---

## 1. Filosofía de Diseño (Spatial Glass & Anodized Titanium)

JARVIS rechaza deliberadamente cualquier estética cyberpunk o colores fluorescentes. Su dirección visual y táctil se inspira en **Apple visionOS, Braun (Dieter Rams), Polestar, Teenage Engineering y *Her***:

| Token | Valor | Uso |
| :--- | :--- | :--- |
| `obsidian.base` | `#0B0C0E` | Fondo principal carbón mate profundo |
| `graphite.surface` | `#14161A` | Superficies elevadas de grafito anodizado |
| `glass.translucent` | `rgba(255, 255, 255, 0.04)` | Paneles esmerilados con desenfoque espacial (`backdrop-blur`) |
| `titanium.border` | `rgba(255, 255, 255, 0.10)` | Biselado metálico cepillado de `1px` |
| `alabaster.primary` | `#F5F5F7` | Tipografía editorial principal (`Plus Jakarta Sans` / `Inter`) |
| `titanium.muted` | `#8E929B` | Metadatos, etiquetas secundarias y estado inactivo |
| `polestar.amber` | `#E06D3B` | **Único acento cálido controlado**: escucha activa, pulso de grabación y alerta táctica |
| `luminous.silver` | `#D8DEE9` | Indicadores de sincronización, ondas acústicas y foco secundario |

### Núcleo Central Vivo (Acoustic Mesh Sphere)
En el centro de ambas aplicaciones vive una **esfera orgánica tridimensional / malla acústica** de vidrio óptico y titanio líquido que reacciona a 60–120 FPS con físicas de resorte (`spring`):

1. **Idle (Reposo):** Flotación ingrávida con respiración armónica de baja frecuencia en plata y grafito.
2. **Listening (Escuchando):** Deformación orgánica en tiempo real según amplitud y bandas de frecuencia vocal + punto indicador en Ámbar Polestar (`#E06D3B`).
3. **Thinking (Procesando):** Compresión centrípeta fluida mientras la telemetría monoespaciada (`JetBrains Mono`) muestra el proveedor activo y la latencia en `ms`.
4. **Speaking (Hablando):** Ondulación armónica concéntrica sincronizada con `TextToSpeech` (Android) o `edge-tts` (Windows).
5. **Remote Sync (Puente Activo):** Transición espacial direccional que traza el despacho de la orden entre el móvil y la PC en tiempo real.

### Dos gafas de producto, una misma materia
La reconstrucción **Quiet Luxury** separa deliberadamente la ergonomía por plataforma:

- **Android — immersive compact:** cabecera mínima, esfera dominante hacia el centro, contexto de estado bajo ella, rail de órdenes rápidas, **composer inferior persistente** y **navegación inferior** con `Núcleo · Ecosistema · Motor · Historial`. Las tarjetas de escucha en segundo plano y control táctil son compactas y reversibles; nada se procesa hasta escuchar “Jarvis”.
- **Windows — command workstation:** ventana panorámica nativa (`1380×860`, mínimo `1120×680`, empaquetada también en la ruta Chromium/Tauri), **rail izquierdo de modos** (`Núcleo · Ecosistema · Motor IA`), lienzo central de esfera, **deck derecho de telemetría** (router, CPU/RAM/batería, enlaces y escucha) y **deck inferior** con memoria continua, cola de enjambre PC↔Android, consola de órdenes y composer persistente.
- **Material compartido:** obsidiana anodizada, grafito, vidrio esmerilado, titanio pulido y un único acento ámbar Polestar. Sin neón; la jerarquía se construye con escala editorial, filetes de 1 px, micro-etiquetas monoespaciadas y respiración espacial, no con colores saturados.

---

## 2. Arquitectura del Monorepo

```text
jarvis-ux/
├── android-app/                  # Proyecto nativo Android Studio (Kotlin + Jetpack Compose + AGSL)
│   ├── settings.gradle.kts
│   ├── build.gradle.kts
│   ├── gradle/libs.versions.toml # Version Catalog oficial listo para sincronizar en Android Studio
│   └── app/src/main/
│       ├── AndroidManifest.xml   # Permisos limpios compatibles con políticas de Google Play Store
│       └── java/com/jarvis/assistant/
│           ├── ui/theme/         # Tokens Obsidian, Titanium & Polestar Amber
│           ├── ui/components/    # AcousticSphereCanvas + RuntimeShader AGSL + Haptics
│           ├── ui/screens/       # Home, Control Panel BYOK, Connected Ecosystem (QR + Realtime)
│           ├── ai/               # FreeLlmRouter (Groq, Gemini, OpenRouter, Cerebras, Mistral)
│           ├── data/             # EncryptedSharedPreferences + Supabase Realtime WebSocket/REST
│           └── platform/         # SpeechRecognizer con RMS en vivo, TTS ES y acciones nativas Android
│
├── windows-desktop/              # Isla flotante Windows 11 (Tauri v2 + React + TypeScript + Python)
│   ├── src/                      # UI Spatial Glass, AcousticMeshSphere Canvas, Router BYOK, Telemetría
│   ├── src-tauri/                # Ventana transparente sin bordes, Mica/Acrylic, Alt+Space, System Tray
│   └── python-sidecar/           # Microservicio FastAPI local: edge-tts, pyautogui, psutil, control OS
│
├── supabase-schema/              # Infraestructura PostgreSQL + Realtime + seguridad RLS estricta
│   ├── schema.sql                # Tablas user_devices, device_commands, pairing_sessions + políticas RLS
│   └── seed_verification.sql     # Consultas de diagnóstico para validar Realtime y políticas
│
└── .github/workflows/
    └── build-windows.yml         # Pipeline CI/CD que empaqueta Python + Tauri y publica jarvis-windows.exe
```

---

## 3. Motor de IA BYOK con Rotación Automática (Cero Costo de Servidor)

JARVIS está diseñado para escalar públicamente a miles de usuarios sin exponer claves privadas del desarrollador. Cada cliente incorpora **`FreeLlmRouter`**:

- **Proveedores soportados con niveles gratuitos:**
  1. **Groq** (`llama-3.3-70b-versatile` + Whisper opcional) — Ultra baja latencia.
  2. **Google AI Studio / Gemini** (`gemini-2.5-flash`) — Ventana amplia y razonamiento multimodal.
  3. **Cerebras** (`llama-3.3-70b`) — Inferencia instantánea de respaldo.
  4. **OpenRouter** (`meta-llama/llama-3.3-70b-instruct:free`) — Pool de modelos gratuitos `:free`.
  5. **Mistral** (`mistral-small-latest`) — Respaldo europeo confiable.
- **Almacenamiento Cifrado Local:**
  - **Android:** `EncryptedSharedPreferences` respaldado por Android Keystore (`MasterKey.KeyScheme.AES256_GCM`).
  - **Windows:** Almacenamiento seguro local mediante `tauri-plugin-store` / cifrado AES-GCM en el llavero del usuario.
- **Fallback Transparente:** Si el proveedor primario responde `429 Too Many Requests`, `503 Service Unavailable` o excede el timeout táctico, el router conmuta automáticamente al siguiente proveedor configurado y notifica silenciosamente en la barra de telemetría qué motor tomó el relevo y en cuántos milisegundos.
- **Salida Estructurada (Action Routing JSON):** El sistema fuerza un contrato JSON determinista que decide si ejecutar la acción localmente (`LOCAL`) o despacharla al dispositivo par (`WINDOWS` o `ANDROID`).

---

## 4. Configuración Paso a Paso

### Paso 1 — Configurar Supabase (Puente en Tiempo Real)
1. Crea un proyecto gratuito en [Supabase](https://supabase.com).
2. Abre **SQL Editor**, pega el contenido íntegro de [`supabase-schema/schema.sql`](./supabase-schema/schema.sql) y ejecútalo.
   - Esto crea `user_devices`, `device_commands` y `device_pairing_codes`, activa **Row Level Security (RLS)** para que ningún usuario pueda leer ni inyectar comandos ajenos, y publica `device_commands` y `user_devices` en `supabase_realtime`.
3. En **Authentication → Providers**, habilita **Email/Password** (o Magic Link).
4. Copia tu `Project URL` y tu `anon public key` desde **Project Settings → API** e ingrésalos en el panel **Ecosystem** de ambas apps (o mediante variables `.env`).

### Paso 2 — Ejecutar y Compilar en Windows (`/windows-desktop`)

#### Requisitos previos en Windows 11
- **Node.js 20+**
- **Python 3.11+** (para el sidecar nativo con `edge-tts`, `psutil` y `pyautogui`)
- **Rust stable** + *Microsoft C++ Build Tools* + *WebView2* (solo para compilar el `.exe` de Tauri localmente)

#### Modo Desarrollo Rápido (UI + Sidecar Local)
```bash
# 1. Iniciar el microservicio nativo de Windows en Python (puerto local 127.0.0.1:8765)
cd windows-desktop/python-sidecar
python -m venv .venv
.venv\Scripts\activate          # En Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt
python main.py

# 2. En otra terminal, iniciar la interfaz Spatial Glass
cd windows-desktop
npm install
npm run dev                     # Vista previa web inmediata o `npm run tauri dev` para ventana nativa
```
- Presiona **`Alt + Space`** en cualquier momento para invocar u ocultar la isla flotante a 120 FPS.

### Paso 3 — Abrir y Compilar en Android Studio (`/android-app`)
1. Clona el repositorio o ejecuta `git pull`.
2. Abre **Android Studio Ladybug (2024.2.1) o superior**.
3. Selecciona **Open** y elige directamente la carpeta **`android-app`**.
4. Android Studio sincronizará Gradle automáticamente usando el catálogo `gradle/libs.versions.toml` y generará el APK/AAB listo para Play Console (`Build → Generate Signed App Bundle / APK`).

### Paso 4 — Publicar `jarvis-windows.exe` con GitHub Actions
Al crear y subir un tag semántico, GitHub Actions compila el sidecar de Python con PyInstaller, construye el instalador NSIS/ejecutable de Tauri en `windows-latest` y lo adjunta automáticamente a **GitHub Releases**:
```bash
git tag v1.0.0
git push origin v1.0.0
```

---

## 5. Privacidad y Seguridad
- **Cero intermediarios de IA:** Las peticiones de voz e inferencia viajan directamente desde tu dispositivo hacia los endpoints oficiales HTTPS del proveedor que elegiste con tu propia clave (BYOK).
- **Aislamiento RLS en Supabase:** Todas las tablas exigen `auth.uid() = user_id` en políticas `SELECT`, `INSERT`, `UPDATE` y `DELETE`.
- **Guardarraíles de ejecución en PC:** El sidecar de Windows valida estrictamente una lista blanca de `command_type` (`OPEN_URL`, `OPEN_APP`, `TYPE_TEXT`, `SCREEN_TAP`, `SCREEN_SWIPE`, `SYSTEM_NAV`, `READ_SCREEN`, `MEDIA_CONTROL`, `SET_VOLUME`, `SYSTEM_POWER`, `GET_TELEMETRY`) evitando inyección arbitraria de shell. El emparejamiento Wi-Fi exige PIN de 6 dígitos y las rutas `/execute` sensibles solo aceptan tráfico desde loopback o vía el puente autenticado `/lan/*`.
- **Accesibilidad declarada (Android):** El servicio `JarvisHandsAccessibilityService` se autodescribe como asistente de accesibilidad (sin filtrado de paquete, sin robo de contenido fuera de pantalla); el usuario puede revocar el permiso en Ajustes en cualquier momento.

---

## 6. Control Autónomo en Segundo Plano y Vinculación Wi-Fi (Paridad Total Android ↔ Windows)

Ambos dispositivos ofrecen **exactamente las mismas capacidades**, ejecutables **en el propio dispositivo o remotamente** ("Jarvis, haz clic en Suscribirme en mi PC" / "Jarvis, abre TikTok en mi celular"):

| Capacidad | Android | Windows 11 |
| :--- | :--- | :--- |
| Toque / clic real | `SCREEN_TAP` vía `AccessibilityService` (por texto de botón o coordenadas) | `SCREEN_TAP` vía UI Automation (`System.Windows.Automation`) o Win32 `mouse_event` |
| Deslizar / scroll | `SCREEN_SWIPE` vía gestos Accessibility | `SCREEN_SWIPE` vía rueda Win32 `mouse_event` |
| Escribir + Enviar | `TYPE_TEXT` + acción submit (Enter) | `TYPE_TEXT` Unicode Win32 + `VK_RETURN` |
| Botones del sistema | `SYSTEM_NAV`: back / home / recents / notifications / quick_settings / screenshot / close / lock | `SYSTEM_NAV`: Alt+← / Win+D / Win+Tab / Win+N / Win+A / Win+PrtScr / Alt+F4 / LockWorkStation |
| Leer pantalla | `READ_SCREEN` (textos visibles vía AccessibilityNodeInfo) | `READ_SCREEN` (ventana activa vía Win32) |
| Voz en segundo plano ("Jarvis") | `SpeechRecognizer` en Foreground Microphone Service; ignora cualquier frase que no incluya “Jarvis”; otras apps y pantalla apagada | Bucle Edge Web Speech; ignora cualquier frase que no incluya “Jarvis”; app minimizada/segundo plano con acceso directo Startup y permiso de mic concedido |
| Control remoto PC→Android | LAN `poll-android` o Realtime, ejecutado por el servicio de segundo plano (pantalla apagada) | — |
| Control remoto Android→PC | Ejecutado por el sidecar Python sin necesidad de abrir la app | `/lan/command-to-pc` → `handle_execute` (Win32/UIA) |

**Vinculación en 1 paso:** desde el panel **Ecosistema** de cualquiera de las dos apps, ingresa la IP Wi-Fi del PC + PIN de 6 dígitos (o escanea el QR). No requiere cuentas ni claves. Para uso fuera de casa, conecta ambos dispositivos a tu proyecto Supabase (misma cuenta + RLS) y el puente Realtime entrega las órdenes en segundos.

- **Gestos inequívocos:** `SCREEN_SWIPE` distingue `swipe_up` / `swipe_down` (dedo siguiendo la dirección, útil en la pantalla de inicio) de `scroll_up` / `scroll_down` (mover contenido de una página). Ambos dispositivos usan la misma semántica.

**Notas operativas:**
- En Windows, el instalador crea un acceso directo **JARVIS** en el Escritorio/Menú Inicio **y en la carpeta Startup (Inicio de sesión)**, de modo que la app abre al encender el PC y el sidecar queda activo. El modo de segundo plano usa reconocimiento del sistema, pero **no procesa ni ejecuta** nada hasta detectar “Jarvis”; `JARVIS EN 2º PLANO` permite apagarlo.
- En Android, tras activar **Accesibilidad → JARVIS Control en Pantalla** y otorgar el permiso de micrófono + optimización de batería, el servicio de segundo plano sobrevive a otras apps y a la pantalla apagada; **solo envía/procesa el comando de IA después de “Jarvis”**.
- Dentro de casa (Wi-Fi) el canal LAN directo funciona **sin abrir ninguna app** en el destino mientras el servicio/sidecar esté activo; fuera de casa se usa el canal Supabase Realtime (requiere sesión iniciada en ambos dispositivos).
- **Transparencia de STT:** el modo elegido usa reconocimiento continuo del sistema (Google/Edge). No es detección local de wake word. JARVIS filtra el resultado y descarta todo lo que no incluya “Jarvis”, pero el audio puede ser procesado por el proveedor de voz del sistema antes de esa comprobación.


## 7. Vigía JARVIS — Guardián de Alertas Urgentes (Android + Windows)

Vigía es un **guardián de fondo, opt-in y desactivado por defecto** que vela por lo que ocurre en cada dispositivo (notificaciones, mensajes y avisos de llamadas) y actúa por iniciativa propia cuando algo puede ser urgente: en lugar de solo responder cuando se lo pides, te avisa, te da el mejor consejo situacional y, si es urgente, **repite el aviso 3 veces con calma** (voz tranquila + notificación privada), respetando tus horas de silencio.

| Aspecto | Android (`/android-app`) | Windows 11 (`/windows-desktop` + `python-sidecar`) |
| :--- | :--- | :--- |
| Fuente de eventos | `NotificationListenerService` (avisos del sistema, incluido `Teléfono`/`Dialer`: entrantes, perdidas, llamadas en curso) | `UserNotificationListener` WinRT (toasts de todas las apps), sondeo cada 5 s mientras esté activo |
| Activación | Tarjeta **VIGÍA** en Núcleo + permiso *Acceso a notificaciones* (Ajustes → Acceso a notificaciones) | Tarjeta **VIGÍA WINDOWS** en Telemetría + permiso de notificaciones de Windows |
| Clasificación | Triaje local determinista por palabras clave (es/en) + puntuación; `URGENT` ≥ 6, `IMPORTANT` ≥ 3 | Mismo triaje local replicado en `windows_guardian.py` |
| Consejo | Consejos locales en español según tipo (llamada, salud, seguridad financiera, trabajo, calendario, entrega). Opcional: consejo más profundo vía **BYOK** (`Vigía con BYOK`, opt-in aparte); nunca ejecuta acciones | Mismo consejo local. No hay envío a la nube ni acciones |
| Urgente ×3 | TTS calmado 3× (≈ con espaciado configurable 30/45/90 s), notificación persistente privada con **“Ya lo vi”**, silencio ante horas de silencio; el plazo se cancela al acusar recibo | `System.Speech` vía PowerShell oculto 3× (System.Speech, texto escapado), con espaciado configurable; no aparece UI modal |
| Horas de silencio | 23:00–07:00 por defecto (configurable, conmute en la tarjeta VIGÍA): **sin voz ni vibración**, solo un aviso visual silencioso | 23:00–07:00 por defecto (persistido en `.jarvis_guardian.json`, conmute en la tarjeta VIGÍA WINDOWS): **no sintetiza voz**; la alerta queda visible en la UI |
| Intervalo entre avisos | Alterna 30 s → 45 s → 90 s | Alterna 30 s → 45 s → 90 s |
| Entre dispositivos | Si el PC está vinculado (LAN) o hay sesión Realtime, lo urgente se retransmite a Windows (`SPEAK_TEXT` con `source=guardian`); el sidecar habla nativo 3× aunque la app esté minimizada | — |

**Lo que Vigía NO hace todavía (limitaciones honestas):**
- No detecta audio ni contenido de llamadas en curso por sí mismo; solo ve los avisos/notificaciones que Android o Windows ya publican (p. ej. “Llamada entrante”, “Llamada perdida”). Un receptor nativo de estado de llamada requeriría `READ_PHONE_STATE` y no está incluido.
- El texto completo de la notificación se usa **solo en local** para el triaje y el consejo local; nunca se persiste ni se registra. Con **Vigía con BYOK** activado, el texto puede salir hacia tu proveedor BYOK (opt-in explícito, siempre con secretos enmascarados).
- En Windows la lectura de toasts depende de `winsdk` y de que Windows conceda el acceso de notificaciones; fuera de un contexto elegible, Windows puede denegarlo silenciosamente.
- El consejo BYOK es informativo y **nunca ejecuta acciones** (`execution_scope = NONE`).
- Builds/tests de Android y el comportamiento real de `winsdk` deben verificarse en hardware (Android Studio + Windows 11); este repositorio no puede compilar la APK.

**Activar en Android:** Núcleo → tarjeta **VIGÍA** → conceder *Acceso a notificaciones* → opcional: ajustar `cada 45s` y `silencio 23–07` en los chips bajo la tarjeta → opcional en Motor (BYOK): activar **Vigía con BYOK**.

**Activar en Windows:** panel **Telemetría en vivo → VIGÍA WINDOWS** (pide acceso a notificaciones de Windows) → ajustar chips `cada 45s` y `silencio 23–07`. Requiere `pip install -r python-sidecar/requirements.txt` en un venv de Windows (`winsdk` se instala solo en win32).

## 8. Orbe Flotante — JARVIS presente en ambos dispositivos

JARVIS existe ahora como un **orbe flotante** (calma en reposo, ámbar al escuchar, rojo pulsante ante urgencias de Vigía): una presencia mínima que abre el acceso al asistente sin desplegar la estación completa.

| | Windows 11 | Android |
| :--- | :--- | :--- |
| Forma | **Modo orbe** en la propia isla: ventana mínima (312×340), siempre encima, draggable; se activa desde el botón **Orbit** en la barra superior o persiste en `jarvis.orb_mode` | **Burbuja overlay** sobre cualquier app (permiso *Mostrar sobre otras apps*): orbe de 76 dp, draggable, opt-in desde Núcleo → chip **orbe flotante** |
| Widget | — | **«JARVIS Vigía» 1×1** en el launcher (toque largo → Widgets): muestra `EN REPOSO` / `¡URGENTE!` / `SILENCIO` sin contenido, se actualiza al instante en cada alerta/ack y cada 30 min |
| Interacción | Clic = hablar con JARVIS · anillo ámbar escucha · rojo + pulso ante urgencia · **Ya lo vi** respeta el ack global del sidecar | Toque en el orbe = mini panel (**ABRIR JARVIS** / **YA LO VI** si hay urgente) · anillo idéntico a Windows |
| Siempre visible | Solo en la isla (Alt+Space): se oculta/muestra con el atajo, no invade el escritorio en reposo | Sí, mientras **orbe flotante** esté activo; anotado en la barra de estado con notificación mínima silenciosa |
| Contenido | Nunca muestra texto de alertas fuera del panel explícito | Nunca muestra contenido; el widget solo muestra el estado |

**Activar en Windows:** botón **Orbit** (barra superior) o `localStorage jarvis.orb_mode=1`; Alt+Space muestra/oculta; el botón expandir (esquina superior del orbe) regresa a la estación completa. Requiere capacidades window nuevas (`set-size`, `set-min-size`, `set-max-size`, `center`), ya incluidas en `src-tauri/capabilities/default.json`.

**Activar en Android:** Núcleo → chip **orbe flotante** → conceder *Mostrar sobre otras apps* (Ajustes) → opcional **YA LO VI** tras una alerta urgente de Vigía. El overlay usa `TYPE_APPLICATION_OVERLAY` en un servicio *foreground* `specialUse`, **no lee pantalla** ni otras apps.

**Limitaciones honestas:** en Android, el sistema u OEM puede matar el servicio si el usuario revoca el overlay o restringe batería; el widget no anima en vivo (remote views) y actualiza como máximo cada 30 min más transiciones de Vigía; en Windows el orbe es parte de la misma isla Tauri (no hay tercer proceso); ambos deben validarse en hardware real (no hay SDK en este entorno).
