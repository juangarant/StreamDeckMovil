package org.sdm.panel

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Acciones que el móvil ejecuta él solo, sin programa en el ordenador:
 * atajos, texto y multimedia por el teclado USB; OBS mediante sus atajos de teclado; contador y reloj.
 */
class Local(private val ctx: Context) {
    companion object {
        /** Recorre todas las acciones de las teclas: también las de doble toque, mantener pulsado, «Varias» y «Alternar». */
        private fun eachAction(cfg: JSONObject, see: (JSONObject) -> Unit) {
            fun look(a: JSONObject?) {
                if (a == null) return
                see(a)
                look(a.optJSONObject("doble")); look(a.optJSONObject("mantener"))
                for (n in listOf("actions", "otras")) a.optJSONArray(n)?.let { l -> for (i in 0 until l.length()) look(l.optJSONObject(i)) }
            }
            val pages = cfg.optJSONArray("pages") ?: return
            for (p in 0 until pages.length()) {
                val keys = pages.optJSONObject(p)?.optJSONArray("keys") ?: continue
                for (k in 0 until keys.length()) look(keys.optJSONObject(k)?.optJSONObject("action"))
            }
        }

        /** ¿Hay alguna acción así en la configuración? */
        fun uses(cfg: JSONObject, which: (JSONObject) -> Boolean): Boolean { var hay = false; eachAction(cfg) { if (which(it)) hay = true }; return hay }

        /** OBS: empezar o parar el directo y la grabación. Pararlos se confirma manteniendo la tecla. */
        private val DELICATE = setOf("ToggleStream", "StopStream", "ToggleRecord", "StopRecord")

        /**
         * Qué más hace la tecla: 1 = doble toque, 2 = mantener pulsado (siempre en el temporizador, que así se reinicia, y en
         * los ambientes, que así guardan los volúmenes de ahora).
         * Las que ya se mantienen (hablar, confirmar…) no pueden. Igual que en el editor (hasLogic).
         */
        fun logic(a: JSONObject?): Int {
            if (a == null || a.optString("type") in setOf("", "none", "folder", "multi", "alterna", "volume")) return 0
            if (a.optBoolean("hold") || a.optBoolean("ptt") || a.optBoolean("confirm")) return 0
            if (a.optString("type") == "obs" && (a.optString("request") in DELICATE || a.optString("request") == "VolumeSlider")) return 0
            return (if (a.optJSONObject("doble") != null) 1 else 0) or
                (if (a.optJSONObject("mantener") != null || a.optString("type") in setOf("timer", "ambiente")) 2 else 0)
        }

        /** Las de OBS que salen bien sin que se note en la tecla: el panel les pone un «✓». Las demás ya lo enseñan (grabar, silenciar, un clip…). */
        fun silent(a: JSONObject): Boolean = a.optString("type") == "obs" && a.optString("request") in setOf("SaveReplayBuffer", "SaveScreenshot", "CreateRecordChapter", "SplitRecordFile")

        /** Para «Varias», doble toque y mantener: pulsar y soltar. Ahí nadie levanta el dedo, y se quedaría pulsada. */
        fun tap(a: JSONObject): JSONObject = if (!a.optBoolean("hold") && !a.optBoolean("ptt")) a
            else JSONObject(a.toString()).apply { remove("hold"); remove("ptt") }

        /** Contadores y temporizadores: su cuenta va con la acción, así no se pierde al mover la tecla de sitio. */
        private fun idOf(a: JSONObject, keyId: String) = a.optString("id").ifEmpty { keyId }
    }

    /**
     * Cada tipo de acción va por su carril: en cada uno se respeta el orden (pulsar antes que soltar), pero lo
     * que tarda en uno no retrasa a los demás. Antes había un solo carril: con OBS cerrado, o mientras se
     * abría un programa, la tecla de volumen tenía que esperar.
     */
    private val keyboard = lane("teclado")
    private val obs = Executors.newSingleThreadScheduledExecutor { Thread(it, "sdm-obs-teclas").apply { isDaemon = true } }
    private val computer = lane("ordenador")
    private val sounds = lane("sonidos")
    private val twitch = lane("twitch")
    /** Las «varias acciones» llevan pausas: cada una en su propio hilo. */
    private val multi = Executors.newCachedThreadPool { Thread(it, "sdm-varias").apply { isDaemon = true } }

    private fun lane(name: String) = Executors.newSingleThreadExecutor { Thread(it, "sdm-$name").apply { isDaemon = true } }

    private fun laneOf(a: JSONObject): java.util.concurrent.Executor = when (a.optString("type")) {
        "obs" -> obs
        "sound" -> sounds
        "app", "url", "volume", "ambiente" -> computer
        "twitch" -> twitch
        "system" -> if (a.optString("op") == "lock") keyboard else computer
        "multi", "alterna", "rutina" -> multi
        else -> keyboard
    }
    private val countersFile = File(ctx.filesDir, "contadores.json")
    private val counters = ConcurrentHashMap<String, Int>()
    init {
        try { val o = JSONObject(countersFile.readText()); for (k in o.keys()) counters[k] = o.optInt(k) } catch (_: Exception) {}
    }

    // ---------------------------------------------------------------- temporizadores
    /** Cuenta atrás o cronómetro de una tecla (en memoria): tocar = empezar/pausar, mantener = reiniciar. */
    private class Tm(val since: Long?, val acc: Long) // since: desde cuándo cuenta (null = en pausa)
    private val tms = ConcurrentHashMap<String, Tm>()
    private fun elapsed(t: Tm, now: Long) = t.acc + (if (t.since != null) now - t.since else 0L)
    // Con el reloj interno, no con la hora: Android la corrige al conectar el wifi y la cuenta daría un salto.
    private fun timerToggle(id: String) {
        val now = SystemClock.elapsedRealtime()
        tms.compute(id) { _, t -> if (t == null) Tm(now, 0) else if (t.since == null) Tm(now, t.acc) else Tm(null, elapsed(t, now)) }
    }
    /** Lo que le queda a una cuenta atrás (ms). */
    private fun left(a: JSONObject, t: Tm?, now: Long) = (a.optLong("seconds", 300) * 1000 - (if (t == null) 0L else elapsed(t, now))).coerceAtLeast(0)
    /** El tiempo que enseña un cronómetro o una cuenta atrás. */
    private fun shown(a: JSONObject, t: Tm?, now: Long) = if (a.optString("mode") == "stopwatch") fmt(if (t == null) 0L else elapsed(t, now)) else fmt(left(a, t, now) + 999)

    // ---------------------------------------------------------------- en la pantalla de OBS
    /** Textos de OBS que enseñan un contador o un temporizador: lo último que se ha escrito en cada uno. */
    private val said = HashMap<String, String>()
    private val rung = HashSet<String>() // cuentas atrás que ya han llegado a cero
    private val screen = Object()
    @Volatile private var screenCfg: JSONObject? = null
    private var screenKeys: List<Pair<String, JSONObject>> = emptyList()
    private var screenOn = false

    /** Mantiene al día esos textos y hace lo que toque cuando una cuenta atrás llega a cero. Se llama una vez. */
    fun startScreen() {
        if (screenOn) return
        screenOn = true
        kotlin.concurrent.thread(name = "sdm-textos", isDaemon = true) {
            while (true) {
                val busy = try { tellScreen() } catch (e: Throwable) { Diag.log("Textos de OBS: ${e.message}"); false }
                synchronized(screen) { try { screen.wait(if (busy) 200 else 1500) } catch (_: InterruptedException) {} }
            }
        }
    }
    private fun pokeScreen() = synchronized(screen) { screen.notifyAll() }

    /** Devuelve si hay algo que vigilar de cerca. */
    private fun tellScreen(): Boolean {
        val cfg = Obs.deckCfg ?: return false
        if (cfg !== screenCfg) {
            val l = ArrayList<Pair<String, JSONObject>>()
            val pages = cfg.optJSONArray("pages")
            for (p in 0 until (pages?.length() ?: 0)) { val keys = pages!!.optJSONObject(p)?.optJSONArray("keys") ?: continue
                for (i in 0 until keys.length()) { val k = keys.optJSONObject(i) ?: continue; val a = k.optJSONObject("action") ?: continue
                    if (a.optString("type") in setOf("counter", "timer") && (a.optString("obs_text").isNotEmpty() || a.optJSONObject("fin") != null)) l.add("$p:${k.optInt("pos")}" to a) } }
            screenKeys = l; screenCfg = cfg
        }
        if (screenKeys.isEmpty()) return false
        val now = SystemClock.elapsedRealtime()
        val want = LinkedHashMap<String, String>()
        for ((key, a) in screenKeys) {
            val id = idOf(a, key); val t = tms[id]
            if (a.optString("type") == "timer" && a.optString("mode") != "stopwatch") {
                if (left(a, t, now) > 0) rung.remove(id)
                else if (t?.since != null && rung.add(id)) a.optJSONObject("fin")?.let { run(it, cfg, "down", key) }
            }
            val text = a.optString("obs_text").ifEmpty { null } ?: continue
            want[text] = a.optString("obs_antes") + if (a.optString("type") == "counter") counter(id).toString() else shown(a, t, now)
        }
        if (!Obs.connected || !HidOut.netUp) { said.clear(); return true } // al volver, se escriben otra vez
        said.keys.retainAll(want.keys)
        for ((input, s) in want) if (said[input] != s) {
            try { Obs.setText(cfg, input, s) } catch (e: Obs.ObsError) { if (input !in said) Diag.log("Texto de OBS «$input»: ${e.message}") } catch (_: Exception) { continue }
            said[input] = s // si OBS no lo tiene, se vuelve a intentar cuando cambie
        }
        return true
    }

    // ---------------------------------------------------------------- mezclador
    private val wanted = ConcurrentHashMap<String, Float>()

    /** El dedo arrastra una tecla de volumen: la de un audio de OBS o la de un programa del ordenador. */
    fun slide(cfg: JSONObject, a: JSONObject, pos: Float, fail: (String) -> Unit) {
        if (a.optString("type") != "volume") return volume(cfg, a.optJSONObject("data")?.optString("inputName") ?: return, pos)
        val app = a.optString("app"); val name = a.optString("name")
        latest("app $app $name ${a.optString("donde")}", pos, volumes) { p ->
            // Aquí no hace falta el cubo: es el mismo recorrido que enseña el sistema.
            try { Directo.slide(cfg, a, p) } catch (e: Throwable) { Diag.log("Volumen de «$name»: ${e.message}"); fail(e.message ?: "no se ha podido cambiar el volumen") }
        }
    }

    /** Solo se manda lo último, aunque el dedo vaya más rápido que quien lo recibe. */
    private fun latest(what: String, pos: Float, lane: java.util.concurrent.Executor, go: (Double) -> Unit) {
        if (wanted.put(what, pos) != null) return // ya hay un envío esperando: se llevará este valor
        lane.execute { wanted.remove(what)?.let { go(it.toDouble()) } }
    }
    private val volumes = lane("volumen") // aparte: abrir un programa tarda, y el dedo no puede esperar

    fun volume(cfg: JSONObject, input: String, pos: Float) {
        latest("obs $input", pos, obs) { p ->
            // El oído no es lineal: con el cubo, como el mando «cúbico» de OBS, la mitad del recorrido suena a la mitad.
            try { Obs.request(cfg, "SetInputVolume", JSONObject().put("inputName", input).put("inputVolumeMul", p * p * p), quick = true); Obs.poke() }
            catch (e: Throwable) { Diag.log("Volumen de «$input»: ${e.message}") }
        }
    }

    private fun fmt(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60) else String.format(Locale.ROOT, "%02d:%02d", s / 60, s % 60)
    }

    fun counter(id: String) = counters[id] ?: 0

    fun setCounter(id: String, value: Int) { counters[id] = value; saveCounters(); pokeScreen() }

    /** Se escribe aparte y se cambia de golpe: si el móvil se apaga a mitad, quedan los números de antes. */
    private fun saveCounters() = synchronized(countersFile) {
        try {
            val tmp = File(countersFile.path + ".tmp")
            tmp.writeText(JSONObject(counters as Map<*, *>).toString())
            tmp.renameTo(countersFile)
        } catch (_: Exception) {}
    }

    /** phase: "down" al tocar, "up" al soltar (teclas de «mantener pulsado»). Se ejecuta en orden, en segundo plano. */
    fun run(a: JSONObject, cfg: JSONObject, phase: String, keyId: String, done: ((String?) -> Unit)? = null) {
        laneOf(a).execute {
            // Throwable: ninguna tecla, por rara que sea su configuración, puede cerrar el panel.
            val err = try {
                if (phase == "down") Diag.log("Tecla $keyId: ${describe(a)}")
                exec(a, cfg, phase, keyId); null
            } catch (e: Throwable) { e.message ?: e.toString() }
            err?.let { Diag.log("Error en la tecla $keyId: $it") }
            done?.invoke(err)
        }
    }

    /** Para el registro: qué acción es, sin el texto que escribe (puede ser una contraseña). */
    private fun describe(a: JSONObject): String = when (a.optString("type")) {
        "text" -> "texto (${a.optString("text").length} caracteres)"
        "alterna" -> "alternar: " + listOf("actions", "otras").joinToString(" / ") { n -> a.optJSONArray(n)?.let { l -> (0 until l.length()).joinToString(", ") { i -> l.optJSONObject(i)?.let(::describe).orEmpty() } }.orEmpty() }
        "multi" -> a.optJSONArray("actions")?.let { l -> "varias: " + (0 until l.length()).joinToString(", ") { i -> l.optJSONObject(i)?.let(::describe).orEmpty() } }.orEmpty()
        else -> JSONObject(a.toString()).apply { optJSONArray("vols")?.let { put("vols", it.length()) }; for (k in listOf("doble", "mantener")) optJSONObject(k)?.let { put(k, describe(it)) } }.toString()
    }

    /** "auto" (o sin elegir) = lo que se ha detectado al enchufar. */
    fun system(cfg: JSONObject): String = when (val o = cfg.optString("ordenador")) {
        "mac", "windows", "linux" -> o
        else -> HostDetect.host
    }
    private fun needKeyboard() {
        if (HidOut.ready) return
        HidOut.start(ctx)
        throw IllegalStateException("teclado USB no activo (${HidOut.problem})")
    }

    /** Se ha levantado el dedo: se suelta lo que mantenía esa tecla (si no mantenía nada, no hace nada). */
    private fun lift(cfg: JSONObject, keyId: String) {
        val mic = talking.remove(keyId)
        try { HidOut.letGo(keyId) } finally { if (mic != null) hush(cfg, mic) }
    }

    private val turns = ConcurrentHashMap<String, Any>()
    private fun steps(a: JSONObject, which: String, cfg: JSONObject, keyId: String) {
        val steps = a.optJSONArray(which) ?: return
        for (i in 0 until steps.length()) {
            val st = steps.optJSONObject(i) ?: continue
            if (st.optString("type") == "wait") { Thread.sleep(st.optLong("ms", 500)); continue }
            exec(tap(st), cfg, "down", keyId)
            Thread.sleep(a.optLong("delay_ms", 50))
        }
    }

    private fun exec(a: JSONObject, cfg: JSONObject, phase: String, keyId: String) {
        if (phase == "up") return lift(cfg, keyId)
        HidOut.os = system(cfg)
        val t = a.optString("type")
        if (t in setOf("hotkey", "text", "media") || (t == "system" && a.optString("op") == "lock")) needKeyboard()
        when (t) {
            "hotkey" -> {
                val combo = if (HidOut.mac && a.optString("mac").isNotEmpty()) a.optString("mac") else a.optString("keys")
                if (combo.isBlank()) throw IllegalStateException("esta tecla no tiene atajo: elígelo en el editor")
                if (a.optBoolean("hold")) HidOut.hold(combo, keyId) else HidOut.hotkey(combo)
            }
            "text" -> HidOut.text(a.optString("text"))
            "media" -> HidOut.media(a.optString("key"))
            "obs" -> {
                val combo = a.optString("hotkey"); val req = a.optString("request"); val data = a.optJSONObject("data")
                val mic = if (a.optBoolean("ptt") && req == "ToggleInputMute") data?.optString("inputName").orEmpty() else null // pulsar para hablar
                // Primero, directo a OBS por la red del cable. Si OBS no contesta, con su atajo de teclado.
                if (HidOut.netUp) try {
                    if (mic == null) Obs.request(cfg, req, data, quick = true) else { talking[keyId] = mic; mute(cfg, mic, false) }
                    Obs.poke()
                    return
                } catch (e: Exception) {
                    if (e !is Obs.Unanswered) talking.remove(keyId) // no le ha llegado: al soltar no hay micrófono que cerrar
                    if (e is Obs.ObsError || combo.isEmpty()) throw e
                }
                if (combo.isEmpty()) throw IllegalStateException("esta tecla de OBS no tiene atajo asignado (ábrela en el editor)")
                needKeyboard()
                if (mic != null) HidOut.hold(combo, keyId) else HidOut.hotkey(combo)
            }
            "counter" -> { counters.merge(idOf(a, keyId), a.optInt("step", 1)) { x, y -> x + y }; saveCounters(); pokeScreen() }
            "timer" -> { timerToggle(idOf(a, keyId)); pokeScreen() }
            "timer_reset" -> { tms.remove(idOf(a, keyId)); pokeScreen() }
            "multi" -> {
                steps(a, "actions", cfg, keyId)
            }
            // Un toque hace «actions» y el siguiente, «otras». La tecla cambia de aspecto al momento; si algo falla, vuelve a estar como
            // antes, y al tocarla otra vez se repite. Dos toques seguidos: el segundo espera a que acabe el primero.
            "alterna" -> { val id = idOf(a, keyId); synchronized(turns.getOrPut(id) { Any() }) {
                val was = counter(id); setCounter(id, if (was == 1) 0 else 1)
                try { steps(a, if (was == 1) "otras" else "actions", cfg, keyId) } catch (e: Throwable) { setCounter(id, was); throw e }
            } }
            "clock", "folder", "page", "chat", "" -> {}
            // Con SDM Escritorio (la app opcional del ordenador): al instante y sin que se vea nada.
            // La tecla vale para cualquier ordenador: la app busca la misma aplicación en el suyo (con el nombre
            // acierta más). «en» son las elegidas a mano para un sistema: {"windows": {"app", "name"}}.
            "app" -> {
                val own = a.optJSONObject("en")?.optJSONObject(AgentLink.os) ?: a
                if (own.optString("app").isEmpty()) throw IllegalStateException("esta tecla no tiene aplicación: elígela en el editor")
                AgentLink.must(JSONObject().put("t", "open").put("app", own.optString("app")).put("name", own.optString("name")))
            }
            "url" -> if (a.optString("url").isBlank()) throw IllegalStateException("esta tecla no tiene dirección: escríbela en el editor")
                else AgentLink.must(JSONObject().put("t", "url").put("url", a.optString("url")))
            "volume" -> { if (a.optString("app").isEmpty()) throw IllegalStateException("esta tecla no tiene programa: elígelo en el editor"); Directo.toggle(cfg, a) }
            "ambiente" -> { Ambientes.apply(cfg, a.optJSONArray("vols")); Ambientes.last = keyId }
            "rutina" -> Rutinas.run(cfg, a)
            "command" -> throw IllegalStateException("esta tecla es antigua: cámbiala por «Aplicación» en el editor")
            "system" -> when (a.optString("op")) {
                "mic" -> AgentLink.must(JSONObject().put("t", "mic"))
                "output" -> { AgentLink.needs(42); AgentLink.must(JSONObject().put("t", "output").put("outs", a.optJSONArray("outs") ?: org.json.JSONArray())) }
                "song" -> HidOut.media("play_pause")
                "cpu", "mem", "temp" -> {} // solo enseñan
                "folder" -> AgentLink.must(JSONObject().put("t", "folder").put("path", a.optString("path")))
                // Bloquear: con el teclado USB, el atajo de cada sistema (no necesita la app).
                "lock" -> HidOut.hotkey(when (system(cfg)) { "mac" -> "ctrl+cmd+q"; "linux" -> "super+l"; else -> "win+l" })
                else -> throw IllegalStateException("acción del ordenador desconocida")
            }
            "sound" -> playSound(cfg, a)
            "twitch" -> Twitch.run(a)
            else -> throw IllegalStateException("tipo de acción desconocido: $t")
        }
    }

    /** Pulsar para hablar: teclas pulsadas ahora y el micrófono que ha abierto cada una en OBS. */
    private val talking = ConcurrentHashMap<String, String>()

    private fun mute(cfg: JSONObject, mic: String, on: Boolean) =
        Obs.request(cfg, "SetInputMute", JSONObject().put("inputName", mic).put("inputMuted", on), quick = !on)

    /**
     * Cierra el micrófono al soltar la tecla. Si OBS no contesta justo entonces (está abriendo una escena, se ha soltado el
     * cable…), se sigue intentando hasta que lo haga (10 minutos como mucho): no se puede quedar abierto sin que nadie lo note.
     */
    private fun hush(cfg: JSONObject, mic: String, tries: Int = 0) {
        if (talking.containsValue(mic)) return // lo mantiene abierto otra tecla, o se ha vuelto a pulsar esta
        try {
            if (tries == 0 || Obs.connected) { mute(cfg, mic, true); Obs.poke(); return }
        } catch (e: Obs.ObsError) {
            if (tries == 0) throw e else return
        } catch (_: Exception) {}
        if (tries < 600) obs.schedule({ hush(Obs.deckCfg ?: cfg, mic, tries + 1) }, 1, java.util.concurrent.TimeUnit.SECONDS)
        if (tries == 0) throw IllegalStateException("OBS no contesta: el micrófono se cerrará en cuanto vuelva")
    }

    /** Sonidos: suenan en el ordenador a través de OBS (así se oyen en el directo), no en el móvil. */
    private fun playSound(cfg: JSONObject, a: JSONObject) {
        if (a.optBoolean("stop")) { // «Parar todos los sonidos»
            if (!HidOut.netUp) { AgentLink.send(JSONObject().put("t", "stop_sounds")); return }
            try { Obs.request(cfg, "StopSounds", null, true) } // también avisa a SDM Escritorio
            catch (_: Exception) { AgentLink.send(JSONObject().put("t", "stop_sounds")) }
            return
        }
        val f = a.optString("file")
        if (f.isEmpty()) throw IllegalStateException("esta tecla no tiene sonido")
        // Rutas antiguas (de SDM Hub en el ordenador): se busca el archivo con el mismo nombre en el móvil.
        val name = f.substringAfterLast('/').substringAfterLast('\\')
        val file = File(ctx.filesDir, "sonidos/$name")
        if (!file.exists()) throw IllegalStateException("no encuentro el sonido «$name» en el móvil: vuelve a elegirlo en el editor")
        // Si cada programa sale en el directo por su cuenta, a OBS ya no le llega lo que suena por SDM Escritorio: lo toca OBS, que lo
        // emite y lo pone en los auriculares.
        val live = Directo.on && HidOut.netUp
        if (live) try { return Obs.playSound(cfg, name, a.optDouble("volume", 1.0)) } catch (e: Exception) { Diag.log("Sonido por OBS: ${e.message}; pruebo por SDM Escritorio") }
        // Con SDM Escritorio: por la salida de audio del ordenador (tus auriculares). Si no, por OBS.
        if (AgentLink.connected) {
            val r = AgentLink.request(JSONObject().put("t", "sound").put("file", name).put("size", file.length())
                .put("mod", file.lastModified()).put("volume", a.optDouble("volume", 1.0)), 8000)
            if (r != null && !r.has("error")) return
            Diag.log("Sonido por SDM Escritorio: ${r?.optString("error") ?: "no responde"}; pruebo por OBS")
        }
        if (!HidOut.netUp) throw IllegalStateException("los sonidos suenan por OBS y la red del cable no está activa")
        try { Obs.playSound(cfg, name, a.optDouble("volume", 1.0)) }
        catch (e: Exception) { throw IllegalStateException("los sonidos suenan por OBS: ${e.message}") }
    }

    /** Aplicaciones que abren las teclas: SDM Escritorio dice cuál es cada una en su ordenador. */
    fun appKeys(cfg: JSONObject): org.json.JSONArray {
        val names = LinkedHashMap<String, String>()
        eachAction(cfg) { if (it.optString("type") == "app" && it.optString("app").isNotEmpty()) names[it.optString("app")] = it.optString("name") }
        return org.json.JSONArray(names.map { (app, name) -> JSONObject().put("app", app).put("name", name) })
    }

    /** Sonidos que usan las teclas, para que SDM Escritorio los tenga copiados antes de pulsarlas. */
    fun soundFiles(cfg: JSONObject): org.json.JSONArray {
        val names = LinkedHashSet<String>()
        eachAction(cfg) { if (it.optString("type") == "sound" && !it.optBoolean("stop")) names.add(it.optString("file").substringAfterLast('/').substringAfterLast('\\')) }
        val out = org.json.JSONArray()
        for (n in names) {
            val f = File(ctx.filesDir, "sonidos/$n")
            if (n.isNotEmpty() && f.isFile) out.put(JSONObject().put("file", n).put("size", f.length()).put("mod", f.lastModified()))
        }
        return out
    }

    private val hhmmFmt = SimpleDateFormat("HH:mm", Locale.getDefault())

    /** Estados que calcula el móvil: el número del contador y la hora del reloj. (Solo desde el hilo de la pantalla.) */
    fun states(deck: Deck): Map<String, KeyState> {
        val out = HashMap<String, KeyState>(Obs.states)
        val now = SystemClock.elapsedRealtime()
        for ((id, t) in Obs.timers) out[id] = KeyState(true, t.label(now), null)
        val moods = LinkedHashMap<String, JSONObject>()
        val hhmm = hhmmFmt.apply { timeZone = java.util.TimeZone.getDefault() }.format(Date()) // la zona, por si se cambia en Ajustes
        deck.pages.forEachIndexed { pi, p ->
            for (k in p.keys) {
                val id = "$pi:${k.pos}"
                val a = k.action ?: continue
                when (a.optString("type")) {
                    "counter" -> out[id] = KeyState(false, null, counter(idOf(a, id)).toString())
                    "alterna" -> if (counter(idOf(a, id)) == 1) out[id] = KeyState(true, null, null, alt = true)
                    "volume" -> (if (a.optString("donde") == "directo") Directo.state(a) else PcData.volume(a))?.let { out[id] = if (p.volumes) it.copy(label = null, icon = "${Math.round(it.vol * 100)} %") else it }
                    "ambiente" -> moods[id] = a
                    "rutina" -> Rutinas.state(a, now)?.let { out[id] = it }
                    "clock" -> out[id] = KeyState(false, null, hhmm)
                    "twitch" -> Twitch.state(a)?.let { out[id] = it }
                    "system" -> PcData.opOf(a)?.let { PcData.state(it) }?.let { out[id] = it }
                    "timer" -> {
                        val t = tms[idOf(a, id)]
                        val on = t?.since != null
                        if (a.optString("mode") == "stopwatch") out[id] = KeyState(on, null, shown(a, t, now))
                        else {
                            val rem = left(a, t, now)
                            // Al llegar a cero la tecla se ilumina (y se queda en 00:00 hasta reiniciarla manteniéndola).
                            out[id] = KeyState(on || (t != null && rem == 0L), if (t != null && rem == 0L) "¡Tiempo!" else null, shown(a, t, now))
                        }
                    }
                }
            }
        }
        if (moods.isNotEmpty()) for (id in Ambientes.lit(moods)) out[id] = KeyState(true, null, null)
        return out
    }
}
