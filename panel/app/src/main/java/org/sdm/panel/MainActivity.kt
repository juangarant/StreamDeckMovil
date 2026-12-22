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
    private lateinit var local: Local
    private lateinit var editor: EditorServer
    /** SDM Hub conectado por el cable: si está, él ejecuta OBS (con estados en vivo); si no, todo lo hace el móvil. */
    @Volatile private var hub = false
    @Volatile private var hubStates: Map<String, KeyState> = emptyMap()
    private var ticks = 0
    private var lastToast = 0L
    /** Peticiones del editor que espera respuesta de SDM Hub (lista de OBS, probar tecla). */
    private val waiting = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ArrayBlockingQueue<JSONObject>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view = DeckView(this)
        val d = Store.load(this)
        deck = d
        view.deck = d
        setContentView(safeArea(view))
        applyBrightness(d)
        hideSystemBars()
        Kiosk.setup(this)
        Diag.init(this)
        HostDetect.init(this)
        local = Local(this)
        HidOut.start(this)
        Obs.deckCfg = cfg()
        Obs.startPolling()
        // SDM Escritorio (opcional): perfiles automáticos según la app que el ordenador tiene delante.
        AgentLink.onActive = { app, _ -> main.post { autoProfile(app) } }
        AgentLink.start()
        updateWatch()
        editor = EditorServer(this, editorApi())
        editor.start()

        link = HostLink(
            port = PORT,
            hello = {
                JSONObject().put("t", "hello").put("app", "sdm-panel").put("proto", PROTO)
                    .put("page", view.page).put("version", appVersion()).put("layout", JSONObject(deck!!.raw))
            },
            onMessage = { m -> main.post { handle(m) } },
            onConnected = { c -> main.post { hub = c; view.connected = c || HidOut.ready; view.invalidate(); if (!c) hubStates = emptyMap(); refreshStates() } },
        )
        view.onDown = { p, k ->
            val goto = k.gotoPage
            if (goto != null) {
                if (goto == Key.BACK) view.back() else view.showPage(goto)
                link.send(JSONObject().put("t", "page").put("page", view.page))
            } else if (hub && !local.isPhoneOnly(k.action)) {
                link.send(JSONObject().put("t", "down").put("page", p).put("pos", k.pos))
            } else {
                runLocal(k, p, "down")
            }
        }
        view.onUp = { p, k ->
            if (k.gotoPage == null) {
                if (hub && !local.isPhoneOnly(k.action)) link.send(JSONObject().put("t", "up").put("page", p).put("pos", k.pos))
                else runLocal(k, p, "up")
            }
        }
        // El editor se abre en la página (o carpeta) que se está viendo.
        view.onEdit = {
            startActivity(android.content.Intent(this, EditorActivity::class.java)
                .putExtra("pagina", view.page).putExtra("carpeta", view.folder ?: -1))
        }
        view.onKioskMenu = { kioskMenu() }
        view.onActivity = { lastTouch = System.currentTimeMillis() }
        view.onWake = { wake() }
        view.thumbs = Obs.thumbs
        Obs.onThumb = { view.postInvalidateOnAnimation() }
        view.levels = Obs.levels
        // Varias acciones por tecla: doble toque y mantener pulsado (el temporizador se reinicia manteniéndolo).
        view.logicOf = { _, k ->
            val a = k.action
            if (a == null || a.optString("type") == "folder") 0
            else (if (a.optJSONObject("doble") != null) 1 else 0) or
                (if (a.optJSONObject("mantener") != null || a.optString("type") == "timer") 2 else 0)
        }
        view.onLogic = { p, k, which ->
            val a = k.action
            val act = when (which) {
                "double" -> a?.optJSONObject("doble")
                "hold" -> a?.optJSONObject("mantener") ?: if (a?.optString("type") == "timer") JSONObject().put("type", "timer_reset") else null
                else -> a
            }
            if (act != null) runAction(k, p, act)
        }
        // Acciones delicadas: hay que mantener la tecla pulsada un momento (el anillo se llena).
        view.needsConfirm = { p, k ->
            val a = k.action
            val on = view.states["$p:${k.pos}"]?.on == true
            when {
                a == null -> false
                a.optBoolean("confirm") -> true
                a.optString("type") != "obs" -> false
                else -> when (a.optString("request")) {
                    "ToggleStream", "StopStream" -> true
                    "ToggleRecord", "StopRecord" -> on
                    else -> false
                }
            }
        }
        view.onSwipePage = { p -> link.send(JSONObject().put("t", "page").put("page", p)) }
        link.start()
        main.postDelayed(ticker, 1000)
        main.postDelayed(fastTick, 250)
        // Actualizaciones por wifi: al enchufarlo a un ordenador, al arrancar y cada 6 horas.
        SelfUpdate.onAvailable = { v -> main.post { offerUpdate(v) } }
        HostDetect.onConnected = { SelfUpdate.check(this) }
        // Sin wifi guardado no hay actualizaciones: se pide una vez al arrancar.
        main.postDelayed({
            thread { if (SelfUpdate.savedWifi().isEmpty()) main.post { askWifi() } else SelfUpdate.check(this) }
        }, 20_000)
        SelfUpdate.onNoWifi = { main.post { askWifi() } }
        view.version = "v${appVersion()}"
        applyBar()
        // Todo el móvil en horizontal y sin reposo: así las pantallas de Android que salen mientras la app se
        // actualiza o arranca (el círculo de «cargando») también se ven en horizontal, como el panel.
        thread {
            try {
                ProcessBuilder("su", "-c", "settings put system accelerometer_rotation 0; settings put system user_rotation 1; " +
                    // Que el móvil no se ponga en reposo: pantalla siempre encendida enchufado y sin tiempo de apagado.
                    "settings put global stay_on_while_plugged_in 7; settings put system screen_off_timeout 2147483647")
                    .start().waitFor()
            } catch (_: Exception) {}
        }
    }

    /** Cada segundo: reloj y contadores; cada 5 s, comprueba que el teclado USB siga activo. */
    private val ticker = object : Runnable {
        override fun run() {
            refreshStates()
            // Punto verde: el teclado USB está activo (o SDM Hub conectado).
            val on = hub || HidOut.ready
            if (view.connected != on) { view.connected = on; view.invalidate() }
            if (++ticks % 5 == 0) HidOut.check(this@MainActivity)
            checkSleep()
            if (view.sleeping) view.invalidate() // la hora del salvapantallas
            if (ticks % (6 * 3600) == 0) SelfUpdate.check(this@MainActivity)
            main.postDelayed(this, 1000)
        }
    }

    /** 4 veces por segundo: reloj, contadores y tiempo de grabación/directo sin saltos. */
    /** Escenas de OBS de las teclas que se ven ahora (página y carpeta abierta): solo de esas se piden miniaturas. */
    private fun visibleScenes(): Set<String> {
        val d = deck ?: return emptySet()
        if (view.sleeping) return emptySet()
        val out = HashSet<String>()
        for (p in listOfNotNull(view.page, view.folder)) for (k in d.pages.getOrNull(p)?.keys ?: emptyList()) {
            val a = k.action ?: continue
            if (a.optString("type") == "obs" && a.optString("request") == "SetCurrentProgramScene")
                a.optJSONObject("data")?.optString("sceneName")?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        }
        return out
    }
    private var levelsSeen = 0L
    private val fastTick = object : Runnable {
        override fun run() {
            refreshStates()
            Obs.visibleScenes = visibleScenes()
            if (view.showBar && !view.sleeping) view.invalidate() // barra de estado: tiempos y datos de OBS
            // Niveles de audio: si acaban de empezar a llegar, se arranca el redibujado (luego sigue solo).
            if (Obs.levels.isNotEmpty() && !view.sleeping && Obs.levelsAt > levelsSeen) { levelsSeen = Obs.levelsAt; view.invalidate() }
            main.postDelayed(this, 250)
        }
    }

    // ---------------------------------------------------------------- salvapantallas
    private var lastTouch = System.currentTimeMillis()

    /** Minutos sin tocar hasta el salvapantallas (Ajustes → Pantalla; 0 = nunca). No salta grabando ni en directo. */
    private fun checkSleep() {
        val mins = cfg().optInt("salvapantallas", 10)
        if (mins <= 0 || view.sleeping || Obs.timers.isNotEmpty()) return
        if (System.currentTimeMillis() - lastTouch < mins * 60_000L) return
        view.sleeping = true
        val lp = window.attributes
        lp.screenBrightness = 0.01f
        window.attributes = lp
    }

    private fun wake() {
        lastTouch = System.currentTimeMillis()
        if (!view.sleeping) return
        view.sleeping = false
        deck?.let { applyBrightness(it) }
    }

    private fun refreshStates() {
        val d = deck ?: return
        val merged = HashMap(hubStates)
        merged.putAll(local.states(d))
        if (merged != view.states) view.states = merged
    }

    /**
     * Configuración ya leída. Se lee una sola vez cada vez que cambia: antes se volvía a leer entera
     * (con todas las imágenes) cada segundo y en cada pulsación, y eso daba tirones.
     */
    @Volatile private var cfgCache: JSONObject? = null
    @Volatile private var cfgRaw: String? = null
    private fun cfg(): JSONObject {
        val raw = deck?.raw ?: return JSONObject()
        val c = cfgCache
        if (c != null && cfgRaw === raw) return c
        val n = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
        cfgCache = n; cfgRaw = raw
        return n
    }

    /** Ejecuta una acción completa (pulsar y soltar): para las teclas con doble toque o mantener. */
    private fun runAction(k: Key, p: Int, a: JSONObject) {
        // Cambiar de página también vale como acción secundaria.
        if (a.optString("type") == "page") {
            main.post {
                if (a.optString("to") == "back") view.back() else view.showPage(a.optInt("to", 1) - 1)
                link.send(JSONObject().put("t", "page").put("page", view.page))
            }
            return
        }
        runLocal(k, p, "down", a)
        runLocal(k, p, "up", a)
    }

    private fun runLocal(k: Key, p: Int, phase: String, action: JSONObject? = null) {
        val a = action ?: k.action ?: return
        // Chat de Twitch: se abre en pantalla completa.
        if (a.optString("type") == "chat") {
            if (phase == "down") main.post { Chat.show(this, a.optString("channel").ifEmpty { cfg().optJSONObject("twitch")?.optString("channel").orEmpty() }) }
            return
        }
        local.run(a, cfg(), phase, "$p:${k.pos}") { err ->
            main.post {
                refreshStates()
                val now = System.currentTimeMillis()
                if (err != null && now - lastToast > 4000) {
                    lastToast = now
                    android.widget.Toast.makeText(this, err, android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** Pide algo a SDM Hub y espera la respuesta (máx. 5 s). */
    private fun askHub(msg: JSONObject): JSONObject? {
        if (!hub) return null
        val id = java.util.UUID.randomUUID().toString()
        val q = java.util.concurrent.ArrayBlockingQueue<JSONObject>(1)
        waiting[id] = q
        link.send(msg.put("id", id))
        return try { q.poll(5, java.util.concurrent.TimeUnit.SECONDS) } finally { waiting.remove(id) }
    }

    private fun applyDeck(d: Deck) {
        Store.save(this, d)
        deck = d
        Obs.deckCfg = cfg()
        updateWatch()
        main.post { view.deck = d; applyBrightness(d); applyBar(); refreshStates() }
    }

    private fun editorApi() = object : EditorServer.Api {
        override fun config() = deck?.raw ?: "{}"
        override fun saveConfig(json: JSONObject): String? {
            val d = Deck.parse(json.toString())
            applyDeck(d)
            if (hub) link.send(JSONObject().put("t", "layout_changed").put("layout", JSONObject(d.raw)))
            return null
        }
        override fun status(): JSONObject {
            val os = local.system(cfg())
            return JSONObject().put("connected", true).put("phone", true).put("hub", hub)
                .put("hid", HidOut.ready).put("hid_problem", HidOut.problem)
                .put("system", when (os) { "mac" -> "Darwin"; "windows" -> "Windows"; "linux" -> "Linux"; else -> "" })
                .put("detected", HostDetect.host)
                .put("obs", Obs.connected).put("net", HidOut.netUp)
                .put("agent", JSONObject().put("connected", AgentLink.connected).put("os", AgentLink.os).put("version", AgentLink.version).put("build", AgentLink.build))
                .put("update", JSONObject().put("latest", SelfUpdate.latest).put("state", SelfUpdate.state))
                .put("app_version", appVersion()).put("app_name", packageManager.getPackageInfo(packageName, 0).versionName ?: "")
                .put("build", appVersion().toString())
                .put("saved", cfg().optLong("saved"))
        }
        override fun test(a: JSONObject): String? {
            if (hub && !local.isPhoneOnly(a)) {
                val r = askHub(JSONObject().put("t", "test").put("action", a)) ?: return "SDM Hub no responde"
                return r.optString("error").ifEmpty { null }
            }
            val q = java.util.concurrent.ArrayBlockingQueue<String>(1)
            local.run(a, cfg(), "down", "test") { q.offer(it ?: "") }
            val err = q.poll(5, java.util.concurrent.TimeUnit.SECONDS)?.ifEmpty { null }
            if (err == null && (a.optBoolean("hold") || a.optBoolean("ptt"))) {
                Thread.sleep(400)
                local.run(a, cfg(), "up", "test")
            }
            return err
        }
        override fun obs(): JSONObject {
            askHub(JSONObject().put("t", "obs_list"))?.let { return it }
            // Sin SDM Hub: directo a OBS por la red del cable.
            if (!HidOut.netUp) return JSONObject().put("error", "La red por el cable no está activa: OBS se controla con sus atajos").put("standalone", true)
            return try { Obs.lists(cfg()) } catch (e: Exception) {
                JSONObject().put("error", (e.message ?: "OBS no responde") +
                    ". Comprueba que OBS está abierto con el servidor WebSocket activado (Herramientas → Ajustes del servidor WebSocket).").put("standalone", true)
            }
        }
        override fun setCounter(id: String, value: Int) { local.setCounter(id, value); main.post { refreshStates() } }
        override fun update(json: JSONObject) {
            when (json.optString("action")) {
                "check" -> SelfUpdate.check(this@MainActivity, manual = true)
                "install" -> SelfUpdate.install(this@MainActivity)
                "reboot" -> powerNow(false)
                "poweroff" -> powerNow(true)
                "wifi" -> SelfUpdate.addWifi(this@MainActivity, json.optString("ssid"), json.optString("password"), json.optString("security"))
            }
        }
        override fun pc(what: String): JSONObject {
            if (!AgentLink.connected) return JSONObject().put("error", "SDM Escritorio no está conectado")
            // La lista de apps puede tardar (Windows la pide a PowerShell la primera vez).
            return AgentLink.request(JSONObject().put("t", what), 12_000) ?: JSONObject().put("error", "SDM Escritorio no responde")
        }
        override fun wifi(): JSONObject = try { SelfUpdate.scan(this@MainActivity) } catch (e: Exception) { JSONObject().put("error", e.message ?: "error") }
    }

    private var askedWifi = false
    private fun askWifi() {
        if (askedWifi || isFinishing) return
        askedWifi = true
        android.app.AlertDialog.Builder(this)
            .setTitle("Elige tu wifi")
            .setMessage("El móvil usa el wifi solo para buscar actualizaciones de SDM Panel (lo enciende un momento y lo vuelve a apagar). Elige tu red y escribe la contraseña una vez.")
            .setPositiveButton("Elegir wifi") { _, _ ->
                startActivity(android.content.Intent(this, EditorActivity::class.java).putExtra("ajustes", true))
            }
            .setNegativeButton("Ahora no", null)
            .show()
    }

    /** Ventana con el progreso de la actualización (qué hace y el % de la descarga). */
    private fun showUpdateProgress(v: Long) {
        val msg = android.widget.TextView(this).apply {
            setPadding(64, 32, 64, 16); textSize = 17f; text = "Preparando…"
        }
        val bar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true; setPadding(64, 0, 64, 32)
        }
        val box = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL; addView(msg); addView(bar)
        }
        val dlg = android.app.AlertDialog.Builder(this)
            .setTitle("Actualizando a la versión $v")
            .setView(box)
            .setCancelable(false)
            .setNegativeButton("Ocultar", null)
            .show()
        val tick = object : Runnable {
            override fun run() {
                if (!dlg.isShowing) return
                val st = SelfUpdate.state
                val pct = Regex("descargando (\\d+) %").find(st)?.groupValues?.get(1)?.toIntOrNull()
                if (pct != null) { bar.isIndeterminate = false; bar.progress = pct } else bar.isIndeterminate = true
                msg.text = when {
                    st.isEmpty() || st == "preparando" -> "Preparando…"
                    st.startsWith("encendiendo") -> "Encendiendo el wifi…"
                    st.startsWith("conectando") -> "Conectando al wifi…"
                    st.startsWith("descargando") -> "Descargando… ${pct ?: 0} %"
                    st == "instalando" -> "Instalando… la app se cerrará y se volverá a abrir sola en unos segundos."
                    else -> "⚠️ $st"
                }
                val failed = !st.isEmpty() && !Regex("^(preparando|encendiendo|conectando|descargando|instalando|buscando)").containsMatchIn(st)
                if (failed) {
                    bar.visibility = View.GONE
                    dlg.getButton(android.app.AlertDialog.BUTTON_NEGATIVE)?.text = "Cerrar"
                    return
                }
                main.postDelayed(this, 300)
            }
        }
        main.post(tick)
    }

    /** Aviso en pantalla cuando hay versión nueva (una vez por versión). */
    private var offered = 0L
    private fun offerUpdate(v: Long) {
        if (v == offered) return
        offered = v
        android.app.AlertDialog.Builder(this)
            .setTitle("Hay una versión nueva")
            .setMessage("SDM Panel $v está disponible (tienes la ${appVersion()}). Se descarga por wifi y tarda menos de un minuto.")
            .setPositiveButton("Actualizar") { _, _ ->
                SelfUpdate.install(this)
                showUpdateProgress(v)
            }
            .setNegativeButton("Más tarde", null)
            .show()
    }

    private fun handle(m: JSONObject) {
        when (m.optString("t")) {
            "layout" -> {
                val raw = m.optJSONObject("layout") ?: return
                try {
                    val d = Deck.parse(raw.toString())
                    Store.save(this, d)
                    deck = d
                    Obs.deckCfg = cfg()
                    view.deck = d
                    applyBrightness(d)
                    applyBar()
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
                hubStates = map
                refreshStates()
            }
            "obs_list", "test_result" -> waiting[m.optString("id")]?.offer(m)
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
        // Al volver del editor, el panel enseña la página (o carpeta) que se estaba editando.
        val p = EditorActivity.lastPage
        if (p >= 0) {
            val f = EditorActivity.lastFolder
            EditorActivity.lastPage = -1; EditorActivity.lastFolder = -1
            main.post {
                view.showPage(p)
                if (f >= 0) view.openFolder(f, null)
                link.send(JSONObject().put("t", "page").put("page", view.page))
            }
        }
    }

    /** Reiniciar o apagar el móvil (con root), preguntando antes. */
    private fun power(off: Boolean) {
        android.app.AlertDialog.Builder(this)
            .setMessage(if (off) "¿Apagar el móvil?" else "¿Reiniciar el móvil? SDM vuelve a abrirse solo al arrancar.")
            .setPositiveButton(if (off) "Apagar" else "Reiniciar") { _, _ -> powerNow(off) }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun powerNow(off: Boolean) {
        Diag.log(if (off) "Apagando el móvil" else "Reiniciando el móvil")
        thread {
            try {
                ProcessBuilder("su", "-c", if (off) "svc power shutdown || reboot -p" else "svc power reboot || reboot").start().waitFor()
            } catch (_: Exception) {}
        }
    }

    /** Mantener pulsado «Editar» 10 s: salir del kiosco (para usar Android) o quitarlo. */
    private fun kioskMenu() {
        if (!Kiosk.isOwner(this)) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Modo kiosco")
                .setMessage("El modo kiosco está quitado. ¿Activarlo? SDM será lo único que se vea en el móvil y arrancará solo al encenderlo.")
                .setPositiveButton("Activar") { _, _ ->
                    thread {
                        val err = Kiosk.activate(this)
                        main.post {
                            if (err == null) { Kiosk.setup(this); Kiosk.resume(this) }
                            android.widget.Toast.makeText(this, err ?: "Modo kiosco activado", android.widget.Toast.LENGTH_LONG).show()
                        }
                    }
                }
                .setNegativeButton("Cancelar", null)
                .show()
            return
        }
        val opts = (if (Kiosk.paused) arrayOf("Volver al modo kiosco", "Abrir Ajustes de Android", "Quitar el modo kiosco del todo")
                   else arrayOf("Abrir Ajustes de Android", "Quitar el modo kiosco del todo")) + arrayOf("Reiniciar el móvil", "Apagar el móvil")
        android.app.AlertDialog.Builder(this)
            .setTitle("Modo kiosco")
            .setItems(opts) { _, i ->
                when (opts[i]) {
                    "Volver al modo kiosco" -> Kiosk.resume(this)
                    "Abrir Ajustes de Android" -> Kiosk.pauseAndOpenSettings(this)
                    "Reiniciar el móvil" -> power(false)
                    "Apagar el móvil" -> power(true)
                    else -> android.app.AlertDialog.Builder(this)
                        .setMessage("¿Quitar el modo kiosco? Para volver a activarlo, mantén pulsado ⚙︎ Editar 10 segundos.")
                        .setPositiveButton("Quitar") { _, _ -> Kiosk.remove(this) }
                        .setNegativeButton("Cancelar", null)
                        .show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /**
     * El panel se ajusta a la forma real de la pantalla: deja margen para la muesca de la cámara y para
     * las esquinas redondeadas (Android dice cuánto miden), así no se corta nada en los bordes.
     */
    private fun safeArea(v: View): View {
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val root = android.widget.FrameLayout(this)
        root.setBackgroundColor(0xFF0B0D11.toInt())
        root.addView(v, android.widget.FrameLayout.LayoutParams(-1, -1))
        val dp = resources.displayMetrics.density
        root.setOnApplyWindowInsetsListener { r, ins ->
            var l = 0; var t = 0; var rt = 0; var b = 0
            if (Build.VERSION.SDK_INT >= 28) ins.displayCutout?.let { c -> l = c.safeInsetLeft; t = c.safeInsetTop; rt = c.safeInsetRight; b = c.safeInsetBottom }
            // Esquinas redondeadas: con ~0,3 × radio de margen, las esquinas de lo dibujado no tocan la curva.
            var corner = 0
            if (Build.VERSION.SDK_INT >= 31) {
                for (pos in 0..3) ins.getRoundedCorner(pos)?.let { corner = maxOf(corner, it.radius) }
            }
            // Si Android no dice cuánto miden las esquinas, se supone una curva típica de móvil (~32 dp).
            if (corner == 0) corner = (32 * dp).toInt()
            val cm = maxOf((corner * 0.3f).toInt(), (6 * dp).toInt())
            r.setPadding(maxOf(l, cm), maxOf(t, cm), maxOf(rt, cm), maxOf(b, cm))
            // Los textos pegados a las esquinas (barra de arriba y pie) se separan más: ahí la curva recorta más.
            view.cornerInset = corner * 0.55f
            Diag.log("Pantalla: muesca $l/$t/$rt/$b, esquinas $corner px → margen ${r.paddingLeft}/${r.paddingTop}/${r.paddingRight}/${r.paddingBottom}")
            ins
        }
        return root
    }

    // ---------------------------------------------------------------- perfiles automáticos
    /** Página a la que volver cuando se deja de usar la app de un perfil. */
    private var profileReturn = -1

    /** Páginas con perfil: "perfil": ["obs64", "photoshop", …] (apps del ordenador). */
    private fun profilePage(app: String): Int {
        val pages = cfg().optJSONArray("pages") ?: return -1
        for (i in 0 until pages.length()) {
            val p = pages.optJSONObject(i) ?: continue
            if (p.optBoolean("folder")) continue
            val list = p.optJSONArray("perfil") ?: continue
            for (j in 0 until list.length()) if (list.optString(j).equals(app, ignoreCase = true)) return i
        }
        return -1
    }

    private fun updateWatch() {
        val pages = cfg().optJSONArray("pages")
        var any = false
        if (pages != null) for (i in 0 until pages.length()) if ((pages.optJSONObject(i)?.optJSONArray("perfil")?.length() ?: 0) > 0) any = true
        AgentLink.setWatch(any)
    }

    private fun autoProfile(app: String) {
        val target = profilePage(app)
        if (target >= 0) {
            if (target != view.page) {
                if (profileReturn < 0) profileReturn = view.page
                view.showPage(target)
            }
        } else if (profileReturn >= 0) {
            // Ya no estás en la app del perfil: vuelve a la página en la que estabas.
            val back = profileReturn
            profileReturn = -1
            view.showPage(back)
        }
    }

    private fun applyBar() { view.showBar = cfg().optBoolean("barra", true) }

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

    // Es la pantalla de inicio: «Atrás» no debe cerrarla (al cerrarse, Android abría otra encima).
    @Deprecated("Android < 13")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {}

    override fun onDestroy() {
        main.removeCallbacks(ticker)
        main.removeCallbacks(fastTick)
        editor.stop()
        link.stop()
        super.onDestroy()
    }
}
