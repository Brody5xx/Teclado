package com.luisell.bestkeyboard

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * 🫧 Lee el texto de la pantalla, solo cuando tocas la Burbuja IA (para traducir, explicar o responder).
 * También avisa en qué app estás, para que la burbuja se esconda en las que tú elegiste.
 * Nunca lee cuadros de contraseña y no guarda nada.
 */
class BubbleReader : AccessibilityService() {

    companion object {
        @Volatile var instance: BubbleReader? = null
            private set

        /** ¿Está prendido en Ajustes › Accesibilidad? */
        fun enabled(ctx: Context): Boolean {
            if (instance != null) return true
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = ComponentName(ctx, BubbleReader::class.java).flattenToString()
            return list.split(':').any { it.equals(me, true) }
        }

        /** El texto de la app que tienes abierta (sin la burbuja ni el teclado), o null. */
        fun readScreen(): String? = instance?.read()
    }

    override fun onServiceConnected() { instance = this }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        try { BubbleService.onApp(this, pkg) } catch (_: Throwable) { }
    }

    override fun onInterrupt() { }

    override fun onDestroy() { instance = null; super.onDestroy() }

    override fun onUnbind(intent: android.content.Intent?): Boolean { instance = null; return super.onUnbind(intent) }

    private fun read(): String? {
        val roots = ArrayList<AccessibilityNodeInfo>()
        try {
            // La ventana de la app (no la burbuja, no el teclado, no la barra de arriba)
            for (w in windows) {
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val r = w.root ?: continue
                if (r.packageName?.toString() == packageName) continue
                roots.add(r)
            }
            if (roots.isEmpty()) rootInActiveWindow?.takeIf { it.packageName?.toString() != packageName }?.let { roots.add(it) }
        } catch (_: Exception) { }
        if (roots.isEmpty()) return null
        val out = LinkedHashSet<String>()
        var chars = 0
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 60 || chars > 8000) return
            if (!n.isPassword && n.isVisibleToUser) {
                val t = (n.text ?: n.contentDescription)?.toString()?.trim()
                if (!t.isNullOrEmpty() && t.length > 1 && out.add(t)) chars += t.length
            }
            for (i in 0 until n.childCount) walk(try { n.getChild(i) } catch (_: Exception) { null }, depth + 1)
        }
        for (r in roots) walk(r, 0)
        return out.joinToString("\n").trim().takeIf { it.isNotEmpty() }
    }
}
