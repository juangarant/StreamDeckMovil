#!/usr/bin/env python3
"""Las rutinas del directo con un OBS de verdad (obs_pc.py y directo_mac.py): empezar, ahora vuelvo y terminar, emitiendo a este mismo ordenador.

Cada escena es de un color: en lo que llega al otro lado se mira qué se ha ido viendo, desde la primera imagen hasta la última."""
import struct, subprocess, time
from obs_web import level

ESCENAS = {"Empezamos": (0, 0, 255), "Jugando": (255, 255, 0), "Vuelvo": (0, 255, 0), "Adiós": (255, 0, 0)}


def seen(ff, f):
    """Las escenas que se ven en un vídeo, en orden. Lo que hay a mitad de una transición no cuenta, salvo al principio."""
    raw = subprocess.run([ff, "-v", "error", "-i", str(f), "-vf", "scale=1:1:flags=area", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"], capture_output=True, timeout=90).stdout; out = []
    for i in range(0, len(raw) - 2, 3):
        n = next((n for n, c in ESCENAS.items() if all(abs(a - b) < 40 for a, b in zip(raw[i:i + 3], c))), None if i else f"otra cosa {tuple(raw[:3])}")
        if n and (not out or out[-1] != n): out.append(n)
    return out


def tone(ff, f, hz):
    """Cuánto suena un tono, cada décima de segundo."""
    raw = subprocess.run([ff, "-v", "error", "-i", str(f), "-vn", "-ac", "1", "-ar", "8000", "-f", "s16le", "-"], capture_output=True, timeout=90).stdout; p = [x / 32768 for x in struct.unpack(f"<{len(raw) // 2}h", raw[:len(raw) // 2 * 2])]
    return [round(level(p[i:i + 800], hz, 8000), 2) for i in range(0, len(p) - 799, 800)]


def rutinas(w, do, check, until, mic, app, serve, ff):
    """w: OBS · do: el móvil · mic: el micro de OBS · app: el programa que toca la música, un tono de 440 · serve(): quien recibe el directo, y su archivo."""
    print("— Las rutinas del directo", flush=True); first = w.ask("GetCurrentProgramScene")["currentProgramSceneName"]; A = {"app": app, "name": app}
    for n, (r, g, b) in ESCENAS.items(): w.ask("CreateScene", sceneName=n); w.ask("CreateInput", sceneName=n, inputName="Color " + n, inputKind="color_source_v3", inputSettings={"color": 255 << 24 | b << 16 | g << 8 | r, "width": 1920, "height": 1080}, sceneItemEnabled=True)
    w.ask("SetCurrentProgramScene", sceneName="Jugando"); w.ask("SetInputMute", inputName=mic, inputMuted=False); time.sleep(1)
    scene = lambda: w.ask("GetCurrentProgramScene").get("currentProgramSceneName"); muted = lambda: w.ask("GetInputMute", inputName=mic).get("inputMuted"); live = lambda: w.ask("GetStreamStatus").get("outputActive"); vol = lambda: next((v["vol"] for v in do("guardar").get("vols", []) if v["app"] == app), None)
    def tap(op, s, **m): return do("tap", {"type": "rutina", "op": op, "scene": s, **m}, espera=60)["error"]
    def out(): s, o = w.ask("GetStats"), w.ask("GetStreamStatus"); return s["renderTotalFrames"] - s["renderSkippedFrames"], o.get("outputTotalFrames", 0) - o.get("outputSkippedFrames", 0)
    def air():  # que llegue a verse al otro lado: un Mac de prueba dibuja a veces menos de una imagen por segundo, y OBS se salta las que no le da tiempo a mandar
        time.sleep(1.5); a, b = out(); until(lambda: (x := out())[0] - a >= 3 and x[1] - b >= 15, 25)
    for k, v in (("UseAdvanced", "true"), ("x264Settings", "keyint=30")): w.ask("SetProfileParameter", parameterCategory="SimpleOutput", parameterName=k, parameterValue=v)  # si se salta alguna, que siga pronto: hasta la siguiente completa no puede
    was = vol(); srv, f = serve(); time.sleep(1.5); t = time.time(); e = tap("empezar", "Empezamos", mic="off", vols=[{**A, "vol": 0.8}])
    check(not e and scene() == "Empezamos" and muted() and abs(vol() - 0.8) < 0.011 and until(live, 5), "empezar: la escena de inicio, el micro cerrado, la música a su volumen, y emite", (e, scene(), muted(), vol(), live(), f"{time.time() - t:.1f} s"))
    check(until(lambda: (b := do("barra")).get("live") and b["kbps"] > 50, 15), "el directo está en marcha", do("barra")); e = tap("empezar", "Vuelvo"); check("ya estás en directo" in e and scene() == "Empezamos", "si ya se está en directo, no toca nada", e); air()
    w.ask("SetInputMute", inputName=mic, inputMuted=False); w.ask("SetCurrentProgramScene", sceneName="Jugando"); air()
    e = tap("vuelvo", "Vuelvo"); check(not e and scene() == "Vuelvo" and muted(), "ahora vuelvo: cambia de escena y cierra el micro", (e, scene(), muted())); air(); e = tap("vuelvo", "Vuelvo"); check(not e and scene() == "Jugando" and muted() is False, "y otro toque lo deja como estaba", (e, scene(), muted())); air()
    end = dict(mic="off", apps=[A]); do("tap", {"type": "rutina", "op": "terminar", "scene": "Adiós", "wait": 8, **end}, sin=True); ok = until(lambda: scene() == "Adiós" and muted(), 5) and until(lambda: vol() < 0.6, 9); e = tap("terminar", "Adiós"); time.sleep(1)
    check(ok and not e and scene() == "Jugando" and muted() is False and live() and abs(vol() - 0.8) < 0.011, "terminar, y arrepentirse mientras baja la música: sigue el directo, todo como estaba", (ok, e, scene(), muted(), live(), vol())); air()
    e = tap("terminar", "Adiós", wait=8, **end); check(not e and live() is False and scene() == "Adiós" and muted() is False and abs(vol() - 0.8) < 0.011, "terminar: la escena final, y corta; el micro y la música vuelven", (e, live(), scene(), muted(), vol())); check(not (x := do("líos")).get("líos") or x["líos"] == ["Sigues en directo"], "sin nada raro", x)
    try: srv.wait(15)
    except subprocess.TimeoutExpired: srv.kill()
    s = seen(ff, f); check(s == ["Empezamos", "Jugando", "Vuelvo", "Jugando", "Adiós", "Jugando", "Adiós"], "quien lo ve: la primera imagen ya es la de inicio, y la última, la final", s)
    p = tone(ff, f, 440); check(len(p) > 60 and min(p[8:20]) > 0.1 and max(p[-3:-1]) < min(p[8:20]) * 0.35, "y al final, la música se va apagando", p[:20] + ["…"] + p[-45:])
    do("tap", {"type": "ambiente", "vols": [{**A, "vol": was}]}); w.ask("SetCurrentProgramScene", sceneName=first); [w.ask("RemoveScene", sceneName=n) for n in ESCENAS]
