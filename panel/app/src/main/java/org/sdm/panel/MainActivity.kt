package org.sdm.panel

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import org.json.JSONObject
import kotlin.concurrent.thread

class MainActivity : Activity() {

    companion object { const val PORT = 7878; const val PROTO = 1 }

    private lateinit var view: DeckView
    private lateinit var link: HostLink
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var deck: Deck? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view = DeckView(this)
        val d = Store.load(this)
        deck = d
        view.deck = d
        setContentView(view)
        applyBrightness(d)
        hideSystemBars()
        Kiosk.setup(this)

        link = HostLink(
            port = PORT,
            hello = {
                JSONObject().put("t", "hello").put("app", "sdm-panel").put("proto", PROTO)
                    .put("page", view.page).put("version", appVersion()).put("layout", JSONObject(deck!!.raw))
            },
            onMessage = { m -> main.post { handle(m) } },
            onConnected = { c -> main.post { view.connected = c; if (!c) view.states = emptyMap() } },
        )
        view.onDown = { p, k ->
            val goto = k.gotoPage
            if (goto != null) {
                if (goto == Key.BACK) view.back() else view.showPage(goto)
                link.send(JSONObject().put("t", "page").put("page", view.page))
            } else {
                link.send(JSONObject().put("t", "down").put("page", p).put("pos", k.pos))
            }
        }
        view.onUp = { p, k ->
            if (k.gotoPage == null) link.send(JSONObject().put("t", "up").put("page", p).put("pos", k.pos))
        }
        view.onEdit = { startActivity(android.content.Intent(this, EditorActivity::class.java)) }
        view.onKioskMenu = { kioskMenu() }
        view.onSwipePage = { p -> link.send(JSONObject().put("t", "page").put("page", p)) }
        link.start()
    }

    private fun handle(m: JSONObject) {
        when (m.optString("t")) {
            "layout" -> {
                val raw = m.optJSONObject("layout") ?: return
                try {
                    val d = Deck.parse(raw.toString())
                    Store.save(this, d)
                    deck = d
                    view.deck = d
                    applyBrightness(d)
                    link.send(JSONObject().put("t", "layout_ok"))
                } catch (e: Exception) {
                    link.send(JSONObject().put("t", "error").put("msg", e.toString()))
                }
            }
            "page" -> view.showPage(m.optInt("page", 0))
            "state" -> {
                val o = m.optJSONObject("keys") ?: return
                val map = HashMap<String, KeyState>()
                for (id in o.keys()) {
                    val s = o.optJSONObject(id) ?: continue
                    map[id] = KeyState(
                        s.optBoolean("on"),
                        if (s.has("label")) s.optString("label") else null,
                        if (s.has("icon")) s.optString("icon") else null,
                    )
                }
                view.states = map
            }
            "update" -> {
                val data = m.optString("apk")
                if (data.isEmpty()) return
                thread(name = "sdm-update") {
                    try {
                        Updater.install(this, Base64.decode(data, Base64.DEFAULT))
                    } catch (e: Exception) {
                        link.send(JSONObject().put("t", "error").put("msg", "actualización: $e"))
                    }
                }
            }
            "ping" -> link.send(JSONObject().put("t", "pong").put("id", m.opt("id")))
        }
    }

    override fun onResume() {
        super.onResume()
        Kiosk.enter(this)
    }

    /** Mantener pulsado «Editar» 3 s: salir del kiosco (para usar Android) o quitarlo. */
    private fun kioskMenu() {
        if (!Kiosk.isOwner(this)) {
            android.widget.Toast.makeText(this, "El modo kiosco no está activado", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val opts = if (Kiosk.paused) arrayOf("Volver al modo kiosco", "Abrir Ajustes de Android", "Quitar el modo kiosco del todo")
                   else arrayOf("Abrir Ajustes de Android", "Quitar el modo kiosco del todo")
        android.app.AlertDialog.Builder(this)
            .setTitle("Modo kiosco")
            .setItems(opts) { _, i ->
                when (opts[i]) {
                    "Volver al modo kiosco" -> Kiosk.resume(this)
                    "Abrir Ajustes de Android" -> Kiosk.pauseAndOpenSettings(this)
                    else -> android.app.AlertDialog.Builder(this)
                        .setMessage("¿Quitar el modo kiosco? Para volver a activarlo hará falta el ordenador.")
                        .setPositiveButton("Quitar") { _, _ -> Kiosk.remove(this) }
                        .setNegativeButton("Cancelar", null)
                        .show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun applyBrightness(d: Deck) {
        val lp = window.attributes
        lp.screenBrightness = d.brightness // -1 = brillo del sistema
        window.attributes = lp
    }

    @Suppress("DEPRECATION")
    private fun appVersion(): Long {
        val info = packageManager.getPackageInfo(packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
        }
    }

    override fun onDestroy() {
        link.stop()
        super.onDestroy()
    }
}
