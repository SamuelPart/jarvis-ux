package com.jarvis.assistant.data

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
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
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * SupabaseRealtimeRepository — Connects Android <-> Windows over Supabase Auth, PostgREST,
 * and Phoenix Realtime WebSocket channels (`device_commands` & `user_devices`).
 */
class SupabaseRealtimeRepository(private val vault: SecureKeyVault) {

    companion object {
        /**
         * Process-wide dedupe of incoming cloud commands so the app (ViewModel) and the 24/7
         * wake-word sentinel never execute the same `device_commands` row twice.
         * Returns true exactly once per command id.
         */
        private val claimedIncomingIds = LinkedHashSet<String>()

        @JvmStatic
        fun tryClaimIncomingCommand(commandId: String?): Boolean {
            if (commandId.isNullOrBlank()) return true
            synchronized(claimedIncomingIds) {
                if (claimedIncomingIds.contains(commandId)) return false
                claimedIncomingIds.add(commandId)
                while (claimedIncomingIds.size > 80) {
                    val it = claimedIncomingIds.iterator()
                    it.next()
                    it.remove()
                }
                return true
            }
        }

        private val claimedConfirmationIds = LinkedHashSet<String>()

        /**
         * Dedupe of PC completion confirmations so only the app OR the 24/7 sentinel speaks the
         * confirmation aloud, never both.
         */
        @JvmStatic
        fun tryClaimConfirmation(commandId: String?): Boolean {
            if (commandId.isNullOrBlank()) return true
            synchronized(claimedConfirmationIds) {
                if (claimedConfirmationIds.contains(commandId)) return false
                claimedConfirmationIds.add(commandId)
                while (claimedConfirmationIds.size > 80) {
                    val it = claimedConfirmationIds.iterator()
                    it.next()
                    it.remove()
                }
                return true
            }
        }
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // Keep WebSocket alive
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private var realtimeSocket: WebSocket? = null

    fun isConfigured(): Boolean =
        vault.supabaseUrl.startsWith("https://") && vault.supabaseAnonKey.length > 20

    fun isAuthenticated(): Boolean =
        isConfigured() && vault.supabaseAccessToken.isNotBlank() && vault.supabaseUserId.isNotBlank()

    suspend fun signInWithEmail(email: String, password: String): Result<String> =
        withContext(Dispatchers.IO) {
            if (!isConfigured()) {
                return@withContext Result.failure(IllegalStateException("Configura primero URL y Anon Key de Supabase."))
            }

            val url = "${vault.supabaseUrl.trimEnd('/')}/auth/v1/token?grant_type=password"
            val payload = buildJsonObject {
                put("email", email.trim())
                put("password", password)
            }

            val req = Request.Builder()
                .url(url)
                .addHeader("apikey", vault.supabaseAnonKey)
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()

            try {
                client.newCall(req).execute().use { res ->
                    val body = res.body?.string().orEmpty()
                    if (!res.isSuccessful) {
                        return@withContext Result.failure(IOException("Auth HTTP ${res.code}"))
                    }
                    val obj = json.parseToJsonElement(body).jsonObject
                    val accessToken = obj["access_token"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val userObj = obj["user"]?.jsonObject
                    val userId = userObj?.get("id")?.jsonPrimitive?.contentOrNull.orEmpty()
                    val userEmail = userObj?.get("email")?.jsonPrimitive?.contentOrNull ?: email

                    vault.supabaseAccessToken = accessToken
                    vault.supabaseUserId = userId
                    vault.supabaseUserEmail = userEmail

                    registerAndroidPresence()
                    Result.success(userEmail)
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun signOut() {
        disconnectRealtime()
        vault.supabaseAccessToken = ""
        vault.supabaseUserId = ""
        vault.supabaseUserEmail = ""
    }

    suspend fun registerAndroidPresence() = withContext(Dispatchers.IO) {
        if (!isAuthenticated()) return@withContext
        val endpoint =
            "${vault.supabaseUrl.trimEnd('/')}/rest/v1/user_devices?on_conflict=user_id,device_key"

        val dto = ConnectedDeviceDto(
            userId = vault.supabaseUserId,
            deviceKey = vault.deviceKey,
            deviceName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
            platform = "ANDROID",
            isOnline = true
        )

        val req = Request.Builder()
            .url(endpoint)
            .addHeader("apikey", vault.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${vault.supabaseAccessToken}")
            .addHeader("Prefer", "resolution=merge-duplicates")
            .post(json.encodeToString(dto).toRequestBody("application/json".toMediaType()))
            .build()

        runCatching { client.newCall(req).execute().close() }
    }

    suspend fun fetchEcosystemDevices(): List<ConnectedDeviceDto> = withContext(Dispatchers.IO) {
        if (!isAuthenticated()) return@withContext emptyList()
        val endpoint =
            "${vault.supabaseUrl.trimEnd('/')}/rest/v1/user_devices?select=*&order=last_seen_at.desc"
        val req = Request.Builder()
            .url(endpoint)
            .addHeader("apikey", vault.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${vault.supabaseAccessToken}")
            .get()
            .build()

        return@withContext try {
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) emptyList()
                else json.decodeFromString<List<ConnectedDeviceDto>>(res.body?.string().orEmpty())
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun dispatchCommandToWindows(
        commandType: String,
        payload: JsonObject,
        providerName: String,
        latencyMs: Long
    ): Result<DeviceCommandDto> = withContext(Dispatchers.IO) {
        if (!isAuthenticated()) {
            return@withContext Result.failure(IllegalStateException("Inicia sesión en Ecosistema para enviar órdenes a tu PC."))
        }

        val endpoint = "${vault.supabaseUrl.trimEnd('/')}/rest/v1/device_commands"
        val dto = DeviceCommandDto(
            userId = vault.supabaseUserId,
            sourceDevice = "ANDROID",
            targetDevice = "WINDOWS",
            commandType = commandType,
            payloadJson = payload,
            status = "PENDING",
            providerUsed = providerName,
            latencyMs = latencyMs
        )

        val req = Request.Builder()
            .url(endpoint)
            .addHeader("apikey", vault.supabaseAnonKey)
            .addHeader("Authorization", "Bearer ${vault.supabaseAccessToken}")
            .addHeader("Prefer", "return=representation")
            .post(json.encodeToString(dto).toRequestBody("application/json".toMediaType()))
            .build()

        return@withContext try {
            client.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    Result.failure(IOException("Error Supabase HTTP ${res.code}"))
                } else {
                    val inserted = json.decodeFromString<List<DeviceCommandDto>>(raw).first()
                    Result.success(inserted)
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun markCommandCompleted(commandId: String, responseText: String) =
        withContext(Dispatchers.IO) {
            if (!isAuthenticated()) return@withContext
            val endpoint =
                "${vault.supabaseUrl.trimEnd('/')}/rest/v1/device_commands?id=eq.$commandId"
            val patch = buildJsonObject {
                put("status", "COMPLETED")
                put("response_text", responseText)
            }
            val req = Request.Builder()
                .url(endpoint)
                .addHeader("apikey", vault.supabaseAnonKey)
                .addHeader("Authorization", "Bearer ${vault.supabaseAccessToken}")
                .patch(patch.toString().toRequestBody("application/json".toMediaType()))
                .build()
            runCatching { client.newCall(req).execute().close() }
        }

    /**
     * Subscribes over Phoenix Realtime WebSocket to receive:
     * 1) Instant confirmation when Windows finishes an order (`status = COMPLETED`) so Android speaks it aloud.
     * 2) Instant incoming commands sent from Windows (`target_device = ANDROID`).
     */
    fun connectRealtimeStream(
        onWindowsConfirmation: (responseText: String, commandId: String?) -> Unit,
        onIncomingAndroidCommand: (DeviceCommandDto) -> Unit
    ) {
        if (!isAuthenticated()) return
        disconnectRealtime()

        val wsBase = vault.supabaseUrl
            .trimEnd('/')
            .replaceFirst("https://", "wss://")
        val wsUrl =
            "$wsBase/realtime/v1/websocket?apikey=${vault.supabaseAnonKey}&vsn=1.0.0"

        val request = Request.Builder().url(wsUrl).build()
        realtimeSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                val joinMsg = buildJsonObject {
                    put("topic", "realtime:public:device_commands")
                    put("event", "phx_join")
                    put("ref", "1")
                    put("payload", buildJsonObject {
                        put("access_token", vault.supabaseAccessToken)
                        put("config", buildJsonObject {
                            put("postgres_changes", kotlinx.serialization.json.buildJsonArray {
                                add(buildJsonObject {
                                    put("event", "*")
                                    put("schema", "public")
                                    put("table", "device_commands")
                                    put("filter", "user_id=eq.${vault.supabaseUserId}")
                                })
                            })
                        })
                    })
                }
                webSocket.send(joinMsg.toString())
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val envelope = json.parseToJsonElement(text).jsonObject
                    val event = envelope["event"]?.jsonPrimitive?.contentOrNull ?: return
                    if (event == "postgres_changes") {
                        val data = envelope["payload"]?.jsonObject?.get("data")?.jsonObject ?: return
                        val type = data["type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val recordObj = data["record"]?.jsonObject ?: return
                        val cmd = json.decodeFromJsonElement(DeviceCommandDto.serializer(), recordObj)

                        if (type == "UPDATE" &&
                            cmd.sourceDevice == "ANDROID" &&
                            cmd.targetDevice == "WINDOWS" &&
                            cmd.status == "COMPLETED" &&
                            !cmd.responseText.isNullOrBlank()
                        ) {
                            onWindowsConfirmation(cmd.responseText, cmd.id)
                        } else if (type == "INSERT" &&
                            cmd.targetDevice == "ANDROID" &&
                            cmd.status == "PENDING"
                        ) {
                            onIncomingAndroidCommand(cmd)
                        }
                    }
                }
            }
        })
    }

    fun disconnectRealtime() {
        realtimeSocket?.close(1000, "Closing JARVIS session")
        realtimeSocket = null
    }
}
