package org.sdm.panel

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Los carteles del panel: lo que hay que decidir o esperar (apagar, actualizar, elegir el wifi, cómo va una encuesta…). Una tarjeta en el
 * centro con la letra del panel, y botones grandes para acertar sin mirar. Tocar fuera lo cierra, si no está esperando a algo.
 */
class Cartel(private val a: Activity, private val title: String, private val text: String = "") {
    private class Row(val name: String, val side: String, val level: Float, val go: (() -> Unit)?)
    private class Press(val name: String, val color: Int, val go: () -> Unit)
    private val rows = ArrayList<Row>()
    private val presses = ArrayList<Press>()
    private var waits = false
    private val dp = a.resources.displayMetrics.density
    private fun px(v: Float) = (v * dp).toInt()
    private val dlg = Dialog(a, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
    private val words = label(text, 16f, GRAY, 550)
    private val track = Track(a)
    private var last: TextView? = null
    val showing get() = dlg.isShowing

    /** Una fila de la lista. [side]: lo que dice a la derecha; [level]: hasta dónde se llena (0..1). Sin [go], solo informa. */
    fun row(name: String, side: String = "", level: Float = -1f, go: (() -> Unit)? = null) = apply { rows.add(Row(name, side, level, go)) }
    /** El botón de no hacer nada. Los botones van de izquierda a derecha, en el orden en que se ponen. */
    fun no(name: String, go: () -> Unit = {}) = apply { presses.add(Press(name, 0xFF364056.toInt(), go)) }
    /** El de hacerlo; en rojo, si no tiene vuelta atrás. */
    fun yes(name: String, red: Boolean = false, go: () -> Unit) = apply { presses.add(Press(name, if (red) 0xFFD93A32.toInt() else BLUE, go)) }
    /** Está esperando a algo: lleva una barra y no se cierra tocando fuera. */
    fun waiting() = apply { waits = true }

    /** Lo que dice mientras espera, y cuánto lleva (0..100; -1, no se sabe; null, ya no espera). */
    fun say(s: String, percent: Int?) {
        words.text = s; words.visibility = View.VISIBLE
        track.visibility = if (percent == null) View.GONE else View.VISIBLE
        track.at = percent ?: 0
    }
    /** Cambia el nombre del último botón. */
    fun rename(s: String) { last?.text = s }
    fun close() { try { dlg.dismiss() } catch (_: Exception) {} }

    fun show(): Cartel {
        val card = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; background = shape(0xFF1C2230.toInt(), 24f, 0x24FFFFFF); isClickable = true; elevation = 12 * dp; setPadding(px(26f), px(22f), px(26f), px(22f)) }
        card.addView(label(title, 21f, TEXT, 650))
        words.setLineSpacing(3 * dp, 1f); words.setPadding(0, px(8f), 0, 0); words.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        card.addView(words)
        if (waits) card.addView(track, LinearLayout.LayoutParams(-1, px(8f)).apply { topMargin = px(18f) })
        if (rows.isNotEmpty()) card.addView(list(), LinearLayout.LayoutParams(-1, -2, 1f).apply { topMargin = px(16f) })
        if (presses.isNotEmpty()) card.addView(LinearLayout(a).apply {
            for ((i, p) in presses.withIndex()) addView(button(p.name, p.color).also { last = it; it.setOnClickListener { close(); p.go() } }, LinearLayout.LayoutParams(0, px(50f), 1f).apply { if (i > 0) leftMargin = px(12f) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(22f) })
        val room = FrameLayout(a).apply { setBackgroundColor(0xB8000000.toInt()); setPadding(px(16f), px(10f), px(16f), px(10f)); if (!waits) setOnClickListener { close() } }
        room.addView(card, FrameLayout.LayoutParams(minOf(px(if (rows.size > 3 || presses.size > 2) 600f else 480f), a.resources.displayMetrics.widthPixels - px(48f)), -2, Gravity.CENTER))
        dlg.setContentView(room); dlg.setCancelable(!waits)
        dlg.window?.let { w ->
            // Que lo de detrás se oscurezca hasta el borde de la pantalla, también alrededor de la cámara.
            if (Build.VERSION.SDK_INT >= 28) w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
            w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        dlg.show()
        dlg.window?.let { hideBars(it) }
        card.scaleX = 0.96f; card.scaleY = 0.96f; card.alpha = 0f; card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).start()
        return this
    }

    /** Hasta tres, una debajo de otra; si son más, en dos columnas: así caben en la pantalla tumbada sin tener que deslizar. */
    private fun list(): View {
        val wide = rows.size <= 3
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        for ((n, l) in rows.chunked(if (wide) 1 else 2).withIndex()) box.addView(LinearLayout(a).apply {
            for ((i, r) in l.withIndex()) addView(line(r), LinearLayout.LayoutParams(0, px(52f), 1f).apply { if (i > 0) leftMargin = px(10f) })
            if (!wide && l.size == 1) addView(View(a), LinearLayout.LayoutParams(0, 1, 1f).apply { leftMargin = px(10f) })
        }, LinearLayout.LayoutParams(-1, -2).apply { if (n > 0) topMargin = px(10f) })
        return ScrollView(a).apply { isVerticalScrollBarEnabled = false; addView(box) }
    }

    private fun line(r: Row) = LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL; setPadding(px(18f), 0, px(18f), 0)
        val base = shape(0xFF2B3345.toInt(), 14f)
        val back = if (r.level < 0) base else LayerDrawable(arrayOf(base, Fill(r.level.coerceIn(0f, 1f), 14 * dp)))
        background = if (r.go == null) back else RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), back, null)
        addView(label(r.name, 17f, TEXT, 600).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(0, -2, 1f))
        if (r.side.isNotEmpty()) addView(label(r.side, 17f, TEXT, 650).apply { setPadding(px(12f), 0, 0, 0) })
        r.go?.let { go -> setOnClickListener { close(); go() } }
    }

    private fun button(s: String, color: Int) = label(s, 17f, Color.WHITE, 650).apply {
        gravity = Gravity.CENTER; maxLines = 1; isClickable = true; isFocusable = true
        background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), shape(color, 16f), null)
    }

    private fun label(s: CharSequence, size: Float, color: Int, weight: Int) = TextView(a).apply { text = s; textSize = size; setTextColor(color); typeface = letra(a, weight); includeFontPadding = false }
    private fun shape(color: Int, r: Float, line: Int = 0) = GradientDrawable().apply { cornerRadius = r * dp; setColor(color); if (line != 0) setStroke(maxOf(1, px(1f)), line) }

    /** El color que llena una fila hasta su tanto por ciento. */
    private class Fill(val level: Float, val r: Float) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2F6FEB.toInt() }
        override fun draw(c: Canvas) {
            if (level <= 0f) return
            c.save(); c.clipRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.left + bounds.width() * level, bounds.bottom.toFloat())
            c.drawRoundRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(), r, r, p); c.restore()
        }
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: android.graphics.ColorFilter?) {}
        @Deprecated("Android < 10") override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** La barra de lo que lleva. Si no se sabe cuánto falta, un trozo que va y viene. */
    private class Track(c: Activity) : View(c) {
        var at = -1
            set(v) { field = v; invalidate() }
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            val w = width.toFloat(); val h = height.toFloat()
            p.color = 0xFF2F384B.toInt(); c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, p)
            p.color = 0xFF4C88F7.toInt()
            if (at >= 0) c.drawRoundRect(0f, 0f, maxOf(h, w * at / 100f), h, h / 2, h / 2, p)
            else {
                val t = SystemClock.uptimeMillis() % 1800 / 1800f; val x = (0.5f - 0.5f * Math.cos(t * 2 * Math.PI).toFloat()) * w * 0.7f
                c.drawRoundRect(x, 0f, x + w * 0.3f, h, h / 2, h / 2, p); if (android.animation.ValueAnimator.areAnimatorsEnabled()) postInvalidateOnAnimation()
            }
        }
    }

    private companion object { const val TEXT = 0xFFEEF1F8.toInt(); const val GRAY = 0xFFA9B2C5.toInt(); const val BLUE = 0xFF2F6FEB.toInt() }
}
