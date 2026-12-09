package com.jarvis.assistant.platform

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.jarvis.assistant.data.SecureKeyVault

/**
 * JarvisBootReceiver — Resumes the enabled background Jarvis listener
 * when the phone restarts if the user had enabled Always-On Wake Mode.
 */
class JarvisBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val vault = SecureKeyVault(context)
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (vault.alwaysListeningWakeWord && hasMic) {
            JarvisWakeWordService.start(context)
        }
        if (vault.orbOverlayEnabled && android.provider.Settings.canDrawOverlays(context)) {
            OrbOverlayService.start(context)
            OrbWidgetProvider.updateAll(context)
        }
    }
}
