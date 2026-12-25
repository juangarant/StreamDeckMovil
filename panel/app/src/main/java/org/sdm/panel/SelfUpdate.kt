package org.sdm.panel

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Actualizaciones sin ordenador: el móvil enciende el wifi (una red guardada una vez en Ajustes de Android),
 * mira en GitHub si hay versión nueva y vuelve a apagarlo. Para instalar usa root (pm install), sin preguntas.
 * Se comprueba al enchufarlo a un ordenador, al arrancar y cada 6 horas.
 */
object SelfUpdate {
    private const val BASE = "https://github.com/juangarant/StreamDeckMovil/releases/download/panel-dev/"
    private const val APK = "/data/local/tmp/sdm-update.apk"

    /** Última versión publicada (0 = no se sabe). */
    @Volatile var latest = 0L
        private set
    /**
     * Qué está haciendo: "" (nada), "encendiendo el wifi", "conectando al wifi", "buscando",
     * "descargando 40 %", "instalando" o un error. El editor y el aviso de la pantalla lo muestran tal cual.
     */
    @Volatile var state = ""
        private set
    /** Buscando o instalando: una cosa a la vez. */
    private val busy = AtomicBoolean()
    private val installing = AtomicBoolean()
    @Volatile private var lastCheck = 0L
    /** Se llama (en otro hilo) cuando hay una versión más nueva que la instalada. */
    var onAvailable: ((Long) -> Unit)? = null
    /** Se llama si no se pudo buscar porque no hay red wifi guardada o no conecta. */
    var onNoWifi: (() -> Unit)? = null

    fun installed(ctx: Context): Long {
        val i = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) i.longVersionCode else i.versionCode.toLong()
    }

    /** Busca versión nueva. Las automáticas, como mucho una vez cada 30 min. */
    fun check(ctx: Context, manual: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!manual && lastCheck != 0L && now - lastCheck < 30 * 60_000) return
        if (!busy.compareAndSet(false, true)) return
        lastCheck = now
        state = "buscando"
        thread(name = "sdm-update") {
            try {
                val v = withWifi(ctx, "buscando") { get(BASE + "version.txt").toString(Charsets.UTF_8).trim().toLong() }
                latest = v
                state = ""
                Diag.log("Actualizaciones: publicada $v, instalada ${installed(ctx)}")
                // Si hay versión nueva, el wifi se queda encendido un rato por si se instala ya.
                if (v > installed(ctx)) onAvailable?.invoke(v)
            } catch (e: Exception) {
                state = e.message ?: e.toString()
                Diag.log("Actualizaciones: $state")
                if (state.startsWith("sin internet") || state.startsWith("sin red")) onNoWifi?.invoke()
            } finally { busy.set(false) }
        }
    }

    /** Descarga la última versión y la instala (la app se cierra y vuelve a abrirse sola). */
    fun install(ctx: Context) {
        if (!installing.compareAndSet(false, true)) return
        state = "preparando"
        thread(name = "sdm-update") {
            waitTurn() // puede estar buscando versiones en ese momento
            try {
                state = "preparando"
                val f = File(ctx.cacheDir, "sdm-update.apk")
                withWifi(ctx, "descargando") {
                    f.writeBytes(get(BASE + "sdm-panel.apk") { pct -> state = "descargando $pct %" })
                }
                val info = ctx.packageManager.getPackageArchiveInfo(f.absolutePath, 0)
                    ?: throw IllegalStateException("la descarga no es una app válida")
                val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
                if (info.packageName != ctx.packageName) throw IllegalStateException("la descarga no es SDM Panel")
                if (code <= installed(ctx)) throw IllegalStateException("ya tienes la última versión")
                state = "instalando"
                Diag.log("Actualizaciones: instalando $code")
                // En segundo plano y fuera de la app: al instalar, Android cierra la app.
                su("cp '${f.absolutePath}' $APK && chmod 644 $APK && " +
                    "(nohup sh -c 'pm install -r $APK > $APK.log 2>&1; rm -f $APK' > /dev/null 2>&1 &)")
                // pm install tarda unos segundos; si en 60 s la app sigue viva, algo falló.
                Thread.sleep(60_000)
                // Si seguimos vivos, algo falló.
                throw IllegalStateException("no se pudo instalar: " + su("cat $APK.log 2>/dev/null").trim())
            } catch (e: Exception) {
                state = e.message ?: e.toString()
                Diag.log("Actualizaciones: $state")
            } finally { busy.set(false); installing.set(false) }
        }
    }

    /** Espera a que termine lo que se esté haciendo y ocupa su sitio. */
    private fun waitTurn() { while (!busy.compareAndSet(false, true)) Thread.sleep(200) }

    /**
     * Guarda una red wifi en Android (como si la añadieras en Ajustes) y busca actualización con ella.
     * La contraseña no se guarda en la configuración de SDM: solo la guarda Android.
     */
    fun addWifi(ctx: Context, ssid: String, pass: String, security: String = "") {
        if (ssid.isBlank()) return
        state = "conectando al wifi"
        thread(name = "sdm-wifi") {
            try {
                acquireWifi(ctx)
                val q = { t: String -> "'" + t.replace("'", "'\\''") + "'" }
                val out = su("cmd wifi connect-network ${q(ssid)} " + (if (pass.isEmpty()) "open" else (if (security == "wpa3") "wpa3" else "wpa2") + " ${q(pass)}") + " 2>&1")
                Diag.log("Wifi guardado (${ssid}): ${out.trim()}")
                state = ""
            } catch (e: Exception) {
                state = e.message ?: e.toString()
            } finally {
                releaseWifi()
            }
            // Si estaba buscando sin red (hasta 40 s), se deja que acabe: su error ya no vale.
            waitTurn()
            busy.set(false)
            check(ctx, manual = true)
        }
    }

    /** Redes wifi guardadas en Android (nombres). */
    fun savedWifi(): List<String> = su("cmd wifi list-networks 2>/dev/null").lines().drop(1).mapNotNull { l ->
        val t = l.trim().split(Regex("\\s+"))
        if (t.size >= 3 && t[0].all { it.isDigit() }) t.subList(1, t.size - 1).joinToString(" ") else null
    }

    /**
     * Busca las redes wifi cercanas (enciende el wifi unos segundos si estaba apagado).
     * {"networks":[{"ssid","signal" 0-4,"security" open|wpa2|wpa3|eap}], "saved":[...]}
     */
    fun scan(ctx: Context): JSONObject {
        try {
            acquireWifi(ctx, report = false)
            val best = HashMap<String, Pair<Int, String>>()
            var raw = ""
            for (attempt in 0 until 3) {
                su("cmd wifi start-scan")
                Thread.sleep(4000)
                raw = su("cmd wifi list-scan-results 2>&1")
                parseScan(raw, best)
                if (best.isNotEmpty()) break
            }
            if (best.isEmpty()) Diag.log("Wifi: búsqueda sin redes. Salida:\n" + raw.take(1500))
            val arr = JSONArray()
            best.entries.sortedByDescending { it.value.first }.forEach { (ssid, v) ->
                val bars = when { v.first >= -55 -> 4; v.first >= -67 -> 3; v.first >= -78 -> 2; else -> 1 }
                arr.put(JSONObject().put("ssid", ssid).put("signal", bars).put("security", v.second))
            }
            return JSONObject().put("networks", arr).put("saved", JSONArray(savedWifi()))
        } finally {
            releaseWifi()
        }
    }

    /** Lee la salida de `cmd wifi list-scan-results` (BSSID, frecuencia, RSSI, edad, SSID, etiquetas). */
    private fun parseScan(raw: String, best: HashMap<String, Pair<Int, String>>) {
        val mac = Regex("^([0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}$")
        for (l in raw.lines()) {
            val t = l.trim().split(Regex("\\s+"))
            if (t.size < 5 || !mac.matches(t[0])) continue
            // Android 16 la escribe como «-70(0:-70)»: vale el primer número.
            val rssi = Regex("^-?\\d+").find(t[2])?.value?.toIntOrNull() ?: continue
            val flagStart = t.indexOfFirst { it.startsWith("[") }.let { if (it < 4) t.size else it }
            val flags = t.subList(flagStart, t.size).joinToString("")
            val ssid = t.subList(4, flagStart).joinToString(" ").removeSurrounding("\"")
            if (ssid.isBlank()) continue
            val sec = when {
                flags.contains("EAP") -> "eap"
                flags.contains("PSK") || flags.contains("WEP") -> "wpa2"
                flags.contains("SAE") -> "wpa3"
                else -> "open"
            }
            if ((best[ssid]?.first ?: -999) < rssi) best[ssid] = rssi to sec
        }
    }

    // ------------------------------------------------------------------ wifi compartido
    // Varias tareas pueden usar el wifi a la vez (buscar redes, buscar versión, descargar): se cuenta
    // quién lo usa y solo se apaga cuando ya nadie lo usa, y solo si lo encendimos nosotros.
    private val wifiLock = Object()
    private var wifiUsers = 0
    private var offToken = 0
    /**
     * Lo encendimos nosotros. Se apunta en un archivo: al instalar una versión, Android cierra la app con el wifi
     * encendido, y la nueva tiene que saber que le toca apagarlo (si no, se quedaría encendido para siempre).
     */
    private var weTurnedOn: Boolean
        get() = try { mark!!.readText() == "1" } catch (_: Exception) { false }
        set(v) { try { mark?.writeText(if (v) "1" else "0") } catch (_: Exception) {} }
    private val mark get() = appCtx?.let { File(it.filesDir, "wifi_encendido") }

    private var appCtx: Context? = null
    private fun wm(ctx: Context): WifiManager {
        appCtx = ctx.applicationContext
        return ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    }

    /** Enciende el wifi (si estaba apagado) y espera hasta 15 s a que esté encendido. */
    @Suppress("DEPRECATION")
    private fun acquireWifi(ctx: Context, report: Boolean = true) {
        val wifi = wm(ctx)
        var turnOn = false
        synchronized(wifiLock) {
            wifiUsers++
            offToken++
            if (!wifi.isWifiEnabled) { turnOn = true; weTurnedOn = true }
            // Las versiones que no lo apuntaban lo dejaban encendido al actualizarse: la primera vez, se apaga.
            else if (mark?.exists() == false) weTurnedOn = ctx.packageManager.getPackageInfo(ctx.packageName, 0).let { it.lastUpdateTime > it.firstInstallTime }
        }
        if (!turnOn) return
        // Buscar redes (report = false) no cambia el estado de las actualizaciones que ve el usuario.
        if (report) state = "encendiendo el wifi"
        Diag.log("Wifi: encendiendo")
        // Como propietaria del dispositivo, la app puede encenderlo directamente; si no, con root.
        val direct = try { wifi.setWifiEnabled(true) } catch (_: Exception) { false }
        if (!direct) try { su("svc wifi enable", 10) } catch (e: Exception) { Diag.log("Wifi: ${e.message}") }
        for (i in 0 until 60) { if (wifi.isWifiEnabled) { Diag.log("Wifi: encendido"); return }; Thread.sleep(250) }
        Diag.log("Wifi: no se encendió (estado ${wifi.wifiState})")
        throw IllegalStateException("no se pudo encender el wifi")
    }

    /**
     * Para el chat de Twitch: mantiene el wifi encendido y espera (hasta 40 s) a que conecte.
     * Devuelve la red wifi o null. Cada llamada necesita su [releaseHold].
     */
    fun holdWifi(ctx: Context): android.net.Network? {
        try { acquireWifi(ctx, report = false) } catch (_: Exception) { return null }
        var waited = 0
        while (wifiNet(ctx) == null && waited < 40_000) { Thread.sleep(500); waited += 500 }
        return wifiNet(ctx)
    }

    fun releaseHold() = releaseWifi()

    /** Deja de usar el wifi; si nadie más lo usa, se apaga tras [lingerMs] (si lo encendimos nosotros). */
    private fun releaseWifi(lingerMs: Long = 5_000) {
        val token: Int
        synchronized(wifiLock) {
            wifiUsers = maxOf(0, wifiUsers - 1)
            if (wifiUsers > 0 || !weTurnedOn) return
            token = ++offToken
        }
        thread(isDaemon = true) {
            Thread.sleep(lingerMs)
            synchronized(wifiLock) {
                if (offToken != token || wifiUsers != 0 || !weTurnedOn) return@thread
                weTurnedOn = false
            }
            Diag.log("Wifi: apagando")
            @Suppress("DEPRECATION")
            val direct = try { wm(appCtx ?: return@thread).setWifiEnabled(false) } catch (_: Exception) { false }
            if (!direct) try { su("svc wifi disable", 10) } catch (_: Exception) {}
        }
    }

    /**
     * ¿Está el wifi conectado a una red? No se espera a que Android dé el internet por «comprobado»
     * (esa prueba a veces tarda más de 30 s o no se hace): se intenta la descarga directamente.
     */
    /** Red wifi conectada (aunque Android aún no la haya dado por «comprobada»), o null. */
    @Suppress("DEPRECATION")
    internal fun wifiNet(ctx: Context): android.net.Network? {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        for (n in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return n
        }
        return null
    }
    private fun online(ctx: Context) = wifiNet(ctx) != null

    /**
     * Enciende el wifi, espera a tener internet (hasta 30 s, mirándolo cada medio segundo), hace [block]
     * y suelta el wifi. Si hay versión nueva lo deja encendido 2 minutos, por si se instala enseguida.
     */
    private fun <T> withWifi(ctx: Context, doing: String, block: () -> T): T {
        var linger = 5_000L
        try {
            acquireWifi(ctx)
            if (!online(ctx)) {
                state = "conectando al wifi"
                var waited = 0
                while (!online(ctx) && waited < 40_000) { Thread.sleep(500); waited += 500 }
                if (!online(ctx)) {
                    throw IllegalStateException(if (SelfUpdate.savedWifi().isEmpty()) "sin red wifi guardada: elige tu red en Editar → Ajustes → Actualizaciones"
                        else "sin internet por wifi: comprueba la red en Editar → Ajustes → Actualizaciones")
                }
            }
            state = doing
            net = wifiNet(ctx)
            var last: Exception? = null
            // Recién conectado, las primeras peticiones pueden fallar unos segundos: se reintenta.
            repeat(10) {
                try {
                    val r = block()
                    if (doing == "buscando" && r is Long && r > installed(ctx)) linger = 120_000
                    return r
                } catch (e: Exception) { last = e; Thread.sleep(3000); net = wifiNet(ctx) ?: net }
            }
            throw IllegalStateException("sin conexión con GitHub (${last?.message})")
        } finally {
            releaseWifi(linger)
        }
    }

    /**
     * Las descargas van siempre por el wifi (y con su DNS): mientras Android no lo da por «comprobado»,
     * no es la red principal y una conexión normal no sabría encontrar github.com.
     */
    @Volatile private var net: android.net.Network? = null

    private fun get(url: String, progress: ((Int) -> Unit)? = null): ByteArray {
        val n = net
        val c = (if (n != null) n.openConnection(URL(url)) else URL(url).openConnection()) as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 20000
        c.instanceFollowRedirects = true
        try {
            if (c.responseCode != 200) throw IllegalStateException("GitHub respondió ${c.responseCode}")
            val total = c.contentLengthLong
            val out = java.io.ByteArrayOutputStream(if (total > 0) total.toInt() else 1 shl 20)
            val buf = ByteArray(32 * 1024)
            var lastPct = -1
            c.inputStream.use { inp ->
                while (true) {
                    val n = inp.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (progress != null && total > 0) {
                        val pct = (out.size() * 100L / total).toInt()
                        if (pct != lastPct) { lastPct = pct; progress(pct) }
                    }
                }
            }
            return out.toByteArray()
        } finally { c.disconnect() }
    }

    /** Ejecuta con root; si no responde en [timeoutS] segundos, se corta (antes podía quedarse colgado). */
    private fun su(cmd: String, timeoutS: Long = 20): String {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        val out = StringBuilder()
        val reader = thread(isDaemon = true) { try { out.append(p.inputStream.bufferedReader().readText()) } catch (_: Exception) {} }
        if (!p.waitFor(timeoutS, java.util.concurrent.TimeUnit.SECONDS)) {
            p.destroyForcibly()
            Diag.log("Root no respondió en $timeoutS s: ${cmd.split(' ').take(3).joinToString(" ")}…") // sin el resto: puede llevar la clave del wifi
            throw IllegalStateException("el permiso de root no respondió")
        }
        reader.join(1000)
        return out.toString()
    }
}
