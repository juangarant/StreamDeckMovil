package org.sdm.panel

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * El volumen de cada programa también en el directo (Mac).
 *
 * En Mac, OBS recoge cada programa antes de que SDM lo baje: lo que se oye en los cascos y lo que sale en el directo son dos
 * volúmenes. Aquí, cada programa elegido tiene en OBS su propia fuente de audio, y su tecla cambia los dos.
 *
 * Las fuentes van juntas en una escena ([SCENE]) que se mete, bloqueada, en las demás. No se apunta nada en el móvil: cada
 * fuente lleva escrito de qué programa es («sdm») y de qué arranque suyo («sdm_pid»), y así vale también al cambiar de móvil.
 */
object Directo {
    const val SCENE = "🔊 Programas del ordenador (SDM Panel)"
    private const val KIND = "sck_audio_capture"
    private const val SLOT = "sdm_panel"

    class Source(val id: String, val name: String, val input: String, val pid: Long, val state: KeyState)
    /** Los programas que salen en el directo, por su identificador. */
    @Volatile var sources: Map<String, Source> = emptyMap()
        private set
    /** ¿Está puesto? (Lo está desde que se añade el primer programa.) */
    @Volatile var on = false
        private set
    /** Los que se ha dicho que no salgan, y las fuentes de todo el ordenador que ha silenciado SDM. */
    @Volatile private var no: Map<String, String> = emptyMap()
    @Volatile private var hushed: List<String> = emptyList()
    var onChange: (() -> Unit)? = null

    /** Lo que se le pregunta a SDM Escritorio (las pruebas ponen aquí lo suyo). */
    internal var able = { AgentLink.connected && AgentLink.knows("directo") }
    internal var volume: (String, String, Double?) -> JSONObject = { app, name, vol -> AgentLink.volume(app, name, vol) }
    internal var programs = { AgentLink.must(JSONObject().put("t", "volumes")).list("volumes") }
    /** Como SDM en el Mac: a la mitad del recorrido se oye la mitad. Así, al moverlos juntos, los dos dicen lo mismo. */
    private fun gain(p: Double) = p * p

    fun of(app: String, name: String): Source? = sources[app] ?: sources.values.firstOrNull { it.name == name && name.isNotEmpty() }
    fun state(a: JSONObject): KeyState? = of(a.optString("app"), a.optString("name"))?.state

    // ---------------------------------------------------------------- lo que hacen las teclas

    /** Dónde cambia el volumen esa tecla: "" (en los dos sitios, si el programa sale en el directo), "yo" o "directo". */
    private fun where(a: JSONObject) = a.optString("donde")
    private fun out(a: JSONObject) = of(a.optString("app"), a.optString("name")) ?: throw IllegalStateException("«${a.optString("name")}» no sale en el directo: añádelo en Ajustes → OBS")

    fun slide(cfg: JSONObject, a: JSONObject, p: Double) {
        if (where(a) != "directo") volume(a.optString("app"), a.optString("name"), p)
        val s = if (where(a) == "directo") out(a) else if (where(a) == "yo") return else of(a.optString("app"), a.optString("name")) ?: return
        r(cfg, "SetInputVolume", JSONObject().put("inputName", s.input).put("inputVolumeMul", gain(p)))
        note(s, s.state.copy(vol = p.toFloat()))
    }

    fun toggle(cfg: JSONObject, a: JSONObject) {
        val s = if (where(a) == "directo") out(a) else if (where(a) == "yo") null else of(a.optString("app"), a.optString("name"))
        // Los dos quedan igual: manda lo que se oye en el ordenador.
        val off = if (where(a) == "directo") !s!!.state.off else volume(a.optString("app"), a.optString("name"), null).optBoolean("muted")
        if (s == null) return
        r(cfg, "SetInputMute", JSONObject().put("inputName", s.input).put("inputMuted", off))
        note(s, face(s.state.vol, off))
    }

    /** Lo deja así solo en el directo, si ahí sale por su cuenta: lo del ordenador ya se ha hecho aparte (Ambientes.kt). */
    fun put(cfg: JSONObject, app: String, name: String, vol: Double, off: Boolean) {
        val s = of(app, name) ?: return
        val p = vol.coerceIn(0.0, 1.0)
        if (Math.abs(s.state.vol - p) > 0.004) r(cfg, "SetInputVolume", named(s.input).put("inputVolumeMul", gain(p)))
        if (s.state.off != off) r(cfg, "SetInputMute", named(s.input).put("inputMuted", off))
        note(s, face(p.toFloat(), off))
    }

    private fun face(vol: Float, off: Boolean) = KeyState(false, if (off) "Silenciado" else null, null, off = off, vol = vol)
    /** Se sabe ya, sin esperar a preguntárselo a OBS. */
    @Synchronized private fun note(s: Source, st: KeyState) {
        val now = sources[s.id] ?: return
        sources = sources + (s.id to Source(now.id, now.name, now.input, now.pid, st)); onChange?.invoke()
    }

    // ---------------------------------------------------------------- vigilar

    private var worker: Thread? = null
    private val wake = Object()
    private var poked = false
    /** Ha cambiado algo en OBS o en lo que suena. */
    fun poke() { synchronized(wake) { poked = true; wake.notifyAll() } }

    fun start() {
        if (worker != null) return
        worker = thread(name = "sdm-directo", isDaemon = true) {
            while (true) {
                val cfg = Obs.deckCfg
                val ok = cfg != null && HidOut.netUp && able() && try { step(cfg); true } catch (_: Exception) { false }
                if (!ok && on) forget()
                synchronized(wake) { if (!poked) wake.wait(if (on) 2000 else 5000); poked = false }
                Thread.sleep(150) // OBS avisa a ráfagas
            }
        }
    }

    private fun forget() { on = false; sources = emptyMap(); settings.clear(); onChange?.invoke() }

    private fun r(cfg: JSONObject, type: String, d: JSONObject? = null) = Obs.aside(cfg, type, d)
    private fun tryR(cfg: JSONObject, type: String, d: JSONObject? = null): JSONObject? = try { r(cfg, type, d) } catch (_: Obs.ObsError) { null }
    private fun named(n: String) = JSONObject().put("inputName", n)
    private fun JSONObject.list(k: String): List<JSONObject> = optJSONArray(k)?.let { l -> (0 until l.length()).mapNotNull { l.optJSONObject(it) } } ?: emptyList()

    /** Una vuelta: qué hay en OBS, y que siga todo como tiene que estar. */
    @Synchronized private fun step(cfg: JSONObject) {
        look(cfg)
        if (!on) return
        nest(cfg)
        for (s in sources.values.toList()) if (stale(s, PcData.apps().firstOrNull { it.id == s.id && it.pid != 0L && it.here })) again(cfg, s)
    }

    /** Lo escrito en cada fuente: no cambia, así que se lee una vez. */
    private val settings = HashMap<String, JSONObject>()

    private fun look(cfg: JSONObject) {
        val was = on; val before = sources
        val there = r(cfg, "GetSceneList").list("scenes").any { it.optString("sceneName") == SCENE }
        if (!there) { if (was) forget(); return }
        if (!was) load(cfg)
        val out = LinkedHashMap<String, Source>(); val seen = HashSet<String>()
        for (i in r(cfg, "GetSceneItemList", JSONObject().put("sceneName", SCENE)).list("sceneItems")) {
            val n = i.optString("sourceName"); if (i.optString("inputKind") != KIND) continue
            seen.add(n)
            val st = settings.getOrPut(n) { tryR(cfg, "GetInputSettings", named(n))?.optJSONObject("inputSettings") ?: return@getOrPut JSONObject() }
            val id = st.optString("sdm"); if (id.isEmpty() || id in out) continue
            val mul = tryR(cfg, "GetInputVolume", named(n))?.optDouble("inputVolumeMul", 1.0) ?: 1.0
            out[id] = Source(id, st.optString("sdm_nombre").ifEmpty { id }, n, st.optLong("sdm_pid"), face(Math.sqrt(mul).toFloat(), tryR(cfg, "GetInputMute", named(n))?.optBoolean("inputMuted") == true))
        }
        settings.keys.retainAll(seen)
        sources = out; on = true
        if (!was || before.keys != out.keys || out.any { (k, v) -> before[k]?.state != v.state }) onChange?.invoke()
    }

    /**
     * Que en cada escena suene, y una sola vez. Si una escena lleva otra dentro, las dos con los programas, se oirían dos veces:
     * en la que se ve están siempre, y en las que lleva dentro no.
     */
    private fun nest(cfg: JSONObject) {
        class Item(val id: Int, val name: String, val on: Boolean, val scene: Boolean)
        val now = r(cfg, "GetCurrentProgramScene").optString("currentProgramSceneName")
        val all = LinkedHashMap<String, List<Item>>()
        for (s in r(cfg, "GetSceneList").list("scenes").map { it.optString("sceneName") }) if (s != SCENE)
            all[s] = r(cfg, "GetSceneItemList", JSONObject().put("sceneName", s)).list("sceneItems").map { Item(it.optInt("sceneItemId"), it.optString("sourceName"), it.optBoolean("sceneItemEnabled"), it.optString("sourceType") == "OBS_SOURCE_TYPE_SCENE" && !it.optBoolean("isGroup")) }
        val plan = plan(all.mapValues { (_, l) -> l.filter { it.scene && it.on && it.name != SCENE }.map { it.name } }, now)
        // Primero las que dejan de llevarlo: mejor un instante sin sonido que un golpe al doble.
        for ((s, want) in plan.entries.sortedBy { it.value }) {
            val mine = all.getValue(s).firstOrNull { it.name == SCENE }
            val at = JSONObject().put("sceneName", s)
            if (mine == null) {
                if (!want) continue
                val id = tryR(cfg, "CreateSceneItem", JSONObject(at.toString()).put("sourceName", SCENE).put("sceneItemEnabled", true))?.optInt("sceneItemId", -1) ?: continue
                at.put("sceneItemId", id)
                tryR(cfg, "SetSceneItemIndex", JSONObject(at.toString()).put("sceneItemIndex", 0))
                tryR(cfg, "SetSceneItemLocked", at.put("sceneItemLocked", true))
            } else if (mine.on != want) tryR(cfg, "SetSceneItemEnabled", at.put("sceneItemId", mine.id).put("sceneItemEnabled", want))
        }
    }

    /** En qué escenas va. [inside]: las que lleva dentro cada una; [now]: la que se ve. */
    internal fun plan(inside: Map<String, List<String>>, now: String): Map<String, Boolean> {
        fun below(s: String, seen: HashSet<String> = HashSet()): Set<String> { for (c in inside[s].orEmpty()) if (seen.add(c)) below(c, seen); return seen }
        val shown = below(now); val nested = inside.values.flatten().toSet(); val out = LinkedHashMap<String, Boolean>()
        for (s in inside.keys) out[s] = if (s == now) true else s !in shown && s !in nested
        // La que lleva dentro la que se ve ya suena por ella.
        for (s in inside.keys) if (s != now && now in below(s)) out[s] = false
        return out
    }

    // ---------------------------------------------------------------- volver a conectar

    private class Try(var pid: Long) { var n = 0; var at = 0L }
    private val tries = ConcurrentHashMap<String, Try>()

    /**
     * ¿Hay que rehacer esa fuente? Cuando un programa se cierra y se vuelve a abrir, OBS se queda sin su sonido y no hay otra
     * forma de que lo recupere. Se sabe porque es otro proceso o, si no, porque suena en el ordenador y a OBS no le llega nada.
     */
    private fun stale(s: Source, app: PcData.App?): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (app == null) { tries.remove(s.id); return false }
        val t = tries.getOrPut(s.id) { Try(s.pid).also { it.at = now } }
        val again = if (app.pid != s.pid) app.pid != t.pid || now - t.at > 5000 else {
            if (now - Obs.levelsAt > 3000 || s.state.off || now - (Obs.heardAt[s.input] ?: 0L) < 10_000) { if (now - (Obs.heardAt[s.input] ?: 0L) < 10_000) t.n = 0; false }
            else now - t.at > 10_000L shl t.n.coerceAtMost(5)
        }
        if (again) { t.pid = app.pid; t.at = now; t.n++ }
        return again
    }

    /** La fuente, hecha otra vez para el programa que hay ahora, con todo lo que se le haya puesto en OBS. */
    private fun again(cfg: JSONObject, s: Source) {
        val app = PcData.apps().firstOrNull { it.id == s.id && it.pid != 0L } ?: return
        val old = named(s.input); val mid = s.input + " …"
        tryR(cfg, "RemoveInput", named(mid)) // por si la última vez se quedó a medias
        val set = r(cfg, "GetInputSettings", old).optJSONObject("inputSettings") ?: JSONObject()
        set.put("type", 1).put("application", app.bundle).put("sdm_pid", app.pid)
        val vol = r(cfg, "GetInputVolume", old).optDouble("inputVolumeMul", 1.0); val off = r(cfg, "GetInputMute", old).optBoolean("inputMuted")
        val tracks = tryR(cfg, "GetInputAudioTracks", old)?.optJSONObject("inputAudioTracks")
        val monitor = tryR(cfg, "GetInputAudioMonitorType", old)?.optString("monitorType")
        val delay = tryR(cfg, "GetInputAudioSyncOffset", old)?.optInt("inputAudioSyncOffset") ?: 0
        val side = tryR(cfg, "GetInputAudioBalance", old)?.optDouble("inputAudioBalance", 0.5) ?: 0.5
        val filters = tryR(cfg, "GetSourceFilterList", JSONObject().put("sourceName", s.input))?.list("filters").orEmpty().sortedBy { it.optInt("filterIndex") }
        r(cfg, "CreateInput", JSONObject().put("sceneName", SCENE).put("inputName", mid).put("inputKind", KIND).put("inputSettings", set).put("sceneItemEnabled", true))
        // Callada hasta que se vaya la otra, para que no suenen las dos.
        r(cfg, "SetInputMute", named(mid).put("inputMuted", true))
        r(cfg, "SetInputVolume", named(mid).put("inputVolumeMul", vol))
        if (tracks != null) tryR(cfg, "SetInputAudioTracks", named(mid).put("inputAudioTracks", tracks))
        if (!monitor.isNullOrEmpty()) tryR(cfg, "SetInputAudioMonitorType", named(mid).put("monitorType", monitor))
        if (delay != 0) tryR(cfg, "SetInputAudioSyncOffset", named(mid).put("inputAudioSyncOffset", delay))
        if (side != 0.5) tryR(cfg, "SetInputAudioBalance", named(mid).put("inputAudioBalance", side))
        for (f in filters) {
            val at = JSONObject().put("sourceName", mid).put("filterName", f.optString("filterName"))
            tryR(cfg, "CreateSourceFilter", JSONObject(at.toString()).put("filterKind", f.optString("filterKind")).put("filterSettings", f.optJSONObject("filterSettings") ?: JSONObject()))
            if (!f.optBoolean("filterEnabled", true)) tryR(cfg, "SetSourceFilterEnabled", at.put("filterEnabled", false))
        }
        r(cfg, "RemoveInput", old)
        r(cfg, "SetInputMute", named(mid).put("inputMuted", off))
        // OBS tarda un instante en soltar el nombre.
        val name = (0 until 20).any { if (it > 0) Thread.sleep(50); tryR(cfg, "SetInputName", named(mid).put("newInputName", s.input)) != null }
        settings.remove(s.input); settings.remove(mid)
        if (name) Obs.heardAt.remove(s.input)
        Diag.log("OBS: «${s.name}» se ha vuelto a conectar${if (name) "" else " (con otro nombre)"}")
        look(cfg)
    }

    // ---------------------------------------------------------------- añadir y quitar

    /** Lo que recuerda OBS por SDM: qué se ha silenciado y qué programas no salen. */
    private fun load(cfg: JSONObject) {
        val v = tryR(cfg, "GetPersistentData", JSONObject().put("realm", REALM).put("slotName", SLOT))?.optJSONObject("slotValue") ?: JSONObject()
        hushed = v.optJSONArray("callados")?.let { l -> (0 until l.length()).map { l.optString(it) } } ?: emptyList()
        no = v.optJSONObject("no")?.let { o -> o.keys().asSequence().associateWith { o.optString(it) } } ?: emptyMap()
    }
    private const val REALM = "OBS_WEBSOCKET_DATA_REALM_PROFILE"
    private fun store(cfg: JSONObject) { r(cfg, "SetPersistentData", JSONObject().put("realm", REALM).put("slotName", SLOT).put("slotValue", JSONObject().put("callados", JSONArray(hushed)).put("no", JSONObject(no as Map<*, *>)))) }

    /** Las fuentes que recogen el ordenador entero: con ellas, cada programa se oiría dos veces. */
    private fun whole(cfg: JSONObject): List<String> = r(cfg, "GetInputList").list("inputs").filter { i ->
        val k = i.optString("unversionedInputKind").ifEmpty { i.optString("inputKind") }
        if (k == "coreaudio_output_capture") true
        else if (k != KIND && k != "screen_capture") false
        else tryR(cfg, "GetInputSettings", named(i.optString("inputName")))?.optJSONObject("inputSettings")?.let { !it.has("sdm") && it.optInt("type", 0) == 0 } == true
    }.map { it.optString("inputName") }

    private fun quiet(cfg: JSONObject, n: String) = tryR(cfg, "GetInputMute", named(n))?.optBoolean("inputMuted") == true

    @Synchronized private fun add(cfg: JSONObject, id: String) {
        val app = programs().firstOrNull { it.optString("id") == id && !it.optBoolean("idle") } ?: throw IllegalStateException("ese programa no está sonando ahora: ponlo a sonar y vuelve a intentarlo")
        if (app.optString("bundle").isEmpty()) throw IllegalStateException("OBS no puede recoger el sonido de «${app.optString("name")}»")
        look(cfg)
        if (id in sources) return
        val first = !on
        if (first) { load(cfg); Obs.settle(cfg); r(cfg, "CreateScene", JSONObject().put("sceneName", SCENE)) }
        val name = app.optString("name"); val input = "🔊 $name (SDM)"
        try {
            r(cfg, "CreateInput", JSONObject().put("sceneName", SCENE).put("inputName", input).put("inputKind", KIND).put("sceneItemEnabled", true)
                .put("inputSettings", JSONObject().put("type", 1).put("application", app.optString("bundle")).put("sdm", id).put("sdm_nombre", name).put("sdm_pid", app.optLong("pid"))))
        } catch (e: Obs.ObsError) {
            if (first) tryR(cfg, "RemoveScene", JSONObject().put("sceneName", SCENE))
            throw IllegalStateException("OBS no ha podido crear la fuente de «$name». Hace falta OBS 30 o posterior (${e.message})")
        }
        // Empieza como se oye en el ordenador.
        r(cfg, "SetInputVolume", named(input).put("inputVolumeMul", gain(app.optDouble("vol", 1.0))))
        if (app.optBoolean("muted")) r(cfg, "SetInputMute", named(input).put("inputMuted", true))
        no = no - id
        if (first) for (n in whole(cfg)) if (n !in hushed && !quiet(cfg, n)) { r(cfg, "SetInputMute", named(n).put("inputMuted", true)); hushed = hushed + n }
        store(cfg)
        Diag.log("OBS: «$name» sale en el directo por su cuenta${if (first && hushed.isNotEmpty()) "; silenciado: $hushed" else ""}")
        look(cfg); nest(cfg)
    }

    @Synchronized private fun drop(cfg: JSONObject, id: String) {
        look(cfg)
        sources[id]?.let { r(cfg, "RemoveInput", named(it.input)); no = no + (id to it.name) } // y no se vuelve a preguntar por él
        store(cfg)
        if (sources.keys.all { it == id }) off(cfg) else { for (i in 0 until 10) { look(cfg); if (id !in sources) break; Thread.sleep(50) } }
    }

    /** OBS, como estaba. */
    @Synchronized private fun off(cfg: JSONObject) {
        look(cfg); if (!on) load(cfg)
        for (s in sources.values) tryR(cfg, "RemoveInput", named(s.input))
        if (on) r(cfg, "RemoveScene", JSONObject().put("sceneName", SCENE))
        for (n in hushed) tryR(cfg, "SetInputMute", named(n).put("inputMuted", false))
        hushed = emptyList(); no = emptyMap(); store(cfg); forget()
        Diag.log("OBS: los programas ya no salen por su cuenta")
    }

    /** Lo que pide el editor (o el aviso del panel). Devuelve cómo queda. */
    fun ask(cfg: JSONObject, m: JSONObject): JSONObject {
        if (!able()) throw IllegalStateException("hace falta un Mac con SDM Escritorio al día")
        if (!HidOut.netUp) throw IllegalStateException("la red por el cable no está activa")
        val id = m.optString("id")
        when (m.optString("action")) {
            "add" -> add(cfg, id)
            "remove" -> drop(cfg, id)
            "off" -> off(cfg)
            "no" -> synchronized(this) { no = no + (id to m.optString("name")); store(cfg) }
            // Volver a oír (o a callar) una de las que recogen todo.
            "whole" -> synchronized(this) { val n = m.optString("name"); val on = m.optBoolean("on"); r(cfg, "SetInputMute", named(n).put("inputMuted", !on)); hushed = if (on) hushed - n else hushed + n; store(cfg) }
            else -> synchronized(this) { look(cfg) }
        }
        poke()
        return JSONObject().put("ok", true).put("on", on)
            .put("programs", JSONArray(sources.values.map { JSONObject().put("id", it.id).put("name", it.name) }))
            .put("whole", JSONArray(if (on) synchronized(this) { whole(cfg) }.map { JSONObject().put("name", it).put("on", !quiet(cfg, it)) } else emptyList<Any>()))
    }

    // ---------------------------------------------------------------- avisar

    private val first = ConcurrentHashMap<String, Long>()
    /** Un programa que suena en el ordenador y no sale en el directo, si no se ha dicho ya que no salga. */
    fun missing(now: Long = SystemClock.elapsedRealtime()): PcData.App? {
        if (!on) { first.clear(); return null }
        val l = PcData.apps().filter { it.here && it.bundle.isNotEmpty() && it.id !in sources && it.id !in no && it.id != "com.obsproject.obs-studio" }
        first.keys.retainAll(l.map { it.id }.toSet())
        return l.firstOrNull { now - first.getOrPut(it.id) { now } > 3000 } // un pitido suelto no cuenta
    }
}
