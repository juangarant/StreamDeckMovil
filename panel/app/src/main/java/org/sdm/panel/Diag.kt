package org.sdm.panel

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro de diagnóstico en el móvil (files/sdm.log). Para leerlo desde un ordenador con adb:
 *   adb shell run-as org.sdm.panel cat files/sdm.log
 */
object Diag {
    private var file: File? = null
    private val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT)

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "sdm.log")
        log("---- SDM arranca ----")
    }

    @Synchronized fun log(msg: String) {
        val f = file ?: return
        try {
            if (f.length() > 400_000) f.renameTo(File(f.parentFile, "sdm.log.1"))
            f.appendText("${fmt.format(Date())} $msg\n")
        } catch (_: Exception) {}
    }

    fun tail(lines: Int = 200): String = try {
        file?.readLines()?.takeLast(lines)?.joinToString("\n") ?: ""
    } catch (_: Exception) { "" }
}
