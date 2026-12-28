package org.sdm.panel

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Los colores de una tecla: su tapa, lo que lleva escrito, su icono y, en el neón, la luz del borde. */
class Tint(val fill: Int, val ink: Int, val icon: Int, val glow: Int)

/**
 * El aspecto del panel: lo que se elige en «Personalizar» («aspecto» en la configuración). Sin nada elegido, el de siempre.
 * El editor lo dibuja con estas mismas cuentas (shared/editor.html, «El aspecto»): si se cambia algo aquí, allí también.
 */
class Skin(o: JSONObject?, photos: JSONObject? = null) {
    enum class Style { RELIEF, FLAT, GLASS, NEON, PLAIN }
    enum class Tone { VIVID, PASTEL, DARK, ONE, THEME }

    val style = when (o?.optString("estilo")) { "plana" -> Style.FLAT; "cristal" -> Style.GLASS; "neon" -> Style.NEON; "sobria" -> Style.PLAIN; else -> Style.RELIEF }
    val tone = when (o?.optString("colores")) { "pastel" -> Tone.PASTEL; "oscuros" -> Tone.DARK; "uno" -> Tone.ONE; "tema" -> Tone.THEME; else -> Tone.VIVID }
    /** El color de todas las teclas, si se ha pedido uno solo. */
    private val one = color(o?.optString("color"), 0xFF3E63DD.toInt())
    /** Los colores del tema: el primero, para los grises; los demás, repartidos por tonos. */
    private val palette = o?.optJSONArray("paleta")?.let { l -> IntArray(l.length()) { color(l.optString(it), BG) } } ?: IntArray(0)
    /** Las pegatinas de las esquinas de las teclas: cada tecla lleva la que le toca por su sitio. */
    val stickers = o?.optJSONArray("adorno")?.let { l -> (0 until minOf(l.length(), 8)).mapNotNull { Shape.of(l.optJSONArray(it)) ?: Shape.picture(l.optString(it)) } }.orEmpty()
    /** La curva de las esquinas de una tecla y el hueco que hay entre ellas, en dp. */
    val radius = when (o?.optString("forma")) { "recta" -> 4f; "suave" -> 22f; "redonda" -> 30f; else -> 14f }
    val gap = when (o?.optString("separacion")) { "junta" -> 3f; "amplia" -> 14f; else -> 8f }
    /** Cuánto se aparta el nombre de los lados y de abajo: con las esquinas muy curvas, algo más. */
    val side = 6f + (radius - 14f).coerceAtLeast(0f) * 0.22f
    val foot = 8f + (radius - 14f).coerceAtLeast(0f) * 0.1f
    /** La letra de las teclas: la de siempre («») o una de [FONTS]. */
    val font = o?.optString("letra")?.takeIf { it in FONTS } ?: ""
    /** El tamaño de los nombres (1 = el de siempre). 0: no se ven. */
    val names = when (o?.optString("nombres")) { "pequenos" -> 0.82f; "grandes" -> 1.25f; "no" -> 0f; else -> 1f }
    /** ¿Se ven los huecos vacíos? */
    val holes = o?.optBoolean("huecos", true) ?: true
    val backdrop = Backdrop.of(o?.optJSONObject("fondo"), photos)

    /** El panel de una carpeta, a juego con el fondo. */
    val folder = backdrop?.let { mix(it.base, Color.WHITE, if (it.light) 0.5f else 0.1f) } ?: PANEL

    private fun toned(c: Int) = when (tone) {
        Tone.VIVID -> c
        Tone.PASTEL -> pastel(c)
        Tone.DARK -> mix(c, NIGHT, 0.45f)
        Tone.ONE -> one
        Tone.THEME -> if (palette.size < 2) c else {
            val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF; val top = maxOf(r, g, b); val d = top - minOf(r, g, b)
            if (d < 40) palette[0] else {
                val hue = (if (top == r) (g - b).toDouble() / d + 6 else if (top == g) (b - r).toDouble() / d + 2 else (r - g).toDouble() / d + 4) * 60
                palette[1 + ((hue + 20) % 360 / 360 * (palette.size - 1)).toInt()]
            }
        }
    }

    /** Los colores de una tecla. [text]: el de su texto. [base]: el de lo que tiene detrás. */
    fun tint(color: Int, text: Int, base: Int): Tint {
        val c = toned(color); val deep = mix(c, Color.BLACK, 0.72f)
        return when (style) {
            Style.GLASS -> (if (luma(mix(base, c, 0.5f)) > 150) deep else Color.WHITE).let { Tint(c, it, it, c) }
            Style.NEON -> raise(c, 150f).let { Tint(c, mix(it, Color.WHITE, 0.78f), mix(it, Color.WHITE, 0.2f), it) }
            Style.PLAIN -> if (luma(base) > 150) Tint(c, INK, lower(c, 110f), c) else Tint(c, SNOW, raise(c, 150f), c)
            else -> (when (tone) { Tone.VIVID -> text; Tone.PASTEL -> deep; Tone.DARK -> mix(c, Color.WHITE, 0.82f); Tone.ONE -> if (luma(c) > 150) 0xFF111111.toInt() else Color.WHITE; Tone.THEME -> if (luma(c) > 150) deep else Color.WHITE }).let { Tint(c, it, it, c) }
        }
    }

    companion object {
        /** Las letras que se pueden elegir (assets/letra-….ttf). */
        val FONTS = setOf("redonda", "futurista", "pixel", "mano", "elegante")
        const val BG = 0xFF0B0D11.toInt()
        const val PANEL = 0xFF1A1F2A.toInt()
        const val INK = 0xFF1B2030.toInt()
        const val SNOW = 0xFFE9EDF6.toInt()
        private const val NIGHT = 0xFF12151D.toInt()

        fun mix(a: Int, b: Int, t: Float): Int {
            fun ch(sh: Int) = (((a shr sh) and 0xFF) + ((((b shr sh) and 0xFF) - ((a shr sh) and 0xFF)) * t)).toInt()
            return Color.argb((a ushr 24) and 0xFF, ch(16), ch(8), ch(0))
        }
        fun luma(c: Int) = 0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)
        /** El mismo color, aclarado (o, en [lower], oscurecido) lo justo para llegar a esa luz. */
        fun raise(c: Int, to: Float) = luma(c).let { if (it < to) mix(c, Color.WHITE, (to - it) / (255f - it)) else c }
        fun lower(c: Int, to: Float) = luma(c).let { if (it > to) mix(c, Color.BLACK, 1f - to / it) else c }
        /** En pastel, los grises se quedan casi blancos: como los demás, pero sin color, parecerían apagados. */
        private fun pastel(c: Int): Int {
            val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            return raise(c, 205f + 30f * (1f - ((maxOf(r, g, b) - minOf(r, g, b)) / 90f).coerceAtMost(1f)))
        }
        /** La tapa de una tecla sobria: algo más clara que el fondo; si es un fondo a media luz, más oscura, para que se lea lo de encima. */
        fun plainCap(base: Int) = if (luma(base) < 64) mix(base, Color.WHITE, 0.09f) else mix(base, Color.BLACK, 0.5f)
        fun alpha(c: Int, a: Float) = (c and 0xFFFFFF) or ((a * 255).toInt().coerceIn(0, 255) shl 24)
        fun color(s: String?, def: Int) = if (s.isNullOrEmpty()) def else try { Color.parseColor(s) } catch (_: IllegalArgumentException) { def }
    }
}

/** Un dibujo de un tema: trazos de color, de -50 a 50 con el centro en el 0. Vienen en la configuración (los hace el editor). */
class Shape private constructor(private val parts: List<Pair<List<Any>, Int>>, private val picture: String = "") {
    /** Una imagen de quien lo usa, en lugar de un dibujo. */
    private val bmp by lazy(LazyThreadSafetyMode.NONE) { if (picture.isEmpty()) null else Deck.image(picture) }
    private val spot = RectF()
    private val paths by lazy(LazyThreadSafetyMode.NONE) { parts.map { (s, col) -> path(s) to col } }

    /** Con el centro en ([x], [y]), de [size] de lado, girado [turn] grados. */
    fun draw(c: Canvas, p: Paint, x: Float, y: Float, size: Float, turn: Float = 0f, alpha: Float = 1f) {
        c.save(); c.translate(x, y); if (turn != 0f) c.rotate(turn); c.scale(size / 100f, size / 100f)
        bmp?.let { b -> val k = 100f / maxOf(b.width, b.height); spot.set(-b.width * k / 2, -b.height * k / 2, b.width * k / 2, b.height * k / 2); p.isFilterBitmap = true; p.color = Skin.alpha(Color.BLACK, alpha); c.drawBitmap(b, null, spot, p) }
        for ((d, col) in paths) { p.color = Skin.alpha(col, alpha); c.drawPath(d, p) }
        c.restore()
    }

    companion object {
        fun picture(s: String): Shape? = if (s.startsWith("data:image/")) Shape(emptyList(), s) else null
        fun of(l: JSONArray?): Shape? = if (l == null) null else (0 until minOf(l.length(), 24)).mapNotNull { i -> l.optJSONArray(i)?.let { a -> read(a.optString(0))?.let { it to Skin.color(a.optString(1), Color.WHITE) } } }.takeIf { it.isNotEmpty() }?.let { Shape(it) }

        /** «M x y», «L x y», «C a b c d x y» y «Z», separados por espacios. null: no se entiende. */
        private fun read(s: String): List<Any>? {
            val out = ArrayList<Any>(); var left = 0
            for (w in s.split(' ')) {
                if (w.length == 1 && w[0] in "MLCZ") { if (left != 0) return null; out.add(w[0]); left = when (w[0]) { 'C' -> 6; 'Z' -> 0; else -> 2 } }
                else { if (left-- == 0) return null; out.add(w.toFloatOrNull() ?: return null) }
            }
            return out.takeIf { left == 0 && it.firstOrNull() == 'M' }
        }
        private fun path(l: List<Any>): Path {
            val d = Path(); var i = 0
            fun n() = l[i++] as Float
            while (i < l.size) when (l[i++]) { 'M' -> d.moveTo(n(), n()); 'L' -> d.lineTo(n(), n()); 'C' -> d.cubicTo(n(), n(), n(), n(), n(), n()); else -> d.close() }
            return d
        }
    }
}

/**
 * Un fondo: un degradado («c», con el ángulo «a»), sus luces («luces»: x, y, ancho, alto, color, fuerza) y un dibujo («trama»);
 * una foto («foto» es su nombre en las «fotos» de la configuración) o una obra de las que vienen con la app («obra»), oscurecida lo que diga «velo». «b» es su color a ojo, que
 * calcula el editor. Con «mueve», las luces van a la deriva, el dibujo flota y las fotos se acercan y se alejan muy despacio.
 */
class Backdrop private constructor(private val o: JSONObject, private val photo: String) {
    val base = Skin.color(o.optString("b"), Skin.BG)
    /** Lo que va encima se escribe en oscuro. */
    val light = Skin.luma(base) > 150
    /** Para reconocerlo aunque la configuración se haya vuelto a leer. */
    val id = java.util.UUID.nameUUIDFromBytes(o.toString().toByteArray()).toString() // corto: se mira en cada fotograma
    val moves = o.optBoolean("mueve")
    private val art = o.optString("obra")
    private val flat = photo.isNotEmpty() || art.isNotEmpty()

    /** Ya dibujado, para una pantalla de [w] × [h]. Las fotos y los degradados, algo más pequeños: no se nota y pesan la tercera parte. */
    fun bitmap(w: Int, h: Int): Bitmap {
        val s = if (art.isNotEmpty()) 0.8f else if (scene.isNotEmpty() || (o.has("trama") && !moves)) 1f else 0.6f
        val b = Bitmap.createBitmap((w * s).toInt().coerceAtLeast(1), (h * s).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        paint(Canvas(b), b.width.toFloat(), b.height.toFloat())
        return b
    }

    fun paint(c: Canvas, w: Float, h: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG or Paint.FILTER_BITMAP_FLAG)
        c.drawColor(base)
        if (flat) {
            val b = (if (art.isNotEmpty()) open(art) else Deck.image(photo)) ?: return
            val s = maxOf(w / b.width, h / b.height); val pw = b.width * s; val ph = b.height * s
            c.drawBitmap(b, null, RectF((w - pw) / 2, (h - ph) / 2, (w + pw) / 2, (h + ph) / 2), p)
            p.color = Color.argb((o.optDouble("velo", 0.0).coerceIn(0.0, 0.9) * 255).toInt(), 0, 0, 0)
            c.drawRect(0f, 0f, w, h, p)
            // Arriba y abajo, donde van la barra y las pestañas, algo más de velo: se leen sobre cualquier foto.
            val veil = if (light) Color.WHITE else Color.BLACK
            for (up in booleanArrayOf(true, false)) {
                val y = if (up) 0f else h; val to = if (up) h * 0.13f else h * 0.87f
                p.color = Color.BLACK; p.shader = LinearGradient(0f, y, 0f, to, Skin.alpha(veil, if (light) 0.85f else 0.45f), Skin.alpha(veil, 0f), Shader.TileMode.CLAMP)
                c.drawRect(0f, minOf(y, to), w, maxOf(y, to), p)
            }
            return
        }
        val cs = o.optJSONArray("c").list { Skin.color(it as? String, base) }
        if (cs.size > 1) {
            // Las mismas cuentas que «linear-gradient» en una web.
            val a = Math.toRadians(o.optDouble("a", 180.0)); val dx = sin(a).toFloat(); val dy = -cos(a).toFloat(); val l = (abs(w * dx) + abs(h * dy)) / 2
            p.shader = LinearGradient(w / 2 - dx * l, h / 2 - dy * l, w / 2 + dx * l, h / 2 + dy * l, cs.toIntArray(), FloatArray(cs.size) { it / (cs.size - 1f) }, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p)
        }
        p.shader = null
        if (!moves) { lights(c, w, h, 0f); pattern(c, w, h, 0f); scene(c, w, h, 0f, null) } else scene(c, w, h, 0f, true) // con movimiento, lo demás va aparte: [live]
    }

    /** Lo que se mueve, encima del dibujo ya hecho. [t]: segundos. */
    fun live(c: Canvas, w: Float, h: Float, t: Float) { if (!flat) { lights(c, w, h, t); pattern(c, w, h, t); scene(c, w, h, t, false) } }
    /** Dónde va el dibujo hecho: una foto con movimiento ocupa un poco más que la pantalla, y va cambiando. */
    fun place(screen: RectF, t: Float, out: RectF) {
        out.set(screen)
        if (!moves || !flat) return
        val z = 0.045f - 0.035f * cos(t * TURN / 48f); val dx = screen.width() * z; val dy = screen.height() * z; val x = dx * 0.7f * sin(t * TURN / 71f)
        out.set(screen.left - dx + x, screen.top - dy, screen.right + dx + x, screen.bottom + dy)
    }

    private class Light(val x: Float, val y: Float, val rx: Float, val ry: Float, val paint: Paint)
    private val lights by lazy {
        o.optJSONArray("luces").list { it as? JSONArray }.mapNotNull { g ->
            if (g == null || g.length() < 6 || g.optDouble(2, 0.0) <= 0 || g.optDouble(3, 0.0) <= 0) return@mapNotNull null
            val col = Skin.color(g.optString(4), Color.WHITE); val f = g.optDouble(5, 0.0).toFloat()
            Light(g.optDouble(0, 0.0).toFloat(), g.optDouble(1, 0.0).toFloat(), g.optDouble(2, 0.0).toFloat(), g.optDouble(3, 0.0).toFloat(),
                Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { shader = RadialGradient(0f, 0f, 1f, FALL.map { Skin.alpha(col, f * it) }.toIntArray(), STEPS, Shader.TileMode.CLAMP) })
        }
    }
    /** Cada luz da vueltas a su aire, sin alejarse mucho de su sitio. */
    private fun lights(c: Canvas, w: Float, h: Float, t: Float) {
        for ((i, l) in lights.withIndex()) {
            val a = t * TURN / (26f + 7f * i)
            c.save(); c.translate((l.x + 0.09f * sin(a)) * w, (l.y + 0.11f * sin(a * 0.7f)) * h); c.scale(l.rx * w, l.ry * h)
            c.drawRect(-1f, -1f, 1f, 1f, l.paint)
            c.restore()
        }
    }

    private class Put(val shape: Shape, val x: Float, val y: Float, val size: Float, val turn: Float, val a: Float, val fixed: Boolean)
    /** Los dibujos de la escena («dibujos») y dónde va cada uno («pon»). */
    private val scene by lazy {
        val shapes = HashMap<String, Shape?>(); val all = o.optJSONObject("dibujos")
        o.optJSONArray("pon").list { it as? JSONArray }.take(60).mapNotNull { g ->
            val s = shapes.getOrPut(g?.optString(0).orEmpty()) { Shape.of(all?.optJSONArray(g?.optString(0).orEmpty())) }
            if (g == null || s == null) null else Put(s, g.optDouble(1, 0.0).toFloat(), g.optDouble(2, 0.0).toFloat(), g.optDouble(3, 0.0).toFloat(), g.optDouble(4, 0.0).toFloat(), g.optDouble(5, 1.0).toFloat().coerceIn(0f, 1f), g.optInt(6) == 1)
        }
    }
    val pieces get() = scene.size
    private var veil: Paint? = null; private var veilH = 0f
    /** Sobre el mismo papel de 1170 × 540. Con movimiento, los dibujos se mecen, cada uno a su aire; los montes y demás ([fixed]) se quedan quietos. null: todos. */
    private fun scene(c: Canvas, w: Float, h: Float, t: Float, fixed: Boolean?) {
        if (scene.isEmpty()) return
        val s = maxOf(w / 1170f, h / 540f); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.save(); c.translate((w - 1170 * s) / 2, (h - 540 * s) / 2); c.scale(s, s)
        for ((i, d) in scene.withIndex()) if (fixed == null || fixed == d.fixed) {
            val a = if (d.fixed || t == 0f) 0f else t * TURN / (5f + i % 5)
            d.shape.draw(c, p, d.x + (if (a == 0f) 0f else 5f * sin(a * 0.6f + i) - 5f * sin(i.toFloat())), d.y + 7f * sin(a), d.size, d.turn + 4f * sin(a * 0.8f), d.a)
        }
        c.restore()
        if (fixed == true) return
        // Arriba y abajo, un velo del color del fondo: ahí van la barra y las pestañas, y se tienen que leer.
        val v = veil?.takeIf { veilH == h } ?: Paint().apply { shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(Skin.alpha(base, 0.8f), Skin.alpha(base, 0f), Skin.alpha(base, 0f), Skin.alpha(base, 0.8f)), floatArrayOf(0f, 0.15f, 0.87f, 1f), Shader.TileMode.CLAMP) }.also { veil = it; veilH = h }
        c.drawRect(0f, 0f, w, h, v)
    }

    private class Dot(val x: Float, val y: Float, val r: Float, val turn: Float, val a: Float)
    private val trama = o.optJSONArray("trama")
    private val kind = trama?.optString(0).orEmpty()
    private val ink = Skin.color(trama?.optString(1), Color.WHITE)
    private val force = trama?.optDouble(2, 0.3)?.toFloat() ?: 0f
    /** Las estrellas y los pétalos. El azar es siempre el mismo: salen igual en el editor. */
    private val dots by lazy {
        var seed = 7L
        fun rnd(): Float { seed = seed * 16807 % 2147483647; return (seed / 2147483647.0).toFloat() }
        when (kind) {
            "estrellas" -> List(130) { val x = rnd() * 1170; val y = rnd() * 540; val r = rnd(); Dot(x, y, 0.7f + r * r * r * 2f, 0f, 0.25f + 0.75f * rnd()) }
            "petalos" -> List(38) { val x = rnd() * 1170; val y = rnd() * 540; val r = 6f + rnd() * 9f; val a = rnd() * 180f; Dot(x, y, r, a, 0.25f + 0.75f * rnd()) }
            else -> emptyList()
        }
    }
    private val pen by lazy(LazyThreadSafetyMode.NONE) { Paint(Paint.ANTI_ALIAS_FLAG) }

    /** El dibujo de encima, sobre un papel de 1170 × 540 que llena la pantalla. Con el tiempo: las estrellas parpadean, los pétalos caen y lo demás pasa despacio. */
    private fun pattern(c: Canvas, w: Float, h: Float, t: Float) {
        if (kind.isEmpty()) return
        val s = maxOf(w / 1170f, h / 540f); val p = pen
        c.save(); c.translate((w - 1170 * s) / 2, (h - 540 * s) / 2); c.scale(s, s)
        when (kind) {
            "estrellas" -> for ((i, d) in dots.withIndex()) {
                p.color = Skin.alpha(ink, force * d.a * (if (t == 0f) 1f else 0.62f + 0.38f * cos(t * TURN / (3f + i % 7)))); c.drawCircle((d.x + t * 1.5f) % 1170f, d.y, d.r, p)
            }
            "lunares" -> { p.color = Skin.alpha(ink, force); val m = t * 5f % 62f; val n = t * 9.35f % 116f; for (j in -2..9) for (i in -1..19) c.drawCircle(i * 62f + (if (j and 1 == 1) 31f else 0f) + m, 8f + j * 58f + n, 8f, p) }
            "cuadros" -> { p.color = Skin.alpha(ink, force); val m = t * 5f % 45f; for (i in -1..26) c.drawRect(i * 45f + m, 0f, i * 45f + m + 1.3f, 540f, p); for (j in -1..12) c.drawRect(0f, j * 45f + m, 1170f, j * 45f + m + 1.3f, p) }
            "petalos" -> for ((i, d) in dots.withIndex()) {
                p.color = Skin.alpha(ink, force * d.a)
                val fall = t * (9f + d.r) // los grandes caen antes, y todos se balancean
                c.save(); c.translate((d.x + fall * 0.35f + 14f * sin(t * 0.5f + i) - 14f * sin(i.toFloat()) + 20f).mod(1210f) - 20f, (d.y + fall + 20f).mod(580f) - 20f); c.rotate(d.turn + t * (if (i % 2 == 0) 9f else -7f)); c.drawOval(-d.r, -d.r * 0.52f, d.r, d.r * 0.52f, p); c.restore()
            }
        }
        c.restore()
    }

    companion object {
        private const val TURN = 6.2831855f
        /** Cómo se apaga una luz del centro al borde: poco a poco, sin que se le vea el final. */
        private val STEPS = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f)
        private val FALL = floatArrayOf(1f, 0.72f, 0.36f, 0.1f, 0f)
        /** Abre una obra (assets/obras). La pone [DeckView], que es quien tiene los archivos de la app. */
        @Volatile var open: (String) -> android.graphics.Bitmap? = { null }
        private val ART = Regex("[a-z]{1,24}")
        fun of(o: JSONObject?, photos: JSONObject?): Backdrop? {
            if (o != null && o.optString("obra").isNotEmpty()) return if (ART.matches(o.optString("obra"))) Backdrop(o, "") else null
            val photo = o?.optString("foto").orEmpty().let { if (it.isEmpty()) "" else photos?.optString(it).orEmpty() }
            return if (o != null && (photo.isNotEmpty() || (o.optString("foto").isEmpty() && o.optJSONArray("c") != null))) Backdrop(o, photo) else null
        }
        private fun <T> JSONArray?.list(f: (Any?) -> T): List<T> = if (this == null) emptyList() else (0 until length()).map { f(opt(it)) }
    }
}
