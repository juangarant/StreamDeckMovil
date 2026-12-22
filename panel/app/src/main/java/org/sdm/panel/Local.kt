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
    fun isPhoneOnly(a: JSONObject?) = a?.optString("type") in setOf("counter", "clock", "chat", "timer", "timer_reset", "app", "system")

    // ---------------------------------------------------------------- temporizadores
    /** Cuenta atrás o cronómetro de una tecla (en memoria): tocar = empezar/pausar, mantener = reiniciar. */
    private class Tm { var running = false; var startedAt = 0L; var acc = 0L }
    private val tms = java.util.concurrent.ConcurrentHashMap<String, Tm>()
    private fun elapsed(t: Tm, now: Long) = t.acc + if (t.running) now - t.startedAt else 0L
    private fun timerToggle(id: String) {
        val t = tms.getOrPut(id) { Tm() }
        val now = System.currentTimeMillis()
        if (t.running) { t.acc += now - t.startedAt; t.running = false } else { t.startedAt = now; t.running = true }
    }
    private fun fmt(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) String.format("%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60) else String.format("%02d:%02d", s / 60, s % 60)
    }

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
        val needsHid = t in setOf("hotkey", "text", "media", "obs") || (t == "system" && a.optString("op") == "lock")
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
            "timer" -> timerToggle(keyId)
            "timer_reset" -> tms.remove(keyId)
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
            // Con SDM Escritorio (la app opcional del ordenador): al instante y sin que se vea nada.
            "app" -> AgentLink.must(JSONObject().put("t", "open").put("app", a.optString("app")))
            "url" -> AgentLink.must(JSONObject().put("t", "url").put("url", a.optString("url")))
            "command" -> throw IllegalStateException("esta tecla es antigua: cámbiala por «Aplicación» en el editor")
            "system" -> when (a.optString("op")) {
                "mic" -> AgentLink.must(JSONObject().put("t", "mic"))
                "folder" -> AgentLink.must(JSONObject().put("t", "folder").put("path", a.optString("path")))
                // Bloquear: con el teclado USB, el atajo de cada sistema (no necesita la app).
                "lock" -> HidOut.hotkey(when (system(cfg)) { "mac" -> "ctrl+cmd+q"; "linux" -> "super+l"; else -> "win+l" })
                else -> throw IllegalStateException("acción del ordenador desconocida")
            }
            "sound" -> playSound(cfg, a)
            else -> throw IllegalStateException("tipo de acción desconocido: $t")
        }
    }

    /** Sonidos: suenan en el ordenador a través de OBS (así se oyen en el directo), no en el móvil. */
    private fun playSound(cfg: JSONObject, a: JSONObject) {
        if (a.optBoolean("stop")) { // «Parar todos los sonidos»
            if (!HidOut.netUp) { AgentLink.send(JSONObject().put("t", "stop_sounds")); return }
            try { Obs.request(cfg, "StopSounds", null, true) } // también avisa a SDM Escritorio
            catch (_: Exception) { AgentLink.send(JSONObject().put("t", "stop_sounds")) }
            return
        }
        val f = a.optString("file")
        if (f.isEmpty()) throw IllegalStateException("esta tecla no tiene sonido")
        // Rutas antiguas (de SDM Hub en el ordenador): se busca el archivo con el mismo nombre en el móvil.
        val name = f.substringAfterLast('/').substringAfterLast('\\')
        val file = File(ctx.filesDir, "sonidos/$name")
        if (!file.exists()) throw IllegalStateException("no encuentro el sonido «$name» en el móvil: vuelve a elegirlo en el editor")
        // Con SDM Escritorio: por la salida de audio del ordenador (tus auriculares). Si no, por OBS.
        if (AgentLink.connected) {
            val r = AgentLink.request(JSONObject().put("t", "sound").put("file", name).put("size", file.length())
                .put("volume", a.optDouble("volume", 1.0)), 8000)
            if (r != null && !r.has("error")) return
            Diag.log("Sonido por SDM Escritorio: ${r?.optString("error") ?: "no responde"}; pruebo por OBS")
        }
        if (!HidOut.netUp) throw IllegalStateException("los sonidos suenan por OBS y la red del cable no está activa")
        try { Obs.playSound(cfg, name, a.optDouble("volume", 1.0)) }
        catch (e: Exception) { throw IllegalStateException("los sonidos suenan por OBS: ${e.message}") }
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
                    "timer" -> {
                        val a = k.action ?: continue
                        val t = tms[id]
                        val el = if (t == null) 0L else elapsed(t, now)
                        if (a.optString("mode") == "stopwatch") out[id] = KeyState(t?.running == true, null, fmt(el))
                        else {
                            val total = a.optLong("seconds", 300) * 1000
                            val rem = (total - el).coerceAtLeast(0)
                            // Al llegar a cero la tecla se ilumina (y se queda en 00:00 hasta reiniciarla manteniéndola).
                            out[id] = KeyState(t?.running == true || (t != null && rem == 0L), if (t != null && rem == 0L) "¡Tiempo!" else null, fmt(rem + 999))
                        }
                    }
                }
            }
        }
        return out
    }
}
