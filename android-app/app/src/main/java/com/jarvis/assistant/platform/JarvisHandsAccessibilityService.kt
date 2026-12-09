package com.jarvis.assistant.platform

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * JarvisHandsAccessibilityService — Gives JARVIS real hands on Android:
 * - Reads on-screen text/buttons across any app (`rootInActiveWindow`)
 * - Clicks buttons by visible text or contentDescription, or injects real screen tap gestures
 * - Performs physical swipe gestures (scroll down/up/left/right)
 * - Types text into focused fields
 * - Presses Back, Home, Recents, Notifications, Quick Settings, or Takes Screenshots
 */
class JarvisHandsAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: JarvisHandsAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Passive listener — JARVIS only acts when explicitly commanded by the user.
    }

    override fun onInterrupt() {
        // Required override
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
            _isConnected.value = false
        }
        super.onDestroy()
    }

    /**
     * Finds an element on screen matching `targetText` (text or contentDescription, case-insensitive)
     * and clicks it (either via AccessibilityNodeInfo.ACTION_CLICK or physical coordinate tap).
     */
    fun clickElementByText(targetText: String): String {
        val query = targetText.trim()
        if (query.isEmpty()) return "Indica qué botón o texto quieres que toque."

        val root = rootInActiveWindow
            ?: return "No pude leer la pantalla actual."

        val matched = findBestMatchingNode(root, query.lowercase())
            ?: return "No encontré “$query” en la pantalla actual."

        val bounds = Rect()
        matched.getBoundsInScreen(bounds)

        // Walk up to find a clickable parent if the text node itself isn't clickable
        var clickableNode: AccessibilityNodeInfo? = matched
        var depth = 0
        while (clickableNode != null && !clickableNode.isClickable && depth < 5) {
            clickableNode = clickableNode.parent
            depth++
        }

        if (clickableNode != null && clickableNode.isClickable) {
            val clicked = clickableNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (clicked) return "Toqué “$query” en tu pantalla."
        }

        // Fallback: dispatch physical finger tap right at the center of the node's screen bounds
        if (!bounds.isEmpty) {
            val cx = bounds.exactCenterX()
            val cy = bounds.exactCenterY()
            tapAtCoordinates(cx, cy)
            return "Toqué “$query” en (${cx.toInt()}, ${cy.toInt()})."
        }

        return "Encontré “$query”, pero no se pudo presionar."
    }

    /**
     * Performs a real human-like finger tap at screen coordinates (x, y) in pixels
     * or normalized ratios (0.0..1.0 if both <= 1f).
     */
    fun tapAtCoordinates(xInput: Float, yInput: Float, durationMs: Long = 65L): String {
        val dm = resources.displayMetrics
        val x = if (xInput in 0.01f..1.0f && yInput in 0.01f..1.0f) xInput * dm.widthPixels else xInput
        val y = if (xInput in 0.01f..1.0f && yInput in 0.01f..1.0f) yInput * dm.heightPixels else yInput

        val safeX = x.coerceIn(1f, (dm.widthPixels - 2).toFloat())
        val safeY = y.coerceIn(1f, (dm.heightPixels - 2).toFloat())

        val path = Path().apply { moveTo(safeX, safeY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
        return "Toque realizado en pantalla (${safeX.toInt()}, ${safeY.toInt()})."
    }

    /**
     * Performs explicit touch gestures and page-scroll directions.
     * - `swipe_up` / `hacia arriba`: literal finger gesture from bottom to top (open app drawer, etc.).
     * - `swipe_down` / `hacia abajo`: literal finger gesture from top to bottom.
     * - `scroll_down`: advance page/content down (Android performs the same physical stroke as swipe_up).
     * - `scroll_up`: return content upward (Android performs the same physical stroke as swipe_down).
     */
    fun performSwipeDirection(directionRaw: String): String {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()

        val dir = directionRaw.lowercase().trim().replace('-', '_')
        val (startX, startY, endX, endY, label) = when {
            dir.contains("swipe_up") || dir.contains("gesture_up") || dir.contains("hacia arriba") ->
                SwipeSpec(w * 0.5f, h * 0.78f, w * 0.5f, h * 0.24f, "Deslicé hacia arriba.")
            dir.contains("swipe_down") || dir.contains("gesture_down") || dir.contains("hacia abajo") ->
                SwipeSpec(w * 0.5f, h * 0.24f, w * 0.5f, h * 0.78f, "Deslicé hacia abajo.")
            dir.contains("scroll_down") || dir == "down" || dir.contains("abajo") || dir.contains("baja") || dir.contains("siguiente") ->
                SwipeSpec(w * 0.5f, h * 0.78f, w * 0.5f, h * 0.24f, "Bajé la página.")
            dir.contains("scroll_up") || dir == "up" || dir.contains("arriba") || dir.contains("sube") ->
                SwipeSpec(w * 0.5f, h * 0.24f, w * 0.5f, h * 0.78f, "Subí la página.")
            dir.contains("left") || dir.contains("izquierda") ->
                SwipeSpec(w * 0.84f, h * 0.5f, w * 0.16f, h * 0.5f, "Deslicé a la izquierda.")
            dir.contains("right") || dir.contains("derecha") ->
                SwipeSpec(w * 0.16f, h * 0.5f, w * 0.84f, h * 0.5f, "Deslicé a la derecha.")
            else ->
                SwipeSpec(w * 0.5f, h * 0.78f, w * 0.5f, h * 0.24f, "Deslicé la pantalla.")
        }

        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 420L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val accepted = dispatchGesture(gesture, null, null)
        return if (accepted) label else "El sistema no aceptó el gesto. Revisa que JARVIS Control en Pantalla siga activado en Accesibilidad."
    }

    /**
     * Types text into the currently focused EditText (or first editable field on screen),
     * optionally pressing Send/Enter afterwards.
     */
    fun typeTextIntoScreen(textToType: String, autoSubmit: Boolean = false): String {
        if (textToType.isEmpty()) return "No se indicó texto para escribir."
        val root = rootInActiveWindow ?: return "No hay campo activo en pantalla."

        val targetInput = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findFirstEditableNode(root)
            ?: return "No encontré una caja de texto abierta en pantalla."

        targetInput.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToType)
        }
        val ok = targetInput.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        if (autoSubmit) {
            // Try clicking Send / Enviar / Buscar button if visible
            listOf("enviar", "send", "buscar", "search", "publicar").forEach { word ->
                val btn = findBestMatchingNode(root, word)
                if (btn != null) {
                    btn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    return "Escribí “$textToType” y presioné enviar."
                }
            }
        }

        return if (ok) "Escribí “$textToType” en tu pantalla." else "No pude escribir en ese campo."
    }

    /**
     * Global Android system navigation ("back", "home", "recents", "notifications", "screenshot").
     */
    fun performSystemNavigation(navAction: String): String {
        return when (navAction.lowercase().trim()) {
            "back", "atras", "atrás", "volver" -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                "Regresé atrás."
            }
            "home", "inicio", "escritorio" -> {
                performGlobalAction(GLOBAL_ACTION_HOME)
                "Fui a la pantalla de inicio."
            }
            "recents", "recientes", "apps" -> {
                performGlobalAction(GLOBAL_ACTION_RECENTS)
                "Abrí aplicaciones recientes."
            }
            "notifications", "notificaciones" -> {
                performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
                "Abrí tus notificaciones."
            }
            "quick_settings", "ajustes_rapidos" -> {
                performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
                "Abrí el panel de control."
            }
            "screenshot", "captura" -> {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
                    "Captura de pantalla tomada."
                } else {
                    "Tu versión de Android requiere Android 9+ para capturas directas."
                }
            }
            "close", "cerrar" -> {
                // Android has no direct "close window" global action; Back dismisses the foreground screen/app
                performGlobalAction(GLOBAL_ACTION_BACK)
                "Cerré la pantalla/app actual."
            }
            "lock", "bloquear" -> {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                    "Pantalla bloqueada."
                } else {
                    "Bloqueo directo requiere Android 9+."
                }
            }
            else -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                "Acción ejecutada."
            }
        }
    }

    /**
     * Reads visible labels on screen so JARVIS can summarize what's currently displayed.
     */
    fun readVisibleScreenSummary(): String {
        val root = rootInActiveWindow ?: return "Pantalla sin elementos legibles."
        val items = mutableListOf<String>()
        collectVisibleTexts(root, items)
        return if (items.isEmpty()) {
            "No hay texto visible en esta pantalla."
        } else {
            "En pantalla veo: " + items.distinct().take(12).joinToString(", ")
        }
    }

    private fun findBestMatchingNode(node: AccessibilityNodeInfo, queryLower: String): AccessibilityNodeInfo? {
        val text = node.text?.toString()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()

        // Exact match priority first
        if (text == queryLower || desc == queryLower) {
            return node
        }

        // Recursive search for exact match in children
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val exact = findExactNode(child, queryLower)
            if (exact != null) return exact
        }

        // Contains match fallback
        if ((text.isNotEmpty() && text.contains(queryLower)) || (desc.isNotEmpty() && desc.contains(queryLower))) {
            return node
        }

        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val partial = findBestMatchingNode(child, queryLower)
            if (partial != null) return partial
        }
        return null
    }

    private fun findExactNode(node: AccessibilityNodeInfo, queryLower: String): AccessibilityNodeInfo? {
        val text = node.text?.toString()?.trim()?.lowercase().orEmpty()
        val desc = node.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
        if (text == queryLower || desc == queryLower) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findExactNode(child, queryLower)
            if (found != null) return found
        }
        return null
    }

    private fun findFirstEditableNode(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findFirstEditableNode(child)
            if (found != null) return found
        }
        return null
    }

    private fun collectVisibleTexts(node: AccessibilityNodeInfo, acc: MutableList<String>) {
        if (acc.size >= 18) return
        node.text?.toString()?.trim()?.takeIf { it.length in 2..60 }?.let { acc.add(it) }
        node.contentDescription?.toString()?.trim()?.takeIf { it.length in 2..50 }?.let { acc.add(it) }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            collectVisibleTexts(child, acc)
        }
    }

    private data class SwipeSpec(
        val sx: Float,
        val sy: Float,
        val ex: Float,
        val ey: Float,
        val label: String
    )
}
