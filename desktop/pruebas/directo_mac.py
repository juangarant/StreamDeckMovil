#!/usr/bin/env python3
"""Cada programa por su cuenta en el directo, con todo de verdad menos el móvil: OBS, SDM Escritorio y el código del panel.
  directo_mac.py <SDM.app> <carpeta con las clases del panel>      (solo en las máquinas de prueba: se da permisos a sí mismo)

Se comprueba lo que oye quien está en el ordenador y lo que sale en el directo, que se graba con OBS y se mide."""
import sys, wave, struct, math, re
from pathlib import Path
from obs_web import Web, level, near
from rutinas import rutinas
V = Path(__file__).with_name("volumen_mac.py").resolve(); CLASES = Path(sys.argv[2]).resolve(); __file__ = str(V)
exec(V.read_text().split('permit("kTCCServiceMicrophone"')[0])  # lo mismo que allí: los tonos, el oído y los permisos
exec("def heard" + V.read_text().split("\ndef heard")[1].split("\nsrv = ")[0].split("\ndef every20ms")[0])
OBS, HOME = "com.obsproject.obs-studio", Path.home() / "Library/Application Support/obs-studio"
def obs(): sh("open", "/Applications/OBS.app", "--args", "--multi", "--disable-shutdown-check", "--disable-updater"); return until(lambda: web(), 60)
def web():
    try: return Web()
    except OSError: return None
def on_air():  # lo que oiría quien ve el directo: se graba un momento y se mide cada tono
    w.ask("StartRecord"); time.sleep(3); f = w.ask("StopRecord").get("outputPath"); out = tmp / "aire.wav"; r = None
    def ready(): nonlocal r; time.sleep(0.8); r = sh("afconvert", "-f", "WAVE", "-d", "LEI16@48000", str(f), str(out)); return not r.returncode  # OBS tarda en cerrar el archivo
    if not until(ready, 8): return ("no se ha podido leer", f, r.stderr[-200:])
    with wave.open(str(out)) as x: n, ch = x.getnframes(), x.getnchannels(); x.setpos(max(0, n // 2 - 4800)); p = [v / 32768 for v in struct.unpack(f"<{9600 * ch}h", x.readframes(9600))[::ch]]
    return round(level(p, 440, 48000), 2), round(level(p, 1000, 48000), 2)
def airs(a, b, what): g = on_air(); return check(near(g, (a, b)) or near(g := on_air(), (a, b)), what, g)

for s in ("kTCCServiceScreenCapture", "kTCCServiceAudioCapture", "kTCCServiceMicrophone"): permit(s, OBS)
permit("kTCCServiceAudioCapture", "org.sdm.escritorio"); permit("kTCCServiceMicrophone", "org.sdm.prueba.oido", A, B, "com.google.Chrome", "com.google.Chrome.helper")  # el altavoz de mentira también es micrófono
c = HOME / "plugin_config/obs-websocket"; c.mkdir(parents=True, exist_ok=True); (c / "config.json").write_text('{"alerts_enabled":false,"auth_required":false,"first_load":false,"server_enabled":true,"server_password":"x","server_port":4455}')
for f in ("global.ini", "user.ini"): (HOME / f).write_text("[General]\nFirstRun=true\nMacOSPermissionsDialogLastShown=9\nEnableAutoUpdates=false\nLastVersion=553648128\n")
sh("sudo", "xattr", "-dr", "com.apple.quarantine", "/Applications/OBS.app")
tones = tmp / "nivel.txt"
def heard():
    try: t, a, b = map(float, tones.read_text().split()); return (round(a, 2), round(b, 2)) if time.time() - t < 1 else None
    except Exception: return None
app("Oido", "oido", str(tones))(); musica = app("Musica", "tono", "440", "ventana"); juego = app("Juego", "tono", "1000", "ventana"); musica(); juego()
J = ":".join([str(CLASES / "out"), str(CLASES / "stubs"), str(CLASES / "kotlin-stdlib.jar"), str(CLASES / "android.jar")])
phone = subprocess.Popen(["java", "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstdin.encoding=UTF-8", "-Djava.net.preferIPv4Stack=true", "-cp", J, "org.sdm.panel.PruebaKt", "mando"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, encoding="utf-8")
replies = queue.Queue()
def reading():
    for l in phone.stdout: replies.put(json.loads(l[2:])) if l.startswith("R ") else print("  · móvil:", l.strip()[:300], flush=True)
threading.Thread(target=reading, daemon=True).start()
def do(t, a={}, **m): phone.stdin.write(json.dumps({"t": t, "a": a, **m}) + "\n"); phone.stdin.flush(); return replies.get(timeout=70)
def key(id, name, where=""): return {"type": "volume", "app": id, "name": name, **({"donde": where} if where else {})}
def pid(id): return next((x.split()[-1] for x in do("ver")["sources"] if x.startswith(id)), None)
IN = {A: "🔊 Musica (SDM)", B: "🔊 Juego (SDM)"}; KA = key(A, "Musica")
try:
    check(sounds(1, 1, 15), "suenan los dos programas", heard()); w = obs(); time.sleep(5); sh("open", "--env", "SDM_MOVIL=192.168.77.1", str(SDM))
    v = w.ask("GetVersion"); print("  · OBS", v.get("obsVersion"), v.get("platformDescription"))
    check(until(lambda: (s := do("ver"))["pc"] and s["obs"], 30), "el móvil está conectado con el ordenador y con OBS", do("ver"))
    first = w.ask("GetCurrentProgramScene")["currentProgramSceneName"]; print("  · crea", w.ask("CreateInput", sceneName=first, inputName="Todo el Mac", inputKind="sck_audio_capture", inputSettings={"type": 0}, sceneItemEnabled=True)); time.sleep(2)
    airs(1, 1, "de partida, OBS recoge el Mac entero"); before = ([s["sceneName"] for s in w.ask("GetSceneList")["scenes"]], [i["inputName"] for i in w.ask("GetInputList")["inputs"]], ["Todo el Mac"])
    r = do("ask", {"action": "add", "id": A}); check(r.get("on") and [x["on"] for x in r["whole"] if x["name"] == "Todo el Mac"] == [False], "se añade un programa y se silencia la que recoge todo", r); do("ask", {"action": "add", "id": B})
    check(until(lambda: w.gets(IN[A]) > 0.9 and w.gets(IN[B]) > 0.9), "a OBS le llega cada uno por su cuenta", (w.gets(IN[A]), w.gets(IN[B]))); airs(1, 1, "en el directo suena cada uno una sola vez")
    r = do("slide", KA, p=0.5); check(sounds(0.25, 1), "un solo gesto lo baja en el ordenador", (r, heard())); airs(0.25, 1, "y en el directo, lo mismo")
    do("slide", key(A, "Musica", "yo"), p=0.8); check(sounds(0.64, 1), "la tecla de «lo que oyes tú» cambia lo que se oye", heard()); airs(0.25, 1, "y el directo se queda como estaba")
    do("slide", key(A, "Musica", "directo"), p=0.7); check(sounds(0.64, 1), "la de «el directo» no cambia lo que se oye", heard()); airs(0.49, 1, "y sí lo que se emite")
    g = do("guardar"); do("tap", KA); check(sounds(0, 1), "un toque lo silencia", heard()); airs(0, 1, "también en el directo")
    r = do("tap", {"type": "ambiente", "vols": g["vols"]}); check(sounds(0.64, 1), "un ambiente lo deja como se guardó", (r, heard(), g)); airs(0.49, 1, "y en el directo, a su otro volumen"); do("slide", KA, p=0.5); check(sounds(0.25, 1), "y vuelve", heard())

    # Escenas: una nueva, y una con otra dentro. En todas se tiene que oír, y una sola vez.
    w.ask("CreateScene", sceneName="Nueva"); time.sleep(3); w.ask("CreateScene", sceneName="Con otra dentro"); w.ask("CreateSceneItem", sceneName="Con otra dentro", sourceName="Nueva"); time.sleep(3)
    for s in ("Nueva", "Con otra dentro", first): w.ask("SetCurrentProgramScene", sceneName=s); time.sleep(1.5); airs(0.25, 1, f"en la escena «{s}», una sola vez")

    # Un programa que se cierra y se vuelve a abrir.
    times = []
    for i in range(4):
        old = pid(A); sh("pkill", "-f", "tono 440"); until(lambda: w.gets(IN[A]) < 0.05, 4); time.sleep([0.5, 1, 4, 9][i]); musica(); t = time.time(); until(lambda: (heard() or [0])[0] > 0.2, 10); until(lambda: pid(A) not in (old, None) and w.gets(IN[A]) > 0.9, 25); times.append(round(time.time() - t, 1)); print("  · otra vez en", times[-1], "s", pid(A), w.gets(IN[A]))
        if times[-1] > 25: break
    check(max(times) < 6, "al cerrarlo y volver a abrirlo, OBS recupera su sonido", times); airs(0.25, 1, "con el volumen que tenía, y sin tocar al otro")
    # Si OBS se queda sordo de un programa que sigue abierto, también.
    w.ask("SetInputSettings", inputName=IN[A], inputSettings={"application": "org.nadie"}, overlay=True); until(lambda: w.gets(IN[A]) < 0.05, 4); t = time.time(); ok = until(lambda: w.gets(IN[A]) > 0.9, 30); check(ok, "si OBS deja de recibirlo, SDM lo vuelve a conectar", f"{time.time() - t:.0f} s")

    # OBS se cierra y se vuelve a abrir, con uno de los programas cerrado.
    sh("pkill", "-f", "tono 1000"); time.sleep(1); sh("osascript", "-e", 'quit app "OBS"'); until(lambda: sh("pgrep", "-x", "OBS").returncode, 10) or sh("pkill", "-x", "OBS"); time.sleep(2); w = obs(); time.sleep(4); juego(); check(until(lambda: w.gets(IN[A]) > 0.9 and w.gets(IN[B]) > 0.9, 40), "al volver a abrir OBS, siguen los dos", (w.gets(IN[A]), w.gets(IN[B]), do("ver"))); airs(0.25, 1, "a su volumen")

    # Las rutinas, emitiendo a este mismo Mac. Este OBS no trae micro: se le pone uno.
    import imageio_ffmpeg; FF = imageio_ffmpeg.get_ffmpeg_exe(); w.ask("CreateInput", sceneName=first, inputName="Micro", inputKind="coreaudio_input_capture", inputSettings={"device_id": "default"}, sceneItemEnabled=True); w.ask("SetInputMute", inputName="Micro", inputMuted=True)
    w.ask("SetVideoSettings", baseWidth=1280, baseHeight=720, outputWidth=640, outputHeight=360, fpsNumerator=30, fpsDenominator=1); w.ask("SetStreamServiceSettings", streamServiceType="rtmp_custom", streamServiceSettings={"server": "rtmp://127.0.0.1:1935/live", "key": "clave", "use_auth": False})
    def flv(): p = subprocess.Popen([FF, "-y", "-v", "error", "-f", "flv", "-listen", "1", "-i", "rtmp://127.0.0.1:1935/live/clave", "-c", "copy", str(tmp / "directo.flv")], stdin=subprocess.DEVNULL); return p, tmp / "directo.flv"
    rutinas(w, do, check, until, "Micro", A, flv, FF); w.ask("RemoveInput", inputName="Micro"); check(sounds(0.25, 1), "y todo se oye como antes", heard())

    # Un navegador, que suena desde otro proceso.
    [sh("pkill", "-f", n) for n in ("tono 440", "tono 1000")]; (tmp / "tono.html").write_text("<script>const c = new AudioContext(), o = c.createOscillator(), g = c.createGain(); o.frequency.value = 440; g.gain.value = 0.2; o.connect(g).connect(c.destination); o.start()</script>"); web_ = subprocess.Popen([sys.executable, "-m", "http.server", "4446", "-b", "127.0.0.1", "-d", str(tmp)], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    sh("sudo", "xattr", "-dr", "com.apple.quarantine", "/Applications/Google Chrome.app"); sh("open", "-na", "Google Chrome", "--args", f"--user-data-dir={tmp}/chrome", "--no-first-run", "--no-default-browser-check", "--use-mock-keychain", "--autoplay-policy=no-user-gesture-required", "http://127.0.0.1:4446/tono.html"); C = "com.google.chrome"
    check(until(lambda: do("ver")["missing"] == C, 30), "avisa de que Chrome no sale en el directo", do("ver")) or photo("chrome"); r = do("ask", {"action": "add", "id": C}); do("slide", key(C, "Google Chrome"), p=0.5); check(sounds(0.25, 0), "Chrome, bajado de un gesto", (r.get("error"), heard())); airs(0.25, 0, "y en el directo"); sh("pkill", "-f", "Google Chrome")

    # El sonido de una tecla: se oye en el ordenador y en el directo.
    d = Path(do("dir")["dir"]) / "sonidos"; d.mkdir(parents=True, exist_ok=True)
    with wave.open(str(d / "pitido.wav"), "wb") as x: x.setnchannels(2); x.setsampwidth(2); x.setframerate(48000); x.writeframes(b"".join(struct.pack("<hh", *[int(6553 * math.sin(2 * math.pi * 1000 * i / 48000))] * 2) for i in range(48000 * 15)))
    r = do("tap", {"type": "sound", "file": "sonidos/pitido.wav"}); check(sounds(0, 1), "el sonido de una tecla se oye", (r, heard())); airs(0, 1, "y sale en el directo"); do("tap", {"type": "sound", "stop": True}); w.ask("RemoveInput", inputName="🔊 Sonidos del móvil (SDM Panel)")

    r = do("ask", {"action": "off"}); [w.ask("RemoveScene", sceneName=s) for s in ("Con otra dentro", "Nueva")]
    def has(): return [s["sceneName"] for s in w.ask("GetSceneList")["scenes"]], [i["inputName"] for i in w.ask("GetInputList")["inputs"]], [i["sourceName"] for i in w.ask("GetSceneItemList", sceneName=first)["sceneItems"]]
    check(until(lambda: has() == before, 5) and w.ask("GetInputMute", inputName="Todo el Mac").get("inputMuted") is False, "al quitarlo, OBS queda como estaba", (r, before, has()))
except Exception as e: import traceback; check(False, "la prueba ha llegado al final", traceback.format_exc()[-900:])
finally:
    try: print("  · al final:", do("ver"))
    except Exception: pass
    if bad: photo("directo"); logs = sorted((HOME / "logs").glob("*")); print(logs[-1].read_text()[-3000:] if logs else "sin registro de OBS"); print("".join(open(LOG).readlines()[-30:]) if LOG.exists() else "sin diario")
    phone.kill()
    for n in ("sonido", "sdm-escritorio", "SDM", "OBS"): sh("pkill", "-x", n)
print("TODO CORRECTO" if not bad else f"FALLOS {bad}", flush=True); os._exit(bool(bad))
