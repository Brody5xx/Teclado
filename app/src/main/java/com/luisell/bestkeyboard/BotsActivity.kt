package com.luisell.bestkeyboard

import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** 🤖 «Mis bots»: crea asistentes con tus propias instrucciones. Salen como pestañas en la Burbuja IA. */
class BotsActivity : UiActivity() {

    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(android.R.style.Theme_Material_NoActionBar)
        super.onCreate(savedInstanceState)
        prefs = Prefs.get(this)
        loadLang()
        window.statusBarColor = BG
        window.navigationBarColor = BG
        val sv = ScrollView(this)
        PanelUi.glowScrollbar(sv)
        sv.setBackgroundColor(BG)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(48))
        }
        col = root
        sv.addView(root)

        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val back = IconView(this, Icons.BACK, 9f)
        back.color = TEXT
        back.setOnClickListener { finish() }
        head.addView(back, LinearLayout.LayoutParams(dp(44), dp(44)))
        val title = TextView(this).apply {
            text = tr("Mis bots", "My bots"); textSize = 28f
            setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD)); setTextColor(TEXT); setPadding(dp(6), 0, 0, 0)
        }
        title.post { title.paint.shader = LinearGradient(0f, 0f, title.width.toFloat(), 0f, CYAN, VIOLET, Shader.TileMode.CLAMP); title.invalidate() }
        head.addView(title)
        head.addView(DiamondView(this), LinearLayout.LayoutParams(dp(26), dp(26)).apply { leftMargin = dp(10) })
        root.addView(head)

        text(tr("Un bot es un asistente con tus instrucciones. Lo escribes una vez («convierte mis notas en un reporte…») y después solo le pasas el texto. " +
                "Cada bot sale como una pestaña en la Burbuja IA.",
            "A bot is an assistant with your instructions. You write them once («turn my notes into a report…») and then just give it the text. " +
                "Each bot shows up as a tab in the AI bubble."), 13f, faded = true)
        button(tr("+  Crear bot", "+  Create bot"), primary = true) { edit(null) }
        card(tr("Tus bots", "Your bots"), Icons.BUBBLE)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(list, LinearLayout.LayoutParams(-1, -2))
        setContentView(sv)
        refresh()
        if (intent?.getBooleanExtra("new", false) == true) root.post { edit(null) }
    }

    private fun refresh() {
        list.removeAllViews()
        val bots = Bots.all(prefs)
        if (bots.isEmpty()) {
            list.addView(TextView(this).apply {
                text = tr("Todavía no tienes bots. Toca «Crear bot».", "You don't have bots yet. Tap «Create bot».")
                textSize = 13f; setTextColor(SUB); setPadding(0, dp(12), 0, dp(6))
            })
            return
        }
        for ((i, b) in bots.withIndex()) {
            if (i > 0) list.addView(View(this).apply { setBackgroundColor(LINE) }, LinearLayout.LayoutParams(-1, dp(1)))
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, dp(10)) }
            val txt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            txt.addView(TextView(this).apply {
                text = b.name; textSize = 16f; setTextColor(TEXT); setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD))
            })
            txt.addView(TextView(this).apply {
                text = b.prompt; textSize = 12.5f; setTextColor(SUB); maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(0, dp(2), 0, 0)
            })
            row.addView(txt, LinearLayout.LayoutParams(0, -2, 1f))
            val ed = IconView(this, Icons.PENCIL, 7f); ed.color = CYAN
            ed.setOnClickListener { edit(b) }
            row.addView(ed, LinearLayout.LayoutParams(dp(40), dp(40)))
            val del = IconView(this, Icons.CLOSE, 6f); del.color = SUB
            del.setOnClickListener {
                PrettyDialog().setTitle(tr("¿Borrar «${b.name}»?", "Delete «${b.name}»?"))
                    .setMessage(tr("Se quita de la Burbuja IA.", "It's removed from the AI bubble."))
                    .setPositiveButton(tr("Borrar", "Delete")) { _, _ -> Bots.remove(prefs, b.id); refresh() }
                    .setNegativeButton(tr("Cancelar", "Cancel"), null).show()
            }
            row.addView(del, LinearLayout.LayoutParams(dp(40), dp(40)))
            row.setOnClickListener { edit(b) }
            // Entra subiendo un poquito, uno después del otro
            row.alpha = 0f; row.translationY = dpf(10f)
            row.animate().alpha(1f).translationY(0f).setStartDelay(40L * i).setDuration(240).start()
            list.addView(row)
        }
    }

    private fun field(hintTxt: String, value: String, lines: Int) = EditText(this).apply {
        hint = hintTxt; setText(value); textSize = 15.5f; setTextColor(TEXT); setHintTextColor(SUB)
        if (lines == 1) isSingleLine = true else { minLines = 3; maxLines = lines }
        gravity = Gravity.TOP or Gravity.START
        setPadding(dp(16), dp(13), dp(16), dp(13))
        background = GradientDrawable().apply { cornerRadius = dpf(16f); setColor(CARD2); setStroke(dp(1), LINE) }
        setOnFocusChangeListener { v, has -> (v.background as? GradientDrawable)?.setStroke(dp(if (has) 2 else 1), if (has) CYAN else LINE) }
    }

    /** Crear ([old] = null) o cambiar un bot. */
    private fun edit(old: Bots.Bot?) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun label(t: String) = TextView(this).apply { text = t; textSize = 13f; setTextColor(SUB); setPadding(dp(4), dp(8), 0, dp(6)) }
        box.addView(label(tr("Nombre", "Name")))
        val name = field(tr("Ej. Reporte de trabajo", "E.g. Work report"), old?.name ?: "", 1)
        box.addView(name, LinearLayout.LayoutParams(-1, -2))
        box.addView(label(tr("¿Qué tiene que hacer?", "What should it do?")))
        val pr = field(tr("Ej. Convierte mis notas en un reporte claro y profesional en inglés…", "E.g. Turn my notes into a clear, professional report…"), old?.prompt ?: "", 8)
        box.addView(pr, LinearLayout.LayoutParams(-1, -2))
        panelDialog(if (old == null) tr("Crear bot", "Create bot") else tr("Cambiar bot", "Edit bot"),
            tr("Escríbele como si le explicaras a una persona qué hacer con el texto que le pases.", "Write it as if you were telling a person what to do with the text you give it."),
            box, listOf(
                PanelBtn(tr("Cancelar", "Cancel"), 1) { true },
                PanelBtn(tr("Guardar", "Save"), 0) {
                    val n = name.text.toString().trim(); val t = pr.text.toString().trim()
                    if (n.isEmpty() || t.isEmpty()) { toast("Escribe el nombre y qué tiene que hacer.", "Type the name and what it should do."); false }
                    else { Bots.put(prefs, Bots.Bot(old?.id ?: Bots.newId(), n.take(30), t.take(2000))); refresh(); true }
                }))
    }
}
