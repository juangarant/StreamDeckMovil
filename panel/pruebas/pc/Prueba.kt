package org.sdm.panel

// El código del móvil, ejecutado en un ordenador: direcciones de red (DHCP), teclado, OBS, editor y la
// conexión con SDM Escritorio. Lo lanza pruebas.sh. Solo se sustituye lo que depende del propio Android.
import org.json.*
import java.io.File
import java.net.*
class Ctx(val d: File) : android.content.ContextWrapper(null) {
    val a = android.content.res.AssetManager::class.java.getConstructor().newInstance()
    override fun getFilesDir() = d
    override fun getAssets(): android.content.res.AssetManager = a
}
fun setProp(o: Any, n: String, v: Any?) { val f = o.javaClass.getDeclaredField(n); f.isAccessible = true; f.set(o, v) }
fun main(args: Array<String>) {
    when (args[0]) { "dhcp" -> dhcp(); "editor" -> editor(args[1].toInt()); "obs" -> obs(); "teclas" -> teclas(); "junto" -> junto() }
    System.exit(0)
}
var bad = 0
fun check(ok: Boolean, w: String, x: Any? = "") { println((if (ok) "  ✓ " else "  ✗ ") + w + "  [$x]"); if (!ok) bad++ }

// ---- DHCP: lo que contesta a cada sistema
fun dhcp() {
    val sent = ArrayList<ByteArray>()
    val s = object : DatagramSocket(null as SocketAddress?) { override fun send(p: DatagramPacket) { sent.add(p.data.copyOf(p.length)) } }
    val tmp = File.createTempFile("sdm-so", ""); setProp(RootDhcp, "osFile", tmp.path)
    val h = RootDhcp::class.java.getDeclaredMethod("handle", DatagramSocket::class.java, ByteArray::class.java, String::class.java).apply { isAccessible = true }
    fun req(vararg o: Pair<Int, ByteArray>, ci: ByteArray = ByteArray(4), mac: Int = 2): ByteArray { val b = java.io.ByteArrayOutputStream(); val head = ByteArray(240); head[0] = 1; head[1] = 1; head[2] = 6; head[4] = 9; ci.copyInto(head, 12)
        byteArrayOf(2, 0x5d, 0x4d, 0, 0, mac.toByte()).copyInto(head, 28); byteArrayOf(99, 130.toByte(), 83, 99).copyInto(head, 236); b.write(head); for ((k, v) in o) { b.write(k); b.write(v.size); b.write(v) }; b.write(255); return b.toByteArray() }
    fun ip(a: Int, b: Int, c: Int, d: Int) = byteArrayOf(a.toByte(), b.toByte(), c.toByte(), d.toByte())
    fun go(m: ByteArray): String { sent.clear(); try { h.invoke(RootDhcp, s, m, "x0") } catch (e: Exception) { return "excepción ${e.cause}" }; val r = sent.firstOrNull() ?: return "nada"
        return "tipo ${r[242]} para ${(16..19).joinToString(".") { (r[it].toInt() and 255).toString() }}" }
    val mac = byteArrayOf(1, 121, 3, 6, 15, 108, 114, 119, 162.toByte(), 252.toByte(), 95, 44, 46); val win = byteArrayOf(1, 3, 6, 15, 31, 33, 43, 44, 46, 47, 119, 121, 249.toByte(), 252.toByte()); val lin = byteArrayOf(1, 2, 6, 12, 15, 26, 28, 121, 3, 33, 40, 41, 42, 119, 249.toByte(), 252.toByte(), 17)
    val t = { n: Int -> 53 to byteArrayOf(n.toByte()) }
    check(go(req(t(1), 55 to mac)) == "tipo 2 para 192.168.77.2" && tmp.readText() == "mac", "Mac pide: oferta", tmp.readText())
    check(go(req(t(3), 55 to mac, 50 to ip(192, 168, 77, 2), 54 to ip(192, 168, 77, 1))) == "tipo 5 para 192.168.77.2", "Mac acepta: confirmada")
    check(go(req(t(3), 55 to mac, 50 to ip(10, 0, 0, 7))) == "tipo 6 para 0.0.0.0", "tenía otra dirección: no", go(req(t(3), 50 to ip(10, 0, 0, 7))))
    check(go(req(t(3), 55 to mac, ci = ip(192, 168, 77, 2))) == "tipo 5 para 192.168.77.2", "renueva: confirmada")
    check(go(req(t(3), 54 to ip(10, 0, 0, 1))) == "nada", "eligió a otro servidor: callado")
    check(go(req(t(1), 55 to win, 60 to "MSFT 5.0".toByteArray())).startsWith("tipo 2") && tmp.readText() == "windows", "Windows", tmp.readText())
    check(go(req(t(8), ci = ip(192, 168, 77, 2))).startsWith("tipo 5"), "Windows pregunta datos (INFORM)")
    check(go(req(t(1), 55 to lin)).startsWith("tipo 2") && tmp.readText() == "linux", "Linux", tmp.readText())
    check(go(req(t(1), mac = 9)) == "nada", "otro aparato: callado")
    val r = java.util.Random(1); var ex = 0; repeat(200_000) { val m = req(t(1), 55 to mac); val n = ByteArray(r.nextInt(60)).also { r.nextBytes(it) }; val z = m.copyOf(240) + n; try { h.invoke(RootDhcp, s, z, "x0") } catch (_: Exception) { ex++ } }
    check(ex == 0, "200.000 paquetes con basura", "$ex fallos"); if (bad > 0) System.exit(1)
}
fun editor(port: Int) {
    val d = File(System.getProperty("java.io.tmpdir"), "sdm-ed").apply { mkdirs() }
    var cfg = """{"version":1,"saved":1,"cols":5,"rows":3,"iconos_lucide":1,"pages":[{"name":"Inicio","keys":[]},{"name":"Dos","keys":[]}]}"""
    var n = 0
    EditorServer(Ctx(d), object : EditorServer.Api {
        override fun config() = cfg; override fun saveConfig(json: JSONObject): String? { cfg = json.toString(); return null }
        override fun status() = JSONObject("""{"connected":true,"phone":true,"hid":true,"net":true,"obs":true,"system":"Darwin","detected":"mac","app_version":170,"update":{"latest":170,"state":""},"agent":{"connected":true,"os":"mac","version":"0.1.0","build":14}}""")
        override fun test(a: JSONObject): String? { println("PRUEBA $a"); return null }
        override fun obs() = JSONObject("""{"scenes":["A"],"inputs":["Mic"],"filters":{}}"""); override fun setCounter(id: String, value: Int) {}
        override fun update(json: JSONObject) {}; override fun wifi() = JSONObject("""{"networks":[],"saved":["x"]}""")
        override fun soundsChanged() { println("SONIDOS ${++n}") }
        // Como contesta SDM Escritorio en un Mac: sus aplicaciones y cuál es cada una de las teclas (null: no está).
        override fun pc(what: String): JSONObject {
            val here = listOf("Calculadora", "Firefox", "Safari").map { JSONObject().put("id", "/Applications/$it.app").put("name", it) }; val same = JSONObject()
            val keys = Local(Ctx(d)).appKeys(JSONObject(cfg)); for (i in 0 until keys.length()) { val id = keys.getJSONObject(i).getString("app"); same.put(id, here.firstOrNull { it.getString("id") == id || it.getString("name") in keys.getJSONObject(i).getString("name") } ?: JSONObject.NULL) }
            return JSONObject().put("apps", org.json.JSONArray(here)).put("same", same)
        }
    }).start(); println("listo"); Thread.sleep(600_000)
}
fun teclas() {
    val out = java.io.PipedOutputStream(); val inp = java.io.PipedInputStream(out, 1 shl 20)
    setProp(HidOut, "fast", out); setProp(HidOut, "ready", true)
    fun send(os: String, t: String): Pair<List<String>, String?> { HidOut.os = os; val e = try { HidOut.text(t); null } catch (e: Exception) { e.message }; Thread.sleep(30); val b = ByteArray(inp.available()); inp.read(b); return String(b).trim().lines() to e }
    println(send("mac", "~").first); println(send("windows", "~").first); println(send("linux", "~").first)
    val (l, e) = send("mac", "Hola 😀 y — fin"); check(e != null && "😀" in e && "—" in e && l.size == 2 * "Hola  y  fin".length, "avisa de lo que no se puede escribir", e)
    val t0 = System.nanoTime(); repeat(1000) { HidOut.hotkey("cmd+c"); while (inp.available() > 0) inp.read(ByteArray(4096)) }; println("  · atajo: ${(System.nanoTime() - t0) / 1000 / 1000} µs")
}
fun obs() {
    setProp(HidOut, "netUp", true)
    val cfg = JSONObject("""{"obs":{"host":"127.0.0.3","port":4455,"password":"secreta"},"barra":true,"pages":[{"keys":[{"pos":0,"action":{"type":"obs","request":"ToggleInputMute","data":{"inputName":"Mic"}}},{"pos":1,"action":{"type":"obs","request":"ToggleRecord"}},{"pos":2,"action":{"type":"obs","request":"SetCurrentProgramScene","data":{"sceneName":"Juego"}}}]}]}""")
    Obs.deckCfg = cfg; val ch = java.util.concurrent.LinkedBlockingQueue<Long>(); Obs.onStates = { ch.add(System.nanoTime()) }
    Obs.startPolling(); Thread.sleep(9000)
    check(Obs.connected, "conecta con contraseña", Obs.problem); check(Obs.bar != null, "barra de estado", Obs.bar?.fps); println("  estados: ${Obs.states}")
    ch.clear(); val lat = ArrayList<Long>()
    repeat(10) { val t = System.nanoTime(); Obs.request(cfg, "ToggleInputMute", JSONObject().put("inputName", "Mic"), true); Obs.poke(); val at = ch.poll(3, java.util.concurrent.TimeUnit.SECONDS); if (at != null) lat.add((at - t) / 1_000_000); Thread.sleep(250); ch.clear() }
    lat.sort(); check(lat.size == 10 && lat[5] < 60, "de pulsar a ver el micro silenciado (ms)", lat)
    // Cambio hecho en el propio OBS (no desde el móvil)
    val s = Socket("127.0.0.3", 4456); val t = System.nanoTime(); s.getOutputStream().write("escena\n".toByteArray()); val at = ch.poll(5, java.util.concurrent.TimeUnit.SECONDS)
    check(at != null && (at - t) / 1_000_000 < 150, "cambio hecho en OBS (ms)", at?.let { (it - t) / 1_000_000 }); println("  estados: ${Obs.states}")
    s.getOutputStream().write("cuenta\n".toByteArray()); Thread.sleep(300); val a = s.getInputStream().bufferedReader(); val c0 = a.readLine().toInt(); Thread.sleep(10_000); s.getOutputStream().write("cuenta\n".toByteArray()); println("  · preguntas a OBS por segundo en reposo: ${(a.readLine().toInt() - c0) / 10.0}")
    s.getOutputStream().write("cortar\n".toByteArray()); Thread.sleep(2500); val t2 = System.nanoTime(); val e = try { Obs.request(cfg, "ToggleRecord", null, true); "contesta" } catch (e: Exception) { e.message }; check(e != "contesta", "con OBS cerrado falla pronto (ms)", "${(System.nanoTime() - t2) / 1_000_000} · $e")
    check(Obs.states.isEmpty() && Obs.bar == null, "y no enseña datos viejos", Obs.states)
    s.getOutputStream().write("abrir\n".toByteArray()); Thread.sleep(7000); check(Obs.connected && Obs.bar != null, "al volver a abrir OBS, conecta solo"); if (bad > 0) System.exit(1)
}
// ---- Todo junto: el código del móvil en 192.168.77.1 y la app de verdad al otro lado
fun junto() {
    setProp(HidOut, "netUp", true); Diag.init(Ctx(File("junto").apply { mkdirs() }))
    val snd = File("junto/sonidos").apply { mkdirs() }; File(snd, "a.wav").writeBytes(ByteArray(5000)); 
    val cfg = JSONObject("""{"obs":{"host":"localhost","port":4455,"password":"secreta"},"barra":true,"pages":[{"keys":[{"pos":0,"action":{"type":"obs","request":"ToggleInputMute","data":{"inputName":"Mic"}}},{"pos":2,"action":{"type":"sound","file":"sonidos/a.wav"}}]}]}""")
    val local = Local(Ctx(File("junto"))); AgentLink.sounds = { local.soundFiles(cfg) }
    EditorServer(Ctx(File("junto")), object : EditorServer.Api { override fun config() = cfg.toString(); override fun saveConfig(json: JSONObject): String? = null; override fun status() = JSONObject(); override fun test(a: JSONObject): String? = null; override fun obs() = JSONObject(); override fun setCounter(id: String, value: Int) {}; override fun update(json: JSONObject) {}; override fun pc(what: String) = AgentLink.request(JSONObject().put("t", what), 5000) ?: JSONObject(); override fun wifi() = JSONObject() }).start()
    AgentLink.start(); val t0 = System.nanoTime(); while (!AgentLink.connected && System.nanoTime() - t0 < 15e9) Thread.sleep(20)
    check(AgentLink.connected, "la app conecta con el móvil", "${AgentLink.os} ${(System.nanoTime() - t0) / 1_000_000} ms"); check(HostDetect.host == "linux", "y dice qué ordenador es", HostDetect.host)
    Obs.deckCfg = cfg; Obs.startPolling(); Thread.sleep(5000)
    check(Obs.connected && Obs.bar != null, "OBS a través de la app (el móvil no llega directamente)", Obs.problem)
    val ch = java.util.concurrent.LinkedBlockingQueue<Long>(); Obs.onStates = { ch.add(System.nanoTime()) }; val lat = ArrayList<Long>(); Thread.sleep(500); ch.clear()
    repeat(10) { val t = System.nanoTime(); Obs.request(cfg, "ToggleInputMute", JSONObject().put("inputName", "Mic"), true); Obs.poke(); ch.poll(3, java.util.concurrent.TimeUnit.SECONDS)?.let { lat.add((it - t) / 1_000_000) }; Thread.sleep(250); ch.clear() }
    lat.sort(); check(lat.size == 10 && lat[5] < 60, "de pulsar a verlo (ms)", lat)
    check((AgentLink.request(JSONObject().put("t", "apps"))?.optJSONArray("apps")?.length() ?: 0) > 0, "lista de aplicaciones")
    // Teclas creadas en otro ordenador. «SDM Prueba» está instalada en este Linux (la pone pruebas.sh) y al abrirse crea un archivo.
    val seen = File("junto/abierta"); fun press(a: String): Boolean { seen.delete(); local.run(JSONObject(a), cfg, "down", "0:7"); repeat(60) { if (seen.exists()) return true; Thread.sleep(50) }; return false }
    check(press("""{"type":"app","app":"/Applications/SDM Prueba.app","name":"SDM Prueba"}"""), "una tecla creada en un Mac abre aquí la misma aplicación")
    check(press("""{"type":"app","app":"Fabricante.SDMPrueba_abc123!App","name":"SDM Prueba 2.1"}"""), "y una creada en Windows")
    check(!press("""{"type":"app","app":"/Applications/Otra.app","name":"Otra Cosa"}""") && "«Otra Cosa» no está instalada" in File("junto/sdm.log").readText(), "si no está, lo dice y no abre nada")
    check(press("""{"type":"app","app":"/Applications/Otra.app","name":"Otra Cosa","en":{"linux":{"app":"/Applications/SDM Prueba.app","name":"SDM Prueba"},"mac":{"app":"x","name":"x"}}}"""), "la elegida a mano para este sistema manda")
    val keys = Local(Ctx(File("junto"))).appKeys(JSONObject("""{"pages":[{"keys":[{"action":{"type":"multi","actions":[{"type":"app","app":"/a/Firefox.app","name":"Firefox"}]}},{"action":{"type":"media","key":"next","doble":{"type":"app","app":"/a/No.app","name":"No"}}}]}]}"""))
    val same = AgentLink.request(JSONObject().put("t", "apps").put("keys", keys.put(JSONObject().put("app", "/Applications/SDM Prueba.app").put("name", "SDM Prueba"))))?.optJSONObject("same")
    check(keys.length() == 3 && same?.isNull("/a/No.app") == true && same.optJSONObject("/Applications/SDM Prueba.app")?.optString("name") == "SDM Prueba", "y dice al editor cuál es cada una", same)
    // Un programa que tarda no retrasa a las demás teclas
    val out = java.io.PipedOutputStream(); val inp = java.io.PipedInputStream(out, 1 shl 16); setProp(HidOut, "fast", out); setProp(HidOut, "ready", true)
    val done = java.util.concurrent.CountDownLatch(1); val t1 = System.nanoTime()
    local.run(JSONObject("""{"type":"multi","actions":[{"type":"wait","ms":3000}]}"""), cfg, "down", "0:9"); local.run(JSONObject("""{"type":"app","app":"/no/existe"}"""), cfg, "down", "0:8")
    local.run(JSONObject("""{"type":"media","key":"volume_up"}"""), cfg, "down", "0:1") { done.countDown() }; done.await(5, java.util.concurrent.TimeUnit.SECONDS); check((System.nanoTime() - t1) / 1_000_000 < 60, "el volumen no espera a lo demás (ms)", (System.nanoTime() - t1) / 1_000_000)
    local.run(JSONObject("""{"type":"text","text":"MiClaveSecreta"}"""), cfg, "down", "0:3"); Thread.sleep(400); val log = File("junto/sdm.log").readText(); check("MiClave" !in log && "14 caracteres" in log, "el registro no guarda lo que se escribe")
    println("ESPERO"); Thread.sleep(4000); println(log.lines().takeLast(14).joinToString("\n") { "    $it" }); if (bad > 0) System.exit(1)
}
