package org.sdm.panel

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import kotlin.math.abs

/** Dibuja la cuadrícula directamente en el Canvas (sin layouts ni listas) y reacciona al tocar, no al soltar. */
class DeckView(ctx: Context) : View(ctx) {

    var deck: Deck = Deck.parse("{}")
        set(v) {
            field = v
            ids.clear(); used.clear(); lines.clear(); fit.clear()
            for ((pi, pg) in v.pages.withIndex()) for (k in pg.keys) ids[k] = "$pi:${k.pos}"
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
    /** Versión instalada, en pequeño junto al punto de estado. */
    var version = ""
        set(v) { field = v; invalidate() }

    /** Miniaturas en vivo de las escenas de OBS (por nombre de escena) y nivel de audio (0..1) por fuente. */
    var thumbs: Map<String, android.graphics.Bitmap> = emptyMap()
    var levels: Map<String, Float> = emptyMap()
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

    var onDown: ((Int, Key) -> Unit)? = null
    var onUp: ((Int, Key) -> Unit)? = null
    /** Página cambiada con el gesto de dos dedos. */
    var onSwipePage: ((Int) -> Unit)? = null
    /** Botón ⚙︎ de abajo a la izquierda: abrir el editor. */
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
    private val gap = 8 * dp
    private val bottom = 26 * dp
    private val radius = 14 * dp
    private val pressed = HashMap<Int, Pair<Int, Key>>() // id de dedo -> (página, tecla)
    private val r = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    // Sombra suave en textos e iconos: se leen bien sobre cualquier color de tecla.
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true; setShadowLayer(2.5f * resources.displayMetrics.density, 0f, resources.displayMetrics.density, 0x66000000) }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; setShadowLayer(3f * resources.displayMetrics.density, 0f, resources.displayMetrics.density, 0x55000000) }
    private val emptyFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF12151B.toInt() }
    private val bg = 0xFF0B0D11.toInt()
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Color.WHITE }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5 * dp }
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dst = RectF()
    private val panel = RectF()
    private val from = RectF()
    private val cur = RectF()
    private val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true; color = Color.WHITE }

    // Zona donde se dibuja la cuadrícula actual (toda la pantalla, o el panel de la carpeta)
    private val area = RectF()

    // Cachés de dibujo: se calculan una vez (al cambiar la configuración) y no en cada fotograma.
    private val ids = HashMap<Key, String>()               // tecla -> "página:posición"
    private val used = HashMap<Int, BooleanArray>()        // página -> huecos ocupados
    private val lines = HashMap<String, List<String>>()    // texto -> líneas
    private val fit = HashMap<String, Float>()             // texto+ancho -> tamaño de letra que cabe

    private fun idOf(p: Int, k: Key) = ids[k] ?: "$p:${k.pos}"
    private fun linesOf(label: String): List<String> {
        lines[label]?.let { return it }
        if (lines.size > 400) lines.clear()
        return label.split("\n").take(2).filter { it.isNotEmpty() }.also { lines[label] = it }
    }
    /** Tamaño de letra para que [s] quepa en [maxW] (partiendo de [start]); se recuerda. */
    private fun fitSize(paint: Paint, s: String, maxW: Float, start: Float, min: Float): Float {
        val key = "$s|${maxW.toInt()}|${start.toInt()}"
        fit[key]?.let { return it }
        if (fit.size > 800) fit.clear()
        var size = start
        paint.textSize = size
        while (paint.measureText(s) > maxW && size > min) { size -= dp; paint.textSize = size }
        fit[key] = size
        return size
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); fit.clear() }

    // Si la pantalla desaparece con una tecla pulsada, se suelta.
    override fun onDetachedFromWindow() { releaseAll(); super.onDetachedFromWindow() }

    init { isHapticFeedbackEnabled = true }

    private fun mainPages() = deck.pages.indices.filter { !deck.pages[it].isFolder }

    fun showPage(p: Int) {
        val n = p.coerceIn(0, deck.pages.size - 1)
        if (deck.pages[n].isFolder) { openFolder(n, null); return }
        if (folder != null) closeFolder(animated = false)
        if (n == page) return
        history.add(page)
        if (history.size > 20) history.removeAt(0)
        val dir = if (n > page) 1 else -1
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

    // ---------------------------------------------------------------- geometría

    /** Barra de estado de OBS arriba (directo, grabación, fps, perdidos, bitrate, CPU y hora). */
    /** Separación extra de los textos de las esquinas (barra y pie) por las esquinas redondeadas. */
    var cornerInset = 0f
        set(v) { field = v; invalidate() }
    var showBar = true
        set(v) { field = v; invalidate() }
    private val barH get() = if (showBar) 26 * dp else 0f

    private fun useScreenArea() = area.set(0f, barH, width.toFloat(), height - bottom)

    private fun panelRect(out: RectF) {
        // Panel de la carpeta: deja ver un poco la página de fondo alrededor.
        // Margen amplio alrededor para que sea fácil tocar fuera y cerrarla.
        val mx = width * 0.13f
        val top = height * 0.17f
        out.set(mx, top, width - mx, height - bottom - height * 0.09f)
    }

    private fun rectOf(pos: Int, w: Int, h: Int, out: RectF) {
        val cw = (area.width() - gap * (deck.cols + 1)) / deck.cols
        val ch = (area.height() - gap * (deck.rows + 1)) / deck.rows
        val c = pos % deck.cols; val rr = pos / deck.cols
        out.left = area.left + gap + c * (cw + gap)
        out.top = area.top + gap + rr * (ch + gap)
        out.right = out.left + w * cw + (w - 1) * gap
        out.bottom = out.top + h * ch + (h - 1) * gap
    }

    // ---------------------------------------------------------------- dibujo

    /** Si algo se está animando (pulsar, confirmar, niveles), se vuelve a dibujar en el siguiente fotograma. */
    private var animating = false
    /** Solo los niveles de audio: basta con 30 fotogramas por segundo (la mitad de trabajo). */
    private var animSlow = false

    override fun onDraw(canvas: Canvas) {
        animating = false; animSlow = false
        drawAll(canvas)
        if (sleeping) drawSleep(canvas)
        if (sleeping) return
        if (animating) postInvalidateOnAnimation() else if (animSlow) postInvalidateDelayed(33)
    }

    private val clockFmt = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
    private fun clock() = clockFmt.apply { timeZone = java.util.TimeZone.getDefault() }.format(java.util.Date()) // la zona, por si se cambia en Ajustes

    /** Salvapantallas: casi negro, con la hora en grande. */
    private fun drawSleep(canvas: Canvas) {
        canvas.drawColor(Color.argb(242, 0, 0, 0))
        title.alpha = 110
        title.textSize = height * 0.28f
        canvas.drawText(clock(), width / 2f, height / 2f + title.textSize * 0.35f, title)
        title.alpha = 70
        title.textSize = 14 * dp
        canvas.drawText("Toca para despertar", width / 2f, height * 0.85f, title)
        title.alpha = 255
    }

    private val barText = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true }
    private val pill = RectF()

    /** Un dato de la barra: texto, color y si va en una píldora de color. */
    private data class BarItem(val text: String, val color: Int, val chip: Boolean)
    private var barItems: List<BarItem> = emptyList()
    private var barClock = ""
    private val es = java.util.Locale("es", "ES")

    /** Prepara lo que dice la barra; solo pide redibujar si ha cambiado algo (antes, 4 veces por segundo siempre). */
    fun updateBar() {
        val b = Obs.bar
        val now = SystemClock.elapsedRealtime()
        val gray = 0xFFA1A7B3.toInt()
        val l = ArrayList<BarItem>(6)
        fun item(t: String, color: Int = gray) { l.add(BarItem(t, color, false)) }
        if (b == null) item("OBS sin conectar", 0xFF5C6370.toInt())
        else {
            // Píldora de color (EN DIRECTO / REC) y, después, datos en gris.
            b.live?.let { l.add(BarItem("● EN DIRECTO  " + it.label(now), 0xFFE5322D.toInt(), true)) }
            b.rec?.let { l.add(BarItem((if (it.paused) "⏸ REC  " else "● REC  ") + it.label(now), if (it.paused) 0xFF8E8E93.toInt() else 0xFFB3261E.toInt(), true)) }
            if (b.live == null && b.rec == null) item("OBS ✓", 0xFF32D74B.toInt())
            item("${Math.round(b.fps)} fps", if (b.fps > 0 && b.fps < 25) 0xFFFFD60A.toInt() else gray)
            if (b.live != null) item(String.format(es, "%,d kbps", b.kbps), if (b.congestion > 0.5) 0xFFFF9F0A.toInt() else gray)
            item("Perdidos ${b.dropped} (${String.format(es, "%.1f", b.droppedPct)} %)",
                when { b.dropped == 0L -> gray; b.droppedPct < 1 -> 0xFFFFD60A.toInt(); else -> 0xFFFF453A.toInt() })
            item("CPU ${Math.round(b.cpu)} %", if (b.cpu > 80) 0xFFFF9F0A.toInt() else gray)
        }
        val clock = clock()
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
        val y = h / 2 + 4.5f * dp
        barText.textSize = 12.5f * dp
        var x = gap + 2 * dp + cornerInset
        for (it in barItems) {
            val tw = barText.measureText(it.text)
            if (it.chip) {
                val w = tw + 16 * dp
                pill.set(x, 4 * dp, x + w, h - 4 * dp)
                fill.color = it.color
                canvas.drawRoundRect(pill, pill.height() / 2, pill.height() / 2, fill)
                barText.color = Color.WHITE
                canvas.drawText(it.text, x + 8 * dp, y, barText)
                x += w + 10 * dp
            } else {
                barText.color = it.color
                canvas.drawText(it.text, x, y, barText)
                x += tw + 14 * dp
            }
        }
        // Hora a la derecha.
        barText.color = 0xFFD1D5DB.toInt()
        canvas.drawText(barClock, width - gap - 2 * dp - cornerInset - barText.measureText(barClock), y, barText)
    }

    private fun drawAll(canvas: Canvas) {
        canvas.drawColor(bg)
        drawBar(canvas)
        canvas.save()
        canvas.translate(slide, 0f)
        useScreenArea()
        drawPage(canvas, page, folderFrom.takeIf { folder != null })
        canvas.restore()
        drawFooter(canvas)

        val f = folder ?: return
        val t = folderT
        // Fondo oscurecido.
        fill.color = Color.argb((t * 170).toInt(), 0, 0, 0)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)
        // El panel crece desde la tecla de la carpeta hasta su tamaño final.
        panelRect(panel)
        val src = folderFrom
        if (src != null) { useScreenArea(); rectOf(src.pos, src.w, src.h, from) } else from.set(panel.centerX() - 1, panel.centerY() - 1, panel.centerX() + 1, panel.centerY() + 1)
        cur.set(lerp(from.left, panel.left, t), lerp(from.top, panel.top, t), lerp(from.right, panel.right, t), lerp(from.bottom, panel.bottom, t))
        fill.color = Color.argb((t * 235).toInt().coerceIn(0, 235), 0x22, 0x26, 0x30)
        val rad = lerp(radius, radius * 2.2f, t)
        canvas.drawRoundRect(cur, rad, rad, fill)
        // Nombre de la carpeta encima del panel.
        title.alpha = (t * 255).toInt()
        title.textSize = 18 * dp
        canvas.drawText(deck.pages[f].name, width / 2f, panel.top - 14 * dp, title)
        // Contenido: la cuadrícula de la carpeta, escalada al tamaño actual del panel.
        val save = canvas.saveLayerAlpha(cur, (t * 255).toInt().coerceIn(0, 255))
        canvas.translate(cur.left, cur.top)
        canvas.scale(cur.width() / panel.width(), cur.height() / panel.height())
        canvas.translate(-panel.left, -panel.top)
        area.set(panel)
        drawPage(canvas, f, null)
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
        // Huecos vacíos: como una tecla apagada (discretos, sin borde llamativo).
        for (pos in occ.indices) if (!occ[pos]) {
            rectOf(pos, 1, 1, r); canvas.drawRoundRect(r, radius, radius, emptyFill)
        }
        val now = SystemClock.uptimeMillis()
        for (k in keys) {
            rectOf(k.pos, k.w, k.h, r)
            if (k === hidden && folderT > 0.02f) continue // la carpeta «sale» de su tecla
            val id = idOf(p, k)
            // Pulsar: la tecla se hunde un poco y se ilumina; al soltar vuelve con un pequeño rebote.
            val t = pressT(id, now)
            if (t > 0f) {
                val sh = minOf(r.width(), r.height()) * 0.045f * t
                r.inset(sh, sh)
                animating = true
            }
            fill.color = if (t > 0f) blend(k.color, lighten(k.color), t) else k.color
            val st = states[id]
            val a = k.action
            val req = if (a?.optString("type") == "obs") a.optString("request") else ""
            val thumb = if (req == "SetCurrentProgramScene") thumbs[a?.optJSONObject("data")?.optString("sceneName").orEmpty()] else null
            // Relieve: sombra debajo, la tecla y un brillo suave arriba (como un botón físico).
            if (t < 0.5f) {
                dst.set(r.left, r.top + 2.5f * dp, r.right, r.bottom + 2.5f * dp)
                canvas.drawRoundRect(dst, radius, radius, shadow)
            }
            canvas.drawRoundRect(r, radius, radius, fill)
            if (thumb == null) {
                gloss.reset(); gloss.setScale(1f, r.height()); gloss.postTranslate(0f, r.top)
                shine.shader?.setLocalMatrix(gloss)
                canvas.drawRoundRect(r, radius, radius, shine)
            }
            if (thumb != null) drawThumb(canvas, thumb)
            if (st != null && st.on) {
                // Tecla «activa» (grabando, en directo, escena en emisión…): aro bien visible
                // (rojo en las escenas con miniatura, como el «programa» de OBS).
                val rc = if (thumb != null) 0xFFFF3B30.toInt() else Color.WHITE
                // Halo suave por fuera y aro nítido por dentro.
                glow.color = rc and 0x00FFFFFF or 0x55000000
                r.inset(-2.5f * dp, -2.5f * dp)
                canvas.drawRoundRect(r, radius + 2.5f * dp, radius + 2.5f * dp, glow)
                r.inset(2.5f * dp, 2.5f * dp)
                ring.color = rc
                ring.strokeWidth = 3.5f * dp
                r.inset(ring.strokeWidth / 2, ring.strokeWidth / 2)
                canvas.drawRoundRect(r, radius, radius, ring)
                r.inset(-ring.strokeWidth / 2, -ring.strokeWidth / 2)
            }
            if (k.folderPage != null && k.icon.isEmpty() && k.image == null) drawFolderIcon(canvas, k)
            else if (thumb != null) drawThumbLabel(canvas, k, st)
            else drawContent(canvas, k, st)
            if (req == "ToggleInputMute") drawLevel(canvas, a?.optJSONObject("data")?.optString("inputName").orEmpty(), st?.on == true)
            drawConfirm(canvas, id, now)
            if (hintKey == id && now - hintAt < 1300) {
                animating = true
                fill.color = Color.argb(200, 0, 0, 0)
                canvas.drawRoundRect(r, radius, radius, fill)
                text.color = Color.WHITE
                text.textSize = (minOf(r.height(), r.width()) * 0.13f).coerceIn(9 * dp, 16 * dp)
                canvas.drawText("Mantén", r.centerX(), r.centerY() - text.textSize * 0.15f, text)
                canvas.drawText("pulsado", r.centerX(), r.centerY() + text.textSize * 1.05f, text)
            }
        }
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

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(sh: Int) = (((a shr sh) and 0xFF) + ((((b shr sh) and 0xFF) - ((a shr sh) and 0xFF)) * t)).toInt()
        return Color.argb((a ushr 24) and 0xFF, ch(16), ch(8), ch(0))
    }

    private val mini = RectF()
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 }
    // Brillo: degradado de 0 a 1 en vertical, que se estira a cada tecla con una matriz (sin crear objetos).
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = android.graphics.LinearGradient(0f, 0f, 0f, 1f, intArrayOf(0x2EFFFFFF, 0x08FFFFFF, 0x00000000, 0x22000000),
            floatArrayOf(0f, 0.45f, 0.6f, 1f), android.graphics.Shader.TileMode.CLAMP)
    }
    private val gloss = android.graphics.Matrix()
    private val clip = android.graphics.Path()
    private var shadeKey = 0f
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Miniatura de la escena, recortada a la forma de la tecla, con sombra abajo para el nombre. */
    private fun drawThumb(canvas: Canvas, b: android.graphics.Bitmap) {
        canvas.save()
        clip.reset(); clip.addRoundRect(r, radius, radius, android.graphics.Path.Direction.CW)
        canvas.clipPath(clip)
        val sc = maxOf(r.width() / b.width, r.height() / b.height)
        val w = b.width * sc; val h = b.height * sc
        dst.set(r.centerX() - w / 2, r.centerY() - h / 2, r.centerX() + w / 2, r.centerY() + h / 2)
        canvas.drawBitmap(b, null, dst, bmpPaint)
        // El degradado solo se crea de nuevo si cambia la posición o el tamaño de la tecla.
        val sk = r.top * 31 + r.bottom
        if (shade.shader == null || sk != shadeKey) {
            shadeKey = sk
            shade.shader = android.graphics.LinearGradient(0f, r.top + r.height() * 0.45f, 0f, r.bottom,
                0x00000000, 0xC8000000.toInt(), android.graphics.Shader.TileMode.CLAMP)
        }
        canvas.drawRect(r, shade)
        canvas.restore()
    }

    private fun drawThumbLabel(canvas: Canvas, k: Key, st: KeyState?) {
        val label = (st?.label ?: k.label).replace("\n", " ")
        if (label.isEmpty()) return
        text.color = Color.WHITE
        text.textSize = fitSize(text, label, r.width() - 12 * dp, (minOf(r.height(), r.width()) * 0.14f).coerceIn(10 * dp, 20 * dp), 8 * dp)
        canvas.drawText(label, r.centerX(), r.bottom - 9 * dp, text)
    }

    /** Barrita de nivel del micro en la parte de abajo de la tecla (verde → amarillo → rojo). */
    private fun drawLevel(canvas: Canvas, input: String, muted: Boolean) {
        val lv = levels[input] ?: return
        animSlow = true
        val h = 5 * dp
        val m = 9 * dp
        dst.set(r.left + m, r.bottom - m - h, r.right - m, r.bottom - m)
        fill.color = Color.argb(90, 0, 0, 0)
        canvas.drawRoundRect(dst, h / 2, h / 2, fill)
        if (muted) return
        dst.right = dst.left + (dst.width() * lv).coerceAtLeast(h)
        fill.color = when { lv > 0.92f -> 0xFFFF453A.toInt(); lv > 0.75f -> 0xFFFFD60A.toInt(); else -> 0xFF32D74B.toInt() }
        canvas.drawRoundRect(dst, h / 2, h / 2, fill)
    }

    private val pm = android.graphics.PathMeasure()
    private val seg = android.graphics.Path()

    /** Anillo que se va llenando mientras se mantiene una tecla que pide confirmación. */
    private fun drawConfirm(canvas: Canvas, id: String, now: Long) {
        val c = confirmAt.values.firstOrNull { it.first == id }
        val hcur = if (c == null) holdRing.values.firstOrNull { it.first == id } else null
        if (c == null && hcur == null) return
        animating = true
        val t = if (c != null) ((now - c.second).toFloat() / HOLD).coerceIn(0f, 1f)
                else ((now - hcur!!.second - 120).toFloat() / (LONG - 120)).coerceIn(0f, 1f)
        if (t <= 0f) return
        clip.reset(); clip.addRoundRect(r, radius, radius, android.graphics.Path.Direction.CW)
        pm.setPath(clip, true)
        seg.reset(); pm.getSegment(0f, pm.length * t, seg, true)
        ring.color = Color.WHITE
        ring.strokeWidth = 5 * dp
        canvas.drawPath(seg, ring)
    }

    /** Icono de carpeta estilo iOS: miniaturas de las teclas que contiene. */
    private fun drawFolderIcon(canvas: Canvas, k: Key) {
        val fp = k.folderPage ?: return
        val inner = deck.pages.getOrNull(fp)?.keys ?: emptyList()
        val label = k.label
        text.color = k.textColor
        text.textSize = (minOf(r.height(), r.width()) * 0.15f).coerceIn(10 * dp, 22 * dp)
        val maxW = r.width() - 12 * dp
        while (text.measureText(label) > maxW && text.textSize > 8 * dp) text.textSize -= dp
        val labelH = if (label.isEmpty()) 0f else text.textSize * 1.3f
        val side = minOf(r.width() * 0.62f, (r.height() - labelH) * 0.78f)
        val cx = r.centerX()
        val cy = r.top + (r.height() - labelH) / 2
        dst.set(cx - side / 2, cy - side / 2, cx + side / 2, cy + side / 2)
        fill.color = Color.argb(70, 255, 255, 255)
        canvas.drawRoundRect(dst, side * 0.22f, side * 0.22f, fill)
        val cell = (side - side * 0.16f) / 3
        val g = side * 0.04f
        val sorted = inner.sortedBy { it.pos }.take(9)
        for ((i, ik) in sorted.withIndex()) {
            val x = dst.left + side * 0.06f + (i % 3) * (cell + g)
            val y = dst.top + side * 0.06f + (i / 3) * (cell + g)
            val m = mini.apply { set(x, y, x + cell, y + cell) }
            fill.color = ik.color
            canvas.drawRoundRect(m, cell * 0.25f, cell * 0.25f, fill)
            if (ik.icon.isNotEmpty()) {
                icon.textSize = cell * 0.62f
                canvas.drawText(ik.icon, m.centerX(), m.centerY() + icon.textSize * 0.35f, icon)
            }
        }
        if (label.isNotEmpty()) canvas.drawText(label, cx, r.bottom - 8 * dp, text)
    }

    private fun drawContent(canvas: Canvas, k: Key, st: KeyState?) {
        val iconText = st?.icon ?: k.icon
        val label = st?.label ?: k.label
        val img = if (st?.icon == null) k.image else null
        val hasIcon = iconText.isNotEmpty() || img != null
        val ls = linesOf(label)
        val cx = r.centerX()
        val maxW = r.width() - 12 * dp
        text.color = k.textColor
        val base = (minOf(r.height(), r.width()) * 0.15f).coerceIn(10 * dp, 22 * dp)
        var size = base
        for (l in ls) size = minOf(size, fitSize(text, l, maxW, base, 8 * dp))
        text.textSize = size
        val lineH = text.textSize * 1.15f
        val labelH = ls.size * lineH
        if (hasIcon) {
            val ar = (minOf(r.height() - labelH, r.width()) * 0.5f).coerceAtLeast(12 * dp)
            val iconCy = r.top + (r.height() - labelH) / 2
            if (img != null) {
                val side = ar * 1.5f
                val sc = minOf(side / img.width, side / img.height)
                val w = img.width * sc; val h = img.height * sc
                dst.set(cx - w / 2, iconCy - h / 2, cx + w / 2, iconCy + h / 2)
                canvas.drawBitmap(img, null, dst, bmpPaint)
            } else {
                icon.color = k.textColor
                // Textos como un contador o un reloj se encogen hasta caber.
                icon.textSize = fitSize(icon, iconText, maxW, ar, 10 * dp)
                canvas.drawText(iconText, cx, iconCy + icon.textSize * 0.35f, icon)
            }
            var y = r.bottom - 8 * dp - (ls.size - 1) * lineH
            for (l in ls) { canvas.drawText(l, cx, y, text); y += lineH }
        } else {
            var y = r.centerY() - labelH / 2 + text.textSize * 0.9f
            for (l in ls) { canvas.drawText(l, cx, y, text); y += lineH }
        }
    }

    private val tabText = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    /** Pestañas dibujadas (zona y página), para saber cuál se toca. */
    private val tabs = ArrayList<Pair<RectF, Int>>()

    private fun ellipsize(s: String, maxW: Float): String {
        if (tabText.measureText(s) <= maxW) return s
        var t = s
        while (t.length > 1 && tabText.measureText("$t…") > maxW) t = t.dropLast(1)
        return "$t…"
    }

    private fun drawFooter(canvas: Canvas) {
        val y = height - bottom / 2 - 2 * dp
        val main = mainPages()
        tabs.clear()
        if (main.size > 1) {
            // Pestañas con el nombre de cada página (se tocan para cambiar); si no caben, puntitos.
            tabText.textSize = 11.5f * dp
            val padX = 10 * dp; val gapX = 6 * dp; val maxW = 120 * dp
            val names = main.map { i -> ellipsize(deck.pages[i].name.ifBlank { "Página ${i + 1}" }, maxW - 2 * padX) }
            val widths = names.map { tabText.measureText(it) + 2 * padX }
            val total = widths.sum() + gapX * (main.size - 1)
            val avail = width - 2 * (90 * dp + cornerInset)
            if (total <= avail) {
                var x = width / 2f - total / 2
                val h = 18 * dp
                for ((n, i) in main.withIndex()) {
                    val rr = RectF(x, y - h / 2, x + widths[n], y + h / 2)
                    val sel = i == page
                    fill.color = if (sel) 0xFFE9EAEE.toInt() else 0xFF1C2028.toInt()
                    canvas.drawRoundRect(rr, h / 2, h / 2, fill)
                    tabText.color = if (sel) 0xFF0B0D11.toInt() else 0xFF9AA1AD.toInt()
                    canvas.drawText(names[n], rr.centerX(), y + tabText.textSize * 0.35f, tabText)
                    tabs.add(rr to i)
                    x += widths[n] + gapX
                }
            } else {
                val step = 12 * dp
                var x = width / 2f - (main.size - 1) * step / 2
                for (i in main) {
                    fill.color = if (i == page) Color.WHITE else 0xFF3A404C.toInt()
                    canvas.drawCircle(x, y, 3 * dp, fill); x += step
                }
            }
        }
        // Botón para editar (abajo a la izquierda).
        title.alpha = 150
        title.textSize = 13 * dp
        title.textAlign = Paint.Align.LEFT
        canvas.drawText("⚙︎  Editar", gap + 4 * dp + cornerInset, y + 4.5f * dp, title)
        title.textAlign = Paint.Align.CENTER
        // Punto de estado: verde = teclado USB activo u ordenador conectado, gris = nada.
        fill.color = if (connected) 0xFF2ECC71.toInt() else 0xFF555B66.toInt()
        canvas.drawCircle(width - gap - 4 * dp - cornerInset, y, 4 * dp, fill)
        if (version.isNotEmpty()) {
            title.alpha = 90
            title.textSize = 11 * dp
            title.textAlign = Paint.Align.RIGHT
            canvas.drawText(version, width - gap - 14 * dp - cornerInset, y + 4 * dp, title)
            title.textAlign = Paint.Align.CENTER
            title.alpha = 255
        }
    }

    private fun lighten(c: Int): Int {
        fun ch(v: Int) = (v + (255 - v) * 0.35f).toInt()
        return Color.argb(255, ch(Color.red(c)), ch(Color.green(c)), ch(Color.blue(c)))
    }

    // ---------------------------------------------------------------- toques

    /** Devuelve la tecla bajo el dedo, o null. Con una carpeta abierta, tocar fuera del panel la cierra. */
    private fun hit(x: Float, y: Float): Pair<Int, Key>? {
        val f = open
        if (f != null) {
            panelRect(panel)
            if (!panel.contains(x, y)) { closeFolder(); return null }
            area.set(panel)
        } else useScreenArea()
        val p = f ?: page
        for (k in deck.pages[p].keys) {
            rectOf(k.pos, k.w, k.h, r)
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
        confirmAt.clear()
        for (l in logic.values) l.holdRun?.let { removeCallbacks(it) }
        val now = SystemClock.uptimeMillis()
        for ((pp, kk) in pressed.values) { val kid = "$pp:${kk.pos}"; downAt.remove(kid); upAt[kid] = now }
        for (r in waiting.values) removeCallbacks(r)
        val cancelled = waiting.keys + logic.keys
        waiting.clear(); logic.clear(); holdRing.clear()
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
                // Pestaña de página (abajo): cambia de página.
                if (open == null && e.y > height - bottom - 4 * dp) {
                    tabs.firstOrNull { it.first.contains(e.x, e.y) || (e.x >= it.first.left - 3 * dp && e.x <= it.first.right + 3 * dp) }?.let { (_, i) ->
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
                if (Build.VERSION.SDK_INT >= 30) requestUnbufferedDispatch(e) // cada toque llega al momento
                press(e, 0)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Con un segundo dedo ya no es un toque en «Editar».
                if (editTouch) { editTouch = false; removeCallbacks(editLong) }
                if (e.pointerCount == 2 && tapWait() > 0) {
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
                val l = logic.remove(id)
                if (l != null) {
                    holdRing.remove(id)
                    l.holdRun?.let { removeCallbacks(it) }
                    if (!l.held) {
                        val kid = idOf(l.p, l.k)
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
        val (p, k) = hit(e.getX(i), e.getY(i)) ?: return
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        val fp = k.folderPage
        if (fp != null) { openFolder(fp, k); return }
        val id = e.getPointerId(i)
        pressed[id] = p to k
        val kid = "$p:${k.pos}"
        downAt[kid] = SystemClock.uptimeMillis(); upAt.remove(kid)
        invalidate()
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
