package com.jarvis.assistant.platform

import com.jarvis.assistant.data.SecureKeyVault
import java.util.Calendar

/**
 * OrbState — single source of truth for the floating orb's visual state on Android.
 * URGENT wins: even in quiet hours the orb shows a silent red ring (on-screen, no sound).
 * QUIET: dim ring while guardian is inside its quiet window.
 * CALM: resting alabaster ring.
 */
object OrbState {
    enum class Visual { CALM, QUIET, URGENT }

    fun inQuietHours(vault: SecureKeyVault): Boolean {
        if (!vault.guardianQuietHoursEnabled) return false
        val now = Calendar.getInstance()
        val nowMinutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val start = vault.guardianQuietStartMinutes
        val end = vault.guardianQuietEndMinutes
        return if (start <= end) nowMinutes in start until end else (nowMinutes >= start || nowMinutes < end)
    }

    fun visual(vault: SecureKeyVault): Visual {
        if (vault.guardianEnabled && vault.orbAlertActive) return Visual.URGENT
        if (vault.guardianEnabled && inQuietHours(vault)) return Visual.QUIET
        return Visual.CALM
    }
}
