package org.sdm.panel

import org.json.JSONArray
import org.json.JSONObject
import java.net.Socket

/** Los programas que salen en el directo cada uno por su cuenta (Directo.kt), con el OBS simulado de obs_falso.py. */
fun programas(host: String) {
    setProp(HidOut, "netUp", true)
    fun wait(ms: Long, ok: () -> Boolean): Boolean { val t = System.nanoTime(); while (!ok() && System.nanoTime() - t < ms * 1_000_000) Thread.sleep(20); return ok() }
    val s = Socket(host, 4456); val rd = s.getInputStream().bufferedReader(); fun ask(q: String): String { s.getOutputStream().write("$q\n".toByteArray()); return rd.readLine() }
    fun world() = JSONObject(ask("mundo"))
    fun audio(n: String) = world().getJSONObject("audios").optJSONObject(n)
    fun inside(scene: String) = world().getJSONObject("escenas").getJSONArray(scene).let { l -> (0 until l.length()).map { l.getJSONObject(it) } }.firstOrNull { it.optString("sourceName") == Directo.SCENE }?.optBoolean("sceneItemEnabled") == true
    fun scenes(vararg n: String) = n.filter { inside(it) }.joinToString()
    // SDM Escritorio, de mentira: lo que suena y sus volúmenes.
    class Prog(val id: String, val name: String, val bundle: String, var pid: Long, var vol: Double = 1.0, var muted: Boolean = false) { fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("bundle", bundle).put("pid", pid).put("vol", vol).put("muted", muted) }
    val chrome = Prog("com.google.chrome", "Google Chrome", "com.google.Chrome", 100, 0.5); val game = Prog("com.juego", "El Juego", "com.Juego", 200); val live = arrayListOf(chrome, game)
    fun tell() = PcData.take(JSONObject().put("t", "volumes").put("apps", JSONArray()).put("all", JSONArray(live.map { it.json() })))
    Directo.able = { true }; Directo.programs = { live.map { it.json() } }
    Directo.volume = { app, _, v -> val p = live.firstOrNull { it.id == app } ?: throw IllegalStateException("no está sonando"); if (v == null) p.muted = !p.muted else p.vol = v; tell(); JSONObject().put("muted", p.muted) }
    val cfg = JSONObject("""{"obs":{"host":"$host","port":4455,"password":"secreta"},"barra":true,"pages":[]}"""); val start = world().toString()
    Obs.deckCfg = cfg; tell(); Obs.startPolling(); wait(9000) { Obs.connected }; Thread.sleep(700)
    check(world().toString() == start && !Directo.on && Directo.missing() == null, "sin pedirlo, OBS no se toca")
    val local = Local(Ctx(java.io.File.createTempFile("sdm-pro", "").apply { delete(); mkdirs() }))
    fun key(app: String, name: String, where: String = "") = JSONObject().put("type", "volume").put("app", app).put("name", name).also { if (where.isNotEmpty()) it.put("donde", where) }
    fun tap(a: JSONObject): String? { val q = java.util.concurrent.ArrayBlockingQueue<String>(1); local.run(a, cfg, "down", "0:0") { q.offer(it ?: "") }; return q.poll(8, java.util.concurrent.TimeUnit.SECONDS) }
    val both = key(chrome.id, chrome.name); check(tap(both) == "" && chrome.muted, "sin estar en OBS, la tecla cambia lo que se oye en el ordenador"); tap(both)
    // Añadir
    val r = Directo.ask(cfg, JSONObject().put("action", "add").put("id", chrome.id)); val input = "🔊 Google Chrome (SDM)"; val a = audio(input)
    check(r.optBoolean("on") && a?.optJSONObject("set")?.optString("application") == "com.google.Chrome" && a.getDouble("vol") == 0.25, "se crea su fuente, con el volumen que se oye", a)
    check(audio("Pantalla")!!.getBoolean("mute") && r.getJSONArray("whole").length() == 3, "se silencian las que recogen todo el ordenador, para no oírlo dos veces", r)
    check(scenes("Otra", "Con chat", "Juego", "Pausa") == "Otra, Juego, Pausa", "en todas las escenas, menos en la que ya va dentro de otra", scenes("Otra", "Con chat", "Juego", "Pausa"))
    // Un gesto, los dos volúmenes
    var said = ""; for (i in 1..200) local.slide(cfg, both, i / 250f) { said = it }
    check(wait(2000) { Math.abs(audio(input)!!.getDouble("vol") - 0.64) < 1e-6 } && Math.abs(chrome.vol - 0.8) < 1e-6, "al deslizar cambian los dos, y quedan a la par", "${chrome.vol} ${audio(input)} $said")
    tap(both); check(chrome.muted && audio(input)!!.getBoolean("mute"), "un toque silencia los dos"); tap(both); check(!chrome.muted && !audio(input)!!.getBoolean("mute"), "y otro los vuelve a abrir")
    ask("pon X['audios']['$input']['mute']=True"); tap(both); check(chrome.muted && audio(input)!!.getBoolean("mute"), "si no estaban a la par, se ponen"); tap(both)
    val dir = key(chrome.id, chrome.name, "directo"); local.slide(cfg, dir, .3f) {}; check(wait(2000) { Math.abs(audio(input)!!.getDouble("vol") - 0.09) < 1e-4 } && Math.abs(chrome.vol - 0.8) < 1e-6, "la tecla del directo no cambia lo que se oye")
    val deck = Deck.parse(JSONObject().put("pages", JSONArray().put(JSONObject().put("keys", JSONArray().put(JSONObject().put("pos", 0).put("action", dir)).put(JSONObject().put("pos", 1).put("action", both))))).toString())
    check(local.states(deck).let { Math.abs((it["0:0"]?.vol ?: 0f) - .3f) < .01f && Math.abs((it["0:1"]?.vol ?: 0f) - .8f) < .01f }, "y cada una enseña el suyo", local.states(deck)); tap(dir); check(!chrome.muted && audio(input)!!.getBoolean("mute"), "ni lo silencia"); tap(dir)
    val mine = key(chrome.id, chrome.name, "yo"); local.slide(cfg, mine, .6f) {}; check(wait(2000) { Math.abs(chrome.vol - .6) < 1e-6 } && Math.abs(audio(input)!!.getDouble("vol") - 0.09) < 1e-4, "la de lo que oyes tú no cambia el directo"); tap(mine); check(chrome.muted && !audio(input)!!.getBoolean("mute"), "ni lo silencia"); tap(mine)
    check("no sale en el directo" in tap(key(game.id, game.name, "directo")).orEmpty(), "si no sale en el directo, lo dice")
    // Los sonidos de las teclas: los toca OBS, que si no, no saldrían.
    java.io.File(local.javaClass.getDeclaredField("ctx").apply { isAccessible = true }.let { (it.get(local) as android.content.Context).filesDir }, "sonidos").apply { mkdirs() }.let { java.io.File(it, "a.wav").writeBytes(ByteArray(100)) }
    fun from() = audio(Obs.SOUND_INPUT)?.optJSONObject("set")?.optString("input")
    val hear = tap(JSONObject().put("type", "sound").put("file", "sonidos/a.wav")); val url = from().orEmpty(); check(hear == "" && "/sonidos/a.wav?toque=" in url && Obs.wantsSound(url.substringAfter("?")), "los sonidos de las teclas salen por OBS", "$hear ${audio(Obs.SOUND_INPUT)}")
    check(!Obs.wantsSound("") && !Obs.wantsSound("toque=0") && tap(JSONObject().put("type", "sound").put("stop", true)) == "" && from() == "" && !Obs.wantsSound(url.substringAfter("?")), "y al pararlos se le quitan, para que no los repita", from()); ask("pon mundo('RemoveInput',{'inputName':'${Obs.SOUND_INPUT}'})")
    // Escenas que cambian
    ask("pon X['escenas']['Nueva']=[]"); check(wait(4000) { inside("Nueva") }, "una escena nueva también los lleva")
    ask("pon S.update(scene='Con chat')"); check(wait(4000) { scenes("Otra", "Con chat", "Juego") == "Con chat, Juego" }, "al ver sola la que iba dentro, los lleva ella", scenes("Otra", "Con chat", "Juego"))
    ask("pon S.update(scene='Otra')"); check(wait(4000) { scenes("Otra", "Con chat", "Juego") == "Otra, Juego" }, "y al volver, la otra", scenes("Otra", "Con chat", "Juego"))
    // Se cierra y se vuelve a abrir
    ask("pon X['audios']['$input'].update(filtros=[{'filterName':'F','filterKind':'k','filterSettings':{'a':1},'filterEnabled':False,'filterIndex':0}],pistas={'1':True,'2':False},retraso=40)")
    live.remove(chrome); tell(); Thread.sleep(300); chrome.pid = 101; live.add(chrome); tell(); Directo.poke()
    check(wait(5000) { audio(input)?.optJSONObject("set")?.optInt("sdm_pid") == 101 && world().getJSONObject("audios").length() == 3 }, "al reabrir el programa, su fuente se vuelve a conectar", audio(input))
    val b = audio(input)!!; check(Math.abs(b.getDouble("vol") - 0.09) < 1e-4 && !b.getBoolean("mute") && b.getJSONArray("filtros").toString().let { "\"filterEnabled\":false" in it && "\"a\":1" in it } && b.optInt("retraso") == 40 && !b.getJSONObject("pistas").getBoolean("2"), "con su volumen, sus filtros y sus pistas", b)
    val n0 = ask("cuenta"); Thread.sleep(3000); check(audio(input)?.optJSONObject("set")?.optInt("sdm_pid") == 101 && Directo.sources.size == 1, "y no se rehace más", "$n0 ${ask("cuenta")}")
    // Uno nuevo que no sale
    check(wait(4000) { Directo.missing()?.id == game.id }, "avisa del programa que suena y no sale en el directo", Directo.missing()?.id)
    Directo.ask(cfg, JSONObject().put("action", "no").put("id", game.id).put("name", game.name)); check(Directo.missing() == null, "y no insiste si se dice que no")
    Directo.ask(cfg, JSONObject().put("action", "add").put("id", game.id)); check(Directo.sources.keys == setOf(chrome.id, game.id), "se puede añadir después", Directo.sources.keys)
    Directo.ask(cfg, JSONObject().put("action", "remove").put("id", chrome.id)); check(Directo.sources.keys == setOf(game.id) && audio(input) == null && Directo.missing() == null, "y quitar uno sin tocar el otro", Directo.sources.keys)
    check(try { Directo.ask(cfg, JSONObject().put("action", "add").put("id", "otro")); false } catch (e: IllegalStateException) { "ponlo a sonar" in e.message.orEmpty() }, "de uno que no suena, dice qué hacer")
    // OBS se cierra y se vuelve a abrir; y todo como estaba
    s.getOutputStream().write("cortar\n".toByteArray()); check(wait(9000) { !Directo.on }, "con OBS cerrado, no lo da por puesto"); s.getOutputStream().write("abrir\n".toByteArray()); check(wait(15000) { Directo.on && Directo.sources.keys == setOf(game.id) }, "al volver a abrirlo, sigue puesto")
    Directo.ask(cfg, JSONObject().put("action", "off")); ask("pon X['escenas'].pop('Nueva')"); val end = world()
    check(end.getJSONObject("escenas").toString() == JSONObject(start).getJSONObject("escenas").toString() && end.getJSONObject("audios").toString() == JSONObject(start).getJSONObject("audios").toString(), "al quitarlo, OBS queda como estaba", end)
    // El reparto entre escenas, por sí solo: en cada una, una vez.
    fun plan(now: String, vararg e: Pair<String, List<String>>) = Directo.plan(e.toMap(), now).filterValues { it }.keys.sorted().joinToString("")
    check(plan("A", "A" to listOf("B", "C"), "B" to emptyList(), "C" to emptyList()) == "A" && plan("B", "A" to listOf("B", "C"), "B" to emptyList(), "C" to emptyList()) == "B" && plan("D", "A" to listOf("B"), "B" to listOf("C"), "C" to emptyList(), "D" to emptyList()) == "AD" && plan("C", "A" to listOf("B"), "B" to listOf("C"), "C" to emptyList(), "D" to emptyList()) == "CD", "con escenas dentro de escenas, siempre una vez")
    if (bad > 0) System.exit(1); System.exit(0)
}

/** El móvil, manejado línea a línea desde otra prueba (desktop/pruebas/directo_mac.py y obs_pc.py): con SDM Escritorio y OBS de verdad. [archivo]: su configuración. */
fun mando(archivo: String?) {
    setProp(HidOut, "netUp", true); val ctx = Ctx(java.io.File.createTempFile("sdm-man", "").apply { delete(); mkdirs() }); Diag.init(ctx)
    val cfg = JSONObject(archivo?.let { java.io.File(it).readText() } ?: """{"obs":{"host":"localhost","port":4455},"barra":true,"pages":[]}"""); val local = Local(ctx)
    EditorServer(ctx, object : EditorServer.Api { override fun config() = cfg.toString(); override fun saved() = 0L; override fun saveConfig(json: JSONObject): String? = null; override fun status() = JSONObject(); override fun test(a: JSONObject): String? = null; override fun obs() = JSONObject(); override fun setCounter(id: String, value: Int) {}; override fun update(json: JSONObject) {}; override fun pc(what: String) = JSONObject(); override fun wifi() = JSONObject() }).start()
    Directo.onChange = { AgentLink.setFollow(emptySet(), emptyList(), Directo.on) }; AgentLink.start(); Obs.deckCfg = cfg; val troubles = java.util.concurrent.ConcurrentLinkedQueue<String>(); Obs.onTrouble = { troubles.add(it) }; Rutinas.onDone = { troubles.add(it) }; Obs.startPolling()
    while (true) {
        val m = JSONObject(readLine() ?: System.exit(0).toString()); val a = m.optJSONObject("a") ?: JSONObject()
        val out = try {
            when (m.optString("t")) {
                "dir" -> JSONObject().put("dir", ctx.filesDir.path)
                "teclas" -> JSONObject(Obs.states.mapValues { (_, s) -> JSONObject().put("on", s.on).put("off", s.off).put("label", s.label ?: "").put("vol", s.vol.toDouble()) }.toMap()).also { o -> Obs.timers.forEach { (k, v) -> o.optJSONObject(k)?.put("label", v.label(android.os.SystemClock.elapsedRealtime())) } }
                "barra" -> Obs.bar?.let { JSONObject().put("live", it.live != null).put("rec", it.rec != null).put("fps", it.fps).put("cpu", it.cpu).put("dropped", it.dropped).put("kbps", it.kbps) } ?: JSONObject()
                "listas" -> Obs.lists(cfg)
                "líos" -> JSONObject().put("líos", JSONArray(generateSequence { troubles.poll() }.toList()))
                "ask" -> Directo.ask(cfg, a)
                "slide" -> { var bad: String? = null; for (i in 1..40) { local.slide(cfg, a, (m.getDouble("p") * i / 40).toFloat()) { bad = it }; Thread.sleep(8) }; Thread.sleep(400); JSONObject().put("error", bad ?: JSONObject.NULL) }
                "tap" -> { val q = java.util.concurrent.ArrayBlockingQueue<String>(1); local.run(a, cfg, "down", "0:0") { q.offer(it ?: "") }; if (m.optBoolean("sin")) JSONObject() else JSONObject().put("error", q.poll(m.optLong("espera", 8), java.util.concurrent.TimeUnit.SECONDS) ?: "no acaba") }
                "guardar" -> JSONObject().put("vols", Ambientes.now(a.optJSONArray("vols")))
                else -> JSONObject().put("pc", AgentLink.connected).put("obs", Obs.connected).put("problem", Obs.problem).put("on", Directo.on).put("sources", JSONArray(Directo.sources.values.map { "${it.id} ${it.pid}" })).put("apps", JSONArray(PcData.apps().map { "${it.id} ${it.bundle} ${it.pid} ${it.here}" })).put("missing", Directo.missing()?.id ?: "")
            }
        } catch (e: Exception) { JSONObject().put("error", e.message ?: "$e") }
        println("R $out")
    }
}
