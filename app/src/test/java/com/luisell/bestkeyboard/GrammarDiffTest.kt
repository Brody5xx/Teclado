package com.luisell.bestkeyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class GrammarDiffTest {
    private val a = "Ahora lo que hay que arreglar es expander ka gramática en español porque no sabe de que estoy hablando"
    private val b = "Ahora lo que hay que arreglar es expandir la gramática en español, porque no sabe de qué estoy hablando"

    @Test fun eachFixSeparate() {
        val e = GrammarDiff.edits(a, b)
        assertNotNull(e)
        // expander → expandir, ka → la, la coma, y qué (cada uno aparte)
        val pairs = e!!.map { it.orig.trim() to it.rep.trim() }
        assertEquals(listOf("expander" to "expandir", "ka" to "la", "" to ",", "que" to "qué"), pairs)
    }

    @Test fun allOnGivesCorrected() {
        val e = GrammarDiff.edits(a, b)!!
        assertEquals(b, GrammarDiff.build(a, e, BooleanArray(e.size) { true }).first)
        assertEquals(a, GrammarDiff.build(a, e, BooleanArray(e.size) { false }).first)
    }

    @Test fun oneByOne() {
        val e = GrammarDiff.edits(a, b)!!
        val on = BooleanArray(e.size) { true }; on[2] = false // sin la coma
        assertEquals("Ahora lo que hay que arreglar es expandir la gramática en español porque no sabe de qué estoy hablando",
            GrammarDiff.build(a, e, on).first)
    }

    @Test fun deletion() {
        val x = "Yo yo quiero ir"
        val y = "Yo quiero ir"
        val e = GrammarDiff.edits(x, y)!!
        assertEquals(1, e.size)
        assertEquals(y, GrammarDiff.build(x, e, booleanArrayOf(true)).first)
    }
}
