package org.sdm.panel

import android.content.Context
import android.os.SystemClock
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

/**
 * La cuenta de Twitch de quien emite: clips, marcadores, anuncios, encuestas, predicciones, el chat, el título del directo,
 * cuántos espectadores hay y quién llega (eso, en [TwitchAvisos]).
 *
 * Se entra con un código en la web de Twitch, sin escribir aquí la contraseña. El permiso que da Twitch se guarda en el
 * móvil, aparte de la configuración: no sale en el editor ni en las copias de seguridad.
 * Va por el wifi del móvil, que solo se enciende mientras estás en directo o al pulsar una de estas teclas
 * (y una vez por semana, para que el permiso no caduque).
 */
object Twitch {
    private const val SCOPES = "clips:edit channel:manage:broadcast channel:edit:commercial moderator:read:followers channel:read:subscriptions bits:read " +
        "channel:manage:polls channel:manage:predictions user:write:chat moderator:manage:announcements moderator:manage:chat_settings moderator:manage:chat_messages"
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
    internal val user get() = kept("user")
    /** La cuenta se conectó con una versión que pedía menos permisos: hay que volver a entrar para lo nuevo. */
    private val old get() = ready && kept("scopes") != SCOPES
    val ready get() = kept("refresh").isNotEmpty() && kept("user").isNotEmpty()

    fun start(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext ?: c
        thread(name = "sdm-twitch", isDaemon = true) { watch() }
    }

    /** Para el editor. Nunca lleva el permiso. */
    fun status(): JSONObject = JSONObject().put("client", kept("client")).put("login", if (ready) kept("login") else "").put("problem", problem).put("old", old)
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
                        prefs().edit().putString("access", t.optString("access_token")).putString("refresh", t.optString("refresh_token")).putString("scopes", SCOPES).putString("renewed", System.currentTimeMillis().toString())
                            .putString("user", me.optString("id")).putString("login", me.optString("display_name").ifEmpty { me.optString("login") }).apply()
                        Diag.log("Twitch: cuenta conectada")
                        break
                    }
                }
            } catch (e: Exception) { if (mine == attempt) problem = why(e) }
            if (mine == attempt) code = null
        }
    }

    /** Deja de esperar a que se escriba el código. La cuenta que hubiera sigue conectada. */
    fun cancel() { attempt++; code = null; problem = "" }

    fun logout() {
        attempt++; code = null; problem = ""; viewers = -1; going.clear(); modes = null
        val (id, token) = kept("client") to kept("access")
        prefs().edit().remove("access").remove("refresh").remove("user").remove("login").apply()
        if (token.isNotEmpty()) thread(isDaemon = true) { try { online { post(ID + "revoke", "client_id" to id, "token" to token) } } catch (_: Exception) {} }
    }

    /** Lo que hace una tecla. Lanza lo que haya ido mal. */
    fun run(a: JSONObject) {
        if (!ready) throw IllegalStateException("conecta tu cuenta de Twitch en Editar → Ajustes → Twitch")
        val op = a.optString("op")
        if (op in LIVE_ONLY && Obs.connected && Obs.bar?.live == null) throw IllegalStateException("para eso tienes que estar en directo")
        val me = user
        online {
            when (op) {
                "clip" -> { helix("POST", "clips?broadcaster_id=$me"); say(op, "Clip guardado"); onClip?.invoke() }
                "marker" -> { helix("POST", "streams/markers", JSONObject().put("user_id", me)); say(op, "Marcado") }
                "ad" -> {
                    val r = helix("POST", "channels/commercial", JSONObject().put("broadcaster_id", me).put("length", a.optInt("seconds", 60))).optJSONArray("data")?.optJSONObject(0)
                    val s = r?.optInt("length") ?: 0
                    if (s == 0) throw IllegalStateException(r?.optString("message")?.ifEmpty { null } ?: "Twitch no ha puesto el anuncio")
                    say(op, "Anuncio: $s s")
                }
                "title" -> {
                    val b = JSONObject()
                    a.optString("title").trim().takeIf { it.isNotEmpty() }?.let { b.put("title", it) }
                    a.optString("game").takeIf { it.isNotEmpty() }?.let { b.put("game_id", it) }
                    if (b.length() == 0) throw IllegalStateException("esta tecla no tiene título ni categoría: escríbelos en el editor")
                    helix("PATCH", "channels?broadcaster_id=$me", b); say(id(a), "Cambiado")
                }
                "poll", "prediction" -> launch(op, a, me)
                "say" -> {
                    val text = a.optString("text").trim()
                    if (text.isEmpty()) throw IllegalStateException("esta tecla no tiene mensaje: escríbelo en el editor")
                    if (a.optBoolean("announce")) helix("POST", "chat/announcements?broadcaster_id=$me&moderator_id=$me", JSONObject().put("message", text))
                    else {
                        val r = helix("POST", "chat/messages?broadcaster_id=$me&sender_id=$me", JSONObject().put("broadcaster_id", me).put("sender_id", me).put("message", text)).optJSONArray("data")?.optJSONObject(0)
                        // Twitch puede contestar «bien» y no publicarlo (repetido, palabra bloqueada…).
                        if (r != null && !r.optBoolean("is_sent", true)) throw IllegalStateException("Twitch no ha publicado el mensaje: ${r.optJSONObject("drop_reason")?.optString("message").orEmpty()}")
                    }
                    say(id(a), "Enviado")
                }
                "mode" -> {
                    val m = a.optString("mode"); if (m !in MODES) throw IllegalStateException("modo del chat desconocido")
                    val on = helix("GET", "chat/settings?broadcaster_id=$me").optJSONArray("data")?.optJSONObject(0)?.optBoolean(m) == true
                    modes = helix("PATCH", "chat/settings?broadcaster_id=$me&moderator_id=$me", JSONObject().put(m, !on)).optJSONArray("data")?.optJSONObject(0)
                }
                "clear" -> { helix("DELETE", "moderation/chat?broadcaster_id=$me&moderator_id=$me"); say(op, "Chat borrado") }
                else -> throw IllegalStateException("acción de Twitch desconocida")
            }
        }
    }

    private val LIVE_ONLY = setOf("clip", "marker", "ad")
    private val MODES = setOf("emote_mode", "follower_mode", "slow_mode", "subscriber_mode")
    /** Se ha guardado un clip (para el resumen). */
    @Volatile var onClip: (() -> Unit)? = null

    /** Qué tecla es: puede haber varias que hagan lo mismo con otro texto, y el resultado solo sale en la suya. */
    private fun id(a: JSONObject) = a.optString("op") + "\n" + a.optString("title") + "\n" + a.optString("game") + "\n" + a.optString("text")
    private fun say(key: String, what: String) { said[key] = what to SystemClock.elapsedRealtime() + 4000 }

    /** Cómo está ahora una tecla: lo que acaba de pasar, la encuesta en marcha o el modo del chat puesto. */
    fun state(a: JSONObject): KeyState? {
        val op = a.optString("op"); val now = SystemClock.elapsedRealtime()
        (said[id(a)] ?: said[op])?.takeIf { now < it.second }?.let { return KeyState(true, it.first, null) }
        if (op == "mode") return if (modes?.optBoolean(a.optString("mode")) == true) KeyState(true, null, null) else null
        val g = active(op) ?: return null
        val left = ((g.ends - now + 999) / 1000).coerceAtLeast(0)
        return KeyState(true, if (left > 0) "%d:%02d".format(left / 60, left % 60) else if (op == "poll") "Contando" else "Elige ganador", null)
    }

    /** Los modos del chat, según Twitch. */
    @Volatile private var modes: JSONObject? = null

    // ---------------------------------------------------------------- encuestas y predicciones

    /** Una encuesta o predicción en marcha. [ends]: cuándo se deja de votar (SystemClock). */
    class Going(val op: String, val id: String, val title: String, val options: List<Option>, val ends: Long, val since: Long)
    class Option(val id: String, val name: String, val votes: Long)
    private val going = java.util.concurrent.ConcurrentHashMap<String, Going>()
    fun active(op: String): Going? = going[op]

    private fun launch(op: String, a: JSONObject, me: String) {
        val poll = op == "poll"
        val names = a.optJSONArray("choices")?.let { c -> (0 until c.length()).map { c.optString(it).trim() } }.orEmpty().filter { it.isNotEmpty() }
        val title = a.optString("title").trim()
        if (title.isEmpty() || names.size < 2) throw IllegalStateException(if (poll) "la encuesta necesita una pregunta y dos respuestas como mínimo" else "la predicción necesita una pregunta y dos resultados como mínimo")
        val list = org.json.JSONArray(names.map { JSONObject().put("title", it) })
        val b = JSONObject().put("broadcaster_id", me).put("title", title).put(if (poll) "choices" else "outcomes", list).put(if (poll) "duration" else "prediction_window", a.optInt("seconds", 120))
        val r = try { helix("POST", if (poll) "polls" else "predictions", b) } catch (e: Refused) {
            if (e.status == 400) { look(op); if (active(op) != null) throw IllegalStateException(if (poll) "ya hay una encuesta en marcha: vuelve a tocar para verla" else "ya hay una predicción en marcha: vuelve a tocar para verla") }
            throw e
        }
        keep(op, r.optJSONArray("data")?.optJSONObject(0))
    }

    /** Pregunta a Twitch cómo va la última. */
    private fun look(op: String) = keep(op, helix("GET", (if (op == "poll") "polls" else "predictions") + "?broadcaster_id=$user&first=1").optJSONArray("data")?.optJSONObject(0))

    private fun keep(op: String, o: JSONObject?) {
        val was = going[op]; val st = o?.optString("status")
        if (o == null || (st != "ACTIVE" && st != "LOCKED")) {
            if (was == null || !going.remove(op, was)) return
            if (o == null || o.optString("id") != was.id) return
            val opts = options(o); val best = opts.maxOfOrNull { it.votes } ?: 0
            when {
                op == "poll" -> say(op, if (best == 0L) "Sin votos" else if (opts.count { it.votes == best } > 1) "Empate" else "Gana: ${opts.first { it.votes == best }.name}")
                st == "RESOLVED" -> say(op, "Pagada")
                else -> say(op, "Cancelada")
            }
            return
        }
        val now = SystemClock.elapsedRealtime()
        // Se cuenta desde que se ve por primera vez, o con la hora de Twitch si ya venía empezada y el reloj del móvil está en hora.
        val total = o.optLong(if (op == "poll") "duration" else "prediction_window", 120) * 1000
        val gone = try { System.currentTimeMillis() - java.time.Instant.parse(o.optString(if (op == "poll") "started_at" else "created_at")).toEpochMilli() } catch (_: Exception) { 0L }
        val same = was?.id == o.optString("id")
        val ends = if (st == "LOCKED") minOf(now, was?.ends ?: now) else if (same) was!!.ends else now + total - gone.coerceIn(0, total)
        if (!same) said.remove(op) // el resultado de la anterior ya no pinta nada
        going[op] = Going(op, o.optString("id"), o.optString("title"), options(o), ends, if (same) was!!.since else now)
    }

    private fun options(o: JSONObject): List<Option> {
        val l = o.optJSONArray("choices") ?: o.optJSONArray("outcomes") ?: return emptyList()
        return (0 until l.length()).map { i -> l.getJSONObject(i).let { Option(it.optString("id"), it.optString("title"), it.optLong(if (it.has("votes")) "votes" else "channel_points")) } }
    }

    /** Termina una encuesta, o resuelve ([winner]) o cancela una predicción, y devuelve lo que haya ido mal. */
    fun finish(g: Going, winner: String? = null, done: (String?) -> Unit) {
        thread(name = "sdm-twitch-fin", isDaemon = true) {
            done(try {
                online {
                    val b = JSONObject().put("broadcaster_id", user).put("id", g.id)
                    if (g.op == "poll") b.put("status", "TERMINATED") else if (winner != null) b.put("status", "RESOLVED").put("winning_outcome_id", winner) else b.put("status", "CANCELED")
                    keep(g.op, helix("PATCH", if (g.op == "poll") "polls" else "predictions", b).optJSONArray("data")?.optJSONObject(0))
                }
                null
            } catch (e: Exception) { e.message })
        }
    }

    // ---------------------------------------------------------------- para el editor

    /** Categorías que se llaman así o, sin [q], el título y la categoría que tiene ahora el canal. */
    fun ask(q: String): JSONObject {
        if (!ready) return JSONObject().put("error", "conecta antes tu cuenta de Twitch")
        var out = JSONObject()
        try {
            online {
                out = if (q.isEmpty()) helix("GET", "channels?broadcaster_id=$user").optJSONArray("data")?.optJSONObject(0).let { c ->
                    JSONObject().put("title", c?.optString("title").orEmpty()).put("game", c?.optString("game_id").orEmpty()).put("name", c?.optString("game_name").orEmpty())
                } else {
                    val l = helix("GET", "search/categories?first=12&query=" + URLEncoder.encode(q.take(80), "UTF-8").replace("+", "%20")).optJSONArray("data") ?: org.json.JSONArray()
                    JSONObject().put("games", org.json.JSONArray((0 until l.length()).map { i -> l.getJSONObject(i).let { JSONObject().put("id", it.optString("id")).put("name", it.optString("name")) } }))
                }
            }
        } catch (e: Exception) { return JSONObject().put("error", e.message ?: "algo ha fallado con Twitch") }
        return out
    }

    // ---------------------------------------------------------------- en directo

    /** ¿Hay alguna tecla que haga esto? Sin ella no hace falta preguntarlo. */
    private fun used(op: String): Boolean = Obs.deckCfg?.let { Local.uses(it) { a -> a.optString("type") == "twitch" && a.optString("op") == op } } == true

    /**
     * En directo: el wifi encendido (para que un clip salga al momento), los avisos de quién llega y, cada medio minuto,
     * los espectadores. También mientras haya una encuesta en marcha.
     */
    private fun watch() {
        var held = false
        var quiet = 0 // segundos sin directo: un corte breve de OBS no apaga el wifi
        var next = 0L; var nextGoing = 0L; var nextRenew = 0L
        while (true) {
            Thread.sleep(2000)
            try {
                val now = SystemClock.elapsedRealtime()
                val live = ready && Obs.bar?.live != null
                val vote = ready && going.values.any { now - it.since < 40 * 60_000 }
                quiet = if (live || vote) 0 else quiet + 2
                if ((live || vote) && !held) { SelfUpdate.holdWifi(ctx!!); held = true; next = 0 }
                if (live) TwitchAvisos.start(ctx!!) else if (quiet >= 60 || !ready) TwitchAvisos.stop()
                if (held && quiet >= if (ready) 60 else 2) { SelfUpdate.releaseHold(); held = false; viewers = -1 }
                if (vote && now >= nextGoing) { nextGoing = now + 5000; for (op in going.keys) look(op) }
                if (live && now >= next) {
                    next = now + 30_000
                    viewers = helix("GET", "streams?user_id=$user").optJSONArray("data")?.optJSONObject(0)?.optInt("viewer_count", -1) ?: -1
                    if (!old) {
                        for (op in listOf("poll", "prediction")) if (going[op] == null && used(op)) look(op)
                        if (used("mode")) modes = helix("GET", "chat/settings?broadcaster_id=$user").optJSONArray("data")?.optJSONObject(0)
                    }
                }
                // El permiso caduca si no se usa en un mes: una vez por semana se renueva, aunque no haya directos.
                val age = System.currentTimeMillis() - (kept("renewed").toLongOrNull() ?: 0)
                if (ready && !live && now >= nextRenew && (age > WEEK || age < -WEEK)) { nextRenew = now + 6 * 3_600_000L; online { renew(kept("access")) } }
            } catch (_: Exception) { if (Obs.bar?.live == null) viewers = -1 }
        }
    }
    private const val WEEK = 7 * 86_400_000L

    // ---------------------------------------------------------------- red

    /** Twitch ha contestado que no. */
    internal class Refused(val status: Int, val said: String) : Exception(said)

    /** Con el wifi encendido y conectado mientras dura [block]. */
    private fun online(block: () -> Unit) {
        try {
            SelfUpdate.holdWifi(ctx!!) ?: throw IllegalStateException("sin internet: el móvil no se ha conectado a tu wifi")
            block()
        } catch (e: Exception) { throw IllegalStateException(why(e)) } finally { SelfUpdate.releaseHold() }
    }

    private fun why(e: Exception): String = when {
        e is Refused && "scope" in e.said -> "a tu cuenta le faltan permisos nuevos: vuelve a conectarla en Ajustes → Twitch"
        e is Refused && e.status == 404 -> "Twitch dice que no estás en directo"
        e is Refused && "client" in e.said && e.status in 400..403 -> "Twitch no reconoce ese «Client ID»: cópialo otra vez"
        e is Refused && e.status == 401 -> "el permiso de Twitch ha caducado: vuelve a conectar tu cuenta en Ajustes → Twitch"
        e is Refused && e.status == 429 -> "Twitch pide esperar un poco antes de repetirlo"
        e is Refused -> "Twitch dice: ${e.said}"
        e is java.io.IOException -> "Twitch no contesta: comprueba el wifi"
        else -> e.message ?: "algo ha fallado con Twitch"
    }

    /** Una petición con la cuenta. Si el permiso ha caducado (duran unas horas), pide otro y la repite. */
    internal fun helix(method: String, path: String, body: JSONObject? = null): JSONObject {
        val token = kept("access")
        return try { call(method, path, body, token, kept("client")) } catch (e: Refused) {
            if (e.status != 401 || "scope" in e.said) throw e
            call(method, path, body, renew(token), kept("client"))
        }
    }

    /** Cada permiso de renovar vale una vez: dos a la vez lo estropearían. */
    @Synchronized private fun renew(old: String): String {
        val now = kept("access")
        if (now != old && now.isNotEmpty()) return now // ya lo ha renovado otra tecla
        val t = try { post(ID + "token", "client_id" to kept("client"), "grant_type" to "refresh_token", "refresh_token" to kept("refresh")) }
            catch (e: Refused) { throw if (e.status in 400..401) { prefs().edit().remove("refresh").apply(); problem = why(Refused(401, "")); Refused(401, "") } else e }
        prefs().edit().putString("access", t.optString("access_token")).putString("renewed", System.currentTimeMillis().toString()).apply { t.optString("refresh_token").takeIf { it.isNotEmpty() }?.let { putString("refresh", it) } }.commit()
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
            if (method == "POST" || method == "PATCH") { c.doOutput = true; c.setRequestProperty("Content-Type", kind); c.outputStream.use { it.write((body ?: "").toByteArray()) } }
            val st = c.responseCode
            val text = (if (st < 400) c.inputStream else c.errorStream)?.use { i ->
                val out = java.io.ByteArrayOutputStream(); val b = ByteArray(8192)
                while (out.size() < 512 * 1024) { val n = i.read(b); if (n < 0) break; out.write(b, 0, n) }
                out.toString("UTF-8")
            }.orEmpty()
            val o = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
            if (st >= 400) throw Refused(st, o.optString("message").ifEmpty { o.optString("error").ifEmpty { "error $st" } }.take(200))
            return o
        } finally { c.disconnect() }
    }
}
