package com.luisell.bestkeyboard

import android.app.Application
import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Guarda cualquier error que cierre la app o el teclado, para poder copiarlo y arreglarlo rápido.
 * Lo que se guarda: la versión, el teléfono, la hora y qué parte del código falló (nada de lo que escribes).
 */
class BestApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Pasa el ajuste viejo del formato de tickets a su nombre nuevo
        try {
            val p = Prefs.get(this)
            if (p.contains(Prefs.TICKET_FORMAT_OLD)) {
                p.edit().putBoolean(Prefs.TICKET_FORMAT, p.getBoolean(Prefs.TICKET_FORMAT_OLD, true)).remove(Prefs.TICKET_FORMAT_OLD).apply()
            }
        } catch (_: Exception) { }
        AppIcon.ensure(this)
        // ⏰ Vuelve a programar los avisos de Mi jornada (por si se perdieron al actualizar)
        try { WorkdayCenter.refresh(this) } catch (_: Throwable) { } // solo queda un ícono: que nunca te quedes sin él
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            try { CrashLog.save(this, e) } catch (_: Throwable) { }
            previous?.uncaughtException(thread, e)
        }
    }
}

object CrashLog {
    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, "ultimo-error.txt")

    fun save(ctx: Context, e: Throwable) {
        val sw = StringWriter()
        e.printStackTrace(PrintWriter(sw))
        val version = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (_: Exception) { "?" }
        val text = "Best Keyboard $version\n" +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}\n" +
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()) + "\n\n" +
            sw.toString().take(12000)
        file(ctx).writeText(text)
    }

    fun last(ctx: Context): String? = file(ctx).takeIf { it.exists() }?.readText()

    /** ⚠️ Si hay un error nuevo que no has visto: un aviso para mandarlo (toca y se abre el panel). */
    fun notifyIfNew(ctx: Context) {
        try {
            val err = last(ctx) ?: return
            val p = Prefs.get(ctx)
            if (p.getInt("crash_notified", 0) == err.hashCode() || p.getInt("crash_seen", 0) == err.hashCode()) return
            p.edit().putInt("crash_notified", err.hashCode()).apply()
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel("errors") == null)
                nm.createNotificationChannel(android.app.NotificationChannel("errors", L.t("Errores", "Errors"), android.app.NotificationManager.IMPORTANCE_DEFAULT))
            val pi = android.app.PendingIntent.getActivity(ctx, 7401,
                android.content.Intent(ctx, MainActivity::class.java).putExtra("crash", true).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
            @Suppress("DEPRECATION")
            val b = if (Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(ctx, "errors") else android.app.Notification.Builder(ctx)
            nm.notify(7401, b.setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(L.t("Best Keyboard tuvo un error", "Best Keyboard had an error"))
                .setContentText(L.t("Toca para mandarlo y arreglarlo.", "Tap to send it so it gets fixed."))
                .setContentIntent(pi).setAutoCancel(true).build())
        } catch (_: Throwable) { }
    }
    fun clear(ctx: Context) { file(ctx).delete() }
}
