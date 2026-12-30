package com.luisell.bestkeyboard

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * 🤖 Tus bots: asistentes con tus propias instrucciones («convierte mis notas en un reporte de trabajo»…).
 * Salen como pestañas en la Burbuja IA.
 */
object Bots {
    class Bot(val id: String, val name: String, val prompt: String)

    private const val KEY = "bots_v1"

    /** Los de ejemplo (la primera vez). Todo genérico. */
    private fun examples(): List<Bot> = listOf(
        Bot("ej1", L.t("Reporte de trabajo", "Work report"),
            L.t("Convierte mis notas en un reporte de trabajo claro, detallado y profesional en inglés. Ordénalo así: trabajo realizado, materiales usados, problemas encontrados y lo que falta. No inventes datos que no estén en mis notas.",
                "Turn my notes into a clear, detailed and professional work report in English. Order it like this: work done, materials used, problems found and what's left. Don't invent anything that isn't in my notes.")),
        Bot("ej2", L.t("Responder con cortesía", "Polite reply"),
            L.t("Escribe una respuesta corta, amable y profesional a este mensaje, en el mismo idioma del mensaje.",
                "Write a short, friendly and professional reply to this message, in the same language as the message.")),
        Bot("ej3", L.t("Explicar fácil", "Explain simply"),
            L.t("Explícame este texto con palabras muy sencillas, en español, como si fuera la primera vez que lo leo.",
                "Explain this text to me in very simple words, in English, as if I were reading it for the first time.")),
    )

    fun all(p: SharedPreferences): List<Bot> {
        val raw = p.getString(KEY, null) ?: return examples().also { save(p, it) }
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map { a.getJSONObject(it) }.map { Bot(it.optString("id"), it.optString("name"), it.optString("prompt")) }
                .filter { it.id.isNotEmpty() && it.name.isNotBlank() }
        } catch (_: Exception) { emptyList() }
    }

    fun save(p: SharedPreferences, list: List<Bot>) {
        val a = JSONArray()
        for (b in list) a.put(JSONObject().put("id", b.id).put("name", b.name).put("prompt", b.prompt))
        p.edit().putString(KEY, a.toString()).apply()
    }

    fun put(p: SharedPreferences, b: Bot) {
        val l = all(p).toMutableList()
        val i = l.indexOfFirst { it.id == b.id }
        if (i >= 0) l[i] = b else l.add(b)
        save(p, l)
    }

    fun remove(p: SharedPreferences, id: String) = save(p, all(p).filter { it.id != id })

    fun find(p: SharedPreferences, id: String) = all(p).firstOrNull { it.id == id }

    fun newId() = "b" + System.currentTimeMillis().toString(36)

    /** Lo que se le manda a la IA: tus instrucciones y el texto. */
    fun prompt(b: Bot, text: String) =
        b.prompt.trim() + "\n\nReply in plain text without markdown, with ONLY the result (no introductions, no quotes).\n\nText:\n" + text
}
