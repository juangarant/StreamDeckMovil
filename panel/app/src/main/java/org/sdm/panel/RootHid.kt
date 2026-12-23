package org.sdm.panel

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Escritor de pulsaciones con root, siempre en marcha: escribe cada informe directamente en el teclado USB
 * (/dev/hidgN), sin lanzar un comando por tecla. Lo arranca HidOut:
 *   CLASSPATH=<apk> app_process /system/bin org.sdm.panel.RootHid /dev/hidg0 /dev/hidg1
 * Órdenes por la entrada (una por línea):  «kbd <hex>», «media <hex>», «s <ms>» (pausa).
 * Respuestas: «READY» al empezar, «__OK__» por informe escrito, «__ERR__ <disp> <motivo>» si falla y, cada vez que cambia,
 * «__USB__ 1» (hay un ordenador al otro lado del cable) o «__USB__ 0» (no lo hay).
 * Si el ordenador deja de recoger pulsaciones (suspendido…), se avisa y se descarta lo pendiente, para que
 * una tecla atascada nunca bloquee las siguientes. Como la última que recogió puede ser un «pulsar» sin su
 * «soltar», se le manda en cuanto vuelve a recoger: si no, al despertar tendría una tecla pulsada para siempre.
 */
object RootHid {
    private class Dev(val name: String, val path: String) {
        val q = LinkedBlockingQueue<Any>() // ByteArray = informe; Long = pausa en ms; CountDownLatch = terminar
        @Volatile var busySince = 0L
        @Volatile var warned = false
        // Estos dos, solo los usa su hilo.
        /** «Soltar todo» que se le debe al ordenador; null = nada. */
        var owed: ByteArray? = null
        /** Lo último que ha salido tiene algo pulsado. */
        var down = false
    }
    private fun now() = System.nanoTime() / 1_000_000

    private val lock = Any()
    private fun say(s: String) = synchronized(lock) { println(s); System.out.flush() }

    @JvmStatic
    fun main(args: Array<String>) {
        val devs = HashMap<String, Dev>()
        devs["kbd"] = Dev("kbd", args.getOrElse(0) { "/dev/hidg0" })
        devs["media"] = Dev("media", args.getOrElse(1) { "/dev/hidg1" })
        for (d in devs.values) if (!File(d.path).exists()) { say("__FAIL__ no existe ${d.path}"); return }
        for (d in devs.values) thread(isDaemon = true, name = "hid-${d.name}") { writer(d) }
        say("READY")
        // Vigilante: si se enchufa o se desenchufa del ordenador; y un informe que lleva más de 2 s sin salir = el
        // ordenador no lo recoge.
        thread(isDaemon = true, name = "hid-vigia") {
            var host: Boolean? = null
            var off = 0
            while (true) {
                Thread.sleep(250)
                val on = attached()
                off = if (on) 0 else off + 1
                // Que no lo hay, a la segunda: mientras el ordenador lo detecta, el USB pasa un instante por otros estados.
                if (on != host && (on || off >= 2)) { host = on; say("__USB__ ${if (on) 1 else 0}") }
                for (d in devs.values) {
                    val b = d.busySince
                    if (b == 0L || now() - b <= 2000) continue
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
        // Al cerrarse la app (p. ej. para actualizarse) no se puede quedar nada pulsado en el ordenador.
        val end = CountDownLatch(devs.size)
        for (d in devs.values) { d.q.clear(); d.q.put(end) }
        end.await(1, TimeUnit.SECONDS)
        System.exit(0)
    }

    /** Controlador USB del móvil: su «state» dice si hay un ordenador con el USB listo. */
    private val udc: File? = File("/sys/class/udc").listFiles()?.firstOrNull()

    private fun state(): String = try { if (udc == null) "configured" else File(udc, "state").readText().trim() } catch (_: Exception) { "configured" }
    // «suspended»: el ordenador está enchufado pero en reposo; la pulsación le llega al despertar.
    private fun attached() = state().let { it == "configured" || it == "suspended" }

    /**
     * Abre, escribe y cierra en cada informe: el teclado USB nunca se queda abierto. En el núcleo de este
     * móvil, si Android desmonta el USB (al desenchufar el cable) mientras el archivo está abierto, al
     * cerrarlo después el móvil se cuelga y se reinicia. Sin bloqueo: si el ordenador aún no ha recogido
     * el informe anterior, se reintenta cada milisegundo (como mucho 1,5 s). Devuelve si ha salido.
     */
    private fun send(path: String, rep: ByteArray, wait: Long = 1500): Boolean {
        val until = now() + wait
        while (true) {
            val fd = Os.open(path, OsConstants.O_WRONLY or OsConstants.O_NONBLOCK or OsConstants.O_CLOEXEC, 0)
            try {
                Os.write(fd, rep, 0, rep.size)
                return true
            } catch (e: ErrnoException) {
                if (e.errno != OsConstants.EAGAIN) throw e
            } finally {
                Os.close(fd)
            }
            if (now() >= until) return false
            Thread.sleep(1)
            if (!attached()) throw IllegalStateException(HidOut.NO_HOST)
        }
    }

    private fun writer(d: Dev) {
        while (true) {
            val item = if (d.owed == null) d.q.take() else d.q.poll(250, TimeUnit.MILLISECONDS)
            if (item is Long) { if (item > 0) Thread.sleep(item); continue }
            if (item is CountDownLatch) {
                try { if (d.down && attached()) send(d.path, ByteArray(if (d.name == "kbd") 8 else 2), 500) } catch (_: Exception) {}
                item.countDown()
                return
            }
            d.busySince = now()
            try {
                val st = state()
                if (st != "configured" && st != "suspended") {
                    // Sin ordenador: lo pendiente se descarta (no se toca el teclado USB). Al desenchufar, él mismo suelta todo.
                    d.q.clear(); d.owed = null; d.down = false
                    if (item != null) say("__ERR__ ${d.name} ${HidOut.NO_HOST}")
                } else if (item == null) {
                    if (st == "configured" && send(d.path, d.owed!!, 0)) { d.owed = null; d.down = false; say("__OK__") }
                } else if (send(d.path, item as ByteArray)) { d.owed = null; d.down = item.any { it != 0.toByte() }; say("__OK__") }
                else {
                    d.q.clear(); d.owed = ByteArray(item.size)
                    say("__ERR__ ${d.name} el ordenador no recoge las pulsaciones")
                }
            } catch (e: Exception) {
                d.owed = null
                say("__ERR__ ${d.name} ${e.message}")
            } finally {
                d.busySince = 0L
                d.warned = false
            }
        }
    }
}
