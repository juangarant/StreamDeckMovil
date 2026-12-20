package org.sdm.panel

import java.io.BufferedReader
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/**
 * Escritor de pulsaciones con root, siempre abierto: escribe cada informe directamente en el teclado USB
 * (/dev/hidgN), sin lanzar un comando por tecla. Lo arranca HidOut:
 *   CLASSPATH=<apk> app_process /system/bin org.sdm.panel.RootHid /dev/hidg0 /dev/hidg1
 * Órdenes por la entrada (una por línea):  «kbd <hex>», «media <hex>», «s <ms>» (pausa).
 * Respuestas: «READY» al empezar, «__OK__» por informe escrito, «__ERR__ <disp> <motivo>» si falla.
 * Si el ordenador deja de recoger pulsaciones (suspendido…), a los 2 s se avisa y se descarta lo pendiente,
 * para que una tecla atascada nunca bloquee las siguientes.
 */
object RootHid {
    private class Dev(val name: String, path: String) {
        val q = LinkedBlockingQueue<Any>() // ByteArray = informe; Long = pausa en ms
        val out = FileOutputStream(path)
        @Volatile var busySince = 0L
        @Volatile var warned = false
    }

    private val lock = Any()
    private fun say(s: String) = synchronized(lock) { println(s); System.out.flush() }

    @JvmStatic
    fun main(args: Array<String>) {
        val devs = HashMap<String, Dev>()
        try {
            devs["kbd"] = Dev("kbd", args.getOrElse(0) { "/dev/hidg0" })
            devs["media"] = Dev("media", args.getOrElse(1) { "/dev/hidg1" })
        } catch (e: Exception) { say("__FAIL__ ${e.message}"); return }
        for (d in devs.values) thread(isDaemon = true, name = "hid-${d.name}") { writer(d) }
        // Vigilante: un informe que lleva más de 2 s sin salir = el ordenador no lo recoge.
        thread(isDaemon = true, name = "hid-vigia") {
            while (true) {
                Thread.sleep(250)
                for (d in devs.values) {
                    val b = d.busySince
                    if (b == 0L || System.currentTimeMillis() - b <= 2000) continue
                    // Atascado: se avisa una vez y, mientras siga así, cada pulsación nueva se descarta y
                    // se avisa (la app, tras varios avisos, reconecta el teclado USB).
                    if (!d.warned || d.q.isNotEmpty()) {
                        d.warned = true
                        d.q.clear()
                        say("__ERR__ ${d.name} el ordenador no recoge las pulsaciones")
                    }
                }
            }
        }
        say("READY")
        val r = BufferedReader(InputStreamReader(System.`in`))
        var last: Dev? = null
        while (true) {
            val line = r.readLine() ?: break // la app se ha cerrado
            val sp = line.indexOf(' ')
            if (sp < 0) continue
            val cmd = line.substring(0, sp)
            val arg = line.substring(sp + 1).trim()
            if (cmd == "s") { (last ?: devs["kbd"])?.q?.put(arg.toLongOrNull() ?: 0L); continue }
            val d = devs[cmd] ?: continue
            last = d
            d.q.put(ByteArray(arg.length / 2) { arg.substring(it * 2, it * 2 + 2).toInt(16).toByte() })
        }
        System.exit(0)
    }

    private fun writer(d: Dev) {
        while (true) {
            val item = d.q.take()
            if (item is Long) { if (item > 0) Thread.sleep(item); continue }
            val rep = item as ByteArray
            d.busySince = System.currentTimeMillis()
            try {
                d.out.write(rep)
                say("__OK__")
            } catch (e: Exception) {
                say("__ERR__ ${d.name} ${e.message}")
            } finally {
                d.busySince = 0L
                d.warned = false
            }
        }
    }
}
