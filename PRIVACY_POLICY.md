# Política de Privacidad y Seguridad — JARVIS Spatial Ecosystem

JARVIS está diseñado como un asistente público bajo una arquitectura **Zero-Middleman BYOK (Bring Your Own Key)** para cumplir con los estándares de privacidad de **Google Play Store** y **Windows Desktop**.

## 1. Procesamiento de Voz y Claves de IA (BYOK)
- **Sin servidores intermediarios de IA:** El desarrollador de JARVIS nunca recibe, almacena ni registra tus consultas de voz ni tus claves API.
- **Almacenamiento cifrado en el dispositivo:**
  - En **Android**, tus API Keys de Groq, Google AI Studio, Cerebras, OpenRouter y Mistral se cifran mediante `EncryptedSharedPreferences` respaldado por hardware en **Android Keystore (`AES256_GCM`)**.
  - En **Windows**, las claves se cifran localmente mediante **WebCrypto `AES-256-GCM` / Tauri Store** antes de guardarse en el almacenamiento local del usuario.
- **Conexiones directas TLS 1.3:** Cada petición viaja directamente desde tu dispositivo hacia el endpoint oficial HTTPS del proveedor configurado.

## 2. Sincronización Entre Dispositivos (`Android <-> Windows`)
- La mensajería remota utiliza **Supabase (Auth + PostgreSQL + Realtime)** con **Row Level Security (RLS)** habilitado de forma obligatoria en todas las tablas (`user_devices`, `device_commands`, `device_pairing_tokens`).
- Cada política SQL exige `auth.uid() = user_id`, garantizando criptográficamente que ningún usuario externo pueda leer el estado de tus dispositivos ni inyectar comandos remotos.

## 3. Permisos de Android Declarados (`AndroidManifest.xml`)
- `android.permission.RECORD_AUDIO`: Usado exclusivamente cuando el usuario invoca activamente la esfera acústica para dictar un comando.
- `android.permission.INTERNET` / `ACCESS_NETWORK_STATE`: Usado para consultar los proveedores LLM elegidos por el usuario y sincronizar comandos vía WebSocket seguro (`wss://`).
- `com.android.alarm.permission.SET_ALARM`: Usado para configurar alarmas locales a petición explícita del usuario.
- **Visibilidad de paquetes acotada (`<queries>`):** No se solicita `QUERY_ALL_PACKAGES`, cumpliendo las políticas de Google Play Console.

## 4. Guardarraíles de Ejecución en Windows
- El microservicio local de Python escucha únicamente en `127.0.0.1:8765` (nunca expuesto a la red local ni a Internet).
- Solo se ejecutan acciones tipadas en una lista blanca explícita (`OPEN_URL`, `OPEN_APP`, `TYPE_TEXT`, `MEDIA_CONTROL`, `SET_VOLUME`, `SYSTEM_POWER`, `GET_TELEMETRY`), bloqueando cualquier intento de inyección arbitraria de comandos de consola.
