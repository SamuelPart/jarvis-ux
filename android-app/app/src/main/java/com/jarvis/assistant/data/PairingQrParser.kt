package com.jarvis.assistant.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.UUID

@Serializable
data class PairingTokenDto(
    val id: String? = null,
    val user_id: String,
    val pairing_code: String,
    val issuer_device: String,
    val claimed: Boolean = false
)

/**
 * PairingQrParser — Parses QR payloads scanned or pasted from Windows Floating Island
 * (`{"v":1,"bridge":"jarvis-supabase-realtime","supabaseUrl":"...","hostDevice":"...","deviceId":"..."}`
 * or `jarvis://pair?...`) and coordinates `device_pairing_tokens` claims in Supabase.
 */
object PairingQrParser {

    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient()

    data class ParsedQrLink(
        val mode: String = "cloud",
        val lanIp: String = "",
        val lanPin: String = "",
        val supabaseUrl: String = "",
        val hostDevice: String = "Windows PC",
        val remoteDeviceId: String = ""
    )

    fun parsePayload(rawQr: String): ParsedQrLink? {
        val trimmed = rawQr.trim()
        if (trimmed.startsWith("{")) {
            return runCatching {
                val obj = json.parseToJsonElement(trimmed).jsonObject
                val mode = obj["mode"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (mode == "jarvis-lan-direct") {
                    ParsedQrLink(
                        mode = "lan",
                        lanIp = obj["ip"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        lanPin = obj["pin"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        hostDevice = obj["host"]?.jsonPrimitive?.contentOrNull ?: "Windows PC"
                    )
                } else {
                    ParsedQrLink(
                        mode = "cloud",
                        supabaseUrl = obj["supabaseUrl"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        hostDevice = obj["hostDevice"]?.jsonPrimitive?.contentOrNull ?: "Windows PC",
                        remoteDeviceId = obj["deviceId"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    )
                }
            }.getOrNull()
        }

        if (trimmed.startsWith("jarvis://pair")) {
            val uri = android.net.Uri.parse(trimmed)
            val ip = uri.getQueryParameter("ip").orEmpty()
            val pin = uri.getQueryParameter("pin").orEmpty()
            if (ip.isNotBlank() && pin.isNotBlank()) {
                return ParsedQrLink(
                    mode = "lan",
                    lanIp = ip,
                    lanPin = pin,
                    hostDevice = uri.getQueryParameter("host") ?: "Windows PC"
                )
            }
            return ParsedQrLink(
                mode = "cloud",
                supabaseUrl = uri.getQueryParameter("bridge").orEmpty(),
                hostDevice = uri.getQueryParameter("host") ?: "Windows PC",
                remoteDeviceId = uri.getQueryParameter("device").orEmpty()
            )
        }

        return null
    }

    suspend fun createPairingToken(vault: SecureKeyVault): Result<String> =
        withContext(Dispatchers.IO) {
            if (vault.supabaseUrl.isBlank() || vault.supabaseAccessToken.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Sesión Supabase requerida."))
            }

            val code = "JRV-${UUID.randomUUID().toString().take(6).uppercase()}"
            val dto = PairingTokenDto(
                user_id = vault.supabaseUserId,
                pairing_code = code,
                issuer_device = "ANDROID"
            )

            val req = Request.Builder()
                .url("${vault.supabaseUrl.trimEnd('/')}/rest/v1/device_pairing_tokens")
                .addHeader("apikey", vault.supabaseAnonKey)
                .addHeader("Authorization", "Bearer ${vault.supabaseAccessToken}")
                .post(json.encodeToString(dto).toRequestBody("application/json".toMediaType()))
                .build()

            return@withContext try {
                http.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) Result.failure(IOException("HTTP ${res.code}"))
                    else Result.success(code)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun claimPairingToken(vault: SecureKeyVault, code: String): Result<Boolean> =
        withContext(Dispatchers.IO) {
            if (vault.supabaseUrl.isBlank() || vault.supabaseAccessToken.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Sesión Supabase requerida."))
            }

            val patch = buildJsonObject { put("claimed", true) }
            val req = Request.Builder()
                .url("${vault.supabaseUrl.trimEnd('/')}/rest/v1/device_pairing_tokens?pairing_code=eq.${code.trim().uppercase()}")
                .addHeader("apikey", vault.supabaseAnonKey)
                .addHeader("Authorization", "Bearer ${vault.supabaseAccessToken}")
                .patch(patch.toString().toRequestBody("application/json".toMediaType()))
                .build()

            return@withContext try {
                http.newCall(req).execute().use { res ->
                    Result.success(res.isSuccessful)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
}
