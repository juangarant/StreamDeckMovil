package org.sdm.panel

import org.json.JSONObject

/**
 * Las páginas que se llenan solas: una tecla de volumen por cada programa que suena en el ordenador.
 *
 * Cada programa se queda en su sitio mientras esté: el que llega ocupa el primer hueco y el que se va lo deja libre, sin
 * mover a los demás. Solo se juntan cuando nadie está mirando la página.
 */
class VolumePages {
    private val seats = HashMap<String, List<String?>>()
    private var last: Deck? = null
    private var from: Deck? = null
    private var seen = ""

    /** [d] con esas páginas llenas. Si no ha cambiado nada, el mismo de la última vez. [page]: la que se está viendo. */
    @JvmOverloads fun fill(d: Deck, apps: List<PcData.App>, page: Int, icon: (PcData.App) -> Iconos.Icono? = { null }): Deck {
        if (d.pages.none { it.volumes }) { last = null; from = null; seats.clear(); return d }
        val pages = d.pages.mapIndexed { i, p ->
            if (!p.volumes) return@mapIndexed p
            val list = apps.filter { it.id !in p.hidden }
            val now = sit(seats[p.id].orEmpty(), list.map { it.id }, i == page).also { seats[p.id] = it }
            Page(p.name, place(now, d.cols, d.rows, p.where, icon) { id -> list.first { it.id == id } }, false, p.id, p.backdrop, true, p.hidden, p.where)
        }
        val sign = pages.filter { it.volumes }.joinToString("|") { p -> p.id + p.keys.joinToString { "${it.pos},${it.w},${it.h},${it.image != null},${it.action}" } }
        last?.let { if (from === d && sign == seen) return it }
        from = d; seen = sign
        return Deck(d.cols, d.rows, pages, d.raw, d.brightness, d.skin).also { last = it }
    }

    companion object {
        /** Quién va en cada sitio (null: libre). */
        fun sit(was: List<String?>, now: List<String>, watched: Boolean): List<String?> {
            val out = was.map { it?.takeIf { id -> id in now } }.toMutableList()
            if (!watched) out.removeAll { it == null }
            for (id in now) if (id !in out) { val free = out.indexOf(null); if (free < 0) out.add(id) else out[free] = id }
            while (out.isNotEmpty() && out.last() == null) out.removeAt(out.size - 1)
            return out
        }

        /** Lo más altas que se pueda, que así se ajustan mejor: una fila mientras quepan en ella. */
        fun place(seats: List<String?>, cols: Int, rows: Int, where: String = "", icon: (PcData.App) -> Iconos.Icono? = { null }, app: (String) -> PcData.App): List<Key> {
            val w = (cols / 6).coerceAtLeast(1); val across = cols / w
            val bands = ((seats.size + across - 1) / across).coerceIn(1, rows)
            val tops = IntArray(bands + 1); for (b in 0 until bands) tops[b + 1] = tops[b] + rows / bands + if (b < rows % bands) 1 else 0
            return seats.withIndex().mapNotNull { (i, id) ->
                val b = i / across
                if (id == null || b >= bands) return@mapNotNull null
                val a = app(id); val pic = icon(a)
                Key(pos = tops[b] * cols + i % across * w, w = w, h = tops[b + 1] - tops[b], label = a.name, icon = "", color = color(id, pic?.tone ?: 0), textColor = -1, gotoPage = null, image = pic?.image, folderPage = null,
                    action = JSONObject().put("type", "volume").put("app", id).put("name", a.name).also { if (where.isNotEmpty()) it.put("donde", where) })
            }
        }

        // Los más conocidos, de su color; los demás, del de su icono y, si no tiene, siempre del mismo.
        private val KNOWN = listOf("spotify" to 0xFF30A46C, "discord" to 0xFF5B62D8, "firefox" to 0xFFD9560B, "chrome" to 0xFF0A7BE0, "obs" to 0xFF5A6072, "safari" to 0xFF0A7BE0, "twitch" to 0xFF8E4EC6, "sonidos-del-sistema" to 0xFF5A6072)
        private val OTHERS = longArrayOf(0xFF8E4EC6, 0xFFD6409F, 0xFF3E63DD, 0xFFE5484D, 0xFF0F9385, 0xFFA3704C)
        fun color(id: String, tone: Int = 0): Int = KNOWN.firstOrNull { it.first in id }?.second?.toInt() ?: if (tone != 0) tone else OTHERS[Math.floorMod(id.hashCode(), OTHERS.size)].toInt()
    }
}
