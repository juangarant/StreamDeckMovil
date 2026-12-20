package org.sdm.panel

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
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
    /** Qué está haciendo: "" (nada), "buscando", "descargando", "instalando" o un error. */
    @Volatile var state = ""
        private set
    @Volatile private var busy = false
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
        if (busy || (!manual && System.currentTimeMillis() - lastCheck < 30 * 60_000)) return
        busy = true
        lastCheck = System.currentTimeMillis()
        state = "buscando"
        thread(name = "sdm-update") {
            try {
                val v = withWifi(ctx) { get(BASE + "version.txt").toString(Charsets.UTF_8).trim().toLong() }
                latest = v
                state = ""
                Diag.log("Actualizaciones: publicada $v, instalada ${installed(ctx)}")
                if (v > installed(ctx)) onAvailable?.invoke(v)
            } catch (e: Exception) {
                state = e.message ?: e.toString()
                Diag.log("Actualizaciones: $state")
                if (state.startsWith("sin internet")) onNoWifi?.invoke()
            } finally { busy = false }
        }
    }

    /** Descarga la última versión y la instala (la app se cierra y vuelve a abrirse sola). */
    fun install(ctx: Context) {
        if (busy) return
        busy = true
        state = "descargando"
        thread(name = "sdm-update") {
            try {
                val f = File(ctx.cacheDir, "sdm-update.apk")
                withWifi(ctx) { f.writeBytes(get(BASE + "sdm-panel.apk")) }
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
                Thread.sleep(90_000)
                // Si seguimos vivos, algo falló.
                throw IllegalStateException("no se pudo instalar: " + su("cat $APK.log 2>/dev/null").trim())
            } catch (e: Exception) {
                state = e.message ?: e.toString()
                Diag.log("Actualizaciones: $state")
            } finally { busy = false }
        }
    }

    /**
     * Guarda una red wifi en Android (como si la añadieras en Ajustes) y busca actualización con ella.
     * La contraseña no se guarda en la configuración de SDM: solo la guarda Android.
     */
    fun addWifi(ctx: Context, ssid: String, pass: String, security: String = "") {
        if (busy || ssid.isBlank()) return
        busy = true
        state = "conectando al wifi"
        thread(name = "sdm-wifi") {
            val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val wasOn = wifi.isWifiEnabled
            try {
                if (!wasOn) { su("svc wifi enable"); Thread.sleep(3000) }
                val q = { t: String -> "'" + t.replace("'", "'\\''") + "'" }
                val out = su("cmd wifi connect-network ${q(ssid)} " + (if (pass.isEmpty()) "open" else (if (security == "wpa3") "wpa3" else "wpa2") + " ${q(pass)}") + " 2>&1")
                Diag.log("Wifi guardado (${ssid}): ${out.trim()}")
                Thread.sleep(8000)
                state = ""
            } catch (e: Exception) {
                state = e.message ?: e.toString()
            } finally {
                if (!wasOn) su("svc wifi disable")
                busy = false
            }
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
        val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val wasOn = wifi.isWifiEnabled
        try {
            if (!wasOn) {
                su("svc wifi enable")
                // Espera a que el wifi esté encendido de verdad (si no, la búsqueda sale vacía).
                for (i in 0 until 20) { if (wifi.isWifiEnabled) break; Thread.sleep(500) }
                Thread.sleep(1500)
            }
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
            if (!wasOn) su("svc wifi disable")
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

    /** Enciende el wifi si estaba apagado, espera a tener internet, hace [block] y lo deja como estaba. */
    private fun <T> withWifi(ctx: Context, block: () -> T): T {
        val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val wasOn = wifi.isWifiEnabled
        if (!wasOn) su("svc wifi enable")
        try {
            var last: Exception? = null
            // Hasta ~45 s: encender el wifi, conectarse a la red guardada y obtener dirección.
            repeat(15) {
                try { return block() } catch (e: Exception) { last = e; Thread.sleep(3000) }
            }
            throw IllegalStateException(
                if (!wifi.isWifiEnabled) "no se pudo encender el wifi"
                else "sin internet por wifi. ¿Hay una red guardada? Ajustes de Android: mantén ⚙︎ Editar 3 s (${last?.message})")
        } finally {
            if (!wasOn) su("svc wifi disable")
        }
    }

    private fun get(url: String): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 30000
        c.instanceFollowRedirects = true
        try {
            if (c.responseCode != 200) throw IllegalStateException("GitHub respondió ${c.responseCode}")
            return c.inputStream.use { it.readBytes() }
        } finally { c.disconnect() }
    }

    private fun su(cmd: String): String {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        return out
    }
}
