package com.luisell.bestkeyboard.words

import java.io.File

/**
 * Lo que el teclado aprende de ti: tus palabras (nombres, palabras del trabajo...)
 * y qué palabra sueles escribir después de otra. Se guarda solo en tu teléfono.
 */
class UserData {

    /**
     * [sure] = la confirmaste tú ("+ Mi palabra", tocarla entre comillas, deshacer una corrección).
     * [legacy] = guardada por una versión vieja (se respeta como antes).
     */
    class Entry(var display: String, var count: Int, var sure: Boolean = false, var legacy: Boolean = false, var en: Int = 0, var es: Int = 0,
                var typo: Boolean = false, var day: Int = 0) {
        val fold = TextUtil.fold(display)
        /**
         * Cuenta como palabra tuya: confirmada, o escrita varias veces. Si parece un error de dedo
         * ([typo]: hay una palabra casi igual, como "clmo" ~ "como"), hace falta escribirla más veces.
         */
        val known get() = sure || count >= (if (typo) TYPO_KNOWN else if (legacy) KNOWN else AUTO_KNOWN)
    }

    val words = HashMap<String, Entry>()
    /**
     * 🌍 Cada palabra cuenta cuántas veces la usas en tu idioma 1 (casilla "es") y en tu idioma 2 (casilla "en").
     * Con español e inglés es igual que siempre; con otros idiomas, el motor dice cuál va en cada casilla.
     */
    @Volatile var slotOf: (String?) -> String? = { it }
    /** Cuándo la escribiste por última vez (solo mientras el teclado está abierto; para que lo reciente salga primero). */
    val recent = HashMap<String, Long>()
    val bigrams = HashMap<String, HashMap<String, Int>>()
    /** Las 3 palabras seguidas que escribes ("nos vemos" → "mañana"). Clave: "nos vemos". */
    val trigrams = HashMap<String, HashMap<String, Int>>()
    /** Tus arreglos: escribiste "clmo", lo borraste y pusiste "como" → la próxima vez se corrige solo. */
    val fixes = HashMap<String, Pair<String, Int>>()

    fun addFix(typo: String, fix: String) {
        val k = typo.lowercase()
        val old = fixes[k]
        fixes[k] = fix to (if (old != null && old.first.equals(fix, true)) (old.second + 1).coerceAtMost(1000) else 1)
        if (!isSure(k)) words.remove(k)
        dirty = true
        if (fixes.size > 3000) fixes.entries.minByOrNull { it.value.second }?.let { fixes.remove(it.key) }
    }

    fun fixFor(lower: String): String? = fixes[lower]?.first

    // ---------------------------------------------------------------- 💬 Tus frases completas

    /** Una frase que escribiste: las palabras como las escribiste, cuántas veces y el último día. */
    class Sent(val words: List<String>, var count: Int, var day: Int) {
        /** ⚡ Las mismas palabras en minúsculas, hechas una sola vez (no en cada tecla). */
        val lower: List<String> = words.map { it.lowercase() }
    }
    /** Clave: la frase en minúsculas sin signos («nos vemos mañana a las 7»). */
    val sentences = LinkedHashMap<String, Sent>()

    /** Corta una frase en palabras (sin signos de puntuación; las palabras con apóstrofo o guion se quedan juntas). */
    fun tokens(text: String): List<String> =
        Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}'’-]*").findAll(text).map { it.value.trimEnd('\'', '’', '-') }.filter { it.isNotEmpty() }.toList()

    /** Aprende una frase entera (3 a 30 palabras). Si ya la tenías, cuenta una vez más. */
    fun learnSentence(text: String) {
        val w = tokens(text)
        if (w.size < 3 || w.size > 30) return
        if (w.any { it.lowercase() in blocked }) return
        val key = w.joinToString(" ") { it.lowercase() }
        val old = sentences.remove(key) // se vuelve a poner al final (la más reciente)
        sentences[key] = Sent(w, ((old?.count ?: 0) + 1).coerceAtMost(10000), today())
        dirty = true
        if (sentences.size > MAX_SENTENCES) {
            // Se van las que usaste menos y hace más tiempo
            val drop = sentences.entries.sortedBy { it.value.count * 30 + it.value.day }.take(sentences.size - MAX_SENTENCES * 9 / 10)
            for (e in drop) sentences.remove(e.key)
        }
    }

    /**
     * Lo que sigue según tus frases. [ctx] = las palabras de la frase que estás escribiendo (desde el inicio).
     * Primero las frases que empiezan igual que la tuya; si no hay, las que tienen tus últimas 3+ palabras seguidas.
     * Devuelve las siguientes palabras posibles (la mejor primero) con lo que falta de la frase, o vacío.
     */
    fun continuations(ctx: List<String>): List<Pair<String, List<String>>> {
        if (ctx.isEmpty()) return emptyList()
        val c = ctx.map { it.lowercase() }
        // puntaje por la siguiente palabra (en minúsculas) → (puntaje, el resto de la mejor frase)
        val best = HashMap<String, Pair<Float, List<String>>>()
        fun offer(next: List<String>, score: Float) {
            if (next.isEmpty()) return
            val k = next[0].lowercase()
            if (k in blocked) return
            val old = best[k]
            if (old == null || score > old.first) best[k] = (score + (old?.first ?: 0f) * 0.25f) to next
            else best[k] = (old.first + score * 0.25f) to old.second
        }
        val now = today()
        for ((_, st) in sentences) {
            val w = st.words
            if (w.size <= 1) continue
            val lw = st.lower
            val fresh = 1f + 0.6f / (1 + maxOf(0, now - st.day) / 7)
            // 1) Empieza igual que lo que llevas escrito: es casi seguro la misma frase
            if (lw.size > c.size && lw.subList(0, c.size) == c) {
                offer(w.subList(c.size, w.size), (40f + 6f * c.size + 4f * kotlin.math.ln(1f + st.count)) * fresh)
                continue
            }
            // 2) Tus últimas palabras (3 o más) aparecen seguidas dentro de esta frase
            if (c.size < 3 || c[c.size - 1] !in lw) continue // ⚡ descarte rápido
            val n = minOf(c.size, 6)
            for (k in n downTo 3) {
                val tail = c.subList(c.size - k, c.size)
                var hit = -1
                for (i in 0..lw.size - k - 1) if (lw.subList(i, i + k) == tail) { hit = i + k; break }
                if (hit > 0) { offer(w.subList(hit, w.size), (8f * k + 3f * kotlin.math.ln(1f + st.count)) * fresh); break }
            }
        }
        return best.entries.sortedWith(compareByDescending<Map.Entry<String, Pair<Float, List<String>>>> { it.value.first }.thenBy { it.key })
            .map { it.value.second[0] to it.value.second }
    }

    /**
     * ✍️ «Enseñarle cómo escribo»: aprende de un texto que pegaste (mensajes, reportes que ya escribiste):
     * tus palabras, qué palabra sueles poner después de otra y tus frases completas. Devuelve cuántas palabras leyó.
     */
    fun learnText(text: String, langOf: (String) -> String?): Int {
        var n = 0
        for (part in text.split(Regex("(?<=[.!?\n])"))) {
            val t = part.trim()
            if (t.isEmpty()) continue
            learnSentence(t)
            // Un signo corta la frase (como al escribir)
            for (seg in t.split(Regex("[,;:()\"«»¿¡]"))) {
                val w = tokens(seg).filter { x -> x.none { it.isDigit() } && x.length < 30 }
                for (i in w.indices) {
                    add(w[i], 1, langOf(w[i].lowercase()))
                    n++
                    if (i >= 1) addBigram(w[i - 1], w[i])
                    if (i >= 2) addTrigram(w[i - 2], w[i - 1], w[i])
                }
            }
        }
        return n
    }

    /** Tus frases que más usas (para verlas y borrar las que no quieres). */
    fun topSentences(max: Int): List<Sent> = sentences.values.filter { it.count >= 2 }.sortedByDescending { it.count * 10 + it.day / 30 }.take(max)

    /** Borra una frase guardada. */
    fun forgetSentence(text: String) { if (sentences.remove(tokens(text).joinToString(" ") { it.lowercase() }) != null) dirty = true }
    /** Palabras que borraste de las sugerencias (mantener presionada → Borrar): no vuelven a salir. */
    val blocked = HashSet<String>()
    @Volatile var dirty = false

    fun isBlocked(lower: String): Boolean = lower in blocked

    /** Borra la palabra de lo aprendido y no la vuelve a sugerir nunca. */
    fun block(display: String) {
        val key = display.lowercase()
        words.remove(key)
        recent.remove(key)
        bigrams.remove(key)
        for (m in bigrams.values) m.remove(key)
        trigrams.keys.filter { it.split(' ').contains(key) }.forEach { trigrams.remove(it) }
        for (m in trigrams.values) m.remove(key)
        blocked.add(key)
        dirty = true
    }

    fun unblock(lower: String) { if (blocked.remove(lower)) dirty = true }

    fun count(lower: String): Int = words[lower]?.count ?: 0

    /** Una palabra cuenta como "tuya" cuando la confirmaste o la escribiste 4 veces. */
    fun isKnown(lower: String): Boolean = words[lower]?.known == true

    /** Solo las que confirmaste tú (para la revisión de ortografía a fondo). */
    fun isSure(lower: String): Boolean = words[lower]?.sure == true

    fun entry(lower: String): Entry? = words[lower]

    /** ¿Cuántas veces la escribiste en [lang]? ("es" o "en") */
    fun countIn(lower: String, lang: String): Int {
        val e = words[lower] ?: return 0
        return if (slotOf(lang) == "en") e.en else e.es
    }

    fun add(display: String, amount: Int = 1, lang: String? = null, typo: Boolean = false) {
        val key = display.lowercase()
        if (key in blocked) return
        val e = words[key]
        val sl = slotOf(lang)
        val enAdd = if (sl == "en") amount else 0
        val esAdd = if (sl == "es") amount else 0
        if (e == null) {
            words[key] = Entry(display, amount, en = enAdd, es = esAdd, typo = typo, day = today())
        } else {
            e.count = (e.count + amount).coerceAtMost(100000)
            e.day = today()
            e.en = (e.en + enAdd).coerceAtMost(100000)
            e.es = (e.es + esAdd).coerceAtMost(100000)
            // Si la escribes con una mayúscula especial (ej. "Luisell"), se recuerda así
            if (display != key && e.display == key) words[key] = Entry(display, e.count, e.sure, e.legacy, e.en, e.es, e.typo, e.day)
        }
        recent[key] = System.currentTimeMillis()
        if (recent.size > 400) recent.entries.minByOrNull { it.value }?.let { recent.remove(it.key) }
        dirty = true
        if (words.size > MAX_WORDS) trimWords()
    }

    /** Confirmar una palabra: desde ya no se autocorrige. */
    fun learn(display: String) {
        val key = display.lowercase()
        fixes.remove(key) // la confirmaste tal cual: ya no se cambia
        unblock(key) // la confirmaste tú: vuelve a ser tuya
        val c = count(key)
        if (c < KNOWN) add(display, KNOWN - c) else add(display, 1)
        words[key]?.let { it.sure = true; it.typo = false }
    }

    /** Deshiciste una corrección: no la vuelve a corregir, pero la revisión a fondo sí la revisa. */
    fun learnSoft(display: String) {
        val c = count(display.lowercase())
        if (c < AUTO_KNOWN) add(display, AUTO_KNOWN - c) else add(display, 1)
    }

    fun forget(lower: String) {
        if (words.remove(lower) != null) dirty = true
    }

    fun addBigram(prev: String, next: String) {
        val p = prev.lowercase()
        val n = next.lowercase()
        if (p in blocked || n in blocked) return
        val m = bigrams.getOrPut(p) { HashMap() }
        m[n] = ((m[n] ?: 0) + 1).coerceAtMost(100000)
        dirty = true
        if (bigrams.size > MAX_BIGRAM_KEYS) trimBigrams()
    }

    fun bigramCount(prevLower: String, nextLower: String): Int = bigrams[prevLower]?.get(nextLower) ?: 0

    fun addTrigram(prev2: String, prev: String, next: String) {
        val k = prev2.lowercase() + " " + prev.lowercase()
        val n = next.lowercase()
        if (n in blocked || prev.lowercase() in blocked || prev2.lowercase() in blocked) return
        val m = trigrams.getOrPut(k) { HashMap() }
        m[n] = ((m[n] ?: 0) + 1).coerceAtMost(100000)
        dirty = true
        if (trigrams.size > MAX_TRIGRAM_KEYS) {
            val drop = trigrams.entries.sortedBy { it.value.values.sum() }.take(trigrams.size - MAX_TRIGRAM_KEYS * 9 / 10)
            for (e in drop) trigrams.remove(e.key)
        }
    }

    fun trigramCount(ctxLower: String, nextLower: String): Int = trigrams[ctxLower]?.get(nextLower) ?: 0

    fun clear() {
        blocked.clear()
        trigrams.clear()
        sentences.clear()
        fixes.clear()
        words.clear()
        bigrams.clear()
        dirty = true
    }

    private fun trimWords() {
        val drop = words.entries.sortedBy { it.value.count }.take(words.size - MAX_WORDS * 9 / 10)
        for (e in drop) words.remove(e.key)
    }

    private fun trimBigrams() {
        val drop = bigrams.entries.sortedBy { it.value.values.sum() }.take(bigrams.size - MAX_BIGRAM_KEYS * 9 / 10)
        for (e in drop) bigrams.remove(e.key)
    }

    // ---------------------------------------------------------------- Guardar / cargar

    /** Copia el contenido a texto (se llama en el hilo principal, se escribe en otro hilo). */
    fun snapshot(): String {
        val sb = StringBuilder()
        for ((_, e) in words) {
            sb.append("w\t").append(e.display).append('\t').append(e.count).append('\t')
                .append(if (e.sure) "1" else if (e.legacy) "L" else if (e.typo) "T" else "0").append('\t').append(e.en).append('\t').append(e.es)
                .append('\t').append(recent[e.display.lowercase()] ?: 0L).append('\t').append(e.day).append('\n')
        }
        for ((p, m) in bigrams) for ((n, c) in m) {
            sb.append("b\t").append(p).append('\t').append(n).append('\t').append(c).append('\n')
        }
        for ((p, m) in trigrams) for ((n, c) in m) {
            sb.append("t\t").append(p).append('\t').append(n).append('\t').append(c).append('\n')
        }
        for (x in blocked) sb.append("x\t").append(x).append('\n')
        for ((_, st) in sentences) sb.append("s\t").append(st.words.joinToString(" ")).append('\t').append(st.count).append('\t').append(st.day).append('\n')
        for ((k, v) in fixes) sb.append("f\t").append(k).append('\t').append(v.first).append('\t').append(v.second).append('\n')
        return sb.toString()
    }

    fun load(file: File) {
        if (!file.exists()) return
        file.forEachLine(Charsets.UTF_8) { line ->
            val p = line.split('\t')
            when {
                (p.size in 3..8) && p[0] == "w" -> {
                    val c = p[2].toIntOrNull() ?: return@forEachLine
                    val flag = if (p.size >= 4) p[3] else "L" // versión vieja: se respeta como antes
                    val en = if (p.size >= 5) (p[4].toIntOrNull() ?: 0) else 0
                    val es = if (p.size >= 6) (p[5].toIntOrNull() ?: 0) else 0
                    // Día en que la usaste por última vez (las viejas sin día cuentan como de hoy)
                    val day = if (p.size >= 8) (p[7].toIntOrNull() ?: today()) else today()
                    words[p[1].lowercase()] = Entry(p[1], c, sure = flag == "1", legacy = flag == "L", en = en, es = es, typo = flag == "T", day = day)
                    // Cuándo la escribiste por última vez (así lo reciente sigue saliendo primero después de actualizar)
                    val t = if (p.size >= 7) (p[6].toLongOrNull() ?: 0L) else 0L
                    if (t > 0) recent[p[1].lowercase()] = t
                }
                p.size == 2 && p[0] == "x" -> blocked.add(p[1])
                p.size == 4 && p[0] == "s" -> {
                    val w = p[1].split(' ').filter { it.isNotEmpty() }
                    if (w.size >= 2) sentences[w.joinToString(" ") { it.lowercase() }] = Sent(w, p[2].toIntOrNull() ?: 1, p[3].toIntOrNull() ?: today())
                }
                p.size == 4 && p[0] == "f" -> fixes[p[1]] = p[2] to (p[3].toIntOrNull() ?: 1)
                p.size == 4 && p[0] == "t" -> {
                    val c = p[3].toIntOrNull() ?: return@forEachLine
                    trigrams.getOrPut(p[1]) { HashMap() }[p[2]] = c
                }
                p.size == 4 && p[0] == "b" -> {
                    val c = p[3].toIntOrNull() ?: return@forEachLine
                    bigrams.getOrPut(p[1]) { HashMap() }[p[2]] = c
                }
            }
        }
        if (recent.size > 400) {
            val keep = recent.entries.sortedByDescending { it.value }.take(400).map { it.key to it.value }
            recent.clear(); for ((k, v) in keep) recent[k] = v
        }
    }

    companion object {
        /** Hoy, contado en días (para saber qué tan vieja es una palabra). */
        fun today(): Int = (System.currentTimeMillis() / 86_400_000L).toInt()
        const val KNOWN = 2
        /** Palabras que no están en el diccionario: con escribirlas 2 veces ya las aprende sola. */
        const val AUTO_KNOWN = 2
        /** Las que parecen error de dedo ("clmo", "actulizo"): hay que escribirlas 4 veces. */
        const val TYPO_KNOWN = 4
        const val MAX_WORDS = 20000
        const val MAX_BIGRAM_KEYS = 15000
        const val MAX_TRIGRAM_KEYS = 15000
        const val MAX_SENTENCES = 1500
    }
}
