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
    /** La de Directo.kt: hace muchas preguntas seguidas y no puede retrasar a las demás. */
    private val own = Client()
    fun aside(cfg: JSONObject, type: String, data: JSONObject?): JSONObject = own.request(cfg, type, data, false)

    /** Conexiones abiertas ahora mismo. */
    private val conns: MutableSet<Conn> = ConcurrentHashMap.newKeySet()

    /**
     * Se ha soltado el cable: las conexiones no se enteran solas (la de las teclas, hasta la siguiente pulsación) y lo que se
     * sabía de OBS ya no vale. Se cierran sin esperar a lo que esté a medias, que así falla ya.
     */
    fun drop() {
        for (c in conns) c.close()
        for (c in listOf(main, bg, th, own)) c.connected = false
        forget()
        poke()
    }

    /** La red del cable acaba de (re)activarse: se reconecta con OBS ya, sin esperar a los reintentos. */
    fun kick() {
        soundReady = false; monitored = ""
        drop()
        thread(isDaemon = true) { bg.reset(); poke(); main.reset(); th.reset(); own.reset() }
    }

    /** Nombre de la fuente de sonidos en OBS: que se vea claro qué es y quién la ha creado. */
    const val SOUND_INPUT = "🔊 Sonidos del móvil (SDM Panel)"
    private val OLD_SOUND_INPUTS = listOf("SDM Sonidos")
    @Volatile private var soundReady = false
    private var monitored = ""

    /**
     * Sonido por el ordenador (y en el directo): OBS lo reproduce con la fuente [SOUND_INPUT], que lee el
     * archivo del móvil por el cable (http://192.168.77.1:7880/sonidos/…). Todo es automático:
     *  - se crea sola la primera vez (o se renombra la antigua), y suena en tus auriculares y en el directo
     *    (una sola vez: ver [capturesItself]);
     *  - se añade a todas las escenas, bloqueada (es solo audio: no se ve);
     *  - antes de cada sonido se comprueba que está en la escena que se emite;
     *  - en cuanto acaba, se le quita ([watchEnd]).
     */
    fun playSound(cfg: JSONObject, file: String, volume: Double) {
        val input = SOUND_INPUT
        val n = touches.incrementAndGet()
        val url = "http://192.168.77.1:${EditorServer.PORT}/sonidos/" + java.net.URLEncoder.encode(file, "UTF-8").replace("+", "%20") + "?toque=$n"
        // Por la conexión de los estados: son muchas peticiones seguidas y no deben retrasar una tecla.
        fun r(type: String, d: JSONObject? = null) = bg.request(cfg, type, d, false)
        fun tryR(type: String, d: JSONObject? = null) = try { r(type, d) } catch (_: ObsError) { null }
        val settings = JSONObject().put("is_local_file", false).put("input", url)
            .put("restart_on_activate", false).put("close_when_inactive", false).put("clear_on_media_end", true)
            .put("looping", false).put("hw_decode", false).put("buffering_mb", 1).put("reconnect_delay_sec", 60)
        val scene = r("GetCurrentProgramScene").optString("currentProgramSceneName")

        if (!soundReady) {
            var exists = tryR("GetInputSettings", JSONObject().put("inputName", input)) != null
            if (!exists) for (old in OLD_SOUND_INPUTS) {
                if (tryR("SetInputName", JSONObject().put("inputName", old).put("newInputName", input)) != null) { exists = true; break }
            }
            if (!exists) {
                r("CreateInput", JSONObject().put("sceneName", scene).put("inputName", input)
                    .put("inputKind", "ffmpeg_source").put("inputSettings", JSONObject(settings.toString()).put("input", "")).put("sceneItemEnabled", true))
                Diag.log("OBS: creada la fuente «$input»")
            }
            // En todas las escenas, bloqueada.
            val scenes = tryR("GetSceneList")?.optJSONArray("scenes") ?: JSONArray()
            for (k in 0 until scenes.length()) addSoundTo(cfg, scenes.getJSONObject(k).optString("sceneName"))
            soundReady = true
        }
        addSoundTo(cfg, scene)
        val how = "OBS_MONITORING_TYPE_MONITOR_" + if (capturesItself(cfg)) "ONLY" else "AND_OUTPUT"
        if (how != monitored && tryR("SetInputAudioMonitorType", JSONObject().put("inputName", input).put("monitorType", how)) != null) monitored = how
        tryR("SetInputVolume", JSONObject().put("inputName", input).put("inputVolumeMul", volume.coerceIn(0.0, 1.0)))
        tryR("SetInputMute", JSONObject().put("inputName", input).put("inputMuted", false))
        playing = n
        r("SetInputSettings", JSONObject().put("inputName", input).put("inputSettings", settings).put("overlay", true)) // con otra dirección, empieza solo
        thread(name = "sdm-obs-sonido", isDaemon = true) { watchEnd(cfg, n) }
    }

    private val touches = java.util.concurrent.atomic.AtomicInteger()
    /** Qué toque está sonando por OBS (0: ninguno). */
    @Volatile private var playing = 0

    /** ¿Es para la tecla que se acaba de tocar? Cualquier otra vez que OBS pida un sonido, es que lo quiere repetir. */
    fun wantsSound(query: String) = playing != 0 && query == "toque=$playing"

    /**
     * Para OBS, un sonido que llega por la red es una emisora: al acabar (o al pararlo) cree que se ha cortado, y al rato la vuelve a
     * poner desde el principio. Por eso, en cuanto acaba, se le quita la dirección.
     */
    private fun watchEnd(cfg: JSONObject, n: Int) {
        var quiet = 0
        while (playing == n && quiet < 2) {
            Thread.sleep(700)
            val st = try { bg.request(cfg, "GetMediaInputStatus", JSONObject().put("inputName", SOUND_INPUT), false).optString("mediaState") } catch (_: Exception) { "" }
            if (st.substringAfterLast('_') in setOf("PLAYING", "OPENING", "BUFFERING", "PAUSED")) quiet = 0 else quiet++
        }
        if (playing == n) try { hush(bg, cfg, false) } catch (_: Exception) {}
    }

    /** Calla los sonidos que toca OBS, y se los quita. Si aún no ha tocado ninguno, no hay nada que hacer. */
    private fun hush(cl: Client, cfg: JSONObject, quick: Boolean) {
        playing = 0
        try { cl.request(cfg, "SetInputSettings", JSONObject().put("inputName", SOUND_INPUT).put("inputSettings", JSONObject().put("input", "")).put("overlay", true), quick) } catch (_: ObsError) {}
    }

    /**
     * ¿Recoge ya OBS lo que él mismo pone en los auriculares? Es lo normal en Windows y Linux: el «Audio del escritorio» es el del
     * mismo aparato. Entonces basta con que el sonido se oiga; si además se emitiera, saldría dos veces en el directo.
     */
    private fun capturesItself(cfg: JSONObject): Boolean {
        fun ask(type: String, d: JSONObject) = try { bg.request(cfg, type, d, false) } catch (_: ObsError) { JSONObject() }
        fun JSONObject.text(k: String) = if (isNull(k)) "" else optString(k)
        val to = ask("GetProfileParameter", JSONObject().put("parameterCategory", "Audio").put("parameterName", "MonitoringDeviceId"))
            .let { it.text("parameterValue").ifEmpty { it.text("defaultParameterValue") }.ifEmpty { "default" } }
        val all = ask("GetInputList", JSONObject()).optJSONArray("inputs") ?: return false
        return (0 until all.length()).mapNotNull { all.optJSONObject(it) }.filter { "output_capture" in it.optString("inputKind") }.any {
            val n = JSONObject().put("inputName", it.optString("inputName"))
            (ask("GetInputSettings", n).optJSONObject("inputSettings")?.text("device_id") ?: "").ifEmpty { "default" } == to &&
                !ask("GetInputMute", n).optBoolean("inputMuted", true) && ask("GetInputVolume", n).optDouble("inputVolumeMul", 0.0) > 0.001 &&
                ask("GetSourceActive", JSONObject().put("sourceName", it.optString("inputName"))).optBoolean("videoActive")
        }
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
            "ToggleRecordPause" -> return pause(cfg, quick)
            "SaveReplayBuffer" -> return try { main.request(cfg, type, data, quick) } catch (e: ObsError) {
                if (e.code != 501) throw e
                main.request(cfg, "StartReplayBuffer", null, false)
                throw ObsError("la repetición estaba parada: ya está en marcha, y desde ahora esta tecla guarda lo último que ha pasado")
            }
            "ToggleStream", "ToggleRecord", "StartStream" -> {
                val at = SystemClock.elapsedRealtime(); val what = if (type == "StartStream") "ToggleStream" else type
                return main.request(cfg, type, data, quick).also { if (type == "StartStream" || it.optBoolean("outputActive")) asked(what, at) else starting.remove(what) }
            }
            "CreateText" -> return createText(cfg, data?.optString("inputName").orEmpty(), data?.optString("text").orEmpty())
            "StopSounds" -> {
                AgentLink.send(JSONObject().put("t", "stop_sounds")) // también los que suenan por el ordenador
                hush(main, cfg, quick); return JSONObject()
            }
        }
        return main.request(cfg, type, data, quick)
    }

    /**
     * Pausa la grabación, o sigue con ella. OBS contesta que sí aunque no pueda (con la grabación igual que la emisión, que es como
     * viene, no sabe): se mira si lo ha hecho.
     */
    private fun pause(cfg: JSONObject, quick: Boolean): JSONObject {
        val was = main.request(cfg, "GetRecordStatus", null, quick)
        if (!was.optBoolean("outputActive")) throw ObsError("no se está grabando: no hay nada que pausar")
        val r = main.request(cfg, "ToggleRecordPause", null, false)
        for (i in 1..12) {
            if (main.request(cfg, "GetRecordStatus", null, false).optBoolean("outputPaused") != was.optBoolean("outputPaused")) return r
            Thread.sleep(50)
        }
        val full = main.request(cfg, "GetProfileParameter", JSONObject().put("parameterCategory", "Output").put("parameterName", "Mode"), false).optString("parameterValue") == "Advanced"
        throw ObsError("OBS no puede pausar si graba lo mismo que emite: en OBS, Ajustes → Salida, elige " + if (full) "otro codificador para la grabación" else "otra «Calidad de grabación»")
    }

    // ---------------------------------------------------------------- al empezar

    /** Directo o grabación que se acaban de pedir, y cuándo: OBS dice que sí, y luego puede no arrancar (sin internet, con otra clave…). */
    private val starting = ConcurrentHashMap<String, Long>()
    /** Lo último que ha avisado OBS de cada uno (si está en marcha), y cuándo. */
    private val heard = ConcurrentHashMap<String, Pair<Boolean, Long>>()
    /** Algo que se había pedido no ha salido bien, y ya no hay ninguna tecla esperando la respuesta. */
    var onTrouble: ((String) -> Unit)? = null

    /** OBS ha dicho que sí a lo que se le pidió en [at]. El aviso de que ya está, o de que no ha podido, puede haber llegado antes que esa respuesta. */
    private fun asked(type: String, at: Long) { starting[type] = at; heard[type]?.let { if (it.second >= at) started(type, it.first, true) } }
    private fun hear(type: String, active: Boolean) { heard[type] = active to SystemClock.elapsedRealtime(); started(type, active, true) }

    /** Lo que se ha pedido, ¿ha arrancado ya? [over]: OBS avisa de que ha terminado. */
    private fun started(type: String, active: Boolean, over: Boolean = false) {
        val at = starting[type] ?: return
        if (!active && !over && SystemClock.elapsedRealtime() - at < 15_000) return
        if (starting.remove(type) == null || active) return
        onTrouble?.invoke((if (type == "ToggleStream") "el directo no ha empezado" else "la grabación no ha empezado") + ": mira qué dice OBS en el ordenador")
    }

    // ---------------------------------------------------------------- emergencia, y «Ahora vuelvo»

    /** Lo que había al cambiar de escena y cerrar los micrófonos: cuáles estaban abiertos ([mics]) y de qué escena se venía. */
    class Before(scene: String, val to: String) { var scene = scene; internal set; val mics = ArrayList<String>(); val at = SystemClock.elapsedRealtime() }
    /** La emergencia. null = no está puesta. */
    @Volatile private var before: Before? = null
    val panicking get() = before != null
    /** «Ahora vuelvo» (Rutinas.kt). null = no está puesto. */
    @Volatile var away: Before? = null
        private set

    /** Hace varias cosas en OBS aunque alguna no salga, y apunta cuáles no. */
    private class Several(val cfg: JSONObject, val wrong: MutableList<String> = ArrayList()) {
        fun r(type: String, d: JSONObject? = null) = main.request(cfg, type, d, false)
        fun tryR(what: String, type: String, d: JSONObject) = try { r(type, d); true } catch (e: ObsError) { wrong.add(what); false }
        fun end() { if (wrong.isNotEmpty()) throw ObsError("OBS no ha podido ${wrong.joinToString(", ")}") }
        fun now() = r("GetCurrentProgramScene").optString("currentProgramSceneName")
        /** Los micrófonos que están abiertos. */
        fun open() = mics(main, cfg).filter { try { !r("GetInputMute", JSONObject().put("inputName", it)).optBoolean("inputMuted") } catch (_: ObsError) { false } }
        fun mute(b: Before, open: List<String>) { for (m in open) if (tryR("silenciar «$m»", "SetInputMute", JSONObject().put("inputName", m).put("inputMuted", true))) b.mics.add(m) }
        /** Con la emergencia puesta no se abre ninguno: se los queda ella, y los abre al quitarla. */
        fun unmute(b: Before) {
            before?.takeIf { it !== b }?.let { it.mics.addAll(b.mics - it.mics.toSet()); b.mics.clear() }
            for (m in b.mics.toList()) { tryR("abrir «$m»", "SetInputMute", JSONObject().put("inputName", m).put("inputMuted", false)); b.mics.remove(m) }
        }
        fun go(b: Before) { if (b.to.isNotEmpty() && b.to != b.scene) tryR("poner la escena «${b.to}»", "SetCurrentProgramScene", JSONObject().put("sceneName", b.to)) }
        /** Vuelve a la escena de antes. Si mientras tanto se ha cambiado a mano, se queda esa. Si se ha tocado la emergencia, se vuelve al quitarla. */
        fun back(b: Before) {
            before?.takeIf { it !== b && it.at >= b.at && it.scene == b.to }?.let { it.scene = b.scene }
            if (b.to.isNotEmpty() && now() == b.to) tryR("volver a «${b.scene}»", "SetCurrentProgramScene", JSONObject().put("sceneName", b.scene))
        }
    }

    /**
     * Botón de emergencia: cierra los micrófonos, para los sonidos y pone la escena elegida. Al tocarlo otra vez, lo deja como
     * estaba. Lo primero son los micrófonos, y nada impide lo siguiente: si algo falla, se hace el resto y se dice al final.
     */
    @Synchronized private fun panic(cfg: JSONObject, scene: String): JSONObject {
        val s = Several(cfg); val b = before
        if (b != null) { s.unmute(b); s.back(b); before = null }
        else {
            AgentLink.send(JSONObject().put("t", "stop_sounds")) // también sin OBS
            val open = s.open(); val n = Before(s.now(), scene); before = n
            s.mute(n, open)
            hush(main, cfg, false)
            s.go(n)
        }
        s.end(); return JSONObject()
    }

    /** «Ahora vuelvo»: cierra los micrófonos y pone la escena; la siguiente vez, lo deja como estaba. Los sonidos siguen: suele quedarse la música. */
    @Synchronized fun leave(cfg: JSONObject, scene: String) {
        val s = Several(cfg); val b = away
        if (b != null) { s.unmute(b); s.back(b); away = null }
        else { val open = s.open(); val n = Before(s.now(), scene); away = n; s.mute(n, open); s.go(n) }
        s.end()
    }
    /** Se olvida «Ahora vuelvo» y se abren los micrófonos que cerró. La escena se queda como está. */
    @Synchronized fun returned(cfg: JSONObject) { val b = away ?: return; val s = Several(cfg); s.unmute(b); away = null; s.end() }

    /** Lo mismo para «Terminar», que se queda con lo que había. [mics]: si cierra también los micrófonos. [wrong]: ahí apunta lo que no ha salido. */
    @Synchronized fun goodbye(cfg: JSONObject, scene: String, mics: Boolean, wrong: MutableList<String>): Before {
        val s = Several(cfg, wrong); val open = if (mics) s.open() else emptyList()
        return Before(s.now(), scene).also { s.mute(it, open); s.go(it) }
    }
    /** Lo deja como estaba. [scene]: también la escena. */
    @Synchronized fun undo(cfg: JSONObject, b: Before, scene: Boolean) { val s = Several(cfg); s.unmute(b); if (scene) s.back(b); s.end() }

    /** Los micrófonos de OBS, para «Empezar». */
    fun mics(cfg: JSONObject): Set<String> = mics(main, cfg)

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
            // Si otra conexión ya ha llegado a OBS, es que acaba de volver: no hay que esperar a los 2 s desde el último fallo.
            if (quick && SystemClock.elapsedRealtime() < downUntil && (this === bg || !bg.connected)) throw IllegalStateException(problem.ifEmpty { "OBS no disponible" })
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
                                val code = st.optInt("code")
                                if (!quick) Diag.log("OBS: $type → $code ${st.optString("comment")}")
                                throw ObsError(explain(type, data, code), code)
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
                            val m = if (e is Down) problem else "OBS no responde por el cable ($problem)"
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
    class ObsError(msg: String, val code: Int = 0) : Exception(msg)
    /** No se ha podido llegar a OBS, y se sabe por qué. */
    private class Down(msg: String) : IllegalStateException(msg)
    /** Se le ha mandado, pero no ha contestado: puede que lo haya hecho y puede que no. */
    class Unanswered(msg: String) : IllegalStateException(msg)

    /** Peticiones que, repetidas, no dan lo mismo. */
    private val ONCE = Regex("^(Toggle|Trigger|Save|Split|Create)")

    /** Qué decir cuando OBS no puede con una petición: él lo dice en inglés, o solo con un número. Con los nombres de su menú en español. */
    internal fun explain(type: String, d: JSONObject?, code: Int): String {
        fun n(k: String) = "«${d?.optString(k).orEmpty()}»"
        val again = "elige otra en el editor"
        return when {
            code == 204 -> "tu OBS es antiguo y no sabe hacer esto: actualízalo"
            code == 207 -> "OBS se está abriendo: prueba otra vez en unos segundos"
            "ReplayBuffer" in type && code == 604 -> "la repetición está quitada en OBS: ponla en Ajustes → Salida → «Activar el búfer de repetición»"
            "VirtualCam" in type && code == 604 -> "este ordenador no tiene instalada la cámara virtual de OBS"
            code == 501 && (type == "SplitRecordFile" || type == "CreateRecordChapter") -> "no se está grabando"
            type == "SplitRecordFile" -> "para dividir la grabación, en OBS: Ajustes → Salida → Grabación → «Dividir archivo automáticamente» → «Solo dividir manualmente»"
            type == "CreateRecordChapter" -> "para marcar capítulos, OBS tiene que grabar en «MP4 híbrido»: Ajustes → Salida → Formato de grabación"
            type == "TriggerStudioModeTransition" && code == 506 -> "el modo estudio está quitado: ponlo primero"
            type == "TriggerHotkeyByName" -> "tu OBS es antiguo y no sabe hacer capturas: actualízalo"
            type == "CreateInput" && code == 601 -> "en OBS ya hay algo que se llama ${n("inputName")}: ponle otro nombre"
            type == "GetSceneItemId" -> "la escena que se ve no tiene la fuente ${n("sourceName")}"
            "Filter" in type && code == 600 -> "OBS ya no tiene el filtro ${n("filterName")} en ${n("sourceName")}: elige otro en el editor"
            code == 600 && d?.has("sceneName") == true -> "OBS ya no tiene la escena ${n("sceneName")}: $again"
            code == 600 && d?.has("inputName") == true -> "OBS ya no tiene ${n("inputName")}: $again"
            code == 604 && d?.has("inputName") == true -> "${n("inputName")} no tiene sonido en OBS: $again"
            else -> "OBS no ha podido hacerlo (código $code)"
        }
    }

    private fun toggleSource(cl: Client, cfg: JSONObject, source: String): JSONObject {
        val scene = cl.request(cfg, "GetCurrentProgramScene", null, false).optString("currentProgramSceneName")
        val item = cl.request(cfg, "GetSceneItemId", JSONObject().put("sceneName", scene).put("sourceName", source), false).optInt("sceneItemId", -1)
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
        val port0 = all.firstOrNull()?.second ?: throw Down("el móvil no está conectado al ordenador")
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
        err?.let {
            // Con SDM Escritorio, lo ha intentado también él desde dentro: OBS no está. Windows no dice «cerrado», solo deja de contestar.
            throw if (AgentLink.connected || it.message?.contains("refused", true) == true)
                Down("OBS está cerrado. Si lo tienes abierto, activa en él Herramientas → Ajustes del servidor WebSocket")
            else Down("no se llega a OBS (${if (it is java.net.SocketTimeoutException) "el ordenador no contesta" else it.message}). Con SDM Escritorio en el ordenador se arregla solo")
        }
        s.soTimeout = 3000
        s.tcpNoDelay = true
        val c = Conn(s)
        try {
            c.handshake("$host:$port", "/", "obswebsocket.json")
            // Saludo de OBS (op 0) y presentación (op 1), con contraseña si la pide.
            val hello = JSONObject(c.recv()).getJSONObject("d")
            val ident = JSONObject().put("rpcVersion", 1).put("eventSubscriptions", subs)
            hello.optJSONObject("authentication")?.let { a ->
                val pw = cfg.optJSONObject("obs")?.optString("password").orEmpty()
                if (pw.isEmpty()) { refused = true; throw Down("OBS pide contraseña: escríbela en Editar → Ajustes → OBS") }
                val secret = b64(sha256(pw + a.getString("salt")))
                ident.put("authentication", b64(sha256(secret + a.getString("challenge"))))
            }
            c.send(JSONObject().put("op", 1).put("d", ident))
            // Si la contraseña no es la suya, OBS cuelga.
            val op = try { JSONObject(c.recv()).optInt("op") } catch (_: IllegalStateException) { 0 }
            if (op != 2) { refused = true; throw Down("OBS no acepta la contraseña: revísala en Editar → Ajustes → OBS") }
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

    /** Una conexión con OBS, apuntada para poder cortarlas todas al desenchufar. */
    private class Conn(sock: Socket) : WebSock(sock, "OBS") {
        init { conns.add(this) }
        override fun close() { conns.remove(this); super.close() }
    }

    // ---------------------------------------------------------------- niveles de audio (2.ª conexión)

    /** Nivel actual (0..1, escala de dB) de cada fuente de audio, para la barrita de las teclas de micro. */
    val levels = ConcurrentHashMap<String, Float>()
    @Volatile var levelsAt = 0L
    /** Cuándo le ha llegado sonido por última vez a cada fuente, aunque tenga el volumen a cero. */
    val heardAt = ConcurrentHashMap<String, Long>()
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
                    c.timeout(5000)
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
                            var peak = 0.0; var raw = 0.0
                            for (k in 0 until ch.length()) ch.optJSONArray(k)?.let { peak = maxOf(peak, it.optDouble(1, 0.0)); raw = maxOf(raw, it.optDouble(2, 0.0)) }
                            if (raw > 0.00001) heardAt[inp.optString("inputName")] = SystemClock.elapsedRealtime()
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

    private fun hasMeterKeys(cfg: JSONObject) = Directo.on || anyKey(cfg) { it.optString("type") == "obs" && it.optString("request") in setOf("ToggleInputMute", "VolumeSlider") }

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
        for (k in scenes.length() - 1 downTo 0) scenes.getJSONObject(k).optString("sceneName").let { if (it != Directo.SCENE) sn.put(it) }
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
        return JSONObject().put("scenes", sn).put("inputs", inn).put("texts", texts).put("filters", filters).put("mics", JSONArray(mics(bg, cfg)))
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

    /** ¿Están silenciados todos los micrófonos? null: no hay, o es a propósito (la emergencia, una rutina, o la tecla de hablar). */
    private fun allMuted(cfg: JSONObject, now: Long): Boolean? {
        if (panicking || away != null || anyKey(cfg) { it.optBoolean("ptt") }) return null
        return try {
            if (Rutinas.quiet { bg.request(cfg, "GetCurrentProgramScene", null, true).optString("currentProgramSceneName") }) return null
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
        // Aquí, y no solo al mirar sus teclas: se puede haber empezado desde una de varias acciones.
        if (st.has("outputActive")) started("ToggleStream", live)
        if (rc.has("outputActive")) started("ToggleRecord", rc.optBoolean("outputActive"))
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
            fun useful(): Boolean { val c = deckCfg; return c != null && HidOut.netUp && connected && (Directo.on || hasObsKeys(c)) }
            while (true) {
                if (!useful()) { Thread.sleep(1000); continue }
                var c: Conn? = null
                try {
                    c = open(deckCfg!!, CHANGES)
                    c.timeout(3000)
                    eventsOn = true
                    poke()
                    while (true) {
                        val m = c.recvOrNull()
                        if (m == null) { if (!useful()) break; continue }
                        val o = JSONObject(m); if (o.optInt("op") != 5) continue
                        poke(); if (Directo.on) Directo.poke()
                        val d = o.optJSONObject("d")
                        val what = when (d?.optString("eventType")) { "StreamStateChanged" -> "ToggleStream"; "RecordStateChanged" -> "ToggleRecord"; else -> continue }
                        when (d.optJSONObject("eventData")?.optString("outputState")) {
                            "OBS_WEBSOCKET_OUTPUT_STARTED" -> hear(what, true)
                            "OBS_WEBSOCKET_OUTPUT_STOPPED" -> hear(what, false)
                        }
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
        Directo.start()
        if (poller != null) return
        poller = thread(name = "sdm-obs", isDaemon = true) {
            var statesAt = 0L
            var barAt = 0L
            var asked = true
            var met = false // ya se le ha quitado el sonido que pudiera tener de otra vez
            while (true) {
                val cfg = deckCfg
                val now = SystemClock.elapsedRealtime()
                try {
                    if (!bg.connected) met = false
                    if (cfg == null || !HidOut.netUp) forget()
                    else {
                        if (!hasObsKeys(cfg)) setStates(emptyMap(), emptyMap())
                        else if (asked || now - statesAt >= if (eventsOn) 3000 else 750) {
                            statesAt = now
                            val tm = HashMap<String, Timer>()
                            setStates(compute(cfg, tm), tm)
                        }
                        if (!cfg.optBoolean("barra", true) && !cfg.optBoolean("avisos", true) && !cfg.optBoolean("resumen", true) && !Twitch.ready) { bar = null; alert = null }
                        else if (now - barAt >= 950) { barAt = now; computeBar(cfg) }
                        if (bg.connected && !met) { bg.request(cfg, "GetCurrentProgramScene", null, false); met = true; metAt = now; if (playing == 0) hush(bg, cfg, false) }
                    }
                } catch (e: Exception) {
                    forget()
                    // OBS se ha cerrado: la conexión de las teclas no se entera sola hasta la siguiente pulsación, y parecería que sigue ahí.
                    if (cfg != null && !bg.connected && main.connected) try { main.request(cfg, "GetVersion", null, true) } catch (_: Exception) {}
                }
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

    /** Desde cuándo contesta OBS. */
    @Volatile private var metAt = 0L

    /**
     * Espera a que OBS acabe de abrirse. Dice que está listo un poco antes de estarlo, y si justo entonces se le pide crear una escena se
     * queda colgado para siempre. Si ya lleva un rato funcionando, no espera.
     */
    fun settle(cfg: JSONObject) {
        val s = aside(cfg, "GetStats", null)
        val left = metAt + 5000 - SystemClock.elapsedRealtime()
        if (left > 0 && s.optDouble("renderTotalFrames", 0.0) / s.optDouble("activeFps", 60.0).coerceAtLeast(1.0) < 120) Thread.sleep(left.coerceAtMost(5000))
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
            for (k in 0 until keys.length()) if (keys.optJSONObject(k)?.optJSONObject("action")?.optString("type") in setOf("obs", "rutina")) return true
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
                // «Empezar directo» enseña lo mismo que la tecla del directo.
                val what = if (a.optString("type") == "obs") a.optString("request") else if (a.optString("type") == "rutina" && a.optString("op") == "empezar") "ToggleStream" else continue
                val id = "$pi:${k.optInt("pos")}"
                val d = a.optJSONObject("data") ?: JSONObject()
                when (what) {
                    "ToggleStream" -> q("GetStreamStatus")?.let {
                        val on = it.optBoolean("outputActive"); started("ToggleStream", on)
                        if (on) { tm[id] = Timer("En directo\n", it.optLong("outputDuration"), SystemClock.elapsedRealtime(), false); out[id] = KeyState(true, null, null) }
                        else if (starting.containsKey("ToggleStream")) out[id] = KeyState(false, "Conectando…", null)
                    }
                    "ToggleRecord" -> q("GetRecordStatus")?.also { started("ToggleRecord", it.optBoolean("outputActive")) }?.takeIf { it.optBoolean("outputActive") }?.let {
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
