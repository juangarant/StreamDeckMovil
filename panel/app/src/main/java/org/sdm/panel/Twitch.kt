package org.sdm.panel

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

/**
 * La cuenta de Twitch de quien emite: clips, marcadores, anuncios y cuántos espectadores hay.
 *
 * Se entra con un código en la web de Twitch, sin escribir aquí la contraseña. El permiso que da Twitch se guarda en el
 * móvil, aparte de la configuración: no sale en el editor ni en las copias de seguridad.
 * Va por el wifi del móvil, que solo se enciende mientras estás en directo o al pulsar una de estas teclas.
 */
object Twitch {
    private const val SCOPES = "clips:edit channel:manage:broadcast channel:edit:commercial"
    private const val ID = "https://id.twitch.tv/oauth2/"
    private const val API = "https://api.twitch.tv/helix/"

    /** Espectadores ahora mismo. -1 = no se sabe (sin cuenta o sin directo). */
    @Volatile var viewers = -1
        private set
    @Volatile private var code: JSONObject? = null // el código que hay que escribir en Twitch, mientras se entra
    @Volatile private var problem = ""
    @Volatile private var attempt = 0
    private var ctx: Context? = null
    /** El último resultado de cada tecla, para enseñarlo un momento. */
    private val said = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()

    private fun prefs() = ctx!!.getSharedPreferences("twitch", Context.MODE_PRIVATE)
    private fun kept(k: String): String = ctx?.let { prefs().getString(k, "") }.orEmpty()
    val ready get() = kept("refresh").isNotEmpty() && kept("user").isNotEmpty()

    fun start(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext ?: c
        thread(name = "sdm-twitch", isDaemon = true) { watch() }
    }

    /** Para el editor. Nunca lleva el permiso. */
    fun status(): JSONObject = JSONObject().put("client", kept("client")).put("login", if (ready) kept("login") else "").put("problem", problem)
        .also { s -> code?.let {
            s.put("code", it.optString("user_code")).put("url", "twitch.tv/activate")
            it.optString("verification_uri").takeIf { u -> u.startsWith("https://www.twitch.tv/") && u.length <= 106 }?.let { u -> s.put("link", u) } // para el QR: ya lleva el código
        } }

    /** Empieza a entrar: pide el código y espera, por detrás, a que se escriba en Twitch. */
    fun login(client: String) {
        val id = client.trim().lowercase()
        if (!Regex("[a-z0-9]{20,40}").matches(id)) { problem = "eso no parece un «Client ID» de Twitch"; return }
        val mine = ++attempt
        problem = ""; code = null
        if (kept("client").isEmpty()) prefs().edit().putString("client", id).apply()
        thread(name = "sdm-twitch-entrar", isDaemon = true) {
            try {
                online {
                    val d = post(ID + "device", "client_id" to id, "scopes" to SCOPES)
                    if (mine != attempt) return@online
                    prefs().edit().putString("client", id).apply() // el ID guardado solo se cambia por otro que Twitch reconozca: no se pierde por error
                    code = d
                    val end = SystemClock.elapsedRealtime() + d.optLong("expires_in", 1800) * 1000
                    var every = d.optLong("interval", 5).coerceIn(1, 30)
                    while (mine == attempt) {
                        if (SystemClock.elapsedRealtime() > end) throw IllegalStateException("el QR ha caducado: vuelve a pulsar el botón")
                        Thread.sleep(every * 1000)
                        val t = try {
                            post(ID + "token", "client_id" to id, "scopes" to SCOPES, "device_code" to d.optString("device_code"), "grant_type" to "urn:ietf:params:oauth:grant-type:device_code")
                        } catch (e: Refused) {
                            when { "pending" in e.said -> continue; "slow_down" in e.said -> { every += 5; continue }; else -> throw e }
                        } catch (_: java.io.IOException) { continue } // un corte del wifi: el código sigue valiendo
                        if (mine != attempt) break
                        val me = call("GET", "users", null, t.optString("access_token"), id).getJSONArray("data").getJSONObject(0)
                        prefs().edit().putString("access", t.optString("access_token")).putString("refresh", t.optString("refresh_token"))
                            .putString("user", me.optString("id")).putString("login", me.optString("display_name").ifEmpty { me.optString("login") }).apply()
                        Diag.log("Twitch: cuenta conectada")
                        break
                    }
                }
            } catch (e: Exception) { if (mine == attempt) problem = why(e) }
            if (mine == attempt) code = null
        }
    }

    fun logout() {
        attempt++; code = null; problem = ""; viewers = -1
        val (id, token) = kept("client") to kept("access")
        prefs().edit().remove("access").remove("refresh").remove("user").remove("login").apply()
        if (token.isNotEmpty()) thread(isDaemon = true) { try { online { post(ID + "revoke", "client_id" to id, "token" to token) } } catch (_: Exception) {} }
    }

    /** Lo que hace una tecla. Lanza lo que haya ido mal. */
    fun run(a: JSONObject) {
        if (!ready) throw IllegalStateException("conecta tu cuenta de Twitch en Editar → Ajustes → Twitch")
        if (Obs.connected && Obs.bar?.live == null) throw IllegalStateException("para eso tienes que estar en directo")
        val me = kept("user")
        val op = a.optString("op")
        online {
            when (op) {
                "clip" -> { helix("POST", "clips?broadcaster_id=$me"); say(op, "Clip guardado") }
                "marker" -> { helix("POST", "streams/markers", JSONObject().put("user_id", me)); say(op, "Marcado") }
                "ad" -> {
                    val r = helix("POST", "channels/commercial", JSONObject().put("broadcaster_id", me).put("length", a.optInt("seconds", 60))).optJSONArray("data")?.optJSONObject(0)
                    val s = r?.optInt("length") ?: 0
                    if (s == 0) throw IllegalStateException(r?.optString("message")?.ifEmpty { null } ?: "Twitch no ha puesto el anuncio")
                    say(op, "Anuncio: $s s")
                }
                else -> throw IllegalStateException("acción de Twitch desconocida")
            }
        }
    }

    private fun say(op: String, what: String) { said[op] = what to SystemClock.elapsedRealtime() + 4000 }
    fun state(op: String): KeyState? = said[op]?.takeIf { SystemClock.elapsedRealtime() < it.second }?.let { KeyState(true, it.first, null) }

    /** En directo: el wifi encendido (para que un clip salga al momento) y, cada medio minuto, los espectadores. */
    private fun watch() {
        var held = false
        var quiet = 0 // segundos sin directo: un corte breve de OBS no apaga el wifi
        var next = 0L
        while (true) {
            Thread.sleep(2000)
            try {
                val live = ready && Obs.bar?.live != null
                quiet = if (live) 0 else quiet + 2
                if (live && !held) { SelfUpdate.holdWifi(ctx!!); held = true; next = 0 }
                if (held && quiet >= if (ready) 60 else 2) { SelfUpdate.releaseHold(); held = false; viewers = -1 }
                val now = SystemClock.elapsedRealtime()
                if (live && now >= next) {
                    next = now + 30_000
                    viewers = helix("GET", "streams?user_id=${kept("user")}").optJSONArray("data")?.optJSONObject(0)?.optInt("viewer_count", -1) ?: -1
                }
            } catch (_: Exception) { viewers = -1 }
        }
    }

    // ---------------------------------------------------------------- red

    /** Twitch ha contestado que no. */
    private class Refused(val status: Int, val said: String) : Exception(said)

    /** Con el wifi encendido y conectado mientras dura [block]. */
    private fun online(block: () -> Unit) {
        try {
            SelfUpdate.holdWifi(ctx!!) ?: throw IllegalStateException("sin internet: el móvil no se ha conectado a tu wifi")
            block()
        } catch (e: Exception) { throw IllegalStateException(why(e)) } finally { SelfUpdate.releaseHold() }
    }

    private fun why(e: Exception): String = when {
        e is Refused && e.status == 404 -> "Twitch dice que no estás en directo"
        e is Refused && "client" in e.said && e.status in 400..403 -> "Twitch no reconoce ese «Client ID»: cópialo otra vez"
        e is Refused && e.status == 401 -> "el permiso de Twitch ha caducado: vuelve a conectar tu cuenta en Ajustes → Twitch"
        e is Refused && e.status == 429 -> "Twitch pide esperar un poco antes de repetirlo"
        e is Refused -> "Twitch dice: ${e.said}"
        e is java.io.IOException -> "Twitch no contesta: comprueba el wifi"
        else -> e.message ?: "algo ha fallado con Twitch"
    }

    /** Una petición con la cuenta. Si el permiso ha caducado (duran unas horas), pide otro y la repite. */
    private fun helix(method: String, path: String, body: JSONObject? = null): JSONObject {
        val token = kept("access")
        return try { call(method, path, body, token, kept("client")) } catch (e: Refused) {
            if (e.status != 401) throw e
            call(method, path, body, renew(token), kept("client"))
        }
    }

    /** Cada permiso de renovar vale una vez: dos a la vez lo estropearían. */
    @Synchronized private fun renew(old: String): String {
        val now = kept("access")
        if (now != old && now.isNotEmpty()) return now // ya lo ha renovado otra tecla
        val t = try { post(ID + "token", "client_id" to kept("client"), "grant_type" to "refresh_token", "refresh_token" to kept("refresh")) }
            catch (e: Refused) { throw if (e.status in 400..401) { prefs().edit().remove("refresh").apply(); problem = why(Refused(401, "")); Refused(401, "") } else e }
        prefs().edit().putString("access", t.optString("access_token")).apply { t.optString("refresh_token").takeIf { it.isNotEmpty() }?.let { putString("refresh", it) } }.commit()
        return t.optString("access_token")
    }

    private fun call(method: String, path: String, body: JSONObject?, token: String, client: String) =
        http(method, API + path, body?.toString(), "application/json", mapOf("Authorization" to "Bearer $token", "Client-Id" to client))

    private fun post(url: String, vararg form: Pair<String, String>) =
        http("POST", url, form.joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, "UTF-8")}" }, "application/x-www-form-urlencoded", emptyMap())

    private fun http(method: String, url: String, body: String?, kind: String, extra: Map<String, String>): JSONObject {
        val net = SelfUpdate.wifiNet(ctx!!) ?: throw java.io.IOException("sin wifi")
        val c = net.openConnection(URL(url)) as HttpURLConnection
        try {
            c.requestMethod = method; c.connectTimeout = 8000; c.readTimeout = 10000
            for ((k, v) in extra) c.setRequestProperty(k, v)
            if (method == "POST") { c.doOutput = true; c.setRequestProperty("Content-Type", kind); c.outputStream.use { it.write((body ?: "").toByteArray()) } }
            val st = c.responseCode
            val text = (if (st < 400) c.inputStream else c.errorStream)?.use { i ->
                val out = java.io.ByteArrayOutputStream(); val b = ByteArray(8192)
                while (out.size() < 512 * 1024) { val n = i.read(b); if (n < 0) break; out.write(b, 0, n) }
                out.toString("UTF-8")
            }.orEmpty()
            val o = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
            if (st >= 400) throw Refused(st, o.optString("message").ifEmpty { o.optString("error").ifEmpty { "error $st" } })
            return o
        } finally { c.disconnect() }
    }
}
