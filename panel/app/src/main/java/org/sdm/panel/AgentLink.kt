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
    /** Lo que esta versión de la app sabe hacer además de lo de siempre («copias», «volumen»). */
    @Volatile private var can: Set<String> = emptySet()
    fun knows(what: String) = connected && what in can
    /** App que el ordenador tiene delante (para los perfiles automáticos): id y nombre. */
    var onActive: ((String, String) -> Unit)? = null

    /** Ha llegado algo para las teclas que enseñan datos del ordenador (PcData). */
    var onData: (() -> Unit)? = null

    /** Ha cambiado cuánto suena algún programa. */
    var onLevels: (() -> Unit)? = null

    private val lock = Any()
    private var writer: BufferedWriter? = null
    @Volatile private var current: Socket? = null
    private val waiting = ConcurrentHashMap<String, ArrayBlockingQueue<JSONObject>>()
    @Volatile private var started = false
    @Volatile private var watch: List<String> = emptyList()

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
                            thread(name = "sdm-agente-con", isDaemon = true) { serve(s) }
                        }
                    }
                } catch (_: Exception) {
                    Thread.sleep(2000) // la red del cable aún no está lista
                }
            }
        }
        // Latido: si el ordenador no lo recibe en 25 s, da la conexión por muerta y vuelve a llamar.
        thread(name = "sdm-agente-ping", isDaemon = true) {
            while (true) {
                Thread.sleep(10_000)
                if (connected) send(JSONObject().put("t", "ping"))
            }
        }
    }

    /** Una línea (o null si se cierra). Con tope: algo que no sea la app no puede llenar la memoria del móvil. */
    private fun readLine(i: java.io.InputStream, buf: java.io.ByteArrayOutputStream): String? {
        buf.reset()
        while (true) {
            val c = i.read()
            if (c < 0) return null
            if (c == '\n'.code) return buf.toString("UTF-8")
            if (buf.size() >= 2 * 1024 * 1024) return null
            buf.write(c)
        }
    }

    /** Conexiones que se esperan hacia OBS a través de la app: petición -> dónde dejarla. */
    private val tunnels = ConcurrentHashMap<String, ArrayBlockingQueue<Socket>>()

    /**
     * Conexión con un programa del ordenador (OBS) a través de SDM Escritorio, o null. Sirve cuando el firewall
     * del ordenador no deja al móvil llegar directamente: la app le llama y une los dos extremos.
     */
    fun tunnel(port: Int): Socket? {
        if (!connected) return null
        val id = UUID.randomUUID().toString()
        val q = ArrayBlockingQueue<Socket>(1)
        val no = ArrayBlockingQueue<JSONObject>(1)
        tunnels[id] = q; waiting[id] = no
        var s: Socket? = null
        try {
            send(JSONObject().put("t", "obs").put("port", port).put("id", id))
            for (i in 0 until 150) {
                s = q.poll(20, TimeUnit.MILLISECONDS)
                if (s != null || no.isNotEmpty()) break // «no»: no se puede, OBS está cerrado
            }
            return s
        } finally {
            waiting.remove(id)
            // Si llega justo al dejar de esperarla, ya no la va a usar nadie: se cierra.
            if (tunnels.remove(id) == null && s == null) q.poll(200, TimeUnit.MILLISECONDS)?.close()
        }
    }

    private fun serve(s: Socket) {
        var mine = true // false: es una conexión para OBS y ya la lleva otro
        try {
            s.tcpNoDelay = true
            s.soTimeout = 5_000
            val hi = JSONObject(readLine(s.getInputStream(), java.io.ByteArrayOutputStream()) ?: return)
            if (hi.optString("t") == "tunnel") {
                mine = tunnels.remove(hi.optString("key"))?.offer(s) != true
                return
            }
            if (hi.optString("t") != "hello") return
            s.soTimeout = 35_000
            val w = BufferedWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8))
            // Una conexión nueva sustituye a la anterior (p. ej. la app se ha reiniciado).
            synchronized(lock) {
                try { current?.close() } catch (_: Exception) {}
                current = s; writer = w
                os = hi.optString("os"); version = hi.optString("version"); build = hi.optInt("build")
                can = hi.optJSONArray("can")?.let { l -> (0 until l.length()).map { l.optString(it) }.toSet() } ?: emptySet()
                connected = true
            }
            HostDetect.confirm(os)
            Diag.log("SDM Escritorio conectado ($os, v$version, compilación $build)")
            Obs.poke() // la red del cable ya va: se busca OBS sin esperar a la siguiente vuelta
            send(watchMessage())
            if (follow.isNotEmpty() || programs.isNotEmpty() || every) send(followMessage())
            if (levels && knows("niveles")) send(levelsMessage())
            thread(isDaemon = true) { sendSounds() }
            backup()
            val inp = java.io.BufferedInputStream(s.getInputStream(), 32 * 1024)
            val buf = java.io.ByteArrayOutputStream()
            while (true) {
                val line = readLine(inp, buf) ?: break
                val m = try { JSONObject(line) } catch (_: Exception) { continue }
                when (m.optString("t")) {
                    "reply" -> waiting[m.optString("id")]?.offer(m)
                    "levels" -> { PcData.hearLevels(m.optJSONObject("l")); onLevels?.invoke() }
                    "active" -> onActive?.invoke(m.optString("app"), m.optString("name"))
                    else -> if (PcData.take(m)) onData?.invoke()
                }
            }
        } catch (_: Throwable) { // también un mensaje imposible (miles de corchetes): se cierra y ya está
        } finally {
            if (mine) {
                val gone = synchronized(lock) { (current === s).also { if (it) { connected = false; writer = null; current = null } } }
                try { s.close() } catch (_: Exception) {}
                if (gone) { PcData.clear(); Iconos.clear(); onData?.invoke(); Diag.log("SDM Escritorio desconectado") }
            }
        }
    }

    /**
     * Lo que se le pide según lo que hay en pantalla. Sale por su propio hilo: en el de la pantalla, Android no deja usar la red
     * (daba error, y la conexión se cortaba y se volvía a hacer).
     */
    private val out = java.util.concurrent.Executors.newSingleThreadExecutor { thread(start = false, name = "sdm-agente-envio", isDaemon = true) { it.run() } }
    private fun tell(m: () -> JSONObject) { if (connected) out.execute { if (connected) send(m()) } }

    /** Se ha soltado el cable: la conexión no se entera sola (tardaba más de 30 s en darse por perdida), así que se cierra ya. */
    fun drop() { try { current?.close() } catch (_: Exception) {} }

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

    /** Sonidos de las teclas (los da la pantalla principal). */
    var sounds: (() -> org.json.JSONArray)? = null

    /** Manda la lista de sonidos: la app los copia ya y así la primera pulsación suena al instante. */
    fun sendSounds() {
        if (!connected) return
        val l = try { sounds?.invoke() } catch (_: Exception) { null } ?: return
        send(JSONObject().put("t", "sounds").put("files", l))
    }

    /** Hay algo que guardar en el ordenador: la app pide la configuración y hace una copia, si no la tiene ya. */
    fun backup() {
        if (knows("copias")) send(JSONObject().put("t", "backup").put("name", java.text.SimpleDateFormat("yyyy-MM-dd HH-mm-ss", java.util.Locale.ROOT).format(java.util.Date())))
    }

    /** Una de esas copias, entera (viene a trozos). */
    fun backupRead(name: String): JSONObject {
        val out = java.io.ByteArrayOutputStream()
        while (true) {
            val r = must(JSONObject().put("t", "backup_read").put("name", name).put("at", out.size()), 8000)
            val b = android.util.Base64.decode(r.optString("data"), android.util.Base64.DEFAULT)
            out.write(b)
            if (out.size() >= r.optLong("size")) break
            if (b.isEmpty() || out.size() > 30 * 1024 * 1024) throw IllegalStateException("la copia está incompleta")
        }
        return JSONObject(out.toString("UTF-8"))
    }

    /**
     * Apps que tienen página propia (perfiles automáticos). Con ninguna, el ordenador no gasta nada en vigilar cuál
     * está delante. Con ellas, avisa con el nombre de aquí aunque en su sistema se llame de otra manera.
     */
    fun setWatch(apps: List<String>) {
        if (watch == apps) return
        watch = apps
        tell { watchMessage() }
    }

    @Volatile private var follow: Set<String> = emptySet()

    /** Qué datos del ordenador enseñan las teclas («media», «stats», «output») y qué programas tienen una de volumen. Con ninguno, no mira nada. */
    fun setFollow(what: Set<String>, volumes: List<Pair<String, String>> = emptyList(), all: Boolean = false) {
        if (follow == what && programs == volumes && every == all) return
        follow = what; programs = volumes; every = all
        tell { followMessage() }
    }

    /** Hay una página que los enseña todos. */
    @Volatile private var every = false
    @Volatile private var programs: List<Pair<String, String>> = emptyList()
    private fun followMessage() = JSONObject().put("t", "follow").also { m ->
        for (k in follow) m.put(k, true)
        if (every) m.put("all_volumes", true)
        if (programs.isNotEmpty()) m.put("volumes", org.json.JSONArray(programs.map { JSONObject().put("app", it.first).put("name", it.second) }))
    }

    @Volatile private var levels = false
    /** ¿Hay en pantalla alguna barra de volumen? Solo entonces mide el ordenador cuánto suena cada programa. */
    fun setLevels(on: Boolean) {
        if (levels == on) return
        levels = on; PcData.followLevels(on)
        if (knows("niveles")) tell { levelsMessage() }
    }
    private fun levelsMessage() = JSONObject().put("t", "levels").put("on", levels)

    /** El volumen de un programa del ordenador: cambiarlo o, sin «vol», silenciarlo y volver a oírlo. */
    fun volume(app: String, name: String, vol: Double? = null): JSONObject {
        mixes("volumen")
        return must(JSONObject().put("t", "volume").put("app", app).put("name", name).also { if (vol != null) it.put("vol", vol) })
    }

    /** Varios a la vez, cada uno con su volumen y su silencio. A los que están cerrados se les pone cuando suenen. */
    fun mood(apps: List<JSONObject>): JSONObject {
        mixes("ambientes")
        return must(JSONObject().put("t", "mood").put("apps", org.json.JSONArray(apps)), 8000)
    }
    private fun mixes(what: String) {
        if (connected && !knows(what)) throw IllegalStateException(if (os == "mac" && !knows("volumen")) "para el volumen de cada programa, el Mac necesita macOS 14.2 y el último SDM Escritorio" else "actualiza SDM Escritorio en el ordenador para usar esta tecla")
    }

    /** Las primeras versiones de la app no saben hacer lo que piden algunas teclas. */
    fun needs(min: Int) { if (connected && build in 1 until min) throw IllegalStateException("actualiza SDM Escritorio en el ordenador para usar esta tecla") }

    private fun watchMessage(): JSONObject {
        val apps = watch
        return JSONObject().put("t", "watch").put("on", apps.isNotEmpty()).put("apps", org.json.JSONArray(apps))
    }
}
