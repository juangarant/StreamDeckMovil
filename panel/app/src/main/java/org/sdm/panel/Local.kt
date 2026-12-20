package org.sdm.panel

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Acciones que el móvil ejecuta él solo, sin programa en el ordenador:
 * atajos, texto y multimedia por el teclado USB; OBS mediante sus atajos de teclado; contador y reloj.
 */
class Local(private val ctx: Context) {
    private val pool = Executors.newSingleThreadExecutor()
    private val countersFile = File(ctx.filesDir, "contadores.json")
    private val counters: JSONObject = try { JSONObject(countersFile.readText()) } catch (_: Exception) { JSONObject() }
    /** Último error para mostrarlo en el editor («Probar»). */
    @Volatile var lastError: String? = null

    /** El contador y el reloj siempre los lleva el móvil (también con SDM Hub conectado). */
    fun isPhoneOnly(a: JSONObject?) = a?.optString("type") in setOf("counter", "clock", "chat")

    fun counter(id: String) = counters.optInt(id, 0)

    @Synchronized fun setCounter(id: String, value: Int) {
        counters.put(id, value)
        try { countersFile.writeText(counters.toString()) } catch (_: Exception) {}
    }

    /** phase: "down" al tocar, "up" al soltar (teclas de «mantener pulsado»). Se ejecuta en orden, en segundo plano. */
    fun run(a: JSONObject, cfg: JSONObject, phase: String, keyId: String, done: ((String?) -> Unit)? = null) {
        pool.execute {
            if (phase == "down") Diag.log("Tecla $keyId: $a")
            lastError = try { exec(a, cfg, phase, keyId); null } catch (e: Exception) { e.message ?: e.toString() }
            lastError?.let { Diag.log("Error en la tecla $keyId: $it") }
            done?.invoke(lastError)
        }
    }

    /** "auto" (o sin elegir) = lo que se ha detectado al enchufar. */
    fun system(cfg: JSONObject): String = when (val o = cfg.optString("ordenador")) {
        "mac", "windows", "linux" -> o
        else -> HostDetect.host
    }
    private fun isMac(cfg: JSONObject) = system(cfg) == "mac"

    private fun exec(a: JSONObject, cfg: JSONObject, phase: String, keyId: String) {
        HidOut.mac = isMac(cfg)
        val t = a.optString("type")
        val hold = a.optBoolean("hold") || a.optBoolean("ptt")
        if (phase == "up" && !hold) return
        val needsHid = t in setOf("hotkey", "text", "media", "obs", "url", "command")
        if (needsHid && !HidOut.ready) {
            HidOut.start(ctx)
            throw IllegalStateException("teclado USB no activo (${HidOut.problem})")
        }
        when (t) {
            "hotkey" -> {
                val combo = if (HidOut.mac && a.optString("mac").isNotEmpty()) a.optString("mac") else a.optString("keys")
                if (a.optBoolean("hold")) HidOut.hold(combo, phase == "down") else HidOut.hotkey(combo)
            }
            "text" -> HidOut.text(a.optString("text"))
            "media" -> HidOut.media(a.optString("key"))
            "obs" -> {
                // Primero, directo a OBS por la red del cable. Si OBS no contesta, con su atajo de teclado.
                if (HidOut.netUp) {
                    try {
                        val req = a.optString("request")
                        val data = a.optJSONObject("data")
                        if (a.optBoolean("ptt") && req == "ToggleInputMute") {
                            Obs.request(cfg, "SetInputMute", JSONObject().put("inputName", data?.optString("inputName").orEmpty())
                                .put("inputMuted", phase == "up"), quick = true)
                        } else Obs.request(cfg, req, data, quick = true)
                        Obs.poke()
                        return
                    } catch (e: Obs.ObsError) {
                        throw IllegalStateException(e.message)
                    } catch (e: Exception) {
                        if (a.optString("hotkey").isEmpty()) throw IllegalStateException(e.message)
                    }
                }
                val combo = a.optString("hotkey")
                if (combo.isEmpty()) throw IllegalStateException("esta tecla de OBS no tiene atajo asignado (ábrela en el editor)")
                if (a.optBoolean("ptt")) HidOut.hold(combo, phase == "down") else HidOut.hotkey(combo)
            }
            "counter" -> setCounter(keyId, counter(keyId) + a.optInt("step", 1))
            "multi" -> {
                val steps = a.optJSONArray("actions") ?: return
                for (i in 0 until steps.length()) {
                    val st = steps.optJSONObject(i) ?: continue
                    if (st.optString("type") == "wait") { Thread.sleep(st.optLong("ms", 500)); continue }
                    exec(st, cfg, "down", keyId)
                    Thread.sleep(a.optLong("delay_ms", 50))
                }
            }
            "clock", "folder", "page", "chat", "" -> {}
            "url" -> openOnPc(cfg, a.optString("url").trim(), url = true)
            "command" -> openOnPc(cfg, a.optString("command").trim(), url = false)
            "sound" -> playSound(a)
            else -> throw IllegalStateException("tipo de acción desconocido: $t")
        }
    }

    /**
     * Abrir una web o un programa en el ordenador sin instalar nada: el móvil escribe, como un teclado,
     * en el cuadro «Ejecutar» de cada sistema (Win+R en Windows, Spotlight en Mac, Alt+F2 en Linux).
     */
    private fun openOnPc(cfg: JSONObject, target: String, url: Boolean) {
        if (target.isEmpty()) throw IllegalStateException(if (url) "esta tecla no tiene dirección" else "esta tecla no tiene programa")
        val t = if (url && !Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(target)) "https://$target" else target
        when (system(cfg)) {
            "mac" -> {
                // En Spotlight vale el nombre de la app o la dirección web («open -a App» → «App»).
                val what = if (url) t else t.removePrefix("open -a ").trim().trim('"')
                HidOut.hotkey("cmd+space"); HidOut.pause(450)
                HidOut.text(what); HidOut.pause(800)
                HidOut.hotkey("enter")
            }
            "linux" -> {
                HidOut.hotkey("alt+f2"); HidOut.pause(600)
                HidOut.text(if (url) "xdg-open $t" else t); HidOut.pause(150)
                HidOut.hotkey("enter")
            }
            else -> { // Windows (y si aún no se sabe)
                HidOut.hotkey("win+r"); HidOut.pause(500)
                HidOut.text(t); HidOut.pause(150)
                HidOut.hotkey("enter")
            }
        }
    }

    // Sonidos: por el altavoz del móvil. Al volver a pulsar la misma tecla, el sonido empieza de nuevo.
    private val players = HashMap<String, android.media.MediaPlayer>()

    private fun playSound(a: JSONObject) {
        val f = a.optString("file")
        if (f.isEmpty()) throw IllegalStateException("esta tecla no tiene sonido")
        // Rutas antiguas (de SDM Hub en el ordenador): se busca el archivo con el mismo nombre en el móvil.
        val file = File(ctx.filesDir, "sonidos/" + f.substringAfterLast('/').substringAfterLast('\\'))
        if (!file.exists()) throw IllegalStateException("no encuentro el sonido «${file.name}» en el móvil: vuelve a elegirlo en el editor")
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        main.post {
            synchronized(players) {
                players.remove(f)?.let { try { it.stop(); it.release() } catch (_: Exception) {} }
                val mp = android.media.MediaPlayer()
                try {
                    mp.setAudioAttributes(android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    mp.setDataSource(file.absolutePath)
                    val vol = a.optDouble("volume", 1.0).toFloat().coerceIn(0f, 1f)
                    mp.setVolume(vol, vol)
                    mp.setOnCompletionListener { synchronized(players) { if (players[f] === it) players.remove(f) }; it.release() }
                    mp.prepare(); mp.start()
                    players[f] = mp
                } catch (e: Exception) { Diag.log("Sonido: ${e.message}"); mp.release() }
            }
        }
    }

    /** Estados que calcula el móvil: el número del contador y la hora del reloj. */
    fun states(deck: Deck): Map<String, KeyState> {
        val out = HashMap<String, KeyState>(Obs.states)
        val now = System.currentTimeMillis()
        for ((id, t) in Obs.timers) out[id] = KeyState(true, t.label(now), null)
        val hhmm = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        deck.pages.forEachIndexed { pi, p ->
            for (k in p.keys) {
                val id = "$pi:${k.pos}"
                when (k.action?.optString("type")) {
                    "counter" -> out[id] = KeyState(false, null, counter(id).toString())
                    "clock" -> out[id] = KeyState(false, null, hhmm)
                }
            }
        }
        return out
    }
}
