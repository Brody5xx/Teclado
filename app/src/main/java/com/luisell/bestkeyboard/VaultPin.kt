package com.luisell.bestkeyboard

import android.content.Context
import java.security.MessageDigest

/**
 * 🔢 El PIN propio de «Datos» (4 a 6 números), para abrir tus cuentas DENTRO del teclado sin la ventanita
 * de la huella. Se guarda solo su huella digital (hash con sal), nunca el número. Si te equivocas 5 veces,
 * se bloquea 5 minutos y te pide la huella del teléfono.
 */
object VaultPin {
    private const val HASH = "vault_pin_hash"
    private const val SALT = "vault_pin_salt"
    private const val FAILS = "vault_pin_fails"
    private const val LOCK_UNTIL = "vault_pin_lock"
    const val MAX_FAILS = 5

    fun isSet(ctx: Context) = !Prefs.get(ctx).getString(HASH, "").isNullOrEmpty()

    private fun hash(pin: String, salt: String): String =
        MessageDigest.getInstance("SHA-256").digest((salt + ":" + pin).toByteArray()).joinToString("") { "%02x".format(it) }

    fun set(ctx: Context, pin: String) {
        val salt = java.util.UUID.randomUUID().toString()
        Prefs.get(ctx).edit().putString(SALT, salt).putString(HASH, hash(pin, salt)).putInt(FAILS, 0).putLong(LOCK_UNTIL, 0L).apply()
    }

    fun clear(ctx: Context) {
        Prefs.get(ctx).edit().remove(SALT).remove(HASH).remove(FAILS).remove(LOCK_UNTIL).apply()
    }

    /** ¿Está bloqueado por muchos intentos? (milisegundos que faltan) */
    fun lockedFor(ctx: Context): Long = maxOf(0L, Prefs.get(ctx).getLong(LOCK_UNTIL, 0L) - System.currentTimeMillis())

    fun failsLeft(ctx: Context) = MAX_FAILS - Prefs.get(ctx).getInt(FAILS, 0)

    /** Revisa el PIN. true = correcto. */
    fun check(ctx: Context, pin: String): Boolean {
        val p = Prefs.get(ctx)
        if (lockedFor(ctx) > 0) return false
        val ok = hash(pin, p.getString(SALT, "") ?: "") == p.getString(HASH, "")
        if (ok) p.edit().putInt(FAILS, 0).apply()
        else {
            val f = p.getInt(FAILS, 0) + 1
            val e = p.edit().putInt(FAILS, if (f >= MAX_FAILS) 0 else f)
            if (f >= MAX_FAILS) e.putLong(LOCK_UNTIL, System.currentTimeMillis() + 5 * 60_000L)
            e.apply()
        }
        return ok
    }
}
