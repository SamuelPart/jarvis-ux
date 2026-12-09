package com.jarvis.assistant.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jarvis.assistant.data.SecureKeyVault

class JarvisGuardianAckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == JarvisNotificationGuardianService.ACTION_ACK_ALERT) {
            JarvisNotificationGuardianService.acknowledgeAllAlerts(context)
            runCatching {
                SecureKeyVault(context).orbAlertActive = false
                OrbWidgetProvider.updateAll(context)
            }
        }
    }
}
