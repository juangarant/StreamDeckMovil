package org.sdm.panel

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

/**
 * Escritor de pulsaciones con root, siempre en marcha: escribe cada informe directamente en el teclado USB
 * (/dev/hidgN), sin lanzar un comando por tecla. Lo arranca HidOut:
 *   CLASSPATH=<apk> app_process /system/bin org.sdm.panel.RootHid /dev/hidg0 /dev/hidg1
 * Órdenes por la entrada (una por línea):  «kbd <hex>», «media <hex>», «s <ms>» (pausa).
 * Respuestas: «READY» al empezar, «__OK__» por informe escrito, «__ERR__ <disp> <motivo>» si falla.
 * Si el ordenador deja de recoger pulsaciones (suspendido…), a los 2 s se avisa y se descarta lo pendiente,
 * para que una tecla atascada nunca bloquee las siguientes.
 */
object RootHid {
    private class Dev(val name: String, val path: String) {
        val q = LinkedBlockingQueue<Any>() // ByteArray = informe; Long = pausa en ms
        @Volatile var busySince = 0L
        @Volatile var warned = false
    }

    private val lock = Any()
    private fun say(s: String) = synchronized(lock) { println(s); System.out.flush() }

    @JvmStatic
    fun main(args: Array<String>) {
        val devs = HashMap<String, Dev>()
        devs["kbd"] = Dev("kbd", args.getOrElse(0) { "/dev/hidg0" })
        devs["media"] = Dev("media", args.getOrElse(1) { "/dev/hidg1" })
        for (d in devs.values) if (!File(d.path).exists()) { say("__FAIL__ no existe ${d.path}"); return }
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
            val rep = try { ByteArray(arg.length / 2) { arg.substring(it * 2, it * 2 + 2).toInt(16).toByte() } } catch (_: NumberFormatException) { continue }
            d.q.put(rep)
        }
        System.exit(0)
    }

    /** Controlador USB del móvil: su «state» dice si hay un ordenador con el USB listo. */
    private val udc: File? = File("/sys/class/udc").listFiles()?.firstOrNull()

    private fun attached(): Boolean = try {
        // «suspended»: el ordenador está enchufado pero en reposo; la pulsación le llega al despertar.
        udc == null || File(udc, "state").readText().trim().let { it == "configured" || it == "suspended" }
    } catch (_: Exception) { true }

    /**
     * Abre, escribe y cierra en cada informe: el teclado USB nunca se queda abierto. En el núcleo de este
     * móvil, si Android desmonta el USB (al desenchufar el cable) mientras el archivo está abierto, al
     * cerrarlo después el móvil se cuelga y se reinicia. Sin bloqueo: si el ordenador aún no ha recogido
     * el informe anterior, se reintenta cada milisegundo (como mucho 1,5 s).
     */
    private fun send(path: String, rep: ByteArray) {
        val until = System.currentTimeMillis() + 1500
        while (true) {
            val fd = Os.open(path, OsConstants.O_WRONLY or OsConstants.O_NONBLOCK or OsConstants.O_CLOEXEC, 0)
            try {
                Os.write(fd, rep, 0, rep.size)
                return
            } catch (e: ErrnoException) {
                if (e.errno != OsConstants.EAGAIN) throw e
                if (System.currentTimeMillis() > until) throw IllegalStateException("el ordenador no recoge las pulsaciones")
            } finally {
                Os.close(fd)
            }
            Thread.sleep(1)
            if (!attached()) throw IllegalStateException(HidOut.NO_HOST)
        }
    }

    private fun writer(d: Dev) {
        while (true) {
            val item = d.q.take()
            if (item is Long) { if (item > 0) Thread.sleep(item); continue }
            val rep = item as ByteArray
            d.busySince = System.currentTimeMillis()
            try {
                if (!attached()) {
                    d.q.clear() // sin ordenador: lo pendiente se descarta (no se toca el teclado USB)
                    say("__ERR__ ${d.name} ${HidOut.NO_HOST}")
                    continue
                }
                send(d.path, rep)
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
