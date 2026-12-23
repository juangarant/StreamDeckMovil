package org.sdm.panel

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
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

    fun show(a: Activity, channelIn: String) {
        val channel = channelIn.trim().removePrefix("#").removePrefix("https://www.twitch.tv/").substringBefore("/").lowercase()
        val dp = a.resources.displayMetrics.density
        val dlg = Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val root = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFF0E0E10.toInt()) }
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt())
            setBackgroundColor(0xFF18181B.toInt())
        }
        val title = TextView(a).apply {
            text = if (channel.isEmpty()) "Chat de Twitch" else "💬  #$channel"
            setTextColor(Color.WHITE); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
        }
        val status = TextView(a).apply { setTextColor(0xFFADADB8.toInt()); textSize = 13f; setPadding((12 * dp).toInt(), 0, 0, 0) }
        val close = Button(a).apply { text = "✕  Volver"; textSize = 16f; setOnClickListener { dlg.dismiss() } }
        head.addView(title)
        head.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(close)
        val body = TextView(a).apply {
            setTextColor(0xFFEFEFF1.toInt()); textSize = 19f; setLineSpacing(4 * dp, 1f)
            setPadding((16 * dp).toInt(), (10 * dp).toInt(), (16 * dp).toInt(), (16 * dp).toInt())
        }
        val scroll = ScrollView(a).apply { addView(body) }
        root.addView(head)
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        dlg.setContentView(root)
        dlg.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val lines = ArrayList<CharSequence>()
        fun add(cs: CharSequence) = a.runOnUiThread {
            lines.add(cs)
            while (lines.size > 150) lines.removeAt(0)
            val sb = SpannableStringBuilder()
            for ((i, l) in lines.withIndex()) { if (i > 0) sb.append('\n'); sb.append(l) }
            body.text = sb
            scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
        }
        fun setStatus(t: String) = a.runOnUiThread { status.text = t }

        val alive = java.util.concurrent.atomic.AtomicBoolean(true)
        val sock = AtomicReference<Socket?>()
        dlg.setOnDismissListener { alive.set(false); try { sock.get()?.close() } catch (_: Exception) {} }
        dlg.show()

        if (channel.isEmpty()) { setStatus("Escribe el nombre de tu canal en el editor (tecla de chat)"); return }
        thread(name = "sdm-chat", isDaemon = true) {
            var held = false
            try {
                while (alive.get()) {
                    try {
                        setStatus("Conectando el wifi…")
                        val net = SelfUpdate.holdWifi(a)
                        held = true
                        if (net == null) { setStatus("Sin wifi: elige tu red en Editar → Ajustes → Actualizaciones"); Thread.sleep(5000); continue }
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
                        setStatus("En directo")
                        while (alive.get()) {
                            val line = r.readLine() ?: break
                            if (line.startsWith("PING")) { w.write("PONG :tmi.twitch.tv\r\n"); w.flush(); continue }
                            parse(line)?.let { add(it) }
                        }
                        throw java.io.IOException("Twitch ha cerrado la conexión")
                    } catch (e: Exception) {
                        if (!alive.get()) break
                        setStatus("Reconectando… (${e.message})")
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
    private fun parse(line: String): CharSequence? {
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
        sb.setSpan(StyleSpan(Typeface.BOLD), 0, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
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
