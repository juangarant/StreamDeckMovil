package org.sdm.panel

import android.content.Context
import android.os.SystemClock
import java.io.File
import java.io.OutputStream
import kotlin.concurrent.thread

/**
 * Teclado USB gestionado por el propio móvil (sin programa en el ordenador).
 * Necesita root (Magisk): la app abre un `su` y por él activa el teclado y envía cada pulsación.
 */
object HidOut {
    /** Carpeta de trabajo de lo que se ejecuta con root: solo root puede escribir en ella. */
    private const val D = "/data/adb/sdm"
    /** La que se usaba antes (también podía escribir en ella adb): se limpia. */
    private const val OLD = "/data/local/tmp/sdm"
    private const val CTRL = 0x01; private const val SHIFT = 0x02; private const val ALT = 0x04
    private const val GUI = 0x08; private const val ALTGR = 0x40

    private val KBD_DESC = hex("05010906a101050719e029e715002501750195088102950175088103" +
        "950575010508190129059102950175039103950675081500256505071900296581" + "00c0")
    // Teclas multimedia (Consumer Control). El mínimo es 1 para que el 0 signifique «nada pulsado»:
    // con mínimo 0, Windows tomaba el 0 como una tecla y daba la de volumen por pulsada sin soltarla.
    private val MEDIA_DESC = hex("050c0901a1011501" + "269c021901" + "2a9c0275109501" + "8100c0")

    val MEDIA = mapOf("play_pause" to 0xCD, "next" to 0xB5, "previous" to 0xB6,
        "volume_up" to 0xE9, "volume_down" to 0xEA, "mute" to 0xE2)
    private val MODS = mapOf("ctrl" to CTRL, "control" to CTRL, "shift" to SHIFT, "alt" to ALT, "option" to ALT,
        "cmd" to GUI, "command" to GUI, "win" to GUI, "super" to GUI, "meta" to GUI, "altgr" to ALTGR, "alt_gr" to ALTGR)
    private val KEYS = HashMap<String, Int>().apply {
        for (i in 0 until 26) put(('a' + i).toString(), 0x04 + i)
        for (i in 1..9) put(i.toString(), 0x1E + i - 1)
        put("0", 0x27)
        putAll(mapOf("enter" to 0x28, "return" to 0x28, "esc" to 0x29, "escape" to 0x29, "backspace" to 0x2A,
            "tab" to 0x2B, "space" to 0x2C, "capslock" to 0x39, "caps_lock" to 0x39, "printscreen" to 0x46,
            "print_screen" to 0x46, "scrolllock" to 0x47, "pause" to 0x48, "insert" to 0x49, "home" to 0x4A,
            "pageup" to 0x4B, "page_up" to 0x4B, "delete" to 0x4C, "del" to 0x4C, "end" to 0x4D,
            "pagedown" to 0x4E, "page_down" to 0x4E, "right" to 0x4F, "left" to 0x50, "down" to 0x51,
            "up" to 0x52, "menu" to 0x65))
        for (i in 1..12) put("f$i", 0x3A + i - 1)
        for (i in 13..24) put("f$i", 0x68 + i - 13)
    }

    @Volatile var ready = false
        private set
    @Volatile var problem = "Iniciando…"
        private set
    /** Ordenador de destino ("mac", "windows", "linux"): cambia los símbolos del texto y algunos atajos. */
    @Volatile var os = ""
        set(v) { if (field != v) { layout = spanish(v); field = v } }
    val mac get() = os == "mac"
    @Volatile private var layout = spanish("")
    private var proc: Process? = null
    private var out: OutputStream? = null
    private var paths = mapOf("kbd" to "/dev/hidg0", "media" to "/dev/hidg1")
    private val lock = Any()
    private val starting = java.util.concurrent.atomic.AtomicBoolean()

    /**
     * Activa (antes del script, para ver también el reenganche) un registro propio del kernel con las
     * peticiones USB del ordenador: HostDetect las usa para saber si es Windows, Mac o Linux.
     */
    private const val TRACE_ON = "T=/sys/kernel/tracing; [ -d \$T/events ] || mount -t tracefs tracefs \$T 2>/dev/null; " +
        "[ -d \$T/events ] || T=/sys/kernel/debug/tracing; I=\$T/instances/sdm; mkdir -p \$I 2>/dev/null; " +
        "if [ -e \$I/events/dwc3/dwc3_ctrl_req/enable ]; then echo 1 > \$I/events/dwc3/dwc3_ctrl_req/enable; " +
        "echo 1 > \$I/tracing_on; echo __TRON__; else I=; echo \"__TROFF__ \$(ls \$T/events 2>&1 | tr '\\n' ' ' | head -c 300)\"; fi\n"
    private const val TRACE_READ = "if [ -n \"\$I\" ]; then grep -v '^#' \$I/trace | sed 's/^/__TR__ /'; echo > \$I/trace; echo __TREND__; fi\n"
    @Volatile private var batchLines = false

    private const val HEX = "0123456789abcdef"
    private fun hexOf(b: ByteArray): String {
        val c = CharArray(b.size * 2)
        for (i in b.indices) { val v = b[i].toInt() and 0xFF; c[i * 2] = HEX[v shr 4]; c[i * 2 + 1] = HEX[v and 15] }
        return String(c)
    }
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    /** Activa el teclado USB en segundo plano (idempotente; se puede llamar a menudo). */
    fun start(ctx: Context) {
        if (ready || !starting.compareAndSet(false, true)) return
        // Los primeros reintentos son rápidos (Android suele soltar el USB unos segundos al enchufar).
        val now = SystemClock.elapsedRealtime()
        if (ready || lastTry != 0L && now - lastTry < (if (fails < 6) 5_000 else 30_000)) { starting.set(false); return }
        lastTry = now
        thread(name = "sdm-hid") {
            try { setup(ctx) } catch (e: Exception) { ready = false; problem = "Sin root (instala Magisk): ${e.message}" }
            if (ready) { lastTry = 0; fails = 0 } else fails++
            starting.set(false)
        }
    }
    @Volatile private var lastTry = 0L
    @Volatile private var fails = 0
    /** Pulsaciones seguidas que no han llegado; al llegar a 4 se reengancha el USB. */
    @Volatile private var errors = 0
    @Volatile private var force = false
    @Volatile private var lastForce = 0L

    private fun setup(ctx: Context) {
        val dir = File(ctx.filesDir, "hid").apply { mkdirs() }
        File(dir, "kbd.desc").writeBytes(KBD_DESC)
        File(dir, "media.desc").writeBytes(MEDIA_DESC)
        ctx.assets.open("hid_setup.sh").use { i -> File(dir, "hid_setup.sh").outputStream().use { i.copyTo(it) } }
        synchronized(lock) { try { proc?.destroy() } catch (_: Exception) {} }
        stopFast()
        if (force) Diag.log("Reenganchando el USB para que el ordenador vuelva a detectar el teclado")
        val p = ProcessBuilder("su").redirectErrorStream(true).start()
        val w = p.outputStream
        w.write(TRACE_ON.toByteArray())
        w.write(("mkdir -p $D && chmod 700 $D && { [ ! -d $OLD ] || { kill \$(cat $OLD/dhcp.pid) 2>/dev/null; rm -rf $OLD; }; }; " +
            "cp ${dir.absolutePath}/* $D/ && SDM_DIR=$D SDM_NET=1 SDM_FORCE=${if (force) 1 else 0} sh $D/hid_setup.sh 2>&1; echo __FIN__\n").toByteArray())
        w.flush()
        val reader = p.inputStream.bufferedReader()
        val found = HashMap<String, String>()
        var net = ""
        var ok = false
        val log = StringBuilder()
        while (true) {
            val line = reader.readLine() ?: break
            if (line == "__FIN__") break
            if (line.startsWith("__TRO")) { Diag.log(if (line == "__TRON__") "Detección del ordenador activada" else "No se puede detectar el ordenador: $line"); continue }
            log.append(line).append('\n')
            Regex("^(kbd|media) -> (/dev/hidg\\d+)$").find(line.trim())?.let { found[it.groupValues[1]] = it.groupValues[2] }
            if (line.trim() == "OK") ok = true
            Regex("^net -> (\\S+)$").find(line.trim())?.let { net = it.groupValues[1] }
        }
        Diag.log("Activar teclado USB:\n$log")
        force = false
        if (!ok || found.size < 2) {
            p.destroy()
            ready = false
            problem = if (log.contains("Permission denied") || log.isBlank()) "Sin permiso de root" else "No se pudo activar: $log"
            return
        }
        // A partir de aquí el `su` queda abierto solo para enviar pulsaciones; su salida se descarta.
        thread(name = "sdm-hid-drain", isDaemon = true) {
            try {
                reader.forEachLine {
                    if (it.contains("__OK__")) { errors = 0; return@forEachLine }
                    if (it.startsWith("__TR__ ")) { batchLines = true; HostDetect.line(it.substring(7)); return@forEachLine }
                    if (it == "__TREND__") { HostDetect.endBatch(batchLines); batchLines = false; return@forEachLine }
                    if (it.startsWith("__SO__ ")) { HostDetect.confirm(it.substring(7).trim()); return@forEachLine }
                    if (it.isNotBlank()) Diag.log("su: $it")
                    if (it.contains("__GONE__")) { ready = false; problem = "El teclado USB se ha reiniciado" }
                    if (it.contains("__ERR__")) writeFailed(it)
                }
            } catch (_: Exception) {}
            Diag.log("El su del teclado USB se ha cerrado")
            // Solo si sigue siendo el actual (al reactivar, el anterior se cierra a propósito).
            synchronized(lock) { if (proc === p) ready = false }
        }
        synchronized(lock) { proc = p; out = w; paths = found }
        startFast(ctx, found["kbd"]!!, found["media"]!!)
        synchronized(held) { held.clear() }
        errors = 0
        problem = ""
        ready = true
        netIf = net
        netUp = net.isNotEmpty()
        if (netUp) { startDhcp(ctx, net); Obs.kick() } else Diag.log("Red USB no disponible (OBS por el cable desactivado)")
    }

    /** Una pulsación no llegó; si fallan varias seguidas, el teclado USB se reengancha solo. */
    private fun writeFailed(line: String) {
        // Sin ordenador no es un fallo del teclado: no se cuenta ni se reengancha el USB. Lo comprueba
        // quien escribe, con root: Android no deja a la app leer /sys/class/udc.
        if (line.contains(NO_HOST)) { errors = 0; problem = "El móvil no está conectado al ordenador"; return }
        problem = "Una pulsación no llegó al ordenador ($line)"
        // El ordenador no recoge las pulsaciones (p. ej. Windows la primera vez): se reengancha.
        val now = SystemClock.elapsedRealtime()
        if (++errors >= 4 && (lastForce == 0L || now - lastForce > 20_000)) {
            errors = 0; lastForce = now
            force = true; lastTry = 0; ready = false
            problem = "El ordenador no recibía las pulsaciones: reconectando el teclado USB"
        }
    }

    /**
     * ¿Hay un ordenador al otro lado del cable? Lo dice el propio USB del móvil (lo mira RootHid, con root), que se entera
     * al momento. null = todavía no se sabe.
     */
    @Volatile var host: Boolean? = null
        private set
    /** Se llama en cuanto se enchufa o se desenchufa del ordenador (desde otro hilo). */
    var onHost: (() -> Unit)? = null

    private fun hostIs(on: Boolean?) {
        if (host == on) return
        host = on
        onHost?.invoke()
    }

    /** Motivo que dan RootHid y el método normal cuando no hay un ordenador al otro lado del cable. */
    const val NO_HOST = "sin ordenador conectado"

    // ---------------------------------------------------------------- escritor rápido (RootHid)

    /** Entrada del escritor rápido; null = se usa el método antiguo (un comando por informe). */
    @Volatile private var fast: java.io.OutputStream? = null
    private var fastProc: Process? = null

    /**
     * Arranca RootHid (con root): escribe cada pulsación directamente en el teclado USB, sin lanzar un
     * comando por tecla (mucho menos retraso). Si no arranca en 5 s, se sigue con el método antiguo.
     */
    private fun startFast(ctx: Context, kbdPath: String, mediaPath: String) {
        stopFast()
        val apk = ctx.applicationInfo.sourceDir
        try {
            val p = ProcessBuilder("su", "-c", "CLASSPATH=$apk exec app_process /system/bin org.sdm.panel.RootHid $kbdPath $mediaPath")
                .redirectErrorStream(true).start()
            val r = p.inputStream.bufferedReader()
            val ok = java.util.concurrent.CountDownLatch(1)
            thread(name = "sdm-hid-rapido", isDaemon = true) {
                try {
                    while (true) {
                        val l = r.readLine() ?: break
                        when {
                            l == "READY" -> { synchronized(lock) { fast = p.outputStream; fastProc = p }; ok.countDown(); Diag.log("Teclado USB: escritor rápido activo") }
                            l == "__OK__" -> errors = 0
                            l.startsWith("__USB__ ") -> if (fastProc === p) hostIs(l.endsWith("1"))
                            l.startsWith("__ERR__") -> { Diag.log("rápido: $l"); writeFailed(l) }
                            l.isNotBlank() -> Diag.log("rápido: $l")
                        }
                    }
                } catch (_: Exception) {}
                val mine = synchronized(lock) { (fastProc === p).also { if (it) { fast = null; fastProc = null } } }
                if (mine) hostIs(null)
            }
            if (!ok.await(5, java.util.concurrent.TimeUnit.SECONDS)) { p.destroy(); Diag.log("Teclado USB: escritor rápido no arrancó; método normal") }
        } catch (e: Exception) { Diag.log("Teclado USB: escritor rápido: ${e.message}") }
    }

    private fun stopFast() {
        synchronized(lock) { try { fastProc?.destroy() } catch (_: Exception) {}; fast = null; fastProc = null }
        hostIs(null)
    }

    /** Suelta todas las teclas (tras detectar el USB el ordenador, por si se quedó alguna «pulsada»). */
    fun releaseAll() {
        synchronized(held) { held.clear() }
        if (!ready) return
        thread(name = "sdm-hid-release") {
            try { write("kbd", listOf(ByteArray(8))); write("media", listOf(ByteArray(2))) } catch (_: Exception) {}
        }
    }

    // ---------------------------------------------------------------- red USB (OBS por el cable)

    /** Interfaz de la red USB (p. ej. usb0) y si está lista. */
    @Volatile var netIf = ""
        private set
    @Volatile var netUp = false
        private set

    /** Si Android quita la red USB o su dirección, se vuelve a activar todo. */
    private fun netCheck(): String = if (netIf.isEmpty()) "" else
        "ip addr show $netIf 2>/dev/null | grep -q 192.168.77.1 || echo __GONE__\n" +
        "[ -f $D/so ] && { echo \"__SO__ \$(cat $D/so)\"; rm -f $D/so; }\n" // sistema del ordenador (lo apunta RootDhcp)

    /** Servidor DHCP (con root) para que el ordenador reciba 192.168.77.2 al enchufar. */
    private fun startDhcp(ctx: Context, iface: String) {
        val apk = ctx.applicationInfo.sourceDir
        // Se para el anterior por su número de proceso (guardado en dhcp.pid), no por su nombre:
        // buscarlo por nombre encontraba también esta misma orden y la mataba antes de arrancarlo.
        val cmd = "kill \$(cat $D/dhcp.pid 2>/dev/null) 2>/dev/null; " +
            "CLASSPATH=$apk nohup app_process /system/bin org.sdm.panel.RootDhcp $iface $D/so > $D/dhcp.log 2>&1 < /dev/null & " +
            "echo \$! > $D/dhcp.pid"
        thread(isDaemon = true) {
            try {
                ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start().waitFor()
                Diag.log("Red USB lista en $iface (móvil 192.168.77.1, ordenador 192.168.77.2)")
            } catch (e: Exception) { Diag.log("DHCP: ${e.message}") }
        }
    }

    /** Comprueba que Android no haya reiniciado el USB (p. ej. al cambiar el modo USB); si es así, se reactiva. */
    fun check(ctx: Context) {
        if (!ready) { start(ctx); return }
        synchronized(lock) {
            try { out?.write(("[ -e /sys/class/hidg/hidg0 ] || echo __GONE__\n" + netCheck() + TRACE_READ).toByteArray()); out?.flush() } catch (_: Exception) { ready = false }
        }
    }

    // ---------------------------------------------------------------- envío

    /**
     * Cada informe se escribe con un límite de 2 s: si el ordenador no lo recoge (p. ej. está suspendido),
     * no bloquea las pulsaciones siguientes y queda anotado en el registro. pause = pausa entre pulsar y soltar.
     */
    private fun write(dev: String, reports: List<ByteArray>, pause: Boolean = false, secret: Boolean = false) {
        val sb = StringBuilder()
        val path = paths[dev] ?: return
        val hexes = reports.map { hexOf(it) }
        // Lo que se escribe con una tecla de texto puede ser una contraseña: no se apunta.
        Diag.log(if (secret) "$dev texto (${reports.size} informes)" else "$dev ${hexes.joinToString(" ")}")
        // Escritor rápido: cada informe directo al teclado USB.
        fast?.let { f ->
            val cmd = StringBuilder()
            hexes.forEachIndexed { i, h -> if (pause && i > 0) cmd.append("s 30\n"); cmd.append(dev).append(' ').append(h).append('\n') }
            try { synchronized(lock) { f.write(cmd.toString().toByteArray()); f.flush() }; return } catch (_: Exception) { stopFast() }
        }
        reports.forEachIndexed { i, r ->
            if (pause && i > 0) sb.append("sleep 0.03\n")
            // Sin ordenador no se toca el teclado USB: escribir mientras Android desmonta el USB (al
            // desenchufar) puede colgar el núcleo de este móvil. RootHid hace la misma comprobación.
            sb.append("if ! grep -qE '^(configured|suspended)' /sys/class/udc/*/state; then echo '__ERR__ $dev $NO_HOST'; else ")
            sb.append("timeout 1 sh -c \"printf '")
            for (b in r) sb.append('\\').append(String.format("%03o", b.toInt() and 0xFF))
            sb.append("' > ").append(path).append("\" 2>/dev/null && echo __OK__ || echo \"__ERR__ $dev ")
            sb.append(if (secret) "texto" else hexOf(r)).append("\"; fi\n")
        }
        synchronized(lock) {
            val o = out ?: throw IllegalStateException("teclado USB no activo")
            try { o.write(sb.toString().toByteArray()); o.flush() } catch (e: Exception) { ready = false; throw IllegalStateException("teclado USB desconectado") }
        }
    }

    private fun kbd(mods: Int, codes: List<Int> = emptyList()): ByteArray {
        val b = ByteArray(8)
        b[0] = mods.toByte()
        codes.distinct().take(6).forEachIndexed { i, c -> b[2 + i] = c.toByte() }
        return b
    }

    private fun combo(c: String): Pair<Int, List<Int>> {
        var mods = 0
        val codes = ArrayList<Int>()
        // «ctrl++» es Ctrl y la tecla «+».
        val plus = c.trim().let { it == "+" || it.endsWith("++") }
        for (raw in if (plus) c.trim().dropLast(1).split("+") else c.split("+")) {
            val part = raw.trim().lowercase()
            if (part.isEmpty()) continue
            val m = MODS[part]
            val k = KEYS[part]
            val l = layout[part]
            when {
                m != null -> mods = mods or m
                k != null -> codes.add(k)
                l != null && l.size == 1 -> { mods = mods or l[0].first; codes.add(l[0].second) }
                else -> throw IllegalArgumentException("tecla desconocida: $part")
            }
        }
        if (plus) codes.add(layout.getValue("+")[0].second)
        return mods to codes
    }

    /**
     * Lo que se mantiene pulsado ahora mismo (pulsar para hablar…), según la tecla del panel que lo mantiene: lo que se
     * pulse mientras tanto no lo suelta, y dos teclas con el mismo atajo no se estorban.
     */
    private val held = LinkedHashMap<String, Pair<Int, List<Int>>>()
    private fun heldKeys() = held.values.flatMap { it.second }
    /** El teclado «en reposo»: solo lo que se mantiene. */
    private fun rest() = kbd(held.values.fold(0) { m, h -> m or h.first }, heldKeys())

    fun hotkey(c: String) = synchronized(held) {
        val (m, k) = combo(c)
        // Ctrl, Mayús… de lo que se mantiene no van: harían de este atajo otro distinto.
        write("kbd", listOf(kbd(m, heldKeys() + k), rest()), pause = true)
    }
    fun hold(c: String, who: String) = synchronized(held) {
        held[who] = combo(c)
        try { write("kbd", listOf(rest())) } catch (e: Exception) { held.remove(who); throw e }
    }
    /** Suelta lo que mantenía esa tecla, si mantenía algo. Sin mirar el atajo: desde que se pulsó puede haber cambiado (otro ordenador). */
    fun letGo(who: String) { synchronized(held) { if (held.remove(who) != null) write("kbd", listOf(rest())) } }
    fun media(key: String) {
        val u = MEDIA[key] ?: throw IllegalArgumentException("tecla multimedia desconocida: $key")
        write("media", listOf(byteArrayOf((u and 0xFF).toByte(), (u shr 8).toByte()), ByteArray(2)), pause = true)
    }
    fun text(t: String) {
        val map = layout
        val reports = ArrayList<ByteArray>()
        val missing = LinkedHashSet<String>()
        var i = 0
        while (i < t.length) {
            val n = Character.charCount(t.codePointAt(i))
            val ch = t.substring(i, i + n)
            i += n
            val seq = map[ch]
            if (seq == null) { if (ch != "\r") missing.add(ch); continue }
            for ((m, c) in seq) { reports.add(kbd(m, listOf(c))); reports.add(kbd(0)) }
        }
        // Al terminar, vuelve lo que se mantenía (mientras se escribe, no: saldrían atajos en vez de letras).
        if (reports.isNotEmpty()) synchronized(held) { if (held.isNotEmpty()) reports.add(rest()); write("kbd", reports, secret = true) }
        if (missing.isNotEmpty()) throw IllegalStateException("un teclado no puede escribir: ${missing.joinToString(" ")}")
    }

    /** Carácter → pulsaciones (modificadores, tecla) con el teclado en español (España). */
    private fun spanish(os: String): Map<String, List<Pair<Int, Int>>> {
        val ag = if (os == "mac") ALT else ALTGR
        val m = HashMap<String, List<Pair<Int, Int>>>()
        for ((name, code) in KEYS) if (name.length == 1) {
            m[name] = listOf(0 to code)
            if (name[0].isLetter()) m[name.uppercase()] = listOf(SHIFT to code)
        }
        m[" "] = listOf(0 to 0x2C); m["\n"] = listOf(0 to 0x28); m["\t"] = listOf(0 to 0x2B)
        m["ñ"] = listOf(0 to 0x33); m["Ñ"] = listOf(SHIFT to 0x33); m["ç"] = listOf(0 to 0x31); m["Ç"] = listOf(SHIFT to 0x31)
        "!\"·$%&/()=".forEachIndexed { i, c -> m[c.toString()] = listOf(SHIFT to (if (i == 9) 0x27 else 0x1E + i)) }
        val simple = listOf(
            "'" to (0 to 0x2D), "?" to (SHIFT to 0x2D), "¡" to (0 to 0x2E), "¿" to (SHIFT to 0x2E),
            "+" to (0 to 0x30), "*" to (SHIFT to 0x30), "," to (0 to 0x36), ";" to (SHIFT to 0x36),
            "." to (0 to 0x37), ":" to (SHIFT to 0x37), "-" to (0 to 0x38), "_" to (SHIFT to 0x38),
            "<" to (0 to 0x64), ">" to (SHIFT to 0x64), "º" to (0 to 0x35), "ª" to (SHIFT to 0x35),
            "\\" to (ag to 0x35), "|" to (ag to 0x1E), "@" to (ag to 0x1F), "#" to (ag to 0x20),
            "€" to (ag to 0x08), "¬" to (ag to 0x23), "[" to (ag to 0x2F), "]" to (ag to 0x30),
            "{" to (ag to 0x34), "}" to (ag to 0x31))
        for ((c, k) in simple) m[c] = listOf(k)
        // «~»: en Mac y Windows es una tecla muerta (necesita un espacio detrás); en Linux sale sola.
        m["~"] = when (os) {
            "mac" -> listOf(ag to 0x33, 0 to 0x2C)
            "windows" -> listOf(ag to 0x21, 0 to 0x2C)
            else -> listOf(ag to 0x21)
        }
        val dead = listOf((0 to 0x34) to "áéíóú", (0 to 0x2F) to "àèìòù", (SHIFT to 0x34) to "äëïöü", (SHIFT to 0x2F) to "âêîôû")
        for ((d, vowels) in dead) vowels.forEachIndexed { i, v ->
            val base = KEYS["aeiou"[i].toString()]!!
            m[v.toString()] = listOf(d, 0 to base)
            m[v.uppercase()] = listOf(d, SHIFT to base)
        }
        // El acento solo: con un espacio detrás. En Linux, «´» y «¨» con espacio dan «'» y «"»: se pulsan dos veces.
        val twice = os == "linux"
        m["´"] = listOf(0 to 0x34, if (twice) 0 to 0x34 else 0 to 0x2C); m["`"] = listOf(0 to 0x2F, 0 to 0x2C)
        m["^"] = listOf(SHIFT to 0x2F, 0 to 0x2C); m["¨"] = listOf(SHIFT to 0x34, if (twice) SHIFT to 0x34 else 0 to 0x2C)
        return m
    }
}
