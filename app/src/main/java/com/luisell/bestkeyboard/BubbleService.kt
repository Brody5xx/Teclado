package com.luisell.bestkeyboard

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 🫧 La burbuja IA: un circulito que flota encima de cualquier app.
 * Lo tocas y se abre un panel con Chat, Traducir, Reescribir y Vocabulario.
 * Toma lo que escribiste en el cuadro donde estabas (o lo copiado, o tu última captura)
 * y puede poner la respuesta ahí mismo. Lo arrastras abajo, a la X, para quitarlo.
 */
class BubbleService : Service() {

    companion object {
        const val PREF_ON = "bubble_on"
        private const val PREF_X = "bubble_x"
        private const val PREF_Y = "bubble_y"
        private const val PREF_TAB = "bubble_tab"
        private const val PREF_TO = "bubble_to"
        private const val CHANNEL = "bubble"
        private const val NOTIF_ID = 7310
        const val ACTION_STOP = "com.luisell.bestkeyboard.BUBBLE_STOP"
        @Volatile var running = false
            private set
        @Volatile private var me: BubbleService? = null
        const val PREF_HIDE = "bubble_hide_apps"

        /** Las apps donde se esconde la burbuja. */
        fun hiddenApps(ctx: Context): Set<String> = Prefs.get(ctx).getStringSet(PREF_HIDE, emptySet()) ?: emptySet()
        fun setHiddenApps(ctx: Context, s: Set<String>) { Prefs.get(ctx).edit().putStringSet(PREF_HIDE, HashSet(s)).apply() }

        /** Estás en otra app (lo avisa Accesibilidad, o el teclado cuando escribes). */
        fun onApp(ctx: Context, pkg: String) {
            val s = me ?: return
            Handler(Looper.getMainLooper()).post { try { s.appChanged(pkg) } catch (_: Throwable) { } }
        }

        fun canDraw(ctx: Context) = Settings.canDrawOverlays(ctx)

        /** Prende la burbuja (si hay permiso de mostrarse encima de otras apps). */
        fun start(ctx: Context): Boolean {
            if (!canDraw(ctx)) return false
            Prefs.get(ctx).edit().putBoolean(PREF_ON, true).apply()
            return try { ctx.startForegroundService(Intent(ctx, BubbleService::class.java)); true } catch (_: Exception) { false }
        }

        fun stop(ctx: Context) {
            Prefs.get(ctx).edit().putBoolean(PREF_ON, false).apply()
            ctx.stopService(Intent(ctx, BubbleService::class.java))
        }

        /** Al prender el teléfono o actualizar la app: si la tenías prendida, vuelve. */
        fun restore(ctx: Context) {
            if (Prefs.get(ctx).getBoolean(PREF_ON, false) && canDraw(ctx) && !running) start(ctx)
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var bubble: BubbleView? = null
    private lateinit var bubbleLp: WindowManager.LayoutParams
    private var target: CloseTarget? = null
    private var panel: View? = null
    private var dp = 1f

    // 📱 Lo que había en la pantalla cuando tocaste la burbuja (con Accesibilidad)
    private var screenText: String? = null
    // 🙈 Escondida porque estás en una app de tu lista
    private var hiddenFor: String? = null

    // Lo que había en el cuadro donde estabas (para ponerle la respuesta)
    private var fieldText: String? = null
    private var fieldIsSelection = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        L.useScreen(this)
        dp = resources.displayMetrics.density
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        running = true
        me = this
        goForeground()
        if (!canDraw(this)) { stopSelf(); return }
        showBubble()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stop(this); return START_NOT_STICKY }
        if (bubble == null && canDraw(this)) showBubble()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        if (me === this) me = null
        main.removeCallbacksAndMessages(null)
        closePanel(animate = false)
        removeTarget()
        bubble?.let { try { wm.removeView(it) } catch (_: Exception) { } }
        bubble = null
        super.onDestroy()
    }

    private fun d(v: Float) = (v * dp).toInt()

    // ---------------------------------------------------------------- La notificación (Android la pide para que la burbuja no se cierre)

    private fun goForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, L.t("Burbuja IA", "AI bubble"), NotificationManager.IMPORTANCE_MIN)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val stopPi = PendingIntent.getService(this, 7311, Intent(this, BubbleService::class.java).setAction(ACTION_STOP), flags)
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setContentTitle(L.t("Burbuja IA prendida", "AI bubble is on"))
            .setContentText(L.t("Tócala para chatear, traducir o reescribir en cualquier app.", "Tap it to chat, translate or rewrite in any app."))
            .setOngoing(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(null, L.t("Quitar burbuja", "Remove bubble"), stopPi).build())
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(NOTIF_ID, n)
        } catch (_: Exception) { }
    }

    // ---------------------------------------------------------------- La burbuja

    private fun overlayType() = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    private fun showBubble() {
        val p = Prefs.get(this)
        val size = d(68f)
        val sw = resources.displayMetrics.widthPixels
        val sh = resources.displayMetrics.heightPixels
        bubbleLp = WindowManager.LayoutParams(size, size, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = p.getInt(PREF_X, sw - size + d(6f)).coerceIn(-d(6f), sw - size + d(6f))
            y = p.getInt(PREF_Y, (sh * 0.35f).toInt()).coerceIn(d(40f), sh - size - d(80f))
        }
        val b = BubbleView(this)
        bubble = b
        b.setOnTouchListener(BubbleTouch())
        try { wm.addView(b, bubbleLp) } catch (_: Exception) { stopSelf(); return }
        // Entrada: crece con un rebote
        b.scaleX = 0f; b.scaleY = 0f
        b.animate().scaleX(1f).scaleY(1f).setDuration(420).setInterpolator(OvershootInterpolator(2.2f)).start()
        b.wake()
    }

    private inner class BubbleTouch : View.OnTouchListener {
        private var downX = 0f; private var downY = 0f
        private var startX = 0; private var startY = 0
        private var dragging = false
        private val slop = ViewConfiguration.get(this@BubbleService).scaledTouchSlop
        private var overTarget = false

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val b = bubble ?: return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = bubbleLp.x; startY = bubbleLp.y
                    dragging = false; overTarget = false
                    b.wake()
                    b.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!dragging && hypot(dx, dy) > slop) {
                        dragging = true
                        b.animate().scaleX(1f).scaleY(1f).setDuration(90).start()
                        if (panel != null) closePanel()
                        showTarget()
                    }
                    if (dragging) {
                        val t = target
                        val size = bubbleLp.width
                        var nx = startX + dx.toInt(); var ny = startY + dy.toInt()
                        // 🧲 Cerca de la X: la burbuja se pega a ella
                        val near = t != null && t.isNear(e.rawX, e.rawY)
                        if (near && t != null) { nx = t.centerX() - size / 2; ny = t.centerY() - size / 2 }
                        if (near != overTarget) { overTarget = near; t?.setHot(near); b.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP) }
                        bubbleLp.x = nx; bubbleLp.y = ny
                        try { wm.updateViewLayout(b, bubbleLp) } catch (_: Exception) { }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) {
                        b.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(OvershootInterpolator(3f)).start()
                        if (e.actionMasked == MotionEvent.ACTION_UP) togglePanel()
                    } else if (overTarget) {
                        // Se va con la X
                        target?.swallow()
                        b.animate().scaleX(0f).scaleY(0f).alpha(0f).setDuration(220).withEndAction { stop(this@BubbleService) }.start()
                    } else {
                        hideTarget()
                        snapToEdge()
                    }
                }
            }
            return true
        }
    }

    /** Se va al borde más cercano, con un rebote suave. */
    private fun snapToEdge() {
        val b = bubble ?: return
        val sw = resources.displayMetrics.widthPixels
        val sh = resources.displayMetrics.heightPixels
        val size = bubbleLp.width
        val toX = if (bubbleLp.x + size / 2 < sw / 2) -d(6f) else sw - size + d(6f)
        val toY = bubbleLp.y.coerceIn(d(40f), sh - size - d(80f))
        val fx = bubbleLp.x; val fy = bubbleLp.y
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 380
            interpolator = OvershootInterpolator(1.1f)
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                bubbleLp.x = (fx + (toX - fx) * f).toInt()
                bubbleLp.y = (fy + (toY - fy) * f.coerceAtMost(1f)).toInt()
                try { wm.updateViewLayout(b, bubbleLp) } catch (_: Exception) { }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    Prefs.get(this@BubbleService).edit().putInt(PREF_X, toX).putInt(PREF_Y, toY).apply()
                }
            })
            start()
        }
    }

    // ---------------------------------------------------------------- La X de abajo para quitarla

    private fun showTarget() {
        if (target != null) return
        val t = CloseTarget(this)
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, d(170f), overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply { gravity = Gravity.BOTTOM or Gravity.START }
        try { wm.addView(t, lp); target = t; t.appear() } catch (_: Exception) { }
    }

    private fun hideTarget() { target?.disappear { removeTarget() } }

    private fun removeTarget() {
        target?.let { try { wm.removeView(it) } catch (_: Exception) { } }
        target = null
    }

    // ---------------------------------------------------------------- El panel

    private fun togglePanel() { if (panel != null) closePanel() else openPanel() }


    private fun openPanel() {
        // Antes de que el panel tome el foco: lo que tenías en el cuadro donde estabas escribiendo
        val f = try { BestKeyboardService.instance?.fieldTextForBubble() } catch (_: Throwable) { null }
        fieldText = f?.first; fieldIsSelection = f?.second ?: false
        screenText = try { BubbleReader.readScreen() } catch (_: Throwable) { null }
        val v = PanelView(this)
        val sw = resources.displayMetrics.widthPixels
        val lp = WindowManager.LayoutParams(minOf(sw - d(20f), d(520f)), WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = d(36f)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
            windowAnimations = 0
        }
        try { wm.addView(v, lp); panel = v } catch (_: Exception) { return }
        bubble?.setOpen(true)
        // Sale desde la burbuja: crece y aparece
        v.alpha = 0f; v.scaleX = 0.85f; v.scaleY = 0.85f
        v.pivotX = if (bubbleLp.x < sw / 2) 0f else lp.width.toFloat(); v.pivotY = 0f
        v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(OvershootInterpolator(0.9f)).start()
    }

    private fun closePanel(animate: Boolean = true, then: (() -> Unit)? = null) {
        val v = panel ?: run { then?.invoke(); return }
        panel = null
        bubble?.setOpen(false)
        try { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0) } catch (_: Exception) { }
        if (!animate) { try { wm.removeView(v) } catch (_: Exception) { }; then?.invoke(); return }
        v.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(170).withEndAction {
            try { wm.removeView(v) } catch (_: Exception) { }
            then?.invoke()
        }.start()
    }

    /** Pone [text] en el cuadro donde estabas (o lo copia si no se puede). */
    private fun useResult(text: String) {
        val replace = fieldText != null
        closePanel {
            // La app recupera el foco y el teclado se vuelve a conectar a su cuadro: entonces se escribe
            main.postDelayed({
                val ok = try { BestKeyboardService.instance?.putFromBubble(text, replace) == true } catch (_: Throwable) { false }
                if (!ok) {
                    copy(text)
                    Toast.makeText(this, L.t("Copiado. Mantén presionado el cuadro y toca Pegar.", "Copied. Long-press the box and tap Paste."), Toast.LENGTH_LONG).show()
                }
            }, 420L)
        }
    }

    /** Abre una pantalla de la app (desde la burbuja). */
    private fun openApp(cls: Class<*>, extra: String?) {
        try {
            startActivity(Intent(this, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).apply {
                if (extra == "new") putExtra("new", true)
                if (extra == "reader") putExtra("bubble_reader", true)
            })
        } catch (_: Exception) { }
    }

    /** 🙈 Cambiaste de app: si está en tu lista, la burbuja se esconde; si no, vuelve. */
    private fun appChanged(pkg: String) {
        if (pkg == packageName || pkg == "com.android.systemui" || pkg == "android") return
        val hide = pkg in hiddenApps(this)
        val b = bubble ?: return
        if (hide && hiddenFor == null) {
            hiddenFor = pkg
            closePanel(animate = false)
            b.animate().scaleX(0f).scaleY(0f).alpha(0f).setDuration(180).withEndAction { b.visibility = View.GONE }.start()
        } else if (!hide && hiddenFor != null) {
            hiddenFor = null
            b.visibility = View.VISIBLE
            b.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(320).setInterpolator(OvershootInterpolator(2f)).start()
            b.wake()
        }
    }

    private fun copy(text: String) {
        try { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Best Keyboard", text)) } catch (_: Exception) { }
    }

    private fun clipText(): String? {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val t = try { cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString() } catch (_: Exception) { null }
        if (!t.isNullOrBlank()) return t
        return try { ClipStore.items.firstOrNull { !it.isImage && !it.text.isNullOrBlank() }?.text } catch (_: Throwable) { null }
    }

    /** El panel de la burbuja. */
    private inner class PanelView(ctx: Context) : FrameLayout(ctx) {
        private val p = Prefs.get(ctx)
        private var tab = (p.getString(PREF_TAB, "chat") ?: "chat").let { t -> if (t.startsWith("bot:") && Bots.find(p, t.drop(4)) == null) "chat" else t }
        private val input: EditText
        private val tabs = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        private val srcScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        private val optScroll = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        private val opts = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        private val go: TextView
        private val resultBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; visibility = GONE }
        private val resultScroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false }
        private val resultList = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        private val resultActions = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        private val dots = Dots(ctx)
        private var busy = false
        private var lastAnswer: String? = null
        private val chat = ArrayList<Pair<Boolean, String>>() // (yo, texto)
        private var toLang = p.getString(PREF_TO, "") ?: ""
        private var tone = 0

        private val LANGS = listOf(
            "es" to "Español", "en" to "English", "zh" to "中文", "pt" to "Português", "fr" to "Français",
            "it" to "Italiano", "de" to "Deutsch", "ja" to "日本語", "ko" to "한국어")
        private val LANG_FULL = mapOf("es" to "Spanish", "en" to "English", "zh" to "Simplified Chinese", "pt" to "Portuguese",
            "fr" to "French", "it" to "Italian", "de" to "German", "ja" to "Japanese", "ko" to "Korean")

        init {
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(d(16f), d(14f), d(16f), d(16f))
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xF2181D2A.toInt(), 0xF20E1119.toInt())).apply {
                    cornerRadius = 26f * dp; setStroke(d(1.2f), 0x554FD1FF)
                }
                elevation = 18f * dp
            }
            addView(card, FrameLayout.LayoutParams(-1, -2).apply { setMargins(d(4f), d(4f), d(4f), d(10f)) })

            // Arriba: el nombre y la X
            val head = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(MiniSpark(ctx), LinearLayout.LayoutParams(d(26f), d(26f)))
            val title = TextView(ctx).apply {
                text = L.t("Burbuja IA", "AI bubble"); textSize = 18f; setTextColor(MainActivity.TEXT)
                setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD)); setPadding(d(10f), 0, 0, 0)
            }
            title.post { title.paint.shader = LinearGradient(0f, 0f, title.width.toFloat(), 0f, MainActivity.CYAN, MainActivity.VIOLET, Shader.TileMode.CLAMP); title.invalidate() }
            head.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            head.addView(round("\u00D7", 20f) { closePanel() }, LinearLayout.LayoutParams(d(36f), d(36f)))
            card.addView(head)

            // Las pestañas
            val hs = HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(tabs) }
            card.addView(hs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(12f) })

            // De dónde sale el texto
            val src = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            if (fieldText != null) src.addView(chip(if (fieldIsSelection) L.t("Lo seleccionado", "Selection") else L.t("Lo que escribí", "What I wrote"), false) { setInput(fieldText ?: "") })
            src.addView(chip(L.t("Lo copiado", "Copied text"), false) {
                val t = clipText()
                if (t.isNullOrBlank()) toast(L.t("No hay nada copiado.", "Nothing copied.")) else setInput(t)
            })
            // 📱 Leer la pantalla (con el permiso de Accesibilidad): lo que había en la app cuando tocaste la burbuja
            src.addView(chip(L.t("Leer la pantalla", "Read the screen"), false) {
                val t = screenText
                when {
                    !t.isNullOrBlank() -> setInput(t)
                    BubbleReader.enabled(context) -> toast(L.t("No encontré texto en la pantalla.", "No text found on the screen."))
                    else -> closePanel { openApp(MainActivity::class.java, "reader") }
                }
            })
            src.addView(chip(L.t("Mi última captura", "My last screenshot"), false) { readShot() })
            src.addView(chip(L.t("Borrar", "Clear"), false) { setInput(""); resultBox.visibility = GONE; chat.clear(); resultList.removeAllViews() })
            srcScroll.addView(src)
            card.addView(srcScroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(10f) })

            input = EditText(ctx).apply {
                textSize = 15.5f; setTextColor(MainActivity.TEXT); setHintTextColor(MainActivity.SUB)
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                minLines = 2; maxLines = 5; gravity = Gravity.TOP or Gravity.START
                setPadding(d(14f), d(12f), d(14f), d(12f))
                background = GradientDrawable().apply { cornerRadius = 16f * dp; setColor(MainActivity.CARD2); setStroke(d(1f), MainActivity.LINE) }
                setOnFocusChangeListener { v, has -> (v.background as? GradientDrawable)?.setStroke(d(if (has) 2f else 1f), if (has) MainActivity.CYAN else MainActivity.LINE) }
            }
            card.addView(input, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(10f) })

            optScroll.addView(opts)
            card.addView(optScroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(10f) })

            go = TextView(ctx).apply {
                textSize = 16f; setTextColor(0xFF0B0D12.toInt()); gravity = Gravity.CENTER
                setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
                setPadding(0, d(13f), 0, d(13f))
                background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(MainActivity.CYAN, MainActivity.VIOLET)).apply { cornerRadius = 18f * dp }
                setOnClickListener { run() }
            }
            card.addView(go, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(12f) })

            // La respuesta
            resultScroll.addView(resultList)
            resultBox.addView(resultScroll, LinearLayout.LayoutParams(-1, -2))
            resultBox.addView(dots, LinearLayout.LayoutParams(-1, d(34f)))
            resultBox.addView(resultActions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(8f) })
            card.addView(resultBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(12f) })

            // Empieza con lo que tenías escrito o seleccionado
            fieldText?.let { input.setText(it.take(4000)); input.setSelection(input.text.length) }
            buildTabs()
            if (tab == "phrases") showPhrases()
            isFocusableInTouchMode = true
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            // El panel nunca más alto que el 62% de la pantalla (para que quepa el teclado abajo)
            val maxH = (resources.displayMetrics.heightPixels * 0.62f).toInt()
            resultScroll.layoutParams.height = if (resultList.childCount > 0) -2 else 0
            super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
            if (measuredHeight >= maxH && resultBox.visibility == VISIBLE) {
                val extra = measuredHeight - maxH + d(6f)
                val h = (resultScroll.measuredHeight - extra).coerceAtLeast(d(90f))
                resultScroll.layoutParams.height = h
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
            }
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) { closePanel(); return true }
            return super.dispatchKeyEvent(event)
        }

        private fun toast(t: String) = Toast.makeText(context, t, Toast.LENGTH_SHORT).show()

        private fun setInput(t: String) {
            input.setText(t.take(4000)); input.setSelection(input.text.length)
            input.animate().scaleX(1.02f).scaleY(1.02f).setDuration(90).withEndAction { input.animate().scaleX(1f).scaleY(1f).setDuration(130).start() }.start()
        }

        private fun bot(t: String = tab): Bots.Bot? = if (t.startsWith("bot:")) Bots.find(p, t.drop(4)) else null

        private fun tabKeys(): List<String> = listOf("chat", "translate", "rewrite", "word", "phrases") + Bots.all(p).map { "bot:" + it.id }

        private fun tabName(t: String) = when (t) {
            "chat" -> L.t("Chat", "Chat")
            "translate" -> L.t("Traducir", "Translate")
            "rewrite" -> L.t("Reescribir", "Rewrite")
            "word" -> L.t("Vocabulario", "Vocabulary")
            "phrases" -> L.t("Frases", "Phrases")
            else -> bot(t)?.name ?: "Bot"
        }

        private fun buildTabs() {
            tabs.removeAllViews()
            for (t in tabKeys()) {
                val on = t == tab
                tabs.addView(TextView(context).apply {
                    text = tabName(t); textSize = 14f; gravity = Gravity.CENTER
                    setTextColor(if (on) 0xFF0B0D12.toInt() else MainActivity.TEXT)
                    setTypeface(Typeface.create("sans-serif-medium", if (on) Typeface.BOLD else Typeface.NORMAL))
                    setPadding(d(16f), d(9f), d(16f), d(9f))
                    background = if (on) GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(MainActivity.CYAN, MainActivity.VIOLET)).apply { cornerRadius = 20f * dp }
                    else GradientDrawable().apply { cornerRadius = 20f * dp; setColor(MainActivity.CARD2); setStroke(d(1f), MainActivity.LINE) }
                    setOnClickListener {
                        if (tab == t) return@setOnClickListener
                        tab = t; p.edit().putString(PREF_TAB, t).apply()
                        buildTabs()
                        resultBox.visibility = if (t == "chat" && chat.isNotEmpty()) VISIBLE else GONE
                        if (t == "chat") showChat() else resultList.removeAllViews()
                        if (t == "phrases") showPhrases()
                    }
                    if (on) { scaleX = 0.92f; scaleY = 0.92f; animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(OvershootInterpolator(2.5f)).start() }
                }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = d(8f) })
            }
            // «+ Bot»: crea uno nuevo (abre Mis bots)
            tabs.addView(TextView(context).apply {
                text = L.t("+ Bot", "+ Bot"); textSize = 14f; gravity = Gravity.CENTER; setTextColor(MainActivity.CYAN)
                setPadding(d(14f), d(9f), d(14f), d(9f))
                background = GradientDrawable().apply { cornerRadius = 20f * dp; setStroke(d(1f), 0x664FD1FF) }
                setOnClickListener { closePanel { openApp(BotsActivity::class.java, "new") } }
            }, LinearLayout.LayoutParams(-2, -2))
            buildOptions()
            val b = bot()
            go.text = when (tab) {
                "chat" -> L.t("Preguntar", "Ask")
                "translate" -> L.t("Traducir", "Translate")
                "rewrite" -> L.t("Reescribir", "Rewrite")
                "word" -> L.t("Explicar", "Explain")
                else -> L.t("Usar ", "Use ") + (b?.name ?: "bot")
            }
            input.hint = when (tab) {
                "chat" -> L.t("Pregúntale lo que quieras…", "Ask anything…")
                "translate" -> L.t("El texto para traducir…", "Text to translate…")
                "rewrite" -> L.t("El texto para mejorar…", "Text to improve…")
                "word" -> L.t("Una palabra o frase…", "A word or phrase…")
                else -> L.t("El texto para tu bot…", "Text for your bot…")
            }
            // En Frases no se escribe: solo tocas la frase
            val writing = tab != "phrases"
            input.visibility = if (writing) VISIBLE else GONE
            go.visibility = if (writing) VISIBLE else GONE
            srcScroll.visibility = if (writing) VISIBLE else GONE
        }

        /** 💬 Tus frases: tócala y se pone en el chat. */
        private fun showPhrases() {
            resultList.removeAllViews(); resultActions.removeAllViews()
            val list = try { Phrases.all(p, L.english) } catch (_: Throwable) { emptyList() }
            resultBox.visibility = VISIBLE; resultBox.alpha = 1f
            if (list.isEmpty()) resultList.addView(bubbleText(L.t("Todavía no tienes frases. Toca «Editar mis frases».", "You don't have phrases yet. Tap «Edit my phrases»."), false))
            for ((i, ph) in list.withIndex()) {
                val tv = TextView(context).apply {
                    text = ph.replace("___", "…"); textSize = 15f; setTextColor(MainActivity.TEXT); maxLines = 3
                    setPadding(d(14f), d(11f), d(14f), d(11f))
                    background = GradientDrawable().apply { cornerRadius = 16f * dp; setColor(MainActivity.CARD); setStroke(d(1f), 0x448B7CFF) }
                    setOnClickListener {
                        animate().scaleX(0.96f).scaleY(0.96f).setDuration(70).withEndAction { animate().scaleX(1f).scaleY(1f).setDuration(120).start() }.start()
                        fieldText = null
                        useResult(ph)
                    }
                    alpha = 0f; translationY = 8f * dp
                    animate().alpha(1f).translationY(0f).setStartDelay(30L * i).setDuration(220).start()
                }
                resultList.addView(tv, LinearLayout.LayoutParams(-1, -2).apply { topMargin = d(6f) })
            }
            resultActions.addView(chip(L.t("Editar mis frases", "Edit my phrases"), false) { closePanel { openApp(PhrasesActivity::class.java, null) } })
            requestLayout()
        }

        private fun buildOptions() {
            opts.removeAllViews()
            when (tab) {
                "translate" -> {
                    if (toLang.isEmpty()) toLang = if (L.english) "es" else "en"
                    for ((code, name) in LANGS) opts.addView(chip(name, code == toLang) {
                        toLang = code; p.edit().putString(PREF_TO, code).apply(); buildOptions()
                    })
                    optScroll.visibility = VISIBLE
                }
                "rewrite" -> {
                    val names = listOf(L.t("Profesional", "Professional"), L.t("Amable", "Friendly"), L.t("Más corto", "Shorter"), L.t("Solo gramática", "Grammar only"))
                    for ((i, n) in names.withIndex()) opts.addView(chip(n, i == tone) { tone = i; buildOptions() })
                    optScroll.visibility = VISIBLE
                }
                else -> optScroll.visibility = GONE
            }
        }

        private fun prompt(text: String): String = when (tab) {
            "chat" -> {
                val sb = StringBuilder("You are a helpful assistant inside a floating bubble on a phone. Answer clearly and briefly, " +
                    "in the same language the user writes in. Use plain text, no markdown.\n\n")
                for ((me, t) in chat.takeLast(8)) sb.append(if (me) "User: " else "Assistant: ").append(t).append("\n")
                sb.append("User: ").append(text).append("\nAssistant:")
                sb.toString()
            }
            "translate" -> "Translate the following text into ${LANG_FULL[toLang] ?: "English"}. Keep the meaning, tone and line breaks. " +
                "Reply with ONLY the translation, no quotes and no explanations.\n\nText:\n$text"
            "rewrite" -> {
                val how = when (tone) {
                    0 -> "more professional and clear, good for work, polite but natural"
                    1 -> "friendlier and warm, still correct"
                    2 -> "shorter and direct, keeping every important detail"
                    else -> "with only spelling, accents and grammar fixed; do not change the words or style otherwise"
                }
                "Rewrite the following text to be $how. Keep the same language as the text and the same meaning; do not add information. " +
                    "Reply with ONLY the rewritten text, no quotes and no explanations.\n\nText:\n$text"
            }
            "word" -> {
                val es = !L.english
                if (es) "Explica de forma sencilla qué significa «$text». Responde en español, en texto simple sin markdown, con este formato:\n" +
                    "Significado: (una o dos frases)\nEjemplos:\n1. (una oración de ejemplo en el idioma original de la palabra)\n2. (otra)\nSinónimos: (unos pocos)\n" +
                    "Si la palabra es de otro idioma, agrega al final «Traducción:» con su traducción al español."
                else "Explain simply what «$text» means. Reply in English, plain text without markdown, with this format:\n" +
                    "Meaning: (one or two sentences)\nExamples:\n1. (an example sentence in the word's original language)\n2. (another)\nSynonyms: (a few)\n" +
                    "If the word is in another language, add «Translation:» at the end with its English translation."
            }
            else -> bot()?.let { Bots.prompt(it, text) } ?: text
        }

        private fun run() {
            val text = input.text.toString().trim()
            if (text.isEmpty()) {
                toast(L.t("Escribe algo o toca «Lo copiado».", "Type something or tap «Copied text»."))
                input.animate().translationX(8f * dp).setDuration(60).withEndAction { input.animate().translationX(-8f * dp).setDuration(60).withEndAction { input.animate().translationX(0f).setDuration(60).start() }.start() }.start()
                return
            }
            if (busy) return
            busy = true
            val pr = prompt(text)
            val myTab = tab
            if (tab == "chat") { chat.add(true to text); input.setText(""); showChat() } else resultList.removeAllViews()
            resultActions.removeAllViews()
            resultBox.visibility = VISIBLE
            if (resultBox.alpha < 1f || resultList.childCount == 0) { resultBox.alpha = 0f; resultBox.animate().alpha(1f).setDuration(200).start() }
            dots.visibility = VISIBLE; dots.start()
            go.animate().alpha(0.6f).setDuration(120).start()
            Thread {
                val ans = try { CloudText.askFree(pr) } catch (_: Exception) { null }
                main.post {
                    busy = false
                    dots.stop(); dots.visibility = GONE
                    go.animate().alpha(1f).setDuration(120).start()
                    if (panel !== this) return@post
                    val a = ans?.trim()?.removeSurrounding("\"")?.trim()
                    if (a.isNullOrEmpty()) {
                        resultList.addView(bubbleText(L.t("La IA no contestó. Revisa el internet e inténtalo otra vez.", "The AI didn't answer. Check your internet and try again."), false, error = true))
                        resultActions.addView(chip(L.t("Otra vez", "Try again"), true) {
                            if (myTab == "chat" && chat.isNotEmpty() && chat.last().first) { input.setText(chat.removeAt(chat.size - 1).second) }
                            run()
                        })
                        return@post
                    }
                    lastAnswer = a
                    if (myTab == "chat") { chat.add(false to a); showChat() } else resultList.addView(bubbleText(a, false))
                    resultActions.addView(chip(L.t("Copiar", "Copy"), false) { copy(a); toast(L.t("Copiado", "Copied")) })
                    resultActions.addView(chip(if (fieldText != null && myTab != "chat" && myTab != "word") L.t("Reemplazar en el chat", "Replace in chat") else L.t("Poner en el chat", "Put in chat"), true) {
                        if (myTab == "chat" || myTab == "word") fieldText = null
                        useResult(a)
                    })
                    resultScroll.post { resultScroll.smoothScrollTo(0, resultList.height) }
                }
            }.start()
        }

        private fun showChat() {
            resultList.removeAllViews()
            for ((me, t) in chat) resultList.addView(bubbleText(t, me))
            resultScroll.post { resultScroll.smoothScrollTo(0, resultList.height) }
        }

        private fun bubbleText(t: String, me: Boolean, error: Boolean = false): View {
            val tv = TextView(context).apply {
                text = t; textSize = 15f; setTextIsSelectable(true)
                setTextColor(if (error) 0xFFFFB4A9.toInt() else MainActivity.TEXT)
                setLineSpacing(0f, 1.15f)
                setPadding(d(14f), d(10f), d(14f), d(10f))
                background = GradientDrawable().apply {
                    cornerRadius = 18f * dp
                    if (me) { setColor(0x334FD1FF) } else { setColor(MainActivity.CARD); setStroke(d(1f), if (error) 0x66FF8A80 else 0x448B7CFF) }
                }
            }
            val wrap = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = if (me) Gravity.END else Gravity.START }
            wrap.addView(tv, LinearLayout.LayoutParams(-2, -2).apply { topMargin = d(6f); if (me) leftMargin = d(40f) else rightMargin = d(20f) })
            // Aparece subiendo un poquito
            tv.alpha = 0f; tv.translationY = 10f * dp
            tv.animate().alpha(1f).translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator()).start()
            return wrap
        }

        /** 🖼 Lee el texto de tu última captura de pantalla. */
        private fun readShot() {
            val app = applicationContext
            if (!Screenshots.hasPermission(app)) { toast(L.t("Primero dale permiso de fotos a Best Keyboard en la app.", "First give Best Keyboard photo permission in the app.")); return }
            toast(L.t("Leyendo tu captura…", "Reading your screenshot…"))
            Thread {
                val s = try { Screenshots.findNewest(app) } catch (_: Exception) { null }
                main.post {
                    if (s == null || s.mime.startsWith("video")) { toast(L.t("No encontré capturas.", "I didn't find screenshots.")); return@post }
                    try {
                        com.google.mlkit.vision.text.TextRecognition.getClient(com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions.Builder().build())
                            .process(com.google.mlkit.vision.common.InputImage.fromFilePath(app, s.uri))
                            .addOnSuccessListener { r ->
                                val t = r.textBlocks.joinToString("\n") { it.text }.trim()
                                if (t.isEmpty()) toast(L.t("No encontré texto en la captura.", "No text in the screenshot.")) else setInput(t)
                            }
                            .addOnFailureListener { toast(L.t("No pude leer la captura.", "Couldn't read the screenshot.")) }
                    } catch (_: Exception) { toast(L.t("No pude leer la captura.", "Couldn't read the screenshot.")) }
                }
            }.start()
        }

        private fun chip(label: String, on: Boolean, click: () -> Unit) = TextView(context).apply {
            text = label; textSize = 13.5f; gravity = Gravity.CENTER
            setTextColor(if (on) 0xFF0B0D12.toInt() else MainActivity.TEXT)
            setTypeface(Typeface.create("sans-serif-medium", if (on) Typeface.BOLD else Typeface.NORMAL))
            setPadding(d(14f), d(8f), d(14f), d(8f))
            background = if (on) GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(MainActivity.CYAN, MainActivity.VIOLET)).apply { cornerRadius = 18f * dp }
            else GradientDrawable().apply { cornerRadius = 18f * dp; setColor(MainActivity.CARD2); setStroke(d(1f), MainActivity.LINE) }
            setOnClickListener {
                animate().scaleX(0.92f).scaleY(0.92f).setDuration(70).withEndAction { animate().scaleX(1f).scaleY(1f).setDuration(150).setInterpolator(OvershootInterpolator(3f)).start() }.start()
                click()
            }
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { rightMargin = d(8f) }
        }

        private fun round(label: String, size: Float, click: () -> Unit) = TextView(context).apply {
            text = label; textSize = size; gravity = Gravity.CENTER; setTextColor(MainActivity.SUB)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(MainActivity.CARD2) }
            setOnClickListener { animate().rotation(90f).setDuration(160).withEndAction { click() }.start() }
        }
    }

    // ---------------------------------------------------------------- Dibujos

    /** 🫧 La burbuja: un círculo con degradado que brilla, con una estrellita blanca. */
    private class BubbleView(ctx: Context) : View(ctx) {
        private val dp = ctx.resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val star = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
        private val path = Path()
        private var wakeUntil = 0L
        private val t0 = SystemClock.uptimeMillis()
        private var open = false
        private var openF = 0f
        private val idle = Runnable { animate().alpha(0.72f).setDuration(400).start() }

        fun wake() {
            wakeUntil = SystemClock.uptimeMillis() + 4500L
            alpha = 1f
            removeCallbacks(idle); postDelayed(idle, 4500L)
            invalidate()
        }

        fun setOpen(on: Boolean) { open = on; wake() }

        override fun onDraw(c: Canvas) {
            val now = SystemClock.uptimeMillis()
            val t = (now - t0) / 1000f
            val cx = width / 2f; val cy = height / 2f
            val r = width * 0.36f
            val active = now < wakeUntil && !PowerSave.low
            openF += ((if (open) 1f else 0f) - openF) * 0.18f
            val breath = if (active) (Math.sin(t * 3.0).toFloat() * 0.5f + 0.5f) else 0.3f
            // Brillo alrededor
            glow.shader = RadialGradient(cx, cy, r * 1.38f, intArrayOf(0x884FD1FF.toInt(), 0x228B7CFF, 0x00000000), floatArrayOf(0.55f, 0.82f, 1f), Shader.TileMode.CLAMP)
            glow.alpha = (120 + 110 * breath).toInt()
            c.drawCircle(cx, cy, r * 1.38f, glow)
            // El círculo con degradado que gira despacito
            val a = t * 0.9
            val dx = (Math.cos(a) * r).toFloat(); val dy = (Math.sin(a) * r).toFloat()
            fill.shader = LinearGradient(cx - dx, cy - dy, cx + dx, cy + dy, intArrayOf(0xFF4FD1FF.toInt(), 0xFF8B7CFF.toInt(), 0xFFB57CFF.toInt()), null, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r, fill)
            ring.strokeWidth = 1.5f * dp; ring.color = 0x66FFFFFF
            c.drawCircle(cx, cy, r - 0.75f * dp, ring)
            // La estrellita (gira un poco cuando el panel está abierto)
            val s = r * (0.52f + 0.06f * breath)
            c.save(); c.rotate(openF * 45f, cx, cy)
            drawSpark(c, cx, cy, s)
            drawSpark(c, cx + r * 0.42f, cy - r * 0.4f, s * 0.32f * (0.7f + 0.3f * breath))
            c.restore()
            if (active || abs(openF - (if (open) 1f else 0f)) > 0.01f) postInvalidateOnAnimation()
        }

        private fun drawSpark(c: Canvas, x: Float, y: Float, s: Float) {
            path.reset()
            path.moveTo(x, y - s)
            path.quadTo(x + s * 0.16f, y - s * 0.16f, x + s, y)
            path.quadTo(x + s * 0.16f, y + s * 0.16f, x, y + s)
            path.quadTo(x - s * 0.16f, y + s * 0.16f, x - s, y)
            path.quadTo(x - s * 0.16f, y - s * 0.16f, x, y - s)
            path.close()
            c.drawPath(path, star)
        }
    }

    /** La X de abajo: aparece al arrastrar; si sueltas la burbuja ahí, se quita. */
    private class CloseTarget(ctx: Context) : View(ctx) {
        private val dp = ctx.resources.displayMetrics.density
        private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        private val circle = Paint(Paint.ANTI_ALIAS_FLAG)
        private val xp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); strokeWidth = 3f; strokeCap = Paint.Cap.ROUND; style = Paint.Style.STROKE }
        private var show = 0f
        private var hot = false
        private var hotF = 0f
        private var anim: ValueAnimator? = null

        fun centerX(): Int { val l = IntArray(2); getLocationOnScreen(l); return l[0] + width / 2 }
        fun centerY(): Int { val l = IntArray(2); getLocationOnScreen(l); return l[1] + height - (62 * dp).toInt() }
        fun isNear(rx: Float, ry: Float) = hypot(rx - centerX(), ry - centerY()) < 95 * dp

        fun appear() { animTo(1f, 220, null) }
        fun disappear(done: () -> Unit) { animTo(0f, 180, done) }
        fun swallow() { hot = true; animate().alpha(0f).setStartDelay(160).setDuration(200).start() }
        fun setHot(h: Boolean) { hot = h; invalidate() }

        private fun animTo(v: Float, ms: Long, done: (() -> Unit)?) {
            anim?.cancel()
            anim = ValueAnimator.ofFloat(show, v).apply {
                duration = ms
                interpolator = DecelerateInterpolator()
                addUpdateListener { show = it.animatedValue as Float; invalidate() }
                if (done != null) addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(animation: Animator) { done() } })
                start()
            }
        }

        override fun onDraw(c: Canvas) {
            hotF += ((if (hot) 1f else 0f) - hotF) * 0.25f
            bg.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), 0x00000000, 0xAA000000.toInt(), Shader.TileMode.CLAMP)
            bg.alpha = (255 * show).toInt()
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)
            val cx = width / 2f
            val cy = height - 62 * dp + (1f - show) * 60 * dp
            val r = (28 + 10 * hotF) * dp
            circle.color = if (hot) 0xFFE5484D.toInt() else 0xCC2A2F3D.toInt()
            circle.alpha = (255 * show).toInt()
            c.drawCircle(cx, cy, r, circle)
            xp.strokeWidth = 3f * dp; xp.alpha = (255 * show).toInt()
            val s = 9 * dp
            c.drawLine(cx - s, cy - s, cx + s, cy + s, xp)
            c.drawLine(cx + s, cy - s, cx - s, cy + s, xp)
            if (abs(hotF - (if (hot) 1f else 0f)) > 0.01f) postInvalidateOnAnimation()
        }
    }

    /** La estrellita pequeña del título del panel (brilla). */
    private class MiniSpark(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val t0 = SystemClock.uptimeMillis()
        override fun onDraw(c: Canvas) {
            val t = (SystemClock.uptimeMillis() - t0) / 1000f
            val cx = width / 2f; val cy = height / 2f
            val s = width * 0.42f * (0.9f + 0.1f * Math.sin(t * 3.0).toFloat())
            p.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), MainActivity.CYAN, MainActivity.VIOLET, Shader.TileMode.CLAMP)
            path.reset()
            path.moveTo(cx, cy - s)
            path.quadTo(cx + s * 0.16f, cy - s * 0.16f, cx + s, cy)
            path.quadTo(cx + s * 0.16f, cy + s * 0.16f, cx, cy + s)
            path.quadTo(cx - s * 0.16f, cy + s * 0.16f, cx - s, cy)
            path.quadTo(cx - s * 0.16f, cy - s * 0.16f, cx, cy - s)
            c.drawPath(path, p)
            if (t < 6f) postInvalidateOnAnimation()
        }
    }

    /** Los tres puntitos que saltan mientras la IA piensa. */
    private class Dots(ctx: Context) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private var on = false
        private val t0 = SystemClock.uptimeMillis()
        fun start() { on = true; invalidate() }
        fun stop() { on = false }
        override fun onDraw(c: Canvas) {
            if (!on) return
            val t = (SystemClock.uptimeMillis() - t0) / 1000f
            val dpx = resources.displayMetrics.density
            val cy = height / 2f
            for (i in 0 until 3) {
                val ph = (t * 2.4f - i * 0.35f)
                val up = (Math.sin(ph * Math.PI).toFloat()).coerceAtLeast(0f)
                p.color = if (i == 1) MainActivity.VIOLET else MainActivity.CYAN
                p.alpha = (130 + 125 * up).toInt()
                c.drawCircle(d0(dpx) + i * 16 * dpx, cy - up * 6 * dpx, 4.5f * dpx, p)
            }
            postInvalidateOnAnimation()
        }
        private fun d0(dpx: Float) = 18 * dpx
    }
}
