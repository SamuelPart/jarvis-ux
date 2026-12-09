package com.jarvis.assistant.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.AlarmClock
import android.provider.Settings
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * AndroidActionExecutor — Executes Play-Store-compliant local intents (apps, alarms, dialer, maps, SMS)
 * plus precision mechanical-wheel haptic feedback ticks.
 */
class AndroidActionExecutor(private val context: Context) {

    private val commonPackageAliases = mapOf(
        "spotify" to "com.spotify.music",
        "youtube" to "com.google.android.youtube",
        "whatsapp" to "com.whatsapp",
        "chrome" to "com.android.chrome",
        "gmail" to "com.google.android.gm",
        "maps" to "com.google.android.apps.maps",
        "tiktok" to "com.zhiliaoapp.musically",
        "instagram" to "com.instagram.android",
        "facebook" to "com.facebook.katana",
        "camara" to "com.android.camera",
        "ajustes" to "com.android.settings"
    )

    fun isHandsControlEnabled(): Boolean {
        if (JarvisHandsAccessibilityService.instance != null) return true
        val expected = "${context.packageName}/${JarvisHandsAccessibilityService::class.java.name}"
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        return enabledServices.contains(expected, ignoreCase = true)
    }

    fun openHandsAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun performPrecisionHapticTick(strong: Boolean = false) {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

        if (vibrator?.hasVibrator() != true) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val effectId = if (strong) {
                VibrationEffect.EFFECT_CLICK
            } else {
                VibrationEffect.EFFECT_TICK
            }
            vibrator.vibrate(VibrationEffect.createPredefined(effectId))
        } else {
            vibrator.vibrate(VibrationEffect.createOneShot(14L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    fun executeLocalAction(commandType: String, payload: JsonObject): String {
        return try {
            when (commandType) {
                "OPEN_URL" -> {
                    val url = payload["url"]?.jsonPrimitive?.contentOrNull ?: "https://www.google.com"
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    "Abriendo enlace en tu Android."
                }

                "OPEN_APP" -> {
                    val appName = payload["app_name"]?.jsonPrimitive?.contentOrNull?.lowercase().orEmpty()
                    val pkg = commonPackageAliases[appName]
                    val launchIntent = pkg?.let { context.packageManager.getLaunchIntentForPackage(it) }
                    if (launchIntent != null) {
                        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launchIntent)
                        "Abriendo ${appName.replaceFirstChar { it.uppercase() }}."
                    } else {
                        "Aplicación $appName no encontrada localmente."
                    }
                }

                "SET_ALARM" -> {
                    val hour = payload["hour"]?.jsonPrimitive?.intOrNull ?: 7
                    val minute = payload["minute"]?.jsonPrimitive?.intOrNull ?: 30
                    val label = payload["label"]?.jsonPrimitive?.contentOrNull ?: "JARVIS"
                    val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                        putExtra(AlarmClock.EXTRA_HOUR, hour)
                        putExtra(AlarmClock.EXTRA_MINUTES, minute)
                        putExtra(AlarmClock.EXTRA_MESSAGE, label)
                        putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    "Alarma programada a las %02d:%02d.".format(hour, minute)
                }

                "MAKE_CALL" -> {
                    val phone = payload["phone"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    // Uses ACTION_DIAL so the user retains tactile confirmation (Play Store policy friendly)
                    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    "Preparando llamada en el marcador."
                }

                "OPEN_MAPS" -> {
                    val query = payload["query"]?.jsonPrimitive?.contentOrNull ?: "Cafeterías"
                    val uri = Uri.parse("geo:0,0?q=${Uri.encode(query)}")
                    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    "Buscando $query en Mapas."
                }

                "SEND_MESSAGE" -> {
                    val phone = payload["phone"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val body = payload["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone")).apply {
                        putExtra("sms_body", body)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    "Mensaje listo para enviar."
                }

                "SCREEN_TAP" -> {
                    val hands = JarvisHandsAccessibilityService.instance
                    if (hands == null) {
                        openHandsAccessibilitySettings()
                        "Activa 'JARVIS Control en Pantalla' en Accesibilidad una sola vez para que pueda tocar tu pantalla."
                    } else {
                        val targetText = payload["target_text"]?.jsonPrimitive?.contentOrNull
                            ?: payload["text"]?.jsonPrimitive?.contentOrNull
                        val x = payload["x"]?.jsonPrimitive?.floatOrNull
                        val y = payload["y"]?.jsonPrimitive?.floatOrNull

                        if (!targetText.isNullOrBlank()) {
                            hands.clickElementByText(targetText)
                        } else if (x != null && y != null) {
                            hands.tapAtCoordinates(x, y)
                        } else {
                            // Default center tap (e.g. pause/play TikTok/Reels/YouTube)
                            hands.tapAtCoordinates(0.5f, 0.5f)
                        }
                    }
                }

                "SCREEN_SWIPE" -> {
                    val hands = JarvisHandsAccessibilityService.instance
                    if (hands == null) {
                        openHandsAccessibilitySettings()
                        "Activa 'JARVIS Control en Pantalla' en Accesibilidad para poder deslizar por ti."
                    } else {
                        val dir = payload["direction"]?.jsonPrimitive?.contentOrNull ?: "down"
                        hands.performSwipeDirection(dir)
                    }
                }

                "TYPE_TEXT" -> {
                    val hands = JarvisHandsAccessibilityService.instance
                    if (hands == null) {
                        openHandsAccessibilitySettings()
                        "Activa 'JARVIS Control en Pantalla' en Accesibilidad para escribir en pantalla."
                    } else {
                        val text = payload["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val submit = payload["submit"]?.jsonPrimitive?.booleanOrNull ?: false
                        hands.typeTextIntoScreen(text, submit)
                    }
                }

                "SYSTEM_NAV" -> {
                    val hands = JarvisHandsAccessibilityService.instance
                    if (hands == null) {
                        openHandsAccessibilitySettings()
                        "Activa 'JARVIS Control en Pantalla' en Accesibilidad para controlar botones del sistema."
                    } else {
                        val action = payload["action"]?.jsonPrimitive?.contentOrNull ?: "back"
                        hands.performSystemNavigation(action)
                    }
                }

                "READ_SCREEN" -> {
                    val hands = JarvisHandsAccessibilityService.instance
                    if (hands == null) {
                        openHandsAccessibilitySettings()
                        "Activa 'JARVIS Control en Pantalla' para que pueda ver lo que hay en pantalla."
                    } else {
                        hands.readVisibleScreenSummary()
                    }
                }

                else -> "Orden local procesada."
            }
        } catch (e: Exception) {
            "No se pudo completar la acción local: ${e.localizedMessage ?: "Error"}"
        }
    }
}
