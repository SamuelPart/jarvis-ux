package com.jarvis.assistant.platform

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Button
import android.widget.FrameLayout
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.jarvis.assistant.MainActivity
import com.jarvis.assistant.data.SecureKeyVault
import kotlin.math.hypot
import kotlin.math.sin

/**
 * OrbOverlayService — JARVIS floating orb drawn over other apps (SYSTEM_ALERT_WINDOW).
 *
 * Opt-in only. The orb is small (76dp), draggable, and shows the guardian state with its
 * ring (calm alabaster / quiet dim / urgent red pulse). Tapping the orb toggles a compact
 * panel with "Abrir JARVIS" and, when Vigía has an urgent alert pending, "Ya lo vi".
 * The orb never captures touches outside its bounds and never reads screen content.
 */
class OrbOverlayService : android.app.Service() {

    companion object {
        private const val CHANNEL_ID = "jarvis_orb_overlay"
        private const val NOTIFICATION_ID = 8821

        fun start(context: Context) {
            val intent = Intent(context, OrbOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OrbOverlayService::class.java))
        }
    }

    private lateinit var vault: SecureKeyVault
    private var windowManager: WindowManager? = null
    private var rootView: FrameLayout? = null
    private var orbView: OrbDrawView? = null
    private var panelView: LinearLayout? = null
    private var panelTitle: TextView? = null
    private var panelSubtitle: TextView? = null
    private var ackButton: Button? = null
    private val stateHandler = Handler(Looper.getMainLooper())

    private val stateTicker = object : Runnable {
        override fun run() {
            runCatching { refreshOrbState() }
            stateHandler.postDelayed(this, 1500L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        vault = SecureKeyVault(applicationContext)
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildForegroundNotification())

        if (!vault.orbOverlayEnabled) {
            stopSelf()
            return
        }
        if (!android.provider.Settings.canDrawOverlays(applicationContext)) {
            stopSelf()
            return
        }
        runCatching { addOverlay() }.onFailure { stopSelf() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stateHandler.removeCallbacksAndMessages(null)
        runCatching {
            rootView?.let { windowManager?.removeView(it) }
        }
        rootView = null
        orbView = null
        panelView = null
        windowManager = null
        super.onDestroy()
    }

    private fun addOverlay() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val root = FrameLayout(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val orb = OrbDrawView(this)
        orb.layoutParams = LinearLayout.LayoutParams(dp(76), dp(76))
        container.addView(orb)

        val panel = buildPanel()
        panel.visibility = View.GONE
        container.addView(panel)
        panelView = panel

        root.addView(container)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(18)
            y = dp(180)
        }

        orb.setOnTouchListener(DragOrTapListener(wm, root, params) { togglePanel() })
        wm.addView(root, params)

        rootView = root
        orbView = orb
        refreshOrbState()
        stateHandler.postDelayed(stateTicker, 1500L)
    }

    private fun buildPanel(): LinearLayout {
        val panelBg = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(Color.parseColor("#F014161A"))
            setStroke(dp(1), Color.parseColor("#332A2B31"))
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = panelBg
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val title = TextView(this).apply {
            text = "JARVIS"
            setTextColor(Color.parseColor("#F5F5F7"))
            textSize = 11f
            isAllCaps = true
            letterSpacing = 0.12f
        }
        val subtitle = TextView(this).apply {
            text = "Mantén la calma."
            setTextColor(Color.parseColor("#8E929B"))
            textSize = 9f
            setPadding(0, dp(2), 0, dp(8))
        }
        val openButton = Button(this).apply {
            text = "ABRIR JARVIS"
            textSize = 10f
            isAllCaps = true
            setTextColor(Color.parseColor("#0B0C0E"))
            val bg = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(Color.parseColor("#E06D3B"))
            }
            background = bg
            setPadding(dp(18), dp(6), dp(18), dp(6))
            setOnClickListener { openMainActivity() }
        }
        val ack = Button(this).apply {
            text = "YA LO VI"
            textSize = 10f
            isAllCaps = true
            setTextColor(Color.parseColor("#E5C36B"))
            val bg = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(Color.parseColor("#1F1A12"))
                setStroke(dp(1), Color.parseColor("#4D3F1E"))
            }
            background = bg
            setPadding(dp(18), dp(6), dp(18), dp(6))
            visibility = View.GONE
            setOnClickListener { acknowledgeUrgent() }
        }
        panel.addView(title)
        panel.addView(subtitle)
        panel.addView(openButton)
        panel.addView(ack)
        panelTitle = title
        panelSubtitle = subtitle
        ackButton = ack
        return panel
    }

    private fun togglePanel() {
        val panel = panelView ?: return
        panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        refreshOrbState()
    }

    private fun refreshOrbState() {
        if (!vault.orbOverlayEnabled) {
            stopSelf()
            return
        }
        val visual = OrbState.visual(vault)
        orbView?.visual = visual
        panelTitle?.text = when (visual) {
            OrbState.Visual.URGENT -> "JARVIS · URGENTE"
            OrbState.Visual.QUIET -> "JARVIS · SILENCIO"
            OrbState.Visual.CALM -> "JARVIS"
        }
        panelSubtitle?.text = when (visual) {
            OrbState.Visual.URGENT -> "Aviso importante. Tócalo antes de seguir."
            OrbState.Visual.QUIET -> "Horas de silencio 23–07: sin voz ni vibración."
            OrbState.Visual.CALM -> if (vault.guardianEnabled) "Vigía activo. Todo en orden." else "Vigía en espera. Actívalo en la app."
        }
        ackButton?.visibility = if (visual == OrbState.Visual.URGENT) View.VISIBLE else View.GONE
    }

    private fun openMainActivity() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        startActivity(intent)
    }

    private fun acknowledgeUrgent() {
        JarvisNotificationGuardianService.acknowledgeAllAlerts(this)
        vault.orbAlertActive = false
        OrbWidgetProvider.updateAll(applicationContext)
        panelView?.visibility = View.GONE
        refreshOrbState()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun buildForegroundNotification(): Notification {
        val pending = PendingIntent.getActivity(
            this,
            8801,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("JARVIS · Orbe flotante")
            .setContentText("Toca el orbe para hablar con JARVIS. Mantén pulsado para arrastrarlo.")
            .setContentIntent(pending)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setSilent(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "JARVIS Orbe flotante",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Indicador discreto del orbe flotante de JARVIS."
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    /** Custom drawn orb: obsidian sphere + state ring. URGENT adds a slow red pulse. */
    private inner class OrbDrawView(context: Context) : View(context) {
        var visual: OrbState.Visual = OrbState.Visual.CALM
            set(value) { field = value; invalidate() }

        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        private var phase = 0f
        private val ticker = object : Runnable {
            override fun run() {
                phase += 0.045f
                if (visual == OrbState.Visual.URGENT) invalidate()
                postDelayed(this, 33L)
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            handler.post(ticker)
        }

        override fun onDetachedFromWindow() {
            handler.removeCallbacksAndMessages(null)
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val orbRadius = (w.coerceAtMost(h) / 2f) - 10f

            val ringColor = when (visual) {
                OrbState.Visual.URGENT -> Color.parseColor("#E5484D")
                OrbState.Visual.QUIET -> Color.parseColor("#3A3D44")
                OrbState.Visual.CALM -> Color.parseColor("#3F434B")
            }

            // Glow
            glowPaint.shader = android.graphics.RadialGradient(
                cx, cy, orbRadius * 1.6f,
                intArrayOf(
                    withAlpha(ringColor, if (visual == OrbState.Visual.URGENT) 92 else 38),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0.25f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, orbRadius * 1.6f, glowPaint)

            // Obsidian core with specular offset
            val core = android.graphics.RadialGradient(
                cx - orbRadius * 0.28f, cy - orbRadius * 0.3f, orbRadius,
                intArrayOf(
                    Color.parseColor("#4A4E57"),
                    Color.parseColor("#26292F"),
                    Color.parseColor("#14161A"),
                    Color.parseColor("#08090B")
                ),
                floatArrayOf(0f, 0.38f, 0.78f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
            corePaint.shader = core
            canvas.drawCircle(cx, cy, orbRadius, corePaint)

            // Hairline ring
            ringPaint.strokeWidth = dp(1.6f)
            ringPaint.color = ringColor
            canvas.drawCircle(cx, cy, orbRadius + dp(1f), ringPaint)

            // URGENT pulse: expanding dim ring
            if (visual == OrbState.Visual.URGENT) {
                val t = ((sin(phase.toDouble()) + 1.0) / 2.0).toFloat()
                pulsePaint.strokeWidth = dp(1.2f)
                pulsePaint.color = withAlpha(Color.parseColor("#E5484D"), (140 * (1f - t)).toInt())
                canvas.drawCircle(cx, cy, orbRadius + dp(4f) + t * dp(9f), pulsePaint)
            }

            // Specular highlight
            val spec = android.graphics.RadialGradient(
                cx - orbRadius * 0.34f, cy - orbRadius * 0.38f, orbRadius * 0.42f,
                intArrayOf(Color.parseColor("#55FFFFFF"), Color.TRANSPARENT),
                null,
                android.graphics.Shader.TileMode.CLAMP
            )
            corePaint.shader = spec
            canvas.drawCircle(cx - orbRadius * 0.3f, cy - orbRadius * 0.34f, orbRadius * 0.45f, corePaint)
            corePaint.shader = null
        }

        private fun withAlpha(color: Int, alpha: Int): Int =
            (color and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)

        private fun dp(value: Float): Float = value * resources.displayMetrics.density
    }

    /** Distinguishes tap (toggle panel) from drag (move overlay). */
    private inner class DragOrTapListener(
        private val wm: WindowManager,
        private val root: FrameLayout,
        private val params: WindowManager.LayoutParams,
        private val onTap: () -> Unit
    ) : View.OnTouchListener {
        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > 10.0 * resources.displayMetrics.density) {
                        dragging = true
                    }
                    if (dragging) {
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        runCatching { wm.updateViewLayout(root, params) }
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) onTap()
                    view.performClick()
                    return true
                }
            }
            return false
        }
    }
}
