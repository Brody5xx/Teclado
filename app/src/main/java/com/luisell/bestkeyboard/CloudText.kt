package com.luisell.bestkeyboard

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Ayudas con internet (solo cuando tú tocas el botón):
 *  - Corregir gramática: LanguageTool (gratis, sin cuenta).
 *  - Reescribir formal: Google Gemini con tu clave gratis (si el teléfono no trae la IA de Google).
 */
object CloudText {
    // Varios a la vez: si una pregunta se tarda, las demás no se quedan esperando en fila
    private val io = Executors.newCachedThreadPool()
    private val main = Handler(Looper.getMainLooper())

    /** Resultado de la gramática: tu texto y cada arreglo por separado (para aceptarlos uno por uno). */
    class Fixed(val original: String, val edits: List<GrammarDiff.Edit>) {
        val count get() = edits.size
    }

    private fun post(url: String, body: String, contentType: String, headers: Map<String, String> = emptyMap(), readMs: Int = 15000): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 10000
            c.readTimeout = readMs
            c.doOutput = true
            c.setRequestProperty("Content-Type", contentType)
            for ((k, v) in headers) c.setRequestProperty(k, v)
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw HttpError(code, text)
            return text
        } finally {
            c.disconnect()
        }
    }

    class HttpError(val code: Int, val body: String) : Exception("HTTP $code")

    private fun noInternet() = L.t("No hay internet. Conéctate e inténtalo otra vez.", "No internet. Connect and try again.")

    // ---------------------------------------------------------------- Gramática (LanguageTool)

    /** Revisa la gramática y ortografía de [text] (español o inglés, lo detecta solo). */
    fun grammar(text: String, lang: String, done: (Fixed?, String?) -> Unit) {
        io.execute {
            // 1) 🌸 La IA lee TODO tu texto (entiende de qué hablas) y corrige solo lo que está mal
            val ai = try { grammarAi(text, lang) } catch (_: Exception) { null }
            if (ai != null) { main.post { done(ai, null); try { onSuccess?.invoke() } catch (_: Throwable) { } }; return@execute }
            // 2) Si la IA no contesta: LanguageTool (en tu idioma, sin adivinar)
            try {
                val language = if (lang == "en") "en-US" else if (lang == "es") "es" else "auto"
                val body = "text=" + URLEncoder.encode(text, "UTF-8") + "&language=" + language +
                    (if (language == "auto") "&preferredLanguages=es,en" else "") + "&motherTongue=es"
                val json = JSONObject(post("https://api.languagetool.org/v2/check", body, "application/x-www-form-urlencoded"))
                val matches = json.optJSONArray("matches") ?: JSONArray()
                val list = ArrayList<GrammarDiff.Edit>()
                for (i in 0 until matches.length()) {
                    val m = matches.getJSONObject(i)
                    val reps = m.optJSONArray("replacements") ?: continue
                    if (reps.length() == 0) continue
                    val rep = reps.getJSONObject(0).optString("value")
                    val off = m.optInt("offset", -1)
                    val len = m.optInt("length", 0)
                    if (off < 0 || off + len > text.length) continue
                    list.add(GrammarDiff.Edit(off, off + len, rep, text.substring(off, off + len)))
                }
                list.sortBy { it.start }
                val keep = ArrayList<GrammarDiff.Edit>()
                var lastEnd = -1
                for (m in list) if (m.start >= lastEnd && m.rep != m.orig) { keep.add(m); lastEnd = m.end }
                val r = Fixed(text, keep)
                main.post { done(r, null); try { onSuccess?.invoke() } catch (_: Throwable) { } }
            } catch (e: HttpError) {
                val msg = if (e.code == 429) L.t("Demasiadas revisiones seguidas. Espera un minuto.", "Too many checks in a row. Wait a minute.")
                else L.t("El servicio de gramática no respondió. Inténtalo otra vez.", "The grammar service didn't respond. Try again.")
                main.post { done(null, msg) }
            } catch (e: Exception) {
                main.post { done(null, noInternet()) }
            }
        }
    }

    /** La corrección con la IA: devuelve los arreglos, o null si no contestó o cambió demasiado. */
    private fun grammarAi(text: String, lang: String): Fixed? {
        if (text.length > 4000) return null
        val prompt = if (lang == "en")
            "You are a careful spelling and grammar corrector. First read the WHOLE text to understand what the writer is talking about. " +
            "Then fix only real mistakes: misspelled or mistyped words (pick the word the writer meant from the context), wrong verb forms, " +
            "agreement, accents, capitalization at the start of sentences and clearly needed punctuation. " +
            "Do NOT change words that are already correct, do not change the style or the order, do not add or remove ideas, do not translate. " +
            "If the text mixes English and Spanish, keep it mixed. Reply with ONLY the full corrected text, no quotes and no explanations.\n\nText:\n" + text
        else
            "Eres un corrector cuidadoso de ortografía y gramática. Primero lee TODO el texto para entender de qué está hablando la persona. " +
            "Después corrige solo los errores reales: palabras mal escritas o con una letra equivocada (elige la palabra que quiso escribir según el contexto), " +
            "verbos mal conjugados o en la forma equivocada (por ejemplo, después de «es» o «para» va el infinitivo), concordancia, acentos (qué/que, más/mas, él/el…), " +
            "mayúscula al empezar una oración y la puntuación que de verdad hace falta. " +
            "NO cambies palabras que ya están bien, no cambies el estilo ni el orden, no agregues ni quites ideas y no traduzcas. " +
            "Si el texto mezcla español e inglés, déjalo así. Responde SOLO con el texto corregido completo, sin comillas y sin explicaciones.\n\nTexto:\n" + text
        var out = pollinations(prompt, System.currentTimeMillis() + 25_000L)?.trim() ?: return null
        out = out.removeSurrounding("\"").removeSurrounding("“", "”").removeSurrounding("«", "»").trim()
        out = out.replace(Regex("^(Texto corregido|Corrected text|Texto|Text)\\s*:\\s*", RegexOption.IGNORE_CASE), "")
        if (out.isEmpty()) return null
        // Que no se haya inventado otro texto
        val ratio = out.length.toFloat() / text.length.coerceAtLeast(1)
        if (ratio < 0.7f || ratio > 1.4f) return null
        // Si no tenías punto al final, no se agrega (es un mensaje, no una carta)
        val t0 = text.trimEnd()
        if (!t0.endsWith(".") && out.endsWith(".") && !out.endsWith("...")) out = out.dropLast(1)
        // Los espacios del final como estaban
        out = out.trimEnd() + text.substring(t0.length)
        val edits = GrammarDiff.edits(text, out) ?: return null
        if (edits.isNotEmpty() && GrammarDiff.changedShare(text, edits) > 0.45f) return null
        return Fixed(text, edits)
    }

    // ---------------------------------------------------------------- Reescribir formal (Gemini)

    /** Modelos de Gemini a probar, en orden (si uno está ocupado o ya no existe, se usa el siguiente). */
    private val MODELS = listOf(
        "gemini-flash-latest", "gemini-2.5-flash", "gemini-flash-lite-latest", "gemini-2.5-flash-lite", "gemini-2.0-flash",
    )

    /** Saca el mensaje de error que manda Google (para mostrarlo si nada funciona). */
    private fun googleMessage(body: String): String = try {
        JSONObject(body).optJSONObject("error")?.optString("message").orEmpty().take(140)
    } catch (_: Exception) { "" }

    /** Se llama cuando la IA terminó bien (el teclado lo usa para el destello de luz). */
    @JvmStatic var onSuccess: (() -> Unit)? = null

    /** Reescribe [text] formal y profesional con Google Gemini usando la clave gratis [key]. */
    fun formal(text: String, key: String, done: (List<String>?, String?) -> Unit) {
        val prompt = "Reescribe el siguiente texto con un tono formal y profesional, corrigiendo la " +
            "ortografía y la gramática. Mantén el mismo idioma del texto y el mismo significado; no " +
            "agregues información nueva. Responde SOLO con el texto reescrito, sin comillas, sin " +
            "títulos y sin explicaciones.\n\nTexto:\n" + text
        ask(prompt, key) { list, err -> done(list?.map { it.trim('"', '“', '”') }, err) }
    }

    /** Le pregunta a Google Gemini ([prompt]) con tu clave; prueba varios modelos si uno falla. */
    // ---------------------------------------------------------------- Pollinations (respaldo gratis, sin clave)

    /**
     * 🌸 La IA gratis que usa Best Notes (Pollinations, modelo de OpenAI): no necesita clave.
     * Se usa si no tienes clave de Gemini o si Gemini no contesta. (Llamar en segundo plano.)
     */
    @Volatile private var lastAsk = 0L
    /** Cada pedido nuevo tiene su número: si tocas otra vez, el viejo deja de intentar (ya no se hace fila). */
    private val askSeq = java.util.concurrent.atomic.AtomicInteger(0)

    private fun getText(url: String, readMs: Int): String? {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000; c.readTimeout = readMs
        try {
            if (c.responseCode !in 200..299) return null
            val t = c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
            return t.ifEmpty { null }
        } finally { c.disconnect() }
    }

    /** ¿Es un aviso o un error del servidor (y no una respuesta de verdad)? */
    fun looksLikeError(t: String): Boolean {
        val x = t.trim()
        if (x.isEmpty()) return true
        if (x.startsWith("{") || x.startsWith("<")) return true // JSON de error o una página web
        val low = x.lowercase()
        return low.contains("api key") || low.contains("enter.pollinations") || low.contains("pollinations.ai") ||
            low.contains("rate limit") || low.contains("too many requests") || low.contains("deprecat") || low.contains("unauthorized")
    }

    /** 🫧 Pregunta a la IA gratis (Pollinations) y espera hasta [ms]. Llamar en segundo plano. */
    fun askFree(prompt: String, ms: Long = 45_000L): String? = pollinations(prompt, System.currentTimeMillis() + ms)

    /** La dirección de siempre (como Best Notes): pregunta y devuelve el texto de la respuesta. */
    fun quickAsk(prompt: String, readMs: Int): String? {
        val seed = (Math.random() * 1_000_000).toInt()
        val body = JSONObject().put("model", "openai").put("seed", seed).put("private", true).put("referrer", "misnotas")
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        val out = JSONObject(post("https://text.pollinations.ai/openai", body.toString(), "application/json", readMs = readMs))
        val t = out.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")?.trim()
        return t?.takeIf { !looksLikeError(it) }
    }

    /**
     * 🌸 La IA gratis de Pollinations (la de Best Notes). Primero la dirección de siempre (text.pollinations.ai),
     * que contesta sin clave; si falla, la misma por GET. (La dirección nueva, gen.pollinations.ai, ahora pide clave.)
     * Hasta 3 vueltas, esperando un poco entre una y otra. Un aviso o error del servidor nunca cuenta como respuesta.
     */
    private fun pollinations(prompt: String, until: Long): String? {
        val my = askSeq.incrementAndGet()
        val waits = longArrayOf(0L, 2500L, 5000L)
        val enc = java.net.URLEncoder.encode(prompt, "UTF-8").replace("+", "%20")
        for (w in waits) {
            if (w > 0) try { Thread.sleep(w) } catch (_: Exception) { }
            if (System.currentTimeMillis() > until || askSeq.get() != my) return null
            val since = System.currentTimeMillis() - lastAsk
            if (since < 1200L) try { Thread.sleep(1200L - since) } catch (_: Exception) { }
            lastAsk = System.currentTimeMillis()
            // 1) La de siempre (POST)
            try { quickAsk(prompt, 30000)?.let { return it } } catch (_: Exception) { }
            if (System.currentTimeMillis() > until || askSeq.get() != my) return null
            // 2) La misma por GET
            if (prompt.length <= 5000) try {
                val seed = (Math.random() * 1_000_000).toInt()
                getText("https://text.pollinations.ai/$enc?model=openai&private=true&referrer=misnotas&seed=$seed", 30000)
                    ?.takeIf { !looksLikeError(it) }?.let { return it }
            } catch (_: Exception) { }
        }
        return null
    }

    /** El último modelo que funcionó: se prueba primero (así responde más rápido). */
    @Volatile private var goodModel: String? = null

    /** Los modelos que TU clave puede usar (Google les cambia el nombre cada tanto: así nunca da 404). */
    @Volatile private var listedModels: List<String>? = null
    @Volatile private var listedFor: String? = null

    private fun availableModels(key: String): List<String> {
        if (listedFor == key) listedModels?.let { return it }
        val out = ArrayList<String>()
        try {
            var page: String? = null
            var rounds = 0
            do {
                val url = "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200" + (page?.let { "&pageToken=$it" } ?: "")
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 6000; c.readTimeout = 8000
                c.setRequestProperty("x-goog-api-key", key.trim())
                try {
                    if (c.responseCode !in 200..299) break
                    val j = JSONObject(c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                    val arr = j.optJSONArray("models") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val m = arr.optJSONObject(i) ?: continue
                        val name = m.optString("name").removePrefix("models/")
                        val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
                        if (!methods.contains("generateContent") || !name.contains("gemini")) continue
                        if (BAD_MODEL.any { name.contains(it) }) continue
                        out.add(name)
                    }
                    page = j.optString("nextPageToken").ifEmpty { null }
                } finally { c.disconnect() }
            } while (page != null && ++rounds < 3)
        } catch (_: Exception) { }
        // Primero los rápidos ("flash"), los más nuevos arriba
        fun rank(n: String) = when {
            n.contains("flash") && !n.contains("lite") && n.contains("latest") -> 0
            n.contains("flash") && !n.contains("lite") -> 1
            n.contains("flash-lite") || n.contains("flash") -> 2
            n.contains("pro") -> 3
            else -> 4
        }
        val sorted = out.distinct().sortedWith(compareBy<String> { rank(it) }.thenByDescending { it })
        if (sorted.isNotEmpty()) { listedModels = sorted; listedFor = key }
        return sorted
    }

    private val BAD_MODEL = listOf("image", "tts", "audio", "live", "embedding", "vision", "native", "robotics", "computer-use", "learnlm", "aqa")

    fun ask(prompt: String, key: String, doneIn: (List<String>?, String?) -> Unit) {
        // ⏱️ Pase lo que pase, a los 25 segundos se contesta algo (así nunca se queda «pensando»)
        val finished = java.util.concurrent.atomic.AtomicBoolean(false)
        val done: (List<String>?, String?) -> Unit = { l, e -> if (finished.compareAndSet(false, true)) doneIn(l, e) }
        main.postDelayed({
            done(null, L.t("La IA no contestó a tiempo. Revisa que tengas internet e inténtalo otra vez.",
                "The AI didn't answer in time. Check your internet and try again."))
        }, 90_000L)
        io.execute {
            // 🌸 Siempre la IA gratis de Best Notes (sin Gemini, sin clave)
            if (true) {
                val p = pollinations(prompt, System.currentTimeMillis() + 85_000L)
                main.post {
                    if (p != null) { val first = !finished.get(); done(listOf(p), null); if (first) try { onSuccess?.invoke() } catch (_: Throwable) { } }
                    else done(null, L.t("La IA no contestó. Revisa tu internet e inténtalo otra vez.", "The AI didn't answer. Check your internet and try again."))
                }
                return@execute
            }
            fun req(thinkOff: Boolean): String {
                val gen = JSONObject().put("temperature", 0.4)
                // Sin "pensar" largo: responde en segundos en vez de quedarse pensando
                if (thinkOff) gen.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                return JSONObject().put(
                    "contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))),
                ).put("generationConfig", gen).toString()
            }
            var lastError: HttpError? = null
            var network = false
            var timedOut = false
            val deadline = System.currentTimeMillis() + 15_000L
            val order = (listOfNotNull(goodModel) + availableModels(key).take(6) + MODELS).distinct()
            var keyBad: HttpError? = null
            models@ for (model in order) {
                if (finished.get() || System.currentTimeMillis() > deadline) { timedOut = true; break }
                var thinkOff = true
                // Dos intentos por modelo si Google dice que está ocupado (503)
                var attempt = 0
                while (attempt < 2) {
                    if (System.currentTimeMillis() > deadline) { timedOut = true; break }
                    try {
                        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
                        val out = JSONObject(post(url, req(thinkOff), "application/json", mapOf("x-goog-api-key" to key.trim())))
                        val parts = out.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                        val sb = StringBuilder()
                        if (parts != null) for (i in 0 until parts.length()) {
                            val p = parts.optJSONObject(i) ?: continue
                            if (p.optBoolean("thought", false)) continue // "pensamientos" del modelo, no van
                            sb.append(p.optString("text"))
                        }
                        val result = sb.toString().trim()
                        if (result.isNotEmpty()) {
                            goodModel = model
                            main.post { val first = !finished.get(); done(listOf(result), null); if (first) try { onSuccess?.invoke() } catch (_: Throwable) { } }
                            return@execute
                        }
                        break // respuesta vacía: probar el siguiente modelo
                    } catch (e: HttpError) {
                        lastError = e
                        when (e.code) {
                            // Clave mala o no permitida: no tiene caso probar otro modelo
                            401, 403 -> { keyBad = e; break@models }
                            400 -> if (e.body.contains("API key", true) || e.body.contains("API_KEY", true)) {
                                keyBad = e; break@models
                            } else if (thinkOff && e.body.contains("think", true)) {
                                thinkOff = false; continue // este modelo no deja apagar el "pensar": otra vez sin eso
                            } else break
                            503, 500 -> if (attempt == 0) { Thread.sleep(1200); attempt++; continue } else break
                            else -> break // 404 (modelo ya no existe), 429 (límite de ese modelo)...
                        }
                    } catch (e: java.net.SocketTimeoutException) {
                        timedOut = true
                        break // se tardó mucho: probar el siguiente
                    } catch (e: Exception) {
                        network = true
                        break
                    }
                }
            }
            // 🌸 Gemini no pudo: se le pregunta a la IA gratis (Pollinations), como en Best Notes
            if (!finished.get()) {
                val p = pollinations(prompt, System.currentTimeMillis() + 28_000L)
                if (p != null) {
                    main.post { val first = !finished.get(); done(listOf(p), null); if (first) try { onSuccess?.invoke() } catch (_: Throwable) { } }
                    return@execute
                }
            }
            keyBad?.let { kb -> main.post { done(null, keyProblem(kb)) }; return@execute }
            if (timedOut && lastError == null) {
                main.post { done(null, L.t("La IA se tardó mucho en contestar. Revisa tu internet e inténtalo otra vez.",
                    "The AI took too long to answer. Check your internet and try again.")) }
                return@execute
            }
            val err = lastError
            val msg = when {
                err == null && network -> noInternet()
                err?.code == 429 -> L.t("Llegaste al límite gratis de Gemini por ahora. Espera un rato.", "You reached Gemini's free limit for now. Wait a while.")
                err != null -> L.t("Gemini no respondió (error ${err.code}). ", "Gemini didn't respond (error ${err.code}). ") + googleMessage(err.body)
                else -> L.t("La IA no dio respuesta. Inténtalo otra vez.", "The AI gave no answer. Try again.")
            }
            main.post { done(null, msg) }
        }
    }

    private fun keyProblem(e: HttpError): String {
        val g = googleMessage(e.body)
        return L.t("La clave de Gemini no funciona. Revísala en los ajustes del teclado.", "The Gemini key doesn't work. Check it in the keyboard settings.") +
            (if (g.isNotEmpty()) " ($g)" else "")
    }
}
