package com.luisell.bestkeyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 🔢 El tecladito del PIN de «Datos», dentro del teclado: puntitos que se llenan con animación,
 * números grandes, borrar y «Usar huella». Si el PIN está mal, los puntitos tiemblan.
 */
@SuppressLint("ViewConstructor")
class PinPanel(context: Context) : FrameLayout(context) {

    interface Actions {
        fun onPinOk()
        fun onPinBio()
        fun onPinBack()
        fun onPinFeedback()
    }

    var actions: Actions? = null
    private var palette = Palette.DARK
    private fun d(v: Float) = PanelUi.dp(context, v)
    private val title = TextView(context)
    private val sub = TextView(context)
    private val dots = LinearLayout(context)
    private val pad = LinearLayout(context)
    private val back = IconView(context, Icons.BACK, 8f)
    private val pin = StringBuilder()
    private val maxLen = 6

    init {
        val body = LinearLayout(context)
        body.orientation = LinearLayout.VERTICAL
        body.gravity = Gravity.CENTER_HORIZONTAL
        body.setPadding(d(10f), d(6f), d(10f), d(8f))
        val head = LinearLayout(context)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        back.setOnClickListener { actions?.onPinFeedback(); actions?.onPinBack() }
        head.addView(back, LinearLayout.LayoutParams(d(44f), d(40f)))
        title.textSize = 17f
        title.setTypeface(title.typeface, Typeface.BOLD)
        title.setPadding(d(10f), 0, 0, 0)
        head.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(DiamondView(context), LinearLayout.LayoutParams(d(22f), d(22f)).apply { rightMargin = d(10f) })
        body.addView(head, LinearLayout.LayoutParams(-1, d(44f)))
        sub.textSize = 12.5f
        sub.gravity = Gravity.CENTER
        body.addView(sub, LinearLayout.LayoutParams(-1, -2))
        dots.orientation = LinearLayout.HORIZONTAL
        dots.gravity = Gravity.CENTER
        body.addView(dots, LinearLayout.LayoutParams(-1, d(34f)).apply { topMargin = d(6f) })
        pad.orientation = LinearLayout.VERTICAL
        body.addView(pad, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = d(4f) })
        addView(body, LayoutParams(-1, -1))
        applyPalette(palette)
    }

    fun open() {
        pin.setLength(0)
        title.text = L.t("Datos · tu PIN", "Data · your PIN")
        val lock = VaultPin.lockedFor(context)
        sub.text = if (lock > 0) L.t("Muchos intentos. Usa la huella (o espera ${lock / 60000 + 1} min).", "Too many tries. Use your fingerprint (or wait ${lock / 60000 + 1} min).")
            else L.t("Escribe tu PIN de Datos", "Type your Data PIN")
        paintDots()
        alpha = 0f; translationY = d(16f).toFloat()
        animate().alpha(1f).translationY(0f).setDuration(220L).start()
    }

    private fun paintDots() {
        dots.removeAllViews()
        val n = maxOf(4, pin.length)
        for (i in 0 until minOf(maxLen, n)) {
            val on = i < pin.length
            dots.addView(android.view.View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (on) setColor(palette.accent) else { setColor(0); setStroke(d(1.5f), palette.hint) }
                }
            }, LinearLayout.LayoutParams(d(14f), d(14f)).apply { setMargins(d(8f), 0, d(8f), 0) })
        }
        // El último que se llenó crece un poquito
        if (pin.isNotEmpty() && pin.length <= dots.childCount) dots.getChildAt(pin.length - 1)?.let { v ->
            v.scaleX = 1.5f; v.scaleY = 1.5f
            v.animate().scaleX(1f).scaleY(1f).setDuration(180L).setInterpolator(android.view.animation.OvershootInterpolator(2.5f)).start()
        }
    }

    private fun press(k: String) {
        actions?.onPinFeedback()
        when (k) {
            "del" -> if (pin.isNotEmpty()) pin.setLength(pin.length - 1)
            "ok" -> { tryPin(); return }
            else -> if (pin.length < maxLen) pin.append(k)
        }
        paintDots()
        // Con 6 números se revisa solo
        if (pin.length == maxLen) tryPin()
    }

    private fun tryPin() {
        if (pin.length < 4) { shake(); return }
        if (VaultPin.lockedFor(context) > 0) { open(); shake(); return }
        if (VaultPin.check(context, pin.toString())) {
            pin.setLength(0)
            dots.animate().scaleX(1.15f).scaleY(1.15f).setDuration(120L).withEndAction {
                dots.scaleX = 1f; dots.scaleY = 1f
                actions?.onPinOk()
            }.start()
        } else {
            pin.setLength(0)
            val left = VaultPin.failsLeft(context)
            sub.text = if (VaultPin.lockedFor(context) > 0) L.t("Muchos intentos. Usa la huella.", "Too many tries. Use your fingerprint.")
                else L.t("PIN incorrecto. Te quedan $left intentos.", "Wrong PIN. $left tries left.")
            sub.setTextColor(0xFFFCA5A5.toInt())
            paintDots()
            shake()
        }
    }

    private fun shake() {
        android.animation.ObjectAnimator.ofFloat(dots, "translationX", 0f, -22f, 22f, -14f, 14f, -6f, 6f, 0f).setDuration(380L).start()
    }

    private fun buildPad() {
        pad.removeAllViews()
        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("bio", "0", "del"))
        for (r in rows) {
            val row = LinearLayout(context)
            row.orientation = LinearLayout.HORIZONTAL
            for (k in r) {
                val v: android.view.View = when (k) {
                    "del" -> IconView(context, Icons.DELETE, 9f).apply { color = palette.text }
                    "bio" -> TextView(context).apply {
                        text = L.t("Huella", "Fingerprint"); textSize = 13f; gravity = Gravity.CENTER; setTextColor(palette.accent)
                        setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                    }
                    else -> TextView(context).apply {
                        text = k; textSize = 22f; gravity = Gravity.CENTER; setTextColor(palette.text)
                        setTypeface(typeface, Typeface.BOLD)
                    }
                }
                v.background = PanelUi.pressable(if (k == "bio" || k == "del") palette.special else palette.key, palette.keyPressed, d(16f).toFloat())
                v.setOnClickListener {
                    it.animate().scaleX(0.92f).scaleY(0.92f).setDuration(60L).withEndAction { it.animate().scaleX(1f).scaleY(1f).setDuration(100L).start() }.start()
                    if (k == "bio") { actions?.onPinFeedback(); actions?.onPinBio() } else press(k)
                }
                row.addView(v, LinearLayout.LayoutParams(0, -1, 1f).apply { setMargins(d(4f), d(3f), d(4f), d(3f)) })
            }
            pad.addView(row, LinearLayout.LayoutParams(-1, 0, 1f))
        }
    }

    fun applyPalette(p: Palette) {
        palette = p
        setBackgroundColor(p.bg)
        title.setTextColor(p.text)
        sub.setTextColor(p.hint)
        back.color = p.text
        back.background = PanelUi.pressable(p.special, p.keyPressed, d(20f).toFloat())
        buildPad()
        paintDots()
    }
}
