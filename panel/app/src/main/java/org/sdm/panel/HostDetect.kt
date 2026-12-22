package org.sdm.panel

import android.content.Context
import java.io.File

/**
 * Adivina el sistema del ordenador (Windows, Mac o Linux) por cómo pide los datos del USB al enchufar.
 * El kernel anota cada petición de control (dwc3_ctrl_req) y HidOut nos pasa esas líneas.
 *  - Windows pide la cadena 0xEE (descriptor de Microsoft) y la configuración con longitud 255.
 *  - macOS lee las cadenas en dos pasos (primero 2 bytes y luego el resto).
 *  - Linux pide la configuración con 9 bytes y las cadenas de golpe (255).
 * Si no se puede saber, se queda con lo último detectado (se guarda en files/ordenador_detectado).
 */
object HostDetect {
    /** "windows", "mac", "linux" o "" si todavía no se sabe. */
    @Volatile var host = ""
        private set
    private var file: File? = null
    private val lines = ArrayList<String>()
    /** Se llama cuando un ordenador acaba de detectar el móvil (al enchufarlo). */
    var onConnected: (() -> Unit)? = null

    @Volatile private var confirmedAt = 0L

    /** El sistema lo ha dicho el propio ordenador (SDM Escritorio, o al pedir su dirección de red): manda esto. */
    @Synchronized fun confirm(os: String) {
        if (os !in setOf("windows", "mac", "linux")) return
        confirmedAt = android.os.SystemClock.elapsedRealtime()
        if (os == host) return
        Diag.log("Ordenador: $os (lo dice él)")
        host = os
        try { file?.writeText(os) } catch (_: Exception) {}
    }

    fun init(ctx: Context) {
        file = File(ctx.filesDir, "ordenador_detectado")
        host = try { file!!.readText().trim() } catch (_: Exception) { "" }
    }

    private val newAddress = Regex("Set Address|bRequest 05", RegexOption.IGNORE_CASE)

    /** Una línea del registro del kernel. */
    @Synchronized fun line(l: String) {
        // Una nueva dirección = el ordenador empieza a detectar el USB desde cero.
        if (newAddress.containsMatchIn(l)) lines.clear()
        if (lines.size < 400) lines.add(l)
    }

    /** Fin de una tanda de lecturas; si en ella no llegó nada nuevo, la detección ha terminado. */
    @Synchronized fun endBatch(gotLines: Boolean) {
        if (gotLines || lines.isEmpty()) return
        val all = ArrayList(lines); lines.clear()
        val guess = classify(all)
        Diag.log("Detección del ordenador (${all.size} peticiones): ${if (guess.isEmpty()) "no se sabe" else guess}\n" +
            all.take(40).joinToString("\n"))
        HidOut.releaseAll()
        onConnected?.invoke()
        // Lo que diga el propio ordenador vale más que esta suposición.
        val sure = confirmedAt != 0L && android.os.SystemClock.elapsedRealtime() - confirmedAt < 60_000
        if (guess.isNotEmpty() && guess != host && !sure) {
            host = guess
            try { file?.writeText(guess) } catch (_: Exception) {}
        }
    }

    private data class Req(val type: String, val index: Int, val length: Int)

    private fun parse(l: String): Req? {
        // Formato con texto: "Get String Descriptor(Index = 238, Length = 18)" (varía según el kernel).
        if (l.contains("Descriptor", true)) {
            val type = Regex("(Device Qualifier|Device|Config\\w*|String|BOS|Report|HID|Other Speed)", RegexOption.IGNORE_CASE)
                .find(l)?.value?.lowercase() ?: return null
            val idx = Regex("Index\\s*=?\\s*(\\d+)", RegexOption.IGNORE_CASE).find(l)?.groupValues?.get(1)?.toInt() ?: 0
            val len = Regex("Length\\s*=?\\s*(\\d+)", RegexOption.IGNORE_CASE).find(l)?.groupValues?.get(1)?.toInt() ?: return null
            if (!l.contains("Get", true)) return null
            return Req(if (type.startsWith("config")) "config" else type, idx, len)
        }
        // Formato en crudo: "bRequestType 80 bRequest 06 wValue 03ee wIndex 0409 wLength 255".
        val m = Regex("bRequest\\s+0?6\\b.*wValue\\s+([0-9a-fA-F]{4}).*wLength\\s+(\\d+)").find(l) ?: return null
        val v = m.groupValues[1].toInt(16)
        val type = when (v shr 8) { 1 -> "device"; 2 -> "config"; 3 -> "string"; 6 -> "device qualifier"; 0x0f -> "bos"; else -> "other" }
        return Req(type, v and 0xFF, m.groupValues[2].toInt())
    }

    private fun classify(all: List<String>): String {
        val reqs = all.mapNotNull { parse(it) }
        if (reqs.isEmpty()) return ""
        val strings = reqs.filter { it.type == "string" }
        val firstConfig = reqs.firstOrNull { it.type == "config" }
        return when {
            strings.any { it.index == 0xEE } -> "windows"
            strings.any { it.length == 2 } -> "mac"
            firstConfig?.length == 255 -> "windows"
            firstConfig != null -> "linux"
            else -> ""
        }
    }
}
