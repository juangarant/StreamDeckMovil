package org.sdm.panel

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/**
 * Registro de diagnóstico en el móvil (files/sdm.log). Para leerlo desde un ordenador con adb:
 *   adb shell su -c 'cat /data/data/org.sdm.panel/files/sdm.log'
 * Lo escribe un hilo aparte: apuntar algo nunca retrasa una tecla. No se apuntan textos ni contraseñas.
 */
object Diag {
    private val queue = LinkedBlockingQueue<Pair<Long, String>>(2000)
    @Volatile private var file: File? = null

    fun init(ctx: Context) {
        val first = file == null
        file = File(ctx.filesDir, "sdm.log")
        if (first) thread(name = "sdm-registro", isDaemon = true) { writer() }
        log("---- SDM arranca ----")
    }

    /**
     * El panel no se puede cerrar porque falle algo de fondo (el wifi, OBS…): se apunta y sigue. Solo si falla
     * la propia pantalla se deja que Android reinicie la app.
     */
    fun guard() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        if (before is Guard) return
        Thread.setDefaultUncaughtExceptionHandler(Guard(before))
    }

    private class Guard(val before: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(t: Thread, e: Throwable) {
            val text = "FALLO en «${t.name}»: " + e.stackTraceToString().take(3000)
            if (t !== android.os.Looper.getMainLooper().thread) { log(text); return }
            try { file?.appendText("$text\n") } catch (_: Throwable) {} // la app se cierra ya: no da tiempo a la cola
            before?.uncaughtException(t, e)
        }
    }

    fun log(msg: String) { queue.offer(System.currentTimeMillis() to msg) }

    private fun writer() {
        val fmt = SimpleDateFormat("dd/MM HH:mm:ss.SSS", Locale.ROOT)
        val batch = ArrayList<Pair<Long, String>>()
        while (true) {
            batch.clear()
            batch.add(queue.take())
            queue.drainTo(batch)
            val f = file ?: continue
            try {
                if (f.length() > 400_000) f.renameTo(File(f.parentFile, "sdm.log.1"))
                f.appendText(batch.joinToString("") { (t, m) -> "${fmt.format(Date(t))} $m\n" })
            } catch (_: Exception) {}
        }
    }
}
