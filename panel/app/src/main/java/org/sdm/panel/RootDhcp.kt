package org.sdm.panel

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * Servidor DHCP mínimo para la red USB: el ordenador (192.168.77.2) recibe su dirección al enchufar,
 * sin configurar nada. Lo arranca HidOut con root:
 *   CLASSPATH=<apk> app_process /system/bin org.sdm.panel.RootDhcp <interfaz>
 * Solo contesta a la tarjeta de red USB del móvil (MAC 02:5d:4d:00:00:02, la que fija hid_setup.sh),
 * así nunca responde a otros aparatos del wifi. No da puerta de enlace ni DNS: el ordenador sigue
 * saliendo a internet por su red de siempre.
 */
object RootDhcp {
    private val PC_MAC = byteArrayOf(0x02, 0x5d, 0x4d, 0x00, 0x00, 0x02)
    private val SERVER = byteArrayOf(192.toByte(), 168.toByte(), 77, 1)
    private val CLIENT = byteArrayOf(192.toByte(), 168.toByte(), 77, 2)

    @JvmStatic
    fun main(args: Array<String>) {
        val iface = args.firstOrNull() ?: "usb0"
        val s = DatagramSocket(null)
        s.reuseAddress = true
        s.broadcast = true
        s.bind(InetSocketAddress(67))
        println("DHCP escuchando ($iface)")
        val buf = ByteArray(1500)
        while (true) {
            val p = DatagramPacket(buf, buf.size)
            s.receive(p)
            try { handle(s, buf.copyOf(p.length), iface) } catch (e: Exception) { println("DHCP: $e") }
        }
    }

    private fun handle(s: DatagramSocket, m: ByteArray, iface: String) {
        if (m.size < 240 || m[0].toInt() != 1) return // solo peticiones
        if (!m.copyOfRange(28, 34).contentEquals(PC_MAC)) return // solo nuestra tarjeta USB
        if (m[236] != 99.toByte() || m[237] != 130.toByte() || m[238] != 83.toByte() || m[239] != 99.toByte()) return
        // Tipo de mensaje (opción 53).
        var type = 0
        var i = 240
        while (i < m.size && m[i] != 255.toByte()) {
            val code = m[i].toInt() and 0xFF
            if (code == 0) { i++; continue }
            val len = m[i + 1].toInt() and 0xFF
            if (code == 53) type = m[i + 2].toInt() and 0xFF
            i += 2 + len
        }
        val reply = when (type) { 1 -> 2; 3 -> 5; 8 -> 5; else -> return } // DISCOVER→OFFER, REQUEST/INFORM→ACK
        val r = ByteArray(300)
        r[0] = 2; r[1] = 1; r[2] = 6
        System.arraycopy(m, 4, r, 4, 4)    // xid
        System.arraycopy(m, 10, r, 10, 2)  // flags
        if (type != 8) System.arraycopy(CLIENT, 0, r, 16, 4) // yiaddr
        System.arraycopy(SERVER, 0, r, 20, 4)                 // siaddr
        System.arraycopy(m, 28, r, 28, 16)                    // chaddr
        r[236] = 99; r[237] = 130.toByte(); r[238] = 83; r[239] = 99
        var o = 240
        fun opt(code: Int, vararg v: Byte) { r[o++] = code.toByte(); r[o++] = v.size.toByte(); for (b in v) r[o++] = b }
        opt(53, reply.toByte())
        opt(54, *SERVER)
        if (type != 8) opt(51, 0, 1, 81.toByte(), 128.toByte()) // 1 día
        opt(1, 255.toByte(), 255.toByte(), 255.toByte(), 0)
        r[o++] = 255.toByte()
        val out = r.copyOf(maxOf(o, 300))
        // La respuesta va a la dirección nueva (con su MAC fijada a mano) y también por difusión.
        try { Runtime.getRuntime().exec(arrayOf("ip", "neigh", "replace", "192.168.77.2", "lladdr", "02:5d:4d:00:00:02", "dev", iface)).waitFor() } catch (_: Exception) {}
        try { s.send(DatagramPacket(out, out.size, InetAddress.getByAddress(CLIENT), 68)) } catch (_: Exception) {}
        try { s.send(DatagramPacket(out, out.size, InetAddress.getByName("255.255.255.255"), 68)) } catch (_: Exception) {}
        println("DHCP: ${if (reply == 2) "oferta" else "confirmación"} 192.168.77.2")
    }
}
