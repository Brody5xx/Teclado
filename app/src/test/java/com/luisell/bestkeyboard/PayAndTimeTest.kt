package com.luisell.bestkeyboard

import android.content.SharedPreferences
import com.luisell.bestkeyboard.words.VoiceText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * Pruebas automáticas: revisan solas, en cada versión, que el cheque, las horas, los festivos,
 * la hora que escribes y el dictado sigan funcionando bien. Si algo se rompe, la versión no se publica.
 */
class PayAndTimeTest {

    /** Unas preferencias de mentira (en memoria) para probar sin teléfono. */
    private class FakePrefs : SharedPreferences {
        val m = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = m
        override fun getString(k: String?, d: String?) = (m[k] as? String) ?: d
        override fun getStringSet(k: String?, d: MutableSet<String>?) = @Suppress("UNCHECKED_CAST") ((m[k] as? MutableSet<String>) ?: d)
        override fun getInt(k: String?, d: Int) = (m[k] as? Int) ?: d
        override fun getLong(k: String?, d: Long) = (m[k] as? Long) ?: d
        override fun getFloat(k: String?, d: Float) = (m[k] as? Float) ?: d
        override fun getBoolean(k: String?, d: Boolean) = (m[k] as? Boolean) ?: d
        override fun contains(k: String?) = m.containsKey(k)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(k: String?, v: String?) = apply { m[k!!] = v }
            override fun putStringSet(k: String?, v: MutableSet<String>?) = apply { m[k!!] = v }
            override fun putInt(k: String?, v: Int) = apply { m[k!!] = v }
            override fun putLong(k: String?, v: Long) = apply { m[k!!] = v }
            override fun putFloat(k: String?, v: Float) = apply { m[k!!] = v }
            override fun putBoolean(k: String?, v: Boolean) = apply { m[k!!] = v }
            override fun remove(k: String?) = apply { m.remove(k) }
            override fun clear() = apply { m.clear() }
            override fun commit() = true
            override fun apply() {}
        }
    }

    private fun at(base: Long, dayOffset: Int, h: Int, min: Int): Long = Calendar.getInstance().apply {
        timeInMillis = base; add(Calendar.DAY_OF_YEAR, dayOffset)
        set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, min); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Un día normal: camioneta 7:00, llegué 8:00, salí 16:00, casa 17:00 (10 horas en total). */
    private fun normalDay(p: FakePrefs, ws: Long, d: Int) {
        WorkDay.addAt(p, WorkDay.START, "", at(ws, d, 7, 0))
        WorkDay.addAt(p, WorkDay.ARRIVE, "Sitio A", at(ws, d, 8, 0))
        WorkDay.addAt(p, WorkDay.LEAVE, "Sitio A", at(ws, d, 16, 0))
        WorkDay.addAt(p, WorkDay.HOME, "", at(ws, d, 17, 0))
    }

    private fun paid(r: Pay.Result) = r.driveH + r.siteH + r.specialH

    private fun newPrefs(): FakePrefs {
        val p = FakePrefs()
        Pay.set(p, "drive", 20.0)
        Pay.set(p, "site", 25.0)
        WorkDay.config(p)
        return p
    }

    @Test fun unDia_horasYCheque() {
        val p = newPrefs()
        val ws = WorkDay.weekStart(1)
        normalDay(p, ws, 0)
        val r = Pay.week(p, ws)
        val ev = WorkDay.day(p, at(ws, 0, 12, 0))
        val cut = WorkDay.summary(ev).deducted / 3_600_000.0
        assertEquals("horas pagadas = 10 h menos el almuerzo", 10.0 - cut, paid(r), 0.001)
        assertEquals("manejando 2 h (el almuerzo sale del sitio)", 2.0, r.driveH, 0.001)
        assertEquals("sin horas extra", 0.0, r.otH, 0.001)
        assertEquals("cheque = 2 h x 20 + sitio x 25", 2.0 * 20 + r.siteH * 25, r.gross, 0.01)
        assertEquals("sin descuentos, neto = bruto", r.gross, r.net, 0.01)
    }

    @Test fun cincoDias_horasExtra() {
        val p = newPrefs()
        val ws = WorkDay.weekStart(1)
        for (d in 0..4) normalDay(p, ws, d)
        val r = Pay.week(p, ws)
        val h = paid(r)
        assertTrue("más de 40 horas", h > 40.0)
        assertEquals("extra = horas - 40", h - 40.0, r.otH, 0.001)
        assertEquals("extra pagada a medio tiempo más sobre el promedio", r.otH * (r.straight / h) * 0.5, r.otPay, 0.01)
        assertEquals(r.straight + r.otPay, r.gross, 0.01)
    }

    @Test fun descuentos() {
        val p = newPrefs()
        Pay.set(p, "tax", 10.0); Pay.set(p, "k401", 5.0); Pay.set(p, "life", 3.0)
        val ws = WorkDay.weekStart(1)
        normalDay(p, ws, 0)
        val r = Pay.week(p, ws)
        val k = r.gross * 0.05
        val t = (r.gross - k) * 0.10
        assertEquals(r.gross - k - t - 3.0, r.net, 0.01)
    }

    @Test fun diaSinTerminar_noSumaParaSiempre() {
        val p = newPrefs()
        val ws = WorkDay.weekStart(1)
        WorkDay.addAt(p, WorkDay.START, "", at(ws, 1, 7, 0))
        WorkDay.addAt(p, WorkDay.ARRIVE, "Sitio A", at(ws, 1, 8, 0))
        val r = Pay.week(p, ws)
        assertTrue("un día viejo sin salida cuenta hasta lo último anotado (1 h), no hasta ahora", paid(r) <= 1.0 + 1e-6)
    }

    @Test fun festivos() {
        fun day(y: Int, m: Int, d: Int) = Calendar.getInstance().apply { clear(); set(y, m - 1, d, 12, 0, 0) }.timeInMillis
        assertNotNull("Acción de Gracias 2026", DaysOff.holiday(day(2026, 11, 26)))
        assertNotNull("Navidad", DaysOff.holiday(day(2026, 12, 25)))
        assertNotNull("4 de julio 2026 cae sábado: se descansa el viernes 3", DaysOff.holiday(day(2026, 7, 3)))
        assertNotNull("Año Nuevo 2028 cae sábado: se observa el 31 de dic. de 2027", DaysOff.holiday(day(2027, 12, 31)))
        assertNotNull("Memorial Day 2027 (último lunes de mayo)", DaysOff.holiday(day(2027, 5, 31)))
        assertNull("un día normal", DaysOff.holiday(day(2026, 12, 9)))
    }

    @Test fun horaEscrita() {
        assertEquals(16 to 42, TimeSetActivity.parse("442p"))
        assertEquals(16 to 42, TimeSetActivity.parse("4:42pm"))
        assertEquals(16 to 42, TimeSetActivity.parse("4:42 p.m."))
        assertEquals(16 to 42, TimeSetActivity.parse("16:42"))
        assertEquals(9 to 0, TimeSetActivity.parse("9am"))
        assertEquals(0 to 0, TimeSetActivity.parse("12am"))
        assertEquals(12 to 0, TimeSetActivity.parse("12pm"))
        assertNull(TimeSetActivity.parse("25:00"))
        assertNull(TimeSetActivity.parse("4:61"))
        assertNull(TimeSetActivity.parse("hola"))
    }

    @Test fun dictado() {
        val a = VoiceText.process("dos cables coma tres jacks punto final", "es")
        assertTrue(a, a.contains(", ") && a.endsWith("."))
        val b = VoiceText.process("instalé abre paréntesis dos cables cierra paréntesis hoy", "es")
        assertTrue(b, b.lowercase().contains("(dos cables)"))
        val c = VoiceText.process("we ran two cables comma three jacks period", "en")
        assertTrue(c, c.contains(", ") && c.endsWith("."))
        val d = VoiceText.process("llegamos a las 8 punto", "es")
        assertTrue(d, d.endsWith("8."))
    }
}
