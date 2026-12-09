package com.jarvis.assistant.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.app.NotificationCompat
import com.jarvis.assistant.MainActivity
import com.jarvis.assistant.ai.FreeLlmRouter
import com.jarvis.assistant.data.ChatTurnDto
import com.jarvis.assistant.data.DirectLanBridge
import com.jarvis.assistant.data.SecureKeyVault
import com.jarvis.assistant.data.SupabaseRealtimeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.util.Locale

/**
 * JarvisWakeWordService — Background Jarvis Listener using general STT.
 * Uses continuous general system speech recognition (not a local keyword spotter), but only reacts when the phrase contains “Jarvis”.
 * Runs as an Android Foreground Microphone Service + Partial WakeLock so you can say:
 *   - "Jarvis, desliza abajo" (while inside TikTok/Instagram/YouTube)
 *   - "Jarvis, toca Buscar"
 *   - "Jarvis, abre Spotify en mi computadora"
 *   - Or just "Jarvis" -> subtle acoustic chime -> listens for your full command!
 * Works even when the screen is off or you are inside any other app.
 */
class JarvisWakeWordService : Service() {

    companion object {
        private const val CHANNEL_ID = "jarvis_wake_sentinel_channel"
        private const val NOTIFICATION_ID = 7701

        const val ACTION_STOP = "com.jarvis.assistant.STOP_SENTINEL"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _lastBackgroundReply = MutableStateFlow("")
        val lastBackgroundReply: StateFlow<String> = _lastBackgroundReply.asStateFlow()

        @Volatile
        var isForegroundMicBusy: Boolean = false

        fun start(context: Context) {
            val intent = Intent(context, JarvisWakeWordService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, JarvisWakeWordService::class.java))
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val storageJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private lateinit var vault: SecureKeyVault
    private lateinit var actionExecutor: AndroidActionExecutor
    private lateinit var lanBridge: DirectLanBridge
    private lateinit var supabaseRepo: SupabaseRealtimeRepository
    private val llmRouter = FreeLlmRouter()

    private var wakeLock: PowerManager.WakeLock? = null
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    // True when user just said "Jarvis" alone and we are waiting for the follow-up command
    private var awaitingCommandAfterWakeWord = false
    private var isSpeakingOrProcessing = false
    private var pausedForForegroundUi = false

    private val wakeAliases = listOf("jarvis", "yarvis", "harvis", "llarvis", "charvis")

    override fun onCreate() {
        super.onCreate()
        vault = SecureKeyVault(applicationContext)
        actionExecutor = AndroidActionExecutor(applicationContext)
        lanBridge = DirectLanBridge(vault)
        supabaseRepo = SupabaseRealtimeRepository(vault)

        createNotificationChannel()
        val notification = buildNotification("Escuchando siempre “Jarvis” en segundo plano")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        acquirePartialWakeLock()
        initTts()
        startLanSentinel()
        startCloudSentinel()

        vault.alwaysListeningWakeWord = true
        _isRunning.value = true
        scheduleNextListenCycle(350L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            vault.alwaysListeningWakeWord = false
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun acquirePartialWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "JARVIS::WakeWordSentinelLock"
            ).apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun initTts() {
        tts = TextToSpeech(applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                var r = tts?.setLanguage(Locale("es", "PE"))
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    r = tts?.setLanguage(Locale("es", "MX"))
                }
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    r = tts?.setLanguage(Locale("es"))
                }
                ttsReady = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
                tts?.setSpeechRate(1.04f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        isSpeakingOrProcessing = true
                    }

                    override fun onDone(utteranceId: String?) {
                        isSpeakingOrProcessing = false
                        scheduleNextListenCycle(350L)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        isSpeakingOrProcessing = false
                        scheduleNextListenCycle(500L)
                    }
                })
            }
        }
    }

    /**
     * Cloud Sentinel: keeps the Supabase Realtime channel alive from the foreground service so
     * Windows → Android orders also arrive with the app closed or the screen off (outside home).
     * Incoming work is deduplicated process-wide so the app UI (if open) and this sentinel never double-run.
     */
    private fun startCloudSentinel() {
        if (!supabaseRepo.isAuthenticated()) return
        supabaseRepo.connectRealtimeStream(
            onWindowsConfirmation = { confirmationText, commandId ->
                if (!SupabaseRealtimeRepository.tryClaimConfirmation(commandId)) {
                    return@connectRealtimeStream // The app UI already announced it
                }
                isSpeakingOrProcessing = true
                _lastBackgroundReply.value = confirmationText
                speakAndResume(confirmationText)
            },
            onIncomingAndroidCommand = { cmd ->
                if (!SupabaseRealtimeRepository.tryClaimIncomingCommand(cmd.id)) {
                    return@connectRealtimeStream // The app UI already executed it
                }
                isSpeakingOrProcessing = true
                destroyRecognizer() // Free the mic so the sentinel's TTS doesn't get echoed back
                val outcome = actionExecutor.executeLocalAction(cmd.commandType, cmd.payloadJson)
                cmd.id?.let { commandId ->
                    serviceScope.launch(Dispatchers.IO) {
                        supabaseRepo.markCommandCompleted(commandId, outcome)
                    }
                }
                _lastBackgroundReply.value = "PC: $outcome"
                updateNotification("Orden de tu PC ejecutada: $outcome")
                speakAndResume("Listo. $outcome")
            }
        )
    }

    /**
     * LAN Sentinel: drains the PC → Android command queue straight from the wake-word foreground
     * service, so orders like "abre TikTok en mi celular" run even with the screen off and the app closed.
     * (The app's own poller is cancelled when the ViewModel dies; this one is not.)
     */
    private fun startLanSentinel() {
        serviceScope.launch {
            while (isActive && _isRunning.value) {
                runCatching {
                    if (lanBridge.isPaired()) {
                        val pending = lanBridge.pollCommandsFromPc()
                        for (cmd in pending) {
                            isSpeakingOrProcessing = true
                            destroyRecognizer() // Free the mic so the sentinel's TTS doesn't get echoed back
                            val outcome = actionExecutor.executeLocalAction(cmd.command_type, cmd.payload)
                            _lastBackgroundReply.value = "PC: $outcome"
                            updateNotification("Orden de tu PC ejecutada: $outcome")
                            speakAndResume("Listo. $outcome")
                        }
                    }
                }
                delay(2600)
            }
        }
    }

    private fun scheduleNextListenCycle(delayMs: Long) {
        mainHandler.removeCallbacksAndMessages(null)
        if (!_isRunning.value) return
        mainHandler.postDelayed({
            if (_isRunning.value && !isSpeakingOrProcessing) {
                if (isForegroundMicBusy) {
                    scheduleNextListenCycle(1200L)
                } else {
                    startSilentRecognitionCycle()
                }
            }
        }, delayMs)
    }

    private fun startSilentRecognitionCycle() {
        if (!SpeechRecognizer.isRecognitionAvailable(applicationContext)) {
            scheduleNextListenCycle(3000L)
            return
        }

        destroyRecognizer()
        val sr = SpeechRecognizer.createSpeechRecognizer(applicationContext)
        recognizer = sr

        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                val backoff = when (error) {
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1400L
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        awaitingCommandAfterWakeWord = false
                        300L
                    }
                    else -> 900L
                }
                scheduleNextListenCycle(backoff)
            }

            override fun onResults(results: Bundle?) {
                val spoken = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()

                if (spoken.isEmpty()) {
                    scheduleNextListenCycle(300L)
                    return
                }

                handleRecognizedPhrase(spoken)
            }

            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag().ifBlank { "es-419" })
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 2)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        }

        runCatching { sr.startListening(intent) }.onFailure {
            scheduleNextListenCycle(1500L)
        }
    }

    private fun handleRecognizedPhrase(rawSpoken: String) {
        val lower = rawSpoken.lowercase(Locale.ROOT).trim()

        // Case 1: We already heard "Jarvis" in the previous breath, so this entire phrase is the command
        if (awaitingCommandAfterWakeWord) {
            awaitingCommandAfterWakeWord = false
            executeWakeCommand(rawSpoken)
            return
        }

        // Case 2: Check if phrase contains "Jarvis" (or common Spanish phonetic variants)
        val matchedWake = wakeAliases.firstOrNull { lower.contains(it) }
        if (matchedWake == null) {
            // Ignore ambient conversation that wasn't addressed to JARVIS
            scheduleNextListenCycle(250L)
            return
        }

        val idx = lower.indexOf(matchedWake)
        val afterWake = rawSpoken.substring(idx + matchedWake.length)
            .trimStart(',', '.', ':', ' ', '¿', '¡')
            .trim()

        actionExecutor.performPrecisionHapticTick(strong = true)
        wakeScreenGentlyIfNeeded()

        if (afterWake.length < 2) {
            // User just called "Jarvis!" -> Chime + "Sí, dime" and listen immediately for the command
            awaitingCommandAfterWakeWord = true
            playSubtleConfirmationTone()
            updateNotification("Te escucho... di tu orden")
            speakAndResume("Te escucho.")
        } else {
            // User said "Jarvis, toca Suscribirse" or "Jarvis, abre YouTube en mi PC" in one sentence!
            playSubtleConfirmationTone()
            executeWakeCommand(afterWake)
        }
    }

    private fun executeWakeCommand(commandText: String) {
        isSpeakingOrProcessing = true
        destroyRecognizer()
        updateNotification("Ejecutando: “$commandText”")

        serviceScope.launch {
            val slots = vault.loadProviderSlots()
            val history = vault.loadConversationHistory(storageJson)
            val facts = vault.loadUserFacts(storageJson)

            val decision = llmRouter.routePrompt(
                userUtterance = commandText,
                slots = slots,
                history = history,
                userFacts = facts
            )
            val intent = decision.intent

            if (!intent.memoryFact.isNullOrBlank()) {
                vault.appendUserFact(storageJson, intent.memoryFact)
            }

            val spokenOutcome: String = if (intent.executionScope == "REMOTE" && intent.targetDevice == "WINDOWS") {
                val lanRes = if (lanBridge.isPaired()) {
                    lanBridge.sendCommandToPc(intent.commandType, intent.payload)
                } else null

                if (lanRes?.isSuccess == true) {
                    intent.spokenReply
                } else if (supabaseRepo.isAuthenticated()) {
                    val cloudRes = supabaseRepo.dispatchCommandToWindows(
                        commandType = intent.commandType,
                        payload = intent.payload,
                        providerName = decision.providerName,
                        latencyMs = decision.latencyMs
                    )
                    cloudRes.fold(
                        onSuccess = { intent.spokenReply },
                        onFailure = { err -> "No pude contactar tu PC: ${err.message}" }
                    )
                } else {
                    "Vincula primero tu PC en la pestaña Ecosistema."
                }
            } else if (intent.executionScope == "LOCAL") {
                val localMsg = actionExecutor.executeLocalAction(intent.commandType, intent.payload)
                intent.spokenReply.ifBlank { localMsg }
            } else {
                intent.spokenReply
            }

            val updatedHistory = (history + listOf(
                ChatTurnDto(role = "user", content = commandText),
                ChatTurnDto(role = "assistant", content = spokenOutcome)
            )).takeLast(36)
            vault.saveConversationHistory(storageJson, updatedHistory)

            _lastBackgroundReply.value = spokenOutcome
            updateNotification("Escuchando siempre “Jarvis” · Última: $spokenOutcome")
            delay(150)
            speakAndResume(spokenOutcome)
        }
    }

    private fun speakAndResume(text: String) {
        if (ttsReady && text.isNotBlank()) {
            tts?.speak(
                text,
                TextToSpeech.QUEUE_FLUSH,
                null,
                "jarvis-bg-${System.currentTimeMillis()}"
            )
        } else {
            isSpeakingOrProcessing = false
            scheduleNextListenCycle(400L)
        }
    }

    private fun playSubtleConfirmationTone() {
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 45)
            tone.startTone(ToneGenerator.TONE_PROP_ACK, 95)
            mainHandler.postDelayed({ tone.release() }, 200L)
        }
    }

    @Suppress("DEPRECATION")
    private fun wakeScreenGentlyIfNeeded() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isInteractive) {
                val screenWake = pm.newWakeLock(
                    PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "JARVIS::WakeScreen"
                )
                screenWake.acquire(6000L)
            }
        }
    }

    private fun destroyRecognizer() {
        runCatching {
            recognizer?.stopListening()
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "JARVIS Escucha en segundo plano",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Mantiene a JARVIS atento a la palabra clave 'Jarvis' en otras apps o con pantalla apagada."
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, JarvisWakeWordService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("JARVIS · Centinela de Voz Activo")
            .setContentText(statusText)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Pausar escucha", stopIntent)
            .build()
    }

    private fun updateNotification(statusText: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(statusText))
    }

    override fun onDestroy() {
        _isRunning.value = false
        mainHandler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        runCatching {
            supabaseRepo.disconnectRealtime()
        }
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        serviceScope.cancel()
        super.onDestroy()
    }
}
