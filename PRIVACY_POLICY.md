# Política de Privacidad y Seguridad — JARVIS Spatial Ecosystem

JARVIS está diseñado como un asistente público bajo una arquitectura **Zero-Middleman BYOK (Bring Your Own Key)** para cumplir con los estándares de privacidad de **Google Play Store** y **Windows Desktop**.

## 1. Procesamiento de Voz y Claves de IA (BYOK)
- **Sin servidores intermediarios de IA:** El desarrollador de JARVIS nunca recibe, almacena ni registra tus consultas de voz ni tus claves API.
- **Escucha en segundo plano (opcional y visible):** si la activación en segundo plano está habilitada, Android usa `SpeechRecognizer` en un servicio de micrófono persistente y Windows usa Web Speech en la app. JARVIS **no ejecuta ni envía a la IA** ninguna orden que no incluya “Jarvis”. Sin embargo, estos motores generales de voz pueden procesar el audio mediante Google/Edge antes del filtrado; para detección realmente local se requeriría un motor dedicado de wake word. Puedes apagar el modo en cualquier momento con el interruptor visible.
- **Almacenamiento cifrado en el dispositivo:**
  - En **Android**, tus API Keys de Groq, Google AI Studio, Cerebras, OpenRouter y Mistral se cifran mediante `EncryptedSharedPreferences` respaldado por hardware en **Android Keystore (`AES256_GCM`)**.
  - En **Windows**, las claves se cifran localmente mediante **WebCrypto `AES-256-GCM` / Tauri Store** antes de guardarse en el almacenamiento local del usuario.
- **Conexiones directas TLS 1.3:** Cada petición viaja directamente desde tu dispositivo hacia el endpoint oficial HTTPS del proveedor configurado.

## 2. Sincronización Entre Dispositivos (`Android <-> Windows`)
- La mensajería remota utiliza **Supabase (Auth + PostgreSQL + Realtime)** con **Row Level Security (RLS)** habilitado de forma obligatoria en todas las tablas (`user_devices`, `device_commands`, `device_pairing_tokens`).
- Cada política SQL exige `auth.uid() = user_id`, garantizando criptográficamente que ningún usuario externo pueda leer el estado de tus dispositivos ni inyectar comandos remotos.

## 3. Permisos de Android Declarados (`AndroidManifest.xml`)
- `android.permission.RECORD_AUDIO`: Usado cuando el usuario activa la escucha de “Jarvis” en segundo plano o dicta directamente mediante la esfera acústica.
- `android.permission.FOREGROUND_SERVICE(_MICROPHONE)` y `WAKE_LOCK`: Mantienen el servicio visible de escucha únicamente mientras el usuario lo tiene habilitado.
- `android.permission.RECEIVE_BOOT_COMPLETED`: Restaura el servicio solo si el usuario lo dejó activado; de lo contrario no se inicia al reiniciar.
- `android.permission.POST_NOTIFICATIONS`: Permite mostrar el aviso persistente obligatorio del servicio de micrófono.
- `android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`: Solicita exención opcional para mejorar la estabilidad; el usuario puede denegarla.
- `android.permission.INTERNET` / `ACCESS_NETWORK_STATE`: Usado para consultar los proveedores LLM elegidos por el usuario y sincronizar comandos vía WebSocket seguro (`wss://`) o el puente Wi-Fi PIN autenticado.
- `com.android.alarm.permission.SET_ALARM`: Usado para configurar alarmas locales a petición explícita del usuario.
- **Visibilidad de paquetes acotada (`<queries>`):** No se solicita `QUERY_ALL_PACKAGES`, cumpliendo las políticas de Google Play Console.

## 4. Guardarraíles de Ejecución en Windows
- El sidecar local escucha en `0.0.0.0:8765` para admitir vinculación Wi-Fi PIN entre dispositivos; las rutas `/lan/*` exigen PIN y las rutas sensibles de ejecución solo aceptan loopback local o tráfico remoto autenticado por ese puente. No publica la API en Internet por sí mismo.
- Solo se ejecutan acciones tipadas en una lista blanca explícita (`OPEN_URL`, `OPEN_APP`, `TYPE_TEXT`, `SCREEN_TAP`, `SCREEN_SWIPE`, `SYSTEM_NAV`, `READ_SCREEN`, `MEDIA_CONTROL`, `SET_VOLUME`, `SYSTEM_POWER`, `GET_TELEMETRY`), bloqueando cualquier intento de inyección arbitraria de comandos de consola.

## 5. Vigía JARVIS (Guardián de Alertas Urgentes)
- **Desactivado por defecto y opt-in:** Vigía nunca lee notificaciones hasta que el usuario activa la tarjeta VIGÍA y concede el permiso correspondiente (Android: *Acceso a notificaciones*; Windows: acceso de notificaciones de Windows).
- **Triaje en el dispositivo:** la clasificación de urgencia (NORMAL / IMPORTANT / URGENT) ocurre localmente con reglas deterministas (palabras clave y paquetes/apps). El texto completo de la notificación se usa únicamente para este análisis local y para construir el aviso/consejo; **nunca se persiste, registra ni sube a ningún servidor** por Vigía.
- **Consejos sin ejecución:** el consejo mostrado es informativo y nunca ejecuta acciones (`execution_scope = NONE`). Opcionalmente, el usuario puede activar **Vigía con BYOK**: solo entonces (y solo con secretos enmascarados: números largos, CVV, PIN, códigos OTP) el texto del aviso puede enviarse al proveedor BYOK del usuario para un consejo más profundo. Desactivado por defecto.
- **Horas de silencio:** 23:00–07:00 por defecto; con ellas activas no hay voz ni vibración, solo el aviso visual privado y silencioso. Configurables y desactivables en cada dispositivo.
- **Retransmisión entre dispositivos:** lo urgente puede reenviarse del teléfono al PC por el canal LAN vinculado por PIN o, si hay sesión Realtime, por Supabase con las mismas políticas RLS. El contenido retransmitido es el mismo aviso enmascarado; no se almacenan copias en Supabase más allá de la tabla `device_commands` ya existente.
- **Alertas en memoria (Windows):** los avisos nativos viven en la memoria del sidecar (máx. 20, con caducidad) y se pierden al reiniciar; solo se persiste un interruptor booleano y las preferencias de Vigía en `.jarvis_guardian.json`.
- **Sin contenido de llamadas:** Vigía no accede al audio ni al contenido de las llamadas; solo ve los avisos que el sistema publica (p. ej. “Llamada entrante”, “Llamada perdida”).

## 6. Orbe flotante y Widget JARVIS Vigía
- **Overlay Android opt-in (`SYSTEM_ALERT_WINDOW`):** el orbe solo se dibuja cuando el usuario lo activa en Núcleo y concede el permiso *Mostrar sobre otras apps*. No lee la pantalla, no registra contenido de otras apps y se puede apagar en cualquier momento desde el mismo chip.
- **Widget 1×1:** solo muestra el estado (EN REPOSO / ¡URGENTE! / SILENCIO), jamás el contenido de mensajes o alertas; tocarlo abre la app.
- **Windows (isla orbe):** misma app Tauri, ventana mínima siempre encima; Alt+Space la muestra/oculta; no añade capacidades de red nuevas; el "YA LO VI" borra los avisos en memoria del sidecar local.
- **Contenido sensible:** ni el orbe ni el widget muestran textos de notificaciones; los consejos completos viven dentro de la app y, con Vigía con BYOK, solo salen enmascarados hacia tu proveedor si lo activaste explícitamente.
