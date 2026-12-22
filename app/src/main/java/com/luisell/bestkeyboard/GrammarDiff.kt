package com.luisell.bestkeyboard

/**
 * ✍️ Compara tu texto con el texto corregido y saca cada arreglo por separado
 * («ka» → «la», «expander» → «expandir»), para que puedas aceptarlos uno por uno.
 */
object GrammarDiff {
    /** Un arreglo: en tu texto, de [start] a [end] (lo que decía: [orig]) se cambia por [rep]. */
    class Edit(val start: Int, val end: Int, val rep: String, val orig: String)

    private val TOKEN = Regex("[\\p{L}\\p{N}'’]+|[^\\s\\p{L}\\p{N}'’]")

    /** Los arreglos entre [a] (tu texto) y [b] (corregido). null si son demasiado distintos para compararlos. */
    fun edits(a: String, b: String): List<Edit>? {
        if (a == b) return emptyList()
        val ta = TOKEN.findAll(a).map { it.range }.toList()
        val tb = TOKEN.findAll(b).map { it.range }.toList()
        if (ta.size > 1500 || tb.size > 1500) return null
        val wa = ta.map { a.substring(it.first, it.last + 1) }
        val wb = tb.map { b.substring(it.first, it.last + 1) }
        val n = wa.size; val m = wb.size
        // Lo que se parece (lo más largo en común), de atrás hacia adelante
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0)
            dp[i][j] = if (wa[i] == wb[j]) dp[i + 1][j + 1] + 1 else maxOf(dp[i + 1][j], dp[i][j + 1])
        val out = ArrayList<Edit>()
        var i = 0; var j = 0
        while (i < n || j < m) {
            if (i < n && j < m && wa[i] == wb[j]) { i++; j++; continue }
            val i0 = i; val j0 = j
            while ((i < n || j < m) && !(i < n && j < m && wa[i] == wb[j])) {
                if (j >= m || (i < n && dp[i + 1][j] >= dp[i][j + 1])) i++ else j++
            }
            // Palabra por palabra: si cambian las mismas cantidades («expander ka» → «expandir la»), cada una va aparte
            if (i - i0 == j - j0 && i - i0 > 1) for (k in 0 until i - i0) out.add(hunk(a, b, ta, tb, i0 + k, i0 + k + 1, j0 + k, j0 + k + 1))
            else out.add(hunk(a, b, ta, tb, i0, i, j0, j))
        }
        return out.filter { it.orig != it.rep }
    }

    private fun hunk(a: String, b: String, ta: List<IntRange>, tb: List<IntRange>, i0: Int, i1: Int, j0: Int, j1: Int): Edit {
        if (i1 == i0) {
            // Se agregó algo (una coma, una palabra): va en el espacio entre dos palabras de tu texto
            val s = if (i0 > 0) ta[i0 - 1].last + 1 else 0
            val e = if (i0 < ta.size) ta[i0].first else a.length
            val bs = if (j0 > 0) tb[j0 - 1].last + 1 else 0
            val be = if (j1 < tb.size) tb[j1].first else b.length
            return Edit(s, e, b.substring(bs, be), a.substring(s, e))
        }
        var s = ta[i0].first
        var e = ta[i1 - 1].last + 1
        if (j1 == j0) {
            // Se quitó algo: también el espacio de antes (para que no queden dos)
            if (s > 0) { while (s > 0 && a[s - 1] == ' ') s-- }
            else while (e < a.length && a[e] == ' ') e++
            return Edit(s, e, "", a.substring(s, e))
        }
        val rep = b.substring(tb[j0].first, tb[j1 - 1].last + 1)
        return Edit(s, e, rep, a.substring(s, e))
    }

    /** Cuántas palabras cambian (para saber si la IA reescribió demasiado). */
    fun changedShare(a: String, edits: List<Edit>): Float {
        val total = TOKEN.findAll(a).count().coerceAtLeast(1)
        val changed = edits.sumOf { e -> TOKEN.findAll(e.orig).count().coerceAtLeast(1) }
        return changed.toFloat() / total
    }

    /**
     * Arma el texto con los arreglos que elegiste ([on]). Devuelve el texto y, para cada arreglo,
     * dónde quedó en el texto nuevo (para pintarlo y poder tocarlo).
     */
    fun build(a: String, edits: List<Edit>, on: BooleanArray): Pair<String, List<IntRange>> {
        val sb = StringBuilder()
        val where = ArrayList<IntRange>()
        var pos = 0
        for ((k, e) in edits.withIndex()) {
            if (e.start < pos) { where.add(IntRange.EMPTY); continue }
            sb.append(a, pos, e.start)
            val t = if (on[k]) e.rep else e.orig
            val st = sb.length
            sb.append(t)
            where.add(st until sb.length)
            pos = e.end
        }
        sb.append(a, pos, a.length)
        return sb.toString() to where
    }
}
