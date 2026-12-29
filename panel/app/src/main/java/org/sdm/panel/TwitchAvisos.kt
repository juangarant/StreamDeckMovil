package org.sdm.panel

import android.content.Context
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

/** Alguien que llega al directo. [kind]: seguidor, suscripcion, bits o raid. [who] vacío = anónimo. [n]: cuántos (suscripciones regaladas, bits, personas). */
class Llegada(val kind: String, val who: String, val n: Int, val text: String) {
    val name get() = who.ifEmpty { "Anónimo" }
}

/**
 * Quién llega al directo, dicho por Twitch al momento (EventSub): seguidores, suscripciones, bits y raids.
 * Una conexión abierta mientras se está en directo, por el wifi del móvil. Si se corta, vuelve sola.
 */
object TwitchAvisos {
    internal var url = "wss://eventsub.wss.twitch.tv/ws"
    /** Cada llegada, una vez. Viene de otro hilo. */
    @Volatile var onArrival: ((Llegada) -> Unit)? = null
    @Volatile private var running: Any? = null
    @Volatile private var open: WebSock? = null

    @Synchronized fun start(ctx: Context) {
        if (running != null) return
        val me = Any(); running = me
        thread(name = "sdm-twitch-avisos", isDaemon = true) { loop(ctx, me) }
    }

    @Synchronized fun stop() { if (running == null) return; running = null; open?.close(); open = null }

    /** Los avisos que ya han salido: al volver a conectar, Twitch puede repetir alguno. */
    private val seen = LinkedHashSet<String>()

    private fun loop(ctx: Context, me: Any) {
        var fails = 0
        while (running === me) {
            val t = System.nanoTime()
            try { session(ctx, me) } catch (e: Exception) { if (running === me) Diag.log("Avisos de Twitch: ${e.message}") }
            if (running !== me) return
            fails = if (System.nanoTime() - t > 60_000_000_000L) 1 else fails + 1
            // Cada vez más despacio si no hay manera; la espera se corta al acabar el directo.
            val until = System.nanoTime() + (1L shl fails.coerceAtMost(6)) * 1_000_000_000L
            while (running === me && System.nanoTime() < until) Thread.sleep(200)
        }
    }

    private fun session(ctx: Context, me: Any) {
        var (ws, id) = connect(ctx, url)
        try {
            synchronized(this) { if (running !== me) return; open = ws }
            val user = Twitch.user
            val mine = JSONObject().put("broadcaster_user_id", user)
            val all = listOf(
                Triple("channel.follow", "2", JSONObject(mine.toString()).put("moderator_user_id", user)),
                Triple("channel.subscribe", "1", mine), Triple("channel.subscription.message", "1", mine), Triple("channel.subscription.gift", "1", mine),
                Triple("channel.cheer", "1", mine), Triple("channel.raid", "1", JSONObject().put("to_broadcaster_user_id", user)))
            var ok = 0
            for ((type, v, cond) in all) try {
                Twitch.helix("POST", "eventsub/subscriptions", JSONObject().put("type", type).put("version", v).put("condition", cond)
                    .put("transport", JSONObject().put("method", "websocket").put("session_id", id)))
                ok++
            } catch (e: Twitch.Refused) { Diag.log("Avisos de Twitch: $type, no (${e.status} ${e.said})") }
            if (ok == 0) throw IllegalStateException("la cuenta no da permiso: hay que volver a conectarla")
            Diag.log("Avisos de Twitch: escuchando ($ok de ${all.size})")
            while (running === me) {
                val m = JSONObject(ws.recv())
                val next = handle(m) ?: continue
                // Twitch pide pasarse a otra conexión: se abre antes de soltar esta, y lo que quedaba por leer no se pierde.
                val (ws2, _) = connect(ctx, next)
                val was = ws; ws = ws2
                val go = synchronized(this) { if (running === me) { open = ws2; true } else false }
                try { was.timeout(500); while (go) handle(JSONObject(was.recv())) } catch (_: Exception) {} finally { was.close() }
            }
        } finally { ws.close() }
    }

    /** Conecta y espera el saludo, que trae el número de la conexión. Sin avisos, Twitch da señales cada pocos segundos: si no, está cortada. */
    private fun connect(ctx: Context, address: String): Pair<WebSock, String> {
        val u = URI(address); val tls = u.scheme == "wss"
        if (!tls && !url.startsWith("ws://127.")) throw IllegalStateException("dirección no segura")
        val port = if (u.port > 0) u.port else if (tls) 443 else 80
        val net = SelfUpdate.wifiNet(ctx) ?: throw IllegalStateException("sin wifi")
        var s: Socket = net.socketFactory.createSocket()
        try {
            s.connect(InetSocketAddress(net.getByName(u.host), port), 10_000)
            s.soTimeout = 15_000
            if (tls) {
                s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(s, u.host, port, true)
                (s as SSLSocket).startHandshake()
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(u.host, s.session)) throw IllegalStateException("certificado de Twitch no válido")
            }
            val ws = WebSock(s, "Twitch")
            ws.handshake(u.host, (u.rawPath?.ifEmpty { "/" } ?: "/") + (u.rawQuery?.let { "?$it" } ?: ""))
            val w = JSONObject(ws.recv())
            if (w.optJSONObject("metadata")?.optString("message_type") != "session_welcome") throw IllegalStateException("Twitch no ha saludado")
            val se = w.getJSONObject("payload").getJSONObject("session")
            s.soTimeout = (se.optInt("keepalive_timeout_seconds", 10).coerceIn(1, 600) + 10) * 1000
            return ws to se.getString("id")
        } catch (e: Exception) { try { s.close() } catch (_: Exception) {}; throw e }
    }

    /** Un mensaje. Devuelve la dirección nueva si hay que cambiar de conexión. */
    private fun handle(m: JSONObject): String? {
        val meta = m.optJSONObject("metadata") ?: return null
        val p = m.optJSONObject("payload") ?: return null
        when (meta.optString("message_type")) {
            "session_reconnect" -> return p.optJSONObject("session")?.optString("reconnect_url")?.ifEmpty { null }
            "revocation" -> Diag.log("Avisos de Twitch: ha retirado ${p.optJSONObject("subscription")?.optString("type")} (${p.optJSONObject("subscription")?.optString("status")})")
            "notification" -> {
                val id = meta.optString("message_id")
                if (id.isNotEmpty()) { if (!seen.add(id)) return null; if (seen.size > 200) seen.remove(seen.first()) }
                arrival(meta.optString("subscription_type"), p.optJSONObject("event") ?: return null)?.let { onArrival?.invoke(it) }
            }
        }
        return null
    }

    /** Lo que dice Twitch, dicho para leerlo de un vistazo. null: no se enseña. */
    internal fun arrival(type: String, e: JSONObject): Llegada? {
        fun s(k: String) = if (e.isNull(k)) "" else e.optString(k)
        val who = s("user_name").ifEmpty { s("user_login") }
        val level = when (s("tier")) { "2000" -> " de nivel 2"; "3000" -> " de nivel 3"; else -> "" }
        return when (type) {
            "channel.follow" -> Llegada("seguidor", who, 1, "te sigue")
            // Las regaladas llegan una a una y, además, todas juntas con quien las regala: se enseña eso.
            "channel.subscribe" -> if (e.optBoolean("is_gift")) null else Llegada("suscripcion", who, 1, "suscripción$level nueva")
            "channel.subscription.message" -> e.optInt("cumulative_months").let { n -> Llegada("suscripcion", who, 1, if (n > 1) "suscripción$level: $n meses" else "renueva su suscripción$level") }
            "channel.subscription.gift" -> e.optInt("total", 1).let { n -> Llegada("suscripcion", who, n, if (n == 1) "regala una suscripción$level" else "regala $n suscripciones$level") }
            "channel.cheer" -> e.optInt("bits").let { n -> Llegada("bits", who, n, if (n == 1) "1 bit" else "${miles(n)} bits") }
            "channel.raid" -> e.optInt("viewers").let { n -> Llegada("raid", s("from_broadcaster_user_name").ifEmpty { s("from_broadcaster_user_login") }, n, if (n == 1) "raid con 1 persona" else "raid con ${miles(n)} personas") }
            else -> null
        }
    }
    fun miles(n: Int): String = String.format(java.util.Locale.ROOT, "%,d", n).replace(',', '.')
}

/**
 * La cola de lo que se enseña arriba en el panel: de uno en uno, unos segundos cada uno. Si llegan muchos de golpe se
 * juntan («Ana y 5 más») y van más deprisa: la cola nunca se queda atrás.
 */
class Cola {
    class Tarjeta(val kind: String, val title: String, val text: String)
    private class Wait(val a: Llegada, var more: Int, val at: Long)
    private val line = ArrayDeque<Wait>()
    private var shown: Tarjeta? = null
    private var until = 0L

    @Synchronized fun add(a: Llegada, now: Long) {
        val w = line.lastOrNull { it.a.kind == a.kind && it.a.text == a.text }
        // Los bits y los raids no se juntan: cada uno es de alguien.
        if (w != null && (a.kind == "seguidor" || a.kind == "suscripcion")) w.more++ else if (line.size < 30) line.addLast(Wait(a, 0, now))
    }

    /** Lo que hay que enseñar en este momento (null: nada). El tiempo empieza a contar la primera vez que se pide. */
    @Synchronized fun now(now: Long): Tarjeta? {
        if (shown != null && now < until - (if (line.isEmpty()) 0 else 2500)) return shown
        shown = null
        while (line.isNotEmpty() && now - line.first().at > 120_000) line.removeFirst() // con la pantalla tapada un buen rato: ya no viene a cuento
        val w = line.removeFirstOrNull() ?: return null
        val many = w.more > 0
        shown = Tarjeta(w.a.kind, if (many) "${w.a.name} y ${w.more} más" else w.a.name, if (many && w.a.text == "te sigue") "te siguen" else w.a.text)
        until = now + 6000
        return shown
    }

    /** Se ha tocado para quitarla. */
    @Synchronized fun skip() { shown = null }
}
