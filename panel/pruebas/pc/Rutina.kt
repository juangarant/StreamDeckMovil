package org.sdm.panel

import org.json.JSONArray
import org.json.JSONObject
import java.net.Socket

/** Los ambientes de sonido (Ambientes.kt) y las rutinas del directo (Rutinas.kt), con el OBS simulado de obs_falso.py y un ordenador de mentira. */
fun rutinas(host: String) {
    setProp(HidOut, "netUp", true)
    fun wait(ms: Long, ok: () -> Boolean): Boolean { val t = System.nanoTime(); while (!ok() && System.nanoTime() - t < ms * 1_000_000) Thread.sleep(20); return ok() }
    val s = Socket(host, 4456); val rd = s.getInputStream().bufferedReader(); fun ask(q: String): String = synchronized(s) { s.getOutputStream().write("$q\n".toByteArray()); rd.readLine() }
    fun say(n: String) = ask("dime $n")
    fun audio(n: String) = JSONObject(ask("mundo")).getJSONObject("audios").optJSONObject(n)
    /** Lo que se le ha mandado hacer a OBS desde la última vez, en orden y sin los datos que no importan. */
    fun diary() = JSONArray(ask("diario")).let { l -> (0 until l.length()).map { l.getJSONArray(it) } }
    fun did() = diary().joinToString(" · ") { e -> (1 until e.length()).joinToString(" ") { e.get(it).toString() } }

    // ---- El ordenador: sus programas y sus volúmenes
    class Prog(val id: String, val name: String, var vol: Double = 1.0, var muted: Boolean = false, var idle: Boolean = false) { var open = true
        fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("vol", vol).put("muted", muted).put("open", true).also { if (idle) it.put("idle", true) else it.put("bundle", id).put("pid", 7) } }
    val music = Prog("com.spotify.client", "Spotify", 0.8); val game = Prog("com.juego", "El Juego", 0.6); val talk = Prog("com.discord", "Discord", 1.0, idle = true); val all = listOf(music, game, talk)
    val sent = java.util.concurrent.CopyOnWriteArrayList<Pair<Long, String>>(); var broken: String? = null; var follow = emptyList<Pair<String, String>>()
    fun tell() { fun rows(l: List<Prog>) = JSONArray(l.map { it.json() })
        PcData.take(JSONObject().put("t", "volumes").put("apps", JSONArray(follow.mapNotNull { (app, name) -> all.firstOrNull { it.open && (it.id == app || it.name == name) }?.json()?.put("id", app)?.put("name", name) })).put("all", rows(all.filter { it.open }))) }
    Ambientes.look = { JSONArray(all.filter { it.open }.map { it.json() }) }
    Ambientes.put = { l -> broken?.let { throw IllegalStateException(it) }
        sent.add(System.nanoTime() / 1_000_000 to l.joinToString(" ") { "${it.optString("name")}=${it.optDouble("vol")}${if (it.optBoolean("muted")) "x" else ""}" })
        for (v in l) all.firstOrNull { it.open && it.id == v.optString("app") }?.let { it.vol = v.optDouble("vol"); it.muted = v.optBoolean("muted") }; tell() }
    Directo.able = { true }; Directo.programs = { all.filter { it.open }.map { it.json() } }

    val local = Local(Ctx(java.io.File.createTempFile("sdm-rut", "").apply { delete(); mkdirs() })); val done = java.util.concurrent.ConcurrentLinkedQueue<String>(); Rutinas.onDone = { done.add(it) }; Obs.onTrouble = { done.add(it) }
    val cfg = JSONObject("""{"obs":{"host":"$host","port":4455,"password":"secreta"},"barra":true,"pages":[{"keys":[{"pos":0,"action":{"type":"ambiente"}},{"pos":1,"action":{"type":"ambiente"}},
        {"pos":2,"action":{"type":"rutina","op":"empezar","scene":"Pronto","mic":"off"}},{"pos":3,"action":{"type":"rutina","op":"vuelvo","scene":"Pausa"}},{"pos":4,"action":{"type":"rutina","op":"terminar","scene":"Fin","mic":"off","wait":5,"apps":[{"app":"com.spotify.client","name":"Spotify"}]}},
        {"pos":5,"action":{"type":"obs","request":"Panic","data":{"sceneName":"Susto"}}}]}]}""")
    val keys = cfg.getJSONArray("pages").getJSONObject(0).getJSONArray("keys"); fun act(i: Int) = keys.getJSONObject(i).getJSONObject("action")
    fun later(a: JSONObject, key: String): java.util.concurrent.BlockingQueue<String> { val q = java.util.concurrent.ArrayBlockingQueue<String>(1); local.run(a, cfg, "down", key) { q.offer(it ?: "") }; return q }
    fun java.util.concurrent.BlockingQueue<String>.get(s: Long = 12) = poll(s, java.util.concurrent.TimeUnit.SECONDS)
    fun run(a: JSONObject, key: String) = later(a, key).get()
    fun tap(i: Int) = run(act(i), "0:$i")
    fun with(i: Int, vararg p: Pair<String, Any>) = JSONObject(act(i).toString()).also { a -> p.forEach { (k, v) -> a.put(k, v) } }
    fun lit(i: Int) = local.states(Deck.parse(cfg.toString()))["0:$i"]
    Obs.deckCfg = cfg; tell(); Obs.startPolling(); wait(15_000) { Obs.connected && Obs.bar != null }; Thread.sleep(700); ask("diario")

    // ---- Ambientes
    fun one() = JSONArray().put(JSONObject().put("app", "x").put("name", "X").put("vol", 0.5))
    val empty = tap(0); check("mantén la tecla" in empty.orEmpty() && sent.isEmpty(), "sin nada guardado, dice cómo se guarda", empty)
    val v0 = Ambientes.now(null); act(0).put("vols", v0); check(v0.length() == 3 && v0.getJSONObject(0).toString().let { "0.8" in it && "directo" !in it && "muted" !in it }, "guarda cómo están todos, también los que aún no suenan", v0)
    music.vol = 0.2; game.vol = 1.0; game.muted = true; act(1).put("vols", Ambientes.now(null)); follow = PcData.programs(cfg); tell()
    check(follow.size == 3 && lit(1)?.on == true && lit(0) == null, "se le pide al ordenador cómo están los suyos, y se ilumina el que está puesto", follow)
    val e0 = tap(0); check(e0 == "" && sent.map { it.second } == listOf("Spotify=0.8 El Juego=0.6 Discord=1.0") && !game.muted, "un toque los deja como se guardaron, todos en un solo mensaje", sent.map { it.second }); check(lit(0)?.on == true && lit(1) == null, "y se ilumina esa tecla")
    music.vol = 0.75; tell(); check(lit(0) == null, "si después se cambia uno, ya no está puesto"); music.vol = 0.8; game.open = false; tell(); check(lit(0)?.on == true, "uno cerrado no cuenta")
    music.vol = 0.5; val v1 = Ambientes.now(JSONArray(v0.toString()).also { it.getJSONObject(2).put("no", true) }); game.open = true
    check(v1.getJSONObject(0).getDouble("vol") == 0.5 && v1.getJSONObject(1).getDouble("vol") == 0.6 && v1.getJSONObject(2).optBoolean("no") && v1.length() == 3, "al guardar otra vez, los cerrados siguen como estaban y los que no se tocan, igual", v1)
    sent.clear(); run(with(0, "vols" to v1), "0:0"); check(sent.single().second == "Spotify=0.5 El Juego=0.6", "los que no se tocan no se mandan", sent.map { it.second })
    keys.getJSONObject(1).getJSONObject("action").put("vols", JSONArray(act(0).getJSONArray("vols").toString()).also { it.remove(2) }); music.vol = 0.8; tell(); Ambientes.last = "0:1"; val l1 = lit(0)?.on to lit(1)?.on; Ambientes.last = ""; val l2 = lit(0)?.on to lit(1)?.on
    check(l1 == null to true && l2 == true to null, "si valen dos, el último que se ha tocado; si no se sabe, el más completo", "$l1 $l2")
    fun lamp(vararg p: String) = Ambientes.lit(p.withIndex().associate { (i, n) -> "$i" to JSONObject().put("para", n).put("vols", act(0).getJSONArray("vols")) }).sorted()
    val l3 = lamp("Jugar", "Charlar", "Jugar"); Ambientes.last = "1"; val l4 = lamp("Jugar", "Charlar", "Jugar"); Ambientes.last = ""; check(l3 == listOf("0", "2") && l4 == listOf("1"), "recién hechos, con los mismos volúmenes, solo se ilumina uno; el que está en dos páginas, en las dos", "$l3 $l4")
    broken = "«Spotify»: no se puede"; val e1 = tap(0); broken = null; check(e1 == "«Spotify»: no se puede", "si uno falla, lo dice", e1); check(Local.logic(act(0)) == 2, "mantenerla es guardar")
    // Guardarlos desde el panel: cambia la configuración, con otro número, para que se entere el editor que haya abierto.
    var kept = JSONObject(cfg.toString()).put("saved", 5L); val editor = EditorServer(Ctx(java.io.File.createTempFile("sdm-ed", "").apply { delete(); mkdirs() }), object : EditorServer.Api { override fun config() = kept.toString(); override fun saved() = kept.optLong("saved"); override fun saveConfig(json: JSONObject): String? { kept = json; return null }
        override fun status() = JSONObject(); override fun test(a: JSONObject): String? = null; override fun obs() = JSONObject(); override fun setCounter(id: String, value: Int) {}; override fun update(json: JSONObject) {}; override fun pc(what: String) = JSONObject(); override fun wifi() = JSONObject() })
    fun JSONObject.first() = getJSONArray("pages").getJSONObject(0).getJSONArray("keys").getJSONObject(0).getJSONObject("action")
    val s1 = editor.change { it.first().put("vols", one()); true }; val n1 = kept.optLong("saved")
    check(s1 == null && n1 > 5 && kept.first().getJSONArray("vols").length() == 1, "guardar desde el panel cambia la tecla", s1); val s2 = editor.change { false }; check(s2 != null && kept.optLong("saved") == n1, "y si la ha cambiado antes el editor, no se pisa", s2)
    // En el Mac, con el programa por su cuenta en el directo: los dos volúmenes.
    Directo.ask(cfg, JSONObject().put("action", "add").put("id", music.id)); val input = "🔊 Spotify (SDM)"; Directo.slide(cfg, JSONObject().put("app", music.id).put("name", music.name).put("donde", "directo"), 0.5)
    val v2 = Ambientes.now(null); check(v2.getJSONObject(0).optJSONObject("directo")?.optDouble("vol") == 0.5, "guarda también cómo está en el directo", v2)
    tap(0); check(Math.abs(audio(input)!!.getDouble("vol") - 0.64) < 1e-6, "un ambiente de antes pone el directo igual que el ordenador", audio(input)); run(with(0, "vols" to v2), "0:0"); check(Math.abs(audio(input)!!.getDouble("vol") - 0.25) < 1e-6 && music.vol == 0.8, "y uno de ahora, cada uno como estaba", audio(input)); run(act(0), "0:0"); ask("diario")

    // ---- Empezar
    ask("pon S.update(transicion=.8,scene='Otra')"); val t0 = System.nanoTime(); val e2 = tap(2); val d2 = did()
    check(e2 == "" && d2.startsWith("SetInputMute Mic true · SetInputMute Mic 2 true · SetCurrentProgramScene Pronto · StartStream true") && say("live") == "\"si\"", "empezar: primero el micro, después la escena y, al acabar la transición, emite", "$e2 $d2 ${(System.nanoTime() - t0) / 1_000_000} ms")
    check(wait(3000) { lit(2)?.label?.startsWith("En directo") == true }, "y su tecla dice que se está en directo", lit(2)); check(Rutinas.quiet { "Pronto" } && !Rutinas.quiet { "Juego" } && !Rutinas.quiet { "Pronto" }, "en la escena de inicio no avisa del micro cerrado; al salir de ella, sí")
    ask("directo no"); ask("pon S.update(scene='Otra',mute=False)"); val q0 = later(with(2, "mic" to "on"), "0:2"); wait(2500) { say("scene") == "\"Pronto\"" }; tap(5); val e0b = q0.get(); val s0 = say("mute") + say("live")
    check("no se ha empezado" in e0b.orEmpty() && "emergencia" in e0b.orEmpty() && s0 == "truefalse", "si se toca la emergencia mientras prepara, ni abre el micro ni emite", "$e0b $s0"); tap(5); ask("directo si"); ask("pon S.update(scene='Pronto')"); ask("diario")
    val e3 = tap(2); check("ya estás en directo" in e3.orEmpty() && did() == "", "si ya se está en directo, no toca nada", e3); ask("directo no")
    val e4 = run(with(2, "scene" to "Borrada"), "0:2"); check("no se ha empezado" in e4.orEmpty() && "«Borrada»" in e4.orEmpty() && say("live") == "false", "si la escena ya no está, no emite", e4); ask("diario")
    broken = "SDM Escritorio no responde"; val e5 = run(with(2, "mic" to "on", "vols" to v0, "scene" to ""), "0:2"); broken = null; val d5 = did()
    check("el directo empieza, pero los volúmenes" in e5.orEmpty() && d5 == "SetInputMute Mic false · StartStream true", "que fallen los volúmenes no lo impide, y puede empezar con el micro abierto", "$e5 / $d5"); ask("pon S.update(scene='Juego')")

    // Empezado sin ninguna tecla a la vista que lo enseñe, por ejemplo desde una de varias acciones.
    val shown = Obs.deckCfg; ask("directo no"); done.clear(); Obs.deckCfg = JSONObject(cfg.toString()).also { it.getJSONArray("pages").getJSONObject(0).put("keys", JSONArray().put(keys.getJSONObject(5))) }
    val plain = JSONObject("""{"type":"multi","actions":[{"type":"obs","request":"StartStream"}]}"""); run(plain, "9:9"); Thread.sleep(1500); Obs.request(cfg, "StopStream"); Thread.sleep(700); check(done.isEmpty(), "al terminar un directo que ha ido bien, no dice que no ha empezado", done)
    ask("pon S.update(niega=True)"); run(plain, "9:9"); check(wait(3000) { done.isNotEmpty() } && "no ha empezado" in done.peek().orEmpty(), "si no arranca, sí lo dice", done.poll()); ask("pon S.update(niega=False)"); Obs.deckCfg = shown; ask("directo si"); ask("diario")

    // ---- Ahora vuelvo
    val e6 = tap(3); check(e6 == "" && did() == "SetInputMute Mic true · SetCurrentProgramScene Pausa" && lit(3)?.let { it.on && it.label == "Tocar para volver" && it.icon == "0:00" } == true, "ahora vuelvo: cierra el micro y cambia de escena", "$e6 ${lit(3)}")
    tap(3); check(did() == "SetInputMute Mic false · SetCurrentProgramScene Juego" && lit(3) == null, "otro toque: el micro y la escena, como estaban"); tap(3); ask("pon S.update(scene='Charla')"); ask("diario"); tap(3); check(did() == "SetInputMute Mic false", "si se ha cambiado de escena a mano, se queda esa")
    tap(5); val e7 = tap(3); val e8 = tap(2); tap(5); check("emergencia" in e7.orEmpty() && "emergencia" in e8.orEmpty(), "con la emergencia puesta, lo dice", "$e7 / $e8"); ask("pon S.update(scene='Juego')"); ask("diario")

    // ---- Terminar
    val q = later(act(4), "0:4"); check(wait(2500) { lit(4)?.label == "Tocar para seguir" } && Rutinas.cancellable && lit(4)?.icon in setOf("0:05", "0:04"), "terminar: la tecla dice cuánto falta", lit(4)); check(say("scene") == "\"Fin\"" && say("mute") == "true" && say("live") == "\"si\"", "con la escena final y el micro cerrado, aún se emite")
    val e9 = tap(4); val r9 = q.get(); check(e9 == "" && r9 == "" && done.poll() == "Sigues en directo" && say("scene") == "\"Juego\"" && say("mute") == "false" && say("live") == "\"si\"" && lit(4) == null, "otro toque: sigue el directo, todo como estaba", "$e9 $r9 ${say("scene")}"); ask("diario"); sent.clear()
    val q4 = later(act(4), "0:4"); wait(2500) { Rutinas.cancellable }; tap(5); tap(4); q4.get(); done.clear(); val s4 = say("scene") + say("mute"); tap(5); val s5 = say("scene") + say("mute")
    check(s4 == "\"Susto\"true" && s5 == "\"Juego\"false", "si se toca la emergencia mientras espera, dejarlo no abre el micro: se abre al quitarla, y vuelve la escena del principio", "$s4 $s5"); ask("diario"); sent.clear()
    val t1 = System.nanoTime(); val e10 = run(with(4, "wait" to 0), "0:4"); val ms = (System.nanoTime() - t1) / 1_000_000; val steps = sent.map { it.second.removePrefix("Spotify=").toDouble() }; val off = diary(); val cut = off.indexOfFirst { it.getString(1) == "StopStream" }
    check(e10 == "" && steps.size > 8 && steps.dropLast(1).zipWithNext().all { (a, b) -> b <= a } && steps[steps.size - 2] < 0.12 && steps.last() == 0.8 && ms in 2800..5000, "la música baja poco a poco y, ya cortado, vuelve a su volumen", "$e10 $ms ms $steps")
    val obs = off.filter { it.getString(1) == "SetInputVolume" }.map { it.getDouble(3) }; check(say("live") == "false" && cut > 0 && off.take(cut).any { it.optString(3) == "true" && it.optString(2) == "Mic" } && off.drop(cut).any { it.optString(3) == "false" && it.optString(2) == "Mic" } && obs.size > 8 && obs[obs.size - 2] < 0.02 && Math.abs(obs.last() - 0.64) < 1e-6, "también en el directo, y el micro no se abre hasta que se ha cortado", "$obs")
    check(say("scene") == "\"Fin\"", "la escena final se queda"); val e11 = tap(4); check("no estás en directo" in e11.orEmpty(), "sin directo, lo dice", e11); ask("diario")
    // Lo cortan en OBS mientras espera; y con «Ahora vuelvo» puesto, se quita.
    ask("directo si"); ask("pon S.update(scene='Juego')"); tap(3); val q2 = later(with(4, "wait" to 60), "0:4"); wait(2500) { Rutinas.cancellable }; ask("directo no"); val e12 = q2.get(); check(e12 == "" && say("mute") == "false" && Obs.away == null && "StopStream" !in did(), "si se corta en OBS mientras espera, acaba igual, y «Ahora vuelvo» se quita", e12)
    ask("directo si"); ask("pon S.update(scene='Juego',tarda=True)"); val q3 = later(with(4, "wait" to 0, "apps" to JSONArray(), "scene" to "Borrada"), "0:4"); check(wait(3000) { done.isNotEmpty() } && "«Borrada»" in done.peek().orEmpty(), "si falta la escena final, lo dice ya", done.poll())
    check(wait(17_500) { done.isNotEmpty() } && "todavía no ha cortado" in done.peek().orEmpty() && say("mute") == "true" && lit(4)?.label == "Cortando…", "si OBS tarda en cortar, lo dice y no abre el micro", done.poll())
    ask("directo no"); val e13 = q3.get(); check(e13 == "" && say("mute") == "false" && lit(4) == null, "y cuando corta, lo abre; que falte la escena final no impide cortar", e13)
    if (bad > 0) System.exit(1); System.exit(0)
}
