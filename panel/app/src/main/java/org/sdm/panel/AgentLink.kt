package org.sdm.panel

import org.json.JSONObject
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Enlace con SDM Escritorio, la app opcional del ordenador. Ella se conecta al móvil por la red del
 * cable (192.168.77.1:7881); el móvil solo escucha en esa red y solo acepta a quien venga de ella.
 * Con la app, el móvil puede abrir programas, sonar por el ordenador, cambiar de página según la app
 * activa y controlar el micrófono del sistema. Sin ella, todo lo demás funciona igual.
 */
object AgentLink {
    const val PORT = 7881

    @Volatile var connected = false
        private set
    @Volatile var os = ""
        private set
    @Volatile var version = ""
        private set
    @Volatile var build = 0
        private set
    /** App que el ordenador tiene delante (para los perfiles automáticos): id y nombre. */
    var onActive: ((String, String) -> Unit)? = null

    private val lock = Any()
    private var writer: BufferedWriter? = null
    private var current: Socket? = null
    private val waiting = ConcurrentHashMap<String, ArrayBlockingQueue<JSONObject>>()
    @Volatile private var started = false
    @Volatile private var watch = false

    fun start() {
        if (started) return
        started = true
        thread(name = "sdm-agente", isDaemon = true) {
            while (true) {
                try {
                    ServerSocket().use { ss ->
                        ss.reuseAddress = true
                        ss.bind(InetSocketAddress(InetAddress.getByName("192.168.77.1"), PORT), 4)
                        Diag.log("SDM Escritorio: esperando a la app del ordenador")
                        while (true) {
                            val s = ss.accept()
                            if (s.inetAddress.hostAddress?.startsWith("192.168.77.") != true) { s.close(); continue }
                            // Una conexión nueva sustituye a la anterior (p. ej. la app se ha reiniciado).
                            synchronized(lock) { try { current?.close() } catch (_: Exception) {} ; current = s }
                            thread(name = "sdm-agente-con", isDaemon = true) { serve(s) }
                        }
                    }
                } catch (_: Exception) {
                    Thread.sleep(2000) // la red del cable aún no está lista
                }
            }
        }
        // Latido: si el ordenador no lo recibe en 35 s, da la conexión por muerta y vuelve a llamar.
        thread(name = "sdm-agente-ping", isDaemon = true) {
            while (true) {
                Thread.sleep(10_000)
                if (connected) send(JSONObject().put("t", "ping"))
            }
        }
    }

    private fun serve(s: Socket) {
        try {
            s.tcpNoDelay = true
            s.soTimeout = 35_000
            val w = BufferedWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8))
            synchronized(lock) { writer = w }
            s.getInputStream().bufferedReader(Charsets.UTF_8).forEachLine { line ->
                if (line.isBlank()) return@forEachLine
                val m = try { JSONObject(line) } catch (_: Exception) { return@forEachLine }
                when (m.optString("t")) {
                    "hello" -> {
                        os = m.optString("os"); version = m.optString("version"); build = m.optInt("build")
                        connected = true
                        Diag.log("SDM Escritorio conectado ($os, v$version)")
                        send(JSONObject().put("t", "watch").put("on", watch))
                    }
                    "reply" -> waiting[m.optString("id")]?.offer(m)
                    "active" -> onActive?.invoke(m.optString("app"), m.optString("name"))
                }
            }
        } catch (_: Exception) {
        } finally {
            synchronized(lock) {
                if (current === s) { connected = false; writer = null; current = null }
            }
            try { s.close() } catch (_: Exception) {}
            if (!connected) Diag.log("SDM Escritorio desconectado")
        }
    }

    fun send(m: JSONObject) {
        synchronized(lock) {
            val w = writer ?: return
            try { w.write(m.toString()); w.write("\n"); w.flush() } catch (_: Exception) { try { current?.close() } catch (_: Exception) {} }
        }
    }

    /** Petición con respuesta (o null si la app no está o no contesta a tiempo). */
    fun request(m: JSONObject, timeoutMs: Long = 4000): JSONObject? {
        if (!connected) return null
        val id = UUID.randomUUID().toString()
        val q = ArrayBlockingQueue<JSONObject>(1)
        waiting[id] = q
        return try { send(m.put("id", id)); q.poll(timeoutMs, TimeUnit.MILLISECONDS) } finally { waiting.remove(id) }
    }

    /** Petición que tiene que salir bien: lanza el error de la app (o que no está) como excepción. */
    fun must(m: JSONObject, timeoutMs: Long = 4000): JSONObject {
        if (!connected) throw IllegalStateException("esto necesita SDM Escritorio en el ordenador")
        val r = request(m, timeoutMs) ?: throw IllegalStateException("SDM Escritorio no responde")
        if (r.has("error")) throw IllegalStateException(r.optString("error"))
        return r
    }

    /** Vigilar la app activa solo si hay perfiles automáticos (si no, el ordenador no gasta nada en ello). */
    fun setWatch(on: Boolean) {
        if (watch == on) return
        watch = on
        if (connected) send(JSONObject().put("t", "watch").put("on", on))
    }
}
