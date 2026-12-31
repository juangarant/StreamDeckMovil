#!/usr/bin/env python3
"""OBS de verdad, manejado por el código del móvil, en Windows y Ubuntu: cada tecla de OBS, y lo que sale en el directo.
  obs_pc.py <programa> <carpeta con las clases del panel> [teclas|sonido]      (solo en las máquinas de prueba: cambia los ajustes de OBS)

Que cada tecla ha hecho lo suyo se mira en OBS, no en el móvil. El directo va a un servidor de este mismo ordenador. En Windows y
Linux el volumen de cada programa lo cambia el sistema: se comprueba que también se nota en lo que recoge OBS."""
import json, math, os, platform, queue, shutil, socket, struct, subprocess, sys, tempfile, threading, time, wave
from pathlib import Path
from obs_web import Web, near, steady
from rutinas import rutinas

WIN = platform.system() == "Windows"; APP, CLASES = (Path(a).resolve() for a in sys.argv[1:3]); PARTE = sys.argv[3] if len(sys.argv) > 3 else ""; CLAVE = "Clave ñ 1"; tmp = Path(tempfile.mkdtemp()); env = dict(os.environ); open_ = []; bad = 0
try: sys.stdout.reconfigure(encoding="utf-8")
except Exception: pass
def check(ok, what, extra=""):
    global bad; bad += not ok; print(("  ✓ " if ok else "  ✗ ") + what + (f"  [{extra}]" if extra != "" else ""), flush=True); return ok
def until(f, limit=8):
    end = time.time() + limit
    while time.time() < end:
        if (r := f()): return r
        time.sleep(0.05)
def run(*a, **k): p = subprocess.Popen([str(x) for x in a], stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, env=env, **k); open_.append(p); return p
def run_(*a): p = subprocess.Popen([str(x) for x in a], stdin=subprocess.DEVNULL); open_.append(p); return p
def sh(*a, **k): return subprocess.run([str(x) for x in a], capture_output=True, text=True, encoding="utf-8", errors="replace", env=env, timeout=90, **k)
def ffmpeg():
    if shutil.which("ffmpeg"): return shutil.which("ffmpeg")
    import imageio_ffmpeg; return imageio_ffmpeg.get_ffmpeg_exe()
FF = ffmpeg()

# ---- El ordenador: por dónde sonar, dos programas tocando cada uno su tono, y OBS como recién configurado, en español y con contraseña.
for hz, n in ((440, "musica"), (1000, "juego")):
    with wave.open(str(tmp / f"{n}.wav"), "wb") as x: x.setnchannels(2); x.setsampwidth(2); x.setframerate(44100); s = b"".join(struct.pack("<hh", *[int(6553 * math.sin(2 * math.pi * hz * i / 44100))] * 2) for i in range(44100)); x.writeframes(s * 180)
with wave.open(str(tmp / "pitido.wav"), "wb") as x: x.setnchannels(2); x.setsampwidth(2); x.setframerate(44100); x.writeframes(s * 25)
if WIN: BASE = Path(os.environ["APPDATA"]) / "obs-studio"
else:
    (tmp / "run").mkdir(mode=0o700); env.update(HOME=str(tmp), XDG_RUNTIME_DIR=str(tmp / "run"), DISPLAY=f":{os.getpid() % 900 + 100}", LANG="es_ES.UTF-8", QT_QPA_PLATFORM="xcb"); [env.pop(k, None) for k in ("XDG_DATA_HOME", "XDG_CONFIG_HOME", "PULSE_SERVER", "WAYLAND_DISPLAY")]; BASE = tmp / ".config/obs-studio"
    run("Xvfb", env["DISPLAY"], "-screen", "0", "1280x800x24")
    for p in "pipewire", "wireplumber", "pipewire-pulse": run("dbus-run-session", "--", p) if p == "wireplumber" else run(p); until(lambda: (tmp / "run/pipewire-0").exists())
    until(lambda: "PipeWire" in sh("pactl", "info").stdout); sh("pactl", "load-module", "module-null-sink", "sink_name=nada"); sh("pactl", "set-default-sink", "nada"); sh("pactl", "set-default-source", "nada.monitor")
OUT = tmp / "vídeos"; OUT.mkdir(); P = BASE / "basic/profiles/SDM"; P.mkdir(parents=True, exist_ok=True); (BASE / "plugin_config/obs-websocket").mkdir(parents=True, exist_ok=True)
INI = "[General]\nFirstRun=true\nLanguage=es-ES\nEnableAutoUpdates=false\nLastVersion=553648128\n[Basic]\nProfile=SDM\nProfileDir=SDM\nSceneCollection=SDM\nSceneCollectionFile=SDM\nConfigOnNewProfile=false\n"
for f in ("global.ini", "user.ini"): (BASE / f).write_text(INI + f"[OBSWebSocket]\nFirstLoad=false\nServerEnabled=true\nServerPort=4455\nAuthRequired=true\nServerPassword={CLAVE}\nAlertsEnabled=false\n", encoding="utf-8")
(BASE / "plugin_config/obs-websocket/config.json").write_text(json.dumps({"alerts_enabled": False, "auth_required": True, "first_load": False, "server_enabled": True, "server_password": CLAVE, "server_port": 4455}), encoding="utf-8")
(P / "basic.ini").write_text(f"[General]\nName=SDM\n[Output]\nMode=Simple\n[SimpleOutput]\nFilePath={str(OUT).replace(chr(92), '/')}\nRecRB=true\nRecRBTime=5\nVBitrate=800\n[Video]\nBaseCX=1280\nBaseCY=720\nOutputCX=640\nOutputCY=360\nFPSCommon=30\n", encoding="utf-8")
(P / "service.json").write_text(json.dumps({"type": "rtmp_custom", "settings": {"server": "rtmp://127.0.0.1:1935/live", "key": "clave", "use_auth": False}}))
def audio(n, k): return {"name": n, "id": k, "versioned_id": k, "settings": {"device_id": "default"}, "mixers": 255, "sync": 0, "flags": 0, "volume": 1.0, "balance": 0.5, "enabled": True, "muted": False, "monitoring_type": 0}
(BASE / "basic/scenes").mkdir(parents=True, exist_ok=True); K = "wasapi" if WIN else "pulse"; (BASE / "basic/scenes/SDM.json").write_text(json.dumps({"name": "SDM", "DesktopAudioDevice1": audio("Audio del escritorio", K + "_output_capture"), "AuxAudioDevice1": audio("Mic/Aux", K + "_input_capture"), "current_scene": "Escena", "current_program_scene": "Escena", "scene_order": [{"name": "Escena"}], "sources": [{"name": "Escena", "id": "scene", "versioned_id": "scene", "settings": {"custom_size": False, "id_counter": 0, "items": []}, "enabled": True, "volume": 1.0, "mixers": 0}]}), encoding="utf-8")
def web():
    try: s = Web(CLAVE, wait=40); return s if s.ask("GetSceneList").get("scenes") else None  # acepta conexiones antes de estar listo
    except (OSError, IndexError, queue.Empty): return None
def obs():
    args = "--multi", "--disable-shutdown-check", "--disable-updater", "--disable-missing-files-check"
    if WIN: exe = next(x for x in Path(os.environ["ProgramFiles"], "obs-studio/bin").glob("*/obs*.exe") if x.stem in ("obs64", "obs-arm64", "obsarm64")); p = run(exe, *args, cwd=exe.parent)
    else: p = run("obs", *args)
    s = until(web, 90); time.sleep(8 if platform.machine().lower().startswith(("arm", "aarch")) else 3); return p, s  # contesta un poco antes de haber terminado de abrirse: si entonces se le crea una escena, se queda colgado
def play(n):
    if not WIN: shutil.copy(shutil.which("paplay"), tmp / n); return run(tmp / n, "--client-name=" + n.capitalize(), tmp / f"{n}.wav")
    if n == "musica": return run("powershell", "-NoProfile", "-Command", f"$p = New-Object Media.SoundPlayer '{tmp / n}.wav'; $p.PlayLooping(); Start-Sleep 9999")
    return run(sys.executable, "-c", f"import winsound, time; winsound.PlaySound(r'{tmp / n}.wav', winsound.SND_FILENAME | winsound.SND_LOOP | winsound.SND_ASYNC); time.sleep(9999)")
A, B = ("powershell", Path(sys.executable).stem.lower()) if WIN else ("musica", "juego"); GAIN = (lambda p: p) if WIN else (lambda p: p ** 3)  # lo que suena con el mando a p: cada sistema tiene su curva

# ---- El móvil: su código de verdad, con estas teclas.
J = os.pathsep.join(str(CLASES / x) for x in ("out", "stubs", "kotlin-stdlib.jar", "android.jar")); JAVA = next((str(Path(os.environ[v]) / "bin/java") for v in sorted(os.environ, reverse=True) if v.startswith(("JAVA_HOME_17", "JAVA_HOME_21", "JAVA_HOME_25"))), "java"); replies = queue.Queue()
class Phone:
    def __init__(s, cfg):
        f = tmp / "movil.json"; f.write_text(json.dumps(cfg), encoding="utf-8"); e = {k: v for k, v in os.environ.items() if k not in ("JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS")}
        s.p = subprocess.Popen([JAVA, *("-D" + x for x in ("file.encoding=UTF-8", "stdout.encoding=UTF-8", "stdin.encoding=UTF-8", "java.net.preferIPv4Stack=true")), "-cp", J, "org.sdm.panel.PruebaKt", "mando", str(f)], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", env=e, bufsize=1); open_.append(s.p); threading.Thread(target=s.read, daemon=True).start()
    def read(s):
        for l in s.p.stdout: replies.put(json.loads(l[2:])) if l.startswith("R ") else print("  · móvil:", l.strip()[:300], flush=True)
    def do(s, t, a={}, **m): s.p.stdin.write(json.dumps({"t": t, "a": a, **m}) + "\n"); s.p.stdin.flush(); return replies.get(timeout=70)
def key(r, **d): return {"type": "obs", "request": r, "data": d}

def video(f):  # el sonido de un vídeo, a mitad: cuánto hay de cada tono
    w_ = tmp / "aire.wav"; r = sh(FF, "-y", "-v", "error", "-i", f, "-vn", "-ac", "1", "-ar", "48000", "-c:a", "pcm_s16le", w_)
    if r.returncode or not w_.exists(): return None
    with wave.open(str(w_)) as x:
        n = x.getnframes(); x.setpos(max(0, n // 2 - 72000)); b = x.readframes(144000); p = [v / 32768 for v in struct.unpack(f"<{len(b) // 2}h", b)] if n > 9600 else []
    return (round(steady(p, 440, 48000), 2), round(steady(p, 1000, 48000), 2)) if p else None
def server(): return run_(FF, "-y", "-v", "error", "-f", "flv", "-listen", "1", "-i", "rtmp://127.0.0.1:1935/live/clave", "-c", "copy", tmp / "directo.flv")
def on_air(): w.ask("StartRecord"); time.sleep(3); f = w.ask("StopRecord").get("outputPath"); return until(lambda: time.sleep(0.7) or video(f), 10) or ("no se ha podido leer", f)
def airs(a, b, what): g = on_air(); return check(near(g, (a, b)) or near(g := on_air(), (a, b)), what, g)

musica, juego = play("musica"), play("juego")
try:
    p_obs, w = obs()
    if not check(w is not None, "OBS se abre"): raise SystemExit
    v = w.ask("GetVersion"); VER = int(v.get("obsVersion", "0").split(".")[0]); print("  · OBS", v.get("obsVersion"), v.get("platformDescription"), flush=True); sp = w.ask("GetSpecialInputs"); desk, mic = sp.get("desktop1"), sp.get("mic1"); first = w.ask("GetCurrentProgramScene")["currentProgramSceneName"]; print("  · trae", first, sp)
    for s in ("Juego", "Pausa"): w.ask("CreateScene", sceneName=s)
    r = w.ask("CreateInput", sceneName="Juego", inputName="Cámara", inputKind="color_source_v3", inputSettings={"color": 4288230144, "width": 1280, "height": 720}, sceneItemEnabled=True); r = r if "error" in r else w.ask("CreateSourceFilter", sourceName="Cámara", filterName="Sin color", filterKind="color_filter_v2", filterSettings={"saturation": -1}); check("error" not in r, "todo listo en OBS", r)
    KEYS = {"escena": key("SetCurrentProgramScene", sceneName="Juego"), "pausa": key("SetCurrentProgramScene", sceneName="Pausa"), "silenciar": key("ToggleInputMute", inputName=desk), "mezclador": key("VolumeSlider", inputName=desk), "fuente": key("ToggleSourceVisibility", sourceName="Cámara"), "filtro": key("ToggleSourceFilter", sourceName="Cámara", filterName="Sin color"),
            "grabar": key("ToggleRecord"), "pausar": key("ToggleRecordPause"), "capítulo": key("CreateRecordChapter"), "dividir": key("SplitRecordFile"), "repetición": key("SaveReplayBuffer"), "captura": key("SaveScreenshot"), "estudio": key("ToggleStudioMode"), "transición": key("TriggerStudioModeTransition"), "cámara": key("ToggleVirtualCam"), "directo": key("ToggleStream"), "emergencia": key("Panic", sceneName="Pausa")}
    N = {k: f"0:{i}" for i, k in enumerate(KEYS)}
    phone = Phone({"obs": {"host": "localhost", "port": 4455, "password": CLAVE}, "barra": True, "pages": [{"name": "Una", "keys": [{"pos": i, "action": a} for i, a in enumerate(KEYS.values())]}]}); do = phone.do
    env["SDM_MOVIL"] = "192.168.77.1"; run(APP)
    check(until(lambda: (s := do("ver"))["pc"] and s["obs"], 40), "el móvil se conecta con el ordenador, y con OBS y su contraseña", do("ver"))
    def lit(k, **want): return until(lambda: (s := do("teclas").get(N[k], {"on": False, "off": False, "label": "", "vol": -1})) and all(abs(s[x] - y) < 0.02 if isinstance(y, float) else y in s[x] if isinstance(y, str) else s[x] == y for x, y in want.items()) and s, 5)
    def tap(k): t = time.time(); e = do("tap", KEYS[k])["error"]; return e, round((time.time() - t) * 1000)
    def key_does(k, what, seen, **want):
        """Se toca la tecla: OBS tiene que haberlo hecho, y la tecla, enseñarlo."""
        e, ms = tap(k); ok = until(seen, 5); s = lit(k, **want) if want else True; return check(not e and ok and s, what, e or (f"{ms} ms", s if want else ""))
    l = do("listas"); check(set(l["scenes"]) == {first, "Juego", "Pausa"} and "Cámara" in l["inputs"] and l["filters"].get("Cámara") == ["Sin color"], "el editor tiene sus escenas, fuentes y filtros", l)
    now = lambda: w.ask("GetCurrentProgramScene")["currentProgramSceneName"]; get = lambda r, f, **d: w.ask(r, **d).get(f)

    def says(k, what, *words): e, ms = tap(k); return check(all(x in e for x in words), what, e or "no ha dicho nada")
    def reopen():
        global w, p_obs
        t = time.time(); p_obs, w = obs(); return check(until(lambda: do("ver")["obs"], 60), "al abrirlo, se conecta solo", f"{time.time() - t:.0f} s")

    if PARTE != "sonido":
        print("— Las teclas de OBS")
        key_does("escena", "cambia de escena", lambda: now() == "Juego", on=True)
        shown = lambda: get("GetSceneItemEnabled", "sceneItemEnabled", sceneName="Juego", sceneItemId=get("GetSceneItemId", "sceneItemId", sceneName="Juego", sourceName="Cámara"))
        key_does("fuente", "oculta una fuente", lambda: shown() is False, on=False); key_does("fuente", "y la enseña", lambda: shown() is True, on=True)
        fil = lambda: get("GetSourceFilter", "filterEnabled", sourceName="Cámara", filterName="Sin color"); key_does("filtro", "quita un filtro", lambda: fil() is False, on=False); key_does("filtro", "y lo pone", lambda: fil() is True, on=True)
        if check(bool(desk), "OBS recoge el sonido del ordenador", sp):
            key_does("silenciar", "silencia un audio", lambda: get("GetInputMute", "inputMuted", inputName=desk) is True, off=True); key_does("silenciar", "y lo devuelve", lambda: get("GetInputMute", "inputMuted", inputName=desk) is False, off=False)
            r = do("slide", KEYS["mezclador"], p=0.5); check(not r["error"] and abs(get("GetInputVolume", "inputVolumeMul", inputName=desk) - 0.125) < 0.01 and lit("mezclador", vol=0.5), "el mezclador baja un audio arrastrando, y la tecla enseña dónde está", (r, lit("mezclador"))); do("slide", KEYS["mezclador"], p=1.0); check(abs(get("GetInputVolume", "inputVolumeMul", inputName=desk) - 1) < 0.01, "y lo sube del todo", get("GetInputVolume", "inputVolumeMul", inputName=desk))
        rec = lambda f="outputActive": get("GetRecordStatus", f); files = lambda ext="": {f for f in OUT.rglob("*" + ext) if f.is_file()}
        says("pausar", "sin grabar, dice que no hay nada que pausar", "no se está grabando"); key_does("grabar", "empieza a grabar", rec, on=True, label="Grabando"); check(until(lambda: do("barra").get("rec"), 5), "arriba sale que se está grabando", do("barra")); time.sleep(1)
        says("pausar", "si OBS no puede pausar, dice por qué y dónde se cambia", "Ajustes → Salida", "Calidad de grabación"); says("dividir", "y cómo dividir la grabación", "Dividir archivo automáticamente") if VER > 31 else None; print("  · marcar un capítulo:", tap("capítulo"))
        key_does("grabar", "deja de grabar", lambda: rec() is False, on=False); check(until(lambda: any(f.stat().st_size > 20000 for f in files()), 8), "el vídeo está en su carpeta", [(f.name, f.stat().st_size) for f in files()])
        says("repetición", "la repetición parada: la pone en marcha y lo dice", "ya está en marcha"); check(until(lambda: get("GetReplayBufferStatus", "outputActive"), 5) and lit("repetición", on=True), "y es verdad"); time.sleep(3); had = files()
        key_does("repetición", "guarda la repetición", lambda: files() - had, on=True); w.ask("StopReplayBuffer"); had = files(".png"); key_does("captura", "guarda una captura", lambda: files(".png") - had)
        says("transición", "la transición, sin modo estudio, dice lo que falta", "modo estudio"); key_does("estudio", "pone el modo estudio", lambda: get("GetStudioModeEnabled", "studioModeEnabled") is True, on=True); w.ask("SetCurrentPreviewScene", sceneName="Pausa"); time.sleep(0.5); key_does("transición", "pasa a directo lo preparado", lambda: now() == "Pausa"); key_does("estudio", "y quita el modo estudio", lambda: get("GetStudioModeEnabled", "studioModeEnabled") is False, on=False)
        if get("GetVirtualCamStatus", "outputActive") is not None: key_does("cámara", "enciende la cámara virtual", lambda: get("GetVirtualCamStatus", "outputActive") is True, on=True); key_does("cámara", "y la apaga", lambda: get("GetVirtualCamStatus", "outputActive") is False, on=False)
        else: says("cámara", "sin cámara virtual, lo dice", "cámara virtual")
        tap("escena"); until(lambda: now() == "Juego"); muted = lambda: get("GetInputMute", "inputMuted", inputName=mic)
        if check(bool(mic), "OBS tiene un micro"): key_does("emergencia", "la emergencia cierra el micro y pone la pausa", lambda: muted() is True and now() == "Pausa", on=True); key_does("emergencia", "y otro toque lo deja como estaba", lambda: muted() is False and now() == "Juego", on=False)
        e = do("tap", key("CreateText", inputName="Muertes", text="0"))["error"]; check(not e and "Muertes" in do("listas")["texts"], "crea un texto en la escena", e); e = do("tap", key("CreateText", inputName="Muertes", text="0"))["error"]; check("ponle otro nombre" in e, "y si ya hay uno que se llama así, lo dice", e)
        for a, word in ((key("SetCurrentProgramScene", sceneName="Otra"), "«Otra»"), (key("ToggleInputMute", inputName="Nada"), "«Nada»"), (key("ToggleSourceVisibility", sourceName="Nada"), "«Nada»"), (key("ToggleSourceFilter", sourceName="Cámara", filterName="Nada"), "«Nada»"), (key("ToggleInputMute", inputName="Cámara"), "no tiene sonido")): e = do("tap", a)["error"]; check(word in e and "código" not in e, "lo que ya no está en OBS, por su nombre", e)

        print("— OBS se cierra y se vuelve a abrir")
        w.ask("SetProfileParameter", parameterCategory="SimpleOutput", parameterName="RecQuality", parameterValue="Small"); time.sleep(1); p_obs.kill(); p_obs.wait(); check(until(lambda: not do("ver")["obs"], 15), "el móvil se da cuenta", do("ver")); says("escena", "y al tocar una tecla dice que está cerrado", "OBS está cerrado")
        ini = P / "basic.ini"; ini.write_text(ini.read_text(encoding="utf-8-sig").replace("RecRB=true\n", "RecRB=true\nRecQuality=Small\n") if "RecQuality" not in ini.read_text(encoding="utf-8-sig") else ini.read_text(encoding="utf-8-sig"), encoding="utf-8"); reopen(); key_does("pausa", "y las teclas vuelven a funcionar", lambda: now() == "Pausa", on=True)
        key_does("grabar", "graba con una calidad que se puede pausar", rec, on=True); time.sleep(1); key_does("pausar", "la pausa", lambda: rec("outputPaused"), on=True, label="En pausa"); key_does("pausar", "y sigue", lambda: rec("outputPaused") is False, on=False); key_does("grabar", "deja de grabar", lambda: rec() is False, on=False)
        do("líos"); e, _ = tap("directo"); check(not e and until(lambda: "no ha empezado" in str(do("líos")), 20), "si el directo no puede empezar, lo dice", e or do("líos")); check(lit("directo", on=False, label=""), "y la tecla queda como estaba", do("teclas").get(N["directo"]))

    if PARTE != "teclas":
        print("— El directo"); w.ask("SetInputMute", inputName=mic, inputMuted=True)  # el «micro» de esta máquina oye los altavoces
        srv = server(); time.sleep(1.5); key_does("directo", "empieza a emitir", lambda: get("GetStreamStatus", "outputActive"), on=True, label="En directo"); check(until(lambda: (b := do("barra")).get("live") and b["kbps"] > 100, 12), "arriba salen el directo y cuánto se envía", do("barra"))
        time.sleep(3); key_does("directo", "deja de emitir", lambda: get("GetStreamStatus", "outputActive") is False, on=False); live = tmp / "directo.flv"
        try: srv.wait(15)
        except subprocess.TimeoutExpired: srv.kill()
        check(near(g := video(live) or (), (1, 1), 0.15), "lo que ha llegado al otro lado se ve y se oye", (g, live.stat().st_size if live.exists() else 0))

        print("— El volumen de cada programa, en el directo")
        airs(1, 1, "de partida, suenan los dos"); VA, VB = ({"type": "volume", "app": x, "name": x} for x in (A, B)); do("slide", VA, p=0.5); airs(GAIN(0.5), 1, "se baja uno desde el móvil: en el directo baja ese y solo ese")
        do("tap", VA); airs(0, 1, "un toque lo silencia, también en el directo"); do("tap", VA); do("slide", VA, p=1.0); do("slide", VB, p=0.7); airs(1, GAIN(0.7), "vuelve, y se baja el otro")
        g = do("guardar"); do("slide", VB, p=1.0); do("slide", VA, p=0.4); e = do("tap", {"type": "ambiente", "vols": g.get("vols", [])})["error"]; airs(1, GAIN(0.7), "un ambiente deja los dos como se guardaron") or print("  ·", e, g); do("slide", VB, p=1.0)
        def flv(): return server(), tmp / "directo.flv"
        rutinas(w, do, check, until, mic, A, flv, FF); w.ask("SetInputMute", inputName=mic, inputMuted=True)

        print("— El sonido de una tecla")
        juego.kill(); juego.wait(); d = Path(do("dir")["dir"]) / "sonidos"; d.mkdir(parents=True, exist_ok=True); shutil.copy(tmp / "pitido.wav", d); S, STOP = {"type": "sound", "file": "sonidos/pitido.wav"}, {"type": "sound", "stop": True}
        e = do("tap", S)["error"]; airs(1, 1, "se oye también en el directo") or print("  ·", e); do("tap", STOP); airs(1, 0, "y se para")
        sh("taskkill", "/F", "/IM", "sdm-escritorio.exe") if WIN else sh("pkill", "-f", f"^{tmp}/.*sdm-escritorio"); check(until(lambda: not do("ver")["pc"], 10), "se cierra SDM Escritorio"); e = do("tap", S)["error"]; airs(1, 1, "sin SDM Escritorio lo toca OBS, y sale una sola vez") or print("  ·", e, w.ask("GetInputAudioMonitorType", inputName="🔊 Sonidos del móvil (SDM Panel)")); do("tap", STOP); airs(1, 0, "y también se para")
except SystemExit: pass
except Exception: import traceback; check(False, "la prueba ha llegado al final", traceback.format_exc()[-900:])
finally:
    if bad:
        if WIN: sh("powershell", "-NoProfile", "-Command", f"Add-Type -AssemblyName System.Windows.Forms, System.Drawing; $s = [Windows.Forms.Screen]::PrimaryScreen.Bounds; $b = New-Object Drawing.Bitmap $s.Width, $s.Height; [Drawing.Graphics]::FromImage($b).CopyFromScreen(0, 0, 0, 0, $b.Size); $b.Save('{tmp}\\fallo.jpg', [Drawing.Imaging.ImageFormat]::Jpeg)")
        else: sh(FF, "-y", "-v", "error", "-f", "x11grab", "-i", env["DISPLAY"], "-frames:v", "1", tmp / "fallo.jpg")
        if (tmp / "fallo.jpg").exists(): import base64; print(f"CAPTURA obs-{PARTE or 'todo'}.jpg", base64.b64encode((tmp / "fallo.jpg").read_bytes()).decode())
        for l in tmp.rglob("*.log"): print(f"· {l}\n" + l.read_text(encoding="utf-8", errors="replace")[-1500:]) if "sdm" in l.name.lower() else None
        f = sorted((BASE / "logs").glob("*")); print(f[-1].read_text(encoding="utf-8", errors="replace")[-4000:] if f else "OBS no ha dejado registro")
    for p in reversed(open_):
        try: p.kill()
        except Exception: pass
    sh("taskkill", "/F", "/IM", "sdm-escritorio.exe") if WIN else sh("pkill", "-f", f"^{tmp}/")
print("TODO CORRECTO" if not bad else f"FALLOS {bad}", flush=True); os._exit(bool(bad))
