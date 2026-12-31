package org.sdm.panel

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.ceil
import org.sdm.panel.Skin.Companion.alpha
import org.sdm.panel.Skin.Companion.luma
import org.sdm.panel.Skin.Companion.mix
import org.sdm.panel.Skin.Style

/** Archivo, la letra de SDM (la misma en el panel, el editor y el chat), con un grosor y un ancho en %. O, para las teclas, otra de [Skin.FONTS]: esas solo tienen uno. */
fun letra(c: Context, weight: Int, width: Int = 100, other: String = ""): Typeface = try {
    if (other.isEmpty()) Typeface.Builder(c.assets, "letra.ttf").setFontVariationSettings("'wght' $weight, 'wdth' $width").build() else Typeface.Builder(c.assets, "letra-$other.ttf").build()
} catch (_: Exception) { null } ?: Typeface.DEFAULT_BOLD

/** Dibuja la cuadrícula directamente en el Canvas (sin layouts ni listas) y reacciona al tocar, no al soltar. */
class DeckView(ctx: Context) : View(ctx) {

    var deck: Deck = Deck.parse("{}")
        set(v) {
            // Si desde el ordenador se cambian de orden o se quita alguna, aquí se sigue viendo la misma.
            val was = field
            page = v.find(page, was); folder = folder?.let { v.find(it, was) }; history.replaceAll { v.find(it, was) }
            field = v
            looks.clear(); used.clear(); tabsReady = false; behind = null; inside = null
            wear(v.skin)
            for ((pi, pg) in v.pages.withIndex()) for (k in pg.keys.flatMap { listOfNotNull(it, it.other) }) { looks[k] = Look("$pi:${k.pos}", k, v, baseOf(pi)); k.motion?.let { it.callback = this; if (still) return@let; (it as? android.graphics.drawable.Animatable)?.start() } }
            // Las teclas que se estén pulsando siguen pulsadas: al levantar el dedo se avisa de que se sueltan.
            if (page !in v.pages.indices || v.pages[page].isFolder) page = mainPages().firstOrNull() ?: 0
            history.removeAll { it !in v.pages.indices || v.pages[it].isFolder }
            if (folder?.let { it !in v.pages.indices || !v.pages[it].isFolder } == true) closeFolder(animated = false)
            invalidate()
        }
    /** Página principal visible (las carpetas se abren encima). */
    var page = 0
        private set
    /** Carpeta abierta (índice de página) o null. */
    var folder: Int? = null
        private set
    /** La carpeta se está cerrando: aún se ve encogerse, pero los toques ya van a la página de detrás. */
    private var closing = false
    /** Carpeta que recibe los toques (null = la página). */
    private val open get() = folder.takeUnless { closing }

    /** Estados en vivo por "página:posición". */
    var states: Map<String, KeyState> = emptyMap()
        set(v) { field = v; invalidate() }
    private val history = ArrayList<Int>()
    var connected = false
    /** ¿Hay un ordenador al otro lado del cable? Si no, la barra dice qué hacer. */
    var cable = true
    /** ¿Le llega corriente? Sin ordenador, es que está en un cargador. */
    var power = true
    /** Versión instalada, en pequeño junto al punto de estado. */
    var version = ""
        set(v) { field = v; invalidate() }

    /** Miniaturas en vivo de las escenas de OBS (por nombre de escena) y nivel de audio (0..1) por fuente. */
    var thumbs: Map<String, Bitmap> = emptyMap()
    var levels: Map<String, Float> = emptyMap()
    /** Carátula de lo que suena en el ordenador, y si está en pausa. */
    var cover: Bitmap? = null
        set(v) { if (field !== v) { field = v; invalidate() } }
    var paused = false
        set(v) { if (field != v) { field = v; invalidate() } }
    /** ¿Esta tecla necesita mantenerse pulsada para confirmar? (p. ej. terminar el directo) */
    var needsConfirm: ((Int, Key) -> Boolean)? = null
    /** Salvapantallas: pantalla oscura con la hora; el primer toque solo despierta. */
    var sleeping = false
        set(v) { field = v; invalidate() }
    var onWake: (() -> Unit)? = null
    /** Cualquier toque (para el salvapantallas). */
    var onActivity: (() -> Unit)? = null

    // Animación de pulsar: cuándo se apretó y cuándo se soltó cada tecla ("página:posición").
    private val downAt = HashMap<String, Long>()
    private val upAt = HashMap<String, Long>()
    // Mantener para confirmar: dedo -> inicio; y aviso «Mantén pulsado» si se suelta antes.
    private val confirmAt = HashMap<Int, Pair<String, Long>>()
    private var hintKey: String? = null
    private var hintAt = 0L
    private val HOLD = 650L
    private var swallow = false

    /**
     * Varias acciones en una tecla (como el «Key Logic» de Elgato): bit 1 = doble toque, bit 2 = mantener.
     * Solo cambia el comportamiento de las teclas que las tengan; las demás funcionan como siempre.
     */
    var logicOf: ((Int, Key) -> Int)? = null
    /** Ejecuta la acción elegida en una tecla con varias acciones: "tap", "double" o "hold". */
    var onLogic: ((Int, Key, String) -> Unit)? = null
    private val LONG = 450L
    private val DOUBLE = 260L
    private class Logic(val p: Int, val k: Key, val mask: Int) { var held = false; var holdRun: Runnable? = null }
    private val logic = HashMap<Int, Logic>()                    // dedo -> pulsación en curso
    private val holdRing = HashMap<Int, Pair<String, Long>>()    // dedo -> (tecla, inicio) para el anillo
    private var pendingTap: Pair<String, Runnable>? = null       // toque esperando por si llega el segundo

    /** Mezclador: el dedo sobre una tecla de volumen. Arrastrar lo cambia; un toque sin mover el dedo, silencia. */
    private class Slide(val p: Int, val k: Key, val id: String, val across: Boolean, val size: Float, var at: Float, val from: Float) {
        val x0 = FloatArray(2); var moved = false; var lost = false; var pos = from
    }
    private val slides = HashMap<Int, Slide>()
    /** Lo que se acaba de poner con el dedo manda un momento sobre lo que dicen OBS o el ordenador: si no, la marca daría un salto atrás. */
    private val volNow = HashMap<String, Pair<Float, Long>>()
    var onSlide: ((Int, Key, Float) -> Unit)? = null

    private fun slideStart(e: MotionEvent, i: Int, p: Int, k: Key): Boolean {
        val id = "$p:${k.pos}"
        val vol = volOf(id, states[id], SystemClock.uptimeMillis())
        if (vol < 0f) return false // OBS no está, o ese programa no suena: es una tecla normal, y al tocarla dirá por qué no va
        if (deck.pages[p].isFolder) useFolderArea() else useScreenArea()
        boxOf(k, r)
        val across = lies(k)
        slides[e.getPointerId(i)] = Slide(p, k, id, across, if (across) r.width() else r.height(), if (across) e.getX(i) else e.getY(i), vol).apply { x0[0] = e.getX(i); x0[1] = e.getY(i) }
        return true
    }

    private fun slideMove(e: MotionEvent) {
        for (i in 0 until e.pointerCount) {
            val s = slides[e.getPointerId(i)] ?: continue
            val v = if (s.across) e.getX(i) else e.getY(i)
            if (!s.moved) {
                val d = v - s.at
                if (abs(if (s.across) e.getY(i) - s.x0[1] else e.getX(i) - s.x0[0]) > 24 * dp) s.lost = true // se ha ido de lado: ni toque ni volumen
                if (abs(d) < 8 * dp) continue
                s.moved = true; s.at = v - (if (d > 0) 1 else -1) * (abs(d) - 8 * dp) // sin salto al empezar
            }
            val go = (if (s.across) v - s.at else s.at - v) / s.size
            val pos = (s.from + go).coerceIn(0f, maxOf(1f, s.from)) // lo que en OBS pasa de 0 dB no se corta de golpe
            if (pos == s.pos) continue
            if ((pos == 0f || pos == 1f)) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            s.pos = pos; volNow[s.id] = pos to Long.MAX_VALUE
            onSlide?.invoke(s.p, s.k, pos)
            invalidate()
        }
    }

    private fun slideEnd(s: Slide) {
        if (!s.moved) return
        volNow[s.id] = s.pos to SystemClock.uptimeMillis() + 900
        postInvalidateDelayed(950)
    }

    private fun volOf(id: String, st: KeyState?, now: Long): Float {
        val o = volNow[id] ?: return st?.vol ?: -1f
        if (now < o.second) return o.first
        volNow.remove(id)
        return st?.vol ?: -1f
    }

    var onDown: ((Int, Key) -> Unit)? = null
    var onUp: ((Int, Key) -> Unit)? = null
    /** Página cambiada con el gesto de dos dedos. */
    var onSwipePage: ((Int) -> Unit)? = null
    /** Botón «Editar», abajo a la izquierda: abrir el editor. */
    var onEdit: (() -> Unit)? = null
    /** Mantener pulsado «Editar» 10 segundos: menú para salir del modo kiosco. */
    var onKioskMenu: (() -> Unit)? = null
    private var editTouch = false
    private val editLong = Runnable {
        editTouch = false
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onKioskMenu?.invoke()
    }

    // Gesto de dos dedos para cambiar de página
    private var gesture = false
    private var gestureDone = false
    private var gx = 0f
    private var gy = 0f
    private var slide = 0f
    private var anim: ValueAnimator? = null

    // Carpeta: progreso de la animación (0 = cerrada en su tecla, 1 = abierta) y tecla de origen
    private var folderT = 0f
    private var folderAnim: ValueAnimator? = null
    private var folderFrom: Key? = null

    private val dp = resources.displayMetrics.density
    private val gap = 8 * dp // márgenes de la barra, el pie y las carpetas
    private val bottom = 26 * dp

    // El aspecto elegido en «Personalizar».
    private var skin = Skin(null)
    private var space = 8 * dp // el hueco entre las teclas
    private var radius = 14 * dp
    private fun wear(s: Skin) {
        if (s.radius != skin.radius) molds.clear()
        if (s.font.isEmpty()) { tagLetter = bold; numLetter = plain } else if (s.font != skin.font) { tagLetter = Letter(650, s.font); numLetter = tagLetter }
        skin = s; space = s.gap * dp; radius = s.radius * dp
        shown = null; prepared = false
    }
    private fun backdropOf(p: Int): Backdrop? = deck.pages.getOrNull(p)?.backdrop ?: skin.backdrop
    /** El color de fondo de la página que se ve: el editor se abre con él. */
    val baseColor get() = backdropOf(page)?.base ?: Skin.BG
    /** El color de lo que tienen detrás las teclas de una página: el fondo o, en una carpeta, su panel. */
    private fun baseOf(p: Int) = if (deck.pages[p].isFolder) skin.folder else backdropOf(p)?.base ?: Skin.BG
    private val pressed = HashMap<Int, Pair<Int, Key>>() // id de dedo -> (página, tecla)
    val touching get() = pressed.isNotEmpty()
    private val r = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val eraser = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val stickerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dst = RectF()
    private val panel = RectF()
    private val from = RectF()
    private val cur = RectF()
    private val titleH = 36 * dp // el nombre de la carpeta, dentro de su panel
    // Mientras la carpeta se abre o se cierra: lo que se ve detrás y lo que lleva dentro, ya dibujados.
    private var behind: Snap? = null
    private var inside: Snap? = null

    // Zona donde se dibuja la cuadrícula actual (toda la pantalla, o el panel de la carpeta)
    private val area = RectF()

    // Cachés de dibujo: se calculan una vez (al cambiar la configuración) y no en cada fotograma.
    private val looks = HashMap<Key, Look>()
    private val used = HashMap<Int, BooleanArray>()        // página -> huecos ocupados
    private val molds = ArrayList<Mold>(4)

    /** Lo que se sabe de una tecla sin tener que volver a mirarlo cada vez que se dibuja. */
    private inner class Look(val id: String, k: Key, d: Deck, val base: Int) {
        private val obs = k.action?.takeIf { it.optString("type") == "obs" }
        /** La escena a la que cambia (para su miniatura) o el audio que silencia (para su medidor). */
        val scene = obs?.takeIf { it.optString("request") == "SetCurrentProgramScene" }?.optJSONObject("data")?.optString("sceneName")
        val input = obs?.takeIf { it.optString("request") in setOf("ToggleInputMute", "VolumeSlider") }?.optJSONObject("data")?.optString("inputName")
        /** Enseña lo que suena en el ordenador. */
        val song = PcData.opOf(k.action) == "song"
        val slider = obs != null && obs.optString("request") == "VolumeSlider" || k.action?.optString("type") == "volume"
        /** De una página de volúmenes: lleva el icono del programa, cuánto y su nombre. */
        val fader = slider && d.pages.getOrNull(id.substringBefore(':').toInt())?.volumes == true
        val tint = d.skin.tint(k.color, k.textColor, base)
        val fill = tint.fill
        /** Su color, a oscuras (la base), con más luz (encendida) y con mucha (pulsada). */
        val dim = mix(fill, Color.BLACK, 0.62f)
        val warm = mix(fill, Color.WHITE, 0.10f)
        val lit = mix(fill, Color.WHITE, 0.32f)
        val halo = mix(tint.glow, Color.WHITE, 0.25f)
        /** Encendida, la tecla de neón o sobria se llena de su color: lo escrito encima cambia con él. */
        val over = if (d.skin.style == Style.PLAIN && luma(fill) > 150) 0xFF111111.toInt() else Color.WHITE
        /** El borde de encendida: blanco o, sobre un fondo claro, oscuro. */
        val edgeOn = if (luma(base) > 150) Skin.INK else Color.WHITE
        /** El icono de la biblioteca viene pintado con el color del texto. Si el aspecto pide otro, se tiñe. */
        val dye = if (k.tintable && tint.icon != k.textColor) PorterDuffColorFilter(tint.icon, PorterDuff.Mode.SRC_IN) else null
        val dyeOn by lazy { PorterDuffColorFilter(over, PorterDuff.Mode.SRC_IN) }
        /** Si es una carpeta, los colores de las primeras teclas que tiene dentro. */
        val minis = k.folderPage?.let { d.pages.getOrNull(it) }?.keys?.sortedBy { it.pos }?.take(9)?.map { d.skin.tint(it.color, it.textColor, base).fill }?.toIntArray() ?: IntArray(0)
        /** ¿Letra clara? Entonces lleva un filo oscuro debajo, para leerse sobre cualquier color. */
        val pale = luma(tint.ink) > 150
        private var aura: Paint? = null; private var auraOf: Mold? = null
        /** Neón: la luz de dentro, de su color. */
        fun aura(m: Mold) = aura?.takeIf { auraOf === m } ?: Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(0f, 0f, 1f, intArrayOf(alpha(fill, 0.42f), alpha(fill, 0.2f), alpha(fill, 0f)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
                .apply { setLocalMatrix(Matrix().apply { setScale(m.w * 0.62f, m.h * 0.7f); postTranslate(m.w * 0.5f, m.h * 0.45f) }) }
        }.also { aura = it; auraOf = m }
        var name: Fit? = null
        var live: Fit? = null
    }

    /** Lo que comparten las teclas del mismo tamaño: la luz de dentro (también la de «encendida»), el filo y la sombra sobre las miniaturas. */
    private inner class Mold(val w: Float, val h: Float) {
        // La luz cae poco a poco (sin saltos no se le ve el borde) y las esquinas quedan algo más oscuras.
        private fun glow(vararg c: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(0f, 0f, 1f, c, floatArrayOf(0f, 0.17f, 0.34f, 0.47f, 0.57f, 0.72f, 1f), Shader.TileMode.CLAMP)
                .apply { setLocalMatrix(Matrix().apply { setScale(w * 0.885f, h * 1.003f); postTranslate(w * 0.5f, h * 0.42f) }) }
        }
        val light = glow(0x38FFFFFF, 0x28FFFFFF, 0x12FFFFFF, 0x05FFFFFF, 0x00FFFFFF, 0x0F000000, 0x33000000)
        val bright = glow(0x33FFFFFF, 0x2BFFFFFF, 0x1CFFFFFF, 0x0EFFFFFF, 0x07FFFFFF, 0x00FFFFFF, 0x00FFFFFF)
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp; shader = LinearGradient(0f, 0f, 0f, h, 0x5CFFFFFF, 0x12FFFFFF, Shader.TileMode.CLAMP) }
        /** Cristal: el brillo de arriba y el canto. */
        val sheen by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0x3DFFFFFF, 0x0FFFFFFF, 0x05FFFFFF), floatArrayOf(0f, 0.52f, 1f), Shader.TileMode.CLAMP) } }
        val rim by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * dp; shader = LinearGradient(0f, 0f, 0f, h, 0x9EFFFFFF.toInt(), 0x2EFFFFFF, Shader.TileMode.CLAMP) } }
        val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = LinearGradient(0f, h * 0.4f, 0f, h, 0x00000000, 0xD9000000.toInt(), Shader.TileMode.CLAMP) }
        val outline = Path().apply { addRoundRect(RectF(0f, 0f, w, h), radius, radius, Path.Direction.CW) }
    }
    private fun mold(w: Float, h: Float): Mold {
        for (i in molds.indices) { val m = molds[i]; if (abs(m.w - w) < 0.5f && abs(m.h - h) < 0.5f) return m }
        if (molds.size > 12) molds.clear()
        return Mold(w, h).also { molds.add(it) }
    }

    // ---------------------------------------------------------------- letra

    /** Archivo, en cuatro anchos: un nombre largo se estrecha antes que encogerse, que se lee mejor. (Igual que en el editor.) */
    private inner class Letter(val weight: Int, val other: String = "") {
        private val made = arrayOfNulls<Typeface>(4)
        operator fun get(i: Int): Typeface = made[i] ?: (if (i > 0 && other.isNotEmpty()) get(0) else letra(context, weight, intArrayOf(100, 88, 76, 66)[i], other)).also { made[i] = it }
    }
    private val bold = Letter(650)
    private val plain = Letter(550)
    /** La letra de las teclas (la elegida en «Personalizar»): la de los nombres y la de los números. */
    private var tagLetter = bold
    private var numLetter = plain

    /** Un texto ya encajado en su sitio: en qué líneas, con qué letra y a qué tamaño. */
    private class Fit(val text: String, val w: Float, val start: Float, val lines: List<String>, val face: Typeface, val size: Float)

    /** Encaja [s] en [w] de ancho, partiendo del tamaño [start]. Con [wrap], puede ir en dos líneas. */
    private fun fit(s: String, letter: Letter, w: Float, start: Float, min: Float, wrap: Boolean): Fit {
        text.typeface = letter[0]; text.textSize = start
        var ls = if (wrap) linesOf(s, w) else listOf(s)
        fun over() = ls.any { text.measureText(it) > w }
        var i = 0; var size = start
        while (i < 3 && over()) text.typeface = letter[++i]
        while (size > min && over()) { size = maxOf(size * 0.92f, min); text.textSize = size }
        if (over()) ls = ls.map { cut(it, w) }
        return Fit(s, w, start, ls, letter[i], size)
    }

    /** El nombre, en una o dos líneas: el que es demasiado largo para una se parte por el espacio que mejor lo reparte. */
    private fun linesOf(s: String, w: Float): List<String> {
        val ls = s.split("\n").take(2).filter { it.isNotEmpty() }
        if (ls.size != 1 || text.measureText(ls[0]) <= w * 1.3f) return ls
        val one = ls[0]
        return one.indices.filter { one[it] == ' ' && it in 1 until one.length - 1 }.map { listOf(one.substring(0, it), one.substring(it + 1)) }
            .minByOrNull { two -> two.maxOf { text.measureText(it) } } ?: ls
    }

    private fun cut(s: String, w: Float): String {
        if (text.measureText(s) <= w) return s
        var t = s
        while (t.length > 1 && text.measureText("$t…") > w) t = t.dropLast(1)
        return "$t…"
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh); molds.clear(); tabsReady = false; card = null; fitScreen()
        postDelayed({ for (i in 0..3) { bold[i]; plain[i]; tagLetter[i]; numLetter[i] } }, 1200) // todas las letras, ya preparadas: que ninguna página se atasque la primera vez
    }

    // Si la pantalla desaparece con una tecla pulsada, se suelta.
    override fun onDetachedFromWindow() { releaseAll(); super.onDetachedFromWindow() }

    init {
        isHapticFeedbackEnabled = true
        Backdrop.open = { n -> try { ctx.assets.open("obras/$n.webp").use { it.readBytes() }.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) } } catch (_: Exception) { null } }
    }

    private fun mainPages() = deck.pages.indices.filter { !deck.pages[it].isFolder }

    fun showPage(p: Int) {
        val n = p.coerceIn(0, deck.pages.size - 1)
        if (deck.pages[n].isFolder) { openFolder(n, null); return }
        if (folder != null) closeFolder(animated = false)
        if (n == page) return
        history.add(page)
        if (history.size > 20) history.removeAt(0)
        val dir = if (n > page) 1 else -1
        leaving = page
        page = n
        // La página nueva ya se ve en el primer fotograma; solo entra con un pequeño deslizamiento.
        anim?.cancel()
        anim = ValueAnimator.ofFloat(dir * width * 0.25f, 0f).apply {
            duration = 160
            interpolator = DecelerateInterpolator()
            addUpdateListener { slide = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** Vuelve atrás: cierra la carpeta abierta o vuelve a la página anterior. */
    fun back() {
        if (open != null) { closeFolder(); return }
        var p = mainPages().firstOrNull() ?: 0
        while (history.isNotEmpty()) { val h = history.removeAt(history.size - 1); if (h != page) { p = h; break } }
        if (p == page) return
        showPage(p)
        if (history.isNotEmpty()) history.removeAt(history.size - 1) // showPage la habrá apilado
    }

    /** Abre una carpeta creciendo desde su tecla, como en iOS. */
    fun openFolder(p: Int, fromKey: Key?) {
        if (p !in deck.pages.indices) return
        releaseAll()
        closing = false
        behind = null; inside = null
        folder = p
        folderFrom = fromKey
        animateFolder(1f, 300)
    }

    fun closeFolder(animated: Boolean = true) {
        if (folder == null || (animated && closing)) return
        releaseAll()
        closing = true
        if (animated) animateFolder(0f, 220) else { folderAnim?.cancel(); closed() }
    }

    private fun closed() { folderT = 0f; closing = false; folder = null; folderFrom = null; invalidate() }

    private fun animateFolder(to: Float, ms: Long) {
        folderAnim?.cancel()
        folderAnim = ValueAnimator.ofFloat(folderT, to).apply {
            duration = ms
            interpolator = PathInterpolator(0.2f, 0.9f, 0.25f, 1f)
            addUpdateListener { folderT = it.animatedValue as Float; invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: Animator) { if (closing && folderT == 0f) closed() }
            })
            start()
        }
    }

    // ---------------------------------------------------------------- fondo

    /** La pantalla entera, también lo que rodea a esta vista (la muesca y las esquinas): el fondo llega hasta allí. */
    private val screen = RectF()
    private val around = IntArray(4)
    fun setAround(l: Int, t: Int, r: Int, b: Int) { around[0] = l; around[1] = t; around[2] = r; around[3] = b; fitScreen(); invalidate() }
    private fun fitScreen() { screen.set(-around[0].toFloat(), -around[1].toFloat(), (width + around[2]).toFloat(), (height + around[3]).toFloat()); prepared = false }
    /** La página de la que se viene, mientras entra la nueva. */
    private var leaving = 0

    /** Los fondos ya dibujados. Se hacen una vez, aparte (todos los de las páginas), y después cuestan lo que una foto. */
    private class Ready(val bmp: Bitmap?)
    private val ready = object : LinkedHashMap<String, Ready>(8, 0.75f, true) { override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Ready>) = size > 6 }
    private val making = HashSet<String>()
    private var prepared = false
    /** El último que se ha visto: sigue ahí mientras se dibuja el nuevo. */
    private var shown: Bitmap? = null
    private fun bitmapOf(b: Backdrop): Bitmap? {
        val w = screen.width().toInt(); val h = screen.height().toInt(); val id = "${b.id} $w $h"
        ready[id]?.let { return it.bmp }
        fun make() = Ready(try { b.bitmap(w, h) } catch (_: Exception) { null } catch (_: OutOfMemoryError) { null }) // si no cabe, queda su color
        if (ready.isEmpty()) return make().also { ready[id] = it }.bmp // al encender: que no se vea primero sin él
        if (making.add(id)) thread(isDaemon = true) { val r = make(); post { making.remove(id); ready[id] = r; invalidate() } }
        return shown
    }

    private fun drawBackdrop(canvas: Canvas) {
        val b = backdropOf(page); val t = if (width > 0) (1f - abs(slide) / (width * 0.25f)).coerceIn(0f, 1f) else 1f
        // Si la página de la que se viene tiene otro, el nuevo sale poco a poco mientras entra la página.
        if (t < 1f && backdropOf(leaving)?.id != b?.id) { drawBackdrop(canvas, backdropOf(leaving), 1f); drawBackdrop(canvas, b, t) } else drawBackdrop(canvas, b, 1f)
        if (!prepared) { prepared = true; mainPages().mapNotNull { backdropOf(it) }.distinctBy { it.id }.take(6).forEach { bitmapOf(it) } }
    }
    private fun drawBackdrop(canvas: Canvas, b: Backdrop?, t: Float) {
        val bmp = b?.let { bitmapOf(it) }
        if (t == 1f) shown = bmp
        val secs = if (b == null || !b.moves || still) 0f else ((SystemClock.uptimeMillis() - born) / 1000.0 % 86_400).toFloat()
        if (bmp == null) canvas.drawColor(alpha(b?.base ?: Skin.BG, t))
        else { b.place(screen, secs, spread); bmpPaint.alpha = (t * 255).toInt(); canvas.drawBitmap(bmp, null, spread, bmpPaint); bmpPaint.alpha = 255 }
        if (b == null || !b.moves) return
        val save = if (t < 1f) canvas.saveLayerAlpha(screen, (t * 255).toInt()) else canvas.save()
        canvas.translate(screen.left, screen.top); b.live(canvas, screen.width(), screen.height(), secs)
        canvas.restoreToCount(save)
        if (!still) drifting = true
    }
    private val spread = RectF()
    private val born = SystemClock.uptimeMillis()
    /** Android tiene quitadas las animaciones: los fondos y los GIF, quietos. */
    private val still = !ValueAnimator.areAnimatorsEnabled()
    /** Se ve un fondo con movimiento: va tan despacio que con 24 fotogramas por segundo sobra. */
    private var drifting = false
    override fun verifyDrawable(who: android.graphics.drawable.Drawable) = true

    /** Los colores de la barra y del pie. Con un fondo elegido, los grises pasan a blanco; si es claro, todo se oscurece. */
    private fun chrome(c: Int): Int {
        val b = backdropOf(page) ?: return c
        return if (c == GRAY || c == 0xFF66708A.toInt()) (if (b.light) 0xD11B2030.toInt() else 0xD9FFFFFF.toInt()) else if (b.light) mix(c, Color.BLACK, 0.42f) else c
    }

    // ---------------------------------------------------------------- geometría

    /** Separación extra de los textos de las esquinas (barra y pie) por las esquinas redondeadas. */
    var cornerInset = 0f
        set(v) { field = v; tabsReady = false; invalidate() }
    /** Barra de estado de OBS arriba (directo, grabación, fps, perdidos, bitrate, CPU y hora). */
    var showBar = true
        set(v) { field = v; invalidate() }
    private val barH get() = if (showBar) 26 * dp else 0f

    private fun useScreenArea() = area.set(0f, barH, width.toFloat(), height - bottom)

    /** El panel de la carpeta ([panel]: su nombre y, debajo, su cuadrícula) y el sitio de la cuadrícula ([area]). */
    private fun useFolderArea() {
        // Margen amplio alrededor: deja ver la página de fondo y es fácil tocar fuera para cerrarla.
        val mx = width * 0.13f
        panel.set(mx, (height * 0.17f - titleH).coerceAtLeast(gap), width - mx, height - bottom - height * 0.09f)
        area.set(panel.left, panel.top + titleH, panel.right, panel.bottom)
    }

    private fun rectOf(pos: Int, w: Int, h: Int, out: RectF) {
        val cw = (area.width() - space * (deck.cols + 1)) / deck.cols
        val ch = (area.height() - space * (deck.rows + 1)) / deck.rows
        val c = pos % deck.cols; val rr = pos / deck.cols
        out.left = area.left + space + c * (cw + space)
        out.top = area.top + space + rr * (ch + space)
        out.right = out.left + w * cw + (w - 1) * space
        out.bottom = out.top + h * ch + (h - 1) * space
    }

    /** El sitio de una tecla: el de la cuadrícula o, si se reparten la pantalla entre todas, el que le toca. */
    private fun boxOf(k: Key, out: RectF) {
        val s = k.seat ?: return rectOf(k.pos, k.w, k.h, out)
        val w = (area.width() - space * (s.cols + 1)) / s.cols; val h = (area.height() - space * (s.rows + 1)) / s.rows
        out.left = area.left + space + s.col * (w + space); out.right = out.left + w
        out.top = area.top + space + s.row * (h + space); out.bottom = out.top + h
    }
    /** Una tecla de volumen más ancha que alta se llena y se arrastra de lado a lado. Las de la página de volúmenes, siempre de abajo arriba. [r] es su sitio. */
    private fun lies(k: Key) = k.seat == null && r.width() > r.height() * 1.3f

    // ---------------------------------------------------------------- dibujo

    /** Si algo se está animando (pulsar, confirmar, niveles), se vuelve a dibujar en el siguiente fotograma. */
    private var animating = false
    /** Solo los niveles de audio: basta con 30 fotogramas por segundo (la mitad de trabajo). */
    private var animSlow = false

    override fun onDraw(canvas: Canvas) {
        animating = false; animSlow = false; drifting = false
        if (sleeping) { drawSleep(canvas); return }
        val now = SystemClock.uptimeMillis()
        pickCard(now)
        drawAll(canvas)
        drawHole(canvas)
        drawPulse(canvas, now)
        drawCard(canvas, now)
        if (animating) postInvalidateOnAnimation() else if (animSlow) postInvalidateDelayed(33) else if (drifting) postInvalidateDelayed(41)
    }

    // ---------------------------------------------------------------- avisos

    /**
     * Todo lo que el panel tiene que decir sale en el mismo sitio y con la misma forma: una tarjeta arriba, de una en una. Va sobre la
     * barra, que le hace sitio, y de las teclas solo roza el filo. [kind]: «mal», «bien», «alerta», «oferta» o el de una [Llegada].
     */
    private class Card(val kind: String, val title: String, val text: String = "", val button: String = "", /** El detalle, seguido y no debajo. */ val line: Boolean = false, var until: Long = 0)
    private var card: Card? = null
    private var cardAt = 0L
    private val cardBox = RectF()
    private var cardTitle: Fit? = null
    private var cardText: Fit? = null

    /** Lo que toca enseñar. Manda lo más urgente: algo va mal en el directo, qué ha pasado con la tecla que se ha tocado, quién llega y lo que se ofrece. */
    private fun pickCard(now: Long) {
        val c = alarm?.takeIf { now < it.until } ?: note?.takeIf { now < it.until } ?: arrivals.now(now)?.let { t -> if (t !== came) { came = t; cameCard = Card(t.kind, t.title, t.text, line = true) }; cameCard } ?: offered?.takeIf { now < it.until }
        if (c === card) return
        if (c != null && c === cameCard) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        card = c; cardAt = now
        if (c == null) cardBox.setEmpty() else placeCard(c)
    }

    /** Lo que ha pasado con la última tecla: «mal» o «bien». La primera frase va en grande y el resto, debajo. */
    private var note: Card? = null
    fun say(kind: String, what: String) {
        val now = SystemClock.uptimeMillis()
        val cut = Regex("(?<=.{7}[^«]{0,60})(: |\\. )").find(what)?.takeIf { m -> what.substring(0, m.range.first).let { h -> h.count { it == '«' } == h.count { it == '»' } } }
        val title = (if (cut == null) what else what.substring(0, cut.range.first)).trimEnd('.').replaceFirstChar { it.uppercase() }
        val text = if (cut == null) "" else what.substring(cut.range.last + 1).trimEnd('.').replaceFirstChar { it.uppercase() }
        val until = now + if (kind == "bien") 2600L else (3000L + 45L * what.length).coerceAtMost(8000L)
        val was = note
        // La misma otra vez (al arrastrar el dedo, por ejemplo): sigue ahí, sin volver a entrar.
        if (was != null && was.title == title && was.text == text && now < was.until) was.until = until
        else { note = Card(kind, title, text, until = until); if (Build.VERSION.SDK_INT >= 30) performHapticFeedback(if (kind == "bien") HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT) }
        invalidate()
    }

    /** Quién acaba de llegar al directo. */
    val arrivals = Cola()
    fun arrive(a: Llegada) { arrivals.add(a, SystemClock.uptimeMillis()); invalidate() }
    private var came: Cola.Tarjeta? = null
    private var cameCard: Card? = null

    /** Algo va mal en el directo: una tarjeta y el borde de la pantalla que late unos segundos. Después, solo queda en la barra. */
    var alert: String? = null
        set(v) {
            if (v == field) return
            field = v
            alertAt = SystemClock.uptimeMillis()
            alarm = v?.let { Card("alerta", it, until = alertAt + ALERT_MS) }
            if (v != null) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            invalidate()
        }
    private var alertAt = 0L
    private var alarm: Card? = null

    /** Algo que se puede arreglar con un toque: su tarjeta lleva un botón. Después, solo queda en la barra. */
    var offer: String? = null
        set(v) { if (v == field) return; field = v; offered = v?.let { Card("oferta", it, button = "Añadir", until = SystemClock.uptimeMillis() + OFFER_MS) }; if (v != null) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); invalidate() }
    var onOffer: (() -> Unit)? = null
    private var offered: Card? = null

    /** El sitio de la tarjeta: centrada, tan ancha como lo que dice. Con detalle debajo es más alta. */
    private fun placeCard(c: Card) {
        fun width(f: Fit?): Float { if (f == null) return 0f; text.typeface = f.face; text.textSize = f.size; return text.measureText(f.lines[0]) }
        text.typeface = bold[0]; text.textSize = 16 * dp
        val end = if (c.button.isEmpty()) 20 * dp else text.measureText(c.button) + 50 * dp
        val room = width - 2 * (cornerInset + 12 * dp) - 52 * dp - end
        val one = c.line || c.text.isEmpty()
        val a = fit(c.title, bold, if (c.line && c.text.isNotEmpty()) room * 0.6f else room, 17 * dp, 13 * dp, false); val aw = width(a)
        val b = if (c.text.isEmpty()) null else fit(c.text, plain, if (one) room - aw - 9 * dp else room, (if (one) 16.5f else 15f) * dp, 12 * dp, false); val bw = width(b)
        val w = 52 * dp + (if (one) aw + (if (b == null) 0f else 9 * dp + bw) else maxOf(aw, bw)) + end
        cardTitle = a; cardText = b
        cardBox.set((width - w) / 2, 3 * dp, (width + w) / 2, (if (one) 47 else 63) * dp)
    }

    private fun drawCard(canvas: Canvas, now: Long) {
        val c = card ?: return; val a = cardTitle ?: return; val b = cardText
        val t = if (still) 1f else ((now - cardAt) / 240f).coerceAtMost(1f); val ease = 1f - (1f - t) * (1f - t) * (1f - t)
        if (t < 1f) animating = true else postInvalidateDelayed(250) // lo justo para enterarse de que toca quitarla
        val box = cardBox; val rad = minOf(box.height() / 2, 22 * dp); val cy = box.centerY()
        canvas.save(); canvas.translate(0f, -(1f - ease) * (box.bottom + 8 * dp))
        fill.color = 0x73000000; canvas.drawRoundRect(box.left, box.top + 3 * dp, box.right, box.bottom + 3 * dp, rad, rad, fill)
        fill.color = CARD; canvas.drawRoundRect(box, rad, rad, fill)
        dst.set(box); dst.inset(dp / 2, dp / 2); ring.color = 0x24FFFFFF; ring.strokeWidth = dp; canvas.drawRoundRect(dst, rad, rad, ring)
        val x = box.left + 25 * dp
        fill.color = when (c.kind) { "seguidor" -> 0xFFE5538A.toInt(); "suscripcion" -> 0xFF9A6BFF.toInt(); "bits" -> 0xFF2FB5A8.toInt(); "bien" -> GREEN; "mal" -> AMBER; "alerta" -> RED; "oferta" -> BLUE; else -> 0xFFE8853A.toInt() }
        canvas.drawCircle(x, cy, 17 * dp, fill)
        when (c.kind) {
            "bien", "mal", "alerta" -> drawSign(canvas, x, cy, 17 * dp, c.kind == "bien", if (c.kind == "alerta") Color.WHITE else 0xFF14181F.toInt())
            else -> { canvas.save(); canvas.translate(x - 11 * dp, cy - 11 * dp); canvas.scale(22 * dp / 24, 22 * dp / 24); fill.color = Color.WHITE; canvas.drawPath(glyphs.getValue(if (c.kind in glyphs) c.kind else "raid"), fill); canvas.restore() }
        }
        fun put(f: Fit, px: Float, y: Float, color: Int): Float { text.typeface = f.face; text.textSize = f.size; text.color = color; text.textAlign = Paint.Align.LEFT; canvas.drawText(f.lines[0], px, y, text); text.textAlign = Paint.Align.CENTER; return text.measureText(f.lines[0]) }
        val tx = box.left + 52 * dp; val gray = 0xFFC9D0DF.toInt()
        if (b == null || c.line) { val w = put(a, tx, cy + 6 * dp, Color.WHITE); if (b != null) put(b, tx + w + 9 * dp, cy + 5.8f * dp, gray) }
        else { put(a, tx, cy - 3.5f * dp, Color.WHITE); put(b, tx, cy + 17 * dp, gray) }
        if (c.button.isNotEmpty()) {
            text.typeface = bold[0]; text.textSize = 16 * dp; val gw = text.measureText(c.button) + 30 * dp
            dst.set(box.right - gw - 6 * dp, box.top + 6 * dp, box.right - 6 * dp, box.bottom - 6 * dp)
            fill.color = BLUE; canvas.drawRoundRect(dst, dst.height() / 2, dst.height() / 2, fill)
            write(canvas, c.button, dst.centerX(), dst.centerY() + 5.7f * dp, bold, 16 * dp, Color.WHITE)
        }
        canvas.restore()
    }

    /** Un «✓» o una «!», del tamaño de un círculo de radio [s]. */
    private fun drawSign(canvas: Canvas, cx: Float, cy: Float, s: Float, ok: Boolean, color: Int) {
        ring.color = color; ring.strokeWidth = s * 0.2f
        if (ok) { seg.reset(); seg.moveTo(cx - 0.42f * s, cy + 0.04f * s); seg.lineTo(cx - 0.12f * s, cy + 0.34f * s); seg.lineTo(cx + 0.44f * s, cy - 0.3f * s); ring.strokeJoin = Paint.Join.ROUND; canvas.drawPath(seg, ring) }
        else { canvas.drawLine(cx, cy - 0.48f * s, cx, cy + 0.1f * s, ring); fill.color = color; canvas.drawCircle(cx, cy + 0.46f * s, 0.125f * s, fill) }
    }

    /** El borde de la pantalla, que late mientras se ve la alerta. */
    private fun drawPulse(canvas: Canvas, now: Long) {
        val c = alarm ?: return
        if (card !== c) return
        animSlow = true
        val glow = (0.5f - 0.5f * Math.cos((now - alertAt) / 1000.0 * 2 * Math.PI).toFloat()) // un latido por segundo
        ring.color = (RED and 0xFFFFFF) or ((60 + 195 * glow).toInt() shl 24); ring.strokeWidth = 10 * dp
        dst.set(5 * dp, 5 * dp, width - 5 * dp, height - 5 * dp)
        canvas.drawRoundRect(dst, cornerInset + 14 * dp, cornerInset + 14 * dp, ring)
    }

    /**
     * Cómo ha ido la última pulsación, dicho en la propia tecla: si no se ha podido, se sacude y lleva una «!»; si ha salido bien pero no se
     * notaría (guardar la repetición, un clip…), un «✓».
     */
    private class Mark(val ok: Boolean, val at: Long)
    private val marks = HashMap<String, Mark>()
    fun mark(id: String, ok: Boolean) { marks[id] = Mark(ok, SystemClock.uptimeMillis()); invalidate() }
    private fun drawMark(canvas: Canvas, id: String, now: Long) {
        val m = marks[id] ?: return
        val t = now - m.at; val all = if (m.ok) 1200L else 1800L
        if (t >= all) { marks.remove(id); return }
        animating = true
        val a = minOf(t / 90f, (all - t) / 260f).coerceIn(0f, 1f); val s = (minOf(r.width(), r.height()) * 0.23f).coerceAtMost(28 * dp) * (0.8f + 0.2f * a)
        fill.color = alpha(Color.BLACK, 0.62f * a); canvas.drawRoundRect(r, radius, radius, fill)
        fill.color = alpha(if (m.ok) GREEN else AMBER, a); canvas.drawCircle(r.centerX(), r.centerY(), s, fill)
        drawSign(canvas, r.centerX(), r.centerY(), s, m.ok, alpha(0xFF14181F.toInt(), a))
    }

    /** Un corazón, una estrella, un diamante y dos personas, en un cuadro de 24. */
    private val glyphs by lazy {
        mapOf(
            "seguidor" to Path().apply { moveTo(12f, 20.5f); cubicTo(5f, 15.2f, 2.6f, 12f, 2.6f, 8.6f); cubicTo(2.6f, 5.6f, 4.8f, 3.6f, 7.4f, 3.6f); cubicTo(9.3f, 3.6f, 11f, 4.6f, 12f, 6.3f); cubicTo(13f, 4.6f, 14.7f, 3.6f, 16.6f, 3.6f); cubicTo(19.2f, 3.6f, 21.4f, 5.6f, 21.4f, 8.6f); cubicTo(21.4f, 12f, 19f, 15.2f, 12f, 20.5f); close() },
            "suscripcion" to Path().apply { for (i in 0 until 10) { val a = Math.PI * i / 5 - Math.PI / 2; val q = if (i % 2 == 0) 10.6 else 4.9; val px = (12 + q * Math.cos(a)).toFloat(); val py = (12.6 + q * Math.sin(a)).toFloat(); if (i == 0) moveTo(px, py) else lineTo(px, py) }; close() },
            "bits" to Path().apply { moveTo(12f, 1.8f); lineTo(20f, 13f); lineTo(12f, 22.2f); lineTo(4f, 13f); close() },
            "oferta" to Path().apply { moveTo(3f, 9f); lineTo(7.4f, 9f); lineTo(12.6f, 4.4f); lineTo(12.6f, 19.6f); lineTo(7.4f, 15f); lineTo(3f, 15f); close(); for (q in floatArrayOf(3.4f, 7f)) { addArc(RectF(12.4f - q, 12f - q, 12.4f + q, 12f + q), -48f, 96f); arcTo(RectF(12.4f - q - 1.9f, 12f - q - 1.9f, 12.4f + q + 1.9f, 12f + q + 1.9f), 48f, -96f, false); close() } },
            "raid" to Path().apply { for (px in floatArrayOf(8f, 16.4f)) { addOval(RectF(px - 3.4f, 4.4f, px + 3.4f, 11.2f), Path.Direction.CW); addRoundRect(RectF(px - 5.4f, 12.8f, px + 5.4f, 25f), 5.4f, 5.4f, Path.Direction.CW) } },
        )
    }

    // Mantener pulsado un hueco vacío: se abre el editor. El borde se va llenando, como en las teclas que se confirman.
    private val hole = RectF()
    private var holeAt = 0L
    private var holeX = 0f; private var holeY = 0f
    private val holeRun = Runnable { holeAt = 0; swallow = true; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); invalidate(); onEdit?.invoke() }
    private fun holeStart(x: Float, y: Float) {
        if (closing || onEdit == null || deck.pages[page].volumes && open == null) return
        for (pos in 0 until deck.cols * deck.rows) { rectOf(pos, 1, 1, hole); if (hole.contains(x, y)) { holeAt = SystemClock.uptimeMillis(); holeX = x; holeY = y; postDelayed(holeRun, HOLD); invalidate(); return } }
    }
    private fun holeEnd() { if (holeAt != 0L) { holeAt = 0; removeCallbacks(holeRun); invalidate() } }
    private fun drawHole(canvas: Canvas) {
        if (holeAt == 0L) return
        animating = true
        val t = ((SystemClock.uptimeMillis() - holeAt - 130f) / (HOLD - 130f)).coerceIn(0f, 1f); if (t == 0f) return
        canvas.save(); canvas.translate(hole.left, hole.top)
        pm.setPath(mold(hole.width(), hole.height()).outline, true); seg.reset(); pm.getSegment(0f, pm.length * t, seg, true)
        ring.color = if (luma(baseOf(open ?: page)) > 150) Skin.INK else Color.WHITE; ring.strokeWidth = 4 * dp; canvas.drawPath(seg, ring)
        canvas.restore()
    }

    private val clockFmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
    private fun clock() = clockFmt.apply { timeZone = java.util.TimeZone.getDefault() }.format(java.util.Date()) // la zona, por si se cambia en Ajustes

    /** Escribe una línea. [y] es la línea de base. */
    private fun write(canvas: Canvas, s: String, x: Float, y: Float, letter: Letter, size: Float, color: Int, align: Paint.Align = Paint.Align.CENTER, step: Int = 0) {
        text.typeface = letter[step]; text.textSize = size; text.color = color; text.textAlign = align
        canvas.drawText(s, x, y, text)
        text.textAlign = Paint.Align.CENTER
    }

    /** Qué se ve en reposo: "" (la hora), "fondo", "caratula" o "foto" ([restPhoto]). */
    var rest = ""
    var restPhoto: Backdrop? = null
    /** ¿Se ve una imagen? Entonces la pantalla no se apaga tanto. */
    val restful get() = when (rest) { "fondo" -> backdropOf(page) != null; "foto" -> restPhoto != null; "caratula" -> cover != null; else -> false }

    /** Salvapantallas: la hora en grande, sobre negro o sobre lo que se haya elegido. */
    private fun drawSleep(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        val art = cover
        if (rest == "caratula" && art != null) { drawSong(canvas, art); return }
        val b = if (rest == "fondo") backdropOf(page) else if (rest == "foto") restPhoto else null
        if (b != null) {
            val bmp = bitmapOf(b)
            if (bmp != null) canvas.drawBitmap(bmp, null, screen, bmpPaint) else canvas.drawColor(b.base)
            if (b.moves) { canvas.save(); canvas.translate(screen.left, screen.top); b.live(canvas, screen.width(), screen.height(), 0f); canvas.restore() }
            if (rest == "fondo") canvas.drawColor(0x59000000)
            // Abajo a la izquierda, para no tapar la foto; con sombra, para leerse sobre cualquiera.
            text.setShadowLayer(9 * dp, 0f, 2 * dp, 0xB3000000.toInt())
            write(canvas, clock(), gap + cornerInset + 8 * dp, height - 26 * dp, bold, height * 0.2f, 0xF2FFFFFF.toInt(), Paint.Align.LEFT)
            text.clearShadowLayer()
            return
        }
        write(canvas, clock(), width / 2f, height * 0.6f, plain, height * 0.3f, 0x73FFFFFF)
        write(canvas, "Toca para despertar", width / 2f, height * 0.85f, plain, 14 * dp, 0x4DFFFFFF)
    }

    /** Lo que suena: su carátula y, al lado, la hora, el título y quién la canta. */
    private fun drawSong(canvas: Canvas, art: Bitmap) {
        // Detrás, la misma carátula, enorme y muy apagada: la pantalla toma sus colores.
        val sc = maxOf(screen.width() / art.width, screen.height() / art.height); val aw = art.width * sc / 2; val ah = art.height * sc / 2
        dst.set(screen.centerX() - aw, screen.centerY() - ah, screen.centerX() + aw, screen.centerY() + ah)
        canvas.drawBitmap(art, null, dst, bmpPaint); canvas.drawColor(0xD9000000.toInt())
        val side = height * 0.62f; val x = width * 0.12f; val y = (height - side) / 2
        val k = minOf(side / art.width, side / art.height); val w = art.width * k; val h = art.height * k
        dst.set(x + (side - w) / 2, y + (side - h) / 2, x + (side + w) / 2, y + (side + h) / 2)
        seg.reset(); seg.addRoundRect(dst, 14 * dp, 14 * dp, Path.Direction.CW)
        canvas.save(); canvas.clipPath(seg); canvas.drawBitmap(art, null, dst, bmpPaint); canvas.restore()
        val tx = x + side + 32 * dp; val room = width - tx - cornerInset - 16 * dp; val song = PcData.song
        write(canvas, clock(), tx, y + side * 0.42f, plain, side * 0.42f, 0xE6FFFFFF.toInt(), Paint.Align.LEFT)
        text.typeface = bold[0]; text.textSize = 24 * dp
        song?.let { write(canvas, cut(it.title, room), tx, y + side * 0.7f, bold, 24 * dp, Color.WHITE, Paint.Align.LEFT)
            text.typeface = plain[0]; text.textSize = 18 * dp
            write(canvas, cut(it.artist, room), tx, y + side * 0.7f + 28 * dp, plain, 18 * dp, 0xB3FFFFFF.toInt(), Paint.Align.LEFT) }
    }

    private val pill = RectF()

    /** Un dato de la barra: su texto, el color y, si está en marcha (directo, grabación), la píldora de ese color. */
    private data class BarItem(val text: String, val color: Int, val chip: Boolean, val dot: Boolean = false, /** Lo mismo que dice la tarjeta de aviso, mientras se ve. */ val note: Boolean = false)
    private var barItems: List<BarItem> = emptyList()
    private var barClock = ""
    private val es = java.util.Locale("es", "ES")

    /** Lo que se ha elegido no ver en la barra: directo, espectadores, grabacion, fps, bitrate, perdidos, cpu, hora. Lo que va mal sale siempre. */
    var barHide: Set<String> = emptySet()
        set(v) { if (field != v) { field = v; barItems = emptyList(); invalidate() } }

    /** Prepara lo que dice la barra; solo pide redibujar si ha cambiado algo (antes, 4 veces por segundo siempre). */
    fun updateBar() {
        val b = Obs.bar
        val now = SystemClock.elapsedRealtime()
        val l = ArrayList<BarItem>(6)
        fun item(t: String, color: Int = GRAY, dot: Boolean = false) { l.add(BarItem(t, color, false, dot)) }
        if (b == null) { if (cable) item("OBS sin conectar", 0xFF66708A.toInt(), true) else item(if (power) "Cargando, sin ordenador" else "Sin cable: enchúfalo al ordenador", AMBER, true) }
        else {
            (alert ?: offer)?.let { l.add(BarItem(it, 0xFFB45309.toInt(), true, note = true)) }
            // Primero lo que está en marcha, en su píldora de color; después, los datos en gris (en amarillo o rojo, si algo va mal).
            fun see(k: String) = k !in barHide
            if (see("directo")) b.live?.let { l.add(BarItem("En directo  " + it.label(now), 0xFFE5322D.toInt(), true)) }
            if (see("espectadores") && Twitch.viewers >= 0) item(String.format(es, "%,d", Twitch.viewers) + if (Twitch.viewers == 1) " espectador" else " espectadores", 0xFFB79CFF.toInt())
            if (see("grabacion")) b.rec?.let { l.add(BarItem((if (it.paused) "Grabación en pausa  " else "Grabando  ") + it.label(now), if (it.paused) 0xFF5B6478.toInt() else 0xFFB3261E.toInt(), true)) }
            if (b.live == null && b.rec == null) item("OBS conectado", GREEN, true)
            (b.fps > 0 && b.fps < 25).let { bad -> if (see("fps") || bad) item("${Math.round(b.fps)} fps", if (bad) AMBER else GRAY) }
            (b.congestion > 0.5).let { bad -> if (b.live != null && (see("bitrate") || bad)) item(String.format(es, "%,d kbps", b.kbps), if (bad) AMBER else GRAY) }
            if (see("perdidos") || (b.dropped > 0 && b.droppedPct >= 1)) item(if (b.dropped == 0L) "Perdidos 0" else "Perdidos ${b.dropped} (${String.format(es, "%.1f", b.droppedPct)} %)", when { b.dropped == 0L -> GRAY; b.droppedPct < 1 -> AMBER; else -> RED })
            if (see("cpu") || b.cpu > 80) item("CPU ${Math.round(b.cpu)} %", if (b.cpu > 80) AMBER else GRAY)
        }
        val clock = if ("hora" in barHide) "" else clock()
        if (l == barItems && clock == barClock) return
        barItems = l; barClock = clock
        invalidate()
    }

    /** Salvapantallas: se redibuja solo cuando cambia el minuto. */
    fun tickClock() {
        val clock = clock()
        if (clock != barClock) { barClock = clock; invalidate() }
    }

    private fun drawBar(canvas: Canvas) {
        if (!showBar) return
        val h = barH
        val y = h / 2 + 4.3f * dp
        val size = 12.5f * dp
        var x = gap + 2 * dp + cornerInset
        text.typeface = bold[0]; text.textSize = 13 * dp
        val clockX = width - gap - 2 * dp - cornerInset - text.measureText(barClock); val shy = card != null
        val end = minOf(clockX, if (shy) cardBox.left else clockX) - 10 * dp
        for (i in barItems.indices) {
            val it = barItems[i]
            if (it.note && shy) continue
            val letter = if (it.chip) bold else plain
            text.typeface = letter[0]; text.textSize = size
            val tw = text.measureText(it.text)
            val lead = if (it.chip || it.dot) 13 * dp else 0f // el punto de delante
            if (x + lead + tw + (if (it.chip) 17 * dp else 0f) > end) break // no cabe: antes la hora que el último dato
            if (it.chip) {
                pill.set(x, 3.5f * dp, x + lead + tw + 17 * dp, h - 3.5f * dp)
                fill.color = it.color
                canvas.drawRoundRect(pill, pill.height() / 2, pill.height() / 2, fill)
                x += 9 * dp
            }
            if (lead > 0) { fill.color = if (it.chip) Color.WHITE else chrome(it.color); canvas.drawCircle(x + 3.5f * dp, h / 2, 3.5f * dp, fill) }
            write(canvas, it.text, x + lead, y, letter, size, if (it.chip) Color.WHITE else chrome(if (it.dot) GRAY else it.color), Paint.Align.LEFT)
            x += lead + tw + (if (it.chip) 20 else 16) * dp
        }
        if (!shy || clockX > cardBox.right + 6 * dp) write(canvas, barClock, width - gap - 2 * dp - cornerInset, y, bold, 13 * dp, if (backdropOf(page)?.light == true) Skin.INK else 0xFFD6DBE6.toInt(), Paint.Align.RIGHT)
    }

    /** Todo menos la carpeta abierta: la barra, la página y el pie. */
    private fun drawBack(canvas: Canvas) {
        drawBackdrop(canvas)
        drawBar(canvas)
        canvas.save()
        canvas.translate(slide, 0f)
        useScreenArea()
        drawPage(canvas, page, folderFrom.takeIf { folder != null })
        canvas.restore()
        drawFooter(canvas)
    }

    /** Lo que lleva dentro una carpeta: su nombre y su cuadrícula. */
    private fun drawInside(canvas: Canvas, f: Int) {
        useFolderArea()
        write(canvas, deck.pages[f].name, panel.centerX(), panel.top + titleH * 0.72f, bold, 18 * dp, if (luma(skin.folder) > 150) Skin.INK else Color.WHITE)
        drawPage(canvas, f, null)
    }

    private fun drawAll(canvas: Canvas) {
        val f = folder
        val t = folderT
        // A medio abrir o cerrar, lo de detrás y lo de dentro se dibujan una sola vez y la gráfica los estira. Repetirlos en cada
        // fotograma, con cada letra a un tamaño distinto, es lo que más le cuesta a un móvil modesto.
        val moving = f != null && t > 0.02f && t < 1f && Build.VERSION.SDK_INT >= 29 && canvas.isHardwareAccelerated
        if (!moving) { behind = null; inside = null }
        // Lo de detrás se oscurece: un velo negro encima o, si ya es un dibujo hecho, ese dibujo más transparente sobre negro (se ve
        // igual y es una pasada menos por toda la pantalla).
        if (moving) { canvas.drawColor(Color.BLACK); (behind ?: Snap(screen) { drawBack(it) }.also { behind = it }).show(canvas, 1f - t * VEIL) }
        else drawBack(canvas)
        if (f == null) return
        if (!moving) { fill.color = Color.argb((t * VEIL * 255).toInt(), 0, 0, 0); canvas.drawRect(screen, fill) }
        // El panel es la propia tecla, que crece (y va tomando su color) hasta su tamaño final.
        useFolderArea()
        val src = folderFrom
        if (src != null && t <= 0.02f) return
        if (src != null) { useScreenArea(); boxOf(src, from) } else from.set(panel.centerX() - 1, panel.centerY() - 1, panel.centerX() + 1, panel.centerY() + 1)
        cur.set(lerp(from.left, panel.left, t), lerp(from.top, panel.top, t), lerp(from.right, panel.right, t), lerp(from.bottom, panel.bottom, t))
        fill.color = if (src != null) mix(looks[src]?.fill ?: src.color, skin.folder, (t * 2f).coerceAtMost(1f)) else (skin.folder and 0xFFFFFF) or ((t * 255).toInt().coerceIn(0, 255) shl 24)
        val rad = lerp(radius, radius + gap, t)
        canvas.drawRoundRect(cur, rad, rad, fill)
        // Lo de dentro, al tamaño que tiene ahora el panel.
        val save = if (t >= 1f || moving) canvas.save() else canvas.saveLayerAlpha(cur, (t * 255).toInt().coerceIn(0, 255)) // ya abierta, sin la capa de más
        canvas.translate(cur.left, cur.top)
        canvas.scale(cur.width() / panel.width(), cur.height() / panel.height())
        if (moving) (inside ?: Snap(RectF(0f, 0f, ceil(panel.width()), ceil(panel.height()))) { it.translate(-panel.left, -panel.top); drawInside(it, f) }.also { inside = it }).show(canvas, t)
        else { canvas.translate(-panel.left, -panel.top); drawInside(canvas, f) }
        canvas.restoreToCount(save)
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun drawPage(canvas: Canvas, p: Int, hidden: Key?) {
        val keys = deck.pages[p].keys
        val occ = used.getOrPut(p) {
            BooleanArray(deck.cols * deck.rows).also { a ->
                for (k in keys) for (dy in 0 until k.h) for (dx in 0 until k.w) { val i = k.pos + dy * deck.cols + dx; if (i in a.indices) a[i] = true }
            }
        }
        // Huecos vacíos: el sitio de una tecla, a oscuras. Sobre un fondo elegido, solo una sombra de luz (o nada, si así se pide).
        val base = baseOf(p)
        fill.color = if (base == PANEL) 0xFF222836.toInt() else if (base == Skin.BG) 0xFF141821.toInt() else if (luma(base) > 150) 0x52FFFFFF else 0x17FFFFFF
        if (skin.holes && !deck.pages[p].volumes) for (pos in occ.indices) if (!occ[pos]) { rectOf(pos, 1, 1, r); canvas.drawRoundRect(r, radius, radius, fill) }
        val now = SystemClock.uptimeMillis()
        for (i in keys.indices) {
            val k = keys[i]
            val look = looks[k] ?: continue
            if (k === hidden && folderT > 0.02f) continue // la carpeta «sale» de su tecla
            boxOf(k, r)
            canvas.save()
            canvas.translate(r.left, r.top)
            r.offsetTo(0f, 0f) // desde aquí, la esquina de la tecla es el (0, 0)
            // La que alterna, después del primer toque, se ve con su otro aspecto.
            val f = k.other?.takeIf { states[look.id]?.alt == true }; val fl = f?.let { looks[it] }
            if (f != null && fl != null) drawKey(canvas, f, fl, now) else drawKey(canvas, k, look, now)
            canvas.restore()
        }
        if (keys.isEmpty()) if (deck.pages[p].volumes) drawTip(canvas, "No hay ningún programa con sonido", noSound) else drawTip(canvas, if (deck.pages[p].isFolder) "Carpeta vacía" else "Página vacía", "Toca aquí para crear la primera tecla.")
    }

    private val tip = RectF()
    /** Qué hacer si la página de volúmenes está vacía. */
    var noSound = ""
        set(v) { if (v != field) { field = v; invalidate() } }
    /** Una página sin teclas dice qué hacer. Al tocar el cartel se abre el editor en ella. */
    private fun drawTip(canvas: Canvas, title: String, todo: String) {
        text.typeface = plain[0]; text.textSize = 14 * dp
        val w = text.measureText(todo) / 2 + 24 * dp
        tip.set(area.centerX() - w, area.centerY() - 33 * dp, area.centerX() + w, area.centerY() + 33 * dp)
        fill.color = CARD
        canvas.drawRoundRect(tip, 16 * dp, 16 * dp, fill)
        write(canvas, title, tip.centerX(), tip.top + 28 * dp, bold, 17 * dp, Color.WHITE)
        write(canvas, todo, tip.centerX(), tip.top + 49 * dp, plain, 14 * dp, GRAY)
    }

    /** Una tecla: su base, la tapa iluminada desde dentro y lo que lleva escrito. [r] es su sitio. */
    private fun drawKey(canvas: Canvas, k: Key, look: Look, now: Long) {
        val st = states[look.id]
        val on = st != null && st.on
        val thumb = if (look.song) cover else look.scene?.let { thumbs[it] }
        val photo = thumb ?: k.image.takeIf { k.full }
        val m = mold(r.width(), r.height())
        val relief = skin.style == Style.RELIEF; val neon = skin.style == Style.NEON
        // Encendida (grabando, en directo, escena en emisión…): la luz se sale de la tecla. Las escenas con miniatura, en rojo, como el «programa» de OBS.
        // En el neón siempre hay algo de luz.
        if (on || neon) {
            val c = (if (thumb != null && on) RED else look.halo) and 0xFFFFFF
            ring.color = c or (if (on) 0x2E000000 else 0x1C000000); ring.strokeWidth = 7 * dp; canvas.drawRoundRect(r, radius, radius, ring)
            ring.color = c or (if (on) 0x59000000 else 0x33000000); ring.strokeWidth = 4 * dp; canvas.drawRoundRect(r, radius, radius, ring)
        }
        // Pulsar: la tapa baja hasta su base y se ilumina; al soltarla, sube. Las que no tienen relieve se encogen.
        val t = pressT(look.id, now)
        if (relief) {
            dst.set(r.left, r.top + LIP * dp, r.right, r.bottom + LIP * dp)
            fill.color = look.dim
            canvas.drawRoundRect(dst, radius, radius, fill)
        }
        if (t > 0f) {
            animating = true
            if (relief) canvas.translate(0f, LIP * dp * t)
            val s = 1f - (if (relief) 0.035f else 0.06f) * t; canvas.scale(s, s, r.centerX(), r.centerY())
        }
        marks[look.id]?.let { if (!it.ok && !still) { val x = (now - it.at) / 380f; if (x < 1f) canvas.translate(Math.sin(x * 6 * Math.PI).toFloat() * (1f - x) * 7 * dp, 0f) } }
        val name = nameOf(k, look, st)
        if (photo != null) { drawThumb(canvas, photo, m, if (thumb == null) k.motion else null, thumb != null || name.lines.isNotEmpty()); if (look.song && paused) drawPause(canvas, m) }
        else drawCap(canvas, look, m, on, t)
        dst.set(r); dst.inset(dp / 2, dp / 2)
        when (skin.style) {
            Style.RELIEF -> canvas.drawRoundRect(dst, radius - dp / 2, radius - dp / 2, m.edge)
            Style.GLASS -> canvas.drawRoundRect(dst, radius - dp / 2, radius - dp / 2, m.rim)
            Style.NEON -> if (!on) { ring.color = look.tint.glow; ring.strokeWidth = 2 * dp; dst.set(r); dst.inset(dp, dp); canvas.drawRoundRect(dst, radius - dp, radius - dp, ring) }
            else -> {}
        }
        if (on) {
            ring.color = if (thumb != null) RED else look.edgeOn; ring.strokeWidth = 3 * dp
            dst.set(r); dst.inset(1.5f * dp, 1.5f * dp)
            canvas.drawRoundRect(dst, radius - 1.5f * dp, radius - 1.5f * dp, ring)
        }
        val vol = if (look.slider) volOf(look.id, st, now) else -1f
        if (vol >= 0f && look.fader) { drawFader(canvas, k, look, vol, m, st?.off == true, name); drawConfirm(canvas, look.id, now, m); drawMark(canvas, look.id, now); return }
        if (vol >= 0f) drawVolume(canvas, k, vol, m, st?.off == true, look)
        if (photo != null && (thumb != null || st?.icon == null)) {
            if (thumb == null && st?.off == true) { // silenciada: la foto, tachada
                val d = minOf(r.width(), r.height()) * 0.2f; val y = r.top + r.height() * 0.4f
                for (i in 0..1) { ring.strokeWidth = d * (if (i == 0) 0.62f else 0.3f); ring.color = if (i == 0) 0x99000000.toInt() else Color.WHITE; canvas.drawLine(r.centerX() - d, y - d, r.centerX() + d, y + d, ring) }
            }
            drawName(canvas, name, Color.WHITE, true, r.bottom - (skin.foot + 1) * dp)
        } else {
            // Mientras se arrastra, en lugar del icono, cuánto.
            val live = if (vol >= 0f && slides.values.any { it.moved && it.id == look.id }) KeyState(false, null, "${Math.round(vol * 100)} %") else st
            drawContent(canvas, k, look, live, name, if (photo != null) Color.WHITE else if (on && darkCap) look.over else look.tint.ink)
        }
        // La pegatina del tema, en la esquina: asoma un poco. (Igual que en el editor.)
        if (skin.stickers.isNotEmpty() && !look.slider) { val z = (minOf(r.width(), r.height()) * 0.34f).coerceIn(14 * dp, 40 * dp); skin.stickers[k.pos % skin.stickers.size].draw(canvas, stickerPaint, r.right - 0.3f * z, r.top + 0.3f * z, z) }
        if (look.input != null) drawLevel(canvas, look.input, st?.off == true, name)
        drawConfirm(canvas, look.id, now, m)
        drawMark(canvas, look.id, now)
        if (hintKey == look.id && now - hintAt < 1300) {
            animating = true
            fill.color = 0xD9000000.toInt()
            canvas.drawRoundRect(r, radius, radius, fill)
            val size = (minOf(r.height(), r.width()) * 0.13f).coerceIn(9 * dp, 16 * dp)
            write(canvas, "Mantén", r.centerX(), r.centerY() - size * 0.2f, bold, size, Color.WHITE)
            write(canvas, "pulsada", r.centerX(), r.centerY() + size, bold, size, Color.WHITE)
        }
    }

    /** La tapa de una tecla, en cada estilo. [t]: cuánto se está pulsando. */
    private fun drawCap(canvas: Canvas, look: Look, m: Mold, on: Boolean, t: Float) {
        fun cap(c: Int) { fill.color = c; canvas.drawRoundRect(r, radius, radius, fill) }
        fun lit(c: Int) = if (t > 0f) mix(c, look.lit, t) else c
        when (skin.style) {
            Style.RELIEF -> {
                cap(lit(if (on) look.warm else look.fill))
                canvas.drawRoundRect(r, radius, radius, m.light)
                if (on || t > 0f) { m.bright.alpha = if (on) 255 else (t.coerceAtMost(1f) * 255).toInt(); canvas.drawRoundRect(r, radius, radius, m.bright) }
            }
            Style.FLAT -> cap(lit(if (on) look.warm else look.fill))
            Style.GLASS -> {
                cap(if (luma(look.base) > 150) 0x33FFFFFF else 0x33000000)
                cap(alpha(lit(look.fill), (if (on) 0.8f else 0.46f) + 0.2f * t.coerceIn(0f, 1f)))
                canvas.drawRoundRect(r, radius, radius, m.sheen)
            }
            Style.NEON -> {
                cap(0xE00A0D14.toInt())
                canvas.drawRoundRect(r, radius, radius, look.aura(m))
                if (on || t > 0f) cap(alpha(look.fill, if (on) 0.5f + 0.2f * t.coerceIn(0f, 1f) else 0.4f * t.coerceIn(0f, 1f)))
            }
            Style.PLAIN -> if (on) cap(lit(look.fill)) else { cap(if (luma(look.base) > 150) 0xB8FFFFFF.toInt() else Skin.plainCap(look.base)); if (t > 0f) cap(alpha(look.fill, 0.45f * t.coerceIn(0f, 1f))) }
        }
    }

    /** ¿Las tapas de este estilo no llevan su color, sino uno neutro? */
    private val darkCap get() = skin.style == Style.NEON || skin.style == Style.PLAIN

    /** Cuánto suena el programa de una tecla de volumen: de 0 a 1, [PcData.CALLADO] o [PcData.NI_IDEA]. */
    var sound: ((Key) -> Float)? = null
    /** Lo que se ve de cada una: el sonido sube de golpe y baja poco a poco, y la que se calla se va apagando ([dim]). */
    private class Meter(var level: Float, var dim: Float, var at: Long, var known: Boolean = false)
    private val meters = HashMap<String, Meter>()
    private fun meterOf(id: String, k: Key, muted: Boolean, now: Long): Meter? {
        val s = sound?.invoke(k) ?: return null
        val to = if (muted) 0f else s.coerceAtLeast(0f); val rest = if (s == PcData.CALLADO && !muted) 1f else 0f
        val m = meters.getOrPut(id) { Meter(to, rest, now) }; m.known = s != PcData.NI_IDEA && !muted
        val t = (now - m.at) / 1000f; m.at = now
        if (t > 0.6f || still) { m.level = to; m.dim = rest; return m } // no se estaba viendo
        m.level = if (to > m.level) m.level + (to - m.level) * (t * 20).coerceAtMost(1f) else (m.level - t * 1.3f).coerceAtLeast(to)
        m.dim = if (rest > m.dim) (m.dim + t * 2f).coerceAtMost(rest) else (m.dim - t * 5f).coerceAtLeast(rest)
        if (abs(m.level - to) > 0.004f || m.dim != rest) animSlow = true
        return m
    }

    /** Mezclador: la tecla se llena hasta donde está el volumen, con una raya en el borde. Por dentro de lo lleno sube y baja lo que suena. */
    private fun drawVolume(canvas: Canvas, k: Key, vol: Float, m: Mold, muted: Boolean, look: Look, vararg words: RectF): Float {
        val v = vol.coerceIn(0f, 1f); val s = meterOf(look.id, k, muted, SystemClock.uptimeMillis()); val dim = s?.dim ?: 0f
        canvas.save()
        canvas.clipPath(m.outline)
        val across = lies(k)
        val at = if (across) r.left + r.width() * v else r.bottom - r.height() * v
        // En las teclas que ya son oscuras se llena de color lo que hay; en las demás, se apaga lo que falta.
        dst.set(r)
        if (darkCap) { if (across) dst.right = at else dst.top = at } else if (across) dst.left = at else dst.bottom = at
        fill.color = if (darkCap) alpha(look.fill, 0.62f - 0.34f * dim) else 0x80000000.toInt(); canvas.drawRect(dst, fill)
        // De lo que está lleno, lo que suena brilla y lo demás se queda un poco más oscuro.
        if (s != null && s.known) {
            if (across) dst.set(r.left + r.width() * v * s.level, r.top, at, r.bottom) else dst.set(r.left, at, r.right, r.bottom - r.height() * v * s.level)
            fill.color = alpha(Color.BLACK, 0.26f * (1f - dim)); canvas.drawRect(dst, fill)
        }
        if (dim > 0f && !darkCap) { fill.color = alpha(Color.BLACK, 0.5f * dim); canvas.drawRect(r, fill) }
        val t = 1.5f * dp
        if (across) { val x = at.coerceIn(r.left + t, r.right - t); dst.set(x - t, r.top, x + t, r.bottom) } else { val y = at.coerceIn(r.top + t, r.bottom - t); dst.set(r.left, y - t, r.right, y + t) }
        fill.color = alpha(if (darkCap) look.tint.ink else Color.WHITE, if (muted) 0.5f else 1f - 0.45f * dim)
        // Si la raya pasa por detrás de algo escrito, se corta ahí: si no, no se leería. [words] va de izquierda a derecha y de arriba abajo.
        for (w in words) if (dst.right > w.left && dst.left < w.right && dst.bottom > w.top && dst.top < w.bottom) {
            if (across) { canvas.drawRect(dst.left, dst.top, dst.right, w.top, fill); dst.top = w.bottom } else { canvas.drawRect(dst.left, dst.top, w.left, dst.bottom, fill); dst.left = w.right }
        }
        if (dst.right > dst.left && dst.bottom > dst.top) canvas.drawRect(dst, fill)
        canvas.restore()
        return dim
    }

    private val number = RectF()
    private val named = RectF()
    private val tile = RectF()

    /** Una tecla de la página de volúmenes. Alta: cuánto, el icono del programa y su nombre, de arriba abajo; baja: el icono al lado de cuánto. Silenciada, el icono se apaga y lo dice. */
    private fun drawFader(canvas: Canvas, k: Key, look: Look, vol: Float, m: Mold, off: Boolean, name: Fit) {
        val ink = look.tint.ink; val cx = r.centerX(); val tall = r.height() > r.width() * 1.25f || r.height() > 200 * dp
        val foot = r.bottom - skin.foot * dp - name.lines.size * name.size * 1.15f
        val much = if (off) "Silenciado" else "${Math.round(vol * 100)} %"
        val free = foot - r.top - 4 * dp
        val side = if (tall) minOf(r.width() * 0.56f, free * 0.5f, 112 * dp) else minOf(free * 0.64f, r.width() * 0.34f)
        val w = if (tall) r.width() - 2 * skin.side * dp else r.width() - side - 26 * dp
        val start = (if (tall) minOf(r.width() * 0.2f, 34 * dp) else free * 0.4f) * (if (off && tall) 0.8f else 1f)
        val f = look.live?.takeIf { it.text == much && it.w == w && it.start == start } ?: fit(much, numLetter, w, start, 9 * dp, false).also { look.live = it }
        text.typeface = f.face; text.textSize = f.size
        val tw = text.measureText(f.lines[0])
        // Dónde va cada cosa.
        val tx = if (tall) cx else cx + (side + 8 * dp) / 2; val ty = if (tall) r.top + 12 * dp + start * 0.75f else r.top + 4 * dp + free / 2 + f.size * 0.343f
        val ix = if (tall) cx else cx - (tw + 8 * dp) / 2; val iy = if (tall) (ty + 6 * dp + foot) / 2 else r.top + 4 * dp + free / 2
        number.set(tx - tw / 2 - 6 * dp, ty - f.size * 0.8f, tx + tw / 2 + 6 * dp, ty + f.size * 0.12f)
        text.typeface = name.face; text.textSize = name.size
        val nw = name.lines.maxOfOrNull { text.measureText(it) } ?: 0f
        named.set(cx - nw / 2 - 6 * dp, foot + name.size * 0.2f, cx + nw / 2 + 6 * dp, r.bottom - skin.foot * dp + name.size * 0.25f)
        val gap = if (k.image != null) 0f else 5 * dp // la inicial va en un cuadro que deja ver lo de detrás
        tile.set(ix - side / 2 - gap, iy - side / 2 - gap, ix + side / 2 + gap, iy + side / 2 + gap)
        val dim = if (tall) drawVolume(canvas, k, vol, m, off, look, number, tile, named) else drawVolume(canvas, k, vol, m, off, look, tile, number, named)
        val soft = 1f - 0.35f * dim
        text.typeface = f.face; text.textSize = f.size
        if (look.pale) { text.color = 0x4D000000; canvas.drawText(f.lines[0], tx, ty + dp, text) }
        text.color = alpha(ink, if (off) 0.82f else soft); canvas.drawText(f.lines[0], tx, ty, text)
        drawProgram(canvas, k, look, ix, iy, side, off, soft)
        drawName(canvas, name, alpha(ink, soft), look.pale, r.bottom - skin.foot * dp)
    }

    /** El icono de un programa. Si su ordenador no lo da, la inicial en un cuadro; para los sonidos del sistema, un altavoz. */
    private fun drawProgram(canvas: Canvas, k: Key, look: Look, cx: Float, cy: Float, side: Float, off: Boolean, soft: Float) {
        dst.set(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2)
        if (off) canvas.saveLayerAlpha(dst, 130)
        val ink = alpha(look.tint.ink, soft)
        if (k.image != null) { bmpPaint.alpha = (255 * soft).toInt(); canvas.drawBitmap(k.image, null, dst, bmpPaint); bmpPaint.alpha = 255 }
        else {
            fill.color = if (look.pale) 0x33FFFFFF else 0x24000000; canvas.drawRoundRect(dst, side * 0.24f, side * 0.24f, fill)
            if (k.action?.optString("app") == "sonidos-del-sistema") { val z = side * 0.62f; canvas.save(); canvas.translate(cx - z / 2, cy - z / 2); canvas.scale(z / 24, z / 24); fill.color = ink; canvas.drawPath(glyphs.getValue("oferta"), fill); canvas.restore() }
            else { text.typeface = bold[0]; text.textSize = side * 0.56f; text.color = ink; canvas.drawText(k.label.trim().take(1).uppercase(), cx, cy + side * 0.2f, text) }
        }
        val d = side * 0.42f
        if (off) { eraser.strokeWidth = side * 0.22f; canvas.drawLine(cx - d, cy - d, cx + d, cy + d, eraser); canvas.restore(); ring.strokeWidth = side * 0.08f; ring.color = look.tint.ink; canvas.drawLine(cx - d, cy - d, cx + d, cy + d, ring) }
    }

    /** Progreso (0..1) de la animación de pulsar de una tecla. */
    private fun pressT(id: String, now: Long): Float {
        downAt[id]?.let { return ((now - it) / 70f).coerceIn(0f, 1f) }
        val u = upAt[id] ?: return 0f
        val x = (now - u) / 200f
        if (x >= 1f) { upAt.remove(id); return 0f }
        // Vuelta con rebote suave.
        return (1f - x) * (1f - x) * (1f + 2.2f * x)
    }

    /** Miniatura de la escena (o la foto de la tecla), recortada a su forma y con sombra abajo para el nombre. */
    private fun drawThumb(canvas: Canvas, b: Bitmap, m: Mold, motion: android.graphics.drawable.Drawable?, shade: Boolean) {
        canvas.save()
        canvas.clipPath(m.outline)
        val sc = maxOf(r.width() / b.width, r.height() / b.height)
        val w = b.width * sc; val h = b.height * sc
        dst.set(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2)
        drawImage(canvas, b, motion, bmpPaint)
        if (shade) canvas.drawRect(r, m.shade)
        canvas.restore()
    }

    /** Una imagen en [dst]; si es un GIF, moviéndose. */
    private fun drawImage(canvas: Canvas, b: Bitmap, motion: android.graphics.drawable.Drawable?, p: Paint) {
        if (motion == null) { canvas.drawBitmap(b, null, dst, p); return }
        motion.setBounds(dst.left.toInt(), dst.top.toInt(), ceil(dst.right).toInt(), ceil(dst.bottom).toInt()); motion.draw(canvas)
    }

    /** La música está en pausa: la carátula se apaga y lleva las dos barras. */
    private fun drawPause(canvas: Canvas, m: Mold) {
        canvas.save()
        canvas.clipPath(m.outline)
        fill.color = 0x73000000; canvas.drawRect(r, fill)
        canvas.restore()
        val s = minOf(r.width(), r.height()) * 0.11f
        val y = r.top + r.height() * 0.38f
        fill.color = Color.WHITE
        for (x in floatArrayOf(-1.25f, 0.45f)) { dst.set(r.centerX() + x * s, y - s * 1.2f, r.centerX() + (x + 0.8f) * s, y + s * 1.2f); canvas.drawRoundRect(dst, s * 0.2f, s * 0.2f, fill) }
    }

    /** Medidor del audio, como el de una mesa de mezclas: diez luces en el lateral de la tecla, del verde al rojo. */
    private fun drawLevel(canvas: Canvas, input: String, muted: Boolean, name: Fit) {
        val lv = levels[input] ?: return
        if (!muted) animSlow = true
        val top = r.top + 9 * dp
        val step = (r.bottom - 14 * dp - name.lines.size * name.start * 1.15f - top) / 10
        if (step < 3 * dp) return
        for (i in 0 until 10) { // de abajo arriba
            val y = top + (9 - i) * step
            dst.set(r.right - 11 * dp, y, r.right - 7 * dp, y + step - 2 * dp)
            fill.color = if (muted || lv * 10 <= i) (if (darkCap) 0x33FFFFFF else 0x47000000) else if (i == 9) RED else if (i >= 7) AMBER else GREEN
            canvas.drawRoundRect(dst, 1.2f * dp, 1.2f * dp, fill)
        }
    }

    private val pm = android.graphics.PathMeasure()
    private val seg = Path()

    /** Anillo que se va llenando mientras se mantiene una tecla que pide confirmación. */
    private fun drawConfirm(canvas: Canvas, id: String, now: Long, m: Mold) {
        if (confirmAt.isEmpty() && holdRing.isEmpty()) return
        val c = confirmAt.values.firstOrNull { it.first == id }
        val hcur = if (c == null) holdRing.values.firstOrNull { it.first == id } else null
        if (c == null && hcur == null) return
        animating = true
        val t = if (c != null) ((now - c.second).toFloat() / HOLD).coerceIn(0f, 1f)
                else ((now - hcur!!.second - 120).toFloat() / (LONG - 120)).coerceIn(0f, 1f)
        if (t <= 0f) return
        pm.setPath(m.outline, true)
        seg.reset(); pm.getSegment(0f, pm.length * t, seg, true)
        ring.color = Color.WHITE
        ring.strokeWidth = 5 * dp
        canvas.drawPath(seg, ring)
    }

    /** El nombre de la tecla (o lo que diga ahora mismo: «Silenciado», el tiempo que lleva grabando…), ya encajado en su ancho. */
    private fun nameOf(k: Key, look: Look, st: KeyState?): Fit {
        // «Sin nombres»: se siguen viendo en las teclas que no tienen otra cosa y cuando dicen algo de ahora mismo.
        val bare = skin.names == 0f && (st?.icon != null || k.image != null || k.icon.isNotEmpty() || k.folderPage != null)
        val s = st?.label ?: if (bare) "" else k.label
        val w = r.width() - 2 * skin.side * dp
        val start = (minOf(r.height(), r.width()) * 0.15f).coerceIn(10 * dp, 22 * dp) * (if (skin.names == 0f) 1f else skin.names)
        look.name?.let { if (it.text == s && it.w == w && it.start == start) return it }
        return fit(s, tagLetter, w, start, 8 * dp, true).also { look.name = it }
    }

    /** Escribe el nombre; [y] es la línea de base de la última línea. */
    private fun drawName(canvas: Canvas, f: Fit, color: Int, pale: Boolean, y: Float) {
        text.typeface = f.face; text.textSize = f.size
        for (i in f.lines.indices) {
            val ly = y - (f.lines.size - 1 - i) * f.size * 1.15f
            if (pale) { text.color = 0x4D000000; canvas.drawText(f.lines[i], r.centerX(), ly + dp, text) }
            text.color = color
            canvas.drawText(f.lines[i], r.centerX(), ly, text)
        }
    }

    private fun drawContent(canvas: Canvas, k: Key, look: Look, st: KeyState?, name: Fit, ink: Int) {
        val over = ink != look.tint.ink; val tone = if (over) ink else look.tint.icon; val pale = if (over) luma(ink) > 150 else look.pale
        val cx = r.centerX()
        // El dibujo va centrado en lo que deja libre el nombre.
        val free = r.height() - name.lines.size * name.start * 1.15f
        val cy = r.top + free / 2
        val ar = (minOf(free, r.width()) * 0.5f).coerceAtLeast(12 * dp)
        val live = st?.icon
        val off = st != null && st.off
        if (off) canvas.saveLayer(r, null) // silenciado: el dibujo se recorta y se tacha
        var side = ar
        if (live != null) { // el número de un contador, un reloj o un temporizador: se estrecha o se encoge hasta caber
            val w = r.width() - 2 * skin.side * dp
            val f = look.live?.takeIf { it.text == live && it.w == w && it.start == ar } ?: fit(live, numLetter, w, ar, 10 * dp, false).also { look.live = it }
            text.typeface = f.face; text.textSize = f.size; text.color = tone
            canvas.drawText(f.lines[0], cx, cy + f.size * 0.343f, text)
        } else if (k.image != null) {
            side = ar * 1.5f
            val sc = minOf(side / k.image.width, side / k.image.height)
            val w = k.image.width * sc; val h = k.image.height * sc
            dst.set(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2)
            val dye = if (over && k.tintable) look.dyeOn else look.dye
            tintPaint.colorFilter = dye
            drawImage(canvas, k.image, k.motion, if (dye == null) bmpPaint else tintPaint)
        } else if (k.icon.isNotEmpty()) write(canvas, k.icon, cx, cy + ar * 0.35f, plain, ar, tone)
        else if (k.folderPage != null) drawFolderIcon(canvas, look.minis, cx, cy, minOf(r.width() * 0.62f, free * 0.78f), if (skin.style == Style.PLAIN && !pale) alpha(ink, 0.14f) else 0x47FFFFFF)
        else { // solo el nombre: en el centro
            if (off) canvas.restore()
            drawName(canvas, name, ink, pale, r.centerY() + (name.lines.size * 0.575f - 0.242f) * name.size)
            return
        }
        if (off) {
            val d = side * 0.4f
            eraser.strokeWidth = side * 0.24f; canvas.drawLine(cx - d, cy - d, cx + d, cy + d, eraser)
            canvas.restore()
            ring.strokeWidth = side * 0.085f; ring.color = tone; canvas.drawLine(cx - d, cy - d, cx + d, cy + d, ring)
        }
        drawName(canvas, name, ink, pale, r.bottom - skin.foot * dp)
    }

    /** Icono de carpeta estilo iOS: en pequeño, las teclas que tiene dentro. */
    private fun drawFolderIcon(canvas: Canvas, minis: IntArray, cx: Float, cy: Float, side: Float, back: Int) {
        dst.set(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2)
        fill.color = back
        canvas.drawRoundRect(dst, side * 0.22f, side * 0.22f, fill)
        val g = side * 0.05f; val pad = side * 0.07f
        val cell = (side - 2 * pad - 2 * g) / 3
        for (i in minis.indices) {
            val x = cx - side / 2 + pad + (i % 3) * (cell + g)
            val y = cy - side / 2 + pad + (i / 3) * (cell + g)
            dst.set(x, y, x + cell, y + cell)
            fill.color = minis[i]
            canvas.drawRoundRect(dst, cell * 0.26f, cell * 0.26f, fill)
        }
    }

    /** Una pestaña: su página, el nombre ya recortado y su sitio. */
    private class Tab(val page: Int, val name: String, val box: RectF)
    /** Las pestañas dibujadas, para saber cuál se toca. Se calculan una vez, no en cada fotograma. */
    private val tabs = ArrayList<Tab>()
    private var tabsReady = false
    private var tabLetter = 0
    private val tabSize = 12.5f * dp

    /** Reparte las pestañas en el centro del pie. Si no caben, la letra se estrecha y, después, se recortan los nombres más largos; si aun así no caben, quedan en puntitos. */
    private fun placeTabs() {
        tabsReady = true
        tabs.clear()
        val main = mainPages()
        if (main.size < 2) return
        val pad = 11 * dp; val gapX = 4 * dp
        val room = width - 2 * (90 * dp + cornerInset) - gapX * (main.size - 1)
        val full = main.map { i -> deck.pages[i].name.ifBlank { "Página ${i + 1}" } }
        text.textSize = tabSize
        for (max in 160 downTo 44 step 4) for (l in if (max == 160) 0..2 else 2..2) {
            text.typeface = bold[l]
            val names = full.map { cut(it, max * dp - 2 * pad) }
            val widths = names.map { text.measureText(it) + 2 * pad }
            if (widths.sum() > room) continue
            var x = (width - widths.sum() - gapX * (main.size - 1)) / 2
            val y = height - bottom / 2 - 2 * dp
            tabLetter = l
            for ((n, i) in main.withIndex()) { tabs.add(Tab(i, names[n], RectF(x, y - 10 * dp, x + widths[n], y + 10 * dp))); x += widths[n] + gapX }
            return
        }
    }

    private val pencil by lazy { // el mismo lápiz del editor (Lucide), en un cuadro de 24
        Path().apply {
            moveTo(21.174f, 6.812f); arcTo(16.362f, 2f, 22f, 7.638f, 45f, -180f, false); lineTo(3.842f, 16.174f); quadTo(3.5f, 16.52f, 3.342f, 17.004f)
            lineTo(2.021f, 21.356f); quadTo(1.9f, 22.1f, 2.644f, 21.978f); lineTo(6.997f, 20.658f); quadTo(7.47f, 20.5f, 7.827f, 20.161f); close()
            moveTo(15f, 5f); lineTo(19f, 9f)
        }
    }

    private fun drawFooter(canvas: Canvas) {
        val y = height - bottom / 2 - 2 * dp; val light = backdropOf(page)?.light == true
        if (!tabsReady) placeTabs()
        for (i in tabs.indices) {
            val t = tabs[i]; val sel = t.page == page
            if (sel) { fill.color = if (light) Skin.INK else 0xFFEEF1F8.toInt(); canvas.drawRoundRect(t.box, 10 * dp, 10 * dp, fill) }
            write(canvas, t.name, t.box.centerX(), y + tabSize * 0.343f, bold, tabSize, if (sel) (if (light) Color.WHITE else 0xFF0E1118.toInt()) else chrome(GRAY), step = tabLetter)
        }
        if (tabs.isEmpty()) {
            val main = mainPages(); val step = 12 * dp
            if (main.size > 1) for ((n, i) in main.withIndex()) {
                fill.color = if (i == page) (if (light) Skin.INK else Color.WHITE) else if (light) 0x4D1B2030 else if (backdropOf(page) != null) 0x59FFFFFF else 0xFF3C4559.toInt()
                canvas.drawCircle(width / 2f + (n - (main.size - 1) / 2f) * step, y, 3 * dp, fill)
            }
        }
        // Botón para editar (abajo a la izquierda).
        val x = gap + 4 * dp + cornerInset
        canvas.save()
        canvas.translate(x, y - 7 * dp); canvas.scale(14 * dp / 24, 14 * dp / 24)
        ring.color = chrome(GRAY); ring.strokeWidth = 2f
        canvas.drawPath(pencil, ring)
        canvas.restore()
        write(canvas, "Editar", x + 19 * dp, y + 4.4f * dp, bold, 13 * dp, chrome(GRAY), Paint.Align.LEFT)
        // Punto de estado: verde = el teclado USB está activo y con el cable enchufado; gris = no.
        fill.color = if (connected) GREEN else if (backdropOf(page) != null) chrome(GRAY) else 0xFF555B66.toInt()
        canvas.drawCircle(width - gap - 5 * dp - cornerInset, y, 4 * dp, fill)
        if (version.isNotEmpty()) write(canvas, version, width - gap - 15 * dp - cornerInset, y + 4 * dp, plain, 11 * dp, chrome(0xFF66708A.toInt()), Paint.Align.RIGHT)
    }

    private companion object {
        const val PANEL = Skin.PANEL
        const val CARD = 0xFF232A3A.toInt()
        const val VEIL = 0.7f // cuánto se oscurece lo de detrás de una carpeta
        const val GRAY = 0xFF9BA5BA.toInt()
        const val GREEN = 0xFF3DD68C.toInt()
        const val AMBER = 0xFFF2B33D.toInt()
        const val RED = 0xFFFF4A40.toInt()
        const val BLUE = 0xFF2F6FEB.toInt()
        /** Lo que sube la tapa de una tecla por encima de su base (dp). */
        const val LIP = 2.5f
        const val ALERT_MS = 6000L
        const val OFFER_MS = 20_000L
    }

    // ---------------------------------------------------------------- toques

    /** Devuelve la tecla bajo el dedo, o null. Con una carpeta abierta, tocar fuera del panel la cierra. */
    private fun hit(x: Float, y: Float): Pair<Int, Key>? {
        val f = open
        if (f != null) {
            useFolderArea()
            if (!panel.contains(x, y)) { closeFolder(); return null }
        } else useScreenArea()
        val p = f ?: page
        for (k in deck.pages[p].keys) {
            boxOf(k, r)
            if (r.contains(x, y)) return p to k
        }
        return null
    }

    private fun avgX(e: MotionEvent): Float { var t = 0f; for (i in 0 until e.pointerCount) t += e.getX(i); return t / e.pointerCount }
    private fun avgY(e: MotionEvent): Float { var t = 0f; for (i in 0 until e.pointerCount) t += e.getY(i); return t / e.pointerCount }

    /**
     * Pulsaciones que aún no se han enviado. Cada tecla espera unos milisegundos antes de enviarse:
     * si en ese tiempo apoya un segundo dedo (gesto de cambiar de página), se anula y no se envía nada.
     */
    private val waiting = HashMap<Int, Runnable>()
    private val TAP_WAIT = 45L
    /** Cambiar de página deslizando con dos dedos (Ajustes → Pantalla). Sin él, las teclas no esperan nada. */
    var swipePages = true
    /** Solo hay que esperar al segundo dedo si el gesto puede servir para algo. */
    private fun tapWait() = if (swipePages && (folder != null || mainPages().size > 1)) TAP_WAIT else 0L

    /** Suelta las teclas pulsadas; las que aún no se habían enviado se anulan sin enviar nada. */
    private fun releaseAll() {
        holeEnd()
        confirmAt.clear()
        for (l in logic.values) l.holdRun?.let { removeCallbacks(it) }
        val now = SystemClock.uptimeMillis()
        for ((pp, kk) in pressed.values) { val kid = "$pp:${kk.pos}"; downAt.remove(kid); upAt[kid] = now }
        for (r in waiting.values) removeCallbacks(r)
        val cancelled = waiting.keys + logic.keys + slides.keys
        for (s in slides.values) slideEnd(s)
        slides.clear(); waiting.clear(); logic.clear(); holdRing.clear()
        if (pressed.isEmpty()) return
        val ks = pressed.filterKeys { it !in cancelled }.values.distinctBy { it.first to it.second.pos }
        pressed.clear()
        invalidate()
        for ((p, k) in ks) onUp?.invoke(p, k)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (swallow && e.actionMasked != MotionEvent.ACTION_DOWN) {
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) swallow = false
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onActivity?.invoke()
                // Salvapantallas: el primer toque solo despierta (no pulsa nada).
                if (sleeping) { swallow = true; onWake?.invoke(); return true }
                swallow = false
                gesture = false
                // La tarjeta de aviso: la que lleva botón se toca entera; las demás solo se quitan tocándolas en la barra, para no quitarle el toque a una tecla.
                card?.takeIf { cardBox.contains(e.x, e.y) && (it.button.isNotEmpty() || e.y < barH + space) }?.let { c ->
                    swallow = true; c.until = 0; if (c === cameCard) arrivals.skip(); invalidate(); if (c === offered) onOffer?.invoke(); return true
                }
                // Pestaña de página (abajo): cambia de página.
                if (open == null && e.y > height - bottom - 4 * dp) {
                    tabs.firstOrNull { e.x >= it.box.left - 2 * dp && e.x <= it.box.right + 2 * dp }?.let { tab ->
                        val i = tab.page
                        if (i != page) { showPage(i); performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onSwipePage?.invoke(page) }
                        swallow = true
                        return true
                    }
                }
                if (open == null && e.y > height - bottom - 6 * dp && e.x < width * 0.18f + cornerInset) {
                    editTouch = true
                    postDelayed(editLong, 10_000)
                    return true
                }
                if (deck.pages[open ?: page].keys.isEmpty() && !deck.pages[open ?: page].volumes && tip.contains(e.x, e.y)) { editTouch = true; return true }
                if (Build.VERSION.SDK_INT >= 30) requestUnbufferedDispatch(e) // cada toque llega al momento
                press(e, 0)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Con un segundo dedo ya no es un toque en «Editar», ni se está manteniendo un hueco.
                holeEnd()
                if (editTouch) { editTouch = false; removeCallbacks(editLong) }
                if (e.pointerCount == 2 && tapWait() > 0 && slides.values.none { it.moved }) {
                    // Segundo dedo: empieza el gesto de cambiar de página; este dedo no pulsa teclas.
                    gesture = true
                    gestureDone = false
                    gx = avgX(e)
                    gy = avgY(e)
                    releaseAll()
                } else if (!gesture) {
                    press(e, e.actionIndex)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (holeAt != 0L && maxOf(abs(e.x - holeX), abs(e.y - holeY)) > 14 * dp) holeEnd()
                if (slides.isNotEmpty()) slideMove(e)
                if (gesture && !gestureDone && e.pointerCount >= 2) {
                    val dx = avgX(e) - gx
                    val dy = avgY(e) - gy
                    if (abs(dx) > 50 * dp && abs(dx) > 1.5f * abs(dy)) {
                        gestureDone = true
                        if (open != null) { closeFolder(); return true }
                        val main = mainPages()
                        val idx = main.indexOf(page) + if (dx < 0) 1 else -1
                        if (idx in main.indices) {
                            showPage(main[idx])
                            performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                            onSwipePage?.invoke(page)
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                holeEnd()
                if (editTouch && e.actionMasked == MotionEvent.ACTION_UP) {
                    editTouch = false
                    removeCallbacks(editLong)
                    onEdit?.invoke()
                    return true
                }
                val id = e.getPointerId(e.actionIndex)
                val pk = pressed.remove(id)
                // Con dos dedos en la misma tecla, sigue pulsada hasta que se levanta el último.
                val others = pressed.filterValues { it.first == pk?.first && it.second.pos == pk.second.pos }.keys
                if (others.isEmpty()) pk?.let { val kid = "${it.first}:${it.second.pos}"; downAt.remove(kid); upAt[kid] = SystemClock.uptimeMillis() }
                val s = slides.remove(id)
                if (s != null) {
                    slideEnd(s)
                    if (!s.moved && !s.lost) { onDown?.invoke(s.p, s.k); onUp?.invoke(s.p, s.k) }
                    invalidate()
                    if (e.actionMasked == MotionEvent.ACTION_UP) gesture = false
                    return true
                }
                val l = logic.remove(id)
                if (l != null) {
                    holdRing.remove(id)
                    l.holdRun?.let { removeCallbacks(it) }
                    if (!l.held) {
                        val kid = "${l.p}:${l.k.pos}"
                        val pend = pendingTap
                        if (l.mask and 1 != 0) {
                            if (pend != null && pend.first == kid) {
                                removeCallbacks(pend.second); pendingTap = null
                                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                onLogic?.invoke(l.p, l.k, "double")
                            } else {
                                // Otra tecla esperaba su segundo toque: se envía ya la suya.
                                pend?.let { removeCallbacks(it.second); it.second.run() }
                                val tap = Runnable { pendingTap = null; onLogic?.invoke(l.p, l.k, "tap") }
                                pendingTap = kid to tap
                                postDelayed(tap, DOUBLE)
                            }
                        } else onLogic?.invoke(l.p, l.k, "tap")
                    }
                    invalidate()
                    if (e.actionMasked == MotionEvent.ACTION_UP) gesture = false
                    return true
                }
                val conf = confirmAt.remove(id)
                if (conf != null && waiting.containsKey(id)) {
                    // Soltada antes de confirmar: no se envía nada y se avisa de que hay que mantenerla.
                    waiting.remove(id)?.let { removeCallbacks(it) }
                    hintKey = conf.first; hintAt = SystemClock.uptimeMillis()
                    invalidate()
                } else {
                    // Toque más corto que la espera: se envía ya la pulsación y luego la suelta.
                    waiting.remove(id)?.let { removeCallbacks(it); it.run() }
                    if (pk != null && others.all { it in waiting }) { invalidate(); onUp?.invoke(pk.first, pk.second) }
                }
                if (e.actionMasked == MotionEvent.ACTION_UP) gesture = false
            }
            MotionEvent.ACTION_CANCEL -> { gesture = false; editTouch = false; removeCallbacks(editLong); releaseAll() }
        }
        return true
    }

    private fun press(e: MotionEvent, i: Int) {
        val (p, k) = hit(e.getX(i), e.getY(i)) ?: run { if (i == 0 && e.pointerCount == 1) holeStart(e.getX(i), e.getY(i)); return }
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val fp = k.folderPage
        if (fp != null) { openFolder(fp, k); return }
        val id = e.getPointerId(i)
        pressed[id] = p to k
        val kid = "$p:${k.pos}"
        downAt[kid] = SystemClock.uptimeMillis(); upAt.remove(kid)
        invalidate()
        if (looks[k]?.slider == true && slideStart(e, i, p, k)) return
        if (needsConfirm?.invoke(p, k) == true) {
            // Acción delicada: se envía solo si se mantiene pulsada (el anillo se va llenando).
            confirmAt[id] = kid to SystemClock.uptimeMillis()
            val send = Runnable {
                waiting.remove(id); confirmAt.remove(id)
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                onDown?.invoke(p, k)
            }
            waiting[id] = send
            postDelayed(send, HOLD)
            return
        }
        val mask = logicOf?.invoke(p, k) ?: 0
        if (mask != 0) {
            val l = Logic(p, k, mask)
            if (mask and 2 != 0) {
                holdRing[id] = kid to SystemClock.uptimeMillis()
                val hr = Runnable {
                    l.held = true; holdRing.remove(id)
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onLogic?.invoke(p, k, "hold")
                    invalidate()
                }
                l.holdRun = hr
                postDelayed(hr, LONG)
            }
            logic[id] = l
            return
        }
        val wait = tapWait()
        if (wait == 0L) { onDown?.invoke(p, k); return }
        val send = Runnable { waiting.remove(id); onDown?.invoke(p, k) }
        waiting[id] = send
        postDelayed(send, wait)
    }
}

/** Un dibujo ya hecho, que la tarjeta gráfica mueve, estira o aclara sin tener que repetirlo (Android 10 en adelante). */
@android.annotation.TargetApi(29)
private class Snap(box: RectF, draw: (Canvas) -> Unit) {
    private val node = android.graphics.RenderNode("sdm").apply { setPosition(box.left.toInt(), box.top.toInt(), box.right.toInt(), box.bottom.toInt()); setUseCompositingLayer(true, null) }
    init { try { draw(node.beginRecording().apply { translate(-box.left, -box.top) }) } finally { node.endRecording() } }
    fun show(canvas: Canvas, alpha: Float) { node.setAlpha(alpha); canvas.drawRenderNode(node) }
}
