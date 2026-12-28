package org.sdm.panel

import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.security.SecureRandom

/** Una conexión WebSocket mínima (texto, con máscara, ping/pong y fragmentos). */
open class WebSock(private val sock: Socket, private val who: String) {
    private val random = SecureRandom()
    val inp: InputStream = java.io.BufferedInputStream(sock.getInputStream(), 32 * 1024)
    val out: OutputStream = sock.getOutputStream()

    open fun close() { try { sock.close() } catch (_: Exception) {} }

    fun timeout(ms: Int) { sock.soTimeout = ms }

    /** Petición de apertura. Lanza lo que haya contestado, si no es que sí. */
    fun handshake(host: String, path: String, protocol: String? = null) {
        val key = Base64.encodeToString(ByteArray(16).also { random.nextBytes(it) }, Base64.NO_WRAP)
        out.write(("GET $path HTTP/1.1\r\nHost: $host\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
            "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n" + (if (protocol != null) "Sec-WebSocket-Protocol: $protocol\r\n" else "") + "\r\n").toByteArray())
        out.flush()
        val status = readLine()
        while (readLine().isNotEmpty()) { }
        if (!status.contains(" 101")) throw IllegalStateException("$who respondió: $status")
    }

    fun readLine(): String {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = inp.read()
            if (c < 0) throw IllegalStateException("conexión cerrada")
            if (c == '\n'.code) break
            if (c != '\r'.code) b.write(c)
        }
        return b.toString("UTF-8")
    }

    fun send(msg: JSONObject) {
        val data = msg.toString().toByteArray()
        val f = ByteArrayOutputStream()
        f.write(0x81)
        when {
            data.size < 126 -> f.write(0x80 or data.size)
            data.size < 65536 -> { f.write(0x80 or 126); f.write(data.size shr 8); f.write(data.size and 0xFF) }
            else -> { f.write(0x80 or 127); for (i in 7 downTo 0) f.write(((data.size.toLong() shr (8 * i)) and 0xFF).toInt()) }
        }
        val mask = ByteArray(4).also { random.nextBytes(it) }
        f.write(mask)
        for (i in data.indices) f.write(data[i].toInt() xor mask[i % 4].toInt())
        synchronized(this) { out.write(f.toByteArray()); out.flush() }
    }

    /** Como [recv], pero devuelve null si en un rato no llega nada (los avisos pueden tardar horas). */
    fun recvOrNull(): String? = recv(true)

    fun recv(): String = recv(false)!!

    private fun recv(idle: Boolean): String? {
        val msg = ByteArrayOutputStream()
        while (true) {
            val b0 = try { inp.read() } catch (e: java.net.SocketTimeoutException) { if (idle && msg.size() == 0) return null else throw e }
            val b1 = inp.read()
            if (b0 < 0 || b1 < 0) throw IllegalStateException("conexión cerrada")
            var len = (b1 and 0x7F).toLong()
            if (len == 126L) len = ((inp.read() shl 8) or inp.read()).toLong()
            else if (len == 127L) { len = 0; repeat(8) { len = (len shl 8) or inp.read().toLong() } }
            val mask = if (b1 and 0x80 != 0) ByteArray(4) { inp.read().toByte() } else null
            if (len < 0 || len + msg.size() > 32 * 1024 * 1024) throw IllegalStateException("respuesta desmesurada")
            val payload = ByteArray(len.toInt())
            var n = 0
            while (n < payload.size) { val r = inp.read(payload, n, payload.size - n); if (r < 0) throw IllegalStateException("conexión cerrada"); n += r }
            if (mask != null) for (k in payload.indices) payload[k] = (payload[k].toInt() xor mask[k % 4].toInt()).toByte()
            when (b0 and 0x0F) {
                0x8 -> throw IllegalStateException("$who cerró la conexión")
                0x9 -> { pong(payload); continue }
                0xA -> continue
                else -> {
                    msg.write(payload)
                    if (b0 and 0x80 != 0) return msg.toString("UTF-8")
                }
            }
        }
    }

    private fun pong(p: ByteArray) {
        val mask = ByteArray(4).also { random.nextBytes(it) }
        synchronized(this) {
            out.write(byteArrayOf(0x8A.toByte(), (0x80 or p.size).toByte()))
            out.write(mask)
            out.write(ByteArray(p.size) { (p[it].toInt() xor mask[it % 4].toInt()).toByte() })
            out.flush()
        }
    }
}
