package org.sdm.panel

import org.json.JSONObject

/**
 * Las páginas que se llenan solas: una tecla de volumen por cada programa con sonido que esté abierto en el ordenador.
 *
 * El que se abre va al final, y al cerrarse uno los de detrás se corren para no dejar huecos. Con el dedo puesto no se mueve
 * nada: eso lo mira quien la llena (MainActivity.fillVolumes).
 */
class VolumePages {
    private val seats = HashMap<String, List<String>>()
    private var last: Deck? = null
    private var from: Deck? = null
    private var seen = ""

    /** [d] con esas páginas llenas. Si no ha cambiado nada, el mismo de la última vez. */
    @JvmOverloads fun fill(d: Deck, apps: List<PcData.App>, icon: (PcData.App) -> Iconos.Icono? = { null }): Deck {
        if (d.pages.none { it.volumes }) { last = null; from = null; seats.clear(); return d }
        val pages = d.pages.map { p ->
            if (!p.volumes) return@map p
            val list = apps.filter { it.id !in p.hidden }
            val now = sit(seats[p.id].orEmpty(), list.map { it.id }).also { seats[p.id] = it }
            Page(p.name, place(now, p.where, icon) { id -> list.first { it.id == id } }, false, p.id, p.backdrop, true, p.hidden, p.where)
        }
        val sign = pages.filter { it.volumes }.joinToString("|") { p -> p.id + p.keys.joinToString { "${it.pos},${it.image != null},${it.action}" } }
        last?.let { if (from === d && sign == seen) return it }
        from = d; seen = sign
        return Deck(d.cols, d.rows, pages, d.raw, d.brightness, d.skin).also { last = it }
    }

    companion object {
        /** En qué orden van. */
        fun sit(was: List<String>, now: List<String>): List<String> = was.filter { it in now } + now.filter { it !in was }

        /** Las que van en una fila como mucho: más estrechas, cuesta acertar con el dedo. */
        private const val ACROSS = 8

        /** Dónde va cada una de [n]. Entre todas llenan la pantalla: en una sola fila mientras se pueda, que cuanto más altas mejor se ajustan. (Igual que volSeats, en el editor.) */
        fun spots(n: Int): List<Seat> {
            val rows = ((n + ACROSS - 1) / ACROSS).coerceIn(1, 4); val all = n.coerceAtMost(rows * ACROSS)
            return (0 until rows).flatMap { r -> val cols = all / rows + if (r < all % rows) 1 else 0; List(cols) { Seat(it, cols, r, rows) } }
        }

        fun place(seats: List<String>, where: String = "", icon: (PcData.App) -> Iconos.Icono? = { null }, app: (String) -> PcData.App): List<Key> =
            seats.zip(spots(seats.size)).mapIndexed { i, (id, spot) ->
                val a = app(id); val pic = icon(a)
                Key(pos = i, w = 1, h = 1, label = a.name, icon = "", color = color(id, pic?.tone ?: 0), textColor = -1, gotoPage = null, image = pic?.image, folderPage = null,
                    action = JSONObject().put("type", "volume").put("app", id).put("name", a.name).also { if (where.isNotEmpty()) it.put("donde", where) }, seat = spot)
            }

        // Los más conocidos, de su color; los demás, del de su icono y, si no tiene, siempre del mismo.
        private val KNOWN = listOf("spotify" to 0xFF30A46C, "discord" to 0xFF5B62D8, "firefox" to 0xFFD9560B, "chrome" to 0xFF0A7BE0, "obs" to 0xFF5A6072, "safari" to 0xFF0A7BE0, "twitch" to 0xFF8E4EC6, "sonidos-del-sistema" to 0xFF5A6072)
        private val OTHERS = longArrayOf(0xFF8E4EC6, 0xFFD6409F, 0xFF3E63DD, 0xFFE5484D, 0xFF0F9385, 0xFFA3704C)
        fun color(id: String, tone: Int = 0): Int = KNOWN.firstOrNull { it.first in id }?.second?.toInt() ?: if (tone != 0) tone else OTHERS[Math.floorMod(id.hashCode(), OTHERS.size)].toInt()
    }
}
