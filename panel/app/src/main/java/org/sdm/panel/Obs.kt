package org.sdm.panel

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

    @Volatile var connected = false
        private set
    @Volatile var problem = ""
        private set
    private var sock: Socket? = null
    private var inp: InputStream? = null
    private var out: OutputStream? = null
    private val lock = Any()
    @Volatile private var downUntil = 0L

    /**
     * Dónde buscar OBS. Con la red del cable activa, primero el ordenador al otro lado del cable
     * (OBS escucha en todas sus redes, así que vale aunque en «Equipo» ponga la IP del wifi);
     * después, la dirección escrita en Ajustes, si es otra.
     */
    private fun targets(cfg: JSONObject): List<Pair<String, Int>> {
        val o = cfg.optJSONObject("obs") ?: JSONObject()
        val port = o.optInt("port", 4455)
        var host = o.optString("host", "").trim()
        if (host.isEmpty() || host == "localhost" || host == "127.0.0.1") host = PC
        val list = ArrayList<Pair<String, Int>>()
        if (HidOut.netUp) list.add(PC to port)
        if (host != PC || !HidOut.netUp) list.add(host to port)
        return list
    }

    /**
     * Hace una petición a OBS y devuelve responseData (o un objeto vacío si no trae datos).
     * Lanza una excepción si OBS no está disponible. [quick]: si falló hace poco, ni lo intenta.
     */
    fun request(cfg: JSONObject, type: String, data: JSONObject? = null, quick: Boolean = false): JSONObject {
        if (type == "ToggleSourceVisibility") return toggleSource(cfg, data?.optString("sourceName").orEmpty())
        if (quick && System.currentTimeMillis() < downUntil) throw IllegalStateException(problem.ifEmpty { "OBS no disponible" })
        synchronized(lock) {
            for (attempt in 1..2) {
                try {
                    if (sock == null) connect(cfg)
                    val id = UUID.randomUUID().toString()
                    send(JSONObject().put("op", 6).put("d", JSONObject().put("requestType", type).put("requestId", id)
                        .put("requestData", data ?: JSONObject())))
                    while (true) {
                        val m = JSONObject(recv())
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
                    if (attempt == 2) {
                        problem = e.message ?: e.toString()
                        downUntil = System.currentTimeMillis() + 4000
                        throw IllegalStateException("OBS no responde por el cable ($problem)")
                    }
                }
            }
        }
        throw IllegalStateException("OBS no responde")
    }

    class ObsError(msg: String) : Exception(msg)

    private fun toggleSource(cfg: JSONObject, source: String): JSONObject {
        val scene = request(cfg, "GetCurrentProgramScene").optString("currentProgramSceneName")
        val item = request(cfg, "GetSceneItemId", JSONObject().put("sceneName", scene).put("sourceName", source)).optInt("sceneItemId", -1)
        if (item < 0) throw IllegalStateException("la escena actual no tiene la fuente «$source»")
        val on = request(cfg, "GetSceneItemEnabled", JSONObject().put("sceneName", scene).put("sceneItemId", item)).optBoolean("sceneItemEnabled", true)
        return request(cfg, "SetSceneItemEnabled", JSONObject().put("sceneName", scene).put("sceneItemId", item).put("sceneItemEnabled", !on))
    }

    // ---------------------------------------------------------------- conexión

    private fun connect(cfg: JSONObject) {
        var s = Socket()
        var host = ""; var port = 0
        var err: Exception? = null
        for ((h, p) in targets(cfg)) {
            try { s = Socket(); s.connect(InetSocketAddress(h, p), 1500); host = h; port = p; err = null; break }
            catch (e: Exception) { err = e; try { s.close() } catch (_: Exception) {} }
        }
        err?.let { throw IllegalStateException(if (it.message?.contains("ECONNREFUSED") == true)
            "el ordenador no acepta la conexión en el puerto ${targets(cfg).first().second}: ¿está activado el servidor WebSocket en OBS?" else it.message ?: it.toString()) }
        s.soTimeout = 3000
        s.tcpNoDelay = true
        val i = s.getInputStream()
        val o = s.getOutputStream()
        // Petición de apertura del WebSocket.
        val key = Base64.encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) }, Base64.NO_WRAP)
        o.write(("GET / HTTP/1.1\r\nHost: $host:$port\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
            "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Protocol: obswebsocket.json\r\n\r\n").toByteArray())
        o.flush()
        val status = readLine(i)
        while (readLine(i).isNotEmpty()) { }
        if (!status.contains(" 101")) throw IllegalStateException("OBS respondió: $status")
        sock = s; inp = i; out = o
        // Saludo de OBS (op 0) y presentación (op 1), con contraseña si la pide.
        val hello = JSONObject(recv()).getJSONObject("d")
        val ident = JSONObject().put("rpcVersion", 1).put("eventSubscriptions", 0)
        hello.optJSONObject("authentication")?.let { a ->
            val pw = cfg.optJSONObject("obs")?.optString("password").orEmpty()
            if (pw.isEmpty()) throw ObsError("OBS pide contraseña: escríbela en Editar → Ajustes → OBS")
            val secret = b64(sha256(pw + a.getString("salt")))
            ident.put("authentication", b64(sha256(secret + a.getString("challenge"))))
        }
        send(JSONObject().put("op", 1).put("d", ident))
        val r = JSONObject(recv())
        if (r.optInt("op") != 2) throw ObsError("OBS rechazó la conexión: ¿contraseña correcta?")
        connected = true
        problem = ""
        Diag.log("OBS conectado en $host:$port")
    }

    private fun close() {
        connected = false
        try { sock?.close() } catch (_: Exception) {}
        sock = null; inp = null; out = null
    }

    private fun sha256(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    private fun readLine(i: InputStream): String {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = i.read()
            if (c < 0) throw IllegalStateException("conexión cerrada")
            if (c == '\n'.code) break
            if (c != '\r'.code) b.write(c)
        }
        return b.toString("UTF-8")
    }

    /** Envía un mensaje de texto (con máscara, como exige el protocolo a los clientes). */
    private fun send(msg: JSONObject) {
        val data = msg.toString().toByteArray()
        val o = out ?: throw IllegalStateException("sin conexión")
        val f = ByteArrayOutputStream()
        f.write(0x81)
        when {
            data.size < 126 -> f.write(0x80 or data.size)
            data.size < 65536 -> { f.write(0x80 or 126); f.write(data.size shr 8); f.write(data.size and 0xFF) }
            else -> { f.write(0x80 or 127); for (i in 7 downTo 0) f.write(((data.size.toLong() shr (8 * i)) and 0xFF).toInt()) }
        }
        val mask = ByteArray(4).also { SecureRandom().nextBytes(it) }
        f.write(mask)
        for (i in data.indices) f.write(data[i].toInt() xor mask[i % 4].toInt())
        o.write(f.toByteArray())
        o.flush()
    }

    /** Lee el siguiente mensaje de texto completo (responde a los ping y junta los fragmentos). */
    private fun recv(): String {
        val i = inp ?: throw IllegalStateException("sin conexión")
        val msg = ByteArrayOutputStream()
        while (true) {
            val b0 = i.read(); val b1 = i.read()
            if (b0 < 0 || b1 < 0) throw IllegalStateException("conexión cerrada")
            var len = (b1 and 0x7F).toLong()
            if (len == 126L) len = ((i.read() shl 8) or i.read()).toLong()
            else if (len == 127L) { len = 0; repeat(8) { len = (len shl 8) or i.read().toLong() } }
            val mask = if (b1 and 0x80 != 0) ByteArray(4) { i.read().toByte() } else null
            val payload = ByteArray(len.toInt())
            var n = 0
            while (n < payload.size) { val r = i.read(payload, n, payload.size - n); if (r < 0) throw IllegalStateException("conexión cerrada"); n += r }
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
        val o = out ?: return
        val mask = ByteArray(4).also { SecureRandom().nextBytes(it) }
        o.write(byteArrayOf(0x8A.toByte(), (0x80 or p.size).toByte()))
        o.write(mask)
        o.write(ByteArray(p.size) { (p[it].toInt() xor mask[it % 4].toInt()).toByte() })
        o.flush()
    }

    // ---------------------------------------------------------------- listas y estados

    /** Escenas y fuentes de audio/vídeo, para el editor. */
    fun lists(cfg: JSONObject): JSONObject {
        val scenes = request(cfg, "GetSceneList").optJSONArray("scenes") ?: JSONArray()
        val inputs = request(cfg, "GetInputList").optJSONArray("inputs") ?: JSONArray()
        val sn = JSONArray()
        for (k in scenes.length() - 1 downTo 0) sn.put(scenes.getJSONObject(k).optString("sceneName"))
        val inn = JSONArray()
        for (k in 0 until inputs.length()) inn.put(inputs.getJSONObject(k).optString("inputName"))
        return JSONObject().put("scenes", sn).put("inputs", inn)
    }

    /** Estados en vivo (grabando, en directo, silenciado…) por tecla, como hace SDM Hub. */
    val states = ConcurrentHashMap<String, KeyState>()

    /**
     * Contadores de tiempo (grabando / en directo): el móvil los cuenta con su propio reloj a partir del
     * tiempo que dio OBS, así el número avanza segundo a segundo sin saltos ni retraso.
     */
    class Timer(val prefix: String, val baseMs: Long, val at: Long, val paused: Boolean) {
        fun label(now: Long): String {
            val ms = baseMs + if (paused) 0 else now - at
            val t = ms / 1000
            return prefix + String.format("%02d:%02d:%02d", t / 3600, (t / 60) % 60, t % 60)
        }
    }
    val timers = ConcurrentHashMap<String, Timer>()
    private val wake = Object()

    /** Pregunta el estado a OBS ya (tras pulsar una tecla de OBS), sin esperar a la siguiente vuelta. */
    fun poke() { synchronized(wake) { wake.notifyAll() } }
    @Volatile private var poller: Thread? = null
    @Volatile var deckCfg: JSONObject? = null

    /** Arranca (una vez) el hilo que pregunta a OBS los estados cada ~0,7 s. */
    fun startPolling() {
        if (poller != null) return
        poller = thread(name = "sdm-obs", isDaemon = true) {
            while (true) {
                val cfg = deckCfg
                try {
                    if (cfg != null && hasObsKeys(cfg) && HidOut.netUp) {
                        val tm = HashMap<String, Timer>()
                        val st = compute(cfg, tm)
                        states.keys.retainAll(st.keys)
                        states.putAll(st)
                        timers.keys.retainAll(tm.keys)
                        timers.putAll(tm)
                    } else { states.clear(); timers.clear() }
                } catch (_: Exception) { states.clear(); timers.clear() }
                synchronized(wake) { wake.wait(if (connected) 1000 else 3000) }
            }
        }
    }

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
            return cache.getOrPut(ck) { try { request(cfg, t, d, quick = true) } catch (e: ObsError) { null } }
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
                        tm[id] = Timer("EN DIRECTO\n", it.optLong("outputDuration"), System.currentTimeMillis(), false)
                        out[id] = KeyState(true, null, null)
                    }
                    "ToggleRecord" -> q("GetRecordStatus")?.takeIf { it.optBoolean("outputActive") }?.let {
                        val paused = it.optBoolean("outputPaused")
                        tm[id] = Timer(if (paused) "⏸ " else "● ", it.optLong("outputDuration"), System.currentTimeMillis(), paused)
                        out[id] = KeyState(true, null, null)
                    }
                    "ToggleRecordPause" -> if (q("GetRecordStatus")?.optBoolean("outputPaused") == true) out[id] = KeyState(true, "En pausa", null)
                    "SaveReplayBuffer" -> if (q("GetReplayBufferStatus")?.optBoolean("outputActive") == true) out[id] = KeyState(true, null, null)
                    "ToggleVirtualCam" -> if (q("GetVirtualCamStatus")?.optBoolean("outputActive") == true) out[id] = KeyState(true, null, null)
                    "SetCurrentProgramScene" -> if (q("GetCurrentProgramScene")?.optString("currentProgramSceneName") == d.optString("sceneName")) out[id] = KeyState(true, null, null)
                    "ToggleInputMute" -> if (q("GetInputMute", JSONObject().put("inputName", d.optString("inputName")))?.optBoolean("inputMuted") == true)
                        out[id] = KeyState(true, "Silenciado", "🔇")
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
