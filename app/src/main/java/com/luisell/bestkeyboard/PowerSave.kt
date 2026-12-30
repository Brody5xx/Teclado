package com.luisell.bestkeyboard

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager

/**
 * 🔋 Ahorro de batería automático: si el teléfono está en «Ahorro de energía» o le queda poca batería
 * (15% o menos, sin cargar), el teclado y la burbuja se ponen tranquilos: sin efectos que se mueven solos,
 * sin la luz de bienvenida y el fondo de video se queda quieto.
 */
object PowerSave {
    @Volatile var low = false
        private set
    private var lastCheck = 0L

    fun check(ctx: Context): Boolean {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastCheck < 20_000L) return low
        lastCheck = now
        low = try {
            val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
            if (pm.isPowerSaveMode) true else {
                val b = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                val level = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                val st = b?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
                level >= 0 && scale > 0 && level * 100 / scale <= 15 && !charging
            }
        } catch (_: Exception) { false }
        return low
    }
}
