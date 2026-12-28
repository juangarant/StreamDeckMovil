package org.sdm.panel

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Lo que se abre a pantalla completa sobre el directo: el resumen al terminar, y cómo va la encuesta o la predicción. */
object Balance {
    private const val TEXT = 0xFFEEF1F8.toInt()
    private const val GRAY = 0xFF9BA5BA.toInt()
    private var showing: Dialog? = null

    fun show(a: Activity, r: Resumen) {
        if (showing?.isShowing == true) return
        val dp = a.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        fun label(s: CharSequence, size: Float, color: Int, weight: Int) = TextView(a).apply { text = s; textSize = size; setTextColor(color); typeface = letra(a, weight) }
        val v = r.view(Twitch.ready)
        val dlg = Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF0B0D11.toInt()) }
        val head = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(px(22), px(6), px(14), px(6)); setBackgroundColor(0xFF171C28.toInt()) }
        head.addView(label(if (v?.live == true) "Tu directo, hasta ahora" else "Tu último directo", 17f, TEXT, 650))
        val day = v?.let { java.text.SimpleDateFormat("EEEE d 'de' MMMM, HH:mm", java.util.Locale("es", "ES")).format(java.util.Date(it.start)) }.orEmpty()
        head.addView(label(day, 14f, GRAY, 550).apply { setPadding(px(18), 0, 0, 0) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(Button(a).apply {
            text = "Volver"; isAllCaps = false; textSize = 15f; typeface = letra(a, 650); setTextColor(Color.WHITE)
            stateListAnimator = null; minHeight = 0; minimumHeight = 0; setPadding(px(22), 0, px(22), 0)
            background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), GradientDrawable().apply { cornerRadius = 20 * dp; setColor(0xFF2F6FEB.toInt()) }, null)
            setOnClickListener { dlg.dismiss() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(40)))
        root.addView(head)
        val body = LinearLayout(a).apply { setPadding(px(22), 0, px(22), 0) }
        if (v == null) body.addView(label("Aquí saldrá cómo ha ido cada directo cuando lo termines: cuánto ha durado, cómo ha ido la señal y quién ha llegado.", 18f, GRAY, 550).apply { gravity = Gravity.CENTER; setPadding(px(60), 0, px(60), 0) }, LinearLayout.LayoutParams(-1, -1))
        else {
            val left = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(0, px(14), 0, px(20)) }
            left.addView(label(v.length, 38f, TEXT, 650))
            left.addView(label("en directo", 15f, GRAY, 550).apply { setPadding(0, 0, 0, px(10)) })
            for ((k, x) in v.data) left.addView(LinearLayout(a).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(7), 0, px(7))
                addView(label(k, 16f, GRAY, 550), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)); addView(label(x, 18f, TEXT, 650))
            })
            body.addView(ScrollView(a).apply { addView(left) }, LinearLayout.LayoutParams(0, -1, 1f))
            val sb = SpannableStringBuilder()
            for (q in v.people.asReversed()) { // lo último, arriba
                if (sb.isNotEmpty()) sb.append('\n')
                val s = sb.length; sb.append(q.name); sb.append("  ${q.text}  "); val m = sb.length
                sb.setSpan(ForegroundColorSpan(when (q.kind) { "seguidor" -> 0xFFF283AE.toInt(); "suscripcion" -> 0xFFB79CFF.toInt(); "bits" -> 0xFF5FD9CC.toInt(); else -> 0xFFFFB27A.toInt() }), s, s + q.name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.append(q.at); sb.setSpan(ForegroundColorSpan(0xFF66708A.toInt()), m, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (sb.isNotEmpty()) body.addView(ScrollView(a).apply {
                addView(LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(0, px(18), 0, px(20))
                    addView(label("Quién ha llegado", 15f, GRAY, 550).apply { setPadding(0, 0, 0, px(8)) })
                    addView(label(sb, 17f, TEXT, 550).apply { setLineSpacing(7 * dp, 1f) })
                })
            }, LinearLayout.LayoutParams(0, -1, 1.15f).apply { leftMargin = px(40) })
        }
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        dlg.setContentView(root)
        dlg.show(); showing = dlg
        dlg.window?.let { hideBars(it) }
    }

    /** Una encuesta o una predicción en marcha: cómo va, y terminarla. En la predicción, tocar un resultado lo da por ganador. */
    fun vote(a: Activity, g: Twitch.Going, done: (String?) -> Unit) {
        val total = g.options.sumOf { it.votes }
        fun line(o: Twitch.Option) = "${o.name}   ${if (total == 0L) 0 else o.votes * 100 / total} %"
        val b = AlertDialog.Builder(a).setNegativeButton("Cerrar", null)
        if (g.op == "poll") b.setTitle(g.title).setMessage(g.options.joinToString("\n") { line(it) } + "\n\n" + (if (total == 1L) "1 voto" else "$total votos"))
            .setPositiveButton("Terminar ya") { _, _ -> Twitch.finish(g, null, done) }
        else b.setTitle("${g.title}  Toca quién ha ganado").setItems(g.options.map { line(it) }.toTypedArray()) { _, i ->
            // Reparte puntos de verdad y no se puede deshacer.
            AlertDialog.Builder(a).setMessage("¿Ha ganado «${g.options[i].name}»? Twitch reparte los puntos y no se puede deshacer.")
                .setPositiveButton("Sí, ha ganado") { _, _ -> Twitch.finish(g, g.options[i].id, done) }.setNegativeButton("No", null).show()
        }.setNeutralButton("Devolver los puntos") { _, _ -> Twitch.finish(g, null, done) }
        b.show()
    }
}
