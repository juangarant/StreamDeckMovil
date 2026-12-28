package org.sdm.panel

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Lo que ha dado de sí el directo: cuánto ha durado, cómo ha ido la señal, cuánta gente había y quién ha llegado.
 * Se le cuenta cómo va cada segundo ([step]) y devuelve true una sola vez, al terminar. Si OBS se corta un momento o la app
 * se reinicia a mitad, sigue con el mismo. Lo guarda en [file]: el último se puede volver a ver cuando sea.
 */
class Resumen(private val file: File) {
    private var d = JSONObject()          // el de ahora o el último
    private var open = false
    private var quietAt = 0L
    private var goneAt = 0L
    private var savedAt = 0L
    private var dirty = false

    init {
        try { d = JSONObject(file.readText()); open = d.optBoolean("abierto") } catch (_: Exception) {}
    }

    /** [bar] = null: OBS no está. [now]: la hora (ms). [viewers]: -1 si no se sabe. */
    @Synchronized fun step(now: Long, bar: Obs.Bar?, liveMs: Long, viewers: Int): Boolean {
        val live = bar?.live != null
        if (live) {
            quietAt = 0; goneAt = 0
            if (!same(now, liveMs)) { d = JSONObject().put("inicio", now - liveMs); open = true }
            if (!open) { open = true; dirty = true }
            d.put("abierto", true).put("visto", now).put("dura", liveMs)
            // OBS cuenta los fotogramas perdidos desde que empezó el directo.
            d.put("perdidos", bar!!.dropped).put("perdidos_pct", bar.droppedPct)
            if (liveMs > 15_000 && bar.kbps > 0) mean("kbps", bar.kbps.toLong())
            if (viewers >= 0) { mean("gente", viewers.toLong()); if (viewers > d.optInt("pico", -1)) d.put("pico", viewers) }
            if (now - savedAt > 30_000 || now < savedAt) { savedAt = now; save() }
            return false
        }
        if (!open) return false
        // Con OBS abierto, 20 segundos sin directo es que ha acabado. Si OBS no contesta, puede ser el cable: se esperan 3 minutos.
        if (bar != null) { goneAt = 0; if (quietAt == 0L) quietAt = now; if (now - quietAt in 0..19_999) return false }
        else { quietAt = 0; if (goneAt == 0L) goneAt = now; if (now - goneAt in 0..179_999) return false }
        open = false; quietAt = 0; goneAt = 0
        d.put("abierto", false); save()
        return d.optLong("dura") >= 60_000 // una prueba de unos segundos no es para hacer balance
    }

    /** ¿Es el directo que ya se estaba contando? Ha durado, desde la última vez, lo mismo que ha pasado en el reloj. */
    private fun same(now: Long, liveMs: Long): Boolean {
        if (!d.has("inicio")) return false
        val more = liveMs - d.optLong("dura")
        return more >= -2000 && kotlin.math.abs((now - d.optLong("visto")) - more) < 60_000
    }

    private fun mean(k: String, v: Long) { d.put("${k}_suma", d.optLong("${k}_suma") + v).put("${k}_n", d.optLong("${k}_n") + 1) }

    /** Alguien que llega. Solo cuenta mientras hay directo. */
    @Synchronized fun add(a: Llegada, now: Long) {
        if (!open) return
        d.put("n_" + a.kind, d.optInt("n_" + a.kind) + (if (a.kind == "raid") 1 else a.n))
        val l = d.optJSONArray("quien") ?: JSONArray().also { d.put("quien", it) }
        if (l.length() < 300) l.put(JSONArray().put(now - d.optLong("inicio")).put(a.kind).put(a.name).put(a.text))
    }
    @Synchronized fun clip() { if (open) d.put("clips", d.optInt("clips") + 1) }

    private fun save() { try { val t = File(file.path + ".nuevo"); t.writeText(d.toString()); t.renameTo(file) } catch (_: Exception) {} }

    val running @Synchronized get() = open

    /** Una línea de «quién»: a qué hora del directo, quién y qué. */
    class Quien(val at: String, val kind: String, val name: String, val text: String)
    class Vista(val live: Boolean, val start: Long, val length: String, val data: List<Pair<String, String>>, val people: List<Quien>)

    /** Lo que se enseña. null: aún no ha habido ninguno. [twitch]: hay cuenta conectada (sin ella, no se habla de seguidores). */
    @Synchronized fun view(twitch: Boolean): Vista? {
        if (!d.has("inicio")) return null
        val out = ArrayList<Pair<String, String>>()
        fun avg(k: String) = d.optLong("${k}_n").let { if (it == 0L) -1 else d.optLong("${k}_suma") / it }
        val pct = d.optDouble("perdidos_pct", 0.0)
        if (d.has("pico")) { out += "Espectadores, de media" to "${avg("gente")}"; out += "Máximo a la vez" to TwitchAvisos.miles(d.optInt("pico")) }
        if (twitch || d.has("quien")) for ((k, n) in listOf("seguidor" to "Seguidores nuevos", "suscripcion" to "Suscripciones", "bits" to "Bits", "raid" to "Raids recibidos"))
            if (k == "seguidor" || d.optInt("n_$k") > 0) out += n to TwitchAvisos.miles(d.optInt("n_$k"))
        if (d.optInt("clips") > 0) out += "Clips" to "${d.optInt("clips")}"
        avg("kbps").let { if (it >= 0) out += "Bitrate medio" to "${TwitchAvisos.miles(it.toInt())} kbps" }
        out += "Fotogramas perdidos" to if (d.optLong("perdidos") == 0L) "Ninguno" else if (pct < 0.1) "Menos del 0,1 %" else String.format(java.util.Locale.ROOT, "%.1f %%", pct).replace('.', ',')
        val l = d.optJSONArray("quien") ?: JSONArray()
        return Vista(open, d.optLong("inicio"), time(d.optLong("dura")), out, (0 until l.length()).map { i -> l.getJSONArray(i).let { Quien(time(it.optLong(0)), it.optString(1), it.optString(2), it.optString(3)) } })
    }

    private fun time(ms: Long) = (ms / 60_000).let { m -> if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min" }
}
