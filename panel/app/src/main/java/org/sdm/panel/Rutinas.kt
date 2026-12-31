package org.sdm.panel

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Las rutinas del directo: lo que se hace siempre al empezar, al levantarse un momento y al terminar, con un toque.
 *
 * - «Empezar directo»: cierra (o abre) el micro, pone los volúmenes y la escena de inicio y, cuando ya está todo, empieza a emitir.
 * - «Ahora vuelvo»: cambia de escena y cierra el micro. Al tocarla otra vez, todo vuelve a como estaba.
 * - «Terminar directo»: pone la escena final, espera, baja la música y corta. Mientras espera, otro toque lo deja como estaba.
 */
object Rutinas {
    /** Algo que hay que decir y que no es la respuesta de ninguna tecla. */
    var onDone: ((String) -> Unit)? = null
    /** Ha cambiado cómo se ven sus teclas. */
    var onChange: (() -> Unit)? = null
    /** Lo que tarda en bajar la música. */
    private const val FADE = 3000L

    private class Ending { @Volatile var until = 0L; @Volatile var stop = false; val wake = Object() }
    @Volatile private var ending: Ending? = null
    /** «empezar» o «terminar», mientras se hace. */
    @Volatile private var doing = ""
    /** Ya se le ha dicho a OBS que corte. */
    @Volatile private var cutting = false
    /** La escena en la que se ha empezado con el micro cerrado: mientras siga puesta, es a propósito. */
    @Volatile private var intro: String? = null

    /** ¿Se está cortando el directo, y aún se puede dejar? Entonces basta un toque: no hay nada que confirmar. */
    val cancellable get() = ending != null
    /** El micro está cerrado a propósito: no hay que avisar. [scene]: la que se ve ahora. */
    fun quiet(scene: () -> String): Boolean {
        if (doing == "terminar") return true
        val at = intro ?: return false
        return (scene() == at).also { if (!it) intro = null }
    }

    fun run(cfg: JSONObject, a: JSONObject) = when (a.optString("op")) {
        "empezar" -> start(cfg, a)
        "vuelvo" -> {
            if (Obs.panicking) throw IllegalStateException(PANIC)
            if (doing.isNotEmpty()) throw IllegalStateException(BUSY)
            try { Obs.leave(cfg, a.optString("scene")) } finally { changed() }
        }
        "terminar" -> { val e = ending; if (e != null) synchronized(e.wake) { e.stop = true; e.wake.notifyAll() } else end(cfg, a) }
        else -> throw IllegalStateException("rutina desconocida")
    }
    private const val PANIC = "está puesta la emergencia: quítala primero"
    private const val BUSY = "espera un momento: el directo está empezando o terminando"

    private fun changed() { Obs.poke(); onChange?.invoke() }
    private fun live(cfg: JSONObject) = Obs.request(cfg, "GetStreamStatus").optBoolean("outputActive")
    private inline fun alone(what: String, f: () -> Unit) {
        synchronized(this) { if (doing.isNotEmpty()) throw IllegalStateException(BUSY); doing = what }
        try { f() } finally { doing = ""; changed() }
    }

    // ---------------------------------------------------------------- empezar

    private fun start(cfg: JSONObject, a: JSONObject): Unit = alone("empezar") {
        if (Obs.panicking) throw IllegalStateException(PANIC)
        if (live(cfg)) throw IllegalStateException("ya estás en directo")
        changed()
        val wrong = ArrayList<String>(); val mic = a.optString("mic", "off")
        // Lo que no puede fallar: que salga el micro sin querer, o lo que hubiera en la pantalla. Si falla, no se emite.
        val shown = try {
            Obs.returned(cfg)
            if (mic == "off") for (m in Obs.mics(cfg)) Obs.request(cfg, "SetInputMute", JSONObject().put("inputName", m).put("inputMuted", true))
            if (Ambientes.programs(a.optJSONArray("vols")).isNotEmpty()) try { Ambientes.apply(cfg, a.optJSONArray("vols")) } catch (e: Exception) { wrong.add("los volúmenes no se han puesto: ${e.message}") }
            scene(cfg, a.optString("scene")).also { if (Obs.panicking) throw IllegalStateException(PANIC) } // la han tocado mientras tanto
        } catch (e: Exception) { throw IllegalStateException("no se ha empezado el directo: ${e.message}") }
        if (mic == "on") try { open(cfg, a.optString("mic_name")) } catch (e: Exception) { wrong.add("el micro sigue cerrado: ${e.message}") }
        intro = shown.takeIf { mic == "off" }
        Obs.request(cfg, "StartStream")
        if (wrong.isNotEmpty()) throw IllegalStateException("el directo empieza, pero " + wrong.joinToString("; "))
    }

    /** Pone la escena y espera a que acabe la transición, también la de otra tecla: si no, se vería un instante lo que había antes. Devuelve la que se ve. */
    private fun scene(cfg: JSONObject, name: String): String {
        val now = Obs.request(cfg, "GetCurrentProgramScene").optString("currentProgramSceneName"); val to = name.ifEmpty { now }
        if (to != now) { Obs.request(cfg, "SetCurrentProgramScene", JSONObject().put("sceneName", to)); Thread.sleep(100) }
        fun moving() = try { Obs.request(cfg, "GetCurrentSceneTransitionCursor").optDouble("transitionCursor", 1.0) < 1.0 } catch (_: Obs.ObsError) { if (to != now) Thread.sleep(500); false }
        val end = SystemClock.elapsedRealtime() + 6000
        while (SystemClock.elapsedRealtime() < end && moving()) Thread.sleep(100)
        return to
    }

    /** El micro elegido o, si no se ha elegido, el primero: es el de Ajustes → Audio. */
    private fun open(cfg: JSONObject, name: String) {
        val m = name.ifEmpty { Obs.mics(cfg).firstOrNull() ?: throw IllegalStateException("OBS no tiene ninguno") }
        Obs.request(cfg, "SetInputMute", JSONObject().put("inputName", m).put("inputMuted", false))
    }

    // ---------------------------------------------------------------- terminar

    private fun end(cfg: JSONObject, a: JSONObject): Unit = alone("terminar") {
        if (!live(cfg)) throw IllegalStateException("no estás en directo")
        fun now() = SystemClock.elapsedRealtime()
        val e = Ending(); val wrong = ArrayList<String>()
        // La música: cómo está, para bajarla y dejarla luego igual. Que falte no impide cortar.
        var music = JSONArray(); var lowered = false
        fun hear() = try { music = Ambientes.sounding(a.optJSONArray("apps")); Ambientes.programs(music).any { !it.optBoolean("muted") } } catch (x: Exception) { wrong.add("no se ha podido bajar la música (${x.message})"); false }
        fun loud() { if (lowered) try { Ambientes.apply(cfg, music) } catch (x: Exception) { wrong.add("la música no ha vuelto a su volumen (${x.message})") } }
        val fade = if (hear()) FADE else 0L
        val not = ArrayList<String>(); val was = Obs.goodbye(cfg, a.optString("scene"), a.optString("mic", "off") == "off", not)
        if (not.isNotEmpty()) Obs.onTrouble?.invoke("OBS no ha podido ${not.joinToString(", ")}") // se dice ya: aún se puede dejar
        e.until = now() + (a.optInt("wait", 10).coerceIn(0, 600) * 1000L).coerceAtLeast(fade)
        ending = e; changed()
        fun rest(ms: Long) = synchronized(e.wake) { if (!e.stop && ms > 0) e.wake.wait(ms) }
        var seen = now(); var on = true
        try {
            while (!e.stop && on && now() < e.until) {
                val left = e.until - now()
                if (left > fade) {
                    rest(minOf(left - fade, 250))
                    if (now() - seen > 1000) { seen = now(); on = try { live(cfg) } catch (_: Exception) { true } } // lo han cortado en OBS
                    continue
                }
                if (!lowered && !hear()) { rest(left); break }
                lowered = true
                try { Ambientes.apply(cfg, music, left.toDouble() / fade) } catch (x: Exception) { wrong.add("no se ha podido bajar la música (${x.message})"); rest(left); break }
                rest(minOf(e.until - now(), 200))
            }
            cutting = !e.stop
        } finally { ending = null }
        try {
            if (e.stop) { loud(); Obs.undo(cfg, was, true); onDone?.invoke("Sigues en directo"); return@alone }
            changed()
            if (on) try { Obs.request(cfg, "StopStream") } catch (x: Exception) {
                if ((x as? Obs.ObsError)?.code != 501) { loud(); throw IllegalStateException("no se ha podido cortar el directo: ${x.message}") } // 501: ya estaba cortado
            }
            // Hasta que no se ha cortado de verdad, ni se abre el micro ni vuelve la música.
            if (over(cfg, 15) == false) { Obs.onTrouble?.invoke("OBS todavía no ha cortado el directo: míralo en el ordenador"); over(cfg, 900) }
            val off = over(cfg, 0)
            loud()
            if (off != true) throw IllegalStateException("mira en OBS si se ha cortado el directo: el micro sigue cerrado")
            try { Obs.undo(cfg, was, false); Obs.returned(cfg) } catch (x: Exception) { wrong.add(x.message ?: "el micro sigue cerrado") }
            intro = null
            if (wrong.isNotEmpty()) throw IllegalStateException("directo terminado, pero " + wrong.joinToString("; "))
        } finally { cutting = false }
    }

    /** ¿Se ha cortado ya? Espera como mucho [seconds]. null: OBS lleva un rato sin contestar, y no se sabe. */
    private fun over(cfg: JSONObject, seconds: Int): Boolean? {
        val end = SystemClock.elapsedRealtime() + seconds * 1000L; var heard = SystemClock.elapsedRealtime()
        while (true) {
            try { if (!live(cfg)) return true; heard = SystemClock.elapsedRealtime() } catch (_: Exception) { if (seconds == 0 || SystemClock.elapsedRealtime() - heard > 10_000) return null }
            if (SystemClock.elapsedRealtime() >= end) return false
            Thread.sleep(300)
        }
    }

    // ---------------------------------------------------------------- cómo se ven sus teclas

    private fun clock(ms: Long) = String.format(Locale.ROOT, "%d:%02d", ms / 60_000, ms / 1000 % 60)

    /** null: como la dejó el editor, o lo que diga OBS del directo. */
    fun state(a: JSONObject, now: Long = SystemClock.elapsedRealtime()): KeyState? = when (a.optString("op")) {
        "empezar" -> if (doing == "empezar") KeyState(true, "Preparando…", null) else null
        "vuelvo" -> Obs.away?.let { KeyState(true, "Tocar para volver", clock(now - it.at)) }
        "terminar" -> ending?.let { KeyState(true, "Tocar para seguir", clock((it.until - now).coerceAtLeast(0) + 999)) } ?: if (cutting) KeyState(true, "Cortando…", null) else null
        else -> null
    }
}
