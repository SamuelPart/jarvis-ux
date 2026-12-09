package com.jarvis.assistant.platform

import java.text.Normalizer

/**
 * GuardianTriage — deterministic local urgency assessment for notifications and calls.
 * It never stores message bodies. Optional BYOK analysis is handled by the caller and is opt-in.
 */
object GuardianTriage {
    enum class Priority { NORMAL, IMPORTANT, URGENT }

    data class Assessment(
        val priority: Priority,
        val kind: String,
        val score: Int,
        val isCall: Boolean,
        val reason: String,
        val advice: String
    ) {
        val shouldAnnounceCalmly: Boolean get() = priority != Priority.NORMAL
        val shouldRepeatThreeTimes: Boolean get() = priority == Priority.URGENT
    }

    private val urgentPatterns = listOf(
        "urgente", "urgencia", "emergencia", "critico", "critica", "ahora mismo",
        "ven ya", "ven ahora", "ayudame", "necesito ayuda", "no puedo respirar",
        "ambulancia", "hospital", "infarto", "accidente", "911", "emergencia medica",
        "ultima vez", "responde ya", "contesta ya", "contesta ahora", "importante urgente",
        "asap", "emergency", "critical", "need help", "call me now", "answer now"
    )

    private val importantPatterns = listOf(
        "importante", "prioridad", "urgente?", "hoy", "hoy mismo", "para ya", "en breve",
        "cliente", "entrega", "fecha limite", "deadline", "junta", "reunion", "llamada",
        "meeting", "now", "today", "deadline", "asap"
    )

    private val financialPatterns = listOf(
        "otp", "codigo", "código", "verification code", "cvv", "pin", "clave", "password",
        "transferencia", "banco", "tarjeta", "cargo", "fraude", "bloqueada", "intento de acceso"
    )

    private val medicalPatterns = listOf(
        "hospital", "ambulancia", "doctor", "medica", "infarto", "accidente", "911",
        "no puedo respirar", "overdose", "sobredosis", "emergencia medica"
    )

    private val workPatterns = listOf(
        "cliente", "entrega", "deadline", "fecha limite", "junta", "reunion", "jefe",
        "oficina", "proyecto", "hoy mismo", "para ya"
    )

    private val callPackageHints = listOf(
        "telecom", "dialer", "incallui", "phone", "com.android.phone", "com.google.android.dialer"
    )

    fun assess(packageName: String, title: String, body: String): Assessment {
        val pkg = normalize(packageName)
        val combined = normalize("$title $body").trim()
        val isCall = callPackageHints.any { pkg.contains(normalize(it)) } ||
            combined.contains("llamada entrante") ||
            combined.contains("incoming call") ||
            combined.contains("te esta llamando")

        var score = 0
        if (isCall) score += 7
        urgentPatterns.forEach { if (combined.contains(normalize(it))) score += 5 }
        importantPatterns.forEach { if (combined.contains(normalize(it))) score += 2 }
        financialPatterns.forEach { if (combined.contains(normalize(it))) score += 3 }
        medicalPatterns.forEach { if (combined.contains(normalize(it))) score += 5 }
        workPatterns.forEach { if (combined.contains(normalize(it))) score += 2 }

        val kind = when {
            isCall -> "llamada"
            medicalPatterns.any { combined.contains(normalize(it)) } -> "salud"
            financialPatterns.any { combined.contains(normalize(it)) } -> "seguridad_financiera"
            workPatterns.any { combined.contains(normalize(it)) } -> "trabajo"
            combined.contains("calendario") || combined.contains("calendar") || combined.contains("evento") -> "calendario"
            combined.contains("delivery") || combined.contains("pedido") || combined.contains("entrega") -> "entrega"
            else -> "mensaje"
        }

        val priority = when {
            score >= 6 -> Priority.URGENT
            score >= 3 -> Priority.IMPORTANT
            else -> Priority.NORMAL
        }

        val reason = when {
            isCall -> "Llamada entrante o notificación de llamada"
            priority == Priority.URGENT -> "Lenguaje de urgencia/emergencia detectado"
            priority == Priority.IMPORTANT -> "Señales de importancia detectadas"
            else -> "Sin urgencia clara"
        }

        return Assessment(
            priority = priority,
            kind = kind,
            score = score,
            isCall = isCall,
            reason = reason,
            advice = adviceFor(kind, priority)
        )
    }

    fun voiceLine(sourceApp: String, title: String, body: String, assessment: Assessment, oneIndexedRepeat: Int? = null): String {
        val redactedTitle = redactSecrets(title).take(90)
        val sender = redactedTitle.ifBlank { "JARVIS" }
        val advice = redactSecrets(assessment.advice)
        val repeat = oneIndexedRepeat?.let { " Aviso $it de tres." }.orEmpty()
        return "Alerta urgente de ${sourceApp.ifBlank { "tu dispositivo" }}. $sender. $advice.$repeat Mantén la calma."
    }

    fun notificationSummary(title: String, body: String): String {
        val safeTitle = redactSecrets(title).take(80)
        val safeBody = redactSecrets(body).take(180)
        return listOf(safeTitle, safeBody).filter { it.isNotBlank() }.joinToString(" — ")
    }

    private fun adviceFor(kind: String, priority: Priority): String {
        if (priority == Priority.NORMAL) return "Sin acción urgente."
        return when (kind) {
            "llamada" -> "Contesta ahora si puedes; si no puedes, devuelve la llamada en cuanto termines."
            "salud" -> "Llama ahora a emergencias o a un profesional. No conduzcas mientras escribes."
            "seguridad_financiera" -> "No compartas códigos, PIN ni claves. Verifica por el canal oficial de tu banco."
            "trabajo" -> "Responde con una confirmación breve y propón el siguiente paso o hora concreta."
            "calendario" -> "Revisa la hora y prepara lo necesario; confirma o avisa si vas tarde."
            "entrega" -> "Revisa dirección y horario; confirma solo por el canal oficial."
            else -> "Atiéndela primero. Si no puedes responder, avisa cuándo lo harás."
        }
    }

    fun redactSecrets(raw: String): String {
        return raw
            .replace(Regex("\\b\\d{4,8}\\b"), "código oculto")
            .replace(Regex("(?i)(otp|pin|cvv|código)\\s*[:=-]?\\s*\\d+"), "$1: código oculto")
    }

    private fun normalize(value: String): String {
        val noMarks = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
        return noMarks.replace('_', ' ').trim()
    }
}
