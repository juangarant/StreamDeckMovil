package org.sdm.panel

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View

/** Dibuja la cuadrícula directamente en el Canvas (sin layouts ni listas) y reacciona al tocar, no al soltar. */
class DeckView(ctx: Context) : View(ctx) {

    var deck: Deck = Deck.parse("{}")
        set(v) { field = v; page = page.coerceIn(0, v.pages.size - 1); pressed.clear(); invalidate() }
    var page = 0
        private set
    var connected = false
        set(v) { field = v; invalidate() }

    var onDown: ((Int, Key) -> Unit)? = null
    var onUp: ((Int, Key) -> Unit)? = null

    private val dp = resources.displayMetrics.density
    private val gap = 8 * dp
    private val bottom = 14 * dp
    private val radius = 14 * dp
    private val pressed = HashMap<Int, Key>() // id de dedo -> tecla
    private val r = RectF()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val emptyStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * dp; color = 0xFF1E222A.toInt()
    }
    private val bg = 0xFF0B0D11.toInt()

    init { isHapticFeedbackEnabled = true }

    fun showPage(p: Int) {
        val n = p.coerceIn(0, deck.pages.size - 1)
        if (n != page) { page = n; pressed.clear(); invalidate() }
    }

    private fun cellW() = (width - gap * (deck.cols + 1)) / deck.cols
    private fun cellH() = (height - bottom - gap * (deck.rows + 1)) / deck.rows

    private fun rectOf(pos: Int, w: Int, h: Int, out: RectF) {
        val cw = cellW(); val ch = cellH()
        val c = pos % deck.cols; val rr = pos / deck.cols
        out.left = gap + c * (cw + gap)
        out.top = gap + rr * (ch + gap)
        out.right = out.left + w * cw + (w - 1) * gap
        out.bottom = out.top + h * ch + (h - 1) * gap
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(bg)
        val keys = deck.pages[page].keys
        val used = HashSet<Int>()
        for (k in keys) for (dy in 0 until k.h) for (dx in 0 until k.w) used.add(k.pos + dy * deck.cols + dx)
        for (pos in 0 until deck.cols * deck.rows) if (pos !in used) {
            rectOf(pos, 1, 1, r); canvas.drawRoundRect(r, radius, radius, emptyStroke)
        }
        val down = pressed.values.toSet()
        for (k in keys) {
            rectOf(k.pos, k.w, k.h, r)
            fill.color = if (k in down) lighten(k.color) else k.color
            if (k in down) r.inset(2 * dp, 2 * dp)
            canvas.drawRoundRect(r, radius, radius, fill)
            drawContent(canvas, k)
        }
        drawFooter(canvas)
    }

    private fun drawContent(canvas: Canvas, k: Key) {
        val hasIcon = k.icon.isNotEmpty()
        val lines = k.label.split("\n").take(2).filter { it.isNotEmpty() }
        val cx = r.centerX()
        val maxW = r.width() - 12 * dp
        text.color = k.textColor
        text.textSize = (minOf(r.height(), r.width()) * 0.15f).coerceIn(10 * dp, 22 * dp)
        for (l in lines) while (text.measureText(l) > maxW && text.textSize > 8 * dp) text.textSize -= dp
        val lineH = text.textSize * 1.15f
        val labelH = lines.size * lineH
        if (hasIcon) {
            icon.textSize = (minOf(r.height() - labelH, r.width()) * 0.5f).coerceAtLeast(12 * dp)
            val iy = r.top + (r.height() - labelH) / 2 + icon.textSize * 0.35f
            canvas.drawText(k.icon, cx, iy, icon)
            var y = r.bottom - 8 * dp - (lines.size - 1) * lineH
            for (l in lines) { canvas.drawText(l, cx, y, text); y += lineH }
        } else {
            var y = r.centerY() - labelH / 2 + text.textSize * 0.9f
            for (l in lines) { canvas.drawText(l, cx, y, text); y += lineH }
        }
    }

    private fun drawFooter(canvas: Canvas) {
        val y = height - bottom / 2 - 2 * dp
        val n = deck.pages.size
        if (n > 1) {
            val step = 12 * dp
            var x = width / 2f - (n - 1) * step / 2
            for (i in 0 until n) {
                fill.color = if (i == page) Color.WHITE else 0xFF3A404C.toInt()
                canvas.drawCircle(x, y, 3 * dp, fill); x += step
            }
        }
        // Punto de estado: verde = ordenador conectado, gris = sin conexión.
        fill.color = if (connected) 0xFF2ECC71.toInt() else 0xFF555B66.toInt()
        canvas.drawCircle(width - gap - 4 * dp, y, 4 * dp, fill)
    }

    private fun lighten(c: Int): Int {
        fun ch(v: Int) = (v + (255 - v) * 0.35f).toInt()
        return Color.argb(255, ch(Color.red(c)), ch(Color.green(c)), ch(Color.blue(c)))
    }

    private fun hit(x: Float, y: Float): Key? {
        for (k in deck.pages[page].keys) {
            rectOf(k.pos, k.w, k.h, r)
            if (r.contains(x, y)) return k
        }
        return null
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (e.actionMasked == MotionEvent.ACTION_DOWN && Build.VERSION.SDK_INT >= 30) {
                    requestUnbufferedDispatch(e) // entrega cada toque al momento, sin esperar al siguiente fotograma
                }
                val i = e.actionIndex
                val k = hit(e.getX(i), e.getY(i))
                if (k != null) {
                    val p = page
                    pressed[e.getPointerId(i)] = k
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    invalidate()
                    onDown?.invoke(p, k)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val k = pressed.remove(e.getPointerId(e.actionIndex))
                if (k != null) { invalidate(); onUp?.invoke(page, k) }
            }
            MotionEvent.ACTION_CANCEL -> {
                val ks = pressed.values.toList(); pressed.clear(); invalidate()
                for (k in ks) onUp?.invoke(page, k)
            }
        }
        return true
    }
}
