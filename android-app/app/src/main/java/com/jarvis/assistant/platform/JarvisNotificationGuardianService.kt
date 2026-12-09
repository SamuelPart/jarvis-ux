package com.jarvis.assistant.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.jarvis.assistant.MainActivity
import com.jarvis.assistant.ai.FreeLlmRouter
import com.jarvis.assistant.data.DirectLanBridge
import com.jarvis.assistant.data.SecureKeyVault
import com.jarvis.assistant.data.SupabaseRealtimeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * JarvisNotificationGuardianService — device-wide guardian for Android notifications and calls.
 *
 * Disabled by default. The user must explicitly enable Guardian and grant Android Notification Access.
 * It reads notification contents only for on-device urgency triage. Nothing is persisted.
 * Urgent alerts are announced calmly three times and mirrored once to Windows when paired.
 */
class JarvisNotificationGuardianService : NotificationListenerService(), TextToSpeech.OnInitListener {

    companion object {
        const val ACTION_ACK_ALERT = "com.jarvis.assistant.GUARDIAN_ACK_ALERT"
        private const val CHANNEL_ID = "jarvis_guardian_alerts"
        private const val SILENT_CHANNEL_ID = "jarvis_guardian_silent"
        private const val NOTIFICATION_ID = 8817
        private const val SEEN_TTL_MS = 5 * 60_000L

        @Volatile
        var lastAlertSummary: String = ""
            private set

        @Volatile
        private var alertAckVersion: Long = 0L

        fun acknowledgeAllAlerts(context: Context) {
            alertAckVersion += 1
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }

        fun isNotificationAccessGranted(context: Context): Boolean {
            return NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val seen = ConcurrentHashMap<String, Long>()
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var alertSequence = 0L
    private lateinit var vault: SecureKeyVault
    private lateinit var lanBridge: DirectLanBridge
    private lateinit var supabaseRepo: SupabaseRealtimeRepository
    private val llmRouter = FreeLlmRouter()

    override fun onCreate() {
        super.onCreate()
        vault = SecureKeyVault(applicationContext)
        lanBridge = DirectLanBridge(vault)
        supabaseRepo = SupabaseRealtimeRepository(vault)
        createNotificationChannel()
        tts = TextToSpeech(this, this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_ACK_ALERT) {
            acknowledgeAllAlerts(this)
        }
        return START_STICKY
    }

    private fun isInQuietHours(): Boolean {
        if (!vault.guardianQuietHoursEnabled) return false
        val cal = Calendar.getInstance()
        val nowMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val start = vault.guardianQuietStartMinutes
        val end = vault.guardianQuietEndMinutes
        return if (start <= end) nowMinutes in start until end else (nowMinutes >= start || nowMinutes < end)
    }

    private fun repeatIntervalMs(): Long = vault.guardianRepeatIntervalSeconds.coerceIn(15, 300) * 1000L

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn ?: return
        if (!vault.guardianEnabled) return
        if (!isNotificationAccessGranted(applicationContext)) return
        if (notification.packageName == packageName) return

        val extras = notification.notification.extras
        val title = firstText(extras, Notification.EXTRA_TITLE, Notification.EXTRA_TITLE_BIG)
        val body = firstText(
            extras,
            Notification.EXTRA_BIG_TEXT,
            Notification.EXTRA_TEXT,
            Notification.EXTRA_TEXT_LINES,
            Notification.EXTRA_SUB_TEXT,
            Notification.EXTRA_INFO_TEXT
        )

        if (title.isBlank() && body.isBlank()) return
        val fingerprint = "${notification.key}:${notification.postTime}"
        val now = System.currentTimeMillis()
        seen.entries.removeIf { now - it.value > SEEN_TTL_MS }
        if (seen.putIfAbsent(fingerprint, now) != null) return

        val localAssessment = GuardianTriage.assess(notification.packageName, title, body)
        if (localAssessment.priority == GuardianTriage.Priority.NORMAL) return

        scope.launch {
            val finalAdvice = if (vault.guardianAdvancedAiEnabled) {
                askByokForAdvice(notification.packageName, title, body, localAssessment.advice)
            } else {
                localAssessment.advice
            }
            val assessment = localAssessment.copy(advice = finalAdvice)
            val source = friendlySource(notification.packageName)
            val repeatIndex = if (assessment.shouldRepeatThreeTimes) 1 else null
            val voice = GuardianTriage.voiceLine(source, title, body, assessment, repeatIndex)
            val summary = GuardianTriage.notificationSummary(title, body)
            lastAlertSummary = summary

            if (isInQuietHours()) {
                // Horas de silencio: sin voz, sin vibración. Solo un aviso visual privado y silencioso.
                showSilentGuardianNotification(source, summary, assessment.advice)
                lastAlertSummary = summary
                return@launch
            }

            if (assessment.shouldRepeatThreeTimes) {
                showPersistentUrgentNotification(source, summary, assessment.advice)
                speakThreeTimes(voice)
                forwardUrgentToWindows(voice)
            } else {
                showImportantNotification(source, summary, assessment.advice)
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = Unit

    override fun onDestroy() {
        alertSequence += 1
        mainHandler.removeCallbacksAndMessages(null)
        tts?.stop()
        tts?.shutdown()
        tts = null
        scope.cancel()
        super.onDestroy()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts?.language = Locale("es", "MX")
            tts?.setSpeechRate(0.88f)
            tts?.setPitch(0.92f)
            ttsReady = true
        }
    }

    private fun firstText(extras: Bundle, vararg keys: String): String {
        for (key in keys) {
            when (val value = extras.get(key)) {
                is CharSequence -> {
                    val text = value.toString().trim()
                    if (text.isNotBlank()) return text
                }
                is Array<*> -> {
                    val joined = value.filterIsInstance<CharSequence>().joinToString(" ") { it.toString() }.trim()
                    if (joined.isNotBlank()) return joined
                }
            }
        }
        return ""
    }

    private fun friendlySource(packageName: String): String {
        val pkg = packageName.lowercase()
        return when {
            "whatsapp" in pkg -> "WhatsApp"
            "telegram" in pkg -> "Telegram"
            "messenger" in pkg -> "Messenger"
            "messaging" in pkg || "sms" in pkg -> "Mensajes"
            "dialer" in pkg || "telecom" in pkg || "phone" in pkg -> "Teléfono"
            "gmail" in pkg -> "Gmail"
            else -> packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }

    private suspend fun askByokForAdvice(
        packageName: String,
        title: String,
        body: String,
        fallback: String
    ): String {
        if (!vault.guardianAdvancedAiEnabled) return fallback
        return runCatching {
            val prompt = """
                Analiza esta alerta ENTRANTE del teléfono y responde solo con consejo práctico y breve en español.
                No ejecutes acciones. No pidas permisos. execution_scope debe ser NONE y command_type SPEAK_TEXT.
                App: $packageName
                Título: ${GuardianTriage.redactSecrets(title).take(240)}
                Texto completo autorizado por el usuario: ${GuardianTriage.redactSecrets(body).take(900)}
                Di qué hacer ahora en una frase calmada. Máximo 35 palabras.
            """.trimIndent()
            llmRouter.routePrompt(
                userUtterance = prompt,
                slots = vault.loadProviderSlots(),
                history = emptyList(),
                userFacts = emptyList()
            ).intent.spokenReply.take(280)
        }.getOrDefault(fallback)
    }

    private fun speakThreeTimes(firstLine: String) {
        val sequence = ++alertSequence
        val ack = alertAckVersion
        val intervalMs = repeatIntervalMs()
        val secondDelayMs = intervalMs
        val thirdDelayMs = intervalMs + (intervalMs + 20_000L)
        val repeatOne = firstLine
        val repeatTwo = firstLine.replace("Aviso 1 de tres.", "Aviso 2 de tres.")
        val repeatThree = firstLine.replace("Aviso 1 de tres.", "Aviso 3 de tres.")
        speak(repeatOne)
        mainHandler.postDelayed({ if (sequence == alertSequence && ack == alertAckVersion && vault.guardianEnabled) speak(repeatTwo) }, secondDelayMs)
        mainHandler.postDelayed({ if (sequence == alertSequence && ack == alertAckVersion && vault.guardianEnabled) speak(repeatThree) }, thirdDelayMs)
    }

    private fun speak(text: String) {
        if (!ttsReady) return
        val utteranceId = "guardian-${System.currentTimeMillis()}"
        runCatching { tts?.speak(text, TextToSpeech.QUEUE_ADD, null, utteranceId) }
    }

    private fun showPersistentUrgentNotification(source: String, summary: String, advice: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            4101,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val ackIntent = Intent(this, JarvisGuardianAckReceiver::class.java).setAction(ACTION_ACK_ALERT)
        val ackPending = PendingIntent.getBroadcast(
            this,
            4102,
            ackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("JARVIS · Urgente en $source")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$summary\n\n$advice"))
            .setContentIntent(openPending)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .addAction(0, "Ya lo vi", ackPending)
            .build()

        runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification) }
    }

    private fun showSilentGuardianNotification(source: String, summary: String, advice: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            this,
            4301,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, SILENT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("JARVIS · Silencioso ($source)")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$summary\n\n$advice\n\nHoras de silencio: sin voz ni vibración."))
            .setContentIntent(pending)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setSilent(true)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID + 2, notification) }
    }

    private fun showImportantNotification(source: String, summary: String, advice: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            this,
            4201,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("JARVIS · Importante en $source")
            .setContentText(advice)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$summary\n\n$advice"))
            .setContentIntent(pending)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(NOTIFICATION_ID + 1, notification) }
    }

    private fun acknowledgeAlerts() {
        acknowledgeAllAlerts(this)
        alertSequence += 1
        mainHandler.removeCallbacksAndMessages(null)
        tts?.stop()
    }

    private fun forwardUrgentToWindows(voiceLine: String) {
        scope.launch {
            val payload = buildJsonObject {
                put("text", voiceLine.take(900))
                put("repeats", 3)
                put("interval_seconds", 45)
                put("source", "guardian")
                put("delivery", "windows_native")
            }

            // LAN first: private local Wi-Fi and immediate native Windows speech.
            if (lanBridge.isPaired() && lanBridge.sendCommandToPc("SPEAK_TEXT", payload).isSuccess) {
                return@launch
            }

            // Realtime fallback: React receives the command and intentionally remains silent;
            // the Windows sidecar speaks through PowerShell so it works from tray/background too.
            if (supabaseRepo.isAuthenticated()) {
                supabaseRepo.dispatchCommandToWindows(
                    commandType = "SPEAK_TEXT",
                    payload = payload,
                    providerName = "JARVIS Guardian",
                    latencyMs = 0
                )
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "JARVIS Vigía de alertas",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Avisos tranquilos pero persistentes cuando un mensaje o llamada es urgente."
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 160, 180, 160)
        }
        manager.createNotificationChannel(channel)

        val silent = NotificationChannel(
            SILENT_CHANNEL_ID,
            "JARVIS Vigía silencioso",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Avisos de Vigía durante horas de silencio: sin sonido ni vibración."
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(silent)
    }
}
