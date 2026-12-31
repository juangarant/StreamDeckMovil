package org.sdm.panel

import android.content.Context
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * El editor vive en el propio móvil: un servidor web mínimo en el puerto 7880 (desde el móvil y por el cable)
 * que sirve el editor y guarda la configuración en el móvil.
 */
class EditorServer(private val ctx: Context, private val api: Api) {
    interface Api {
        fun config(): String
        /** Número de la configuración que hay (su «saved»): cambia cada vez que se guarda. */
        fun saved(): Long
        /** Guarda y aplica la configuración nueva; devuelve un error o null. */
        fun saveConfig(json: JSONObject): String?
        fun status(): JSONObject
        /** Prueba una acción y espera el resultado (error o null). */
        fun test(a: JSONObject): String?
        fun obs(): JSONObject
        /** Los programas que salen en el directo por su cuenta: {"action":"add"|"remove"|"off"|…}, y contesta cómo queda. */
        fun directo(m: JSONObject): JSONObject = JSONObject()
        /** Los volúmenes de ahora, para un ambiente que tiene guardados estos: {"vols":[…]}, y contesta igual. */
        fun mood(m: JSONObject): JSONObject = JSONObject()
        fun setCounter(id: String, value: Int)
        /** Se ha subido un sonido nuevo. */
        fun soundsChanged() {}
        /** {"action":"check"} busca versión nueva; {"action":"install"} la instala. */
        fun update(json: JSONObject)
        /** Pregunta a SDM Escritorio (la app del ordenador): «apps», «recent», «outputs» o «backups». */
        fun pc(what: String): JSONObject
        /** {"action":"login","client":…} empieza a entrar en Twitch; {"action":"logout"} olvida la cuenta. */
        fun twitch(json: JSONObject) {}
        /** Categorías de Twitch que se llaman así o, con «», el título y la categoría que tiene ahora el canal. */
        fun twitchAsk(q: String): JSONObject = JSONObject()
        /** El icono (PNG; null: no tiene) de una aplicación del ordenador o de un programa que está sonando, y el color de su tecla («#1DB954»). */
        fun icon(app: String, name: String, sound: Boolean): Pair<ByteArray?, String> = null to "#2A2F3A"
        /** Una copia de seguridad guardada en el ordenador: la configuración, o {"error":…}. */
        fun backup(name: String): JSONObject = JSONObject()
        /** Redes wifi cercanas y guardadas (tarda unos segundos). */
        fun wifi(): JSONObject
    }

    companion object {
        const val PORT = 7880
        /** Las obras de los fondos, y sus muestras. */
        private val ART = Regex("/obras/[a-z]{1,24}(-mini)?\\.webp")
        private const val MAX_BODY = 25 * 1024 * 1024
        /** Tope de conexiones a la vez: un navegador usa 6; más es que algo va mal. */
        private val slots = java.util.concurrent.Semaphore(32)
    }

    /** El editor, ya leído, y la política que solo deja ejecutar su propio código (nada añadido desde fuera). */
    private val page: Pair<ByteArray, String> by lazy {
        val b = ctx.assets.open("editor.html").use { it.readBytes() }
        val t = String(b, Charsets.UTF_8)
        val code = t.substring(t.indexOf("<script>") + 8, t.lastIndexOf("</script>")).replace("\r\n", "\n")
        val hash = android.util.Base64.encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(code.toByteArray()), android.util.Base64.NO_WRAP)
        b to "default-src 'none'; script-src 'self' 'sha256-$hash'; style-src 'unsafe-inline'; img-src 'self' data: blob:; " +
            "font-src 'self'; connect-src 'self'; media-src 'self' blob:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
    }
    private val servers = java.util.concurrent.CopyOnWriteArrayList<ServerSocket>()
    @Volatile private var running = true

    /**
     * Escucha en el propio móvil (127.0.0.1, para el editor del móvil) y en la red del cable
     * (192.168.77.1, para abrir el editor desde el navegador del ordenador). Nunca en el wifi.
     * Si la dirección aún no existe o el puerto está ocupado, se reintenta cada medio segundo.
     */
    fun start() {
        listen("127.0.0.1")
        listen("192.168.77.1")
    }

    private fun listen(addr: String) {
        thread(name = "sdm-editor-$addr", isDaemon = true) {
            while (running) {
                try {
                    ServerSocket().use { s ->
                        s.reuseAddress = true
                        s.bind(java.net.InetSocketAddress(InetAddress.getByName(addr), PORT), 16)
                        servers.add(s)
                        try {
                            while (running) {
                                val c = s.accept()
                                // Escuchar en 192.168.77.1 no basta: Android también aceptaría a alguien del
                                // mismo wifi que mandase ahí sus paquetes. Solo se atiende a la red del cable.
                                if (addr != "127.0.0.1" && c.inetAddress.hostAddress?.startsWith("192.168.77.") != true) { c.close(); continue }
                                if (!slots.tryAcquire()) { c.close(); continue }
                                thread(name = "sdm-editor", isDaemon = true) {
                                    // Throwable: ni un contenido imposible (miles de corchetes, sin memoria) puede cerrar el panel.
                                    try { handle(c) } catch (_: Throwable) {} finally {
                                        slots.release()
                                        try { c.close() } catch (_: Exception) {}
                                    }
                                }
                            }
                        } finally { servers.remove(s) }
                    }
                } catch (_: Exception) {
                    if (running) Thread.sleep(if (addr == "127.0.0.1") 500 else 2000)
                }
            }
        }
    }

    fun stop() { running = false; for (s in servers) try { s.close() } catch (_: Exception) {} }

    private fun readLine(i: InputStream): String {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = i.read()
            if (c < 0 || c == '\n'.code) break
            if (c != '\r'.code) b.write(c)
            if (b.size() > 16 * 1024) throw IllegalStateException("cabecera demasiado larga")
        }
        return b.toString("UTF-8")
    }

    private fun handle(sock: Socket) {
        sock.soTimeout = 15000
        sock.tcpNoDelay = true
        val inp = BufferedInputStream(sock.getInputStream())
        val req = readLine(inp).split(" ")
        if (req.size < 2) return
        val method = req[0]
        val path = req[1].substringBefore("?")
        val headers = HashMap<String, String>()
        while (true) {
            val l = readLine(inp)
            if (l.isEmpty()) break
            if (headers.size > 100) return
            val i = l.indexOf(':')
            if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
        }
        // Solo la propia página del editor (protege de webs que intenten cambiar tus teclas).
        val host = headers["host"] ?: ""
        if (host !in setOf("127.0.0.1:$PORT", "localhost:$PORT", "192.168.77.1:$PORT", "192.168.77.1")) return reply(sock, 403, json("error", "host"))
        if (method != "GET" && headers["x-sdm"] != "1") return reply(sock, 403, json("error", "origen"))
        // El navegador dice si la petición la hace otra web: solo se le deja abrir el editor (seguir un enlace).
        val site = headers["sec-fetch-site"] ?: "none"
        if (site != "same-origin" && site != "none" && !(path == "/" && headers["sec-fetch-mode"] == "navigate")) return reply(sock, 403, json("error", "origen"))

        // El contenido se lee después de comprobar quién lo manda.
        val len = (headers["content-length"] ?: "0").toLongOrNull() ?: -1
        if (len > MAX_BODY) return reply(sock, 413, json("error", "El archivo es demasiado grande (máx. 25 MB)"))
        if (len < 0) return reply(sock, 400, json("error", "tamaño"))
        val body = ByteArray(len.toInt())
        var n = 0
        while (n < body.size) { val r = inp.read(body, n, body.size - n); if (r < 0) return; n += r } // cortada a mitad: no vale

        when {
            method == "GET" && (path == "/" || path == "/index.html") ->
                reply(sock, 200, page.first, "text/html; charset=utf-8", page.second)
            method == "GET" && path.startsWith("/sonidos/") -> {
                // OBS descarga de aquí los sonidos para reproducirlos (Obs.playSound), y se presenta como «Lavf».
                if (headers["user-agent"].orEmpty().startsWith("Lavf") && !Obs.wantsSound(req[1].substringAfter("?", ""))) return reply(sock, 404, json("error", "ya no suena"))
                val name = java.net.URLDecoder.decode(path.removePrefix("/sonidos/"), "UTF-8").substringAfterLast('/')
                val f = java.io.File(ctx.filesDir, "sonidos/$name")
                if (!f.isFile) reply(sock, 404, json("error", "no existe"))
                else reply(sock, 200, f.readBytes(), when (f.extension.lowercase()) { "mp3" -> "audio/mpeg"; "wav" -> "audio/wav"; "ogg" -> "audio/ogg"; "m4a" -> "audio/mp4"; else -> "application/octet-stream" })
            }
            method == "GET" && path == "/jsqr.js" ->
                reply(sock, 200, ctx.assets.open("jsQR.min.js").use { it.readBytes() }, "application/javascript")
            method == "GET" && (path == "/letra.ttf" || Skin.FONTS.any { path == "/letra-$it.ttf" }) ->
                reply(sock, 200, ctx.assets.open(path.drop(1)).use { it.readBytes() }, "font/ttf")
            method == "GET" && ART.matches(path) -> {
                val b = try { ctx.assets.open(path.drop(1)).use { it.readBytes() } } catch (_: java.io.IOException) { null }
                if (b == null) reply(sock, 404, json("error", "no existe")) else reply(sock, 200, b, "image/webp")
            }
            method == "GET" && path == "/api/config" -> reply(sock, 200, api.config().toByteArray())
            method == "GET" && path == "/api/status" -> reply(sock, 200, api.status().toString().toByteArray())
            method == "GET" && path == "/api/obs" -> reply(sock, 200, api.obs().toString().toByteArray())
            method == "PUT" && path == "/api/config" -> {
                val (code, r) = try { save(headers["x-sdm-base"], JSONObject(String(body, Charsets.UTF_8))) } catch (e: Exception) { 400 to JSONObject().put("error", e.message ?: "formato") }
                reply(sock, code, r.toString().toByteArray())
            }
            method == "POST" && path == "/api/test" -> {
                val err = try { api.test(JSONObject(String(body, Charsets.UTF_8))) } catch (e: Exception) { e.message }
                reply(sock, 200, (if (err == null) JSONObject().put("ok", true) else JSONObject().put("error", err)).toString().toByteArray())
            }
            method == "POST" && path == "/api/directo" ->
                reply(sock, 200, (try { api.directo(JSONObject(String(body, Charsets.UTF_8).ifBlank { "{}" })) } catch (e: Exception) { JSONObject().put("error", e.message ?: "OBS no responde") }).toString().toByteArray())
            method == "POST" && path == "/api/ambiente" ->
                reply(sock, 200, (try { api.mood(JSONObject(String(body, Charsets.UTF_8).ifBlank { "{}" })) } catch (e: Exception) { JSONObject().put("error", e.message ?: "SDM Escritorio no responde") }).toString().toByteArray())
            method == "POST" && path == "/api/counter" -> {
                val o = JSONObject(String(body, Charsets.UTF_8))
                api.setCounter(o.optString("id"), o.optInt("value", 0))
                reply(sock, 200, json("ok", true))
            }
            method == "GET" && path == "/api/pc/apps" -> reply(sock, 200, api.pc("apps").toString().toByteArray())
            method == "GET" && path == "/api/pc/outputs" -> reply(sock, 200, api.pc("outputs").toString().toByteArray())
            method == "GET" && path == "/api/pc/volumes" -> reply(sock, 200, api.pc("volumes").toString().toByteArray())
            method == "GET" && path == "/api/pc/icono" -> {
                val (png, color) = api.icon(query(req[1], "app"), query(req[1], "name"), query(req[1], "suena") == "1")
                if (png == null) reply(sock, 204, ByteArray(0), keep = "no-store\r\nX-Color: $color") // no tiene: el editor pone su inicial
                else reply(sock, 200, png, "image/png", keep = "private, max-age=600\r\nX-Color: $color")
            }
            method == "GET" && path == "/api/pc/recent" -> reply(sock, 200, api.pc("recent").toString().toByteArray())
            method == "GET" && path == "/api/pc/copias" -> reply(sock, 200, api.pc("backups").toString().toByteArray())
            method == "GET" && path == "/api/pc/copia" -> reply(sock, 200, api.backup(query(req[1], "n")).toString().toByteArray())
            method == "GET" && path == "/api/twitch/canal" -> reply(sock, 200, api.twitchAsk(query(req[1], "q").trim()).toString().toByteArray())
            method == "GET" && path == "/api/wifi" -> reply(sock, 200, api.wifi().toString().toByteArray())
            method == "POST" && path == "/api/update" -> {
                api.update(JSONObject(String(body, Charsets.UTF_8).ifBlank { "{}" }))
                reply(sock, 200, json("ok", true))
            }
            method == "POST" && path == "/api/twitch" -> {
                api.twitch(JSONObject(String(body, Charsets.UTF_8).ifBlank { "{}" }))
                reply(sock, 200, json("ok", true))
            }
            method == "POST" && path == "/api/upload" -> {
                // Sonido para una tecla: se guarda en el móvil (files/sonidos) y suena en el ordenador.
                val q = req[1].substringAfter("?", "")
                val raw = q.split("&").firstOrNull { it.startsWith("name=") }?.substringAfter("=") ?: "sonido"
                val name = java.net.URLDecoder.decode(raw, "UTF-8").substringAfterLast('/').substringAfterLast('\\').takeLast(170)
                    .let { n -> generateSequence(n) { it.drop(1) }.first { it.toByteArray().size <= 170 } } // SDM Escritorio admite 180
                    .replace(Regex("[^\\p{L}\\p{N}_. ()-]"), "_").trim(' ', '.').ifBlank { "sonido" }
                val dir = java.io.File(ctx.filesDir, "sonidos").apply { mkdirs() }
                // Se escribe aparte y se cambia de golpe: nunca queda un sonido a medias.
                val tmp = java.io.File(dir, ".subida-${System.nanoTime()}")
                val saved = try { tmp.writeBytes(body); synchronized(this) { freeName(dir, name, body).takeIf { tmp.renameTo(it) } } } catch (_: java.io.IOException) { null }
                if (saved == null) { tmp.delete(); return reply(sock, 400, json("error", "no se pudo guardar en el móvil")) }
                api.soundsChanged()
                reply(sock, 200, JSONObject().put("ok", true).put("file", "sonidos/${saved.name}").toString().toByteArray())
            }
            else -> reply(sock, 404, json("error", "no existe"))
        }
    }

    private fun query(url: String, k: String) = java.net.URLDecoder.decode(url.substringAfter("?", "").split("&").firstOrNull { it.startsWith("$k=") }?.substringAfter("=").orEmpty(), "UTF-8")

    private val saving = Any()

    /**
     * Guarda la configuración que manda un editor. Puede haber dos abiertos (el del móvil y el del ordenador), y el segundo
     * en guardar pisaría lo del primero: por eso cada uno dice de qué número partía («X-SDM-Base») y, si ya hay otro más
     * nuevo, no se guarda (409) y el editor junta antes los dos cambios. El número lo pone el móvil: los relojes no importan.
     */
    private fun save(base: String?, o: JSONObject): Pair<Int, JSONObject> = synchronized(saving) {
        val now = api.saved()
        if (o.optJSONArray("pages") == null) return 400 to JSONObject().put("error", "formato")
        if (base != null && base != now.toString()) return 409 to JSONObject().put("error", "ha cambiado en otro sitio").put("changed", true)
        val time = System.currentTimeMillis(); val n = if (now in time until (1L shl 52)) now + 1 else time // siempre otro
        val err = api.saveConfig(o.put("saved", n))
        if (err == null) 200 to JSONObject().put("ok", true).put("saved", n) else 400 to JSONObject().put("error", err)
    }

    /**
     * Un cambio hecho desde el propio panel. Lleva su número, como los del editor: si hay uno abierto, se entera. [edit] devuelve si
     * hay algo que guardar. Devuelve un error o null.
     */
    fun change(edit: (JSONObject) -> Boolean): String? = synchronized(saving) {
        val o = JSONObject(api.config())
        if (!edit(o)) return "la tecla ha cambiado: vuelve a intentarlo"
        try { save(null, o).second.optString("error").ifEmpty { null } } catch (e: Exception) { e.message ?: "no se ha podido guardar" }
    }

    /** Otro sonido distinto con el mismo nombre («audio.mp3») no sustituye al que ya usa otra tecla: pasa a ser «audio (2).mp3». */
    private fun freeName(dir: java.io.File, name: String, body: ByteArray): java.io.File {
        val dot = name.lastIndexOf('.').let { if (it > 0) it else name.length }
        return generateSequence(1) { it + 1 }.map { java.io.File(dir, if (it == 1) name else "${name.take(dot)} ($it)${name.drop(dot)}") }
            .first { !it.exists() || (it.length() == body.size.toLong() && it.readBytes().contentEquals(body)) }
    }

    private fun json(k: String, v: Any) = JSONObject().put(k, v).toString().toByteArray()

    private fun reply(sock: Socket, code: Int, body: ByteArray, type: String = "application/json; charset=utf-8",
                      policy: String = "default-src 'none'; frame-ancestors 'none'", keep: String = "no-store") {
        val text = when (code) { 200 -> "OK"; 204 -> "No Content"; 400 -> "Bad Request"; 403 -> "Forbidden"; 409 -> "Conflict"; 413 -> "Payload Too Large"; else -> "Not Found" }
        val head = "HTTP/1.1 $code $text\r\nContent-Type: $type\r\nCache-Control: $keep\r\n" +
            "Content-Security-Policy: $policy\r\nX-Content-Type-Options: nosniff\r\nX-Frame-Options: DENY\r\n" +
            "Referrer-Policy: no-referrer\r\nCross-Origin-Resource-Policy: same-origin\r\n" +
            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        val o = sock.getOutputStream()
        o.write(head.toByteArray())
        o.write(body)
        o.flush()
    }
}
