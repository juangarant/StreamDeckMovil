package org.sdm.panel

import android.os.SystemClock
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * OBS por el cable: el móvil habla directamente con el servidor WebSocket de OBS (v5) a través de la
 * red USB (el ordenador es 192.168.77.2). Sin librerías: un cliente WebSocket mínimo basta.
 * Si OBS no responde, las teclas de OBS usan su atajo de teclado (como antes).
 */
object Obs {
    /** Dirección del ordenador en la red USB (la da el servidor DHCP del móvil). */
    const val PC = "192.168.77.2"

    /** ¿Responde OBS? (por cualquiera de las conexiones). */
    val connected get() = main.connected || bg.connected
    val problem get() = main.problem.ifEmpty { bg.problem }

    /**
     * Dónde buscar OBS. Con la red del cable activa, primero el ordenador al otro lado del cable, si lo hay
     * (OBS escucha en todas sus redes, así que vale aunque en «Equipo» ponga la IP del wifi);
     * después, la dirección escrita en Ajustes, si es otra.
     */
    private fun targets(cfg: JSONObject): List<Pair<String, Int>> {
        val o = cfg.optJSONObject("obs") ?: JSONObject()
        val port = o.optInt("port", 4455)
        var host = o.optString("host", "").trim()
        if (host.isEmpty() || host == "localhost" || host == "127.0.0.1") host = PC
        val list = ArrayList<Pair<String, Int>>()
        if (HidOut.netUp && HidOut.host != false) list.add(PC to port)
        if (host != PC || !HidOut.netUp) list.add(host to port)
        return list
    }

    /**
     * Las pulsaciones van por su propia conexión ([main]); los estados y las miniaturas por otra ([bg]),
     * así una consulta nunca retrasa una tecla.
     */
    private val main = Client()
    private val bg = Client()

    /** Conexiones abiertas ahora mismo. */
    private val conns: MutableSet<Conn> = ConcurrentHashMap.newKeySet()

    /**
     * Se ha soltado el cable: las conexiones no se enteran solas (la de las teclas, hasta la siguiente pulsación) y lo que se
     * sabía de OBS ya no vale. Se cierran sin esperar a lo que esté a medias, que así falla ya.
     */
    fun drop() {
        for (c in conns) c.close()
        for (c in listOf(main, bg, th)) c.connected = false
        forget()
        poke()
    }

    /** La red del cable acaba de (re)activarse: se reconecta con OBS ya, sin esperar a los reintentos. */
    fun kick() {
        soundReady = false
        drop()
        thread(isDaemon = true) { bg.reset(); poke(); main.reset(); th.reset() }
    }

    /** Nombre de la fuente de sonidos en OBS: que se vea claro qué es y quién la ha creado. */
    const val SOUND_INPUT = "🔊 Sonidos del móvil (SDM Panel)"
    private val OLD_SOUND_INPUTS = listOf("SDM Sonidos")
    @Volatile private var soundReady = false

    /**
     * Sonido por el ordenador (y en el directo): OBS lo reproduce con la fuente [SOUND_INPUT], que lee el
     * archivo del móvil por el cable (http://192.168.77.1:7880/sonidos/…). Todo es automático:
     *  - se crea sola la primera vez (o se renombra la antigua) con «Monitorizar y emitir», para que suene
     *    en tus auriculares y en el directo;
     *  - se añade a todas las escenas, bloqueada (es solo audio: no se ve);
     *  - antes de cada sonido se comprueba que está en la escena que se emite.
     */
    fun playSound(cfg: JSONObject, file: String, volume: Double) {
        val input = SOUND_INPUT
        val url = "http://192.168.77.1:${EditorServer.PORT}/sonidos/" + java.net.URLEncoder.encode(file, "UTF-8").replace("+", "%20")
        // Por la conexión de los estados: son muchas peticiones seguidas y no deben retrasar una tecla.
        fun r(type: String, d: JSONObject? = null) = bg.request(cfg, type, d, false)
        fun tryR(type: String, d: JSONObject? = null) = try { r(type, d) } catch (_: ObsError) { null }
        val settings = JSONObject().put("is_local_file", false).put("input", url)
            .put("restart_on_activate", false).put("close_when_inactive", false).put("clear_on_media_end", true)
            .put("looping", false).put("hw_decode", false).put("buffering_mb", 1).put("reconnect_delay_sec", 1)
        val scene = r("GetCurrentProgramScene").optString("currentProgramSceneName")

        if (!soundReady) {
            var exists = tryR("GetInputSettings", JSONObject().put("inputName", input)) != null
            if (!exists) for (old in OLD_SOUND_INPUTS) {
                if (tryR("SetInputName", JSONObject().put("inputName", old).put("newInputName", input)) != null) { exists = true; break }
            }
            if (!exists) {
                r("CreateInput", JSONObject().put("sceneName", scene).put("inputName", input)
                    .put("inputKind", "ffmpeg_source").put("inputSettings", settings).put("sceneItemEnabled", true))
                Diag.log("OBS: creada la fuente «$input»")
            }
            tryR("SetInputAudioMonitorType", JSONObject().put("inputName", input).put("monitorType", "OBS_MONITORING_TYPE_MONITOR_AND_OUTPUT"))
            // En todas las escenas, bloqueada.
            val scenes = tryR("GetSceneList")?.optJSONArray("scenes") ?: JSONArray()
            for (k in 0 until scenes.length()) addSoundTo(cfg, scenes.getJSONObject(k).optString("sceneName"))
            soundReady = true
        }
        addSoundTo(cfg, scene)
        r("SetInputSettings", JSONObject().put("inputName", input).put("inputSettings", settings).put("overlay", true))
        tryR("SetInputVolume", JSONObject().put("inputName", input).put("inputVolumeMul", volume.coerceIn(0.0, 1.0)))
        tryR("SetInputMute", JSONObject().put("inputName", input).put("inputMuted", false))
        r("TriggerMediaInputAction", JSONObject().put("inputName", input).put("mediaAction", "OBS_WEBSOCKET_MEDIA_INPUT_ACTION_RESTART"))
    }

    /** Que la fuente de sonidos esté en esa escena (visible para que suene) y bloqueada. */
    private fun addSoundTo(cfg: JSONObject, scene: String) {
        if (scene.isEmpty()) return
        val id = try {
            bg.request(cfg, "GetSceneItemId", JSONObject().put("sceneName", scene).put("sourceName", SOUND_INPUT), false).optInt("sceneItemId", -1)
        } catch (_: ObsError) {
            try { bg.request(cfg, "CreateSceneItem", JSONObject().put("sceneName", scene).put("sourceName", SOUND_INPUT).put("sceneItemEnabled", true), false).optInt("sceneItemId", -1) }
            catch (_: ObsError) { -1 }
        }
        if (id < 0) return
        try {
            bg.request(cfg, "SetSceneItemEnabled", JSONObject().put("sceneName", scene).put("sceneItemId", id).put("sceneItemEnabled", true), false)
            bg.request(cfg, "SetSceneItemLocked", JSONObject().put("sceneName", scene).put("sceneItemId", id).put("sceneItemLocked", true), false)
        } catch (_: ObsError) {}
    }

    /** Petición de una tecla. Devuelve responseData; lanza una excepción si OBS no está disponible. */
    fun request(cfg: JSONObject, type: String, data: JSONObject? = null, quick: Boolean = false): JSONObject {
        if (type == "ToggleSourceVisibility") return toggleSource(main, cfg, data?.optString("sourceName").orEmpty())
        // Acciones que OBS hace con varias peticiones (como en el plugin de OBS de Elgato).
        when (type) {
            "ToggleSourceFilter" -> {
                val d = JSONObject().put("sourceName", data?.optString("sourceName").orEmpty()).put("filterName", data?.optString("filterName").orEmpty())
                val on = main.request(cfg, "GetSourceFilter", d, quick).optBoolean("filterEnabled")
                return main.request(cfg, "SetSourceFilterEnabled", JSONObject(d.toString()).put("filterEnabled", !on), false)
            }
            "SaveScreenshot" -> return main.request(cfg, "TriggerHotkeyByName", JSONObject().put("hotkeyName", "OBSBasic.Screenshot"), quick)
            "ToggleStudioMode" -> {
                val on = main.request(cfg, "GetStudioModeEnabled", null, quick).optBoolean("studioModeEnabled")
                return main.request(cfg, "SetStudioModeEnabled", JSONObject().put("studioModeEnabled", !on), false)
            }
            // El mezclador, con un toque: silenciar. (Arrastrando, el volumen: Local.volume.)
            "VolumeSlider" -> return main.request(cfg, "ToggleInputMute", JSONObject().put("inputName", data?.optString("inputName").orEmpty()), quick)
            "Panic" -> return panic(cfg, data?.optString("sceneName").orEmpty())
            "CreateText" -> return createText(cfg, data?.optString("inputName").orEmpty(), data?.optString("text").orEmpty())
            "StopSounds" -> {
                AgentLink.send(JSONObject().put("t", "stop_sounds")) // también los que suenan por el ordenador
            }
        }
        when (type) {
            "StopSounds" -> return try {
                main.request(cfg, "TriggerMediaInputAction", JSONObject().put("inputName", SOUND_INPUT).put("mediaAction", "OBS_WEBSOCKET_MEDIA_INPUT_ACTION_STOP"), quick)
            } catch (_: ObsError) { JSONObject() } // aún no ha sonado nada
        }
        return main.request(cfg, type, data, quick)
    }

    // ---------------------------------------------------------------- emergencia

    /** Lo que había al tocar «Emergencia»: qué micrófonos estaban abiertos y de qué escena se venía. null = no está puesta. */
    private class Before(val scene: String, val to: String) { val mics = ArrayList<String>() }
    @Volatile private var before: Before? = null
    val panicking get() = before != null

    /**
     * Botón de emergencia: cierra los micrófonos, para los sonidos y pone la escena elegida. Al tocarlo otra vez, lo deja como
     * estaba. Lo primero son los micrófonos, y nada impide lo siguiente: si algo falla, se hace el resto y se dice al final.
     */
    @Synchronized private fun panic(cfg: JSONObject, scene: String): JSONObject {
        fun r(type: String, d: JSONObject? = null, quick: Boolean = false) = main.request(cfg, type, d, quick)
        val wrong = ArrayList<String>()
        fun tryR(what: String, type: String, d: JSONObject) = try { r(type, d); true } catch (e: ObsError) { wrong.add(what); false }
        fun now() = r("GetCurrentProgramScene").optString("currentProgramSceneName")
        val b = before
        if (b != null) {
            for (m in b.mics.toList()) { tryR("abrir «$m»", "SetInputMute", JSONObject().put("inputName", m).put("inputMuted", false)); b.mics.remove(m) }
            // Si mientras tanto se ha cambiado de escena a mano, se queda esa.
            if (b.to.isNotEmpty() && now() == b.to) tryR("volver a «${b.scene}»", "SetCurrentProgramScene", JSONObject().put("sceneName", b.scene))
            before = null
        } else {
            AgentLink.send(JSONObject().put("t", "stop_sounds")) // también sin OBS
            val open = mics(main, cfg).filter { try { !r("GetInputMute", JSONObject().put("inputName", it)).optBoolean("inputMuted") } catch (_: ObsError) { false } }
            val n = Before(now(), scene); before = n
            for (m in open) if (tryR("silenciar «$m»", "SetInputMute", JSONObject().put("inputName", m).put("inputMuted", true))) n.mics.add(m)
            try { r("TriggerMediaInputAction", JSONObject().put("inputName", SOUND_INPUT).put("mediaAction", "OBS_WEBSOCKET_MEDIA_INPUT_ACTION_STOP")) } catch (_: ObsError) {} // aún no ha sonado nada
            if (scene.isNotEmpty() && scene != n.scene) tryR("poner la escena «$scene»", "SetCurrentProgramScene", JSONObject().put("sceneName", scene))
        }
        if (wrong.isNotEmpty()) throw ObsError("OBS no ha podido ${wrong.joinToString(", ")}")
        return JSONObject()
    }

    /** Los micrófonos de OBS: los de Ajustes → Audio y las fuentes que capturan una entrada de audio. */
    private fun mics(cl: Client, cfg: JSONObject): Set<String> {
        val out = LinkedHashSet<String>()
        val sp = cl.request(cfg, "GetSpecialInputs", null, false)
        for (i in 1..4) if (!sp.isNull("mic$i")) sp.optString("mic$i").takeIf { it.isNotEmpty() }?.let { out.add(it) }
        val l = cl.request(cfg, "GetInputList", null, false).optJSONArray("inputs") ?: JSONArray()
        for (i in 0 until l.length()) { val o = l.optJSONObject(i) ?: continue; if ("input_capture" in o.optString("inputKind")) out.add(o.optString("inputName")) }
        return out
    }

    // ---------------------------------------------------------------- textos

    /** Crea un texto en la escena que se ve (para un contador o una cuenta atrás). Cada sistema tiene el suyo. */
    private fun createText(cfg: JSONObject, name: String, text: String): JSONObject {
        val kinds = main.request(cfg, "GetInputKindList", JSONObject().put("unversioned", false), false).optJSONArray("inputKinds") ?: JSONArray()
        val kind = (0 until kinds.length()).map { kinds.optString(it) }.filter { it.startsWith("text_") }.maxOrNull() ?: throw ObsError("este OBS no tiene fuentes de texto")
        val scene = main.request(cfg, "GetCurrentProgramScene", null, false).optString("currentProgramSceneName")
        return main.request(cfg, "CreateInput", JSONObject().put("sceneName", scene).put("inputName", name).put("inputKind", kind)
            .put("inputSettings", JSONObject().put("text", text)).put("sceneItemEnabled", true), false)
    }

    /** Cambia lo que dice un texto de OBS. Por la conexión de los estados: no debe retrasar una tecla. */
    fun setText(cfg: JSONObject, input: String, text: String) {
        bg.request(cfg, "SetInputSettings", JSONObject().put("inputName", input).put("inputSettings", JSONObject().put("text", text)).put("overlay", true), true)
    }

    private class Client {
        @Volatile var connected = false
        @Volatile var problem = ""
        private var conn: Conn? = null
        private val lock = Any()
        @Volatile private var downUntil = 0L

        fun request(cfg: JSONObject, type: String, data: JSONObject?, quick: Boolean): JSONObject {
            if (quick && SystemClock.elapsedRealtime() < downUntil) throw IllegalStateException(problem.ifEmpty { "OBS no disponible" })
            synchronized(lock) {
                var reached = false
                for (attempt in 1..2) {
                    val fresh = conn == null // recién abierta: si falla, reintentar sería esperar dos veces
                    var sent = false
                    try {
                        if (conn == null) { conn = open(cfg, 0); connected = true; problem = ""; downUntil = 0 }
                        val c = conn!!
                        val id = UUID.randomUUID().toString()
                        c.send(JSONObject().put("op", 6).put("d", JSONObject().put("requestType", type).put("requestId", id)
                            .put("requestData", data ?: JSONObject())))
                        sent = true
                        while (true) {
                            val m = JSONObject(c.recv())
                            if (m.optInt("op") != 7) continue
                            val d = m.getJSONObject("d")
                            if (d.optString("requestId") != id) continue
                            val st = d.optJSONObject("requestStatus")
                            if (st != null && !st.optBoolean("result")) {
                                throw ObsError("OBS: ${st.optString("comment", "código " + st.optInt("code"))}")
                            }
                            return d.optJSONObject("responseData") ?: JSONObject()
                        }
                    } catch (e: ObsError) {
                        throw e
                    } catch (e: Exception) {
                        close()
                        reached = reached || sent
                        // OBS la tiene, pero no ha contestado a tiempo (abriendo una escena pesada…). Mandarla otra vez, o
                        // probar con su atajo, desharía lo que ha hecho: cortaría el directo que acaba de empezar.
                        if (sent && e is java.net.SocketTimeoutException && ONCE.containsMatchIn(type))
                            throw ObsError("OBS tarda en contestar: mira si ya lo ha hecho antes de volver a pulsar")
                        if (fresh || attempt == 2) {
                            problem = e.message ?: e.toString()
                            downUntil = SystemClock.elapsedRealtime() + 2000
                            val m = if (problem.startsWith("OBS")) problem else "OBS no responde por el cable ($problem)"
                            throw if (reached) Unanswered(m) else IllegalStateException(m)
                        }
                    }
                }
            }
            throw IllegalStateException("OBS no responde")
        }

        fun close() { connected = false; conn?.close(); conn = null }
        fun reset() { synchronized(lock) { close(); downUntil = 0 } }
    }

    /** OBS ha recibido la petición: no hay que repetirla de otra manera (con su atajo). */
    class ObsError(msg: String) : Exception(msg)
    /** Se le ha mandado, pero no ha contestado: puede que lo haya hecho y puede que no. */
    class Unanswered(msg: String) : IllegalStateException(msg)

    /** Peticiones que, repetidas, no dan lo mismo. */
    private val ONCE = Regex("^(Toggle|Trigger|Save|Split|Create)")

    private fun toggleSource(cl: Client, cfg: JSONObject, source: String): JSONObject {
        val scene = cl.request(cfg, "GetCurrentProgramScene", null, false).optString("currentProgramSceneName")
        val item = cl.request(cfg, "GetSceneItemId", JSONObject().put("sceneName", scene).put("sourceName", source), false).optInt("sceneItemId", -1)
        if (item < 0) throw IllegalStateException("la escena actual no tiene la fuente «$source»")
        val on = cl.request(cfg, "GetSceneItemEnabled", JSONObject().put("sceneName", scene).put("sceneItemId", item), false).optBoolean("sceneItemEnabled", true)
        return cl.request(cfg, "SetSceneItemEnabled", JSONObject().put("sceneName", scene).put("sceneItemId", item).put("sceneItemEnabled", !on), false)
    }

    // ---------------------------------------------------------------- conexión

    /**
     * Abre una conexión con OBS. [subs] = avisos que se quieren recibir (0 = ninguno; las peticiones
     * van por una conexión y los niveles de audio, que llegan ~20 veces por segundo, por otra).
     */
    private fun open(cfg: JSONObject, subs: Int): Conn {
        var s = Socket()
        var host = ""; var port = 0
        var err: Exception? = null
        val all = targets(cfg)
        val port0 = all.firstOrNull()?.second ?: throw IllegalStateException("el móvil no está conectado al ordenador")
        // Si la última vez solo se llegó a través de SDM Escritorio, se empieza por ahí.
        if (viaAgent) {
            val t = AgentLink.tunnel(port0)
            if (t != null) { s = t; host = "127.0.0.1"; port = port0 } else viaAgent = false
        }
        if (host.isEmpty()) for ((h, p) in all) {
            try { s = Socket(); s.connect(InetSocketAddress(h, p), if (h == PC) 700 else 1500); host = h; port = p; err = null; break }
            catch (e: Exception) { err = e; try { s.close() } catch (_: Exception) {} }
        }
        if (err != null) AgentLink.tunnel(port0)?.let {
            s = it; host = "127.0.0.1"; port = port0; err = null
            if (!viaAgent) Diag.log("OBS: el ordenador no deja llegar directamente; va por SDM Escritorio")
            viaAgent = true
        }
        err?.let { throw IllegalStateException(if (it.message?.contains("ECONNREFUSED") == true)
            "el ordenador no acepta la conexión en el puerto $port0: ¿está activado el servidor WebSocket en OBS?" else it.message ?: it.toString()) }
        s.soTimeout = 3000
        s.tcpNoDelay = true
        val c = Conn(s)
        try {
            // Petición de apertura del WebSocket.
            val key = Base64.encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) }, Base64.NO_WRAP)
            c.out.write(("GET / HTTP/1.1\r\nHost: $host:$port\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Protocol: obswebsocket.json\r\n\r\n").toByteArray())
            c.out.flush()
            val status = c.readLine()
            while (c.readLine().isNotEmpty()) { }
            if (!status.contains(" 101")) throw IllegalStateException("OBS respondió: $status")
            // Saludo de OBS (op 0) y presentación (op 1), con contraseña si la pide.
            val hello = JSONObject(c.recv()).getJSONObject("d")
            val ident = JSONObject().put("rpcVersion", 1).put("eventSubscriptions", subs)
            hello.optJSONObject("authentication")?.let { a ->
                val pw = cfg.optJSONObject("obs")?.optString("password").orEmpty()
                if (pw.isEmpty()) { refused = true; throw IllegalStateException("OBS pide contraseña: escríbela en Editar → Ajustes → OBS") }
                val secret = b64(sha256(pw + a.getString("salt")))
                ident.put("authentication", b64(sha256(secret + a.getString("challenge"))))
            }
            c.send(JSONObject().put("op", 1).put("d", ident))
            // Si la contraseña no es la suya, OBS cuelga.
            val op = try { JSONObject(c.recv()).optInt("op") } catch (_: IllegalStateException) { 0 }
            if (op != 2) { refused = true; throw IllegalStateException("OBS no acepta la contraseña: revísala en Editar → Ajustes → OBS") }
            refused = false
        } catch (e: Exception) { c.close(); throw e }
        if (subs == 0) Diag.log("OBS conectado en $host:$port")
        return c
    }

    /** Se llega a OBS a través de SDM Escritorio (el firewall no deja ir directamente). */
    @Volatile private var viaAgent = false
    /** La contraseña no vale: hasta que se cambie, se prueba solo de vez en cuando (OBS avisa de cada intento). */
    @Volatile private var refused = false

    private fun sha256(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    /** Una conexión WebSocket mínima (texto, con máscara, ping/pong y fragmentos). */
    private class Conn(val sock: Socket) {
        private val random = SecureRandom()
        val inp: InputStream = java.io.BufferedInputStream(sock.getInputStream(), 32 * 1024)
        val out: OutputStream = sock.getOutputStream()

        init { conns.add(this) }

        fun close() { conns.remove(this); try { sock.close() } catch (_: Exception) {} }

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

        /** Como [recv], pero devuelve null si en un rato no llega nada (los avisos de OBS pueden tardar horas). */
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
                    0x8 -> throw IllegalStateException("OBS cerró la conexión")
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

    // ---------------------------------------------------------------- niveles de audio (2.ª conexión)

    /** Nivel actual (0..1, escala de dB) de cada fuente de audio, para la barrita de las teclas de micro. */
    val levels = ConcurrentHashMap<String, Float>()
    @Volatile var levelsAt = 0L
    @Volatile private var meter: Thread? = null

    private fun startMeters() {
        if (meter != null) return
        meter = thread(name = "sdm-obs-niveles", isDaemon = true) {
            while (true) {
                val cfg = deckCfg
                if (cfg == null || !HidOut.netUp || !connected || !hasMeterKeys(cfg)) { levels.clear(); Thread.sleep(2000); continue }
                var c: Conn? = null
                try {
                    c = open(cfg, 1 shl 16) // InputVolumeMeters
                    c.sock.soTimeout = 5000
                    var checked = SystemClock.elapsedRealtime()
                    while (true) {
                        // Cada 2 s: ¿sigue haciendo falta? (sin teclas de micro, sin cable o sin OBS, se cierra)
                        if (SystemClock.elapsedRealtime() - checked > 2000) {
                            checked = SystemClock.elapsedRealtime()
                            val now = deckCfg
                            if (now == null || !HidOut.netUp || !connected || !hasMeterKeys(now)) break
                        }
                        val m = JSONObject(c.recv())
                        if (m.optInt("op") != 5) continue
                        val d = m.optJSONObject("d") ?: continue
                        if (d.optString("eventType") != "InputVolumeMeters") continue
                        val inputs = d.optJSONObject("eventData")?.optJSONArray("inputs") ?: continue
                        for (i in 0 until inputs.length()) {
                            val inp = inputs.optJSONObject(i) ?: continue
                            val ch = inp.optJSONArray("inputLevelsMul") ?: continue
                            var peak = 0.0
                            for (k in 0 until ch.length()) peak = maxOf(peak, ch.optJSONArray(k)?.optDouble(1, 0.0) ?: 0.0)
                            // -60 dB … 0 dB → 0 … 1
                            val db = if (peak <= 0.000001) -60.0 else 20 * Math.log10(peak)
                            levels[inp.optString("inputName")] = ((db + 60) / 60).coerceIn(0.0, 1.0).toFloat()
                        }
                        levelsAt = SystemClock.elapsedRealtime()
                    }
                } catch (_: Exception) {
                    levels.clear()
                    Thread.sleep(2000)
                } finally { c?.close() }
            }
        }
    }

    private fun hasMeterKeys(cfg: JSONObject) = anyKey(cfg) { it.optString("type") == "obs" && it.optString("request") in setOf("ToggleInputMute", "VolumeSlider") }

    private fun anyKey(cfg: JSONObject, f: (JSONObject) -> Boolean): Boolean {
        val pages = cfg.optJSONArray("pages") ?: return false
        for (p in 0 until pages.length()) {
            val keys = pages.optJSONObject(p)?.optJSONArray("keys") ?: continue
            for (k in 0 until keys.length()) { val a = keys.optJSONObject(k)?.optJSONObject("action") ?: continue; if (f(a)) return true }
        }
        return false
    }

    // ---------------------------------------------------------------- listas y estados

    /** Escenas y fuentes de audio/vídeo, para el editor. */
    fun lists(cfg: JSONObject): JSONObject {
        val scenes = bg.request(cfg, "GetSceneList", null, false).optJSONArray("scenes") ?: JSONArray()
        val inputs = bg.request(cfg, "GetInputList", null, false).optJSONArray("inputs") ?: JSONArray()
        val sn = JSONArray()
        for (k in scenes.length() - 1 downTo 0) sn.put(scenes.getJSONObject(k).optString("sceneName"))
        val inn = JSONArray(); val texts = JSONArray()
        for (k in 0 until inputs.length()) { val i = inputs.getJSONObject(k); inn.put(i.optString("inputName")); if (i.optString("inputKind").startsWith("text_")) texts.put(i.optString("inputName")) }
        // Filtros de cada fuente y escena (para la acción «Activar / desactivar un filtro»).
        val filters = JSONObject()
        val all = ArrayList<String>()
        for (k in 0 until sn.length()) all.add(sn.getString(k))
        for (k in 0 until inn.length()) all.add(inn.getString(k))
        for (src in all.take(60)) {
            try {
                val fl = bg.request(cfg, "GetSourceFilterList", JSONObject().put("sourceName", src), false).optJSONArray("filters") ?: continue
                if (fl.length() == 0) continue
                val names = JSONArray()
                for (k in 0 until fl.length()) names.put(fl.getJSONObject(k).optString("filterName"))
                filters.put(src, names)
            } catch (_: ObsError) {}
        }
        return JSONObject().put("scenes", sn).put("inputs", inn).put("texts", texts).put("filters", filters)
    }

    /** Estados en vivo (grabando, en directo, silenciado…) de cada tecla («página:posición»). */
    val states = ConcurrentHashMap<String, KeyState>()

    /**
     * Contadores de tiempo (grabando / en directo): el móvil los cuenta con su propio reloj a partir del
     * tiempo que dio OBS, así el número avanza segundo a segundo sin saltos ni retraso ([at]: SystemClock.elapsedRealtime).
     */
    class Timer(val prefix: String, val baseMs: Long, val at: Long, val paused: Boolean) {
        fun label(now: Long): String {
            val ms = baseMs + if (paused) 0 else now - at
            val t = ms / 1000
            return prefix + String.format(Locale.ROOT, "%d:%02d:%02d", t / 3600, (t / 60) % 60, t % 60)
        }
    }
    val timers = ConcurrentHashMap<String, Timer>()

    /**
     * Datos para la barra de estado del panel (lo que enseña OBS abajo): directo, grabación, fps,
     * fotogramas perdidos, bitrate y CPU. null = OBS no conectado.
     */
    class Bar(
        val live: Timer?, val rec: Timer?, val fps: Double, val cpu: Double,
        val dropped: Long, val droppedPct: Double, val kbps: Int, val congestion: Double,
    )
    @Volatile var bar: Bar? = null
    private var lastBytes = -1L
    private var lastBytesAt = 0L
    private var kbps = 0

    /** Lo que va mal ahora mismo en el directo, para decirlo en el panel (null = nada). */
    @Volatile var alert: String? = null
    private val watch = Avisos()
    private var micList: Set<String> = emptySet()
    private var micListAt = 0L

    /** ¿Están silenciados todos los micrófonos? null: no hay, o es a propósito (la tecla de emergencia, o la de hablar). */
    private fun allMuted(cfg: JSONObject, now: Long): Boolean? {
        if (panicking || anyKey(cfg) { it.optBoolean("ptt") }) return null
        return try {
            if (micListAt == 0L || now - micListAt > 30_000) { micList = mics(bg, cfg); micListAt = now }
            if (micList.isEmpty()) null
            else micList.all { m -> try { bg.request(cfg, "GetInputMute", JSONObject().put("inputName", m), true).optBoolean("inputMuted") } catch (_: ObsError) { true } }
        } catch (_: ObsError) { null }
    }

    private fun computeBar(cfg: JSONObject) {
        val now = SystemClock.elapsedRealtime()
        val stats = try { bg.request(cfg, "GetStats", null, true) } catch (e: ObsError) { JSONObject() }
        val st = try { bg.request(cfg, "GetStreamStatus", null, true) } catch (e: ObsError) { JSONObject() }
        val rc = try { bg.request(cfg, "GetRecordStatus", null, true) } catch (e: ObsError) { JSONObject() }
        val live = st.optBoolean("outputActive")
        var dropped = 0L; var total = 0L
        if (live) {
            dropped = st.optLong("outputSkippedFrames"); total = st.optLong("outputTotalFrames")
            // Bitrate: lo enviado desde la última vez, en kbit/s (suavizado para que no baile).
            val bytes = st.optLong("outputBytes")
            if (lastBytes in 0..bytes && now > lastBytesAt) {
                val k = ((bytes - lastBytes) * 8 / (now - lastBytesAt)).toInt()
                kbps = if (kbps == 0) k else (kbps * 2 + k) / 3
            }
            lastBytes = bytes; lastBytesAt = now
        } else {
            lastBytes = -1; kbps = 0
            dropped = stats.optLong("renderSkippedFrames") + stats.optLong("outputSkippedFrames")
            total = stats.optLong("renderTotalFrames") + stats.optLong("outputTotalFrames")
        }
        alert = if (!cfg.optBoolean("avisos", true)) null
            else watch.step(now, live, dropped, total, kbps, st.optDouble("outputCongestion", 0.0), if (live) allMuted(cfg, now) else null)
        bar = Bar(
            if (live) Timer("", st.optLong("outputDuration"), now, false) else null,
            if (rc.optBoolean("outputActive")) Timer("", rc.optLong("outputDuration"), now, rc.optBoolean("outputPaused")) else null,
            stats.optDouble("activeFps", 0.0), stats.optDouble("cpuUsage", 0.0),
            dropped, if (total > 0) dropped * 100.0 / total else 0.0, kbps, st.optDouble("outputCongestion", 0.0),
        )
    }
    private val wake = Object()
    private var poked = false

    /** Pregunta el estado a OBS ya (tras pulsar una tecla, o si OBS avisa de un cambio), sin esperar a la siguiente vuelta. */
    fun poke() { synchronized(wake) { poked = true; wake.notifyAll() } }
    /** Se llama cuando cambia algún estado, para redibujar al momento. */
    var onStates: (() -> Unit)? = null

    /** General, configuración, escenas, audios, filtros, salidas, elementos de escena e interfaz: todo lo que cambia una tecla. */
    private const val CHANGES = 1 or 2 or 4 or 8 or 32 or 64 or 128 or 1024
    /** OBS avisa de los cambios: solo se le pregunta cuando pasa algo (y cada 3 s, por si acaso). */
    @Volatile private var eventsOn = false
    @Volatile private var listener: Thread? = null

    private fun startEvents() {
        if (listener != null) return
        listener = thread(name = "sdm-obs-avisos", isDaemon = true) {
            fun useful(): Boolean { val c = deckCfg; return c != null && HidOut.netUp && connected && hasObsKeys(c) }
            while (true) {
                if (!useful()) { Thread.sleep(1000); continue }
                var c: Conn? = null
                try {
                    c = open(deckCfg!!, CHANGES)
                    c.sock.soTimeout = 3000
                    eventsOn = true
                    poke()
                    while (true) {
                        val m = c.recvOrNull()
                        if (m == null) { if (!useful()) break; continue }
                        if (JSONObject(m).optInt("op") == 5) poke()
                    }
                } catch (_: Exception) {
                } finally { eventsOn = false; c?.close() }
                Thread.sleep(1500)
            }
        }
    }
    @Volatile private var poller: Thread? = null
    @Volatile var deckCfg: JSONObject? = null

    /** Miniatura en vivo de cada escena (por nombre), para las teclas de escena. */
    val thumbs = ConcurrentHashMap<String, android.graphics.Bitmap>()
    /** Cambia cada vez que llegan miniaturas nuevas (para redibujar). */
    @Volatile var thumbsStamp = 0L

    private fun sceneNames(cfg: JSONObject): Set<String> {
        val out = LinkedHashSet<String>()
        anyKey(cfg) { a ->
            if (a.optString("type") == "obs" && a.optString("request") == "SetCurrentProgramScene")
                a.optJSONObject("data")?.optString("sceneName")?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
            false
        }
        return out
    }

    /** Escenas que se ven ahora mismo en el panel (las demás no se piden). */
    @Volatile var visibleScenes: Set<String> = emptySet()
    /** Se llama al llegar una miniatura nueva (para redibujar al momento). */
    var onThumb: (() -> Unit)? = null
    private val th = Client()
    @Volatile private var thumber: Thread? = null

    /**
     * Miniaturas casi en tiempo real: una conexión solo para ellas que pide, una tras otra, una foto
     * pequeña de cada escena visible (OBS tarda un fotograma en hacerla), con un máximo de ~12 por segundo
     * en total para no cargar el ordenador. Con 1–2 escenas visibles se ven a unos 6–10 fotogramas por segundo.
     */
    private fun startThumbs() {
        if (thumber != null) return
        thumber = thread(name = "sdm-obs-miniaturas", isDaemon = true) {
            while (true) {
                val cfg = deckCfg
                val names = visibleScenes
                if (cfg == null || names.isEmpty() || !HidOut.netUp || !connected) {
                    thumbs.keys.retainAll(sceneNames(cfg ?: JSONObject()))
                    Thread.sleep(400); continue
                }
                for (n in names) {
                    val t0 = SystemClock.elapsedRealtime()
                    try {
                        val r = th.request(cfg, "GetSourceScreenshot", JSONObject().put("sourceName", n).put("imageFormat", "jpg")
                            .put("imageWidth", 240).put("imageCompressionQuality", 60), true)
                        val b = Base64.decode(r.optString("imageData").substringAfter(","), Base64.DEFAULT)
                        android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)?.let { thumbs[n] = it; thumbsStamp++; onThumb?.invoke() }
                    } catch (_: ObsError) { thumbs.remove(n) } catch (_: Exception) { Thread.sleep(1000); break }
                    val wait = 80 - (SystemClock.elapsedRealtime() - t0)
                    if (wait > 0) Thread.sleep(wait)
                }
            }
        }
    }

    /** Arranca (una vez) los hilos que tienen al día los estados, los niveles y las miniaturas. */
    fun startPolling() {
        startMeters()
        startThumbs()
        startEvents()
        if (poller != null) return
        poller = thread(name = "sdm-obs", isDaemon = true) {
            var statesAt = 0L
            var barAt = 0L
            var asked = true
            while (true) {
                val cfg = deckCfg
                val now = SystemClock.elapsedRealtime()
                try {
                    if (cfg == null || !HidOut.netUp) forget()
                    else {
                        if (!hasObsKeys(cfg)) setStates(emptyMap(), emptyMap())
                        else if (asked || now - statesAt >= if (eventsOn) 3000 else 750) {
                            statesAt = now
                            val tm = HashMap<String, Timer>()
                            setStates(compute(cfg, tm), tm)
                        }
                        if (!cfg.optBoolean("barra", true) && !cfg.optBoolean("avisos", true)) { bar = null; alert = null }
                        else if (now - barAt >= 950) { barAt = now; computeBar(cfg) }
                    }
                } catch (_: Exception) { forget() }
                if (cfg != null && bg.connected && !main.connected) warm(cfg)
                synchronized(wake) {
                    if (!poked) wake.wait(if (!connected) (if (refused) 20_000 else 3000) else if (eventsOn) 1000 else 750)
                    asked = poked
                    poked = false
                }
                // OBS manda los avisos a ráfagas: como mucho unas 15 vueltas por segundo.
                val spent = SystemClock.elapsedRealtime() - now
                if (asked && spent < 60) Thread.sleep(60 - spent)
            }
        }
    }

    private fun setStates(st: Map<String, KeyState>, tm: Map<String, Timer>) {
        val same = states == st && timers.keys == tm.keys
        states.keys.retainAll(st.keys); states.putAll(st)
        timers.keys.retainAll(tm.keys); timers.putAll(tm)
        if (!same) onStates?.invoke()
    }

    private val warming = java.util.concurrent.atomic.AtomicBoolean()

    /** Deja abierta la conexión de las teclas: así la primera pulsación no tiene que esperar a que se abra. */
    private fun warm(cfg: JSONObject) {
        if (!warming.compareAndSet(false, true)) return
        thread(name = "sdm-obs-abrir", isDaemon = true) {
            // OBS acaba de volver: sin esperar a que pasen los 2 s desde el último fallo, para que la próxima tecla vaya ya por la red.
            try { main.request(cfg, "GetVersion", null, false) } catch (_: Exception) {} finally { warming.set(false) }
        }
    }

    /** OBS no está: nada de lo que se sabía vale ya. */
    private fun forget() { setStates(emptyMap(), emptyMap()); thumbs.clear(); bar = null; alert = null; micListAt = 0 }

    private fun hasObsKeys(cfg: JSONObject): Boolean {
        val pages = cfg.optJSONArray("pages") ?: return false
        for (p in 0 until pages.length()) {
            val keys = pages.optJSONObject(p)?.optJSONArray("keys") ?: continue
            for (k in 0 until keys.length()) if (keys.optJSONObject(k)?.optJSONObject("action")?.optString("type") == "obs") return true
        }
        return false
    }

    private fun compute(cfg: JSONObject, tm: HashMap<String, Timer>): Map<String, KeyState> {
        val cache = HashMap<String, JSONObject?>()
        fun q(t: String, d: JSONObject? = null): JSONObject? {
            val ck = t + (d?.toString() ?: "")
            return cache.getOrPut(ck) { try { bg.request(cfg, t, d, true) } catch (e: ObsError) { null } }
        }
        q("GetVersion") // si OBS no está, esto lanza y no se sigue
        val out = HashMap<String, KeyState>()
        val pages = cfg.optJSONArray("pages") ?: return out
        for (pi in 0 until pages.length()) {
            val keys = pages.optJSONObject(pi)?.optJSONArray("keys") ?: continue
            for (ki in 0 until keys.length()) {
                val k = keys.optJSONObject(ki) ?: continue
                val a = k.optJSONObject("action") ?: continue
                if (a.optString("type") != "obs") continue
                val id = "$pi:${k.optInt("pos")}"
                val d = a.optJSONObject("data") ?: JSONObject()
                when (a.optString("request")) {
                    "ToggleStream" -> q("GetStreamStatus")?.takeIf { it.optBoolean("outputActive") }?.let {
                        tm[id] = Timer("En directo\n", it.optLong("outputDuration"), SystemClock.elapsedRealtime(), false)
                        out[id] = KeyState(true, null, null)
                    }
                    "ToggleRecord" -> q("GetRecordStatus")?.takeIf { it.optBoolean("outputActive") }?.let {
                        val paused = it.optBoolean("outputPaused")
                        tm[id] = Timer(if (paused) "En pausa\n" else "Grabando\n", it.optLong("outputDuration"), SystemClock.elapsedRealtime(), paused)
                        out[id] = KeyState(true, null, null)
                    }
                    "ToggleRecordPause" -> if (q("GetRecordStatus")?.optBoolean("outputPaused") == true) out[id] = KeyState(true, "En pausa", null)
                    "SaveReplayBuffer" -> if (q("GetReplayBufferStatus")?.optBoolean("outputActive") == true) out[id] = KeyState(true, null, null)
                    "ToggleVirtualCam" -> if (q("GetVirtualCamStatus")?.optBoolean("outputActive") == true) out[id] = KeyState(true, null, null)
                    "SetCurrentProgramScene" -> if (q("GetCurrentProgramScene")?.optString("currentProgramSceneName") == d.optString("sceneName")) out[id] = KeyState(true, null, null)
                    "ToggleInputMute" -> if (q("GetInputMute", JSONObject().put("inputName", d.optString("inputName")))?.optBoolean("inputMuted") == true)
                        out[id] = KeyState(true, "Silenciado", null, off = true)
                    "VolumeSlider" -> {
                        val input = JSONObject().put("inputName", d.optString("inputName"))
                        val mul = q("GetInputVolume", input)?.optDouble("inputVolumeMul", -1.0) ?: -1.0
                        val muted = q("GetInputMute", input)?.optBoolean("inputMuted") == true
                        if (mul >= 0) out[id] = KeyState(false, if (muted) "Silenciado" else null, null, off = muted, vol = Math.cbrt(mul).toFloat())
                    }
                    "Panic" -> if (panicking) out[id] = KeyState(true, "Tocar para volver", null)
                    "ToggleSourceFilter" -> if (q("GetSourceFilter", JSONObject().put("sourceName", d.optString("sourceName")).put("filterName", d.optString("filterName")))?.optBoolean("filterEnabled") == true)
                        out[id] = KeyState(true, null, null)
                    "ToggleStudioMode" -> if (q("GetStudioModeEnabled")?.optBoolean("studioModeEnabled") == true) out[id] = KeyState(true, null, null)
                    "ToggleSourceVisibility" -> {
                        val scene = q("GetCurrentProgramScene")?.optString("currentProgramSceneName") ?: continue
                        val item = q("GetSceneItemId", JSONObject().put("sceneName", scene).put("sourceName", d.optString("sourceName")))?.optInt("sceneItemId", -1) ?: -1
                        if (item >= 0 && q("GetSceneItemEnabled", JSONObject().put("sceneName", scene).put("sceneItemId", item))?.optBoolean("sceneItemEnabled") == true)
                            out[id] = KeyState(true, null, null)
                    }
                }
            }
        }
        return out
    }
}
