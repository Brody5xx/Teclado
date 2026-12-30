package com.luisell.bestkeyboard

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

/**
 * Base de las pantallas de la app (Ajustes y Estilo): colores oscuros, tarjetas, interruptores,
 * opciones en píldora y la galería de temas. Todo en español o inglés.
 */
abstract class UiActivity : Activity() {

    // 🚫 Sin emojis en ninguna pantalla de la app: se quitan solos de todo lo que se ve
    private val noEmoji = android.view.ViewTreeObserver.OnGlobalLayoutListener { stripEmojis(window?.decorView) }

    private fun stripEmojis(v: View?) {
        when (v) {
            null -> return
            is android.widget.EditText -> { v.hint?.let { h -> if (Emo.hasRealEmoji(h)) v.hint = Emo.stripUi(h) } }
            is android.widget.TextView -> {
                val t = v.text
                if (t != null && t !is android.text.Spanned && Emo.hasRealEmoji(t)) v.text = Emo.stripUi(t)
                else if (t is android.text.Spanned && Emo.hasRealEmoji(t)) v.text = Emo.stripUi(t.toString())
                v.hint?.let { h -> if (Emo.hasRealEmoji(h)) v.hint = Emo.stripUi(h) }
            }
            is android.view.ViewGroup -> for (i in 0 until v.childCount) stripEmojis(v.getChildAt(i))
        }
    }

    override fun onContentChanged() {
        super.onContentChanged()
        try {
            window?.decorView?.viewTreeObserver?.removeOnGlobalLayoutListener(noEmoji)
            window?.decorView?.viewTreeObserver?.addOnGlobalLayoutListener(noEmoji)
        } catch (_: Exception) { }
    }
    protected lateinit var prefs: SharedPreferences
    /** La columna principal y [col] = la tarjeta donde se agregan las opciones. */
    protected lateinit var root: LinearLayout
    protected lateinit var col: LinearLayout

    /** Idioma de la pantalla: el del teléfono, o el que elijas. */
    protected var en = false
    /** El idioma de las pantallas: "es", "en", o uno de los traducidos ("pt", "fr", "it", "de", "zh"). */
    protected var uiCode = "es"
    protected fun tr(es: String, en: String) = when (uiCode) {
        "es" -> es
        "en" -> en
        else -> UiTr.of(uiCode, en, es) ?: en
    }
    /** El formato de fechas del idioma de la pantalla. */
    protected val uiLocale: java.util.Locale get() = when (uiCode) { "es" -> java.util.Locale("es"); "en" -> java.util.Locale.US; else -> java.util.Locale(uiCode) }
    /** Una fecha bien escrita en el idioma de la pantalla ("EEEEMMMMd" → «domingo, 8 de noviembre», «11月8日星期日»…). */
    protected fun uiDate(skeleton: String, d: java.util.Date): String =
        java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(uiLocale, skeleton), uiLocale).format(d).replaceFirstChar { it.uppercase() }
    /** El texto de la ventanita de espera (para poner el porcentaje). */
    protected var busyLabel: TextView? = null
    /** ⏳ Ventanita de «espera»: el diamante con la luz dando vueltas y un texto. Ciérrala con [android.app.Dialog.dismiss]. */
    protected fun busy(es: String, en: String): android.app.Dialog {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(26), dp(28), dp(24))
            background = GradientDrawable().apply { setColor(CARD); cornerRadius = dpf(24f); setStroke(dp(1), LINE) }
        }
        box.addView(DiamondView(this, loader = true), LinearLayout.LayoutParams(dp(64), dp(64)))
        box.addView(TextView(this).apply {
            text = tr(es, en); textSize = 15f; setTextColor(TEXT); gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0)
            busyLabel = this
        })
        val wrap = android.widget.FrameLayout(this).apply { setPadding(dp(40), 0, dp(40), 0); addView(box) }
        val dlg = android.app.Dialog(this)
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dlg.setContentView(wrap)
        dlg.setCancelable(false)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        dlg.window?.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        try { dlg.show() } catch (_: Exception) { }
        return dlg
    }

    /**
     * Ventana bonita para elegir una opción: tarjeta oscura redondeada, un título y cada opción
     * como un botón grande (título + explicación). La elegida lleva el borde con los colores del diamante.
     */
    protected fun choiceDialog(title: String, items: List<Pair<String, String?>>, selected: Int = -1,
                               cancelable: Boolean = true, onPick: (Int) -> Unit): android.app.Dialog {
        val dlg = android.app.Dialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(16))
            background = GradientDrawable().apply { setColor(CARD); cornerRadius = dpf(26f); setStroke(dp(1), LINE) }
        }
        box.addView(TextView(this).apply {
            text = title; textSize = 20f; setTextColor(TEXT)
            setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
            setPadding(dp(4), 0, dp(4), dp(4))
        })
        // La rayita de luz debajo del título
        box.addView(LightLine(this), LinearLayout.LayoutParams(dp(120), dp(8)).apply { topMargin = dp(6); bottomMargin = dp(10); leftMargin = dp(4) })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        items.forEachIndexed { i, (name, sub) ->
            val on = i == selected
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(14), dp(14), dp(14))
                isClickable = true
                val shape = if (on) GradientDrawable().apply {
                    setColor(0xFF1A2236.toInt()); cornerRadius = dpf(18f); setStroke(dp(2), CYAN)
                } else GradientDrawable().apply { setColor(CARD2); cornerRadius = dpf(18f) }
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x334FD1FF), shape, null)
                setOnClickListener { try { dlg.dismiss() } catch (_: Exception) { }; onPick(i) }
            }
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(this).apply {
                text = name; textSize = 16f; setTextColor(if (on) CYAN else TEXT)
                setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
            })
            if (!sub.isNullOrBlank()) texts.addView(TextView(this).apply {
                text = sub; textSize = 13f; setTextColor(SUB); setPadding(0, dp(3), 0, 0)
            })
            row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            // Circulito a la derecha: lleno con degradado si es la elegida
            row.addView(View(this).apply {
                background = if (on) GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(CYAN, VIOLET)).apply { shape = GradientDrawable.OVAL }
                else GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(dp(2), LINE) }
            }, LinearLayout.LayoutParams(dp(20), dp(20)).apply { leftMargin = dp(12) })
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = if (i == 0) 0 else dp(10) })
        }
        val scroll = android.widget.ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(list) }
        box.addView(scroll, LinearLayout.LayoutParams(-1, -2, 1f))
        if (cancelable) box.addView(TextView(this).apply {
            text = tr("Cancelar", "Cancel"); textSize = 15f; setTextColor(SUB); gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(4)); isClickable = true
            setOnClickListener { try { dlg.dismiss() } catch (_: Exception) { } }
        }, LinearLayout.LayoutParams(-1, -2))
        val wrap = android.widget.FrameLayout(this).apply { setPadding(dp(18), dp(24), dp(18), dp(24)); addView(box) }
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dlg.setContentView(wrap)
        dlg.setCancelable(cancelable)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        dlg.window?.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        dlg.window?.setDimAmount(0.7f)
        try { dlg.show() } catch (_: Exception) { }
        return dlg
    }

    /** Un botón del panel: [kind] 0 = principal (degradado), 1 = normal, 2 = peligro (rojo suave). [act] devuelve true para cerrar. */
    /**
     * 🗑 Confirmar que borras una hora de tu jornada: tarjeta con el bote de basura en un círculo rojo que late,
     * el nombre (sin emoji) y la hora en grande, y qué pasa al borrarla. Botones «Cancelar» y «Borrar».
     */
    protected fun confirmDeleteTime(label: String, time: Long, onDelete: () -> Unit) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply { setColor(CARD2); cornerRadius = dpf(20f); setStroke(dp(1), 0x55F87171) }
        }
        val icon = IconView(this, Icons.TRASH, 9f).apply {
            color = 0xFFFCA5A5.toInt()
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33F87171) }
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(46), dp(46)))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
        texts.addView(TextView(this).apply {
            text = Emo.strip(label).trim(); textSize = 16f; setTextColor(TEXT); maxLines = 2
            setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
        })
        texts.addView(TextView(this).apply {
            text = WorkStore.time(time); textSize = 24f; setTextColor(0xFFFCA5A5.toInt())
            setTypeface(Typeface.create("sans-serif", Typeface.BOLD))
        })
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(row, LinearLayout.LayoutParams(-1, -2))
        box.addView(TextView(this).apply {
            text = tr("Se quita de tu jornada y del ticket, y tus horas y tu cheque se calculan otra vez.",
                "It's removed from your workday and the ticket, and your hours and paycheck are recalculated.")
            textSize = 12.5f; setTextColor(SUB); setLineSpacing(0f, 1.15f); setPadding(dp(4), dp(12), dp(4), dp(4))
        })
        // El círculo rojo late suave (para que se note que es borrar)
        val pulse = android.animation.ObjectAnimator.ofPropertyValuesHolder(icon,
            android.animation.PropertyValuesHolder.ofFloat("scaleX", 1f, 1.12f, 1f),
            android.animation.PropertyValuesHolder.ofFloat("scaleY", 1f, 1.12f, 1f)).apply {
            duration = 1100L; repeatCount = android.animation.ValueAnimator.INFINITE; startDelay = 300L; start()
        }
        var dlg: android.app.Dialog? = null
        var done = false
        dlg = panelDialog(tr("¿Borrar esta hora?", "Delete this time?"), null, box, listOf(
            PanelBtn(tr("Cancelar", "Cancel"), 1) { true },
            PanelBtn(tr("Borrar", "Delete"), 2) {
                if (!done) {
                    done = true
                    // Se va hacia un lado y se desvanece; después se cierra y se borra
                    row.animate().translationX(dp(60).toFloat()).alpha(0f).setDuration(220L).withEndAction {
                        try { dlg?.dismiss() } catch (_: Exception) { }
                        onDelete()
                    }.start()
                }
                false
            },
        ))
        dlg.setOnDismissListener { pulse.cancel() }
    }

    protected class PanelBtn(val label: String, val kind: Int, val act: () -> Boolean)

    /**
     * ✨ Igual que la ventanita gris de Android (AlertDialog.Builder), pero con el panel bonito de la app:
     * título con la rayita de luz, botones redondos con degradado y entrada suave.
     * Los botones de borrar salen en rojo solos.
     */
    protected inner class PrettyDialog {
        private var title = ""
        private var msg: String? = null
        private var view: View? = null
        private var cancelable = true
        private var pos: Pair<String, ((android.content.DialogInterface, Int) -> Unit)?>? = null
        private var neg: Pair<String, ((android.content.DialogInterface, Int) -> Unit)?>? = null
        private var neu: Pair<String, ((android.content.DialogInterface, Int) -> Unit)?>? = null

        fun setTitle(t: CharSequence?) = apply { title = t?.toString() ?: "" }
        fun setMessage(m: CharSequence?) = apply { msg = m?.toString() }
        fun setView(v: View) = apply { view = v }
        fun setCancelable(c: Boolean) = apply { cancelable = c }
        fun setPositiveButton(t: CharSequence, l: ((android.content.DialogInterface, Int) -> Unit)?) = apply { pos = t.toString() to l }
        fun setNegativeButton(t: CharSequence, l: ((android.content.DialogInterface, Int) -> Unit)?) = apply { neg = t.toString() to l }
        fun setNeutralButton(t: CharSequence, l: ((android.content.DialogInterface, Int) -> Unit)?) = apply { neu = t.toString() to l }

        fun show(): android.app.Dialog {
            var dlg: android.app.Dialog? = null
            fun fire(l: ((android.content.DialogInterface, Int) -> Unit)?, which: Int): Boolean {
                val d = dlg
                if (l != null && d != null) try { l(d, which) } catch (_: Exception) { }
                return true
            }
            val v = view
            val content: View = when {
                v != null -> { restyle(v); v }
                !msg.isNullOrBlank() -> TextView(this@UiActivity).apply {
                    text = msg; textSize = 15.5f; setTextColor(0xFFD5DAE6.toInt()); setLineSpacing(0f, 1.2f)
                    setPadding(dp(4), dp(2), dp(4), dp(4))
                }
                else -> View(this@UiActivity)
            }
            val btns = ArrayList<PanelBtn>()
            neg?.let { (t, l) -> btns.add(PanelBtn(t, 1) { fire(l, android.content.DialogInterface.BUTTON_NEGATIVE) }) }
            neu?.let { (t, l) -> btns.add(PanelBtn(t, 1) { fire(l, android.content.DialogInterface.BUTTON_NEUTRAL) }) }
            pos?.let { (t, l) ->
                val danger = Regex("(?i)^(borrar|eliminar|quitar|delete|remove)").containsMatchIn(t.trim())
                btns.add(PanelBtn(t, if (danger) 2 else 0) { fire(l, android.content.DialogInterface.BUTTON_POSITIVE) })
            }
            if (btns.isEmpty()) btns.add(PanelBtn(tr("Listo", "OK"), 0) { true })
            val d = panelDialog(Emo.strip(title).trim(), if (v != null) msg else null, content, btns)
            dlg = d
            d.setCancelable(cancelable)
            return d
        }

        /** Los cuadros de texto de adentro con el estilo nuevo (redondos, se iluminan al tocarlos). */
        private fun restyle(v: View) {
            if (v is android.widget.EditText) {
                v.setTextColor(TEXT); v.setHintTextColor(SUB)
                if (v.textSize < 15f * resources.displayMetrics.scaledDensity) v.textSize = 15.5f
                v.setPadding(dp(16), dp(13), dp(16), dp(13))
                v.background = GradientDrawable().apply { cornerRadius = dpf(16f); setColor(CARD2); setStroke(dp(1), LINE) }
                val old = v.onFocusChangeListener
                v.setOnFocusChangeListener { x, has ->
                    (x.background as? GradientDrawable)?.setStroke(dp(if (has) 2 else 1), if (has) CYAN else LINE)
                    old?.onFocusChange(x, has)
                }
            } else if (v is android.view.ViewGroup) {
                // El margen de la ventanita gris ya no hace falta (el panel tiene el suyo)
                if (v.paddingLeft >= dp(16) && v.parent == null) v.setPadding(0, v.paddingTop.coerceAtMost(dp(4)), 0, 0)
                for (i in 0 until v.childCount) restyle(v.getChildAt(i))
            }
        }
    }

    // ---- Los nombres para tocar rápido: cada uno con su «x» para quitarlo de la lista
    private val CHIP_HIDDEN = "chip_hidden"
    protected fun chipHidden(p: SharedPreferences): Set<String> = p.getStringSet(CHIP_HIDDEN, emptySet()) ?: emptySet()
    protected fun chipUnhide(p: SharedPreferences, name: String) {
        val cur = chipHidden(p); if (name !in cur) return
        p.edit().putStringSet(CHIP_HIDDEN, cur - name).apply()
    }

    /**
     * Una fila de nombres para tocar. Tocar el nombre lo usa; tocar la «x» lo quita (con su animación).
     * Si es uno de tus sitios guardados, te pregunta si solo lo quitas de la lista o borras el sitio.
     */
    protected fun chipRow(names: List<String>, onPick: (String) -> Unit, onGone: ((String) -> Unit)? = null): View {
        val p = Prefs.get(this)
        val hs = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun vanish(chip: View, n: String) {
            chip.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(170).withEndAction {
                val w0 = chip.width
                val va = android.animation.ValueAnimator.ofInt(w0, 0).setDuration(160)
                va.addUpdateListener { a -> chip.layoutParams = (chip.layoutParams as LinearLayout.LayoutParams).apply { width = a.animatedValue as Int; rightMargin = (dp(8) * a.animatedFraction.let { 1f - it }).toInt() }; chip.requestLayout() }
                va.addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: android.animation.Animator) {
                        row.removeView(chip); onGone?.invoke(n)
                        if (row.childCount == 0) hs.animate().alpha(0f).setDuration(150).withEndAction { hs.visibility = View.GONE }.start()
                    }
                })
                va.start()
            }.start()
        }
        for (n in names) {
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(4), dp(5), dp(4))
                background = GradientDrawable().apply { cornerRadius = dpf(18f); setColor(CARD2); setStroke(dp(1), LINE) }
            }
            val tv = TextView(this).apply { text = n; textSize = 13.5f; setTextColor(TEXT); maxLines = 1; setPadding(0, dp(4), dp(8), dp(4)) }
            val x = TextView(this).apply {
                text = "\u00D7"; textSize = 15f; setTextColor(SUB); gravity = Gravity.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x22FFFFFF) }
                contentDescription = tr("Quitar", "Remove")
            }
            chip.addView(tv); chip.addView(x, LinearLayout.LayoutParams(dp(26), dp(26)))
            chip.setOnClickListener {
                onPick(n)
                chip.animate().scaleX(1.08f).scaleY(1.08f).setDuration(90).withEndAction { chip.animate().scaleX(1f).scaleY(1f).setDuration(120).start() }.start()
            }
            x.setOnClickListener {
                x.animate().rotation(90f).setDuration(160).start()
                val saved = SiteStore.find(p, n)
                if (saved == null) {
                    p.edit().putStringSet(CHIP_HIDDEN, chipHidden(p) + n).apply()
                    vanish(chip, n)
                } else panelDialog(tr("¿Quitar «$n»?", "Remove «$n»?"),
                    tr("Es uno de tus sitios guardados. Puedes quitarlo solo de esta lista, o borrar el sitio (la app ya no lo reconocerá).",
                        "It's one of your saved sites. You can remove it from this list only, or delete the site (the app won't recognize it anymore)."),
                    View(this), listOf(
                        PanelBtn(tr("Cancelar", "Cancel"), 1) { x.animate().rotation(0f).setDuration(160).start(); true },
                        PanelBtn(tr("Solo de la lista", "List only"), 1) { p.edit().putStringSet(CHIP_HIDDEN, chipHidden(p) + n).apply(); vanish(chip, n); true },
                        PanelBtn(tr("Borrar sitio", "Delete site"), 2) {
                            SiteStore.remove(p, n); try { AutoSites.register(this) } catch (_: Throwable) { }
                            vanish(chip, n); true
                        }))
            }
            row.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        }
        hs.addView(row)
        return hs
    }

    /**
     * 📍 El panel bonito para guardar un sitio: el pin animado arriba, el nombre y la dirección.
     * [onSaved] recibe el nombre que le pusiste. [justLog] (opcional) agrega el botón «Solo anotar» (no lo guarda como sitio).
     */
    protected fun saveSitePanel(address: String, lat: Double, lon: Double, kind: String = "site",
                                justLog: (() -> Unit)? = null, onCancel: (() -> Unit)? = null, byAddress: Boolean = false,
                                onSaved: (String) -> Unit): android.app.Dialog {
        val p = Prefs.get(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(PinPulse(this), LinearLayout.LayoutParams(-1, dp(118)))
        fun label(t: String) = TextView(this).apply { text = t; textSize = 13f; setTextColor(SUB); setPadding(dp(4), dp(10), 0, dp(6)) }
        fun field(hintTxt: String, value: String, lines: Int) = android.widget.EditText(this).apply {
            hint = hintTxt; setText(value); textSize = 16.5f; setTextColor(TEXT); setHintTextColor(SUB)
            if (lines == 1) isSingleLine = true else { maxLines = lines; minLines = 1 }
            setPadding(dp(16), dp(13), dp(16), dp(13))
            background = GradientDrawable().apply { cornerRadius = dpf(16f); setColor(CARD2); setStroke(dp(1), LINE) }
            setOnFocusChangeListener { v, has -> (v.background as? GradientDrawable)?.setStroke(dp(if (has) 2 else 1), if (has) CYAN else LINE) }
        }
        box.addView(label(tr("Nombre", "Name")))
        val name = field(if (kind == "start") tr("Ej. Parqueo de la camioneta", "E.g. Truck parking") else tr("Ej. Oficina central, Bodega, Tienda 12", "E.g. Main office, Warehouse, Store 12"),
            if (kind == "start") tr("Parqueo de la camioneta", "Truck parking") else "", 1)
        box.addView(name, LinearLayout.LayoutParams(-1, -2))
        box.addView(label(tr("Dirección", "Address")))
        val addr = field(if (byAddress) tr("Calle, número y ciudad", "Street, number and city") else tr("Dirección", "Address"), address, 4)
        box.addView(addr, LinearLayout.LayoutParams(-1, -2))
        // Nombres para tocar rápido (los que más usas)
        val sugg = listOf(tr("Oficina", "Office"), tr("Bodega", "Warehouse"), tr("Tienda", "Store"), tr("Cliente", "Client"))
        if (kind != "start") {
            val shown = sugg.filter { it !in chipHidden(p) }
            if (shown.isNotEmpty()) box.addView(chipRow(shown, { sg ->
                val cur = name.text.toString().trim()
                val v = if (cur.isEmpty() || sugg.any { cur == it }) sg else cur
                name.setText(v); name.setSelection(v.length); name.requestFocus()
            }), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        var saved = false
        val btns = ArrayList<PanelBtn>()
        btns.add(PanelBtn(tr("Cancelar", "Cancel"), 1) { true })
        if (justLog != null) btns.add(PanelBtn(tr("Solo anotar", "Just log"), 1) { saved = true; justLog(); true })
        btns.add(PanelBtn(tr("Guardar", "Save"), 0) {
            val n = name.text.toString().trim()
            if (n.isEmpty()) {
                toast("Ponle un nombre.", "Give it a name.")
                name.animate().translationX(dpf(8f)).setDuration(60).withEndAction { name.animate().translationX(-dpf(8f)).setDuration(60).withEndAction { name.animate().translationX(0f).setDuration(60).start() }.start() }.start()
                false
            } else if (byAddress) {
                val a = addr.text.toString().trim()
                if (a.isEmpty()) {
                    toast("Escribe la dirección.", "Type the address.")
                    addr.animate().translationX(dpf(8f)).setDuration(60).withEndAction { addr.animate().translationX(-dpf(8f)).setDuration(60).withEndAction { addr.animate().translationX(0f).setDuration(60).start() }.start() }.start()
                    false
                } else {
                    // Busca en el mapa dónde queda esa dirección (para que el GPS lo reconozca)
                    saved = true
                    toast("Buscando la dirección en el mapa…", "Finding the address on the map…")
                    Thread {
                        val f = try { SiteStore.findAddress(this, a) } catch (_: Exception) { null }
                        runOnUiThread {
                            SiteStore.add(p, SiteStore.Site(n, a, f?.latitude ?: 0.0, f?.longitude ?: 0.0, kind = kind))
                            chipUnhide(p, n)
                            try { AutoSites.register(this) } catch (_: Throwable) { }
                            if (f == null) toast("Guardado, pero no encontré la dirección en el mapa. Mejor usa «Guardar donde estoy ahora» cuando estés ahí.",
                                "Saved, but I couldn't find the address on the map. Better use «Save where I am now» when you're there.")
                            onSaved(n)
                        }
                    }.start()
                    true
                }
            } else {
                SiteStore.add(p, SiteStore.Site(n, addr.text.toString().trim(), lat, lon, kind = kind))
                chipUnhide(p, n) // si lo habías quitado de la lista, vuelve a salir
                try { AutoSites.register(this) } catch (_: Throwable) { }
                saved = true
                onSaved(n); true
            }
        })
        val dlg = panelDialog(
            if (byAddress) tr("Agregar sitio", "Add site") else if (kind == "start") tr("Guardar el parqueo", "Save the parking lot") else tr("Guardar sitio", "Save site"),
            if (byAddress) tr("Ponle un nombre y escribe la dirección. La busco en el mapa para que el GPS lo reconozca.", "Give it a name and type the address. I'll find it on the map so GPS recognizes it.")
            else tr("Ponle un nombre fácil para reconocerlo. La próxima vez la app lo reconoce sola.", "Give it an easy name. Next time the app recognizes it by itself."), box, btns)
        dlg.setOnDismissListener { if (!saved) onCancel?.invoke() }
        return dlg
    }

    /** 📍 El pin que rebota con sus ondas de luz (para el panel de guardar sitio). */
    private class PinPulse(ctx: Context) : View(ctx) {
        private val start = android.os.SystemClock.uptimeMillis()
        private val dd = ctx.resources.displayMetrics.density
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55000000 }
        private val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0B1020.toInt() }
        private val path = android.graphics.Path()
        private var shader: LinearGradient? = null
        private var shH = 0f
        override fun onDraw(c: Canvas) {
            val t = (android.os.SystemClock.uptimeMillis() - start) / 1000f
            val cx = width / 2f; val base = height - 18f * dd
            // Ondas que salen del punto
            for (i in 0 until 3) {
                val ph = ((t / 1.8f) + i / 3f) % 1f
                ring.strokeWidth = 2f * dd
                ring.color = android.graphics.Color.argb((150 * (1f - ph)).toInt(), 34, 211, 238)
                c.save(); c.scale(1f, 0.38f, cx, base)
                c.drawCircle(cx, base, 10f * dd + ph * 56f * dd, ring); c.restore()
            }
            // Entrada: cae y rebota; después flota suave
            val drop = (t / 0.7f).coerceIn(0f, 1f)
            val bounce = if (drop < 1f) -(1f - drop) * (1f - drop) * 70f * dd * Math.abs(Math.cos(drop * Math.PI * 1.5)).toFloat() else 0f
            val bob = if (drop >= 1f) (Math.sin((t - 0.7) * 2.6).toFloat() * 4f * dd) - 4f * dd else 0f
            val tip = base + bounce + bob
            val r = 20f * dd
            val top = tip - r * 2.9f
            val ccy = top + r
            c.save(); c.scale(1f, 0.3f, cx, base)
            c.drawCircle(cx, base, r * (0.7f + 0.15f * (1f - (base - tip) / (40f * dd)).coerceIn(0f, 1f)), shade); c.restore()
            path.reset()
            path.moveTo(cx, tip)
            path.cubicTo(cx - r * 0.35f, tip - r * 0.8f, cx - r, ccy + r * 0.75f, cx - r, ccy)
            path.arcTo(android.graphics.RectF(cx - r, top, cx + r, top + 2 * r), 180f, 180f, false)
            path.cubicTo(cx + r, ccy + r * 0.75f, cx + r * 0.35f, tip - r * 0.8f, cx, tip)
            path.close()
            if (shader == null || shH != top) {
                shader = LinearGradient(cx - r, top, cx + r, tip, intArrayOf(0xFF22D3EE.toInt(), 0xFF8B5CF6.toInt()), null, Shader.TileMode.CLAMP); shH = top
            }
            fill.shader = shader
            c.drawPath(path, fill)
            c.drawCircle(cx, ccy, r * 0.4f, hole)
            postInvalidateOnAnimation()
        }
    }

    /**
     * 📍 Anotar a mano una llegada (SITE IN) o salida (SITE OUT) en [day], con el lugar y la hora.
     * El lugar: toca uno de tus sitios, el lugar nuevo de hoy, o escríbelo. La hora: «ahora» o escríbela (2:15pm).
     */
    protected fun askSiteTime(kind: String, day: Long, done: () -> Unit) {
        val p = Prefs.get(this)
        val now = System.currentTimeMillis()
        val isToday = WorkStore.sameDay(day, now)
        val evs = WorkDay.day(p, day)
        // Para la salida: el sitio donde estás (la última llegada sin su salida)
        val openSite = evs.lastOrNull { it.kind == WorkDay.ARRIVE || it.kind == WorkDay.LEAVE }?.takeIf { it.kind == WorkDay.ARRIVE }?.site ?: ""
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun field(hintTxt: String, value: String) = android.widget.EditText(this).apply {
            hint = hintTxt; setText(value); setSelection(text.length); isSingleLine = true
            textSize = 17f; setTextColor(TEXT); setHintTextColor(SUB)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply { cornerRadius = dpf(16f); setColor(CARD2); setStroke(dp(1), CYAN) }
        }
        var dlgRef: android.app.Dialog? = null
        // 📍 Guardar donde estoy ahora: busca el lugar con el GPS y lo anota con la hora de este momento
        if (isToday) {
            val here = TextView(this).apply {
                text = tr("Guardar donde estoy ahora", "Save where I am now")
                textSize = 16f; setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER
                setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
                setPadding(dp(16), dp(14), dp(16), dp(14))
                background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF00B4D8.toInt(), 0xFF7B2FF7.toInt())).apply { cornerRadius = dpf(18f) }
            }
            var busy = false
            here.setOnClickListener {
                if (busy) return@setOnClickListener
                if (!WorkdayCenter.hasLocation(this)) { toast("Primero dale permiso de ubicación a la app.", "First give the app location permission."); return@setOnClickListener }
                busy = true
                here.text = tr("Buscando dónde estás…", "Finding where you are…")
                val pulse = android.animation.ObjectAnimator.ofFloat(here, "alpha", 1f, 0.55f).apply {
                    duration = 600; repeatMode = android.animation.ValueAnimator.REVERSE; repeatCount = android.animation.ValueAnimator.INFINITE; start()
                }
                val at = System.currentTimeMillis()
                fun finish(name: String, lat: Double, lon: Double, full: String) {
                    pulse.cancel(); here.alpha = 1f; busy = false
                    if (name.isEmpty()) {
                        here.text = tr("Guardar donde estoy ahora", "Save where I am now")
                        toast("No pude saber dónde estás. Escribe el nombre del lugar.", "I couldn't tell where you are. Type the place name.")
                        return
                    }
                    val t = WorkDay.addAt(p, kind, name, at)
                    if (full.isNotEmpty() && kind == WorkDay.ARRIVE) {
                        SiteStore.setNew(p, SiteStore.NewPlace(t, name, full, lat, lon)); AutoSites.register(this)
                    }
                    if (kind == WorkDay.ARRIVE) Todos.arrivedAt(this, name)
                    WorkdayCenter.refresh(this)
                    here.text = tr("Guardado", "Saved")
                    here.animate().scaleX(1.06f).scaleY(1.06f).setDuration(120).withEndAction {
                        here.animate().scaleX(1f).scaleY(1f).setDuration(140).withEndAction {
                            try { dlgRef?.dismiss() } catch (_: Exception) { }
                            Toast.makeText(this, WorkDay.plainLabel(kind) + " · " + name + " · " + WorkStore.time(t), Toast.LENGTH_SHORT).show()
                            done()
                        }.start()
                    }.start()
                }
                WorkdayCenter.locate(this) { loc ->
                    if (loc == null) { finish(if (kind == WorkDay.LEAVE) openSite else "", 0.0, 0.0, ""); return@locate }
                    // Primero tus sitios guardados; si sales, el sitio donde estabas; si no, la dirección
                    val s = SiteStore.nearest(p, loc.latitude, loc.longitude)?.name
                        ?: SiteStore.getNew(p)?.takeIf { WorkStore.sameDay(it.time, now) }?.let { n ->
                            val out = FloatArray(1); android.location.Location.distanceBetween(loc.latitude, loc.longitude, n.lat, n.lon, out)
                            if (out[0] < 250f) n.short else null
                        }
                        ?: (if (kind == WorkDay.LEAVE && openSite.isNotEmpty()) openSite else null)
                    if (s != null) { finish(s, loc.latitude, loc.longitude, ""); return@locate }
                    Thread {
                        val full = SiteStore.addressOf(this, loc.latitude, loc.longitude)
                        val short = if (full.isEmpty()) "" else SiteStore.shortAddress(full)
                        runOnUiThread {
                            // 📍 Un lugar que no tienes guardado: sale el panel para guardarlo con su nombre
                            pulse.cancel(); here.alpha = 1f
                            here.text = tr("Guardar donde estoy ahora", "Save where I am now")
                            saveSitePanel(full, loc.latitude, loc.longitude,
                                justLog = { finish(short, loc.latitude, loc.longitude, full) },
                                onCancel = { busy = false }) { n -> finish(n, loc.latitude, loc.longitude, "") }
                        }
                    }.start()
                }
            }
            box.addView(here, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
            box.addView(TextView(this).apply {
                text = tr("O escríbelo tú:", "Or type it yourself:"); textSize = 12.5f; setTextColor(SUB); gravity = Gravity.CENTER
                setPadding(0, 0, 0, dp(10))
            })
        }
        box.addView(TextView(this).apply { text = tr("¿Dónde?", "Where?"); textSize = 13f; setTextColor(SUB); setPadding(dp(4), 0, 0, dp(6)) })
        val place = field(tr("Nombre del lugar", "Place name"), if (kind == WorkDay.LEAVE) openSite else "")
        box.addView(place, LinearLayout.LayoutParams(-1, -2))
        // Los lugares para tocar: el nuevo de hoy (día de servicio), los de hoy y tus sitios guardados
        val names = LinkedHashSet<String>()
        if (kind == WorkDay.LEAVE && openSite.isNotEmpty()) names.add(openSite)
        SiteStore.getNew(p)?.takeIf { WorkStore.sameDay(it.time, day) }?.short?.let { if (it.isNotEmpty()) names.add(it) }
        evs.filter { it.site.isNotEmpty() }.forEach { names.add(it.site) }
        SiteStore.all(p).filter { !it.isStart }.forEach { names.add(it.name) }
        // Los que quitaste con la «x» ya no salen (menos el sitio donde estás ahora, para la salida)
        val hidden = chipHidden(p)
        val shown = names.filter { it !in hidden || (kind == WorkDay.LEAVE && it == openSite) }.take(14)
        if (shown.isNotEmpty()) box.addView(chipRow(shown, { n -> place.setText(n); place.setSelection(n.length) }),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        box.addView(TextView(this).apply { text = tr("¿A qué hora?", "What time?"); textSize = 13f; setTextColor(SUB); setPadding(dp(4), dp(14), 0, dp(6)) })
        val time = field(tr("Ej. 2:15pm", "E.g. 2:15pm"), if (isToday) WorkStore.time(now).lowercase().replace(" ", "") else "")
        time.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        box.addView(time, LinearLayout.LayoutParams(-1, -2))
        box.addView(TextView(this).apply {
            text = tr("Escríbela como quieras: 2:15pm, 215p o 14:15.", "Type it any way: 2:15pm, 215p or 14:15.")
            textSize = 12f; setTextColor(SUB); setPadding(dp(4), dp(6), 0, 0)
        })
        val title = tr("Anotar ", "Log ") + WorkDay.plainLabel(kind)
        dlgRef = panelDialog(title, if (kind == WorkDay.ARRIVE) tr("Llegaste a un lugar: pon dónde y a qué hora.", "You arrived somewhere: enter where and when.")
            else tr("Te fuiste de un lugar: pon de dónde y a qué hora.", "You left a place: enter where from and when."), box, listOf(
            PanelBtn(tr("Cancelar", "Cancel"), 1) { true },
            PanelBtn(tr("Guardar", "Save"), 0) {
                val name = place.text.toString().trim()
                val hm = TimeSetActivity.parse(time.text.toString(), if (isToday) now else day + 86_399_000L)
                when {
                    name.isEmpty() -> { toast("Pon el nombre del lugar.", "Enter the place name."); false }
                    hm == null -> { toast("No entendí la hora. Prueba así: 2:15pm", "I didn't get the time. Try: 2:15pm"); false }
                    else -> {
                        val c = java.util.Calendar.getInstance().apply {
                            timeInMillis = day
                            set(java.util.Calendar.HOUR_OF_DAY, hm.first); set(java.util.Calendar.MINUTE, hm.second)
                            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                        }
                        WorkDay.addAt(p, kind, name, c.timeInMillis)
                        WorkdayCenter.refresh(this)
                        Toast.makeText(this, WorkDay.plainLabel(kind) + " · " + name + " · " + WorkStore.time(c.timeInMillis), Toast.LENGTH_SHORT).show()
                        done()
                        true
                    }
                }
            },
        ))
    }

    /**
     * ✨ Panel bonito (igual que las opciones): tarjeta oscura, título con su rayita de luz que se traza y brilla,
     * una explicación, el contenido y los botones abajo (el principal con el degradado del diamante).
     */
    protected fun panelDialog(title: String, sub: String?, content: View, buttons: List<PanelBtn>): android.app.Dialog {
        val dlg = android.app.Dialog(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(16))
            background = GradientDrawable().apply { setColor(CARD); cornerRadius = dpf(26f); setStroke(dp(1), LINE) }
        }
        box.addView(TextView(this).apply {
            text = title; textSize = 20f; setTextColor(TEXT)
            setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
            setPadding(dp(4), 0, dp(4), dp(4))
        })
        box.addView(LightLine(this), LinearLayout.LayoutParams(dp(120), dp(8)).apply { topMargin = dp(6); bottomMargin = dp(8); leftMargin = dp(4) })
        if (!sub.isNullOrBlank()) box.addView(TextView(this).apply {
            text = sub; textSize = 13f; setTextColor(SUB); setLineSpacing(0f, 1.15f)
            setPadding(dp(4), 0, dp(4), dp(10))
        })
        // El contenido se puede deslizar si no cabe: así los botones de abajo siempre se ven completos
        val maxH = (resources.displayMetrics.heightPixels * 0.62f).toInt()
        val scroll = object : android.widget.ScrollView(this) {
            override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST))
        }
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_NEVER
        scroll.addView(content, android.widget.FrameLayout.LayoutParams(-1, -2))
        box.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        for ((i, b) in buttons.withIndex()) {
            val tv = TextView(this).apply {
                text = b.label; textSize = 15f; gravity = Gravity.CENTER; maxLines = 1
                // La letra se achica sola si el nombre no cabe (nunca sale cortado con «…»)
                setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                minHeight = dp(48)
                setPadding(dp(8), dp(10), dp(8), dp(10))
                setTypeface(Typeface.create("sans-serif-medium", if (b.kind == 0) Typeface.BOLD else Typeface.NORMAL))
                when (b.kind) {
                    0 -> { setTextColor(0xFF0B1020.toInt()); background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(CYAN, VIOLET)).apply { cornerRadius = dpf(22f) } }
                    2 -> { setTextColor(0xFFFCA5A5.toInt()); background = GradientDrawable().apply { cornerRadius = dpf(22f); setStroke(dp(1), 0x66F87171) } }
                    else -> { setTextColor(TEXT); background = GradientDrawable().apply { cornerRadius = dpf(22f); setColor(CARD2); setStroke(dp(1), LINE) } }
                }
                isClickable = true
                setOnClickListener { if (b.act()) try { dlg.dismiss() } catch (_: Exception) { } }
            }
            row.addView(tv, LinearLayout.LayoutParams(0, dp(50), if (b.kind == 0) 1.25f else 1f).apply { if (i > 0) leftMargin = dp(8) })
        }
        box.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        val wrap = android.widget.FrameLayout(this).apply { setPadding(dp(12), dp(20), dp(12), dp(20)); addView(box) }
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dlg.setContentView(wrap)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        dlg.window?.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        dlg.window?.setDimAmount(0.75f)
        // Entra suave (sube un poquito mientras aparece)
        box.alpha = 0f; box.translationY = dpf(18f)
        box.animate().alpha(1f).translationY(0f).setDuration(260L).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        try { dlg.show() } catch (_: Exception) { }
        return dlg
    }

    /**
     * ✨ La rayita de luz debajo del título: al abrir se traza de izquierda a derecha
     * (con una estrellita en la punta) y después un brillo la recorre una y otra vez.
     */
    private class LightLine(ctx: Context) : View(ctx) {
        private val start = android.os.SystemClock.uptimeMillis()
        private val pnt = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { strokeCap = android.graphics.Paint.Cap.ROUND; style = android.graphics.Paint.Style.STROKE }
        private val glow = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val dd = ctx.resources.displayMetrics.density
        override fun onDraw(c: android.graphics.Canvas) {
            val t = (android.os.SystemClock.uptimeMillis() - start).toFloat()
            val y = height / 2f
            val x0 = 2f * dd; val full = width - 4f * dd
            val p = (t / 650f).coerceIn(0f, 1f)
            val e = 1f - (1f - p) * (1f - p) * (1f - p)
            val x1 = x0 + full * e
            pnt.strokeWidth = 3f * dd
            pnt.shader = android.graphics.LinearGradient(x0, 0f, x0 + full, 0f,
                intArrayOf(0xFF22D3EE.toInt(), 0xFF8B5CF6.toInt(), 0xFFF0ABFC.toInt()), null, android.graphics.Shader.TileMode.CLAMP)
            c.drawLine(x0, y, x1, y, pnt)
            pnt.shader = null
            if (p < 1f) {
                // La puntita brillante mientras se traza
                glow.shader = android.graphics.RadialGradient(x1, y, 4f * dd, intArrayOf(0xFFFFFFFF.toInt(), 0x8822D3EE.toInt(), 0x0022D3EE), null, android.graphics.Shader.TileMode.CLAMP)
                c.drawCircle(x1, y, 4f * dd, glow)
            } else {
                // Un brillo blanco que la recorre cada 2.4 s
                // El brillo entra por la izquierda y sale completo por la derecha
                val k = ((t - 650f) % 2400f) / 1300f
                if (k < 1f) {
                    val w = 22f * dd
                    val gx = (x0 - w) + (full + 2f * w) * k
                    pnt.strokeWidth = 3f * dd
                    pnt.shader = android.graphics.LinearGradient(gx - w, 0f, gx + w, 0f,
                        intArrayOf(0x00FFFFFF, 0xEEFFFFFF.toInt(), 0x00FFFFFF), null, android.graphics.Shader.TileMode.CLAMP)
                    val a = maxOf(x0, gx - w); val b = minOf(x0 + full, gx + w)
                    if (b > a) c.drawLine(a, y, b, y, pnt)
                    pnt.shader = null
                }
            }
            glow.shader = null
            postInvalidateOnAnimation()
        }
    }

    protected fun android.app.Dialog.close() { try { if (isShowing) dismiss() } catch (_: Exception) { } }

    protected fun toast(es: String, en: String) = Toast.makeText(this, tr(es, en), Toast.LENGTH_LONG).show()
    protected fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    protected fun dpf(v: Float) = v * resources.displayMetrics.density

    /** Lee el idioma elegido para las pantallas. */
    protected fun loadLang() {
        uiCode = UiTr.screenLang(this)
        en = uiCode != "es"
    }

    companion object {
        const val BG = MainActivity.BG
        const val CARD = MainActivity.CARD
        const val CARD2 = MainActivity.CARD2
        const val LINE = MainActivity.LINE
        const val TEXT = MainActivity.TEXT
        const val SUB = MainActivity.SUB
        const val CYAN = MainActivity.CYAN
        const val VIOLET = MainActivity.VIOLET
    }

    // ---------------------------------------------------------------- Temas

    /** Galería de temas: tarjetas con un mini teclado de cada tema (desliza a los lados). */
    protected fun themeGallery(key: String = Prefs.THEME, label: String = tr("Tema", "Theme"), def: String = "auto", grouped: Boolean = true) {
        val t = TextView(this)
        t.text = label
        t.textSize = 15f
        t.setTextColor(TEXT)
        col.addView(t, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        val cards = ArrayList<ThemeCard>()
        val current = prefs.getString(key, def)
        // Por categorías (Clásicos, Espacio, Naturaleza…), cada una en su fila que se desliza
        val groups = if (grouped) Palette.CATEGORIES.indices.map { ci ->
            Palette.CATEGORIES[ci] to Palette.THEMES.filter { Palette.categoryOf(it.third) == ci }
        }.filter { it.second.isNotEmpty() } else listOf(null to Palette.THEMES)
        for ((cat, themes) in groups) {
            if (cat != null) {
                val h = TextView(this)
                h.text = tr(cat.first, cat.second) + "  ·  " + themes.size
                h.textSize = 13f
                h.setTextColor(SUB)
                h.setTypeface(h.typeface, android.graphics.Typeface.BOLD)
                col.addView(h, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            }
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            for ((id, names, pal) in themes) {
                val c = ThemeCard(this, pal, Emo.stripUi(tr(names.first, names.second)))
                c.chosen = id == current
                c.setOnClickListener {
                    prefs.edit().putString(key, id).apply()
                    cards.forEach { it.chosen = false }
                    c.chosen = true
                }
                cards.add(c)
                row.addView(c, LinearLayout.LayoutParams(dp(104), dp(118)).apply { rightMargin = dp(10) })
            }
            val hs = android.widget.HorizontalScrollView(this)
            hs.isHorizontalScrollBarEnabled = false
            hs.addView(row)
            col.addView(hs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8); bottomMargin = dp(4) })
        }
    }

    /** Círculos de colores para el acento (Enter, botones encendidos…). */
    protected fun accentSwatches() {
        divider()
        val t = TextView(this)
        t.text = tr("Color de los botones (Enter y lo encendido)", "Button color (Enter and what's on)")
        t.textSize = 15f
        t.setTextColor(TEXT)
        col.addView(t, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val dots = ArrayList<Pair<String, View>>()
        val cur = prefs.getString(Prefs.ACCENT, "") ?: ""
        fun paint(sel: String) {
            for ((v, view) in dots) {
                val color = if (v.isEmpty()) LINE else v.toLong(16).toInt()
                view.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (v.isEmpty()) {
                        colors = intArrayOf(CYAN, VIOLET)
                        gradientType = GradientDrawable.SWEEP_GRADIENT
                    } else setColor(color)
                    setStroke(dp(if (v == sel) 3 else 1), if (v == sel) TEXT else LINE)
                }
            }
        }
        val options = listOf("") + Palette.ACCENTS.map { String.format("%08X", it) }
        for (v in options) {
            val dot = View(this)
            dot.setOnClickListener {
                prefs.edit().putString(Prefs.ACCENT, v).apply()
                paint(v)
            }
            dots.add(v to dot)
            row.addView(dot, LinearLayout.LayoutParams(dp(30), dp(30)).apply { rightMargin = dp(10) })
        }
        paint(cur)
        val hs = android.widget.HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(row)
        col.addView(hs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(4) })

    }

    /** Fila de colores para una opción ([key]); el primero (multicolor) = el del tema. */
    protected fun colorSwatches(label: String, key: String, choices: List<String>, help: String, onPick: (() -> Unit)? = null) {
        divider()
        val t = TextView(this)
        t.text = label
        t.textSize = 15f
        t.setTextColor(TEXT)
        col.addView(t, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val dots = ArrayList<Pair<String, View>>()
        val cur = prefs.getString(key, "") ?: ""
        fun paint(sel: String) {
            for ((v, view) in dots) {
                view.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    when (v) {
                        "" -> { colors = intArrayOf(CYAN, VIOLET); gradientType = GradientDrawable.SWEEP_GRADIENT }
                        "rainbow" -> {
                            colors = intArrayOf(0xFFFF1744.toInt(), 0xFFFFC400.toInt(), 0xFF00E676.toInt(), 0xFF00E5FF.toInt(), 0xFF7C4DFF.toInt(), 0xFFFF1744.toInt())
                            gradientType = GradientDrawable.SWEEP_GRADIENT
                        }
                        else -> setColor(v.toLong(16).toInt())
                    }
                    setStroke(dp(if (v == sel) 3 else 1), if (v == sel) TEXT else LINE)
                }
            }
        }
        for (v in listOf("") + choices) {
            val dot = View(this)
            dot.setOnClickListener {
                prefs.edit().putString(key, v).apply()
                paint(v)
                onPick?.invoke()
            }
            dots.add(v to dot)
            row.addView(dot, LinearLayout.LayoutParams(dp(30), dp(30)).apply { rightMargin = dp(10) })
        }
        paint(cur)
        val hs = android.widget.HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(row)
        col.addView(hs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(4) })
        if (help.isNotEmpty()) text(help, 12f, faded = true)
    }

    /** Colores del tema Hacker (teclas y lluvia de código). El último es arcoíris. */
    /** Colores del tema Hacker, dentro de su propia sección (para poder esconderla). */
    protected fun hackerSwatches(): LinearLayout {
        val outer = col
        val section = LinearLayout(this)
        section.orientation = LinearLayout.VERTICAL
        outer.addView(section, LinearLayout.LayoutParams(-1, -2))
        col = section
        divider()
        val t = TextView(this)
        t.text = tr("Color del tema Hacker", "Hacker theme color")
        t.textSize = 15f
        t.setTextColor(TEXT)
        col.addView(t, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val dots = ArrayList<Pair<String, View>>()
        val cur = (prefs.getString(Prefs.HACKER_COLOR, "") ?: "").ifEmpty { Palette.HACKER_COLORS[0] }
        fun paint(sel: String) {
            for ((v, view) in dots) {
                view.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (v == "rainbow") {
                        colors = intArrayOf(0xFFFF1744.toInt(), 0xFFFFC400.toInt(), 0xFF00E676.toInt(), 0xFF00E5FF.toInt(), 0xFF7C4DFF.toInt(), 0xFFFF1744.toInt())
                        gradientType = GradientDrawable.SWEEP_GRADIENT
                    } else setColor(v.toLong(16).toInt())
                    setStroke(dp(if (v == sel) 3 else 1), if (v == sel) TEXT else LINE)
                }
            }
        }
        for (v in Palette.HACKER_COLORS) {
            val dot = View(this)
            dot.setOnClickListener {
                // Elegir un color también pone el tema Hacker, para verlo de una vez
                prefs.edit().putString(Prefs.HACKER_COLOR, v).putString(Prefs.THEME, "hacker").apply()
                paint(v)
            }
            dots.add(v to dot)
            row.addView(dot, LinearLayout.LayoutParams(dp(30), dp(30)).apply { rightMargin = dp(10) })
        }
        paint(cur)
        val hs = android.widget.HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(row)
        col.addView(hs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(4) })
        text(tr("Al elegir un color se pone el tema Hacker. El último es arcoíris 🌈.", "Picking a color switches to the Hacker theme. The last one is rainbow 🌈."), 12f, faded = true)
        col = outer
        return section
    }

    /** La animación que está corriendo en cada sección (para cancelarla si cambias rápido). */
    private val slideAnims = HashMap<View, android.animation.Animator>()

    /** Abre una sección deslizándola hacia abajo (crece suave y aparece). */
    protected fun slideOpen(v: View) {
        if (v.visibility == View.VISIBLE && v.tag != "closing") return
        v.animate().cancel()
        slideAnims.remove(v)?.cancel()
        v.tag = "opening"
        val parentW = (v.parent as? View)?.width ?: 0
        v.measure(View.MeasureSpec.makeMeasureSpec(maxOf(parentW, 1), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val target = v.measuredHeight
        val start = if (v.visibility == View.VISIBLE) v.height else 0
        v.layoutParams = v.layoutParams.apply { height = start }
        v.visibility = View.VISIBLE
        v.alpha = if (start == 0) 0f else v.alpha
        v.translationY = if (start == 0) -dpf(14f) else v.translationY
        val a = android.animation.ValueAnimator.ofInt(start, target)
        a.duration = 380
        a.interpolator = android.view.animation.DecelerateInterpolator(1.8f)
        a.addUpdateListener {
            val h = it.animatedValue as Int
            v.layoutParams = v.layoutParams.apply { height = h }
            val f = it.animatedFraction
            v.alpha = maxOf(v.alpha, f)
            v.translationY = -dpf(14f) * (1f - f)
        }
        a.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (v.tag != "opening") return
                v.layoutParams = v.layoutParams.apply { height = LinearLayout.LayoutParams.WRAP_CONTENT }
                v.alpha = 1f
                v.translationY = 0f
                v.tag = null
            }
        })
        slideAnims[v] = a
        a.start()
    }

    /** Cierra una sección deslizándola hacia arriba y la esconde. */
    protected fun slideClose(v: View) {
        if (v.visibility != View.VISIBLE || v.tag == "closing") return
        slideAnims.remove(v)?.cancel()
        v.tag = "closing"
        val start = v.height
        val a = android.animation.ValueAnimator.ofInt(start, 0)
        a.duration = 280
        a.interpolator = android.view.animation.AccelerateInterpolator(1.4f)
        a.addUpdateListener {
            v.layoutParams = v.layoutParams.apply { height = it.animatedValue as Int }
            val f = it.animatedFraction
            v.alpha = 1f - f
            v.translationY = -dpf(14f) * f
        }
        a.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (v.tag != "closing") return
                v.visibility = View.GONE
                v.layoutParams = v.layoutParams.apply { height = LinearLayout.LayoutParams.WRAP_CONTENT }
                v.translationY = 0f
                v.alpha = 1f
                v.tag = null
            }
        })
        slideAnims[v] = a
        a.start()
    }

    /** Tarjeta con un mini teclado dibujado con los colores del tema. */
    @SuppressLint("ViewConstructor")
    private class ThemeCard(context: Context, private val pal: Palette?, private val name: String) : View(context) {
        var chosen = false
            set(v) { field = v; invalidate() }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        private val dd = resources.displayMetrics.density

        init { isClickable = true }

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val boardH = h - 26 * dd
            r.set(0f, 0f, w, boardH)
            // "Automático": mitad clara, mitad oscura
            val a = pal ?: Palette.DARK
            if (pal == null) {
                p.color = Palette.LIGHT.bg
                c.drawRoundRect(r, 16 * dd, 16 * dd, p)
                c.save()
                c.clipRect(w / 2, 0f, w, boardH)
                p.color = Palette.DARK.bg
                c.drawRoundRect(r, 16 * dd, 16 * dd, p)
                c.restore()
            } else {
                p.shader = LinearGradient(0f, 0f, 0f, boardH, a.bg, a.bg2, Shader.TileMode.CLAMP)
                c.drawRoundRect(r, 16 * dd, 16 * dd, p)
                p.shader = null
            }
            // 3 filas de teclitas
            val pad = 8 * dd
            val gap = 3 * dd
            val rows = 3
            val kh = (boardH - pad * 2 - gap * (rows - 1)) / rows
            for (row in 0 until rows) {
                val n = if (row == 2) 5 else 6
                val kw = (w - pad * 2 - gap * (n - 1)) / n
                for (i in 0 until n) {
                    val left = pad + i * (kw + gap)
                    val top = pad + row * (kh + gap)
                    r.set(left, top, left + kw, top + kh)
                    val half = pal == null && left > w / 2
                    val kp = if (pal == null) (if (half) Palette.DARK else Palette.LIGHT) else a
                    p.color = if (row == 2 && i == n - 1) kp.accent else kp.key
                    c.drawRoundRect(r, 3 * dd, 3 * dd, p)
                }
            }
            if (chosen) {
                p.style = Paint.Style.STROKE
                p.strokeWidth = 3 * dd
                p.shader = LinearGradient(0f, 0f, w, 0f, CYAN, VIOLET, Shader.TileMode.CLAMP)
                r.set(1.5f * dd, 1.5f * dd, w - 1.5f * dd, boardH - 1.5f * dd)
                c.drawRoundRect(r, 15 * dd, 15 * dd, p)
                p.shader = null
                p.style = Paint.Style.FILL
            }
            p.color = if (chosen) TEXT else SUB
            p.textSize = 12.5f * dd
            p.textAlign = Paint.Align.CENTER
            p.typeface = if (chosen) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            c.drawText(name, w / 2, h - 7 * dd, p)
        }
    }

    // ---------------------------------------------------------------- Ayudantes de diseño

    /** Empieza una tarjeta nueva con título e ícono; lo que se agregue después va dentro. */
    /** Palabras extra para el buscador de ajustes (por tarjeta). "-" = no sale en la búsqueda. */
    protected val cardKeywords = HashMap<View, String>()
    /** Sección (del panel Edge) de cada tarjeta; las tarjetas sin sección se ven siempre. */
    protected val cardGroups = HashMap<View, String>()
    protected var cardGroup: String? = null
    protected var activeGroup: String? = null

    protected fun card(title: String, icon: Int, glow: Boolean = false, keywords: String = "") {
        val head = LinearLayout(this)
        head.tag = "cardHead"
        if (keywords.isNotEmpty()) cardKeywords[head] = keywords
        cardGroup?.let { cardGroups[head] = it }
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val iv = IconView(this, icon, 8f)
        iv.isClickable = false
        iv.color = CYAN
        iv.bgColor = BG
        head.addView(iv, LinearLayout.LayoutParams(dp(22), dp(22)))
        val t = TextView(this)
        t.text = title.uppercase()
        t.textSize = 12f
        t.letterSpacing = 0.12f
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
        t.setTextColor(SUB)
        t.setPadding(dp(10), 0, 0, 0)
        head.addView(t)
        root.addView(head, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(28); bottomMargin = dp(10); leftMargin = dp(4) })

        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(16), dp(10), dp(16), dp(14))
        c.background = GradientDrawable().apply {
            setColor(CARD)
            cornerRadius = dpf(22f)
            if (glow) setStroke(dp(1), 0x804FD1FF.toInt()) else setStroke(dp(1), LINE)
        }
        c.tag = "cardBody"
        root.addView(c, LinearLayout.LayoutParams(-1, -2))
        col = c
    }

    /** Todo el texto de una vista (para buscar). */
    private fun allText(v: View, sb: StringBuilder) {
        if (v is TextView) { sb.append(' ').append(v.text); v.hint?.let { sb.append(' ').append(it) } }
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) allText(v.getChildAt(i), sb)
    }

    private fun norm(s: String): String = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")

    /** Muestra solo las tarjetas que tienen lo que buscas. Devuelve cuántas quedaron. */
    protected fun filterCards(query: String): Int {
        val words = norm(query).split(Regex("\\s+")).filter { it.isNotEmpty() }
        var shown = 0
        var i = 0
        while (i < root.childCount) {
            val head = root.getChildAt(i)
            if (head.tag != "cardHead" || i + 1 >= root.childCount) { i++; continue }
            val body = root.getChildAt(i + 1)
            val kw = cardKeywords[head] ?: ""
            val grp = cardGroups[head]
            if (grp == "work" && !prefs.getBoolean(Prefs.WORK_PACK, true)) { head.visibility = View.GONE; body.visibility = View.GONE; i += 2; continue }
            val ok = if (words.isEmpty()) (grp == null || activeGroup == null || grp == activeGroup) else if (kw == "-") false else {
                val sb = StringBuilder(kw)
                allText(head, sb)
                allText(body, sb)
                val hay = norm(sb.toString())
                words.all { hay.contains(it) }
            }
            head.visibility = if (ok) View.VISIBLE else View.GONE
            body.visibility = if (ok) View.VISIBLE else View.GONE
            if (ok) shown++
            i += 2
        }
        return shown
    }

    protected fun subTitle(s: String) {
        val t = TextView(this)
        t.text = s
        t.textSize = 14f
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
        t.setTextColor(CYAN)
        col.addView(t, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
    }

    protected fun text(s: String, size: Float, bold: Boolean = false, faded: Boolean = false): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = size
        t.setTextColor(if (faded) SUB else TEXT)
        t.setLineSpacing(dpf(2f), 1f)
        if (bold) t.setTypeface(t.typeface, Typeface.BOLD)
        col.addView(t, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        return t
    }

    /** Botón en forma de píldora: [primary] = con degradado; si no, solo el borde. */
    protected fun button(label: String, primary: Boolean = false, onClick: () -> Unit): TextView {
        val b = TextView(this)
        b.text = label
        b.textSize = 15f
        b.gravity = Gravity.CENTER
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
        b.setPadding(dp(16), dp(13), dp(16), dp(13))
        b.isClickable = true
        b.setOnClickListener { onClick() }
        if (primary) {
            b.setTextColor(0xFF0B0D12.toInt())
            b.background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x40FFFFFF),
                GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(CYAN, VIOLET)).apply { cornerRadius = dpf(26f) },
                null,
            )
            b.foreground = Shine(dpf(26f)) // ✨ un reflejo de luz que lo cruza de vez en cuando
        } else {
            b.setTextColor(CYAN)
            b.background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x334FD1FF),
                GradientDrawable().apply { setColor(CARD2); cornerRadius = dpf(26f) },
                null,
            )
        }
        // Sin emojis en los botones: el emoji del principio se cambia por un ícono dibujado, junto al texto en el medio
        if (Emo.split(label).first >= 0 || Emo.split(label).second != label) {
            Emo.apply(b, label, if (primary) 0xFF0B0D12.toInt() else CYAN, 17f)
            Emo.center(b, top = false)
        }
        col.addView(b, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        return b
    }

    /** Fila con un texto y un interruptor moderno a la derecha (toda la fila se puede tocar). */
    protected fun switch(label: String, key: String, def: Boolean, help: String? = null) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, dp(12), 0, dp(12))
        val texts = LinearLayout(this)
        texts.orientation = LinearLayout.VERTICAL
        val t = TextView(this)
        t.text = label
        t.textSize = 15f
        t.setTextColor(TEXT)
        texts.addView(t)
        if (help != null) {
            val h = TextView(this)
            h.text = help
            h.textSize = 12f
            h.setTextColor(SUB)
            h.setPadding(0, dp(3), 0, 0)
            texts.addView(h)
        }
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(12) })
        val tg = Toggle(this)
        tg.on = prefs.getBoolean(key, def)
        row.addView(tg, LinearLayout.LayoutParams(dp(48), dp(28)))
        row.setOnClickListener {
            tg.on = !tg.on
            prefs.edit().putBoolean(key, tg.on).apply()
        }
        if (col.childCount > 0) divider()
        col.addView(row, LinearLayout.LayoutParams(-1, -2))
    }

    /** Muchas opciones en píldoras que se deslizan a los lados (la elegida se ilumina). */
    protected fun chips(label: String, key: String, def: String, options: List<Pair<String, String>>) {
        if (col.childCount > 0) divider()
        val t = TextView(this)
        t.text = label
        t.textSize = 15f
        t.setTextColor(TEXT)
        col.addView(t, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val views = ArrayList<Pair<String, TextView>>()
        fun paint(sel: String?) {
            for ((v, tv) in views) {
                val on = v == sel
                tv.setTextColor(if (on) 0xFF0B0D12.toInt() else SUB)
                tv.background = if (on) GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(CYAN, VIOLET)).apply { cornerRadius = dpf(20f) }
                else GradientDrawable().apply { setColor(BG); cornerRadius = dpf(20f) }
            }
        }
        for ((value, name) in options) {
            val o = TextView(this)
            o.text = name
            o.textSize = 14f
            o.gravity = Gravity.CENTER
            o.setPadding(dp(16), dp(9), dp(16), dp(9))
            o.setOnClickListener {
                prefs.edit().putString(key, value).apply()
                paint(value)
            }
            views.add(value to o)
            row.addView(o, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        }
        paint(prefs.getString(key, def))
        val hs = android.widget.HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(row)
        col.addView(hs, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(12) })
    }

    /** Muchas opciones en una cuadrícula de [cols] columnas (la elegida se ilumina). */
    protected fun chipGrid(label: String, key: String, def: String, options: List<Pair<String, String>>, cols: Int = 3) {
        if (col.childCount > 0) divider()
        val t = TextView(this)
        t.text = label
        t.textSize = 15f
        t.setTextColor(TEXT)
        col.addView(t, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val views = ArrayList<Pair<String, TextView>>()
        fun paint(sel: String?) {
            for ((v, tv) in views) {
                val on = v == sel
                tv.setTextColor(if (on) 0xFF0B0D12.toInt() else SUB)
                tv.background = if (on) GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(CYAN, VIOLET)).apply { cornerRadius = dpf(16f) }
                else GradientDrawable().apply { setColor(BG); cornerRadius = dpf(16f) }
            }
        }
        var row: LinearLayout? = null
        for ((i, pair) in options.withIndex()) {
            if (i % cols == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            }
            val (value, name) = pair
            val o = TextView(this)
            o.text = name
            o.textSize = 13f
            o.gravity = Gravity.CENTER
            o.maxLines = 1
            o.setPadding(dp(4), dp(10), dp(4), dp(10))
            o.setOnClickListener {
                prefs.edit().putString(key, value).apply()
                paint(value)
            }
            views.add(value to o)
            row?.addView(o, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        val rest = options.size % cols
        if (rest != 0) repeat(cols - rest) { row?.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { setMargins(dp(3), 0, dp(3), 0) }) }
        paint(prefs.getString(key, def))
        col.addView(View(this), LinearLayout.LayoutParams(-1, dp(10)))
    }

    protected fun divider() {
        val v = View(this)
        v.setBackgroundColor(LINE)
        col.addView(v, LinearLayout.LayoutParams(-1, dp(1)))
    }

    /** Opciones en píldoras, una al lado de la otra (la elegida se ilumina). */
    protected fun segmented(label: String, key: String, def: String, options: List<Pair<String, String>>, onChange: (() -> Unit)? = null) {
        if (col.childCount > 0) divider()
        val t = TextView(this)
        t.text = label
        t.textSize = 15f
        t.setTextColor(TEXT)
        col.addView(t, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.setPadding(dp(4), dp(4), dp(4), dp(4))
        bar.background = GradientDrawable().apply { setColor(BG); cornerRadius = dpf(24f) }
        val views = ArrayList<Pair<String, TextView>>()
        fun paint(sel: String?) {
            for ((v, tv) in views) {
                val on = v == sel
                tv.setTextColor(if (on) 0xFF0B0D12.toInt() else SUB)
                tv.background = if (on) GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(CYAN, VIOLET)).apply { cornerRadius = dpf(20f) } else null
            }
        }
        for ((value, name) in options) {
            val o = TextView(this)
            o.text = name
            o.textSize = 14f
            o.gravity = Gravity.CENTER
            o.setPadding(dp(6), dp(9), dp(6), dp(9))
            o.setOnClickListener {
                val changed = prefs.getString(key, def) != value
                prefs.edit().putString(key, value).apply()
                paint(value)
                if (changed) onChange?.invoke()
            }
            views.add(value to o)
            bar.addView(o, LinearLayout.LayoutParams(0, -2, 1f))
        }
        paint(prefs.getString(key, def))
        col.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(12) })
    }

    /** Interruptor futurista: píldora con degradado cuando está encendido. */
    @SuppressLint("ViewConstructor")
    private class Toggle(context: Context) : View(context) {
        var on = false
            set(v) { field = v; anim = if (v) 1f else 0f; invalidate() }
        private var anim = 0f
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            r.set(0f, 0f, w, h)
            if (on) {
                p.shader = LinearGradient(0f, 0f, w, 0f, CYAN, VIOLET, Shader.TileMode.CLAMP)
            } else {
                p.shader = null
                p.color = LINE
            }
            c.drawRoundRect(r, h / 2, h / 2, p)
            p.shader = null
            val k = h / 2 - h * 0.12f
            val cx = if (on) w - h / 2 else h / 2
            p.color = if (on) 0xFFFFFFFF.toInt() else SUB
            c.drawCircle(cx, h / 2, k, p)
        }
    }
}
