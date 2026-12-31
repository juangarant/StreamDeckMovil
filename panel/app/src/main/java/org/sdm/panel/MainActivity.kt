package org.sdm.panel

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import org.json.JSONObject
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private lateinit var view: DeckView
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var deck: Deck? = null
    private lateinit var local: Local
    private lateinit var editor: EditorServer
    private var ticks = 0
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Diag.guard()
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
        AgentLink.sounds = { local.soundFiles(cfg()) }
        AgentLink.onData = { main.post { showSong(); fillVolumes(); refreshStates() } }
        Iconos.onReady = { main.post { fillVolumes() } }
        AgentLink.start()
        Twitch.start(this)
        summary = Resumen(java.io.File(filesDir, "directo.json"))
        Twitch.onClip = { summary.clip() }
        TwitchAvisos.onArrival = { a ->
            summary.add(a, System.currentTimeMillis())
            main.post { if (wants(a.kind)) view.arrive(a) }
        }
        updateWatch()
        editor = EditorServer(this, editorApi())
        editor.start()

        view.onDown = { p, k ->
            val goto = k.gotoPage
            if (goto != null) {
                if (goto == Key.BACK) view.back() else view.showPage(goto)
            } else runLocal(k, p, "down")
        }
        view.onUp = { p, k -> if (k.gotoPage == null) runLocal(k, p, "up") }
        // El editor se abre en la página (o carpeta) que se está viendo.
        view.onEdit = {
            startActivity(editorIntent().putExtra("pagina", view.page).putExtra("carpeta", view.folder ?: -1))
        }
        view.onKioskMenu = { kioskMenu() }
        view.onActivity = { lastTouch = SystemClock.elapsedRealtime() }
        view.onWake = { wake() }
        view.thumbs = Obs.thumbs
        Obs.onThumb = { view.postInvalidateOnAnimation() }
        view.levels = Obs.levels
        view.sound = { k -> k.action?.let { PcData.sound(it) } ?: PcData.NI_IDEA }
        AgentLink.onLevels = { view.postInvalidateOnAnimation() }
        view.onOffer = { askOffer() }
        Directo.onChange = { main.post { updateWatch(); refreshStates() } }
        view.onSlide = { _, k, v -> k.action?.let { local.slide(cfg(), it, v, ::say) } }
        local.startScreen()
        // Varias acciones por tecla: doble toque y mantener pulsado (el temporizador se reinicia manteniéndolo).
        view.logicOf = { _, k -> Local.logic(k.action) }
        view.onLogic = { p, k, which ->
            val a = k.action
            val held = a?.optJSONObject("mantener")
            // Mantener un ambiente guarda en él los volúmenes de ahora, si no se le ha puesto otra cosa.
            if (which == "hold" && held == null && a?.optString("type") == "ambiente") askMood(p, k)
            else when (which) {
                "double" -> a?.optJSONObject("doble")
                "hold" -> held ?: if (a?.optString("type") == "timer") JSONObject().put("type", "timer_reset").put("id", a.optString("id")) else null
                else -> a
            }?.let { runAction(k, p, it) }
        }
        // Acciones delicadas: hay que mantener la tecla pulsada un momento (el anillo se llena).
        view.needsConfirm = { p, k ->
            val a = k.action
            val on = view.states["$p:${k.pos}"]?.on == true
            when {
                a == null -> false
                // Mientras espera para cortar el directo, para seguir basta un toque.
                a.optString("type") == "rutina" && a.optString("op") == "terminar" && Rutinas.cancellable -> false
                a.optBoolean("confirm") -> true
                a.optString("type") == "twitch" && a.optString("op") == "clear" -> true
                a.optString("type") != "obs" -> false
                else -> when (a.optString("request")) {
                    "ToggleStream", "StopStream" -> true
                    "ToggleRecord", "StopRecord" -> on
                    else -> false
                }
            }
        }
        Obs.onStates = { main.post { refreshStates() } }
        Obs.onTrouble = ::say
        Rutinas.onDone = { say(it, "bien") }
        Rutinas.onChange = { main.post { refreshStates() } }
        watchUsb()
        main.postDelayed(ticker, 1000)
        main.postDelayed(fastTick, 250)
        // Actualizaciones por wifi: al enchufarlo a un ordenador, al arrancar y cada 6 horas.
        SelfUpdate.onAvailable = { v -> main.post { offerUpdate(v) } }
        HostDetect.onConnected = { SelfUpdate.check(this) }
        // Sin wifi guardado no hay actualizaciones: se pide una vez al arrancar.
        main.postDelayed({
            thread {
                try { if (SelfUpdate.savedWifi().isEmpty()) main.post { askWifi() } else SelfUpdate.check(this) }
                catch (e: Exception) { Diag.log("Wifi: ${e.message}") } // sin root no se puede preguntar
            }
        }, 20_000)
        SelfUpdate.onNoWifi = { main.post { askWifi() } }
        view.version = "v${appVersion()}"
        compileOnce()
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

    /**
     * Android avisa al enchufar y al desenchufar: poco después (cuando ha terminado de preparar el USB) se
     * comprueba que el teclado y la red siguen puestos. Si llega otro aviso, se vuelve a esperar.
     */
    private val usbCheck = Runnable { HidOut.check(this) }
    private val usbReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: android.content.Intent) {
            when (i.action) {
                android.content.Intent.ACTION_POWER_CONNECTED -> plugged = true
                android.content.Intent.ACTION_POWER_DISCONNECTED -> plugged = false
                android.content.Intent.ACTION_SCREEN_OFF -> { readPower(); if (plugged || usbOn) lightUp() }
                else -> {
                    usbOn = i.getBooleanExtra("connected", false)
                    main.removeCallbacks(usbCheck)
                    for (ms in longArrayOf(2_500, 6_000, 10_000)) main.postDelayed(usbCheck, ms)
                }
            }
            checkCable()
        }
    }

    private fun watchUsb() {
        readPower()
        HidOut.onHost = { main.post { checkCable() } }
        val f = android.content.IntentFilter(USB_STATE)
        f.addAction(android.content.Intent.ACTION_POWER_CONNECTED); f.addAction(android.content.Intent.ACTION_POWER_DISCONNECTED); f.addAction(android.content.Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, f, RECEIVER_NOT_EXPORTED) else registerReceiver(usbReceiver, f)
        checkCable()
    }

    /** La pantalla se ha apagado con el cable puesto (el botón, o Android por su cuenta): se vuelve a encender. */
    private fun lightUp() {
        Diag.log("Pantalla apagada con el cable puesto: se enciende")
        val pm = getSystemService(android.os.PowerManager::class.java)
        try {
            @Suppress("DEPRECATION") pm.newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP or android.os.PowerManager.ON_AFTER_RELEASE, "sdm:pantalla").acquire(3000)
        } catch (e: Exception) { Diag.log("Encender: ${e.message}") }
        main.postDelayed({ if (!pm.isInteractive) thread(isDaemon = true) { try { ProcessBuilder("su", "-c", "input keyevent KEYCODE_WAKEUP").start().waitFor() } catch (_: Exception) {} } }, 900)
    }

    private val USB_STATE = "android.hardware.usb.action.USB_STATE"
    /** Lo que dice Android: le llega corriente, y el USB está conectado a algo. */
    private var plugged = true
    private var usbOn = false

    /** Lo último que ha dicho Android, por si se hubiera perdido algún aviso. */
    private fun readPower() {
        fun last(a: String) = registerReceiver(null, android.content.IntentFilter(a))
        plugged = last(android.content.Intent.ACTION_BATTERY_CHANGED)?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 1) != 0
        usbOn = last(USB_STATE)?.getBooleanExtra("connected", false) == true
    }

    /**
     * ¿Hay un ordenador al otro lado del cable? Lo dice el propio USB del móvil ([HidOut.host]), al momento. Si no lo sabe,
     * Android: sin corriente y sin conexión USB a la vez, porque por separado engañan (con un límite de carga puede no haber
     * «corriente», y al reenganchar el teclado no hay «conexión» durante un segundo). Lo que estuviera hablando con el
     * ordenador se corta aquí: por su cuenta tardaba más de 30 s en enterarse.
     */
    private fun checkCable() {
        val on = HidOut.host != false && (plugged || usbOn)
        if (view.power != plugged) { view.power = plugged; view.invalidate() }
        if (on != view.cable) {
            view.cable = on
            Diag.log(if (on) "Enchufado al ordenador" else "Desenchufado del ordenador")
            thread(isDaemon = true) { if (on) Obs.poke() else { AgentLink.drop(); Obs.drop() } }
        }
        showDot()
    }

    /** Punto verde: el teclado USB está activo y hay un ordenador al otro lado del cable. */
    private fun showDot() {
        val on = HidOut.ready && view.cable
        if (view.connected != on) { view.connected = on; view.invalidate() }
    }

    /**
     * Android compila las apps poco a poco, según se usan. Aquí se le pide que compile la nuestra entera, una
     * vez por versión: el panel va fluido desde el primer toque.
     */
    private fun compileOnce() {
        val mark = java.io.File(filesDir, "compilada")
        val v = appVersion().toString()
        if (try { mark.readText() } catch (_: Exception) { "" } == v) return
        thread(name = "sdm-compilar", isDaemon = true) {
            try {
                Thread.sleep(45_000) // sin molestar al arranque
                val p = ProcessBuilder("su", "-c", "cmd package compile -m speed -f $packageName").redirectErrorStream(true).start()
                val out = p.inputStream.bufferedReader().readText().trim()
                p.waitFor()
                Diag.log("App compilada para este móvil: $out")
                if (out.contains("Success")) mark.writeText(v)
            } catch (_: Exception) {}
        }
    }

    /** Cada segundo: reloj y contadores; cada 15 s (5 si algo falla), comprueba que el teclado USB siga activo. */
    private val ticker = object : Runnable {
        override fun run() {
            fillVolumes()
            refreshStates()
            showDot()
            if (++ticks % (if (HidOut.ready && ticks > 60) 15 else 5) == 0) { HidOut.check(this@MainActivity); readPower(); checkCable() }
            checkSummary()
            checkSleep()
            if (view.sleeping) view.tickClock()
            if (ticks % (6 * 3600) == 0) SelfUpdate.check(this@MainActivity)
            main.postDelayed(this, 1000)
        }
    }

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
    private var barsAt = 0L
    private var hushed = emptySet<String>()
    /** Con alguna barra de volumen a la vista, el ordenador va diciendo cuánto suena cada programa. Al quitarla se espera un poco: se puede estar pasando de página. */
    private fun checkLevels() {
        val now = SystemClock.elapsedRealtime()
        val seen = front && !view.sleeping && listOfNotNull(view.page, view.folder).any { p -> (shown ?: deck)?.pages?.getOrNull(p)?.keys?.any { it.action?.optString("type") == "volume" } == true }
        if (seen) barsAt = now
        AgentLink.setLevels(barsAt != 0L && now - barsAt < 3000 && cfg().optBoolean("niveles", true))
        if (!seen) return
        val h = PcData.hushed()
        if (h != hushed) { hushed = h; view.invalidate() }
    }
    private var levelsSeen = 0L
    /** 4 veces por segundo: reloj, contadores y tiempo de grabación/directo sin saltos. Solo se redibuja si algo cambia. */
    private val fastTick = object : Runnable {
        override fun run() {
            refreshStates()
            Obs.visibleScenes = visibleScenes()
            checkLevels()
            view.alert = Obs.alert
            offer = Directo.missing(); view.offer = offer?.let { "«${it.name}» no sale en el directo" }
            if (view.showBar && !view.sleeping) view.updateBar()
            // Niveles de audio: si acaban de empezar a llegar, se arranca el redibujado (luego sigue solo).
            if (Obs.levels.isNotEmpty() && !view.sleeping && Obs.levelsAt > levelsSeen) { levelsSeen = Obs.levelsAt; view.invalidate() }
            main.postDelayed(this, 250)
        }
    }

    // ---------------------------------------------------------------- resumen del directo y avisos de Twitch
    private lateinit var summary: Resumen

    private fun checkSummary() {
        val b = Obs.bar
        val ended = summary.step(System.currentTimeMillis(), b, b?.live?.let { it.baseMs + SystemClock.elapsedRealtime() - it.at } ?: 0, Twitch.viewers)
        if (ended && cfg().optBoolean("resumen", true) && !isFinishing && !isDestroyed) { wake(); Balance.show(this, summary) }
    }

    /** ¿Hay que enseñar este aviso? (Ajustes → Twitch) */
    private fun wants(kind: String) = cfg().optJSONObject("avisos_twitch")?.optBoolean(kind, true) != false

    /** «Probar aviso»: uno de cada, con nombres inventados. */
    private fun sampleArrivals() = main.post {
        wake()
        for (a in listOf(Llegada("seguidor", "Lucía", 1, "te sigue"), Llegada("suscripcion", "Marcos", 1, "suscripción: 3 meses"), Llegada("bits", "Noa", 500, "500 bits"), Llegada("raid", "Otro canal", 25, "raid con 25 personas"))) if (wants(a.kind)) view.arrive(a)
    }

    // ---------------------------------------------------------------- salvapantallas
    private var lastTouch = SystemClock.elapsedRealtime()

    /** Minutos sin tocar hasta el salvapantallas (Ajustes → Pantalla; 0 = nunca). No salta grabando ni en directo. */
    private fun checkSleep() {
        val mins = cfg().optInt("salvapantallas", 10)
        // Con el cable puesto, la pantalla no se oscurece nunca, salvo que se haya pedido.
        if ((plugged || usbOn) && !cfg().optBoolean("reposo_cable")) { wake(); return }
        if (mins <= 0 || view.sleeping || Obs.timers.isNotEmpty()) return
        if (SystemClock.elapsedRealtime() - lastTouch < mins * 60_000L) return
        view.sleeping = true
        val lp = window.attributes
        lp.screenBrightness = if (view.restful) (deck?.brightness?.takeIf { it > 0 } ?: 1f).coerceAtMost(0.25f) else 0.01f // con una imagen, lo justo para verla
        window.attributes = lp
    }

    private fun wake() {
        lastTouch = SystemClock.elapsedRealtime()
        if (!view.sleeping) return
        view.sleeping = false
        deck?.let { applyBrightness(it) }
    }

    /** Lo que se ve: la configuración, con las páginas de volúmenes ya llenas. (Solo desde el hilo de la pantalla.) */
    private var shown: Deck? = null
    private val volumePages = VolumePages()
    private fun fillVolumes() {
        val d = deck ?: return
        if (shown != null && view.touching) return // con el dedo puesto no se mueve nada: lo hará el siguiente segundo
        val full = volumePages.fill(d, PcData.apps()) { Iconos.of(it.id, it.name) }
        if (full !== shown) { shown = full; view.deck = full }
        view.noSound = when {
            !AgentLink.connected -> "Hace falta SDM Escritorio en el ordenador."
            !AgentLink.knows("volumenes") -> if (AgentLink.os == "mac") "El Mac necesita macOS 14.2 o posterior." else "Actualiza SDM Escritorio en el ordenador."
            else -> "Abre uno en el ordenador y saldrá aquí."
        }
    }

    private fun refreshStates() {
        val d = shown ?: deck ?: return
        val merged = local.states(d)
        if (merged != view.states) view.states = merged
    }

    /**
     * Configuración ya leída. Se lee una sola vez cada vez que cambia: antes se volvía a leer entera
     * (con todas las imágenes) cada segundo y en cada pulsación, y eso daba tirones.
     */
    @Volatile private var cfgRead: Pair<String, JSONObject>? = null
    private fun cfg(): JSONObject {
        val raw = deck?.raw ?: return JSONObject()
        cfgRead?.let { if (it.first === raw) return it.second }
        val c = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
        cfgRead = raw to c
        return c
    }

    /** Ejecuta una acción completa (pulsar y soltar): para las teclas con doble toque o mantener. */
    private fun runAction(k: Key, p: Int, a: JSONObject) {
        // Cambiar de página también vale como acción secundaria.
        if (a.optString("type") == "page") {
            main.post {
                if (a.optString("to") == "back") view.back() else view.showPage(a.optInt("to", 1) - 1)
            }
            return
        }
        runLocal(k, p, "down", Local.tap(a))
    }

    private fun runLocal(k: Key, p: Int, phase: String, action: JSONObject? = null) {
        val a = action ?: k.action ?: return
        // Chat de Twitch: se abre en pantalla completa.
        if (a.optString("type") == "chat") {
            if (phase == "down") main.post { Chat.show(this, a.optString("channel").ifEmpty { cfg().optJSONObject("twitch")?.optString("channel").orEmpty() }
                .ifEmpty { Twitch.status().optString("login").takeIf { it.matches(Regex("\\w+")) }.orEmpty() }) }
            return
        }
        if (a.optString("type") == "summary") { if (phase == "down") main.post { Balance.show(this, summary) }; return }
        // Con una encuesta o una predicción en marcha, su tecla enseña cómo va.
        if (a.optString("type") == "twitch") Twitch.active(a.optString("op"))?.let { g ->
            if (phase == "down") main.post { Balance.vote(this, g) { err -> main.post { refreshStates() }; if (err != null) say(err) } }
            return
        }
        local.run(a, cfg(), phase, "$p:${k.pos}") { err ->
            main.post { refreshStates(); if (err != null || phase == "down" && Local.silent(a)) view.mark("$p:${k.pos}", err == null) }
            if (err != null) say(err)
        }
    }

    /** Dice por qué no ha funcionado algo (o, con «bien», que ya está hecho). */
    private fun say(what: String) = say(what, "mal")
    private fun say(what: String, kind: String) = main.post { view.say(kind, what) }.let { }

    /** Guarda y aplica una configuración nueva. De una en una: el editor puede mandar otra antes de acabar con esta. */
    @Synchronized private fun applyDeck(d: Deck) {
        Store.save(this, d)
        // Si cambian las páginas, la de «volver al dejar la app» puede ser ya otra.
        val moved = deck?.pages?.map { it.name } != d.pages.map { it.name }
        deck = d
        Obs.deckCfg = cfg()
        Obs.poke() // las teclas nuevas de OBS enseñan ya su estado
        updateWatch()
        thread(isDaemon = true) { AgentLink.sendSounds() }
        main.removeCallbacks(backupSoon); main.postDelayed(backupSoon, 30_000) // al dejar de tocar cosas, no a cada cambio
        main.post { shown = null; fillVolumes(); if (moved) autoPage.reset(); applyBrightness(d); applyBar(); refreshStates() }
    }

    private val backupSoon = Runnable { thread(isDaemon = true) { AgentLink.backup() } }

    private fun editorApi() = object : EditorServer.Api {
        override fun config() = deck?.raw ?: "{}"
        override fun saved() = cfg().optLong("saved")
        override fun saveConfig(json: JSONObject): String? {
            val d = Deck.parse(json.toString())
            applyDeck(d)
            return null
        }
        override fun status(): JSONObject {
            val os = local.system(cfg())
            return JSONObject().put("connected", true).put("phone", true)
                .put("hid", HidOut.ready).put("hid_problem", HidOut.problem)
                .put("system", when (os) { "mac" -> "Darwin"; "windows" -> "Windows"; "linux" -> "Linux"; else -> "" })
                .put("detected", HostDetect.host)
                .put("obs", Obs.connected).put("net", HidOut.netUp)
                .put("agent", JSONObject().put("connected", AgentLink.connected).put("os", AgentLink.os).put("version", AgentLink.version).put("copias", AgentLink.knows("copias")).put("volumen", AgentLink.knows("volumen")).put("volumenes", AgentLink.knows("volumenes")).put("ambientes", AgentLink.knows("ambientes")).put("directo", AgentLink.knows("directo")).put("niveles", AgentLink.knows("niveles")).put("descargar", AgentLink.knows("descargar")).put("iconos", AgentLink.knows("iconos")).put("build", AgentLink.build))
                .put("twitch", Twitch.status())
                .put("update", JSONObject().put("latest", SelfUpdate.latest).put("state", SelfUpdate.state))
                .put("app_version", appVersion()).put("app_name", packageManager.getPackageInfo(packageName, 0).versionName ?: "")
                .put("build", appVersion().toString())
                .put("saved", saved())
        }
        override fun test(a: JSONObject): String? {
            val q = java.util.concurrent.ArrayBlockingQueue<String>(1)
            local.run(a, cfg(), "down", "test") { q.offer(it ?: "") }
            val err = q.poll(5, java.util.concurrent.TimeUnit.SECONDS)?.ifEmpty { null }
            if (a.optBoolean("hold") || a.optBoolean("ptt")) {
                if (err == null) Thread.sleep(400)
                local.run(a, cfg(), "up", "test") // también si ha fallado: puede haber llegado a medias
            }
            return err
        }
        override fun obs(): JSONObject {
            // Directo a OBS por la red del cable.
            if (!HidOut.netUp) return JSONObject().put("error", "La red por el cable no está activa: OBS se controla con sus atajos").put("standalone", true)
            return try { Obs.lists(cfg()) } catch (e: Exception) {
                JSONObject().put("error", (e.message ?: "OBS no responde") +
                    ". Comprueba que OBS está abierto con el servidor WebSocket activado (Herramientas → Ajustes del servidor WebSocket).").put("standalone", true)
            }
        }
        override fun twitch(json: JSONObject) { when (json.optString("action")) { "login" -> Twitch.login(json.optString("client")); "avisos" -> sampleArrivals(); "cancel" -> Twitch.cancel(); else -> Twitch.logout() } }
        override fun directo(m: JSONObject) = Directo.ask(cfg(), m)
        override fun mood(m: JSONObject) = JSONObject().put("ok", true).put("vols", Ambientes.now(m.optJSONArray("vols")))
        override fun twitchAsk(q: String) = Twitch.ask(q)
        override fun soundsChanged() { AgentLink.sendSounds() }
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
            if (what == "backups" && !AgentLink.knows("copias")) return JSONObject().put("error", "actualiza SDM Escritorio en el ordenador")
            val m = JSONObject().put("t", what)
            if (what == "apps") m.put("keys", local.appKeys(cfg())) // para saber cuál es cada una en este ordenador
            return AgentLink.request(m, 12_000) ?: JSONObject().put("error", "SDM Escritorio no responde")
        }
        override fun icon(app: String, name: String, sound: Boolean) = Iconos.get(app, name, sound).let { it?.png to "#%06X".format(VolumePages.color(app, it?.tone ?: 0) and 0xFFFFFF) }
        override fun backup(name: String): JSONObject = try { AgentLink.backupRead(name) } catch (e: Exception) { JSONObject().put("error", e.message ?: "no se ha podido leer la copia") }
        override fun wifi(): JSONObject = try { SelfUpdate.scan(this@MainActivity) } catch (e: Exception) { JSONObject().put("error", e.message ?: "error") }
    }

    /** Lo que mide la curva de las esquinas de la pantalla (px): el editor aparta de ella sus botones. */
    private var corner = 0
    private fun editorIntent() = android.content.Intent(this, EditorActivity::class.java)
        .putExtra("esquina", (corner / resources.displayMetrics.density).toInt())
        .putExtra("fondo", view.baseColor)

    private var askedWifi = false
    private fun askWifi() {
        if (askedWifi || isFinishing || isDestroyed) return
        askedWifi = true
        Cartel(this, "Elige tu wifi", "El móvil lo usa solo para buscar versiones nuevas: lo enciende un momento y lo vuelve a apagar. Elige tu red y escribe la contraseña una vez.")
            .no("Ahora no").yes("Elegir wifi") { startActivity(editorIntent().putExtra("ajustes", true)) }.show()
    }

    /** Cómo va la actualización: qué está haciendo y cuánto lleva descargado. */
    private fun showUpdateProgress(v: Long) {
        val c = Cartel(this, "Actualizando a la versión $v", "Preparando…").waiting().no("Ocultar").show()
        main.post(object : Runnable {
            override fun run() {
                if (!c.showing) return
                val st = SelfUpdate.state
                val pct = Regex("descargando (\\d+) %").find(st)?.groupValues?.get(1)?.toIntOrNull()
                val doing = when {
                    st.isEmpty() || st == "preparando" -> "Preparando…"
                    st.startsWith("buscando") -> "Buscando la versión nueva…"
                    st.startsWith("encendiendo") -> "Encendiendo el wifi…"
                    st.startsWith("conectando") -> "Conectando al wifi…"
                    st.startsWith("descargando") -> "Descargando… ${pct ?: 0} %"
                    st == "instalando" -> "Instalando… El panel se cerrará y volverá a abrirse solo en unos segundos."
                    else -> null
                }
                if (doing == null) { c.say("No se ha podido actualizar: $st", null); c.rename("Cerrar"); return }
                c.say(doing, pct ?: -1)
                main.postDelayed(this, 300)
            }
        })
    }

    /** Aviso en pantalla cuando hay versión nueva (una vez por versión). */
    private var offered = 0L
    private fun offerUpdate(v: Long) {
        if (v == offered || isFinishing || isDestroyed) return
        offered = v
        Cartel(this, "Hay una versión nueva", "SDM Panel $v ya está lista (tienes la ${appVersion()}). Se descarga por el wifi y tarda menos de un minuto.")
            .no("Más tarde").yes("Actualizar") { SelfUpdate.install(this); showUpdateProgress(v) }.show()
    }

    /** El panel está delante; no, por ejemplo, con el editor abierto. */
    private var front = true
    override fun onPause() { super.onPause(); front = false }

    override fun onResume() {
        super.onResume()
        front = true
        Kiosk.enter(this)
        // Al volver del editor, el panel enseña la página (o carpeta) que se estaba editando.
        val p = EditorActivity.lastPage
        if (p >= 0) {
            val f = EditorActivity.lastFolder
            EditorActivity.lastPage = -1; EditorActivity.lastFolder = -1
            main.post {
                view.showPage(p)
                if (f >= 0) view.openFolder(f, null)
            }
        }
    }

    /** Reiniciar o apagar el móvil (con root), preguntando antes. */
    private fun power(off: Boolean) {
        Cartel(this, if (off) "¿Apagar el móvil?" else "¿Reiniciar el móvil?", if (off) "Para volver a encenderlo, mantén pulsado su botón de encendido." else "Tarda un minuto, y SDM se vuelve a abrir solo.")
            .no("Cancelar").yes(if (off) "Apagar" else "Reiniciar", red = off) { powerNow(off) }.show()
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
            Cartel(this, "¿Activar el modo kiosco?", "SDM será lo único que se vea en el móvil, y se abrirá solo al encenderlo.")
                .no("Cancelar").yes("Activar") {
                    thread {
                        val err = Kiosk.activate(this)
                        main.post { if (err == null) { Kiosk.setup(this); Kiosk.resume(this) } }
                        if (err != null) say(err) else say("Modo kiosco activado", "bien")
                    }
                }.show()
            return
        }
        val c = Cartel(this, "Modo kiosco")
        if (Kiosk.paused) c.row("Volver al modo kiosco") { Kiosk.resume(this) }
        c.row("Abrir Ajustes de Android") { Kiosk.pauseAndOpenSettings(this) }
            .row("Quitar el modo kiosco") {
                Cartel(this, "¿Quitar el modo kiosco?", "El móvil volverá a ser un Android normal. Para activarlo otra vez, mantén pulsado «Editar» 10 segundos.")
                    .no("Cancelar").yes("Quitarlo", red = true) { Kiosk.remove(this) }.show()
            }
            .row("Reiniciar el móvil") { power(false) }.row("Apagar el móvil") { power(true) }
            .no("Cerrar").show()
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
        root.setBackgroundColor(Skin.BG)
        root.clipChildren = false; root.clipToPadding = false // el fondo elegido llega hasta el borde de la pantalla
        root.addView(v, android.widget.FrameLayout.LayoutParams(-1, -1))
        val dp = resources.displayMetrics.density
        root.setOnApplyWindowInsetsListener { r, ins ->
            var l = 0; var t = 0; var rt = 0; var b = 0
            if (Build.VERSION.SDK_INT >= 28) ins.displayCutout?.let { c -> l = c.safeInsetLeft; t = c.safeInsetTop; rt = c.safeInsetRight; b = c.safeInsetBottom }
            // Esquinas redondeadas: con ~0,3 × radio de margen, las esquinas de lo dibujado no tocan la curva.
            corner = 0
            if (Build.VERSION.SDK_INT >= 31) {
                for (pos in 0..3) ins.getRoundedCorner(pos)?.let { corner = maxOf(corner, it.radius) }
            }
            // Si Android no dice cuánto miden las esquinas, se supone una curva típica de móvil (~32 dp).
            if (corner == 0) corner = (32 * dp).toInt()
            val cm = maxOf((corner * 0.3f).toInt(), (6 * dp).toInt())
            r.setPadding(maxOf(l, cm), maxOf(t, cm), maxOf(rt, cm), maxOf(b, cm))
            // Los textos pegados a las esquinas (barra de arriba y pie) se separan más: ahí la curva recorta más.
            view.cornerInset = corner * 0.55f
            view.setAround(r.paddingLeft, r.paddingTop, r.paddingRight, r.paddingBottom)
            Diag.log("Pantalla: muesca $l/$t/$rt/$b, esquinas $corner px → margen ${r.paddingLeft}/${r.paddingTop}/${r.paddingRight}/${r.paddingBottom}")
            ins
        }
        return root
    }

    // ---------------------------------------------------------------- perfiles automáticos
    private val autoPage = AutoPage()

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
        val apps = LinkedHashSet<String>()
        if (pages != null) for (i in 0 until pages.length()) {
            val list = pages.optJSONObject(i)?.takeIf { !it.optBoolean("folder") }?.optJSONArray("perfil") ?: continue
            for (j in 0 until list.length()) apps.add(list.optString(j))
        }
        AgentLink.setWatch(apps.filter { it.isNotEmpty() })
        AgentLink.setFollow(PcData.wanted(cfg()), PcData.programs(cfg()), PcData.all(cfg()) || Directo.on)
    }

    /** Un programa que suena y no sale en el directo: el panel lo avisa y, al tocar el aviso, se añade. */
    private var offer: PcData.App? = null
    private fun askOffer() {
        val a = offer ?: return
        if (isFinishing || isDestroyed) return
        fun go(action: String) = thread(isDaemon = true) {
            val err = try { Directo.ask(cfg(), JSONObject().put("action", action).put("id", a.id).put("name", a.name)); null } catch (e: Exception) { e.message ?: "OBS no responde" }
            if (err != null) say(err) else if (action == "add") say("«${a.name}» ya sale en el directo", "bien")
        }
        Cartel(this, "¿Añadir «${a.name}» al directo?", "Está sonando en el ordenador, pero quien te ve no lo oye.")
            .no("Ahora no").no("Dejarlo fuera") { go("no") }.yes("Añadirlo") { go("add") }.show()
    }

    /** Mantener un ambiente: ¿guardar en él cómo están ahora los volúmenes? Enseña cuáles, que se sepa lo que se guarda. */
    private fun askMood(p: Int, k: Key) {
        val was = k.action ?: return
        thread(isDaemon = true) {
            val vols = try { Ambientes.now(was.optJSONArray("vols")) } catch (e: Exception) { return@thread say(e.message ?: "SDM Escritorio no responde") }
            val l = Ambientes.programs(vols)
            if (l.isEmpty()) return@thread say("ahora no hay ningún programa con sonido en el ordenador")
            main.post {
                if (isFinishing || isDestroyed) return@post
                val name = k.label.replace('\n', ' ').ifBlank { "esta tecla" }
                val c = Cartel(this, "¿Guardar los volúmenes de ahora?", "Al tocar «$name», los programas volverán a quedar así.")
                for (v in l) { val off = v.optBoolean("muted"); val at = v.optDouble("vol", 1.0); c.row(v.optString("name"), if (off) "Silenciado" else "${Math.round(at * 100)} %", if (off) 0f else at.toFloat().coerceIn(0f, 1f)) }
                c.no("Cancelar").yes("Guardar") { thread(isDaemon = true) { saveMood(p, k, was, vols) } }.show()
            }
        }
    }

    private fun saveMood(p: Int, k: Key, was: JSONObject, vols: org.json.JSONArray) {
        val err = editor.change { o ->
            val keys = o.optJSONArray("pages")?.optJSONObject(p)?.optJSONArray("keys")
            val a = (0 until (keys?.length() ?: 0)).mapNotNull { keys!!.optJSONObject(it) }.firstOrNull { it.optInt("pos", -1) == k.pos }?.optJSONObject("action")
            // Si el editor la ha cambiado mientras tanto, no se pisa.
            (a != null && a.toString() == was.toString()).also { if (it) a!!.put("vols", vols) }
        }
        if (err != null) return say(err)
        Ambientes.last = "$p:${k.pos}"
        main.post { refreshStates() }
        say("Guardado en «${k.label.replace('\n', ' ').ifBlank { "la tecla" }}»", "bien")
    }

    private fun showSong() { view.cover = PcData.cover; view.paused = PcData.song?.playing == false }

    private fun autoProfile(app: String) { autoPage.next(view.page, profilePage(app))?.let { view.showPage(it) } }

    private fun applyBar() {
        view.showBar = cfg().optBoolean("barra", true)
        view.swipePages = cfg().optBoolean("gesto_paginas", true)
        view.barHide = cfg().optJSONArray("barra_sin")?.let { l -> (0 until l.length()).map { l.optString(it) }.toSet() } ?: emptySet()
        view.rest = cfg().optString("reposo")
        view.restPhoto = cfg().optString("reposo_foto").takeIf { it.isNotEmpty() }?.let { Backdrop.of(JSONObject().put("foto", it).put("b", "#000000"), cfg().optJSONObject("fotos")) }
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

    private fun hideSystemBars() = hideBars(window)

    // Es la pantalla de inicio: «Atrás» no debe cerrarla (al cerrarse, Android abría otra encima).
    @Deprecated("Android < 13")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {}

    override fun onDestroy() {
        main.removeCallbacks(ticker)
        main.removeCallbacks(fastTick)
        main.removeCallbacks(usbCheck); main.removeCallbacks(backupSoon)
        try { unregisterReceiver(usbReceiver) } catch (_: Exception) {}
        editor.stop()
        super.onDestroy()
    }
}

/** Quita de la vista las barras de Android (la de arriba y la de los botones) en el panel, el editor y el chat. */
@Suppress("DEPRECATION")
fun hideBars(w: android.view.Window) {
    if (Build.VERSION.SDK_INT >= 30) {
        w.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    } else {
        w.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
    }
}
