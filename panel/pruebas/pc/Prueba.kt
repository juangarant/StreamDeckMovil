package org.sdm.panel

// El código del móvil, ejecutado en un ordenador: direcciones de red (DHCP), teclado, OBS, editor y la
// conexión con SDM Escritorio. Lo lanza pruebas.sh. Solo se sustituye lo que depende del propio Android.
import org.json.*
import java.io.File
import java.net.*
open class Ctx(val d: File) : android.content.ContextWrapper(null) {
    val a = android.content.res.AssetManager::class.java.getConstructor().newInstance()
    override fun getFilesDir() = d
    override fun getApplicationContext(): android.content.Context = this
    private val prefs = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** Lo que la app guarda aparte (la cuenta de Twitch). */
    override fun getSharedPreferences(n: String?, m: Int): android.content.SharedPreferences = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(android.content.SharedPreferences::class.java)) { _, f, a ->
        if (f.name == "getString") prefs[a[0]] ?: a[1] else java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(android.content.SharedPreferences.Editor::class.java)) { me, g, b ->
            when (g.name) { "putString" -> { prefs[b[0] as String] = b[1] as String; me }; "remove" -> { prefs.remove(b[0] as String); me }; "commit" -> true; "apply" -> null; else -> me } }
    } as android.content.SharedPreferences
    override fun getAssets(): android.content.res.AssetManager = a
}
fun setProp(o: Any, n: String, v: Any?) { val f = o.javaClass.getDeclaredField(n); f.isAccessible = true; f.set(o, v) }
fun main(args: Array<String>) {
    when (args[0]) { "dhcp" -> dhcp(); "editor" -> editor(args[1].toInt()); "obs" -> obs(); "directo" -> directo(); "programas" -> programas(args[1]); "rutinas" -> rutinas(args[1]); "mando" -> mando(args.getOrNull(1)); "twitch" -> twitch(); "teclas" -> teclas(); "reposo" -> reposo(); "junto" -> junto(); "wifi" -> wifi(args[1]) }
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
/**
 * Actualizaciones: el wifi se enciende solo para eso y se vuelve a apagar, también después de instalar una versión (Android
 * cierra la app con el wifi encendido y es la nueva la que tiene que apagarlo). Cada paso es un arranque distinto de la app.
 */
fun wifi(paso: String) {
    val d = File("wifi-" + (if (paso == "despues") "antes" else paso)).apply { mkdirs() }; val log = File(d, "su.log"); val W = android.net.wifi.WifiManager()
    var have = if (paso == "antes") 100L else 101L; var there = have; val apk = ByteArray(300_000) { it.toByte() }; var offered = 0L
    fun pkg(v: Long, updated: Boolean = true) = android.content.pm.PackageInfo().apply { packageName = "org.sdm.panel"; longVersionCode = v; firstInstallTime = 1; lastUpdateTime = if (updated) 2 else 1 }
    val pm = object : android.content.pm.PackageManager() {
        override fun getPackageInfo(p: String, f: Int) = pkg(have, paso != "nueva"); override fun getPackageArchiveInfo(f: String, x: Int) = if (File(f).readBytes().contentEquals(apk)) pkg(there) else null }
    val ctx = object : android.content.ContextWrapper(null) {
        override fun getFilesDir() = d; override fun getCacheDir() = d; override fun getApplicationContext() = this; override fun getPackageName() = "org.sdm.panel"; override fun getPackageManager() = pm
        override fun getSystemServiceName(c: Class<*>) = c.name; override fun getSystemService(n: String): Any = if (n == "wifi") W else android.net.ConnectivityManager() }
    val web = com.sun.net.httpserver.HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    web.createContext("/") { x -> val b = if (x.requestURI.path.endsWith("version.txt")) "$there\n".toByteArray() else apk; x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }
    web.start(); android.net.Network.github = "http://127.0.0.1:${web.address.port}"
    fun until(s: Int, f: () -> Boolean): Boolean { val t = System.nanoTime(); while (!f() && System.nanoTime() - t < s * 1e9) Thread.sleep(20); return f() }
    fun on() = android.net.wifi.WifiManager.on
    SelfUpdate.onAvailable = { offered = it }
    when (paso) {
        "antes" -> {
            SelfUpdate.check(ctx, true); check(until(5) { SelfUpdate.latest == 100L } && on(), "busca versiones: enciende el wifi", SelfUpdate.state); check(until(9) { !on() } && offered == 0L, "no hay nada nuevo: lo apaga")
            there = 101; SelfUpdate.check(ctx, true); check(until(5) { offered == 101L }, "avisa de la versión nueva", offered); SelfUpdate.install(ctx)
            check(until(9) { log.exists() && log.readText().contains("pm install -r") } && SelfUpdate.state == "instalando", "la descarga y la instala", SelfUpdate.state); check(on(), "Android cierra la app con el wifi encendido")
        }
        "despues", "vieja" -> {
            android.net.wifi.WifiManager.on = true; SelfUpdate.check(ctx)
            check(until(12) { !on() }, if (paso == "vieja") "viene de una versión que lo dejaba encendido: lo apaga" else "la versión nueva, al arrancar, apaga el wifi")
            android.net.wifi.WifiManager.on = true; SelfUpdate.check(ctx, true); check(until(5) { SelfUpdate.state == "" && SelfUpdate.latest == 101L } && !until(8) { !on() }, "si lo enciendes tú en Ajustes, no lo apaga")
        }
        "nueva" -> {
            android.net.wifi.WifiManager.on = true; val s = SelfUpdate.scan(ctx); val n = s.getJSONArray("networks")
            val l = (0 until n.length()).map { n.getJSONObject(it) }.joinToString { "${it.getString("ssid")}/${it.getInt("signal")}/${it.getString("security")}" }
            check(l == "Mi casa/4/wpa2, Oficina/3/eap, Bar/2/open, Vecino 5G/1/wpa3" && s.getJSONArray("saved").toString() == "[\"Mi casa\",\"Bar\"]", "redes cercanas y guardadas", l + s.getJSONArray("saved")); check(!until(8) { !on() }, "recién instalada, con el wifi puesto por ti: no lo apaga")
        }
    }
    if (bad > 0) System.exit(1)
}
/** El panel tiene que dibujar lo mismo que enseña el editor: páginas, teclas, sitios, tamaños y a dónde llevan. (Sin las imágenes: aquí no se pueden abrir.) */
fun distinto(saved: JSONObject): String? {
    val json = JSONObject(saved.toString().replace("base64,", "")); val d = Deck.parse(json.toString()); if ((d.skin.backdrop != null) != (json.optJSONObject("aspecto")?.has("fondo") == true)) return "un fondo que el panel no sabe dibujar"; val ps = json.getJSONArray("pages"); if (d.cols != json.getInt("cols") || d.rows != json.getInt("rows") || d.pages.size != ps.length()) return "${d.cols}x${d.rows}, ${d.pages.size} páginas"
    for (i in 0 until ps.length()) { val p = ps.getJSONObject(i); val ks = p.getJSONArray("keys"); val pg = d.pages[i]; if (p.has("fondo") != (pg.backdrop != null)) return "página $i: un fondo que el panel no sabe dibujar"; if (pg.isFolder != p.optBoolean("folder") || pg.keys.size != ks.length()) return "página $i: ${pg.keys.size} teclas de ${ks.length()}"
        for (j in 0 until ks.length()) { val k = ks.getJSONObject(j); val q = pg.keys[j]; val a = k.optJSONObject("action"); val t = a?.optString("type")
            if (q.pos != k.getInt("pos") || q.w != k.optInt("w", 1) || q.h != k.optInt("h", 1) || q.label != k.optString("label") || (t == "folder") != (q.folderPage != null) || (t == "folder" && !d.pages[q.folderPage!!].isFolder) || (t == "page" && a.has("to") && a.get("to") != "back" && d.pages[q.gotoPage!!].isFolder)) return "página $i: $k" } }
    return null
}
fun editor(port: Int) {
    val d = File(System.getProperty("java.io.tmpdir"), "sdm-ed").apply { mkdirs() }
    // El editor dibuja las teclas con las mismas cuentas que el panel: aquí contesta el panel (Skin.kt), para compararlas.
    com.sun.net.httpserver.HttpServer.create(InetSocketAddress("127.0.0.1", port + 1), 0).apply { createContext("/") { x ->
        val ask = org.json.JSONArray(String(x.requestBody.readBytes())); val out = org.json.JSONArray(); fun hex(c: Int) = "#%06x".format(c and 0xFFFFFF)
        for (i in 0 until ask.length()) { val q = ask.getJSONObject(i); val s = Skin(q.optJSONObject("aspecto")); val base = Skin.color(q.getString("base"), 0); val t = s.tint(Skin.color(q.getString("color"), 0), Skin.color(q.getString("text"), 0), base)
            out.put(org.json.JSONArray(listOf(hex(t.fill), hex(t.ink), hex(t.icon), hex(t.glow), hex(s.folder), hex(Skin.plainCap(base)), s.radius, s.gap, s.side, s.foot, s.names, s.font, if (s.holes) 1 else 0, if (s.backdrop?.light == true) 1 else 0, s.stickers.size, s.backdrop?.pieces ?: 0))) }
        val b = out.toString().toByteArray(); x.sendResponseHeaders(200, b.size.toLong()); x.responseBody.use { it.write(b) } }; start() }
    var cfg = """{"version":1,"saved":1,"cols":5,"rows":3,"iconos_lucide":2,"pages":[{"name":"Inicio","keys":[]},{"name":"Dos","keys":[]}]}"""
    var n = 0; var tw = JSONObject(); var turn = 0
    Ambientes.look = { org.json.JSONArray(listOf("spotify" to "Spotify", "eldenring" to "ELDEN RING", "discord" to "Discord").map { JSONObject().put("id", it.first).put("name", it.second).put("vol", 0.5).put("muted", false) }) }
    EditorServer(Ctx(d), object : EditorServer.Api {
        override fun config() = cfg; override fun saved() = JSONObject(cfg).optLong("saved"); override fun saveConfig(json: JSONObject): String? { cfg = json.toString(); try { distinto(json)?.let { println("  ✗ PANEL DISTINTO: $it en ${cfg.take(700)}") } } catch (e: Error) { println("  ✗ PANEL DISTINTO: $e ${e.stackTrace.take(6)}") } catch (e: Exception) { println("(rara: $e en ${cfg.take(700)})") }; return null }
        override fun status() = JSONObject("""{"connected":true,"phone":true,"hid":true,"net":true,"obs":true,"system":"Darwin","detected":"mac","app_version":170,"update":{"latest":170,"state":""},"agent":{"connected":true,"os":"mac","version":"0.1.0","build":14,"copias":true,"volumen":false,"volumenes":false}}""").put("saved", saved()).put("twitch", tw)
        override fun test(a: JSONObject): String? { println("PRUEBA $a"); return null }
        override fun obs() = JSONObject("""{"scenes":["A"],"inputs":["Mic"],"texts":["Rotulo"],"filters":{},"mics":["Mic"]}"""); override fun setCounter(id: String, value: Int) {}
        override fun update(json: JSONObject) {}; override fun wifi() = JSONObject("""{"networks":[],"saved":["x"]}""")
        // Twitch da un código y, al momento, alguien lo acepta.
        override fun twitchAsk(q: String) = if (q.isEmpty()) JSONObject().put("title", "El de ahora").put("game", "9").put("name", "Just Chatting") else if (q == "nada") JSONObject().put("games", org.json.JSONArray()) else JSONObject().put("games", org.json.JSONArray(listOf(JSONObject().put("id", "7").put("name", "Juego $q & más"))))
        override fun backup(name: String) = if (name == "2026-01-02 10-20-30") JSONObject("""{"cols":4,"rows":2,"pages":[{"name":"Recuperada","keys":[{"pos":1,"label":"Vuelve"}]}]}""") else JSONObject().put("error", "esa copia ya no está en el ordenador")
        override fun twitch(json: JSONObject) { println("TWITCH ${json.optString("action")}"); val mine = ++turn
            // Una cuenta conectada con una versión anterior: vuelve a pedir el código, sin dejar de estar conectada.
            if (json.optString("action") == "vieja") { tw = JSONObject().put("client", "a".repeat(30)).put("login", "CanalDePrueba").put("old", true); return }
            if (json.optString("action") == "avisos") return
            if (json.optString("action") == "cancel") { tw.remove("code"); tw.remove("link"); return }
            if (json.optString("action") == "login") { tw = JSONObject().put("client", json.optString("client")).put("login", tw.optString("login")).put("old", tw.optBoolean("old")).put("code", "ABCDEFGH").put("url", "twitch.tv/activate").put("link", "https://www.twitch.tv/activate?public=true&device-code=ABCDEFGH"); kotlin.concurrent.thread { Thread.sleep(5000); if (mine == turn && tw.has("code")) tw = JSONObject().put("client", tw.optString("client")).put("login", "CanalDePrueba") } } else tw = JSONObject().put("client", tw.optString("client")) }
        override fun soundsChanged() { println("SONIDOS ${++n}") }
        // Spotify y Safari tienen icono; los demás, solo color.
        override fun icon(app: String, name: String, sound: Boolean): Pair<ByteArray?, String> {
            if (name != "Spotify" && name != "Safari") return null to "#A3704C"
            val i = java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB); i.createGraphics().apply { color = java.awt.Color(0x30, 0xA4, 0x6C); fillOval(4, 4, 56, 56) }
            return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(i, "png", it) }.toByteArray() to "#30A46C"
        }
        override fun mood(m: JSONObject) = JSONObject().put("ok", true).put("vols", Ambientes.now(m.optJSONArray("vols")))
        // Como contesta SDM Escritorio en un Mac: sus aplicaciones y cuál es cada una de las teclas (null: no está).
        override fun pc(what: String): JSONObject {
            if (what == "backups") return JSONObject().put("ok", true).put("copias", org.json.JSONArray((0..5).map { JSONObject().put("name", if (it == 0) "2026-01-02 10-20-30" else "2025-12-0$it 08-00-00").put("size", 12345) }))
            if (what == "outputs") return JSONObject().put("ok", true).put("outputs", org.json.JSONArray(listOf("Altavoces del MacBook Pro", "Cascos", "Tele").mapIndexed { i, n -> JSONObject().put("id", "s$i").put("name", n).put("on", i == 0) }))
            if (what == "volumes") return JSONObject().put("ok", true).put("volumes", org.json.JSONArray(listOf("spotify" to "Spotify", "eldenring" to "ELDEN RING", "discord" to "Discord").map { JSONObject().put("id", it.first).put("name", it.second).put("vol", 0.5).put("muted", false) }))
            val here = listOf("Calculadora", "Firefox", "Safari").map { JSONObject().put("id", "/Applications/$it.app").put("name", it) }; val same = JSONObject()
            val keys = Local(Ctx(d)).appKeys(JSONObject(cfg)); for (i in 0 until keys.length()) { val id = keys.getJSONObject(i).getString("app"); same.put(id, here.firstOrNull { it.getString("id") == id || it.getString("name") in keys.getJSONObject(i).getString("name") } ?: JSONObject.NULL) }
            return JSONObject().put("apps", org.json.JSONArray(here)).put("same", same)
        }
    }).start(); println("listo"); Thread.sleep(600_000)
}
/** Quién llega al directo, con un EventSub de mentira: saludo, señales de vida, repetidos, cambio de conexión y cortes. */
class Avisador { val srv = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1")); val socks = java.util.concurrent.CopyOnWriteArrayList<Socket>(); val paths = java.util.concurrent.CopyOnWriteArrayList<String>(); var n = 0; @Volatile var got = 0
    init { kotlin.concurrent.thread(isDaemon = true) { while (true) { val s = srv.accept(); val i = s.getInputStream(); val h = StringBuilder(); while (!h.endsWith("\r\n\r\n")) h.append(i.read().toChar()); paths.add(h.lines().first()); s.getOutputStream().write("HTTP/1.1 101 Switching Protocols\r\n\r\n".toByteArray()); socks.add(s); msg(s, "session_welcome", """{"session":{"id":"ses${socks.size}","status":"connected","keepalive_timeout_seconds":1}}"""); kotlin.concurrent.thread(isDaemon = true) { try { while (i.read() >= 0) got++ } catch (_: Exception) {} } } } }
    fun msg(s: Socket, type: String, payload: String, sub: String = "", id: String = "m${++n}") { val d = """{"metadata":{"message_id":"$id","message_type":"$type","message_timestamp":"2026-01-01T00:00:00Z","subscription_type":"$sub"},"payload":$payload}""".toByteArray(); val o = java.io.ByteArrayOutputStream(); o.write(0x81); if (d.size < 126) o.write(d.size) else { o.write(126); o.write(d.size shr 8); o.write(d.size and 255) }; o.write(d); s.getOutputStream().apply { write(o.toByteArray()); flush() } }
    fun event(sub: String, e: String, s: Socket = socks.last(), id: String = "m${++n}") = msg(s, "notification", """{"subscription":{"type":"$sub"},"event":$e}""", sub, id)
}
val avisador = Avisador(); val llegan = java.util.concurrent.CopyOnWriteArrayList<Llegada>()
fun llegadas() {
    fun until(s: Int, f: () -> Boolean): Boolean { val t = System.nanoTime(); while (!f() && System.nanoTime() - t < s * 1e9) Thread.sleep(20); return f() }; val a = avisador; fun said() = llegan.map { it.name + ": " + it.text }
    check(until(8) { a.socks.size == 1 }, "se pone a escuchar quién llega"); Thread.sleep(400)
    a.event("channel.follow", """{"user_id":"1","user_login":"ana","user_name":"Ana"}""", id = "igual"); a.event("channel.follow", """{"user_id":"1","user_name":"Ana"}""", id = "igual"); a.event("channel.subscribe", """{"user_name":"Bea","tier":"2000","is_gift":false}"""); a.event("channel.subscribe", """{"user_name":"Uno","tier":"1000","is_gift":true}"""); a.event("channel.subscription.gift", """{"user_name":null,"is_anonymous":true,"total":5,"tier":"1000"}"""); a.event("channel.subscription.message", """{"user_name":"Eva","tier":"1000","cumulative_months":7,"message":{"text":"x"}}"""); a.event("channel.cheer", """{"user_name":"Leo","is_anonymous":false,"bits":1500}"""); a.event("channel.raid", """{"from_broadcaster_user_name":"Otra","viewers":34}"""); a.event("channel.nuevo", "{}")
    check(until(5) { llegan.size >= 6 } && said() == listOf("Ana: te sigue", "Bea: suscripción de nivel 2 nueva", "Anónimo: regala 5 suscripciones", "Eva: suscripción: 7 meses", "Leo: 1.500 bits", "Otra: raid con 34 personas"), "seguidores, suscripciones, bits y raids, una vez cada uno", said())
    val old = a.socks.last(); a.msg(old, "session_reconnect", """{"session":{"id":"ses1","status":"reconnecting","reconnect_url":"ws://127.0.0.1:${a.srv.localPort}/otra?x=1"}}"""); check(until(5) { a.socks.size == 2 } && "GET /otra?x=1 " in a.paths.last(), "si Twitch pide cambiar de conexión, abre la otra", a.paths.last()); a.event("channel.follow", """{"user_name":"Mar"}""", old); a.event("channel.follow", """{"user_name":"Sol"}"""); check(until(5) { said().containsAll(listOf("Mar: te sigue", "Sol: te sigue")) }, "sin perder a nadie por el camino", said())
    repeat(4) { Thread.sleep(600); a.msg(a.socks.last(), "session_keepalive", "{}") }; check(a.socks.size == 2, "con señales de vida, sigue"); a.socks.last().close(); check(until(8) { a.socks.size == 3 }, "si se corta, vuelve sola"); Thread.sleep(300); a.event("channel.follow", """{"user_name":"Paz"}"""); check(until(5) { said().last() == "Paz: te sigue" }, "y sigue avisando", said().last())
    check(until(16) { a.socks.size == 4 }, "y si se queda muda (sin señales), también"); check(a.got == 0, "a Twitch no se le manda nada por ahí (cerraría la conexión)", a.got)
}
/** Lo que se enseña arriba en el panel, y el balance al terminar: con un reloj de mentira. */
fun balance() {
    val c = Cola(); fun s(n: String) = Llegada("seguidor", n, 1, "te sigue")
    fun tx(t: Long) = c.now(t)?.let { it.title + " " + it.text }
    c.add(s("Ana"), 0); check(tx(10) == "Ana te sigue" && tx(5900) == "Ana te sigue" && tx(6100) == null, "un aviso, unos segundos"); c.add(s("Uno"), 10_000); tx(10_000); for (n in listOf("Dos", "Tres", "Cuatro")) c.add(s(n), 10_100); c.add(Llegada("bits", "Leo", 100, "100 bits"), 10_200); c.add(Llegada("bits", "Leo", 100, "100 bits"), 10_200)
    check(tx(11_000) == "Uno te sigue" && tx(13_700) == "Dos y 2 más te siguen" && tx(17_300) == "Leo 100 bits" && tx(20_900) == "Leo 100 bits" && tx(27_000) == null, "si llegan de golpe, se juntan y van más deprisa; los bits, no")
    c.add(s("Vieja"), 30_000); check(tx(200_000) == null, "lo de hace un rato ya no se enseña")
    val f = File(File(System.getProperty("java.io.tmpdir")), "sdm-res-${System.nanoTime()}"); var r = Resumen(f); val t0 = 1_800_000_000_000L; fun bar(on: Boolean) = Obs.Bar(if (on) Obs.Timer("", 0, 0, false) else null, null, 60.0, 1.0, 12, 0.04, 6000, 0.0)
    check(r.view(true) == null, "sin directos, no hay balance"); fun run(from: Int, to: Int, v: Int): Boolean { var end = false; for (i in from until to) end = r.step(t0 + i * 1000L, bar(true), i * 1000L, v) || end; return end }
    run(0, 600, 10); r.add(s("Ana"), t0 + 300_000); r.add(Llegada("suscripcion", "Bea", 5, "regala 5 suscripciones"), t0 + 400_000); r.add(Llegada("raid", "Otra", 34, "raid con 34 personas"), t0 + 500_000); r.clip()
    // Un corte del cable de un minuto y la app que se reinicia: es el mismo directo.
    var cut = false; for (i in 600 until 660) cut = r.step(t0 + i * 1000L, null, 0, -1) || cut; r.step(t0 + 661_000, bar(true), 661_000, 30); r = Resumen(f); val back = run(690, 3900, 30)
    check(!cut && !back && r.running && r.view(true)!!.let { it.length == "1 h 4 min" && it.start == t0 }, "un corte o un reinicio no parten el directo en dos", r.view(true)?.length)
    var ends = 0; for (i in 3900 until 4000) if (r.step(t0 + i * 1000L, bar(false), 0, -1)) ends++; val v = r.view(true)!!; val m = v.data.toMap()
    check(ends == 1 && !v.live && m["Seguidores nuevos"] == "1" && m["Suscripciones"] == "5" && m["Raids recibidos"] == "1" && m["Clips"] == "1" && m["Máximo a la vez"] == "30" && m["Bitrate medio"] == "6.000 kbps" && m["Fotogramas perdidos"] == "Menos del 0,1 %" && "Bits" !in m, "al terminar, el balance (una vez)", m); check(v.people.size == 3 && v.people[0].let { it.at == "5 min" && it.name == "Ana" }, "y quién ha llegado, con su minuto")
    check(Resumen(f).view(false)!!.length == "1 h 4 min", "se puede volver a ver después de reiniciar"); r.step(t0 + 9_000_000, bar(true), 5000, 3); check(r.view(true)!!.let { it.live && it.people.isEmpty() && it.length == "0 min" }, "otro directo empieza de cero"); var few = false; for (i in 0 until 60) few = r.step(t0 + 9_010_000 + i * 1000L, bar(false), 0, -1) || few; check(!few, "una prueba de unos segundos no saca balance"); f.delete()
}
/** La cuenta de Twitch, con un Twitch de mentira que contesta como el de verdad (y que caduca los permisos). */
fun twitch() {
    val id = "abcdefghijklmnopqrstuvwxyz1234"; val asked = java.util.concurrent.CopyOnWriteArrayList<String>(); var polls = 0; var good = "t1"; var refresh = "r1"; var live = true; var slow = false
    var slowMode = false; var poll = JSONObject(); var pred = JSONObject(); var polled = 0; var noFollows = false
    fun put(x: com.sun.net.httpserver.HttpExchange, st: Int, out: String) { x.responseHeaders.add("Content-Type", "application/json"); x.sendResponseHeaders(st, if (out.isEmpty()) -1 else out.toByteArray().size.toLong()); if (out.isNotEmpty()) x.responseBody.write(out.toByteArray()); x.close() }
    val web = com.sun.net.httpserver.HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); web.executor = java.util.concurrent.Executors.newCachedThreadPool()
    web.createContext("/") { x ->
        val body = String(x.requestBody.readBytes()); val f = body.split("&").associate { it.substringBefore("=") to java.net.URLDecoder.decode(it.substringAfter("=", ""), "UTF-8") }; val p = x.requestURI.path
        val met = x.requestHeaders.getFirst("X-Metodo") ?: x.requestMethod; asked.add("$met ${x.requestURI} $body"); if (slow) Thread.sleep(300)
        val auth = x.requestHeaders.getFirst("Authorization") == "Bearer $good" && x.requestHeaders.getFirst("Client-Id") == id
        val (st, out) = when {
            p.startsWith("/oauth2") && f["client_id"] != id -> 400 to """{"status":400,"message":"invalid client"}"""
            p == "/oauth2/device" -> 200 to """{"device_code":"dev","expires_in":1800,"interval":1,"user_code":"ABCDEFGH","verification_uri":"https://www.twitch.tv/activate?device-code=ABCDEFGH"}"""
            p == "/oauth2/revoke" -> 200 to ""
            f["grant_type"] == "refresh_token" -> if (f["refresh_token"] == refresh) { good += "+"; refresh += "+"; 200 to """{"access_token":"$good","refresh_token":"$refresh","expires_in":14000}""" } else 400 to """{"status":400,"message":"Invalid refresh token"}"""
            p == "/oauth2/token" -> if (++polls < 3 || f["device_code"] != "dev") 400 to """{"status":400,"message":"authorization_pending"}""" else 200 to """{"access_token":"$good","refresh_token":"$refresh","expires_in":14000,"scope":[]}"""
            !auth -> 401 to """{"error":"Unauthorized","status":401,"message":"Invalid OAuth token"}"""
            p == "/helix/users" -> 200 to """{"data":[{"id":"77","login":"canal","display_name":"Canal"}]}"""
            p == "/helix/streams" -> 200 to if (live) """{"data":[{"user_id":"77","viewer_count":1234}]}""" else """{"data":[]}"""
            p == "/helix/channels/commercial" -> if (JSONObject(body).getInt("length") == 90) 200 to """{"data":[{"length":90,"message":"","retry_after":480}]}""" else 400 to """{"status":400,"message":"cooldown"}"""
            p == "/helix/channels" -> if (met == "PATCH") 204 to "" else 200 to """{"data":[{"broadcaster_id":"77","title":"Hoy, sustos","game_id":"9","game_name":"Terror"}]}"""
            p == "/helix/search/categories" -> 200 to """{"data":[{"id":"509658","name":"Just Chatting","box_art_url":"x"},{"id":"1","name":"${x.requestURI.query.substringAfter("query=")}"}]}"""
            p == "/helix/chat/messages" -> 200 to if ("spam" in body) """{"data":[{"message_id":"","is_sent":false,"drop_reason":{"code":"msg_duplicate","message":"Your message is identical"}}]}""" else """{"data":[{"message_id":"m","is_sent":true}]}"""
            p == "/helix/chat/announcements" || p == "/helix/moderation/chat" -> 204 to ""
            p == "/helix/chat/settings" -> { if (met == "PATCH") slowMode = JSONObject(body).getBoolean("slow_mode"); 200 to """{"data":[{"broadcaster_id":"77","slow_mode":$slowMode,"slow_mode_wait_time":30,"emote_mode":false}]}""" }
            p == "/helix/polls" -> { if (met == "POST") { if (poll.optString("status") == "ACTIVE") return@createContext put(x, 400, """{"status":400,"message":"another poll is already active"}"""); poll = JSONObject(body).put("id", "p${++polled}").put("status", "ACTIVE").put("started_at", java.time.Instant.now().toString()).also { it.getJSONArray("choices").getJSONObject(0).put("id", "c1").put("votes", 3); it.getJSONArray("choices").getJSONObject(1).put("id", "c2").put("votes", 5) } } else if (met == "PATCH") poll.put("status", JSONObject(body).getString("status")); 200 to JSONObject().put("data", JSONArray().apply { if (poll.has("id")) put(poll) }).toString() }
            p == "/helix/predictions" -> { if (met == "POST") pred = JSONObject(body).put("id", "q").put("status", "ACTIVE").put("created_at", java.time.Instant.now().toString()).also { it.getJSONArray("outcomes").getJSONObject(0).put("id", "o1").put("channel_points", 900); it.getJSONArray("outcomes").getJSONObject(1).put("id", "o2").put("channel_points", 20) } else if (met == "PATCH") pred.put("status", JSONObject(body).getString("status")); 200 to JSONObject().put("data", JSONArray().apply { if (pred.has("id")) put(pred) }).toString() }
            p == "/helix/eventsub/subscriptions" -> if (noFollows && "channel.follow" in body) 403 to """{"error":"Forbidden","status":403,"message":"subscription missing proper authorization"}""" else 202 to """{"data":[{"id":"s"}]}"""
            !live -> 404 to """{"error":"Not Found","status":404,"message":""}"""
            else -> 202 to """{"data":[{"id":"Clip"}]}"""
        }
        put(x, st, out)
    }
    web.start(); android.net.Network.github = "http://127.0.0.1:${web.address.port}"
    fun until(s: Int, f: () -> Boolean): Boolean { val t = System.nanoTime(); while (!f() && System.nanoTime() - t < s * 1e9) Thread.sleep(20); return f() }
    fun press(op: String, s: Int = 0): String? = try { Twitch.run(JSONObject().put("type", "twitch").put("op", op).put("seconds", s)); null } catch (e: Exception) { e.message }
    fun wifi() = android.net.wifi.WifiManager.on
    fun go(a: String): String? = try { Twitch.run(JSONObject(a)); null } catch (e: Exception) { e.message }
    fun st(op: String, more: String = "") = Twitch.state(JSONObject("""{"op":"$op"$more}"""))
    val d = File(System.getProperty("java.io.tmpdir"), "sdm-tw").apply { mkdirs() }; val W = android.net.wifi.WifiManager()
    balance(); TwitchAvisos.url = "ws://127.0.0.1:${avisador.srv.localPort}/ws"; TwitchAvisos.onArrival = { llegan.add(it) }
    Twitch.start(object : Ctx(d) { override fun getSystemServiceName(c: Class<*>) = c.name; override fun getSystemService(n: String): Any = if (n == "wifi") W else android.net.ConnectivityManager() })
    check(press("clip")?.contains("conecta tu cuenta") == true && asked.isEmpty() && !wifi(), "sin cuenta, dice qué hacer y no enciende nada", press("clip"))
    Twitch.login("https://malo"); check(Twitch.status().optString("problem").contains("Client ID") && asked.isEmpty(), "algo que no es un ID no se manda")
    Twitch.login("x".repeat(30)); check(until(8) { "no reconoce" in Twitch.status().optString("problem") }, "un ID equivocado, lo dice", Twitch.status())
    Twitch.login(" $id "); check(until(8) { Twitch.status().has("code") }, "da el código para entrar", Twitch.status())
    check(until(12) { Twitch.status().optString("login") == "Canal" } && !Twitch.status().has("code"), "y al aceptarlo en Twitch, entra", Twitch.status()); check("t1" !in Twitch.status().toString() && "r1" !in Twitch.status().toString(), "sin enseñar nunca el permiso")
    check(asked.any { it.startsWith("POST /oauth2/device") && "clips%3Aedit" in it }, "pide solo los permisos que usa", asked.first { "device" in it }); check(until(9) { !wifi() }, "y apaga el wifi")
    check(press("clip") == null && "POST /helix/clips?broadcaster_id=77 " in asked && st("clip")?.label == "Clip guardado", "clip"); check(press("marker") == null && asked.last() == """POST /helix/streams/markers {"user_id":"77"}""", "marcador", asked.last())
    check(press("ad", 90) == null && st("ad")?.label == "Anuncio: 90 s", "anuncio", asked.last()); check(press("ad", 30)?.contains("cooldown") == true, "si Twitch no deja, dice por qué", press("ad", 30))
    good = "otro"; slow = true; val two = (1..2).map { java.util.concurrent.CompletableFuture.supplyAsync { press("clip") } }.map { it.get() }
    check(two.all { it == null } && asked.count { "refresh_token&" in it } == 1, "permiso caducado, con dos teclas a la vez: lo renueva una vez y siguen", two); slow = false
    // El título, el chat, las encuestas y las predicciones: no hace falta estar en directo.
    check(!Twitch.status().getBoolean("old") && listOf("moderator%3Aread%3Afollowers", "channel%3Aread%3Asubscriptions", "bits%3Aread", "channel%3Amanage%3Apolls", "channel%3Amanage%3Apredictions", "user%3Awrite%3Achat", "moderator%3Amanage%3Aannouncements", "moderator%3Amanage%3Achat_settings", "moderator%3Amanage%3Achat_messages").all { s -> asked.any { "/oauth2/device" in it && s in it } }, "pide de una vez todos los permisos que usan las teclas")
    val tit = """{"op":"title","title":"Noche de miedo","game":"9"}"""; check(go(tit) == null && asked.last().let { it.startsWith("PATCH /helix/channels?broadcaster_id=77") && "Noche de miedo" in it && "\"game_id\":\"9\"" in it } && Twitch.state(JSONObject(tit))?.label == "Cambiado" && st("title", ""","title":"Otra"""") == null, "título y categoría, y solo lo dice su tecla", asked.last())
    check(go("""{"op":"title"}""")?.contains("no tiene título") == true, "una tecla sin título, lo dice"); check(go("""{"op":"title","game":"9"}""") == null && "title" !in asked.last().substringAfter(" {"), "solo la categoría: el título no se toca", asked.last())
    check(Twitch.ask("").let { it.getString("title") == "Hoy, sustos" && it.getString("game") == "9" && it.getString("name") == "Terror" } && Twitch.ask("mine craft&x").getJSONArray("games").getJSONObject(1).getString("name") == "mine craft&x", "el editor busca categorías y sabe lo que hay puesto", Twitch.ask(""))
    check(go("""{"op":"say","text":"¡Hola!"}""") == null && "¡Hola!" in asked.last() && "/chat/messages" in asked.last() && go("""{"op":"say","text":"Aviso","announce":true}""") == null && "/chat/announcements?broadcaster_id=77&moderator_id=77" in asked.last(), "escribe en el chat, normal y destacado", asked.last())
    check(go("""{"op":"say","text":"spam"}""")?.contains("no ha publicado") == true, "si Twitch se lo calla, lo dice", go("""{"op":"say","text":"spam"}"""))
    val slowKey = ""","mode":"slow_mode""""; check(go("""{"op":"mode"$slowKey}""") == null && slowMode && st("mode", slowKey)?.on == true && st("mode", ""","mode":"emote_mode"""") == null && go("""{"op":"mode"$slowKey}""") == null && !slowMode && st("mode", slowKey) == null, "modos del chat: pone y quita, y la tecla se enciende"); check(go("""{"op":"clear"}""") == null && asked.last().startsWith("DELETE /helix/moderation/chat?"), "borrar el chat", asked.last())
    val enc = """{"op":"poll","title":"¿Qué jugamos?","choices":["Terror","Carreras"," "],"seconds":120}"""; check(go(enc) == null && JSONObject(asked.last().substringAfter("polls ")).let { it.getInt("duration") == 120 && it.getJSONArray("choices").length() == 2 } && st("poll")?.label in listOf("2:00", "1:59") && Twitch.active("poll")!!.options[1].let { it.name == "Carreras" && it.votes == 5L }, "encuesta: la lanza y la tecla cuenta lo que queda", st("poll"))
    check(until(12) { asked.count { it.startsWith("GET /helix/polls") } >= 2 } && wifi(), "mientras dura, sigue los votos (con el wifi)")
    fun fin(g: Twitch.Going, w: String? = null): String? { val q = java.util.concurrent.ArrayBlockingQueue<String>(1); Twitch.finish(g, w) { q.offer(it ?: "") }; return q.poll(9, java.util.concurrent.TimeUnit.SECONDS) }
    check(fin(Twitch.active("poll")!!) == "" && "TERMINATED" in asked.last() && Twitch.active("poll") == null && st("poll")?.label == "Gana: Carreras", "terminarla antes de tiempo, y dice quién gana", st("poll"))
    poll = JSONObject("""{"id":"fuera","title":"Desde la web","status":"ACTIVE","duration":300,"started_at":"${java.time.Instant.now().minusSeconds(60)}","choices":[{"id":"a","title":"A","votes":1}]}"""); check(go(enc)?.contains("ya hay una encuesta") == true && Twitch.active("poll")?.title == "Desde la web" && st("poll")?.label in listOf("4:00", "3:59"), "si ya hay otra, empezada en Twitch, la enseña", st("poll")); poll.put("status", "COMPLETED"); check(until(12) { Twitch.active("poll") == null }, "y al acabar sola, se entera")
    val pre = """{"op":"prediction","title":"¿Gano?","choices":["Sí","No"],"seconds":60}"""; check(go(pre) == null && Twitch.active("prediction")!!.options[0].votes == 900L, "predicción", asked.last()); pred.put("status", "LOCKED"); check(until(12) { st("prediction")?.label == "Elige ganador" }, "al cerrarse las apuestas, pide el ganador", st("prediction"))
    check(fin(Twitch.active("prediction")!!, "o2") == "" && "\"winning_outcome_id\":\"o2\"" in asked.last() && "RESOLVED" in asked.last() && st("prediction")?.label == "Pagada", "lo elige", asked.last()); go(pre); check(fin(Twitch.active("prediction")!!) == "" && "CANCELED" in asked.last() && st("prediction")?.label == "Cancelada", "o devuelve los puntos", asked.last())
    check(go("""{"op":"poll","title":"Sola","choices":["Una"]}""")?.contains("dos respuestas") == true, "una encuesta a medias no se manda")
    live = false; check(press("clip")?.contains("no estás en directo") == true, "sin directo, lo dice", press("clip")); live = true
    val bar = { on: Boolean -> Obs.Bar(if (on) Obs.Timer("", 0, 0, false) else null, null, 60.0, 1.0, 0, 0.0, 6000, 0.0) }
    Obs.bar = bar(true); check(until(8) { Twitch.viewers == 1234 } && wifi(), "en directo: espectadores, y el wifi encendido", Twitch.viewers); Thread.sleep(6500); check(wifi(), "y sigue encendido"); llegadas()
    val t = System.nanoTime(); press("clip"); check((System.nanoTime() - t) / 1_000_000 < 300, "así el clip sale al momento (ms)", (System.nanoTime() - t) / 1_000_000)
    refresh = "nada"; good = "nada"; check(press("clip")?.contains("vuelve a conectar") == true && !Twitch.ready, "si Twitch quita el permiso, pide entrar otra vez", Twitch.status()); check(until(14) { !wifi() } && Twitch.viewers == -1, "y se apaga el wifi")
    good = "t9"; refresh = "r9"; polls = 0; Twitch.login(id); check(until(12) { Twitch.ready }, "y vuelve a entrar"); Twitch.logout(); Twitch.login("x".repeat(30)); check(until(8) { "no reconoce" in Twitch.status().optString("problem") } && Twitch.status().optString("client") == id, "un ID equivocado no borra el bueno, ni desconectar la cuenta", Twitch.status()); polls = 0; Twitch.login(id); until(12) { Twitch.ready }; Twitch.logout(); check(until(6) { asked.last().startsWith("POST /oauth2/revoke") } && !Twitch.ready && Twitch.status().optString("login") == "", "al desconectarla, también lo anula en Twitch", asked.last())
    if (bad > 0) System.exit(1)
}
fun teclas() {
    val out = java.io.PipedOutputStream(); val inp = java.io.PipedInputStream(out, 1 shl 20)
    setProp(HidOut, "fast", out); setProp(HidOut, "ready", true)
    fun send(os: String, t: String): Pair<List<String>, String?> { HidOut.os = os; val e = try { HidOut.text(t); null } catch (e: Exception) { e.message }; Thread.sleep(30); val b = ByteArray(inp.available()); inp.read(b); return String(b).trim().lines() to e }
    println(send("mac", "~").first); println(send("windows", "~").first); println(send("linux", "~").first)
    // Páginas que salen solas: qué se ve al ir pasando por apps (≥ 0: su página; -1: no tiene) y al cambiar tú de página («t2»).
    fun pasa(vararg v: Any): String { val a = AutoPage(); var p = 0; return v.joinToString("") { if (it is Int) a.next(p, it)?.let { n -> p = n } else p = it.toString().drop(1).toInt(); "$p" } }
    val r = listOf(pasa(1, -1), pasa(1, 3, -1), pasa(1, "t2", -1), pasa(1, "t2", 3, -1), pasa(1, "t3", 3, -1), pasa(1, 1, -1, -1, 1, -1), pasa("t1", 1, -1), pasa(1, "t2", 1, -1))
    check(r == listOf("10", "130", "122", "1232", "1333", "110010", "111", "1212"), "páginas automáticas: vuelve a la de antes, salvo si has cambiado tú", r)
    // Si desde el ordenador se cambian las páginas de orden o se quita alguna, el móvil sigue en la misma.
    fun hojas(vararg n: String) = Deck.parse(n.joinToString(",", "{\"pages\":[", "]}") { "{\"id\":\"$it\",\"keys\":[]}" })
    val (h1, h2, h3) = listOf(hojas("a", "b", "c"), hojas("c", "a"), hojas("", "")); val donde = listOf(h2.find(0, h1), h2.find(1, h1), h2.find(2, h1), h3.find(1, h3), h2.find(9, h1))
    check(donde == listOf(1, -1, 0, 1, 9), "si cambia el orden de las páginas, se sigue en la misma", donde)
    // La página de volúmenes: el que llega va al final y, al irse uno, los de detrás se corren para no dejar huecos.
    // Entre todas llenan la pantalla, sea como sea la cuadrícula: «A1/3» es la primera de tres, y «A1/5·1/2», además, de la primera fila de dos.
    fun sitios(cols: Int, rows: Int, vararg pasos: String): String { val o = VolumePages(); val d = Deck.parse("""{"cols":$cols,"rows":$rows,"pages":[{"id":"a","keys":[]},{"id":"v","volumenes":true,"keys":[{"pos":0}],"ocultos":{"zoom":"Zoom"}}]}"""); var r = ""
        for (p in pasos) { val l = p.toList().map { c -> val n = if (c == 'z') "zoom" else "$c"; PcData.App(n, n.uppercase(), KeyState(false, null, null, vol = 1f)) }; r = o.fill(d, l).pages[1].keys.joinToString(" ") { val s = it.seat!!; "${it.label}${s.col + 1}/${s.cols}" + if (s.rows > 1) "·${s.row + 1}/${s.rows}" else "" } }; return r }
    val vp = listOf(sitios(5, 3, "abc"), sitios(5, 3, "abc", "ac", "acd"), sitios(5, 3, "abc", "ac"), sitios(5, 3, "cab", "bc", "abc"), sitios(3, 1, "abcde"), sitios(12, 2, "a"), sitios(5, 3, "abcdefghi"), sitios(5, 3, "abcdefghi", "abcdefgh"), sitios(5, 3, "azb"), sitios(5, 3, ""), sitios(5, 3, "abc", "a", "ab"))
    check(vp == listOf("A1/3 B2/3 C3/3", "A1/3 C2/3 D3/3", "A1/2 C2/2", "C1/3 B2/3 A3/3", "A1/5 B2/5 C3/5 D4/5 E5/5", "A1/1", "A1/5·1/2 B2/5·1/2 C3/5·1/2 D4/5·1/2 E5/5·1/2 F1/4·2/2 G2/4·2/2 H3/4·2/2 I4/4·2/2", "A1/8 B2/8 C3/8 D4/8 E5/8 F6/8 G7/8 H8/8", "A1/2 B2/2", "", "A1/2 B2/2"), "página de volúmenes: llenan la pantalla y, al cerrarse uno, los demás ocupan su hueco", vp)
    val vn = listOf(8, 9, 16, 17, 25, 31, 40).map { n -> VolumePages.spots(n).groupBy { it.row }.values.joinToString("+") { "${it.size}" } }; check(vn == listOf("8", "5+4", "8+8", "6+6+5", "7+6+6+6", "8+8+8+7", "8+8+8+8"), "con muchos, en filas iguales", vn)
    val vd = Deck.parse("""{"pages":[{"id":"v","volumenes":true,"keys":[]},{"id":"b","volumenes":true,"folder":true,"keys":[{"pos":1}]}]}"""); val vo = VolumePages(); val va = listOf(PcData.App("x", "X", KeyState(false, null, null, vol = .5f))); val llena = vo.fill(vd, va)
    check(llena !== vd && vo.fill(vd, va) === llena && vo.fill(vd, listOf(PcData.App("x", "X", KeyState(false, null, null, vol = .9f)))) === llena && vo.fill(vd, emptyList()) !== llena, "si solo cambia el volumen, no se rehace"); check(!vd.pages[1].volumes && vd.pages[1].keys.size == 1, "una carpeta no se llena sola")
    fun oye(s: String) = PcData.take(JSONObject("""{"t":"volumes","apps":[],"all":[$s]}"""))
    fun app(id: String, v: Double, m: Boolean = false) = """{"id":"$id","name":"${id.uppercase()}","vol":$v,"muted":$m}"""
    oye(app("a", .5) + "," + app("sonidos-del-sistema", 1.0) + "," + app("b", .25, true)); val y0 = System.nanoTime() / 1_000_000; val o1 = PcData.apps().map { it.id }; val lx = Local(Ctx(File("teclas"))); val vf = VolumePages().fill(vd, PcData.apps()); val se = lx.states(vf)
    check(o1 == listOf("a", "b", "sonidos-del-sistema") && se["0:0"]?.icon == "50 %" && se["0:1"].let { it?.off == true && it.icon == "25 %" && it.label == null }, "cada una, con su volumen y su nombre aunque esté silenciada", listOf(o1, se))
    oye(app("a", .5)); check(PcData.apps(y0 + 5000).size == 3 && PcData.apps(y0 + 9000).map { it.id } == listOf("a"), "entre canción y canción no desaparece; si se cierra, se va a los pocos segundos"); oye(app("a", .5).dropLast(1) + ""","open":true},""" + app("b", .5).dropLast(1) + ""","open":true}"""); oye(app("a", .5)); val ya = PcData.apps().map { it.id }; oye(""); check(ya == listOf("a") && PcData.apps().none { it.id == "a" }, "si el ordenador sabe que se ha cerrado, se va al momento", ya); PcData.clear(); check(PcData.apps().isEmpty(), "al desconectar el ordenador, ninguna")
    check(PcData.all(JSONObject("""{"pages":[{},{"volumenes":true}]}""")) && !PcData.all(JSONObject("""{"pages":[{"volumenes":true,"folder":true},{"volumenes":"x"}]}""")), "solo se le piden todos al ordenador si hay una página de estas")
    // Cuánto suena cada uno: el que se calla se apaga a los pocos segundos; el que está en pausa, aunque el ordenador no sepa medirlo (Ubuntu).
    fun son(id: String, t: Long = System.nanoTime() / 1_000_000) = PcData.sound(JSONObject("""{"type":"volume","app":"$id","name":"${id.uppercase()}"}"""), t)
    fun mide(s: String?, t: Long = System.nanoTime() / 1_000_000) = PcData.hearLevels(s?.let { JSONObject(it) }, t)
    fun con(id: String, mas: String) = app(id, .5).dropLast(1) + ",$mas}"
    val CA = PcData.CALLADO; val NI = PcData.NI_IDEA; PcData.clear(); mide("""{"a":49}"""); oye(app("a", .5) + "," + con("b", "\"quiet\":true") + "," + con("c", "\"idle\":true,\"open\":true")); val m0 = System.nanoTime() / 1_000_000
    check(listOf(son("a"), son("b"), son("c"), son("x")) == listOf(NI, CA, CA, NI) && PcData.hushed() == setOf("b", "c"), "sin saber cuánto suenan, solo se apagan los que están en pausa", PcData.hushed())
    oye(app("a", .5) + "," + app("b", .5)); val m1 = son("b"); oye(app("a", .5) + "," + con("b", "\"quiet\":true")); check(m1 == NI && son("b") == NI && son("b", m0 + 5000) == CA, "al seguir, vuelve; y una pausa corta no lo apaga", listOf(m1, son("b"), son("b", m0 + 5000)))
    oye(app("a", .5) + "," + app("b", .5)); PcData.followLevels(true); mide("""{"a":49}""", m0); val n1 = listOf(son("a", m0 + 10), son("b", m0 + 10), son("b", m0 + 1600)); mide("{}", m0 + 2000); val n2 = listOf(son("a", m0 + 2010), son("a", m0 + 5900), son("a", m0 + 6100)); mide("""{"a":20}""", m0 + 9000)
    check(n1 == listOf(.49f, 0f, CA) && n2 == listOf(0f, 0f, CA) && son("a", m0 + 9010) == .2f && son("a", m0 + 60_000) == .2f, "el que se calla se apaga a los cuatro segundos, y al sonar vuelve en el momento", listOf(n1, n2))
    oye(app("a", .5) + "," + app("b", .5) + "," + app("d", .5)); check(son("d") == 0f && son("d", m0 + 60_000) == CA, "uno que acaba de llegar, igual"); mide(null); check(son("a") == NI && PcData.hushed(m0 + 60_000).isEmpty(), "si el ordenador ya no lo puede saber, no se queda con lo último"); mide("""{"a":20}"""); PcData.followLevels(false); mide("""{"a":90}"""); check(son("a") == NI, "ni con lo que llegue tarde")
    PcData.take(JSONObject("""{"t":"volumes","apps":[{"id":"musica","name":"Mi música","here":"com.musica","vol":0.5}]}""")); PcData.followLevels(true); mide("""{"com.musica":64}"""); check(PcData.sound(JSONObject("""{"type":"volume","app":"musica","name":"Mi música"}""")) == .64f, "una tecla hecha en otro ordenador también se mueve"); PcData.followLevels(false); PcData.clear()
    // El reloj sigue la zona horaria del móvil aunque se cambie con el panel abierto.
    val lo = Local(Ctx(File("teclas").apply { mkdirs() })); val dk = Deck.parse("""{"pages":[{"keys":[{"pos":0,"action":{"type":"clock"}}]}]}"""); val tz = java.util.TimeZone.getDefault()
    val h = listOf("GMT+1", "GMT+6").map { java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(it)); lo.states(dk)["0:0"]!!.icon!! }; java.util.TimeZone.setDefault(tz)
    check((h[1].take(2).toInt() - h[0].take(2).toInt() + 24) % 24 == 5, "el reloj sigue la zona horaria", h)
    val (l, e) = send("mac", "Hola 😀 y — fin"); check(e != null && "😀" in e && "—" in e && l.size == 2 * "Hola  y  fin".length, "avisa de lo que no se puede escribir", e)
    val t0 = System.nanoTime(); repeat(1000) { HidOut.hotkey("cmd+c"); while (inp.available() > 0) inp.read(ByteArray(4096)) }; println("  · atajo: ${(System.nanoTime() - t0) / 1000 / 1000} µs")
    /** Lo que se manda al ordenador: «modificadores+teclas», separado por espacios. */
    fun got(): String { Thread.sleep(40); val b = ByteArray(inp.available()); inp.read(b); return String(b).trim().lines().filter { it.startsWith("kbd ") }.joinToString(" ") { l -> l.substring(4).let { it.take(2) + "+" + it.substring(4).chunked(2).filter { k -> k != "00" }.joinToString(",") } } }
    HidOut.os = "mac"
    HidOut.hotkey("cmd++"); check(got() == "08+30 00+", "atajo con la tecla «+» (acercar)")
    HidOut.hotkey("ctrl+shift++"); HidOut.hotkey("+"); check(got() == "03+30 00+ 00+30 00+", "y con más teclas, o ella sola")
    HidOut.hold("f13", "a"); HidOut.hotkey("cmd+c"); HidOut.hold("ctrl+f14", "b"); HidOut.letGo("a"); HidOut.text("a"); HidOut.letGo("b"); HidOut.letGo("b")
    check(got() == "00+68 08+68,06 00+68 01+68,69 01+69 00+04 00+ 01+69 00+", "«mantener» sigue pulsada aunque se pulse o se escriba otra cosa")
    for ((o, w) in listOf("linux" to "00+34 00+ 00+34 00+ 02+34 00+ 02+34 00+", "windows" to "00+34 00+ 00+2c 00+ 02+34 00+ 00+2c 00+")) { HidOut.os = o; HidOut.text("´¨"); check(got() == w, "acentos sueltos en $o") }
    // Acciones
    val dir = File.createTempFile("sdm-local", "").apply { delete(); mkdirs() }; val local = Local(Ctx(dir)); val cfg = JSONObject("""{"ordenador":"mac"}""")
    fun run(a: String, key: String = "0:1", phase: String = "down"): String? { val q = java.util.concurrent.ArrayBlockingQueue<String>(1); local.run(JSONObject(a), cfg, phase, key) { q.offer(it ?: "") }; return q.poll(5, java.util.concurrent.TimeUnit.SECONDS) }
    check("atajo" in run("""{"type":"hotkey","keys":""}""").orEmpty(), "una tecla sin atajo lo dice"); got()
    // Dos teclas que mantienen el mismo atajo: al soltar una, sigue la otra
    val hk = """{"type":"hotkey","keys":"ctrl+f13","mac":"cmd+f13","hold":true}"""; run(hk, "0:1"); run(hk, "0:2"); got(); run(hk, "0:1", "up"); val g1 = got(); run(hk, "0:2", "up"); val g2 = got()
    check(g1 == "08+68" && g2 == "00+", "dos teclas mantienen el mismo atajo: soltar una no suelta la otra", "$g1 / $g2")
    // El móvil se da cuenta de qué ordenador es, o se cambia la tecla en el editor, mientras está pulsada
    run(hk); cfg.put("ordenador", "windows"); run(hk, phase = "up"); cfg.put("ordenador", "mac"); val g3 = got(); run(hk); run("""{"type":"hotkey","keys":""}""", phase = "up"); val g4 = got()
    check(g3 == "08+68 00+" && g4 == "08+68 00+", "si cambia el ordenador, o la tecla, mientras se mantiene, también se suelta", "$g3 / $g4")
    // Se suelta el cable con la tecla pulsada: al volver, lo mantenido no reaparece con lo siguiente
    run(hk); got(); HidOut.releaseAll(); Thread.sleep(60); got(); val e5 = run(hk, phase = "up"); run("""{"type":"hotkey","keys":"a"}"""); val g5 = got(); check(e5 == "" && g5 == "00+04 00+", "y si se suelta el cable, no se queda nada", "$e5 / $g5")
    run("""{"type":"multi","delay_ms":1,"actions":[{"type":"hotkey","keys":"f13","hold":true},{"type":"wait","ms":1},{"type":"hotkey","keys":"a"}]}"""); check(got() == "00+68 00+ 00+04 00+", "«Varias»: ningún paso se queda pulsado")
    fun deck(vararg k: String) = Deck.parse("""{"cols":5,"rows":3,"pages":[{"name":"A","keys":[${k.joinToString()}]}]}""")
    fun shows(d: Deck, key: String) = local.states(d)[key]?.icon
    run("""{"type":"counter","step":2}""", "0:3"); run("""{"type":"counter","id":"0:3","step":2}""", "0:3"); run("""{"type":"timer","id":"t1"}""", "0:4"); Thread.sleep(1100)
    check(shows(deck("""{"pos":3,"action":{"type":"counter"}}"""), "0:3") == "4", "contador")
    val d2 = deck("""{"pos":9,"action":{"type":"counter","id":"0:3"}}""", """{"pos":3,"action":{"type":"counter","id":"nuevo"}}""", """{"pos":8,"action":{"type":"timer","mode":"stopwatch","id":"t1"}}""")
    check(shows(d2, "0:9") == "4" && shows(d2, "0:3") == "0" && shows(d2, "0:8") == "00:01", "al mover la tecla no pierde la cuenta; una nueva en su sitio empieza de cero", local.states(d2))
    run("""{"type":"timer_reset","id":"t1"}""", "0:8"); check(shows(d2, "0:8") == "00:00", "mantener el temporizador lo reinicia"); check(Local(Ctx(dir)).counter("0:3") == 4, "los contadores sobreviven a un reinicio")
    val ts = (1..8).map { Thread { repeat(200) { local.run(JSONObject("""{"type":"counter","id":"z"}"""), cfg, "down", "0:0"); local.setCounter("y", it); local.counter("z") } }.apply { start() } }; ts.forEach { it.join() }; run("""{"type":"counter","id":"fin"}""")
    check(local.counter("z") == 1600 && Local(Ctx(dir)).counter("z") == 1600, "1600 pulsaciones a la vez: ninguna se pierde", local.counter("z"))
    check(Local.logic(JSONObject("""{"type":"hotkey","doble":{},"mantener":{}}""")) == 3 && Local.logic(JSONObject("""{"type":"timer"}""")) == 2 && Local.logic(JSONObject("""{"type":"hotkey","hold":true,"doble":{}}""")) == 0, "doble toque y mantener; no en las que ya se mantienen")
    // Alternar: cada toque, lo suyo; se recuerda al reiniciar, se ve encendida con su otro aspecto y, si algo falla, no cambia.
    val al = """{"type":"alterna","id":"al","delay_ms":1,"actions":[{"type":"hotkey","keys":"a"},{"type":"hotkey","keys":"b"}],"otras":[{"type":"hotkey","keys":"c"}]}"""; got()
    val dal = deck("""{"pos":2,"label":"Uno","color":"#112233","action":$al,"otra":{"label":"Dos","color":"#445566"}}""", """{"pos":3,"label":"No","action":{"type":"clock"},"otra":{"label":"x"}}""")
    fun alt() = local.states(dal)["0:2"]?.let { it.on && it.alt } == true
    val a0 = alt(); run(al); val v1 = got(); val a1 = alt(); val vive = Local(Ctx(dir)).states(dal)["0:2"]?.alt; run(al); val v2 = got(); val a2 = alt()
    check(!a0 && v1 == "00+04 00+ 00+05 00+" && a1 && vive == true && v2 == "00+06 00+" && !a2, "«Alternar»: un toque hace una cosa y el siguiente, la otra", listOf(a0, v1, a1, vive, v2, a2))
    val o2 = dal.pages[0].keys[0].other; check(o2?.label == "Dos" && o2.color == 0xFF445566.toInt() && o2.pos == 2 && dal.pages[0].keys[1].other == null, "con su otro aspecto; las demás, no", o2?.label)
    val mal = al.replace("\"b\"", "\"\""); val err = run(mal); got(); check("atajo" in err.orEmpty() && !alt(), "si algo falla, se queda como estaba", err)
    val vs = (1..2).map { val q = java.util.concurrent.CountDownLatch(1); local.run(JSONObject(al), cfg, "down", "0:2") { q.countDown() }; q }; vs.forEach { it.await(5, java.util.concurrent.TimeUnit.SECONDS) }; val v3 = got()
    check(v3 == "00+04 00+ 00+05 00+ 00+06 00+" && !alt(), "dos toques seguidos: uno detrás de otro", v3)
    check(Local.uses(JSONObject("""{"pages":[{"keys":[{"action":{"type":"alterna","otras":[{"type":"sound"}]}}]}]}""")) { it.optString("type") == "sound" } && Local.logic(JSONObject("""{"type":"alterna","doble":{}}""")) == 0, "sus dos listas cuentan como las demás")
    val f = Deck.parse("""{"pages":[{"name":"C","folder":true,"keys":[{"pos":0,"action":{"type":"folder","page":1}}]}]}"""); check(f.pages.size == 2 && f.pages[0].isFolder && !f.pages[1].isFolder, "si solo hay carpetas, la página «Inicio» va al final")
    if (bad > 0) System.exit(1)
}
// ---- El escritor del teclado (RootHid) con el ordenador en reposo, y al cerrarse la app. android/Os.java hace de teclado USB.
fun reposo() {
    val d = File.createTempFile("sdm-usb", "").apply { delete(); mkdirs() }; val state = File(d, "state").apply { writeText("configured\n") }; val k = File(d, "k").apply { writeText("") }.path; val m = File(d, "m").apply { writeText("") }.path
    val u = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null) as sun.misc.Unsafe
    val f = RootHid::class.java.getDeclaredField("udc"); Class.forName(RootHid::class.java.name); u.putObject(u.staticFieldBase(f), u.staticFieldOffset(f), d) // el USB del móvil, de mentira
    val said = StringBuffer(); val real = System.out; System.setOut(java.io.PrintStream(object : java.io.OutputStream() { override fun write(b: Int) { said.append(b.toChar()); real.write(b) } }, true)); fun usb() = said.lines().filter { it.startsWith("__USB__") }.joinToString("") { it.takeLast(1) }
    val o = java.io.PipedOutputStream(); System.setIn(java.io.PipedInputStream(o, 1 shl 16)); kotlin.concurrent.thread(isDaemon = true) { RootHid.main(arrayOf(k, m)) }; Thread.sleep(300)
    Thread.sleep(300); check(usb() == "1" && said.startsWith("READY"), "dice que hay un ordenador al otro lado del cable", usb())
    state.writeText("default\n"); Thread.sleep(120); state.writeText("configured\n"); Thread.sleep(700); check(usb() == "1", "si el USB se reinicia un instante, no da el cable por suelto", usb())
    fun send(s: String) { o.write(s.toByteArray()); o.flush() }
    send("media e900\ns 30\nmedia 0000\n"); Thread.sleep(200); check(android.system.Os.collect(m) == "e900 0000", "ordenador despierto: pulsar y soltar", android.system.Os.collect(m))
    android.system.Os.asleep = true; state.writeText("suspended\n"); send("media e900\ns 30\nmedia 0000\n"); Thread.sleep(2200); check(android.system.Os.collect(m) == "e900 0000", "en reposo no recoge nada")
    android.system.Os.asleep = false; state.writeText("configured\n"); Thread.sleep(700); check(android.system.Os.collect(m) == "e900 0000 e900 0000", "al despertar, la tecla no se queda pulsada", android.system.Os.collect(m))
    send("media ea00\ns 30\nmedia 0000\n"); Thread.sleep(200); check(android.system.Os.collect(m).endsWith("0000 ea00 0000"), "y las siguientes van bien", android.system.Os.collect(m))
    check(usb() == "1", "en reposo sigue enchufado", usb())
    state.writeText("not attached\n"); val t0 = System.nanoTime(); send("kbd 0000680000000000\n"); Thread.sleep(300); check(android.system.Os.collect(k) == "", "desenchufado: no se toca el USB")
    while (usb() == "1" && System.nanoTime() - t0 < 3e9) Thread.sleep(10); val off = (System.nanoTime() - t0) / 1_000_000; check(usb() == "10" && off < 900, "y lo dice enseguida (ms)", "$off · ${usb()}")
    state.writeText("configured\n"); Thread.sleep(400); check(usb() == "101", "al volver a enchufarlo, también", usb()); send("kbd 0000680000000000\n"); Thread.sleep(200)
    Runtime.getRuntime().addShutdownHook(Thread { check(android.system.Os.collect(k) == "0000680000000000 0000000000000000", "al cerrarse la app se suelta lo que estaba pulsado", android.system.Os.collect(k)); System.out.flush(); Runtime.getRuntime().halt(if (bad > 0) 1 else 0) })
    o.close(); Thread.sleep(3000)
}
fun obs() {
    setProp(HidOut, "netUp", true)
    val cfg = JSONObject("""{"obs":{"host":"127.0.0.3","port":4455,"password":"secreta"},"barra":true,"pages":[{"keys":[{"pos":0,"action":{"type":"obs","request":"ToggleInputMute","data":{"inputName":"Mic"}}},{"pos":1,"action":{"type":"obs","request":"ToggleRecord"}},{"pos":2,"action":{"type":"obs","request":"SetCurrentProgramScene","data":{"sceneName":"Juego"}}}]}]}""")
    Obs.deckCfg = cfg; val ch = java.util.concurrent.LinkedBlockingQueue<Long>(); Obs.onStates = { ch.add(System.nanoTime()) }
    fun wait(ms: Long, ok: () -> Boolean) { val t = System.nanoTime(); while (!ok() && System.nanoTime() - t < ms * 1_000_000) Thread.sleep(50) }
    // Conectado del todo: también la conexión que usan las teclas, que se abre un poco después.
    val keysC = Obs::class.java.getDeclaredField("main").apply { isAccessible = true }.get(Obs); val keysUp = keysC.javaClass.getMethod("getConnected").apply { isAccessible = true }
    fun up() = Obs.connected && Obs.bar != null && keysUp.invoke(keysC) == true
    Obs.startPolling(); wait(15_000) { Obs.connected && Obs.bar != null }; Thread.sleep(2500)
    check(Obs.connected, "conecta con contraseña", Obs.problem); check(Obs.bar != null, "barra de estado", Obs.bar?.fps); println("  estados: ${Obs.states}")
    ch.clear(); val lat = ArrayList<Long>()
    repeat(10) { val t = System.nanoTime(); Obs.request(cfg, "ToggleInputMute", JSONObject().put("inputName", "Mic"), true); Obs.poke(); val at = ch.poll(3, java.util.concurrent.TimeUnit.SECONDS); if (at != null) lat.add((at - t) / 1_000_000); Thread.sleep(250); ch.clear() }
    lat.sort(); check(lat.size == 10 && lat[5] < 60, "de pulsar a ver el micro silenciado (ms)", lat)
    // Cambio hecho en el propio OBS (no desde el móvil)
    val s = Socket("127.0.0.3", 4456); val t = System.nanoTime(); s.getOutputStream().write("escena\n".toByteArray()); val at = ch.poll(5, java.util.concurrent.TimeUnit.SECONDS)
    check(at != null && (at - t) / 1_000_000 < 150, "cambio hecho en OBS (ms)", at?.let { (it - t) / 1_000_000 }); println("  estados: ${Obs.states}")
    val a = s.getInputStream().bufferedReader(); fun ask(q: String): String { s.getOutputStream().write("$q\n".toByteArray()); return a.readLine() }
    val c0 = ask("cuenta").toInt(); Thread.sleep(6000); println("  · preguntas a OBS por segundo en reposo: ${(ask("cuenta").toInt() - c0) / 6.0}")
    // OBS empieza a grabar, pero tarda en contestar más de lo que espera el móvil: si se lo pidiera otra vez, la pararía
    ask("lento"); val g = try { Obs.request(cfg, "ToggleRecord", null, true); "contesta" } catch (e: Exception) { "${e.javaClass.simpleName}: ${e.message}" }
    check(ask("grabando") == "True" && g.startsWith("ObsError"), "si OBS tarda en contestar, no se le pide dos veces", g); Obs.request(cfg, "ToggleRecord", null, true)
    s.getOutputStream().write("cortar\n".toByteArray()); Thread.sleep(2500); val t2 = System.nanoTime(); val e = try { Obs.request(cfg, "ToggleRecord", null, true); "contesta" } catch (e: Exception) { e.message }; check(e != "contesta", "con OBS cerrado falla pronto (ms)", "${(System.nanoTime() - t2) / 1_000_000} · $e")
    check(Obs.states.isEmpty() && Obs.bar == null, "y no enseña datos viejos", Obs.states)
    s.getOutputStream().write("abrir\n".toByteArray()); wait(9000) { Obs.connected && Obs.bar != null }; check(Obs.connected && Obs.bar != null, "al volver a abrir OBS, conecta solo")
    // Pulsar para hablar: con OBS cerrado va con su atajo, y se suelta con él aunque OBS se abra mientras tanto
    val out = java.io.PipedOutputStream(); val inp = java.io.PipedInputStream(out, 1 shl 20); setProp(HidOut, "fast", out); setProp(HidOut, "ready", true); HidOut.os = "windows"
    val local = Local(Ctx(File.createTempFile("sdm-obs", "").apply { delete(); mkdirs() })); fun talk(phase: String, key: String = "0:0"): String? { val q = java.util.concurrent.ArrayBlockingQueue<String>(1); local.run(JSONObject("""{"type":"obs","request":"ToggleInputMute","ptt":true,"hotkey":"f13","data":{"inputName":"Mic"}}"""), JSONObject(cfg.toString()).put("ordenador", "windows"), phase, key) { q.offer(it ?: "") }; return q.poll(12, java.util.concurrent.TimeUnit.SECONDS) }
    fun keys(): String { Thread.sleep(40); val b = ByteArray(inp.available()); inp.read(b); return String(b).trim() }
    fun cut(on: Boolean) { s.getOutputStream().write(if (on) "cortar\n".toByteArray() else "abrir\n".toByteArray()); if (on) Thread.sleep(300) }
    wait(9000) { up() }; cut(true); wait(5000) { !Obs.connected }; talk("down"); val k1 = keys(); val t3 = System.nanoTime(); cut(false); wait(9000) { up() }; val back = (System.nanoTime() - t3) / 1_000_000; talk("up"); val k2 = keys()
    println("  · al volver a abrir OBS, las teclas van por el cable en $back ms")
    check(k1 == "kbd 0000680000000000" && k2 == "kbd 0000000000000000", "hablar con el atajo: si OBS se abre a mitad, no se queda pulsado", "$k1 / $k2")
    talk("down"); val m0 = ask("silenciado"); talk("up"); check(m0 == "False" && ask("silenciado") == "True" && keys() == "", "hablar por el cable: abre y cierra el micrófono", m0)
    talk("down"); talk("down", "0:1"); talk("up"); val m4 = ask("silenciado"); talk("up", "0:1"); check(m4 == "False" && ask("silenciado") == "True", "dos teclas del mismo micrófono: se cierra al soltar la última", m4)
    talk("down"); cut(true); val r1 = talk("up"); val m5 = ask("silenciado"); Thread.sleep(2500); cut(false); wait(9000) { ask("silenciado") == "True" }
    check("se cerrará" in r1.orEmpty() && m5 == "False" && ask("silenciado") == "True", "si OBS no está al soltar, lo dice y el micrófono se cierra en cuanto vuelve", "$r1 / $m5"); wait(9000) { up() }
    // El cable se suelta hablando con el atajo: lo mantenido se olvida, y la siguiente vez el micrófono se cierra igual
    cut(true); wait(5000) { !Obs.connected }; talk("down"); val k3 = keys(); HidOut.releaseAll(); cut(false); wait(9000) { up() }; keys(); talk("down"); val m6 = ask("silenciado"); talk("up"); val m7 = ask("silenciado")
    check(k3 == "kbd 0000680000000000" && m6 == "False" && m7 == "True", "si se suelta el cable mientras se habla, la siguiente vez el micrófono también se cierra", "$k3 / $m6 / $m7"); talk("up"); keys()
    // OBS se queda colgado justo al empezar a hablar: abre el micrófono, pero no lo confirma. Al soltar hay que cerrarlo igual
    ask("callado"); val r2 = talk("down"); val m8 = ask("silenciado"); val k4 = keys(); val r3 = talk("up"); val k5 = keys(); ask("callado"); wait(12000) { ask("silenciado") == "True" }
    check(m8 == "False" && k4.endsWith("kbd 0000680000000000") && k5.endsWith("kbd 0000000000000000") && ask("silenciado") == "True", "si OBS abre el micrófono sin confirmarlo, al soltar también se cierra", "$r2 / $m8 / $k4 / $r3 / $k5"); wait(9000) { up() }
    // Contraseña mal, o sin poner: se dice y no se acribilla a OBS con intentos
    fun with(pw: String): String? { val c = JSONObject(cfg.toString()).apply { getJSONObject("obs").put("password", pw) }; Obs.deckCfg = c; var r: String? = null
        for (i in 1..10) { Obs.kick(); Thread.sleep(300); r = try { Obs.request(c, "GetVersion", null, false); null } catch (e: Exception) { e.message }; if ((r == null) == (pw == "secreta")) break }; return r }
    val m1 = with("otra"); val m2 = with(""); val k0 = ask("conexiones").toInt(); Thread.sleep(7000); val k = ask("conexiones").toInt() - k0
    check("no acepta la contraseña" in m1.orEmpty() && "pide contraseña" in m2.orEmpty(), "contraseña mal o sin poner: lo dice", "$m1 / $m2"); check(k <= 3, "y no insiste sin parar (conexiones en 7 s)", k)
    val m3 = with("secreta"); wait(5000) { Obs.connected && Obs.bar != null }; check(m3 == null && Obs.bar != null, "al corregirla, conecta", m3); if (bad > 0) System.exit(1)
}
// ---- Lo que ayuda en directo: mezclador, emergencia, textos en la pantalla, cuenta atrás y avisos
fun directo() {
    setProp(HidOut, "netUp", true)
    fun key(pos: Int, a: String) = """{"pos":$pos,"action":$a}"""
    val cfg = JSONObject("""{"obs":{"host":"127.0.0.4","port":4455,"password":"secreta"},"pages":[{"keys":[${listOf(
        key(0, """{"type":"obs","request":"VolumeSlider","data":{"inputName":"Mic"}}"""), key(1, """{"type":"obs","request":"Panic","data":{"sceneName":"Pausa"}}"""),
        key(2, """{"type":"counter","id":"c","step":1,"obs_text":"Rotulo","obs_antes":"Muertes: "}"""),
        key(3, """{"type":"timer","mode":"countdown","id":"t","seconds":2,"obs_text":"Tiempo","fin":{"type":"obs","request":"SetCurrentProgramScene","data":{"sceneName":"Juego"}}}""")).joinToString()}]}]}""")
    fun wait(ms: Long, ok: () -> Boolean): Boolean { val t = System.nanoTime(); while (!ok() && System.nanoTime() - t < ms * 1_000_000) Thread.sleep(20); return ok() }
    val s = Socket("127.0.0.4", 4456); val a = s.getInputStream().bufferedReader(); fun ask(q: String): String { s.getOutputStream().write("$q\n".toByteArray()); return a.readLine() }; fun say(n: String) = ask("dime $n")
    val local = Local(Ctx(File.createTempFile("sdm-dir", "").apply { delete(); mkdirs() })); val acts = cfg.getJSONArray("pages").getJSONObject(0).getJSONArray("keys")
    fun run(a: JSONObject, key: String): String? { val q = java.util.concurrent.ArrayBlockingQueue<String>(1); local.run(a, cfg, "down", key) { q.offer(it ?: "") }; return q.poll(8, java.util.concurrent.TimeUnit.SECONDS) }
    fun tap(i: Int) = run(acts.getJSONObject(i).getJSONObject("action"), "0:$i")
    Obs.deckCfg = cfg; Obs.startPolling(); wait(15_000) { Obs.connected && Obs.states["0:0"] != null }
    // Mezclador
    val st = Obs.states["0:0"]; check(st != null && Math.abs(st.vol - 0.5f) < 0.01 && !st.off, "mezclador: enseña el volumen que hay en OBS", st)
    for (i in 1..400) local.volume(cfg, "Mic", i / 400f); check(wait(1500) { say("vol") == "1" || say("vol") == "1.0" }, "arrastrando deprisa, queda lo último", say("vol"))
    check(wait(1500) { Obs.states["0:0"]?.vol == 1f }, "y la tecla lo enseña", Obs.states["0:0"]); tap(0); check(say("mute") == "true" && wait(1500) { Obs.states["0:0"]?.off == true }, "un toque lo silencia", Obs.states["0:0"]); tap(0)
    // Emergencia
    val e1 = tap(1); check(e1 == "" && say("mute") == "true" && say("mute2") == "true" && say("scene") == "\"Pausa\"", "emergencia: micros cerrados y escena de pausa", "$e1 ${say("mute")} ${say("scene")}"); check(wait(1500) { Obs.states["0:1"]?.on == true }, "y la tecla queda encendida")
    val e2 = tap(1); check(e2 == "" && say("mute") == "false" && say("mute2") == "true" && say("scene") == "\"Otra\"", "otro toque: abre solo el que estaba abierto y vuelve a la escena", "$e2 ${say("mute")} ${say("mute2")} ${say("scene")}")
    tap(1); ask("cuenta"); Obs.request(cfg, "SetCurrentProgramScene", JSONObject().put("sceneName", "Charla")); tap(1); check(say("scene") == "\"Charla\"" && say("mute") == "false", "si se cambia de escena a mano, se queda esa", say("scene"))
    // Textos
    run(JSONObject("""{"type":"obs","request":"CreateText","data":{"inputName":"Tiempo","text":"x"}}"""), "0:9"); check(say("kind") == "\"text_ft2_source_v2@Charla\"", "crea un texto en la escena que se ve", say("kind"))
    local.startScreen(); check(wait(3000) { "Muertes: 0" in say("textos") && "00:02" in say("textos") }, "los textos de OBS dicen lo del contador y lo de la cuenta atrás", say("textos"))
    val t = System.nanoTime(); tap(2); check(wait(1000) { "Muertes: 1" in say("textos") }, "al tocar el contador, cambia en OBS (ms)", (System.nanoTime() - t) / 1_000_000)
    tap(3); check(wait(4000) { say("scene") == "\"Juego\"" } && wait(500) { "00:00" in say("textos") }, "al llegar a cero, cambia de escena", "${say("scene")} ${say("textos")}")
    Obs.request(cfg, "SetCurrentProgramScene", JSONObject().put("sceneName", "Otra")); Thread.sleep(900); check(say("scene") == "\"Otra\"", "pero solo una vez")
    run(JSONObject("""{"type":"timer_reset","id":"t"}"""), "0:3"); check(wait(1000) { "00:02" in say("textos") }, "al reiniciarla, el texto vuelve al principio", say("textos")); tap(3); check(wait(4000) { say("scene") == "\"Juego\"" }, "y la siguiente vez cambia otra vez")
    s.getOutputStream().write("cortar\n".toByteArray()); check(wait(6000) { !Obs.connected && Obs.bar == null }, "al cerrar OBS, el móvil se entera solo"); tap(2); s.getOutputStream().write("abrir\n".toByteArray()); check(wait(9000) { "Muertes: 2" in say("textos") }, "lo contado con OBS cerrado se pone al abrirlo", say("textos"))
    // Avisos
    ask("directo mal"); check(wait(6000) { Obs.alert == Avisos.DROPS }, "avisa si se pierden fotogramas", Obs.alert); ask("directo no"); check(wait(3000) { Obs.alert == null }, "y al terminar el directo se quita", Obs.alert)
    fun live(n: Int, f: (Int) -> List<Any?>): List<String?> { val w = Avisos(); return (0 until n).map { i -> val (d, k, c, m) = f(i); w.step(i * 1000L, true, (d as Int).toLong(), i * 60L, k as Int, c as Double, m as Boolean?) } }
    check(live(120) { listOf(it / 20, 6000, 0.0, false) }.all { it == null }, "sin avisos en un directo normal")
    val mu = live(30) { listOf(0, 6000, 0.0, it >= 5) }; check(mu.indexOfFirst { it != null } == 15 && mu.last() == Avisos.MUTED, "micro silenciado: avisa a los 10 s", mu.indexOfFirst { it != null }); check(live(60) { listOf(0, 6000, 0.0, it % 9 < 8) }.all { it == null }, "silenciarlo un momento, no")
    val sl = live(60) { listOf(0, if (it < 40) 6000 else 1500, if (it < 40) 0.0 else 0.6, false) }; check(sl.indexOfFirst { it != null } == 44 && sl.last() == Avisos.SLOW, "conexión que no da: avisa a los 4 s", sl.indexOfFirst { it != null })
    check(live(60) { listOf(0, if (it < 40) 6000 else 2500, 0.0, false) }.all { it == null }, "una escena quieta gasta menos: no es un problema"); if (bad > 0) System.exit(1)
    System.exit(0)
}
// ---- Todo junto: el código del móvil en 192.168.77.1 y la app de verdad al otro lado
fun junto() {
    setProp(HidOut, "netUp", true); Diag.init(Ctx(File("junto").apply { mkdirs() }))
    val snd = File("junto/sonidos").apply { mkdirs() }; File(snd, "a.wav").writeBytes(ByteArray(5000)); 
    val cfg = JSONObject("""{"obs":{"host":"localhost","port":4455,"password":"secreta"},"barra":true,"pages":[{"keys":[{"pos":0,"action":{"type":"obs","request":"ToggleInputMute","data":{"inputName":"Mic"}}},{"pos":2,"action":{"type":"sound","file":"sonidos/a.wav"}}]}]}""")
    val local = Local(Ctx(File("junto"))); AgentLink.sounds = { local.soundFiles(cfg) }
    EditorServer(Ctx(File("junto")), object : EditorServer.Api { override fun config() = cfg.toString(); override fun saved() = 0L; override fun saveConfig(json: JSONObject): String? = null; override fun status() = JSONObject(); override fun test(a: JSONObject): String? = null; override fun obs() = JSONObject(); override fun setCounter(id: String, value: Int) {}; override fun update(json: JSONObject) {}; override fun pc(what: String) = AgentLink.request(JSONObject().put("t", what), 5000) ?: JSONObject(); override fun wifi() = JSONObject() }).start()
    AgentLink.start(); val t0 = System.nanoTime(); while (!AgentLink.connected && System.nanoTime() - t0 < 15e9) Thread.sleep(20)
    check(AgentLink.connected, "la app conecta con el móvil", "${AgentLink.os} ${(System.nanoTime() - t0) / 1_000_000} ms"); check(HostDetect.host == "linux", "y dice qué ordenador es", HostDetect.host)
    Obs.deckCfg = cfg; Obs.startPolling(); Thread.sleep(5000)
    check(Obs.connected && Obs.bar != null, "OBS a través de la app (el móvil no llega directamente)", Obs.problem)
    val ch = java.util.concurrent.LinkedBlockingQueue<Long>(); Obs.onStates = { ch.add(System.nanoTime()) }; val lat = ArrayList<Long>(); Thread.sleep(500); ch.clear()
    repeat(10) { val t = System.nanoTime(); Obs.request(cfg, "ToggleInputMute", JSONObject().put("inputName", "Mic"), true); Obs.poke(); ch.poll(3, java.util.concurrent.TimeUnit.SECONDS)?.let { lat.add((it - t) / 1_000_000) }; Thread.sleep(250); ch.clear() }
    lat.sort(); check(lat.size == 10 && lat[5] < 60, "de pulsar a verlo (ms)", lat)
    check((AgentLink.request(JSONObject().put("t", "apps"))?.optJSONArray("apps")?.length() ?: 0) > 0, "lista de aplicaciones")
    AgentLink.setFollow(PcData.wanted(JSONObject("""{"pages":[{"keys":[{"action":{"type":"system","op":"cpu"}},{"action":{"type":"system","op":"lock"}}]}]}"""))); for (i in 0 until 80) { if (PcData.state("cpu") != null) break; Thread.sleep(50) }
    check(PcData.state("cpu")?.icon?.endsWith(" %") == true && PcData.state("song") == null, "la tecla del procesador enseña su uso", PcData.state("cpu")); AgentLink.setFollow(emptySet())
    // El volumen de un programa: «musica» está sonando en el ordenador (la pone pruebas.sh).
    val mus = JSONObject("""{"type":"volume","app":"musica","name":"Mi música"}"""); val vcfg = JSONObject("""{"pages":[{"keys":[{"pos":0,"action":$mus},{"pos":1,"action":{"type":"volume","app":"spotify","name":"Spotify"}},{"pos":2,"action":{"type":"volume","app":""}}]}]}"""); val vd = Deck.parse(vcfg.toString())
    fun pwait(ms: Int = 3000, ok: () -> Boolean): Boolean { repeat(ms / 20) { if (ok()) return true; Thread.sleep(20) }; return ok() }; fun vs() = local.states(vd)["0:0"]
    fun toca(a: JSONObject): String? { val q = java.util.concurrent.ArrayBlockingQueue<String>(1); local.run(a, vcfg, "down", "0:0") { q.offer(it ?: "") }; return q.poll(8, java.util.concurrent.TimeUnit.SECONDS) }
    AgentLink.setFollow(emptySet(), PcData.programs(vcfg)); check(PcData.programs(vcfg).size == 2 && pwait { vs()?.vol == 1f } && local.states(vd)["0:1"] == null, "volumen de un programa: la tecla enseña dónde está, y la del que no suena es normal", vs())
    val tv = System.nanoTime(); for (i in 1..400) local.slide(vcfg, mus, i / 400f * 0.3f) { }; check(pwait { Math.abs((vs()?.vol ?: 0f) - 0.3f) < 0.001f }, "arrastrando deprisa, queda lo último", vs()); println("  · en verse: ${(System.nanoTime() - tv) / 1_000_000} ms")
    val e1 = toca(mus); check(e1 == "" && pwait { vs()?.off == true && vs()?.label == "Silenciado" }, "un toque lo silencia", vs()); toca(mus); check(pwait { vs()?.off == false && Math.abs(vs()!!.vol - 0.3f) < 0.001f }, "y otro lo devuelve donde estaba", vs())
    val e2 = toca(JSONObject("""{"type":"volume","app":"spotify","name":"Spotify"}""")); val e3 = toca(JSONObject("""{"type":"volume","app":""}""")); check("«Spotify» no está abierto" in e2.orEmpty() && "elígelo" in e3.orEmpty(), "si no está abierto, o no se ha elegido, lo dice", listOf(e2, e3)); val e4 = java.util.concurrent.ArrayBlockingQueue<String>(1); local.slide(vcfg, JSONObject("""{"type":"volume","app":"spotify","name":"Spotify"}"""), .5f) { e4.offer(it) }; check("no está abierto" in e4.poll(8, java.util.concurrent.TimeUnit.SECONDS).orEmpty(), "también al arrastrar")
    // La página que se llena sola: el ordenador cuenta los que suenan sin haber elegido ninguno.
    val pcfg = JSONObject("""{"pages":[{"id":"v","volumenes":true,"keys":[]}]}"""); val pd = Deck.parse(pcfg.toString()); val po = VolumePages(); AgentLink.setFollow(emptySet()); PcData.clear(); AgentLink.setFollow(PcData.wanted(pcfg), PcData.programs(pcfg), PcData.all(pcfg))
    fun mia() = PcData.apps().filter { it.id == "musica" } // también salen los que haya abiertos, como el navegador de las otras pruebas
    check(AgentLink.knows("volumenes") && pwait { mia().size == 1 }, "página de volúmenes: sale el programa que suena", PcData.apps().map { it.id }); val pf = po.fill(pd, mia()); val pk = pf.pages[0].keys.first()
    check(pk.label == "Musica" && local.states(pf)["0:0"]?.icon == "30 %", "con su nombre y su volumen", listOf(pk.label, local.states(pf)["0:0"])); local.slide(pcfg, pk.action!!, .6f) { }; check(pwait { local.states(pf)["0:0"]?.icon == "60 %" }, "y al arrastrar, cambia", local.states(pf)["0:0"])
    AgentLink.setFollow(emptySet()); check(Local.logic(JSONObject("""{"type":"volume","doble":{}}""")) == 0, "y no tiene doble toque, como el mezclador")
    // Copias de seguridad: una al conectar, otra al cambiar algo (ninguna si no ha cambiado nada) y se leen enteras, aunque sean grandes.
    fun copies() = AgentLink.request(JSONObject().put("t", "backups"))?.optJSONArray("copias")?.let { l -> (0 until l.length()).map { l.getJSONObject(it).getString("name") } } ?: emptyList()
    val one = copies(); Thread.sleep(1100); AgentLink.backup(); Thread.sleep(700); val idem = copies(); cfg.put("fotos", JSONObject().put("f", "data:image/png;base64," + "A".repeat(1_400_000))); Thread.sleep(400); AgentLink.backup(); Thread.sleep(1500); val two = copies()
    check(AgentLink.knows("copias") && one.size == 1 && idem == one && two.size == 2 && two[1] == one[0], "copias de seguridad en el ordenador: al conectar y al cambiar algo", two)
    check(two.isNotEmpty() && AgentLink.backupRead(two[0]).toString() == cfg.toString() && !AgentLink.backupRead(one[0]).has("fotos") && try { AgentLink.backupRead("../sdm"); false } catch (e: Exception) { "no existe" in e.message!! }, "y se recuperan enteras (la grande, de ${cfg.toString().length / 1024} KB)"); cfg.remove("fotos")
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
    // Se quita el cable: ni la conexión con la app ni las de OBS se enteran solas. La red de verdad se corta, y vuelve 3 s después
    fun red(on: Boolean) { for (c in listOf("INPUT", "OUTPUT")) ProcessBuilder("iptables", if (on) "-D" else "-I", c, "-j", "DROP").inheritIO().start().waitFor() }
    fun ms(max: Long, f: () -> Boolean): Long { val t = System.nanoTime(); while (!f() && System.nanoTime() - t < max * 1_000_000) Thread.sleep(5); return (System.nanoTime() - t) / 1_000_000 }
    fun host(on: Boolean) = HidOut::class.java.getDeclaredMethod("hostIs", java.lang.Boolean::class.java).apply { isAccessible = true }.invoke(HidOut, on)
    var told = 0; HidOut.onHost = { told++; if (HidOut.host == true) Obs.poke() else { AgentLink.drop(); Obs.drop() } }; host(true); red(false); Thread.sleep(1500); val still = AgentLink.connected && Obs.connected; host(false)
    val gone = ms(5000) { !AgentLink.connected && !Obs.connected && Obs.bar == null && Obs.states.isEmpty() }; check(still && gone < 300, "al quitar el cable, el móvil lo sabe todo al momento (ms)", "$gone, aviso $told")
    val t4 = System.nanoTime(); val no = try { Obs.request(cfg, "GetVersion", null, false); "contesta" } catch (e: Exception) { e.message }; check("no está conectado al ordenador" in no.orEmpty() && System.nanoTime() - t4 < 1e8, "una tecla de OBS sin cable falla ya, y dice por qué", no)
    Thread.sleep(1500); check(!Obs.connected && Obs.bar == null, "y no vuelve a darlo por conectado"); red(true); host(true); val back = ms(40_000) { AgentLink.connected && Obs.connected && Obs.bar != null }; check(back < 40_000, "al volver a enchufarlo, conecta solo (ms)", back)
    // Un ordenador de mentira que sabe decir cuánto suena cada programa (el de Linux, no): se le pide solo con alguna barra a la vista. A la app de verdad se le corta el paso.
    ProcessBuilder("iptables", "-I", "INPUT", "-i", "sdm1", "-j", "DROP").inheritIO().start().waitFor(); check(!AgentLink.knows("niveles"), "en Linux no se le pide lo que no sabe"); PcData.clear(); AgentLink.setLevels(true); var moved = 0; AgentLink.onLevels = { moved++ }
    val pc = java.net.Socket("192.168.77.1", AgentLink.PORT); val said = java.util.concurrent.LinkedBlockingQueue<String>(); kotlin.concurrent.thread(isDaemon = true) { try { pc.getInputStream().bufferedReader().forEachLine { said.add(it) } } catch (_: Exception) {} }; fun pc(s: String) = pc.getOutputStream().write((s + "\n").toByteArray())
    fun dice(on: Boolean) = ms(3000) { said.any { it.contains("\"levels\"") && JSONObject(it).optBoolean("on") == on } } < 3000
    pc("""{"t":"hello","os":"mac","version":"0","build":1,"can":["volumen","volumenes","niveles"]}"""); val pide = dice(true); val sonido = JSONObject("""{"type":"volume","app":"a","name":"A"}""")
    pc("""{"t":"volumes","apps":[],"all":[{"id":"a","name":"A","vol":0.5,"muted":false,"open":true}]}"""); pc("""{"t":"levels","l":{"a":36}}"""); check(pide && ms(2000) { PcData.sound(sonido) == .36f } < 2000 && moved > 0, "con una barra a la vista, pide cuánto suena cada uno y lo enseña", PcData.sound(sonido))
    AgentLink.setLevels(false); val para = dice(false); pc("""{"t":"levels","l":{"a":90}}"""); Thread.sleep(200); check(para && PcData.sound(sonido) == PcData.NI_IDEA, "al dejar de verla, deja de pedirlo")
    // En el hilo de la pantalla, Android no deja usar la red (se cortaba la conexión): lo que se pide desde allí no la puede tocar, ni esperarla si va lenta.
    val cerrojo = AgentLink::class.java.getDeclaredField("lock").apply { isAccessible = true }.get(AgentLink); val libre = java.util.concurrent.CountDownLatch(1); val cogido = java.util.concurrent.CountDownLatch(1); kotlin.concurrent.thread(isDaemon = true) { synchronized(cerrojo) { cogido.countDown(); libre.await(3, java.util.concurrent.TimeUnit.SECONDS) } }; cogido.await()
    said.clear(); val espera = ms(5000) { AgentLink.setLevels(true); AgentLink.setWatch(listOf("x")); AgentLink.setFollow(setOf("stats")); true }; libre.countDown(); check(espera < 200 && dice(true) && ms(2000) { said.any { "\"stats\"" in it } && said.any { "\"x\"" in it } } < 2000, "lo que se pide desde la pantalla no espera a la red (ms)", espera); pc.close()
    ProcessBuilder("iptables", "-D", "INPUT", "-i", "sdm1", "-j", "DROP").inheritIO().start().waitFor()
    println(File("junto/sdm.log").readText().lines().takeLast(16).joinToString("\n") { "    $it" }); if (bad > 0) System.exit(1)
}
