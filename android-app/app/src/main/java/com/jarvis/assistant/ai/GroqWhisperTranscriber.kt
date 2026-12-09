package com.jarvis.assistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * GroqWhisperTranscriber — Optional ultra-accurate speech-to-text transcription
 * using Groq's free `whisper-large-v3-turbo` endpoint when the user configures their Groq BYOK key.
 * Falls back transparently to Android's native `SpeechRecognizer` when offline or unconfigured.
 */
class GroqWhisperTranscriber {

    private val json = Json { ignoreUnknownKeys = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun transcribeAudioFile(
        audioFile: File,
        groqApiKey: String,
        language: String = "es"
    ): Result<String> = withContext(Dispatchers.IO) {
        if (groqApiKey.isBlank() || !audioFile.exists()) {
            return@withContext Result.failure(IllegalArgumentException("Groq API Key o archivo de audio no disponible."))
        }

        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                audioFile.name,
                audioFile.asRequestBody("audio/m4a".toMediaType())
            )
            .addFormDataPart("model", "whisper-large-v3-turbo")
            .addFormDataPart("language", language)
            .addFormDataPart("response_format", "json")
            .addFormDataPart("temperature", "0.0")
            .build()

        val request = Request.Builder()
            .url("https://api.groq.com/openai/v1/audio/transcriptions")
            .addHeader("Authorization", "Bearer ${groqApiKey.trim()}")
            .post(multipart)
            .build()

        return@withContext try {
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    Result.failure(IOException("Groq Whisper HTTP ${response.code}"))
                } else {
                    val parsed = json.parseToJsonElement(raw).jsonObject
                    val text = parsed["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (text.isEmpty()) {
                        Result.failure(IOException("Transcripción vacía"))
                    } else {
                        Result.success(text)
                    }
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
