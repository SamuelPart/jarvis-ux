package com.jarvis.assistant.platform

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.jarvis.assistant.MainActivity
import com.jarvis.assistant.R
import com.jarvis.assistant.data.SecureKeyVault

/**
 * OrbWidgetProvider — 1×1 home-screen widget for JARVIS Vigía.
 * Shows only the calm/urgent/quiet state (never message content). Tap opens the app.
 */
class OrbWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAll(context)
    }

    override fun onEnabled(context: Context) {
        updateAll(context)
    }

    companion object {
        fun updateAll(context: Context) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context)
                val component = ComponentName(context, OrbWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isEmpty()) return

                val vault = SecureKeyVault(context)
                val visual = OrbState.visual(vault)
                val iconRes = when (visual) {
                    OrbState.Visual.URGENT -> R.drawable.orb_urgent
                    OrbState.Visual.QUIET -> R.drawable.orb_quiet
                    OrbState.Visual.CALM -> R.drawable.orb_calm
                }
                val stateText = when (visual) {
                    OrbState.Visual.URGENT -> "¡URGENTE!"
                    OrbState.Visual.QUIET -> "SILENCIO"
                    OrbState.Visual.CALM -> "EN REPOSO"
                }
                val tapIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                for (id in ids) {
                    val views = RemoteViews(context.packageName, R.layout.orb_widget)
                    views.setImageViewResource(R.id.orb_widget_icon, iconRes)
                    views.setTextViewText(R.id.orb_widget_state, stateText)
                    val pending = PendingIntent.getActivity(
                        context,
                        8871,
                        tapIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.orb_widget_root, pending)
                    manager.updateAppWidget(id, views)
                }
            }
        }
    }
}
