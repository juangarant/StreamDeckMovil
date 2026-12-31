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

    /** Los programas que tienen una tecla de volumen, y los de los ambientes: hay que saber cómo están. */
    fun programs(cfg: JSONObject): List<Pair<String, String>> {
        val out = LinkedHashSet<Pair<String, String>>()
        val pages = cfg.optJSONArray("pages") ?: return emptyList()
        for (i in 0 until pages.length()) {
            val keys = pages.optJSONObject(i)?.optJSONArray("keys") ?: continue
            for (j in 0 until keys.length()) { val a = keys.optJSONObject(j)?.optJSONObject("action") ?: continue
                when (a.optString("type")) {
                    "volume" -> if (a.optString("app").isNotEmpty()) out.add(program(a))
                    "ambiente" -> for (v in Ambientes.programs(a.optJSONArray("vols"))) out.add(program(v))
                } }
        }
        return out.toList()
    }
    /** ¿Hay una página que los enseña todos? */
    fun all(cfg: JSONObject): Boolean { val p = cfg.optJSONArray("pages") ?: return false; return (0 until p.length()).any { i -> p.optJSONObject(i)?.let { Deck.auto(it) } == true } }

    /** Un programa con sonido del ordenador. [open]: el ordenador sabe si está abierto, así que si deja de salir es que se ha cerrado. */
    class App @JvmOverloads constructor(val id: String, val name: String, val state: KeyState, /** Cómo lo llama macOS y qué proceso es, para que OBS lo recoja. */ val bundle: String = "", val pid: Long = 0, val open: Boolean = false) { internal var gone = 0L; val here get() = gone == 0L }
    private val heard = LinkedHashMap<String, App>()
    private const val STAY = 8000L
    /** Los que hay ahora. De los que no se sabe si están abiertos, entre una canción y otra hay un silencio: siguen aquí unos segundos. */
    @Synchronized fun apps(now: Long = System.nanoTime() / 1_000_000): List<App> { heard.values.removeAll { it.gone != 0L && now - it.gone > STAY }; return heard.values.sortedBy { it.id == "sonidos-del-sistema" } }
    private fun hear(l: org.json.JSONArray) {
        val now = System.nanoTime() / 1_000_000; val here = HashSet<String>()
        for (i in 0 until l.length()) { val a = l.optJSONObject(i) ?: continue; val id = a.optString("id"); if (id.isEmpty() || !here.add(id)) continue; if (Directo.on && a.optLong("pid") != heard[id]?.takeIf { it.here }?.pid) Directo.poke(); heard[id] = App(id, a.optString("name").ifEmpty { id }, level(a), a.optString("bundle"), a.optLong("pid"), a.optBoolean("open") || heard[id]?.open == true) }
        heard.values.removeAll { it.id !in here && it.open }
        for (a in heard.values) if (a.id !in here && a.gone == 0L) a.gone = now
    }
    /** Cuánto suena cada uno, de 0 a 1 y antes de su volumen, por su nombre en el ordenador. Los que no están es que callan. */
    private var levels: Map<String, Float> = emptyMap()
    /** Se piden solo con alguna barra a la vista (AgentLink.setLevels); lo que llegue después no vale. */
    private var following = false
    /** ¿Está diciendo cuánto suenan? Si no puede (Ubuntu, o un Mac sin el permiso), solo se sabe cuáles están en pausa. */
    private var metered = false
    /** Desde cuándo está callado cada uno; 0 si suena o no se sabe. */
    private val hush = HashMap<String, Long>()
    /** Los que están en pausa, o abiertos sin sonar. */
    private var asleep: Set<String> = emptySet()
    /** Cómo se llama en este ordenador el programa de una tecla, si no es como en la tecla. */
    private var here: Map<Pair<String, String>, String> = emptyMap()
    /** Lo que tarda en apagarse la barra de uno que se calla: entre dos frases, no. */
    const val HUSH = 4000L
    /** Lo que devuelve [sound] de uno que lleva un rato callado, y de uno del que no se sabe. */
    const val CALLADO = -2f; const val NI_IDEA = -1f

    private fun rest(rows: List<JSONObject>, now: Long) {
        val ids = HashSet<String>(); val off = HashSet<String>()
        for (a in rows) {
            val id = a.optString("here").ifEmpty { a.optString("id") }; if (id.isEmpty() || !ids.add(id)) continue
            val was = hush[id]
            hush[id] = if (a.optBoolean("quiet") || a.optBoolean("idle")) { off.add(id); if (was == null) now - HUSH - 1 else if (was == 0L) now else was }
                else if (!metered || (levels[id] ?: 0f) > 0f) 0L
                else if (was == null || was == 0L) now else was
        }
        asleep = off; hush.keys.retainAll(ids)
    }

    @Synchronized fun hearLevels(l: JSONObject?, now: Long = System.nanoTime() / 1_000_000) {
        if (!following) return
        if (l == null) return dropLevels() // ya no lo puede saber
        // Recién abierta la página no se sabe desde cuándo callan: con un momento basta.
        val since = if (metered) now else now - HUSH + 1500
        metered = true
        levels = l.keys().asSequence().associateWith { (l.optDouble(it, 0.0) / 100).toFloat().coerceIn(0f, 1f) }
        for (e in hush) { if ((levels[e.key] ?: 0f) > 0f) e.setValue(0L) else if (e.value == 0L) e.setValue(since) }
    }
    @Synchronized fun followLevels(on: Boolean) { following = on; if (!on) dropLevels() }
    private fun dropLevels() { levels = emptyMap(); metered = false; for (e in hush) if (e.key !in asleep) e.setValue(0L) }

    /** Cuánto suena ahora el programa de una tecla de volumen: de 0 a 1, [CALLADO] o [NI_IDEA]. */
    @Synchronized fun sound(a: JSONObject, now: Long = System.nanoTime() / 1_000_000): Float {
        val id = here[program(a)] ?: a.optString("app")
        val h = hush[id] ?: return NI_IDEA
        return if (h != 0L && now - h > HUSH) CALLADO else if (metered) levels[id] ?: 0f else NI_IDEA
    }
    /** Los que llevan un rato callados: cuando cambia, hay que volver a pintar. */
    @Synchronized fun hushed(now: Long = System.nanoTime() / 1_000_000): Set<String> = hush.filterValues { it != 0L && now - it > HUSH }.keys.toSet()

    private fun level(a: JSONObject): KeyState { val off = a.optBoolean("muted"); return KeyState(false, if (off) "Silenciado" else null, null, off = off, vol = a.optDouble("vol", 0.0).toFloat().coerceAtLeast(0f)) }
    private fun program(a: JSONObject) = a.optString("app") to a.optString("name")
    @Volatile private var volumes: Map<Pair<String, String>, KeyState> = emptyMap()

    /** Dónde está el volumen de ese programa, o null si no está sonando (es una tecla normal, y al tocarla lo dice). */
    fun volume(a: JSONObject): KeyState? = volumes[program(a)] ?: synchronized(this) { heard[a.optString("app")]?.takeIf { it.name == a.optString("name") }?.state }

    /** Un mensaje del ordenador. Devuelve si era de estos. */
    @Synchronized fun take(m: JSONObject): Boolean {
        when (m.optString("t")) {
            "stats" -> stats = m
            "output" -> output = m.optString("name")
            "volumes" -> {
                val keys = m.optJSONArray("apps")?.let { l -> (0 until l.length()).mapNotNull { l.optJSONObject(it) } } ?: emptyList()
                val all = m.optJSONArray("all") ?: org.json.JSONArray()
                volumes = keys.associate { a -> (a.optString("id") to a.optString("name")) to level(a) }
                here = keys.filter { it.has("here") }.associate { a -> (a.optString("id") to a.optString("name")) to a.optString("here") }
                rest(keys + (0 until all.length()).mapNotNull { all.optJSONObject(it) }, System.nanoTime() / 1_000_000)
                hear(all)
            }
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

    @Synchronized fun clear() { song = null; cover = null; output = ""; stats = null; volumes = emptyMap(); heard.clear(); songId = 0; levels = emptyMap(); metered = false; hush.clear(); asleep = emptySet(); here = emptyMap() }

    /** La carátula, sin leerla más grande de lo que se ve: algunas son enormes. */
    internal fun picture(b: ByteArray): Bitmap? = try {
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
