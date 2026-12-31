package org.sdm.panel

import org.json.JSONArray
import org.json.JSONObject

/**
 * Los ambientes de sonido: una tecla guarda cómo están los volúmenes de los programas («Jugar», «Charlar»…) y, al tocarla, los
 * deja así otra vez. Manteniéndola se guardan los de ahora.
 *
 * Los programas van en «vols», cada uno con su volumen y si está silenciado: {"app", "name", "vol", "muted"}. «directo» es lo mismo en
 * el directo, si ahí sale por su cuenta (Directo.kt). Los que llevan «no» son los que se ha dicho que no se toquen.
 */
object Ambientes {
    /** Lo que se le pide a SDM Escritorio (las pruebas ponen aquí lo suyo). */
    internal var look = { AgentLink.must(JSONObject().put("t", "volumes")).optJSONArray("volumes") }
    internal var put: (List<JSONObject>) -> Unit = { AgentLink.mood(it) }

    fun list(vols: JSONArray?): List<JSONObject> = vols?.let { l -> (0 until l.length()).mapNotNull { l.optJSONObject(it) } } ?: emptyList()
    /** Los programas que cambia. */
    fun programs(vols: JSONArray?): List<JSONObject> = list(vols).filter { it.optString("app").isNotEmpty() && !it.optBoolean("no") }
    private fun vol(v: JSONObject) = v.optDouble("vol", 1.0).let { if (it.isNaN()) 1.0 else it.coerceIn(0.0, 1.5) }

    /** Deja cada programa como se guardó, en el ordenador y en el directo. [part]: solo hasta ahí (0..1), para ir bajándolos. */
    fun apply(cfg: JSONObject, vols: JSONArray?, part: Double = 1.0) {
        val l = programs(vols)
        if (l.isEmpty()) throw IllegalStateException("no tiene ningún programa guardado: mantén la tecla para guardar los volúmenes de ahora")
        var wrong: Exception? = null
        try { put(l.map { JSONObject().put("app", it.optString("app")).put("name", it.optString("name")).put("vol", vol(it) * part).put("muted", it.optBoolean("muted")) }) } catch (e: Exception) { wrong = e }
        for (v in l) { val d = v.optJSONObject("directo") ?: v; try { Directo.put(cfg, v.optString("app"), v.optString("name"), vol(d) * part, d.optBoolean("muted")) } catch (e: Exception) { if (wrong == null) wrong = e } }
        wrong?.let { throw it }
    }

    private fun same(a: JSONObject, app: String, name: String) = a.optString("app") == app || name.isNotEmpty() && a.optString("name").equals(name, true)
    private fun row(a: JSONObject): JSONObject {
        val app = a.optString("id"); val name = a.optString("name")
        fun JSONObject.at(vol: Double, off: Boolean) = put("vol", Math.round(vol * 1000) / 1000.0).also { if (off) it.put("muted", true) }
        val r = JSONObject().put("app", app).put("name", name).at(a.optDouble("vol", 1.0), a.optBoolean("muted"))
        Directo.of(app, name)?.state?.let { r.put("directo", JSONObject().at(it.vol.toDouble(), it.off)) }
        return r
    }

    /** Cómo están ahora los volúmenes. De [old] se conservan los que están cerrados y los que no se quieren tocar. */
    fun now(old: JSONArray?): JSONArray {
        val here = list(look()).toMutableList(); val out = JSONArray()
        for (v in list(old)) {
            val a = here.firstOrNull { same(v, it.optString("id"), it.optString("name")) }
            if (a != null) here.remove(a)
            out.put(if (a == null || v.optBoolean("no")) v else row(a))
        }
        for (a in here) out.put(row(a))
        return out
    }

    /** Cómo están ahora estos programas ({"app", "name"}), los que tienen el sonido abierto. */
    fun sounding(apps: JSONArray?): JSONArray {
        val want = programs(apps); if (want.isEmpty()) return JSONArray()
        return JSONArray(list(look()).filter { a -> !a.optBoolean("idle") && want.any { same(it, a.optString("id"), a.optString("name")) } }.map(::row))
    }

    // ---------------------------------------------------------------- cuál está puesto

    /** La tecla del último que se ha tocado. */
    @Volatile var last = ""

    /** Cuántos programas suyos hay abiertos, si están todos como se guardaron. Si alguno no lo está, 0. */
    private fun matches(vols: JSONArray?): Int {
        var n = 0
        for (v in programs(vols)) {
            fun like(now: KeyState?, v: JSONObject) = now == null || now.off == v.optBoolean("muted") && (now.off || Math.abs(now.vol - vol(v)) < 0.02)
            val now = PcData.volume(v) ?: continue // está cerrado: ya se le pondrá
            if (!like(now, v) || !like(Directo.state(v), v.optJSONObject("directo") ?: v)) return 0
            n++
        }
        return n
    }

    /** De estas teclas, las del que está puesto (puede estar en dos páginas). Si valen varios, el último que se ha tocado o el que tiene más programas abiertos. */
    fun lit(all: Map<String, JSONObject>): Set<String> {
        val n = all.mapValues { matches(it.value.optJSONArray("vols")) }.filterValues { it > 0 }
        val best = last.takeIf { it in n } ?: n.maxByOrNull { it.value }?.key ?: return emptySet()
        fun which(id: String) = all.getValue(id).let { it.optString("para") + it.optJSONArray("vols") }
        return n.keys.filter { which(it) == which(best) }.toSet()
    }
}
