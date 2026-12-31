package org.sdm.panel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** El sitio de una tecla que no va por la cuadrícula: el hueco [col] de los [cols] que tiene su fila, que es la [row] de [rows]. Entre todas llenan la pantalla. */
class Seat(val col: Int, val cols: Int, val row: Int, val rows: Int)

/** Una tecla de la cuadrícula. pos = fila * columnas + columna; w/h = celdas que ocupa. */
class Key(
    val pos: Int,
    val w: Int,
    val h: Int,
    val label: String,
    val icon: String,
    val color: Int,
    val textColor: Int,
    /** Si la tecla cambia de página, índice de destino (se resuelve en el móvil, sin esperar al ordenador). BACK = página anterior. */
    val gotoPage: Int?,
    /** Imagen propia (en lugar del emoji). */
    val image: Bitmap?,
    /** Si la tecla es una carpeta, índice de la página que contiene. */
    val folderPage: Int?,
    /** La acción completa (JSON), para ejecutarla en el propio móvil sin ordenador. */
    val action: JSONObject? = null,
    /** Su imagen es un icono de la biblioteca: de un solo color, que se le puede cambiar. */
    val tintable: Boolean = false,
    /** Su imagen (una foto) llena toda la tecla. */
    val full: Boolean = false,
    /** Su imagen se mueve (un GIF). null: no, o este Android no sabe moverla y se ve quieta. */
    val motion: android.graphics.drawable.Drawable? = null,
    /** Una tecla que alterna: cómo se ve después del primer toque (su nombre, su icono y su color; lo demás es igual). */
    val other: Key? = null,
    /** De una página que se llena sola: su sitio. Entonces [pos] solo es su número. */
    val seat: Seat? = null,
) {
    companion object { const val BACK = -2 }
}

/** Estado en vivo de una tecla (p. ej. «grabando»): si está encendida, lo que dice en lugar de su nombre, el número que enseña en lugar de su icono y si va tachada (un audio silenciado). */
data class KeyState @JvmOverloads constructor(val on: Boolean, val label: String?, val icon: String?, val off: Boolean = false, /** Mezclador: dónde está el volumen (0..1; algo más si en OBS pasa de 0 dB). -1 = no es un mezclador. */ val vol: Float = -1f, /** Una tecla que alterna, después del primer toque. */ val alt: Boolean = false)

/** [id]: el nombre propio que le da el editor. Así se la reconoce aunque cambie de sitio o de nombre. [backdrop]: su fondo, si no es el de todas.
 * [volumes]: se llena sola con los programas que suenan en el ordenador (VolumePages), menos los de [hidden]. */
class Page(val name: String, val keys: List<Key>, val isFolder: Boolean, val id: String = "", val backdrop: Backdrop? = null, val volumes: Boolean = false, val hidden: Set<String> = emptySet(), /** Dónde cambian el volumen sus teclas (Directo.kt). */ val where: String = "")

/** Configuración completa. raw es el JSON original, que se guarda tal cual en el móvil. */
class Deck(val cols: Int, val rows: Int, val pages: List<Page>, val raw: String, val brightness: Float, val skin: Skin = Skin(null)) {

    /** Dónde está aquí la página que en [was] era la [i]. -1 = ya no está. */
    fun find(i: Int, was: Deck): Int {
        val id = was.pages.getOrNull(i)?.id.orEmpty()
        return if (id.isEmpty()) i else pages.indexOfFirst { it.id == id }
    }

    companion object {
        /** Una página que se llena sola con los volúmenes de los programas. */
        fun auto(p: JSONObject) = p.optBoolean("volumenes") && !p.optBoolean("folder")

        fun parse(text: String): Deck {
            val o = JSONObject(text)
            val cols = o.optInt("cols", 6).coerceIn(1, 12)
            val rows = o.optInt("rows", 3).coerceIn(1, 8)
            val pj = o.optJSONArray("pages") ?: JSONArray()
            val pages = ArrayList<Page>()
            for (i in 0 until pj.length()) {
                val p = pj.optJSONObject(i) ?: continue
                val kj = p.optJSONArray("keys")?.takeIf { !auto(p) } ?: JSONArray()
                val keys = ArrayList<Key>()
                for (j in 0 until kj.length()) {
                    val k = kj.optJSONObject(j) ?: continue
                    val pos = k.optInt("pos", j)
                    if (pos < 0 || pos >= cols * rows) continue
                    val action = k.optJSONObject("action")
                    val goto = if (action != null && action.optString("type") == "page") {
                        if (action.optString("to") == "back") Key.BACK else action.optInt("to", 1) - 1
                    } else null
                    // «f»: de dónde salen el nombre, el icono y el color.
                    fun face(f: JSONObject, other: Key?): Key {
                        val src = f.optString("image", "")
                        val image = image(src)
                        return Key(
                            pos = pos,
                            w = k.optInt("w", 1).coerceIn(1, cols - pos % cols),
                            h = k.optInt("h", 1).coerceIn(1, rows - pos / cols),
                            label = f.optString("label", ""),
                            icon = f.optString("icon", ""),
                            color = Skin.color(f.optString("color", ""), 0xFF2A2F3A.toInt()),
                            textColor = Skin.color(f.optString("text_color", ""), Color.WHITE),
                            gotoPage = goto,
                            image = image,
                            folderPage = if (action != null && action.optString("type") == "folder") action.optInt("page", 0) - 1 else null,
                            action = action,
                            tintable = f.optString("svg").let { it.isNotEmpty() && it != "programa" }, // el icono de un programa va con sus colores
                            full = image != null && f.optBoolean("lleno"),
                            motion = if (image != null && src.startsWith("data:image/gif")) motion(src) else null,
                            other = other,
                        )
                    }
                    keys.add(face(k, if (action?.optString("type") == "alterna") k.optJSONObject("otra")?.let { face(it, null) } else null))
                }
                pages.add(Page(p.optString("name", "Página ${i + 1}"), keys, p.optBoolean("folder", false), p.optString("id"), Backdrop.of(p.optJSONObject("fondo"), o.optJSONObject("fotos")),
                    auto(p), p.optJSONObject("ocultos")?.keys()?.asSequence()?.toSet() ?: emptySet(), p.optString("donde")))
            }
            // Al final, como el editor: las teclas de carpeta dicen el número de su página, y así no cambia.
            if (pages.none { !it.isFolder }) pages.add(Page("Inicio", emptyList(), false))
            val bright = o.optDouble("brightness", -1.0).toFloat()
            return Deck(cols, rows, pages, o.toString(), if (bright in 0.05f..1f) bright else -1f, Skin(o.optJSONObject("aspecto"), o.optJSONObject("fotos")))
        }

        /** Un GIF, en movimiento (Android 9 en adelante). Más pequeño de lo que viene, si es más grande que una tecla. */
        private fun motion(s: String): android.graphics.drawable.Drawable? {
            if (android.os.Build.VERSION.SDK_INT < 28) return null
            return try {
                val b = java.nio.ByteBuffer.wrap(Base64.decode(s.substring(s.indexOf("base64,") + 7), Base64.DEFAULT))
                android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(b)) { d, info, _ ->
                    val m = 420f / maxOf(info.size.width, info.size.height)
                    if (m < 1f) d.setTargetSize((info.size.width * m).toInt().coerceAtLeast(1), (info.size.height * m).toInt().coerceAtLeast(1))
                }.takeIf { it is android.graphics.drawable.Animatable }
            } catch (_: Throwable) { null } // un GIF raro: queda su primer fotograma
        }

        fun image(s: String): Bitmap? {
            val i = s.indexOf("base64,")
            if (i < 0) return null
            return try {
                val b = Base64.decode(s.substring(i + 7), Base64.DEFAULT)
                BitmapFactory.decodeByteArray(b, 0, b.size)
            } catch (_: Exception) { null }
        }
    }
}

/** Páginas que salen solas al usar una app del ordenador: a cuál cambiar y cuándo volver a la de antes. */
class AutoPage {
    private var back = -1
    private var shown = -1

    fun reset() { back = -1 }

    /** [page]: la que se ve. [target]: la de la app que hay delante (-1 = no tiene). Devuelve a cuál cambiar, o null. */
    fun next(page: Int, target: Int): Int? {
        if (page != shown) back = -1 // te has ido tú a otra: ya no se vuelve a la de antes
        if (target < 0) return back.takeIf { it >= 0 }.also { back = -1 }
        shown = target
        if (target == page) return null
        if (back < 0) back = page
        return target
    }
}

/** La "memoria": la última configuración recibida se guarda en el móvil y sobrevive a reinicios. */
object Store {
    private const val NAME = "layout.json"

    fun load(ctx: Context): Deck {
        for (f in listOf(File(ctx.filesDir, NAME), File(ctx.filesDir, "$NAME.prev"))) {
            if (f.exists()) try { return Deck.parse(f.readText()) } catch (_: Exception) { }
        }
        return Deck.parse(ctx.assets.open("layout_default.json").bufferedReader().use { it.readText() })
    }

    /** Escritura atómica: si se corta la luz a mitad, queda la versión anterior intacta. Si no se puede, lanza el error (el editor avisa). */
    fun save(ctx: Context, deck: Deck) {
        val dir = ctx.filesDir
        val cur = File(dir, NAME)
        val tmp = File(dir, "$NAME.tmp")
        FileOutputStream(tmp).use {
            it.write(deck.raw.toByteArray(Charsets.UTF_8))
            it.fd.sync()
        }
        if (cur.exists()) cur.copyTo(File(dir, "$NAME.prev"), overwrite = true)
        if (!tmp.renameTo(cur)) throw java.io.IOException("no se puede escribir en el móvil")
    }
}
