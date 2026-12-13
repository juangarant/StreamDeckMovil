package org.sdm.panel

import org.json.JSONObject
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Canal de datos con el ordenador. El móvil escucha en 127.0.0.1:PORT y el ordenador
 * llega por el cable con `adb forward`. Protocolo MVP: una línea JSON por mensaje.
 */
class HostLink(
    private val port: Int,
    private val hello: () -> JSONObject,
    private val onMessage: (JSONObject) -> Unit,
    private val onConnected: (Boolean) -> Unit,
) {
    private val sender = Executors.newSingleThreadExecutor()
    private val lock = Any()
    @Volatile private var running = true
    @Volatile private var server: ServerSocket? = null
    private var writer: BufferedWriter? = null

    fun start() {
        thread(name = "sdm-link", isDaemon = true) {
            while (running) {
                try {
                    ServerSocket().use { ss ->
                        ss.reuseAddress = true
                        ss.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), port))
                        server = ss
                        while (running) serve(ss.accept())
                    }
                } catch (_: Exception) {
                    if (running) Thread.sleep(500)
                }
            }
        }
    }

    private fun serve(s: Socket) {
        s.use { sock ->
            sock.tcpNoDelay = true
            val w = BufferedWriter(OutputStreamWriter(sock.getOutputStream(), Charsets.UTF_8))
            synchronized(lock) { writer = w }
            send(hello())
            onConnected(true)
            try {
                sock.getInputStream().bufferedReader(Charsets.UTF_8).forEachLine { line ->
                    if (line.isNotBlank()) {
                        try { onMessage(JSONObject(line)) } catch (_: Exception) { }
                    }
                }
            } catch (_: Exception) {
            } finally {
                synchronized(lock) { if (writer === w) writer = null }
                onConnected(false)
            }
        }
    }

    /** Se puede llamar desde el hilo de la interfaz: el envío real va en otro hilo. */
    fun send(msg: JSONObject) {
        val line = msg.toString()
        sender.execute {
            synchronized(lock) {
                val w = writer ?: return@synchronized
                try {
                    w.write(line); w.write("\n"); w.flush()
                } catch (_: Exception) { }
            }
        }
    }

    fun stop() {
        running = false
        try { server?.close() } catch (_: Exception) { }
        sender.shutdownNow()
    }
}
