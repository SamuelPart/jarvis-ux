package com.jarvis.assistant.ai

import com.jarvis.assistant.data.ChatTurnDto
import com.jarvis.assistant.data.JarvisStructuredIntent
import com.jarvis.assistant.data.LlmProviderId
import com.jarvis.assistant.data.ProviderSlotConfig
import com.jarvis.assistant.data.RouterDecision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.system.measureTimeMillis

/**
 * FreeLlmRouter — Multi-provider BYOK Router for Android.
 * Rotates automatically across Groq, Gemini, Cerebras, OpenRouter (:free), and Mistral
 * on HTTP 429 (Rate Limit), HTTP 503, or network timeouts without interrupting the user.
 */
class FreeLlmRouter {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(9, TimeUnit.SECONDS)
        .readTimeout(11, TimeUnit.SECONDS)
        .writeTimeout(9, TimeUnit.SECONDS)
        .build()

    private fun buildSystemPrompt(userFacts: List<String>): String {
        val factsSection = if (userFacts.isNotEmpty()) {
            "MEMORIA PERSISTENTE DEL USUARIO:\n" + userFacts.mapIndexed { i, f -> "${i + 1}. $f" }.joinToString("\n")
        } else {
            "MEMORIA PERSISTENTE DEL USUARIO: (Guarda en memory_fact cualquier dato personal, gusto o proyecto nuevo del usuario)."
        }

        return """
            Eres JARVIS, un asistente ejecutivo de inteligencia superior, cálido, analítico y con memoria continua, conectado simultáneamente a este teléfono ANDROID y a la computadora WINDOWS 11 del usuario.
            Dispositivo actual: ANDROID.
            $factsSection

            INSTRUCCIONES DE RAZONAMIENTO Y MEMORIA:
            - Mantén siempre el contexto de los mensajes previos. Si el usuario dice "ábrelo", "escribe eso en mi PC", "¿y tú qué recomiendas?" o hace preguntas encadenadas, usa la conversación previa para deducir exactamente a qué se refiere sin perder el hilo.
            - Razona primero en "thought" qué necesita el usuario.
            - En "spoken_reply" responde con naturalidad e inteligencia completa en español (hasta 80 palabras si explica o conversa; breve si ejecuta una orden).
            - Si el usuario menciona algún dato útil para recordar en futuras sesiones, ponlo en "memory_fact", si no pon null.

            Responde SIEMPRE únicamente con un objeto JSON válido siguiendo este contrato:
            {
              "thought": "Breve razonamiento interno conectando el historial.",
              "spoken_reply": "Respuesta hablada clara y natural en español.",
              "memory_fact": null,
              "execution_scope": "LOCAL" | "REMOTE" | "NONE",
              "target_device": "ANDROID" | "WINDOWS",
              "command_type": "OPEN_URL" | "OPEN_APP" | "TYPE_TEXT" | "MEDIA_CONTROL" | "SET_VOLUME" | "SYSTEM_POWER" | "GET_TELEMETRY" | "SET_ALARM" | "MAKE_CALL" | "OPEN_MAPS" | "SEND_MESSAGE" | "SCREEN_TAP" | "SCREEN_SWIPE" | "SYSTEM_NAV" | "READ_SCREEN" | "SPEAK_TEXT",
              "payload": {}
            }
            Reglas (SIMETRÍA TOTAL ANDROID <-> WINDOWS):
            1. Charla, dudas, análisis o seguimiento sin ejecutar apps: execution_scope = "NONE", command_type = "SPEAK_TEXT".
            2. AMBOS DISPOSITIVOS (este ANDROID y la PC WINDOWS) soportan exactamente los mismos comandos de control autónomo de pantalla (`SCREEN_TAP`, `SCREEN_SWIPE`, `TYPE_TEXT`, `SYSTEM_NAV`, `READ_SCREEN`, `OPEN_APP`, `OPEN_URL`):
               - Si pide algo "en mi PC", "en mi computadora", "en Windows" (ej. "haz clic en Suscribirse en mi PC", "baja la página en mi PC", "toma captura en mi PC", "ve al escritorio de mi PC"): execution_scope = "REMOTE", target_device = "WINDOWS".
               - Si pide manejar este móvil (o no menciona la PC): execution_scope = "LOCAL", target_device = "ANDROID".
            3. Esquemas de control autónomo en ambos dispositivos:
               - Tocar/hacer clic en un botón o texto en pantalla ("toca Buscar", "dale clic a Suscribirse", "presiona Enviar", "haz clic en el centro"): command_type = "SCREEN_TAP", payload = {"target_text": "Buscar"} (o {"x": 0.5, "y": 0.5}).
               - Deslizar o hacer scroll: command_type = "SCREEN_SWIPE", payload = {"direction": "swipe_up" | "swipe_down" | "scroll_up" | "scroll_down" | "left" | "right"}.
                 "Desliza hacia arriba" = swipe_up (gesto literal, p. ej. abrir drawer). "Desliza hacia abajo" = swipe_down. "Baja la página / siguiente video" = scroll_down. "Sube la página / vuelve arriba" = scroll_up.
               - Escribir texto y enviar ("escribe hola qué tal y envíalo"): command_type = "TYPE_TEXT", payload = {"text": "hola qué tal", "submit": true}.
               - Navegación del sistema ("ve atrás", "ve a inicio/escritorio", "abre notificaciones", "abre ajustes rápidos", "toma captura de pantalla", "cierra la ventana", "bloquea"): command_type = "SYSTEM_NAV", payload = {"action": "back" | "home" | "recents" | "notifications" | "quick_settings" | "screenshot" | "close" | "lock"}.
               - Leer qué hay en pantalla ("¿qué dice en mi pantalla?" / "¿qué hay abierto en mi PC?"): command_type = "READ_SCREEN", payload = {}.
               - Abrir apps ("abre WhatsApp", "abre TikTok", "abre Instagram", "abre Spotify", "abre Chrome"): command_type = "OPEN_APP", payload = {"app_name": "whatsapp"}.
        """.trimIndent()
    }

    private fun normalizeScreenSwipeIntent(
        intent: JarvisStructuredIntent,
        utterance: String
    ): JarvisStructuredIntent {
        if (intent.commandType != "SCREEN_SWIPE") return intent
        val lower = utterance.lowercase().trim()
        val current = intent.payload["direction"]?.jsonPrimitive?.contentOrNull
            ?.lowercase()
            ?.replace('-', '_')
            .orEmpty()

        val resolved = when {
            lower.contains("hacia arriba") -> "swipe_up"
            lower.contains("hacia abajo") -> "swipe_down"
            lower.contains("baja la página") || lower.contains("baja la pantalla") || lower.contains("siguiente video") -> "scroll_down"
            lower.contains("sube la página") || lower.contains("sube la pantalla") || lower.contains("vuelve arriba") -> "scroll_up"
            current in setOf("swipe_up", "swipe_down", "scroll_up", "scroll_down", "left", "right") -> current
            current == "up" -> "scroll_up"
            current == "down" -> "scroll_down"
            else -> "scroll_down"
        }

        if (resolved == current) return intent
        return intent.copy(
            payload = JsonObject(intent.payload.toMutableMap().apply {
                put("direction", JsonPrimitive(resolved))
            })
        )
    }

    suspend fun routePrompt(
        userUtterance: String,
        slots: List<ProviderSlotConfig>,
        history: List<ChatTurnDto> = emptyList(),
        userFacts: List<String> = emptyList()
    ): RouterDecision = withContext(Dispatchers.IO) {
        val activeSlots = slots.filter { it.enabled && it.apiKey.trim().length > 8 }
        val failoverNotes = mutableListOf<String>()

        for (slot in activeSlots) {
            try {
                var parsedIntent: JarvisStructuredIntent? = null
                val elapsed = measureTimeMillis {
                    parsedIntent = callProvider(slot, userUtterance, history, userFacts)
                        ?.let { normalizeScreenSwipeIntent(it, userUtterance) }
                }
                val resolved = parsedIntent
                if (resolved != null) {
                    return@withContext RouterDecision(
                        intent = resolved,
                        providerName = slot.provider.displayName,
                        latencyMs = elapsed,
                        failoverNotes = failoverNotes
                    )
                }
            } catch (e: Exception) {
                failoverNotes.add("${slot.provider.name}: ${e.message ?: "Timeout"}")
                // Automatic rotation jumps cleanly to the next configured free provider
            }
        }

        // Instant deterministic reflex fallback when offline or before user enters BYOK keys
        var localIntent: JarvisStructuredIntent
        val localElapsed = measureTimeMillis {
            localIntent = deterministicFallback(userUtterance)
        }

        RouterDecision(
            intent = localIntent,
            providerName = if (activeSlots.isEmpty()) "Local Reflex Engine" else "Local Failover",
            latencyMs = localElapsed.coerceAtLeast(4L),
            failoverNotes = failoverNotes
        )
    }

    suspend fun pingProvider(slot: ProviderSlotConfig): Triple<Boolean, Long, String> =
        withContext(Dispatchers.IO) {
            val k = slot.apiKey.trim()
            if (k.isBlank()) return@withContext Triple(false, 0L, "Ingresa una API Key primero.")
            if (k.startsWith("gsk_") && slot.provider != LlmProviderId.GROQ) {
                return@withContext Triple(false, 0L, "Clave gsk_ pertenece a Groq Cloud (tarjeta 01).")
            }
            if (k.startsWith("AIza") && slot.provider != LlmProviderId.GEMINI) {
                return@withContext Triple(false, 0L, "Clave AIza pertenece a Google AI Studio (tarjeta 02).")
            }
            if (k.startsWith("sk-or-") && slot.provider != LlmProviderId.OPENROUTER) {
                return@withContext Triple(false, 0L, "Clave sk-or- pertenece a OpenRouter (tarjeta 04).")
            }
            if (k.startsWith("csk-") && slot.provider != LlmProviderId.CEREBRAS) {
                return@withContext Triple(false, 0L, "Clave csk- pertenece a Cerebras (tarjeta 03).")
            }

            return@withContext try {
                val elapsed = measureTimeMillis {
                    callProvider(slot, "Hola Jarvis, confirma conexión en formato json.")
                }
                Triple(true, elapsed, "ONLINE")
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                val label = when {
                    msg.contains("402") -> "FALTA PLAN EXPERIMENT (console.mistral.ai/billing)"
                    msg.contains("429") -> "RATE LIMIT 429"
                    msg.isNotBlank() -> msg.take(70)
                    else -> "ERROR DE RED"
                }
                Triple(false, 0L, label)
            }
        }

    private val modelFallbacks = mapOf(
        LlmProviderId.GROQ to listOf(
            "meta-llama/llama-4-scout-17b-16e-instruct",
            "openai/gpt-oss-120b",
            "openai/gpt-oss-20b",
            "qwen/qwen3-32b",
            "llama-3.3-70b-versatile"
        ),
        LlmProviderId.GEMINI to listOf("gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-flash-latest"),
        LlmProviderId.CEREBRAS to listOf("llama3.1-8b", "qwen-3-32b", "llama-3.3-70b"),
        LlmProviderId.OPENROUTER to listOf("openrouter/free", "meta-llama/llama-3.3-70b-instruct:free"),
        LlmProviderId.MISTRAL to listOf("mistral-small-latest", "open-mistral-nemo")
    )

    private fun discoverLiveModel(slot: ProviderSlotConfig): String? {
        if (slot.provider == LlmProviderId.OPENROUTER) return null
        if (slot.provider == LlmProviderId.GEMINI) {
            val req = Request.Builder()
                .url("${slot.provider.endpoint}?key=${slot.apiKey.trim()}")
                .get()
                .build()
            return runCatching {
                httpClient.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) return@use null
                    val root = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
                    val models = root["models"]?.jsonArray ?: return@use null
                    models.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }
                        .firstOrNull { it.contains("flash") }
                        ?.removePrefix("models/")
                }
            }.getOrNull()
        }
        val modelsUrl = when (slot.provider) {
            LlmProviderId.GROQ -> "https://api.groq.com/openai/v1/models"
            LlmProviderId.CEREBRAS -> "https://api.cerebras.ai/v1/models"
            LlmProviderId.MISTRAL -> "https://api.mistral.ai/v1/models"
            else -> return null
        }
        val req = Request.Builder()
            .url(modelsUrl)
            .addHeader("Authorization", "Bearer ${slot.apiKey.trim()}")
            .get()
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@use null
                val root = json.parseToJsonElement(res.body?.string().orEmpty()).jsonObject
                val arr = root["data"]?.jsonArray ?: return@use null
                arr.mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }
                    .firstOrNull { id ->
                        !id.contains("whisper") &&
                            !id.contains("tts") &&
                            !id.contains("guard") &&
                            !id.contains("embed")
                    }
            }
        }.getOrNull()
    }

    private fun callProvider(
        slot: ProviderSlotConfig,
        userPrompt: String,
        history: List<ChatTurnDto> = emptyList(),
        userFacts: List<String> = emptyList()
    ): JarvisStructuredIntent {
        val candidates = (listOf(slot.provider.defaultModel) + modelFallbacks[slot.provider].orEmpty()).distinct()
        var lastException: Exception? = null
        for (modelName in candidates) {
            try {
                return callProviderWithModel(slot, modelName, userPrompt, history, userFacts)
            } catch (e: Exception) {
                lastException = e
                val msg = e.message.orEmpty()
                if (msg.contains("404") || msg.contains("400")) continue
                throw e
            }
        }
        val liveModel = discoverLiveModel(slot)
        if (!liveModel.isNullOrBlank() && liveModel !in candidates) {
            return callProviderWithModel(slot, liveModel, userPrompt, history, userFacts)
        }
        throw lastException ?: IOException("HTTP 404")
    }

    private fun callProviderWithModel(
        slot: ProviderSlotConfig,
        modelName: String,
        userPrompt: String,
        history: List<ChatTurnDto>,
        userFacts: List<String>
    ): JarvisStructuredIntent {
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val sysPrompt = buildSystemPrompt(userFacts)
        val recentTurns = history.takeLast(14)

        if (slot.provider == LlmProviderId.GEMINI) {
            val url =
                "${slot.provider.endpoint}/${modelName}:generateContent?key=${slot.apiKey.trim()}"
            val payload = buildJsonObject {
                putJsonObject("systemInstruction") {
                    put("parts", buildJsonArray {
                        addJsonObject { put("text", sysPrompt) }
                    })
                }
                put("contents", buildJsonArray {
                    recentTurns.forEach { turn ->
                        addJsonObject {
                            put("role", if (turn.role == "assistant") "model" else "user")
                            put("parts", buildJsonArray {
                                addJsonObject {
                                    put(
                                        "text",
                                        if (turn.role == "assistant") {
                                            """{"spoken_reply": ${JsonPrimitive(turn.content)}, "execution_scope": "NONE", "target_device": "ANDROID", "command_type": "SPEAK_TEXT", "payload": {}}"""
                                        } else turn.content
                                    )
                                }
                            })
                        }
                    }
                    addJsonObject {
                        put("role", "user")
                        put("parts", buildJsonArray {
                            addJsonObject { put("text", userPrompt) }
                        })
                    }
                })
                putJsonObject("generationConfig") {
                    put("temperature", 0.35)
                    put("responseMimeType", "application/json")
                }
            }

            val req = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody(mediaType))
                .build()

            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
                val rawBody = res.body?.string().orEmpty()
                val root = json.parseToJsonElement(rawBody).jsonObject
                val text = root["candidates"]
                    ?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("content")
                    ?.jsonObject?.get("parts")
                    ?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("text")
                    ?.jsonPrimitive?.contentOrNull
                    ?: throw IOException("Gemini empty response")

                return extractStructuredJson(text)
            }
        }

        // OpenAI-compatible providers (Groq, Cerebras, OpenRouter, Mistral)
        val bodyObj = buildJsonObject {
            put("model", modelName)
            put("temperature", 0.35)
            put("messages", buildJsonArray {
                addJsonObject {
                    put("role", "system")
                    put("content", sysPrompt)
                }
                recentTurns.forEach { turn ->
                    addJsonObject {
                        put("role", turn.role)
                        put(
                            "content",
                            if (turn.role == "assistant") {
                                """{"spoken_reply": ${JsonPrimitive(turn.content)}, "execution_scope": "NONE", "target_device": "ANDROID", "command_type": "SPEAK_TEXT", "payload": {}}"""
                            } else turn.content
                        )
                    }
                }
                addJsonObject {
                    put("role", "user")
                    put("content", userPrompt)
                }
            })
            if (slot.provider == LlmProviderId.GROQ || slot.provider == LlmProviderId.MISTRAL) {
                putJsonObject("response_format") {
                    put("type", "json_object")
                }
            }
        }

        val reqBuilder = Request.Builder()
            .url(slot.provider.endpoint)
            .addHeader("Authorization", "Bearer ${slot.apiKey.trim()}")
            .addHeader("Content-Type", "application/json")
            .post(bodyObj.toString().toRequestBody(mediaType))

        if (slot.provider == LlmProviderId.OPENROUTER) {
            reqBuilder.addHeader("HTTP-Referer", "https://github.com/SamuelPart/jarvis-ux")
            reqBuilder.addHeader("X-Title", "JARVIS Spatial Android")
        }

        httpClient.newCall(reqBuilder.build()).execute().use { res ->
            if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
            val rawBody = res.body?.string().orEmpty()
            val root = json.parseToJsonElement(rawBody).jsonObject
            val content = root["choices"]
                ?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("message")
                ?.jsonObject?.get("content")
                ?.jsonPrimitive?.contentOrNull
                ?: throw IOException("Empty completion")

            return extractStructuredJson(content)
        }
    }

    private fun extractStructuredJson(raw: String): JarvisStructuredIntent {
        val trimmed = raw.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start == -1 || end <= start) {
            if (trimmed.isNotEmpty() && !trimmed.startsWith("<")) {
                return JarvisStructuredIntent(
                    spokenReply = trimmed.replace("```json", "").replace("```", "").trim(),
                    executionScope = "NONE",
                    targetDevice = "ANDROID",
                    commandType = "SPEAK_TEXT"
                )
            }
            throw IOException("Malformed JSON payload")
        }
        return json.decodeFromString(
            JarvisStructuredIntent.serializer(),
            trimmed.substring(start, end + 1)
        )
    }

    private fun deterministicFallback(prompt: String): JarvisStructuredIntent {
        val lower = prompt.lowercase().trim()
        val targetsPc = lower.contains("pc") ||
            lower.contains("computadora") ||
            lower.contains("ordenador") ||
            lower.contains("windows") ||
            lower.contains("escritorio")

        val targetDevice = if (targetsPc) "WINDOWS" else "ANDROID"
        val scope = if (targetsPc) "REMOTE" else "LOCAL"

        if (lower.contains("youtube")) {
            return JarvisStructuredIntent(
                spokenReply = if (targetsPc) {
                    "Enviando orden a tu computadora para abrir YouTube."
                } else {
                    "Abriendo YouTube en tu teléfono."
                },
                executionScope = scope,
                targetDevice = targetDevice,
                commandType = "OPEN_URL",
                payload = JsonObject(mapOf("url" to JsonPrimitive("https://www.youtube.com")))
            )
        }

        if (lower.contains("chrome") && targetsPc) {
            return JarvisStructuredIntent(
                spokenReply = "Iniciando Google Chrome en tu computadora.",
                executionScope = "REMOTE",
                targetDevice = "WINDOWS",
                commandType = "OPEN_APP",
                payload = JsonObject(mapOf("app_name" to JsonPrimitive("chrome")))
            )
        }

        if (lower.contains("apaga") && targetsPc) {
            return JarvisStructuredIntent(
                spokenReply = "Enviando secuencia de apagado seguro a tu computadora.",
                executionScope = "REMOTE",
                targetDevice = "WINDOWS",
                commandType = "SYSTEM_POWER",
                payload = JsonObject(
                    mapOf(
                        "action" to JsonPrimitive("shutdown"),
                        "confirmed" to JsonPrimitive(true)
                    )
                )
            )
        }

        if (lower.contains("escribe") && targetsPc) {
            val cleaned = prompt.replace(Regex("(?i)^(jarvis[, ]*)?escribe( esto)?( en mi pc)?[: ]*"), "")
            return JarvisStructuredIntent(
                spokenReply = "Transcribiendo texto en tiempo real en tu PC.",
                executionScope = "REMOTE",
                targetDevice = "WINDOWS",
                commandType = "TYPE_TEXT",
                payload = JsonObject(mapOf("text" to JsonPrimitive(cleaned.ifBlank { prompt })))
            )
        }

        if (lower.contains("desliza") || lower.contains("baja") || lower.contains("scroll") || lower.contains("siguiente video") || lower.contains("sube")) {
            val dir = when {
                lower.contains("hacia arriba") -> "swipe_up"
                lower.contains("hacia abajo") -> "swipe_down"
                lower.contains("arriba") || lower.contains("sube") -> "scroll_up"
                lower.contains("izquierda") -> "left"
                lower.contains("derecha") -> "right"
                else -> "scroll_down"
            }
            return JarvisStructuredIntent(
                spokenReply = if (targetsPc) "Deslizando pantalla en tu PC." else "Deslizando tu pantalla.",
                executionScope = scope,
                targetDevice = targetDevice,
                commandType = "SCREEN_SWIPE",
                payload = JsonObject(mapOf("direction" to JsonPrimitive(dir)))
            )
        }

        if (lower.startsWith("toca ") || lower.contains("dale clic a ") || lower.contains("haz clic en ") || lower.contains("presiona ")) {
            val btn = prompt
                .replace(Regex("(?i)^(jarvis[, ]*)?(toca|dale clic a|haz clic en|presiona|haz toque en)\\s+"), "")
                .replace(Regex("(?i)\\s+en mi (pc|computadora|ordenador|windows)$"), "")
                .trim()
            return JarvisStructuredIntent(
                spokenReply = if (targetsPc) "Haciendo clic en $btn en tu PC." else "Tocando $btn en tu pantalla.",
                executionScope = scope,
                targetDevice = targetDevice,
                commandType = "SCREEN_TAP",
                payload = JsonObject(mapOf("target_text" to JsonPrimitive(btn)))
            )
        }

        if (lower.contains("captura de pantalla") || lower.contains("ve atrás") || lower.contains("regresa") || lower.contains("ve a inicio") || lower.contains("escritorio") || lower.contains("cierra la ventana")) {
            val nav = when {
                lower.contains("captura") -> "screenshot"
                lower.contains("inicio") || lower.contains("escritorio") -> "home"
                lower.contains("cierra") -> "close"
                else -> "back"
            }
            return JarvisStructuredIntent(
                spokenReply = if (targetsPc) "Ejecutando control en tu PC." else "Ejecutando control en tu celular.",
                executionScope = scope,
                targetDevice = targetDevice,
                commandType = "SYSTEM_NAV",
                payload = JsonObject(mapOf("action" to JsonPrimitive(nav)))
            )
        }

        if (lower.contains("alarma")) {
            return JarvisStructuredIntent(
                spokenReply = "Configurando alarma en tu Android.",
                executionScope = "LOCAL",
                targetDevice = "ANDROID",
                commandType = "SET_ALARM",
                payload = JsonObject(
                    mapOf(
                        "hour" to JsonPrimitive(7),
                        "minute" to JsonPrimitive(30),
                        "label" to JsonPrimitive("JARVIS")
                    )
                )
            )
        }

        if (lower.contains("mapa") || lower.contains("dirección") || lower.contains("cerca")) {
            return JarvisStructuredIntent(
                spokenReply = "Abriendo navegación en Google Maps.",
                executionScope = "LOCAL",
                targetDevice = "ANDROID",
                commandType = "OPEN_MAPS",
                payload = JsonObject(mapOf("query" to JsonPrimitive(prompt)))
            )
        }

        return JarvisStructuredIntent(
            spokenReply = "Sistema listo. Configura tus claves gratuitas en el panel Motor IA o pide una acción en tu PC o Android.",
            executionScope = "NONE",
            targetDevice = "ANDROID",
            commandType = "SPEAK_TEXT",
            payload = JsonObject(mapOf("text" to JsonPrimitive(prompt)))
        )
    }
}
