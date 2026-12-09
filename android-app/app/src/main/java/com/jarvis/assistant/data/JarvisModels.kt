package com.jarvis.assistant.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject

enum class JarvisCoreState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    REMOTE_SYNC
}

enum class LlmProviderId(
    val displayName: String,
    val subtitle: String,
    val defaultModel: String,
    val endpoint: String
) {
    GROQ(
        displayName = "Groq Cloud",
        subtitle = "Llama 3.3 70B · Inferencia LPU ultra rápida",
        defaultModel = "llama-3.3-70b-versatile",
        endpoint = "https://api.groq.com/openai/v1/chat/completions"
    ),
    GEMINI(
        displayName = "Google AI Studio",
        subtitle = "Gemini 2.5 Flash · Nivel gratuito generoso",
        defaultModel = "gemini-2.5-flash",
        endpoint = "https://generativelanguage.googleapis.com/v1beta/models"
    ),
    CEREBRAS(
        displayName = "Cerebras Inference",
        subtitle = "Llama 3.1 / 3.3 · Wafer-Scale baja latencia",
        defaultModel = "llama3.1-8b",
        endpoint = "https://api.cerebras.ai/v1/chat/completions"
    ),
    OPENROUTER(
        displayName = "OpenRouter (:free)",
        subtitle = "Auto-Router gratuito multi-modelo (:free)",
        defaultModel = "openrouter/free",
        endpoint = "https://openrouter.ai/api/v1/chat/completions"
    ),
    MISTRAL(
        displayName = "Mistral La Plateforme",
        subtitle = "Mistral Small Latest · Respaldo estructurado",
        defaultModel = "mistral-small-latest",
        endpoint = "https://api.mistral.ai/v1/chat/completions"
    )
}

data class ProviderSlotConfig(
    val provider: LlmProviderId,
    val apiKey: String = "",
    val enabled: Boolean = true,
    val lastPingMs: Long? = null,
    val statusLabel: String = "UNTESTED"
)

@Serializable
data class ChatTurnDto(
    val role: String, // "user" | "assistant"
    val content: String
)

@Serializable
data class JarvisStructuredIntent(
    @SerialName("thought")
    val thought: String? = null,
    @SerialName("spoken_reply")
    val spokenReply: String = "Orden procesada.",
    @SerialName("memory_fact")
    val memoryFact: String? = null,
    @SerialName("execution_scope")
    val executionScope: String = "NONE", // LOCAL | REMOTE | NONE
    @SerialName("target_device")
    val targetDevice: String = "ANDROID", // ANDROID | WINDOWS
    @SerialName("command_type")
    val commandType: String = "SPEAK_TEXT",
    @SerialName("payload")
    val payload: JsonObject = buildJsonObject {}
)

data class RouterDecision(
    val intent: JarvisStructuredIntent,
    val providerName: String,
    val latencyMs: Long,
    val failoverNotes: List<String> = emptyList()
)

@Serializable
data class DeviceCommandDto(
    val id: String? = null,
    @SerialName("user_id")
    val userId: String,
    @SerialName("source_device")
    val sourceDevice: String,
    @SerialName("target_device")
    val targetDevice: String,
    @SerialName("command_type")
    val commandType: String,
    @SerialName("payload_json")
    val payloadJson: JsonObject = buildJsonObject {},
    val status: String = "PENDING",
    @SerialName("response_text")
    val responseText: String? = null,
    @SerialName("provider_used")
    val providerUsed: String? = null,
    @SerialName("latency_ms")
    val latencyMs: Long? = null,
    @SerialName("created_at")
    val createdAt: String? = null
)

@Serializable
data class ConnectedDeviceDto(
    val id: String? = null,
    @SerialName("user_id")
    val userId: String,
    @SerialName("device_key")
    val deviceKey: String,
    @SerialName("device_name")
    val deviceName: String,
    val platform: String,
    @SerialName("is_online")
    val isOnline: Boolean = true,
    @SerialName("last_seen_at")
    val lastSeenAt: String? = null
)
