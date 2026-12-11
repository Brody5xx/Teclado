package com.luisell.bestkeyboard

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * 📊 El resumen de la semana, solo, cada viernes a las 5:30 p. m.: tus horas pagadas, las horas extra
 * y cuánto te debería llegar en el cheque (aprox.). Tocas el aviso y se abre tu historial.
 * Si esa semana no trabajaste, no sale.
 */
object WeekNotice {
    const val ACTION = "com.luisell.bestkeyboard.WEEK_NOTICE"
    const val PREF = "week_notice"
    private const val NOTIF = 4730 + 12

    fun enabled(ctx: Context) = Prefs.get(ctx).getBoolean(PREF, true)

    private fun intent(ctx: Context) = PendingIntent.getBroadcast(ctx, 5180, Intent(ctx, AutoSitesReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** El próximo viernes a las 5:30 p. m. */
    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        if (!enabled(ctx)) { try { am.cancel(intent(ctx)) } catch (_: Exception) { }; return }
        val c = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 17); set(java.util.Calendar.MINUTE, 30); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }
        while (c.get(java.util.Calendar.DAY_OF_WEEK) != java.util.Calendar.FRIDAY || c.timeInMillis <= System.currentTimeMillis())
            c.add(java.util.Calendar.DAY_OF_YEAR, 1)
        try { am.setWindow(AlarmManager.RTC_WAKEUP, c.timeInMillis, 20 * 60_000L, intent(ctx)) } catch (_: Exception) { }
    }

    /** Sale el aviso (y se programa el del viernes que viene). */
    fun fire(ctx: Context) {
        schedule(ctx)
        if (!enabled(ctx)) return
        val p = Prefs.get(ctx)
        val r = Pay.week(p, WorkDay.weekStart(0))
        val paid = r.driveH + r.siteH + r.specialH
        if (paid < 0.25) return // esta semana no trabajaste
        L.useScreen(ctx)
        fun h(x: Double): String { val m = Math.round(x * 60).toInt(); return "${m / 60}h ${String.format(java.util.Locale.US, "%02d", m % 60)}m" }
        val lines = ArrayList<String>()
        lines.add(L.t("Horas pagadas: ", "Paid hours: ") + h(paid) + if (r.otH > 0.01) L.t("  (extra: ", "  (overtime: ") + h(r.otH) + ")" else "")
        lines.add(L.t("Manejando ", "Driving ") + h(r.driveH) + "  ·  " + L.t("en sitios ", "on sites ") + h(r.siteH))
        lines.add(L.t("Antes de descuentos: ", "Before deductions: ") + Pay.money(r.gross))
        lines.add(L.t("Te deberían quedar aprox.: ", "Take-home approx.: ") + Pay.money(r.net))
        if (r.live) lines.add(L.t("Hoy sigues trabajando: el total todavía puede subir.", "You're still working today: the total can still go up."))
        val tap = PendingIntent.getActivity(ctx, 5181, Intent(ctx, MonthActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        AutoSites.notify(ctx, L.t("Tu semana: ", "Your week: ") + Pay.money(r.net) + L.t(" aprox.", " approx."),
            lines.joinToString("\n"), listOf(L.t("Ver la semana", "See the week") to tap), NOTIF, tap = tap)
    }
}
