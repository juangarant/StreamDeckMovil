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
        osFile = args.getOrNull(1)
        val s = DatagramSocket(null)
        s.reuseAddress = true
        s.broadcast = true
        s.bind(InetSocketAddress(67))
        println("DHCP escuchando ($iface)")
        val buf = ByteArray(1500)
        while (true) {
            val p = DatagramPacket(buf, buf.size)
            // Un fallo suelto (la red del cable se apaga y se enciende) no puede dejar al ordenador sin dirección.
            try { s.receive(p) } catch (e: Exception) { println("DHCP: $e"); Thread.sleep(2000); continue }
            try { handle(s, buf.copyOf(p.length), iface) } catch (e: Exception) { println("DHCP: $e") }
        }
    }

    private fun handle(s: DatagramSocket, m: ByteArray, iface: String) {
        if (m.size < 240 || m[0].toInt() != 1) return // solo peticiones
        if (!m.copyOfRange(28, 34).contentEquals(PC_MAC)) return // solo nuestra tarjeta USB
        if (m[236] != 99.toByte() || m[237] != 130.toByte() || m[238] != 83.toByte() || m[239] != 99.toByte()) return
        val opts = HashMap<Int, ByteArray>()
        var i = 240
        while (i < m.size && m[i] != 255.toByte()) {
            val code = m[i].toInt() and 0xFF
            if (code == 0) { i++; continue }
            if (i + 1 >= m.size) return
            val len = m[i + 1].toInt() and 0xFF
            if (i + 2 + len > m.size) return // opción cortada
            opts[code] = m.copyOfRange(i + 2, i + 2 + len)
            i += 2 + len
        }
        val type = opts[53]?.firstOrNull()?.toInt() ?: return
        guess(opts)
        var reply = when (type) { 1 -> 2; 3 -> 5; 8 -> 5; else -> return } // DISCOVER→OFFER, REQUEST/INFORM→ACK
        if (type == 3) {
            opts[54]?.let { if (!it.contentEquals(SERVER)) return } // ha elegido a otro servidor
            // Pide seguir con la dirección que tenía en otra red: se le dice que no y pide una nueva ya, en
            // vez de esperar varios segundos (pasa en Mac y Windows al cambiar de ordenador o de red).
            val want = opts[50] ?: m.copyOfRange(12, 16).takeIf { a -> a.any { it != 0.toByte() } }
            if (want != null && !want.contentEquals(CLIENT)) reply = 6
        }
        val r = ByteArray(300)
        r[0] = 2; r[1] = 1; r[2] = 6
        System.arraycopy(m, 4, r, 4, 4)    // xid
        System.arraycopy(m, 10, r, 10, 2)  // flags
        if (type != 8 && reply != 6) System.arraycopy(CLIENT, 0, r, 16, 4) // yiaddr
        System.arraycopy(SERVER, 0, r, 20, 4)                 // siaddr
        System.arraycopy(m, 28, r, 28, 16)                    // chaddr
        r[236] = 99; r[237] = 130.toByte(); r[238] = 83; r[239] = 99
        var o = 240
        fun opt(code: Int, vararg v: Byte) { r[o++] = code.toByte(); r[o++] = v.size.toByte(); for (b in v) r[o++] = b }
        opt(53, reply.toByte())
        opt(54, *SERVER)
        if (reply != 6) {
            if (type != 8) opt(51, 0, 1, 81.toByte(), 128.toByte()) // 1 día
            opt(1, 255.toByte(), 255.toByte(), 255.toByte(), 0)
        }
        r[o++] = 255.toByte()
        val out = r.copyOf(maxOf(o, 300))
        // La respuesta va a la dirección nueva (con su MAC fijada a mano) y también por difusión.
        try { Runtime.getRuntime().exec(arrayOf("ip", "neigh", "replace", "192.168.77.2", "lladdr", "02:5d:4d:00:00:02", "dev", iface)).waitFor() } catch (_: Exception) {}
        try { s.send(DatagramPacket(out, out.size, InetAddress.getByAddress(CLIENT), 68)) } catch (_: Exception) {}
        try { s.send(DatagramPacket(out, out.size, InetAddress.getByName("255.255.255.255"), 68)) } catch (_: Exception) {}
        println("DHCP: ${when (reply) { 2 -> "oferta"; 6 -> "no (tenía otra dirección), que pida"; else -> "confirmación" }} 192.168.77.2")
    }

    private var osFile: String? = null
    private var lastOs = ""

    /**
     * Cada sistema pide la dirección a su manera: Windows se presenta como «MSFT» y macOS pregunta siempre por
     * la opción 95 (LDAP). Es más seguro que mirar cómo lee el USB. Se deja apuntado para la app.
     */
    private fun guess(o: Map<Int, ByteArray>) {
        val vendor = o[60]?.toString(Charsets.US_ASCII).orEmpty()
        val asks = o[55]?.map { it.toInt() and 0xFF }.orEmpty()
        val os = when {
            vendor.startsWith("MSFT") -> "windows"
            95 in asks && 252 in asks -> "mac"
            28 in asks || 26 in asks || 42 in asks -> "linux"
            else -> return
        }
        if (os != lastOs) println("Ordenador: $os (pide $asks, «$vendor»)")
        lastOs = os
        try { osFile?.let { java.io.File(it).writeText(os) } } catch (_: Exception) {}
    }
}
