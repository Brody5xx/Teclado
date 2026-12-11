package com.luisell.bestkeyboard

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import java.util.Calendar

/**
 * 🕐 Escribir la hora tú mismo: «5:32pm», «532p», «17:32» o «5 32».
 * Sirve para cambiar la hora de algo que ya anotaste, o para anotar algo de hoy con la hora que tú digas.
 */
class TimeSetActivity : Activity() {

    companion object {
        const val EXTRA_EVENT = "event_time"   // cambiar la hora de este evento
        const val EXTRA_KIND = "kind"          // o anotar uno nuevo de hoy
        const val EXTRA_SITE = "site"

        fun open(ctx: Context, eventTime: Long = -1L, kind: String? = null) {
            val i = Intent(ctx, TimeSetActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (eventTime > 0) i.putExtra(EXTRA_EVENT, eventTime)
            if (kind != null) i.putExtra(EXTRA_KIND, kind)
            try { ctx.startActivity(i) } catch (_: Exception) { }
        }

        /** Entiende «5:32pm», «5:32 p.m.», «532p», «17:32», «5 32», «5». Sin am/pm elige la más cercana antes de [now]. */
        fun parse(text: String, now: Long = System.currentTimeMillis()): Pair<Int, Int>? {
            val s = text.lowercase().replace(".", "").replace(" ", "").trim()
            val m = Regex("^(\\d{1,2})(?::?(\\d{2}))?(am|pm|a|p)?$").find(s) ?: return null
            var h = m.groupValues[1].toIntOrNull() ?: return null
            val min = m.groupValues[2].ifEmpty { "0" }.toIntOrNull() ?: return null
            if (min > 59) return null
            val ap = m.groupValues[3]
            if (ap.isNotEmpty()) {
                if (h !in 1..12) return null
                h %= 12
                if (ap.startsWith("p")) h += 12
            } else {
                if (h > 23) return null
                if (h in 1..12) {
                    // «5:32» a las 9 PM = 5:32 PM (la más cercana que ya pasó)
                    val c = Calendar.getInstance().apply { timeInMillis = now }
                    val nowMin = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
                    val am = (h % 12) * 60 + min
                    val pm = am + 12 * 60
                    h = if (pm <= nowMin) h % 12 + 12 else h % 12
                    if (am > nowMin && pm > nowMin) h = h % 12 // las dos están en el futuro: la de la mañana
                }
            }
            return h to min
        }
    }

    private var done = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) setShowWhenLocked(true)
        val p = Prefs.get(this)
        L.set(p.getString(Prefs.LANG, "es") ?: "es")
        val evTime = intent.getLongExtra(EXTRA_EVENT, -1L)
        val kind = intent.getStringExtra(EXTRA_KIND)
        val ev = if (evTime > 0) WorkDay.day(p, evTime).firstOrNull { it.time == evTime } else null
        if (ev == null && kind == null) { finish(); return }
        val k = ev?.kind ?: kind!!
        val base = ev?.time ?: System.currentTimeMillis()
        (getSystemService(NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(4722)

        showPanel(p, ev, k, base)
    }

    private fun dp(v: Float) = (v * resources.displayMetrics.density + 0.5f).toInt()

    /**
     * 🕒 El panel de la hora: tarjeta oscura con borde de luz, el nombre (sin emoji), la hora grande
     * que puedes escribir como quieras, botones de -5 / -1 / Ahora / +1 / +5 minutos y una vista previa
     * en vivo de la hora que entendió. Entra deslizándose con un rebotito.
     */
    private fun showPanel(p: android.content.SharedPreferences, ev: WorkDay.Event?, k: String, base: Long) {
        val CARD = MainActivity.CARD; val CARD2 = MainActivity.CARD2; val TEXT = MainActivity.TEXT
        val SUB = MainActivity.SUB; val CYAN = MainActivity.CYAN; val VIOLET = MainActivity.VIOLET
        val dlg = android.app.Dialog(this)
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        // La hora que se está eligiendo (en minutos del día)
        val c0 = Calendar.getInstance().apply { timeInMillis = base }
        var mins = c0.get(Calendar.HOUR_OF_DAY) * 60 + c0.get(Calendar.MINUTE)
        var typing = false

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(20f), dp(22f), dp(16f))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(CARD2, CARD)).apply {
                cornerRadius = dp(28f).toFloat(); setStroke(dp(1.5f), 0x664FD1FF)
            }
        }
        // Encabezado: ícono en círculo de colores + nombre + de qué día / sitio
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        val icon = IconView(this, when (k) {
            WorkDay.ARRIVE, WorkDay.LEAVE -> Icons.MAP_PIN
            WorkDay.START, WorkDay.HOME -> Icons.HOME
            else -> Icons.CLOCK
        }, 9f).apply {
            color = 0xFF0B0D12.toInt()
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(CYAN, VIOLET)).apply { shape = GradientDrawable.OVAL }
        }
        head.addView(icon, LinearLayout.LayoutParams(dp(42f), dp(42f)))
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14f), 0, 0, 0) }
        titles.addView(android.widget.TextView(this).apply {
            text = Emo.strip(WorkDay.plainLabel(k)).trim(); textSize = 21f; setTextColor(TEXT)
            setTypeface(typeface, android.graphics.Typeface.BOLD); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        val site = ev?.site?.takeIf { it.isNotEmpty() }
        titles.addView(android.widget.TextView(this).apply {
            text = (if (ev != null) L.t("Cambiar la hora", "Change the time") else L.t("Anotar la hora", "Log the time")) +
                (if (site != null) "  ·  $site" else "")
            textSize = 13f; setTextColor(SUB); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        head.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(head)

        // La hora grande (se escribe como quieras)
        val box = EditText(this).apply {
            hint = L.t("Ej. 5:32pm", "E.g. 5:32pm")
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            textSize = 34f; gravity = android.view.Gravity.CENTER
            setTextColor(TEXT); setHintTextColor(0x668C94A8)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            background = GradientDrawable().apply { cornerRadius = dp(22f).toFloat(); setColor(0xFF0F131B.toInt()); setStroke(dp(2f), CYAN) }
        }
        card.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18f) })
        // Lo que entendió (en vivo)
        val preview = android.widget.TextView(this).apply {
            textSize = 13f; gravity = android.view.Gravity.CENTER; setPadding(0, dp(8f), 0, 0)
        }
        card.addView(preview)
        fun fmt(m: Int): String {
            val cc = Calendar.getInstance().apply { timeInMillis = base; set(Calendar.HOUR_OF_DAY, m / 60); set(Calendar.MINUTE, m % 60) }
            return WorkStore.time(cc.timeInMillis)
        }
        fun showTime(animate: Boolean) {
            typing = true
            box.setText(fmt(mins).lowercase().replace(" ", ""))
            box.setSelection(box.text.length)
            typing = false
            if (animate) {
                box.scaleX = 1.06f; box.scaleY = 1.06f
                box.animate().scaleX(1f).scaleY(1f).setDuration(180L).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
            }
        }
        fun paintPreview() {
            val hm = parse(box.text.toString())
            if (hm == null) {
                preview.text = if (box.text.isBlank()) L.t("Escríbela como quieras: 5:32pm, 532p o 17:32", "Type it any way: 5:32pm, 532p or 17:32")
                    else L.t("No entiendo esa hora todavía…", "I don't get that time yet…")
                preview.setTextColor(if (box.text.isBlank()) SUB else 0xFFFCA5A5.toInt())
            } else {
                mins = hm.first * 60 + hm.second
                preview.text = L.t("Se guarda: ", "Saves as: ") + fmt(mins)
                preview.setTextColor(CYAN)
            }
        }
        box.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) { paintPreview() }
        })
        if (ev != null) showTime(false) else { showTime(false) }
        paintPreview()

        // Botones de minutos: -5  -1  Ahora  +1  +5
        val steps = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun chip(label: String, main: Boolean, act: () -> Unit) = android.widget.TextView(this).apply {
            text = label; textSize = 14f; gravity = android.view.Gravity.CENTER; maxLines = 1
            setTextColor(if (main) 0xFF0B0D12.toInt() else TEXT)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            background = if (main) GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(CYAN, VIOLET)).apply { cornerRadius = dp(16f).toFloat() }
                else GradientDrawable().apply { cornerRadius = dp(16f).toFloat(); setColor(0xFF232A3A.toInt()); setStroke(dp(1f), 0xFF2E3648.toInt()) }
            setOnClickListener { v ->
                v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(70L).withEndAction { v.animate().scaleX(1f).scaleY(1f).setDuration(120L).start() }.start()
                act()
            }
        }
        val isToday = WorkStore.sameDay(base, System.currentTimeMillis())
        for ((lbl, d) in listOf("-5" to -5, "-1" to -1)) steps.addView(chip(lbl, false) { mins = (mins + d + 1440) % 1440; showTime(true) },
            LinearLayout.LayoutParams(0, dp(40f), 1f).apply { rightMargin = dp(6f) })
        if (isToday) steps.addView(chip(L.t("Ahora", "Now"), true) {
            val n = Calendar.getInstance(); mins = n.get(Calendar.HOUR_OF_DAY) * 60 + n.get(Calendar.MINUTE); showTime(true)
        }, LinearLayout.LayoutParams(0, dp(40f), 1.4f).apply { rightMargin = dp(6f) })
        for ((lbl, d) in listOf("+1" to 1, "+5" to 5)) steps.addView(chip(lbl, false) { mins = (mins + d) % 1440; showTime(true) },
            LinearLayout.LayoutParams(0, dp(40f), 1f).apply { if (d == 1) rightMargin = dp(6f) })
        card.addView(steps, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14f) })

        // Abajo: Reloj · Cancelar · Guardar
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        val clock = IconView(this, Icons.CLOCK, 9f).apply {
            color = CYAN
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF232A3A.toInt()); setStroke(dp(1f), 0xFF2E3648.toInt()) }
            contentDescription = L.t("Reloj", "Clock")
        }
        row.addView(clock, LinearLayout.LayoutParams(dp(46f), dp(46f)))
        val cancel = android.widget.TextView(this).apply {
            text = L.t("Cancelar", "Cancel"); textSize = 15f; setTextColor(SUB); gravity = android.view.Gravity.CENTER
            setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        }
        row.addView(android.view.View(this), LinearLayout.LayoutParams(0, 1, 1f))
        row.addView(cancel, LinearLayout.LayoutParams(-2, dp(46f)))
        val saveBtn = android.widget.TextView(this).apply {
            text = L.t("Guardar", "Save"); textSize = 16f; setTextColor(0xFF0B0D12.toInt()); gravity = android.view.Gravity.CENTER
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(26f), 0, dp(26f), 0)
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(CYAN, VIOLET)).apply { cornerRadius = dp(23f).toFloat() }
        }
        row.addView(saveBtn, LinearLayout.LayoutParams(-2, dp(46f)).apply { leftMargin = dp(8f) })
        card.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18f) })

        val root = android.widget.FrameLayout(this).apply { setPadding(dp(18f), 0, dp(18f), 0) }
        root.addView(card, android.widget.FrameLayout.LayoutParams(-1, -2, android.view.Gravity.CENTER))
        dlg.setContentView(root)
        dlg.window?.let { w ->
            w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
            w.setLayout(-1, -2)
            w.setDimAmount(0.6f)
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dlg.setOnCancelListener { finish() }

        fun shake() {
            box.animate().cancel()
            android.animation.ObjectAnimator.ofFloat(box, "translationX", 0f, -18f, 18f, -12f, 12f, -5f, 5f, 0f).setDuration(380L).start()
        }
        saveBtn.setOnClickListener {
            val hm = parse(box.text.toString())
            if (hm == null) { shake(); paintPreview(); return@setOnClickListener }
            // Se va con una salida suave
            card.animate().scaleX(0.96f).scaleY(0.96f).alpha(0f).setDuration(160L).withEndAction {
                save(p, ev, k, base, hm.first, hm.second); dlg.dismiss()
            }.start()
        }
        cancel.setOnClickListener { card.animate().alpha(0f).translationY(dp(20f).toFloat()).setDuration(160L).withEndAction { dlg.dismiss(); finish() }.start() }
        clock.setOnClickListener {
            try {
                TimePickerDialog(this, android.R.style.Theme_Material_Dialog, { _, h, m -> mins = h * 60 + m; showTime(true) },
                    mins / 60, mins % 60, false).show()
            } catch (_: Exception) {
                Toast.makeText(this, L.t("Escribe la hora en la caja (ej. 5:32pm).", "Type the time in the box (e.g. 5:32pm)."), Toast.LENGTH_SHORT).show()
            }
        }
        // ✨ Entra deslizándose desde abajo con un rebotito; el borde brilla un momento
        card.alpha = 0f; card.translationY = dp(40f).toFloat(); card.scaleX = 0.94f; card.scaleY = 0.94f
        dlg.setOnShowListener {
            card.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(320L)
                .setInterpolator(android.view.animation.OvershootInterpolator(1.1f)).start()
            val bg = card.background as? GradientDrawable
            android.animation.ValueAnimator.ofFloat(0f, 1f, 0f).apply {
                duration = 1200L; startDelay = 150L
                addUpdateListener { a ->
                    val f = a.animatedValue as Float
                    bg?.setStroke(dp(1.5f) + (dp(1.5f) * f).toInt(), android.graphics.Color.argb((0x66 + 0x99 * f).toInt(), 0x4F, 0xD1, 0xFF))
                }
                start()
            }
            box.requestFocus()
            box.setSelection(box.text.length)
        }
        dlg.show()
    }

    private fun save(p: android.content.SharedPreferences, ev: WorkDay.Event?, kind: String, base: Long, h: Int, m: Int) {
        if (done) return
        done = true
        val c = Calendar.getInstance().apply {
            timeInMillis = base
            set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val t = c.timeInMillis
        // 🧠 Corregiste una hora que se anotó sola: Mi jornada lo aprende para ese sitio
        if (ev != null && ev.site.isNotEmpty() && SiteLearn.isAuto(p, ev.time)) SiteLearn.correction(p, ev.site, ev.kind, t - ev.time)
        if (ev != null) WorkDay.moveTo(p, ev.time, t)
        else WorkDay.addAt(p, kind, if (kind == WorkDay.LEAVE) WorkDay.day(p).lastOrNull { it.kind == WorkDay.ARRIVE }?.site ?: "" else "", t)
        WorkdayCenter.refresh(this)
        Toast.makeText(this, WorkDay.label(kind) + " · " + WorkStore.time(t), Toast.LENGTH_SHORT).show()
        finish()
    }
}
