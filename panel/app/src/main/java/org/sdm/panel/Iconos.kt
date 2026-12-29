package org.sdm.panel

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Base64
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** El icono de cada programa del ordenador, tal como lo enseña su sistema. Lo manda SDM Escritorio, y se guarda mientras siga conectado. */
object Iconos {
    /** [png]: el mismo, para el editor. [tone]: su color más vivo (0: es gris). */
    class Icono(val image: Bitmap, val png: ByteArray, val tone: Int)

    private class Got(val icon: Icono?)
    private val got = ConcurrentHashMap<String, Got>()
    private val asked: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val line = Executors.newSingleThreadExecutor { Thread(it, "sdm-iconos").apply { isDaemon = true } }
    /** Con qué ordenador se está: lo que llegue tarde de otro ya no vale. */
    @Volatile private var turn = 0
    /** Ha llegado uno que hacía falta. */
    var onReady: (() -> Unit)? = null

    /** El de un programa que está sonando, si ya se tiene. Si no, se pide y, cuando llega, avisa. */
    fun of(id: String, name: String): Icono? {
        val k = "suena\n$id\n$name"
        got[k]?.let { return it.icon }
        if (AgentLink.knows("iconos") && asked.add(k)) line.execute { if (get(id, name, true) != null) onReady?.invoke() }
        return null
    }

    /** El de un programa que suena ([sound]) o el de una aplicación instalada, esperando a que llegue. null: no tiene. */
    fun get(id: String, name: String, sound: Boolean): Icono? {
        val k = (if (sound) "suena" else "app") + "\n$id\n$name"
        got[k]?.let { return it.icon }
        if (!AgentLink.knows("iconos")) return null
        val now = turn
        val r = AgentLink.request(JSONObject().put("t", "icon").put("app", id).put("name", name).put("sound", sound))
        if (r == null) { asked.remove(k); return null }
        val i = r.optString("png").takeIf { it.isNotEmpty() }?.let { read(Base64.decode(it, Base64.DEFAULT)) }
        if (now == turn) got[k] = Got(i)
        return i
    }

    fun clear() { turn++; got.clear(); asked.clear() }

    private fun read(b: ByteArray): Icono? = try {
        PcData.picture(b)?.let { p ->
            val w = p.width; val h = p.height
            val px = IntArray(w * h).also { p.getPixels(it, 0, w, 0, 0, w, h) }
            box(px, w, h)?.let { (x, y, side) ->
                val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
                Canvas(out).drawBitmap(p, -x.toFloat(), -y.toFloat(), null)
                Icono(out, java.io.ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(), tone(px))
            }
        }
    } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }

    /** El cuadrado que ocupa lo dibujado (x, y, lado): unos iconos traen mucho margen y otros ninguno, y juntos parecerían de distinto tamaño. */
    internal fun box(px: IntArray, w: Int, h: Int): Triple<Int, Int, Int>? {
        var l = w; var t = h; var r = -1; var b = -1
        for (y in 0 until h) for (x in 0 until w) if (px[y * w + x] ushr 24 > 24) { if (x < l) l = x; if (x > r) r = x; if (y < t) t = y; if (y > b) b = y }
        if (r < 0) return null
        val side = maxOf(r - l, b - t) + 1
        return Triple(l - (side - (r - l + 1)) / 2, t - (side - (b - t + 1)) / 2, side)
    }

    /** El color que más se ve en él, con la fuerza justa para llenar una tecla con letras blancas. 0: casi todo es gris, blanco o negro. */
    internal fun tone(px: IntArray): Int {
        val weight = FloatArray(24); val hue = FloatArray(24); var all = 0
        for (c in px) {
            if (c ushr 24 < 128) continue
            all++
            val r = (c shr 16 and 255) / 255f; val g = (c shr 8 and 255) / 255f; val b = (c and 255) / 255f
            val hi = maxOf(r, g, b); val span = hi - minOf(r, g, b)
            if (hi < 0.2f || span / hi < 0.3f) continue
            val h = 60 * (if (hi == r) (g - b) / span + 6 else if (hi == g) (b - r) / span + 2 else (r - g) / span + 4) % 360
            val at = (h / 15).toInt().coerceIn(0, 23)
            weight[at] += span; hue[at] += span * h
        }
        val best = weight.indices.maxBy { weight[it] }
        if (weight[best] < all * 0.04f) return 0
        val h = hue[best] / weight[best]
        // Los amarillos y verdes claros, más oscuros: el blanco tiene que leerse encima.
        val v = if (h in 40f..200f) 0.56f else 0.74f; val s = 0.72f
        fun part(n: Int): Int { val k = (n + h / 60) % 6; return Math.round((v - v * s * minOf(k, 4 - k, 1f).coerceAtLeast(0f)) * 255) }
        return (255 shl 24) or (part(5) shl 16) or (part(3) shl 8) or part(1)
    }
}
