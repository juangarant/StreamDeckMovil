package org.sdm.panel

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlin.concurrent.thread

/**
 * Al instalarse una versión nueva, Android cierra la app y no vuelve a abrir la pantalla de inicio
 * hasta que se toca un botón (se veía solo el fondo azul). Aquí se vuelve a abrir sola.
 */
class ReopenReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val open = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { ctx.startActivity(open) } catch (_: Exception) {}
        // Por si Android no deja abrirla desde segundo plano: con root siempre se puede.
        val done = goAsync()
        thread {
            try {
                Thread.sleep(1500)
                ProcessBuilder("su", "-c", "am start -n ${ctx.packageName}/.MainActivity").start().waitFor()
            } catch (_: Exception) {
            } finally { done.finish() }
        }
    }
}
