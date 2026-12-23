package org.sdm.panel

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

/**
 * Chat de Twitch en pantalla completa (tecla «Chat de Twitch»). Se lee sin iniciar sesión, como hace
 * cualquier visitante anónimo, por el wifi del móvil (se enciende mientras el chat está abierto).
 */
object Chat {
    private const val HOST = "irc.chat.twitch.tv"
    private const val TEXT = 0xFFEEF1F8.toInt()
    private const val GRAY = 0xFF9BA5BA.toInt()
    private const val GREEN = 0xFF3DD68C.toInt()
    private const val AMBER = 0xFFF2B33D.toInt()

    fun show(a: Activity, channelIn: String) {
        val channel = channelIn.trim().removePrefix("#").removePrefix("https://www.twitch.tv/").substringBefore("/").lowercase()
        val dp = a.resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        val bold = letra(a, 650)
        val dlg = Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF0B0D11.toInt()) }
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(px(22), px(6), px(14), px(6)) // los lados, por las esquinas redondeadas
            setBackgroundColor(0xFF171C28.toInt())
        }
        val title = TextView(a).apply {
            text = if (channel.isEmpty()) "Chat de Twitch" else "Chat de $channel"
            setTextColor(TEXT); textSize = 17f; typeface = bold; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        val light = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(GRAY) }
        val status = TextView(a).apply { setTextColor(GRAY); textSize = 14f; typeface = letra(a, 550) }
        val close = Button(a).apply {
            text = "Volver"; isAllCaps = false; textSize = 15f; typeface = bold; setTextColor(Color.WHITE)
            stateListAnimator = null; minHeight = 0; minimumHeight = 0; setPadding(px(22), 0, px(22), 0)
            background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), GradientDrawable().apply { cornerRadius = 20 * dp; setColor(0xFF2F6FEB.toInt()) }, null)
            setOnClickListener { dlg.dismiss() }
        }
        head.addView(title)
        head.addView(View(a).apply { background = light }, LinearLayout.LayoutParams(px(8), px(8)).apply { leftMargin = px(18); rightMargin = px(8) })
        head.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(close, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(40)))
        val body = TextView(a).apply {
            setTextColor(TEXT); textSize = 19f; typeface = letra(a, 450); setLineSpacing(6 * dp, 1f)
            setPadding(px(22), px(12), px(22), px(20))
        }
        val scroll = ScrollView(a).apply { addView(body) }
        // Mientras no hay mensajes: qué va a pasar o qué falta por hacer.
        val hint = TextView(a).apply { setTextColor(GRAY); textSize = 19f; typeface = letra(a, 550); gravity = Gravity.CENTER; setPadding(px(60), 0, px(60), px(20)) }
        root.addView(head)
        root.addView(FrameLayout(a).apply { addView(scroll); addView(hint) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        dlg.setContentView(root)
        dlg.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val lines = ArrayList<CharSequence>()
        var waiting = false
        fun draw() {
            waiting = false
            // Sigue los mensajes nuevos, salvo que hayas subido a leer los de antes.
            val follow = scroll.scrollY + scroll.height >= body.height - px(48)
            val sb = SpannableStringBuilder()
            for ((i, l) in lines.withIndex()) { if (i > 0) sb.append('\n'); sb.append(l) }
            body.text = sb; hint.text = ""
            if (follow) scroll.post { scroll.scrollTo(0, body.height) }
        }
        fun add(cs: CharSequence) = a.runOnUiThread {
            lines.add(cs)
            while (lines.size > 150) lines.removeAt(0)
            if (!waiting) { waiting = true; body.postDelayed({ draw() }, 100) } // con un chat muy rápido, se junta lo que llega en una décima
        }
        fun setStatus(t: String, color: Int = GRAY, tip: String = "") = a.runOnUiThread {
            status.text = t; light.setColor(color)
            hint.text = if (lines.isEmpty()) tip else ""
        }

        val alive = java.util.concurrent.atomic.AtomicBoolean(true)
        val sock = AtomicReference<Socket?>()
        dlg.setOnDismissListener { alive.set(false); try { sock.get()?.close() } catch (_: Exception) {} }
        dlg.show()
        dlg.window?.let { hideBars(it) }

        if (channel.isEmpty()) { setStatus("Falta tu canal", AMBER, "Escribe el nombre de tu canal en el editor, en esta misma tecla."); return }
        thread(name = "sdm-chat", isDaemon = true) {
            var held = false
            try {
                while (alive.get()) {
                    try {
                        setStatus("Conectando el wifi…")
                        val net = SelfUpdate.holdWifi(a)
                        held = true
                        if (net == null) { setStatus("Sin wifi", AMBER, "El chat llega por el wifi del móvil. Elige tu red en Editar → Ajustes → Actualizaciones."); Thread.sleep(5000); continue }
                        setStatus("Conectando con Twitch…")
                        // Por la red wifi (con su DNS), aunque Android aún no la haya dado por «comprobada».
                        val raw = net.socketFactory.createSocket()
                        sock.set(raw)
                        if (!alive.get()) break // cerrado mientras se encendía el wifi
                        raw.connect(InetSocketAddress(net.getByName(HOST), 6697), 10_000)
                        raw.soTimeout = 20_000
                        val s = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, HOST, 6697, true) as SSLSocket
                        s.startHandshake()
                        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(HOST, s.session)) throw IllegalStateException("certificado de Twitch no válido")
                        // Twitch manda algo al menos cada 5 minutos: si no, el wifi se ha cortado y hay que volver a conectar.
                        s.soTimeout = 360_000
                        val w = OutputStreamWriter(s.outputStream, Charsets.UTF_8)
                        w.write("CAP REQ :twitch.tv/tags\r\nPASS SCHMOOPIIE\r\nNICK justinfan${(10000..99999).random()}\r\nJOIN #$channel\r\n")
                        w.flush()
                        val r = BufferedReader(InputStreamReader(s.inputStream, Charsets.UTF_8))
                        setStatus("Conectado", GREEN, "Los mensajes salen aquí en cuanto alguien escriba.")
                        while (alive.get()) {
                            val line = r.readLine() ?: break
                            if (line.startsWith("PING")) { w.write("PONG :tmi.twitch.tv\r\n"); w.flush(); continue }
                            parse(line, bold)?.let { add(it) }
                        }
                        throw java.io.IOException("Twitch ha cerrado la conexión")
                    } catch (e: Exception) {
                        if (!alive.get()) break
                        Diag.log("Chat de Twitch: ${e.message}")
                        setStatus("Reconectando…", AMBER, "Se ha cortado la conexión con Twitch. Vuelve sola.")
                        Thread.sleep(3000)
                    } finally {
                        try { sock.get()?.close() } catch (_: Exception) {}
                        if (held) { SelfUpdate.releaseHold(); held = false }
                    }
                }
            } finally { if (held) SelfUpdate.releaseHold() }
        }
    }

    /** Un mensaje del chat: «Nombre: texto», con el nombre en negrita y en su color de Twitch. */
    private fun parse(line: String, bold: Typeface): CharSequence? {
        var rest = line
        val tags = HashMap<String, String>()
        if (rest.startsWith("@")) {
            val sp = rest.indexOf(' ')
            if (sp < 0) return null
            for (t in rest.substring(1, sp).split(';')) { val i = t.indexOf('='); if (i > 0) tags[t.substring(0, i)] = t.substring(i + 1) }
            rest = rest.substring(sp + 1)
        }
        val i = rest.indexOf(" PRIVMSG ")
        if (i < 0 || !rest.startsWith(":")) return null
        val nick = rest.substring(1, rest.indexOf('!').let { if (it in 1 until i) it else i })
        val t0 = rest.indexOf(" :", i)
        if (t0 < 0) return null
        var text = rest.substring(t0 + 2)
        val me = text.startsWith("\u0001ACTION ")
        if (me) text = text.removePrefix("\u0001ACTION ").removeSuffix("\u0001")
        val name = tags["display-name"]?.takeIf { it.isNotEmpty() } ?: nick
        val color = try { Color.parseColor(tags["color"]?.takeIf { it.startsWith("#") } ?: "#A970FF") } catch (_: Exception) { 0xFFA970FF.toInt() }
        val sb = SpannableStringBuilder(name)
        sb.setSpan(ForegroundColorSpan(lighten(color)), 0, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(if (Build.VERSION.SDK_INT >= 28) TypefaceSpan(bold) else StyleSpan(Typeface.BOLD), 0, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.append(if (me) " " else ": ")
        val st = sb.length
        sb.append(text)
        if (me) sb.setSpan(ForegroundColorSpan(lighten(color)), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return sb
    }

    /** Los colores muy oscuros no se leen sobre fondo negro: se aclaran. */
    private fun lighten(c: Int): Int {
        val l = (0.299 * Color.red(c) + 0.587 * Color.green(c) + 0.114 * Color.blue(c))
        if (l > 110) return c
        fun ch(v: Int) = (v + (255 - v) * 0.5).toInt()
        return Color.rgb(ch(Color.red(c)), ch(Color.green(c)), ch(Color.blue(c)))
    }
}
