package com.jarvis.assistant.data

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

@Serializable
data class LanQueuedCommandDto(
    val id: String,
    val command_type: String,
    val payload: JsonObject = buildJsonObject {}
)

@Serializable
data class LanPollResponseDto(
    val ok: Boolean = false,
    val commands: List<LanQueuedCommandDto> = emptyList()
)

/**
 * DirectLanBridge — Zero-Config Wi-Fi Pairing between Android & Windows PC using ONLY
 * the PC's local IP + 6-digit PIN (zero Supabase, zero accounts, zero API keys).
 */
class DirectLanBridge(private val vault: SecureKeyVault) {

    private val json = Json { ignoreUnknownKeys = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    private val deviceLabel = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

    fun isPaired(): Boolean =
        vault.lanPcIp.isNotBlank() && vault.lanPin.length == 6

    suspend fun pairWithPc(ipInput: String, pinInput: String): Result<String> =
        withContext(Dispatchers.IO) {
            val cleanIp = ipInput.trim().removePrefix("http://").substringBefore(":")
            val cleanPin = pinInput.replace(" ", "").trim()
            if (cleanIp.isBlank() || cleanPin.length != 6) {
                return@withContext Result.failure(IllegalArgumentException("Ingresa la IP de tu PC y el código PIN de 6 dígitos."))
            }

            val body = buildJsonObject {
                put("pin", cleanPin)
                put("device_name", deviceLabel)
            }

            val req = Request.Builder()
                .url("http://$cleanIp:8765/lan/pair")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()

            return@withContext try {
                client.newCall(req).execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    if (!res.isSuccessful) {
                        Result.failure(IOException("PIN incorrecto o PC no encontrada en la misma red Wi-Fi."))
                    } else {
                        val obj = json.parseToJsonElement(raw).jsonObject
                        val hostName = obj["host_name"]?.jsonPrimitive?.contentOrNull ?: "Windows PC"
                        vault.lanPcIp = cleanIp
                        vault.lanPin = cleanPin
                        vault.lanPcName = hostName
                        Result.success(hostName)
                    }
                }
            } catch (_: Exception) {
                Result.failure(IOException("No se pudo conectar a $cleanIp. Verifica estar en el mismo Wi-Fi."))
            }
        }

    suspend fun sendCommandToPc(commandType: String, payload: JsonObject): Result<String> =
        withContext(Dispatchers.IO) {
            if (!isPaired()) {
                return@withContext Result.failure(IllegalStateException("Aún no vinculaste tu PC."))
            }

            val body = buildJsonObject {
                put("pin", vault.lanPin)
                put("device_name", deviceLabel)
                put("command_type", commandType)
                put("payload", payload)
            }

            val req = Request.Builder()
                .url("http://${vault.lanPcIp}:8765/lan/command-to-pc")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()

            return@withContext try {
                client.newCall(req).execute().use { res ->
                    val raw = res.body?.string().orEmpty()
                    if (!res.isSuccessful) {
                        Result.failure(IOException("Error LAN HTTP ${res.code}"))
                    } else {
                        val obj = json.parseToJsonElement(raw).jsonObject
                        val msg = obj["response_text"]?.jsonPrimitive?.contentOrNull ?: "Orden ejecutada en tu PC."
                        Result.success(msg)
                    }
                }
            } catch (_: Exception) {
                Result.failure(IOException("Tu PC no respondió por Wi-Fi."))
            }
        }

    suspend fun pollCommandsFromPc(): List<LanQueuedCommandDto> =
        withContext(Dispatchers.IO) {
            if (!isPaired()) return@withContext emptyList()
            val encodedDevice = URLEncoder.encode(deviceLabel, "UTF-8")
            val url = "http://${vault.lanPcIp}:8765/lan/poll-android?pin=${vault.lanPin}&device=$encodedDevice"
            val req = Request.Builder().url(url).get().build()

            return@withContext try {
                client.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) emptyList()
                    else {
                        val parsed = json.decodeFromString<LanPollResponseDto>(res.body?.string().orEmpty())
                        parsed.commands
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

    fun unpair() {
        vault.lanPcIp = ""
        vault.lanPin = ""
        vault.lanPcName = ""
    }
}
