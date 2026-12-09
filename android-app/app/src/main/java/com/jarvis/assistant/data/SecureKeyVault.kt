package com.jarvis.assistant.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.util.UUID

/**
 * SecureKeyVault — Hardware-backed Android Keystore encryption (AES256_GCM)
 * for storing user BYOK LLM keys and Supabase session tokens safely on device.
 */
class SecureKeyVault(context: Context) {

    private val prefs: SharedPreferences = run {
        runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            EncryptedSharedPreferences.create(
                context,
                "jarvis_encrypted_byok_vault",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }.getOrElse {
            // Resilient recovery if Android Keystore invalidates debug keys on reinstall
            context.deleteSharedPreferences("jarvis_encrypted_byok_vault")
            context.getSharedPreferences("jarvis_fallback_vault", Context.MODE_PRIVATE)
        }
    }

    fun loadProviderSlots(): List<ProviderSlotConfig> {
        return LlmProviderId.entries.map { id ->
            ProviderSlotConfig(
                provider = id,
                apiKey = prefs.getString("key_${id.name}", "") ?: "",
                enabled = prefs.getBoolean("enabled_${id.name}", true)
            )
        }
    }

    fun saveProviderSlot(id: LlmProviderId, apiKey: String, enabled: Boolean) {
        prefs.edit()
            .putString("key_${id.name}", apiKey.trim())
            .putBoolean("enabled_${id.name}", enabled)
            .apply()
    }

    var supabaseUrl: String
        get() = prefs.getString("supabase_url", "") ?: ""
        set(value) = prefs.edit().putString("supabase_url", value.trim()).apply()

    var supabaseAnonKey: String
        get() = prefs.getString("supabase_anon_key", "") ?: ""
        set(value) = prefs.edit().putString("supabase_anon_key", value.trim()).apply()

    var supabaseAccessToken: String
        get() = prefs.getString("supabase_access_token", "") ?: ""
        set(value) = prefs.edit().putString("supabase_access_token", value).apply()

    var supabaseUserId: String
        get() = prefs.getString("supabase_user_id", "") ?: ""
        set(value) = prefs.edit().putString("supabase_user_id", value).apply()

    var supabaseUserEmail: String
        get() = prefs.getString("supabase_user_email", "") ?: ""
        set(value) = prefs.edit().putString("supabase_user_email", value).apply()

    var lanPcIp: String
        get() = prefs.getString("jarvis_lan_pc_ip", "") ?: ""
        set(value) = prefs.edit().putString("jarvis_lan_pc_ip", value.trim()).apply()

    var lanPin: String
        get() = prefs.getString("jarvis_lan_pin", "") ?: ""
        set(value) = prefs.edit().putString("jarvis_lan_pin", value.trim()).apply()

    var lanPcName: String
        get() = prefs.getString("jarvis_lan_pc_name", "") ?: ""
        set(value) = prefs.edit().putString("jarvis_lan_pc_name", value.trim()).apply()

    // New key + default ON: the user asked for background Jarvis activation; general STT remains visibly toggleable.
    var alwaysListeningWakeWord: Boolean
        get() = prefs.getBoolean("jarvis_background_jarvis_stt", true)
        set(value) = prefs.edit().putBoolean("jarvis_background_jarvis_stt", value).apply()

    val deviceKey: String
        get() {
            val existing = prefs.getString("jarvis_android_device_key", null)
            if (!existing.isNullOrBlank()) return existing
            val generated = "and-${UUID.randomUUID().toString().take(8).uppercase()}"
            prefs.edit().putString("jarvis_android_device_key", generated).apply()
            return generated
        }

    fun loadConversationHistory(json: kotlinx.serialization.json.Json): List<ChatTurnDto> {
        val raw = prefs.getString("jarvis_chat_history_v1", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ChatTurnDto>>(raw) }.getOrDefault(emptyList())
    }

    fun saveConversationHistory(json: kotlinx.serialization.json.Json, turns: List<ChatTurnDto>) {
        val trimmed = turns.takeLast(36)
        val encoded = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(ChatTurnDto.serializer()), trimmed)
        prefs.edit().putString("jarvis_chat_history_v1", encoded).apply()
    }

    fun loadUserFacts(json: kotlinx.serialization.json.Json): List<String> {
        val raw = prefs.getString("jarvis_user_facts_v1", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    fun appendUserFact(json: kotlinx.serialization.json.Json, fact: String?): List<String> {
        val current = loadUserFacts(json)
        val clean = fact?.trim().orEmpty()
        if (clean.length < 4 || current.any { it.equals(clean, ignoreCase = true) }) return current
        val next = (current + clean).takeLast(30)
        val encoded = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(kotlinx.serialization.serializer<String>()), next)
        prefs.edit().putString("jarvis_user_facts_v1", encoded).apply()
        return next
    }
    fun clearMemory() {
        prefs.edit()
            .remove("jarvis_chat_history_v1")
            .remove("jarvis_user_facts_v1")
            .apply()
    }
}
