package org.sdm.panel

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONObject

/**
 * Lo que cuenta SDM Escritorio del ordenador para las teclas que lo enseñan: qué está sonando, cómo va de procesador,
 * memoria y temperatura, por dónde sale el sonido y el volumen de los programas que tienen tecla. Solo lo manda si hay alguna de esas teclas.
 */
object PcData {
    class Song(val title: String, val artist: String, val playing: Boolean)

    @Volatile var song: Song? = null
        private set
    @Volatile var cover: Bitmap? = null
        private set
    @Volatile var output = ""
        private set
    @Volatile private var stats: JSONObject? = null
    private var songId = 0L

    /** Las acciones de «Ordenador» que enseñan algo, y lo que necesita cada una. */
    private val NEEDS = mapOf("song" to "media", "output" to "output", "cpu" to "stats", "mem" to "stats", "temp" to "stats")

    fun opOf(a: JSONObject?): String? = a?.takeIf { it.optString("type") == "system" }?.optString("op")?.takeIf { it in NEEDS }

    /** Qué hay que pedirle al ordenador para este panel. */
    fun wanted(cfg: JSONObject): Set<String> {
        val out = HashSet<String>()
        if (cfg.optString("reposo") == "caratula" && cfg.optInt("salvapantallas", 10) > 0) out.add("media")
        val pages = cfg.optJSONArray("pages") ?: return out
        for (i in 0 until pages.length()) {
            val keys = pages.optJSONObject(i)?.optJSONArray("keys") ?: continue
            for (j in 0 until keys.length()) opOf(keys.optJSONObject(j)?.optJSONObject("action"))?.let { out.add(NEEDS.getValue(it)) }
        }
        return out
    }

    /** Los programas que tienen una tecla de volumen. */
    fun programs(cfg: JSONObject): List<Pair<String, String>> {
        val out = LinkedHashSet<Pair<String, String>>()
        val pages = cfg.optJSONArray("pages") ?: return emptyList()
        for (i in 0 until pages.length()) {
            val keys = pages.optJSONObject(i)?.optJSONArray("keys") ?: continue
            for (j in 0 until keys.length()) keys.optJSONObject(j)?.optJSONObject("action")?.takeIf { it.optString("type") == "volume" && it.optString("app").isNotEmpty() }?.let { out.add(program(it)) }
        }
        return out.toList()
    }
    private fun program(a: JSONObject) = a.optString("app") to a.optString("name")
    @Volatile private var volumes: Map<Pair<String, String>, KeyState> = emptyMap()

    /** Dónde está el volumen de ese programa, o null si no está sonando (es una tecla normal, y al tocarla lo dice). */
    fun volume(a: JSONObject): KeyState? = volumes[program(a)]

    /** Un mensaje del ordenador. Devuelve si era de estos. */
    @Synchronized fun take(m: JSONObject): Boolean {
        when (m.optString("t")) {
            "stats" -> stats = m
            "output" -> output = m.optString("name")
            "volumes" -> volumes = m.optJSONArray("apps")?.let { l -> (0 until l.length()).mapNotNull { l.optJSONObject(it) }.associate { a ->
                val off = a.optBoolean("muted")
                (a.optString("id") to a.optString("name")) to KeyState(false, if (off) "Silenciado" else null, null, off = off, vol = a.optDouble("vol", 0.0).toFloat().coerceAtLeast(0f))
            } } ?: emptyMap()
            "media" -> {
                val id = m.optLong("id")
                if (id != songId) { songId = id; cover = null }
                song = m.optString("title").takeIf { it.isNotBlank() }?.let { Song(it.trim(), m.optString("artist").trim(), m.optBoolean("playing")) }
            }
            "cover" -> if (m.optLong("id") == songId) picture(Base64.decode(m.optString("data"), Base64.DEFAULT))?.let { cover = it }
            else -> return false
        }
        return true
    }

    @Synchronized fun clear() { song = null; cover = null; output = ""; stats = null; volumes = emptyMap(); songId = 0 }

    /** La carátula, sin leerla más grande de lo que se ve: algunas son enormes. */
    private fun picture(b: ByteArray): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        var n = 1
        while (maxOf(o.outWidth, o.outHeight) / (n * 2) >= 400) n *= 2
        BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = n })
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }

    /** «Título (feat. alguien) - Remastered 2009»: entero no se leería. */
    private fun short(s: String): String {
        val t = s.replace(Regex("\\s+"), " ")
        val cut = if (t.length <= 28) t else t.substringBefore(" (").substringBefore(" - ").ifBlank { t }
        return if (cut.length <= 34) cut else cut.take(33).trimEnd() + "…"
    }

    private val HEAT = arrayOf("Normal", "Templado", "Caliente", "Muy caliente")

    /** Lo que enseña ahora una tecla de estas, o null si aún no se sabe nada (se ve como la dejó el editor). */
    fun state(op: String): KeyState? {
        val s = stats
        fun percent(k: String) = s?.takeIf { it.has(k) }?.let { KeyState(it.optInt(k) >= 90, null, "${it.optInt(k)} %") }
        return when (op) {
            "cpu" -> percent("cpu")
            "mem" -> percent("mem")
            "temp" -> when {
                s == null -> null
                s.has("temp") -> KeyState(s.optInt("temp") >= 90, null, "${s.optInt("temp")}°")
                s.has("heat") -> s.optInt("heat").let { KeyState(it >= 2, HEAT[it.coerceIn(0, 3)], null) }
                else -> KeyState(false, "Sin datos", null)
            }
            // «Altavoces (Realtek(R) Audio)»: lo de dentro del paréntesis no cabe y no dice nada nuevo.
            "output" -> output.takeIf { it.isNotBlank() }?.let { KeyState(false, it.substringBefore(" (").trim().ifEmpty { it }, null) }
            else -> song?.let { KeyState(false, if (it.artist.isEmpty()) short(it.title) else short(it.title) + "\n" + short(it.artist), null) }
        }
    }
}
