#!/usr/bin/env python3
"""El volumen de cada programa en Mac, oyéndolo: dos apps tocan un tono cada una y se mide cuánto se oye.   volumen_mac.py <SDM.app> [navegadores]

En Mac no lo hace el sistema, sino SDM (mixer_mac.rs). Hace falta el BlackHole (una salida que se puede volver a oír) y poder dar
los permisos a mano: solo en las máquinas de prueba.
"""
import base64, json, os, queue, shutil, socket, subprocess, sys, tempfile, threading, time, urllib.request
from pathlib import Path

A, B = "org.sdm.prueba.musica", "org.sdm.prueba.juego"; SDM = Path(sys.argv[1]).resolve(); tmp = Path(tempfile.mkdtemp()); LOG = Path.home() / "Library/Application Support/SDM/sdm.log"; TOOL = str(tmp / "sonido"); bad = 0
def check(ok, what, extra=""):
    global bad; bad += not ok; print(("  ✓ " if ok else "  ✗ ") + what + (f"  [{extra}]" if extra != "" else ""), flush=True); return ok
def until(f, limit=8):
    end = time.time() + limit
    while time.time() < end:
        if (r := f()): return r
        time.sleep(0.05)
def sh(*a):
    try: return subprocess.run(list(a), capture_output=True, text=True, timeout=60)
    except subprocess.TimeoutExpired: check(False, "no contesta: " + " ".join(a)); return subprocess.CompletedProcess(a, 1, "", "")
def app(name, *args):  # una app de verdad, con su nombre y su icono en el Dock
    b = tmp / (name + ".app"); (b / "Contents/MacOS").mkdir(parents=True); shutil.copy(TOOL, b / "Contents/MacOS/sonido")
    (b / "Contents/Info.plist").write_text(f'<plist version="1.0"><dict><key>CFBundleName</key><string>{name}</string><key>CFBundleIdentifier</key><string>org.sdm.prueba.{name.lower()}</string><key>CFBundleExecutable</key><string>sonido</string><key>CFBundlePackageType</key><string>APPL</string><key>NSMicrophoneUsageDescription</key><string>Prueba</string></dict></plist>')
    sh("codesign", "--force", "-s", "-", str(b)); out = str(tmp / (name + ".txt")); return lambda: sh("open", "-n", "--stdout", out, "--stderr", out, str(b), "--args", *args)
def photo(name): sh("screencapture", "-x", f"{tmp}/f.png"); sh("sips", "-Z", "1000", "-s", "format", "jpeg", "-s", "formatOptions", "40", f"{tmp}/f.png", "--out", f"{tmp}/f.jpg"); print(f"F:{name}:" + base64.b64encode((tmp / "f.jpg").read_bytes()).decode())
def permit(service, *clients):
    q = "INSERT OR REPLACE INTO access (service,client,client_type,auth_value,auth_reason,auth_version,indirect_object_identifier,flags,last_modified) VALUES " + ",".join(f"('{service}','{c}',0,2,4,1,'UNUSED',0,{int(time.time())})" for c in clients) + ";"
    for db in (Path.home(), Path("/")): sh("sudo", "sqlite3", str(db / "Library/Application Support/com.apple.TCC/TCC.db"), q)
    sh("sudo", "killall", "tccd"); time.sleep(1)

print(sh("swiftc", "-O", str(Path(__file__).with_name("sonido_mac.swift")), "-o", TOOL).stderr[-2000:], end="")
if not check("elegida 0" in sh(TOOL, "salida", "BlackHole").stdout, "hay por dónde sonar"): sys.exit(1)
permit("kTCCServiceMicrophone", "org.sdm.prueba.oido", A, B, "com.google.Chrome", "com.google.Chrome.helper", "com.apple.Safari", "com.apple.WebKit.GPU")  # el altavoz de mentira también es micrófono
level = tmp / "nivel.txt"; app("Oido", "oido", str(level))(); musica = app("Musica", "tono", "440"); juego = app("Juego", "tono", "1000"); musica(); juego()
def heard():
    try: t, a, b = map(float, level.read_text().split()); return (a, b) if time.time() - t < 1 else None
    except Exception: return None
def sounds(a, b, limit=5): return until(lambda: (h := heard()) and abs(h[0] - a) < 0.05 and abs(h[1] - b) < 0.05 and h, limit)
def every20ms(since, which=2): return [float(l.split()[which]) for l in (tmp / "Oido.txt").read_text().splitlines()[:-1] if l.startswith("H ") and float(l.split()[1]) >= since]
def loudest(since): time.sleep(0.6); return max(every20ms(since) or [-1])
def pause(): sh("pkill", "-USR1", "-f", "tono 440"); return time.time()
def hush(): sh("pkill", "-USR2", "-f", "tono 440"); return time.time()
def awake(): return [l.strip() for l in sh("pmset", "-g", "assertions").stdout.splitlines() if "org.sdm.escritorio" in l]
def cpu(): return max(float(l.split()[-1]) for l in sh("bash", "-c", "top -l 2 -s 4 -stats command,cpu | grep '^SDM '").stdout.splitlines()[1:])

srv = socket.socket(); srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); srv.bind(("127.0.0.2", 7881)); srv.listen(2); srv.settimeout(25)
class Movil:
    def __init__(s):
        sh("open", "--env", "SDM_MOVIL=127.0.0.2", str(SDM)); s.c, _ = srv.accept(); f = s.c.makefile("rb"); s.hello = json.loads(f.readline()); s.n = 0; s.q = queue.Queue(); s.lv, s.got = None, 0
        def read():
            try:
                for l in f:
                    if (m := json.loads(l))["t"] == "reply": s.q.put(m)
                    elif m["t"] == "levels": s.lv = m["l"]; s.got += 1
            except Exception: pass
        def ping():  # como el móvil: si no, a los 25 s se da por perdido
            try:
                while True: time.sleep(5); s.c.sendall(b'{"t":"ping"}\n')
            except OSError: pass
        for f_ in (read, ping): threading.Thread(target=f_, daemon=True).start()
    def ask(s, **m): s.n += 1; s.c.sendall((json.dumps({"id": str(s.n), **m}) + "\n").encode()); return s.q.get(timeout=10)
    def levels(s, on): s.c.sendall((json.dumps({"t": "levels", "on": on}) + "\n").encode())
    def shows(s, a, b, limit=4): return until(lambda: s.lv is not None and all(abs(s.lv.get(x, 0) - v) <= 4 for x, v in ((A, a), (B, b))), limit)  # el tono está a 0,2: en la escala de 1 a 100, un 45
    def volume(s, app, vol): return s.ask(t="volume", app=app, name="", vol=vol)
    def mute(s, app): return s.ask(t="volume", app=app, name="")
    def now(s): return {a["id"]: a for a in s.ask(t="volumes").get("volumes", [])}
    def close(s): sh("pkill", "-x", "sdm-escritorio"); sh("pkill", "-x", "SDM"); s.c.close(); time.sleep(1.5)
extra = []
try:
    if not check(sounds(1, 1, 15), "se oyen los dos, enteros", heard()): print(sh(TOOL, "procesos").stdout); raise RuntimeError("no suenan")
    if len(sys.argv) > 2: permit("kTCCServiceAudioCapture", "org.sdm.escritorio"); m = Movil(); m.volume(A, 0.8); [sh("pkill", "-f", n) for n in ("tono 440", "tono 1000")]
    else:
        m = Movil(); check({"volumen", "volumenes"} <= set(m.hello["can"]) and "descargar" not in m.hello["can"], "dice que sabe hacerlo", m.hello)
        l = until(lambda: (x := m.now()) and A in x and B in x and x) or m.now(); check(A in l and B in l and l[A]["name"] == "Musica" and l[A]["vol"] == 1, "ve los dos programas", l)
        r = m.ask(t="icon", app=A, name=l[A]["name"], sound=True); check(r.get("png", "").startswith("iVBOR"), "su icono", list(r))
        r = m.volume(A, 0.5); check("permiso" in r.get("error", ""), "sin permiso, lo dice", r); check(sounds(1, 1), "y no deja mudo a nadie", heard()); m.levels(True); time.sleep(2); check(m.lv is None, "ni dice cuánto suenan", m.lv); m.close()

        permit("kTCCServiceAudioCapture", "org.sdm.escritorio"); m = Movil(); until(lambda: A in m.now())
        # Cuánto suena cada uno, para que se muevan las barras: SDM los oye, y ellos no se tienen que enterar.
        t = time.time(); time.sleep(0.3); m.levels(True); check("niveles" in m.hello["can"] and m.shows(45, 45), "dice cuánto suena cada uno", m.lv); time.sleep(1.2); l = every20ms(t) + every20ms(t, 3); check(min(l) > 0.9 and max(l) < 1.1, "sin que se note nada en el sonido", (round(min(l), 2), round(max(l), 2), len(l)))
        pause(); check(m.shows(0, 45) and until(lambda: m.now().get(A, {}).get("quiet"), 3), "uno en pausa", (m.lv, m.now().get(A))); pause(); check(m.shows(45, 45), "y sigue", m.lv); hush(); check(m.shows(0, 45), "callado sin pausarse", m.lv); hush(); check(m.shows(45, 45), "y vuelve", m.lv)
        k = m.got; c = cpu(); check(c < 3, "casi sin gastar procesador", (f"{c} %", m.got - k)); m.levels(False); time.sleep(1); k = m.got; time.sleep(1); check(m.got == k, "y al dejar de pedirlos, para"); m.levels(True)
        t = time.time(); r = m.volume(A, 0.5); check(r.get("ok"), "con permiso, baja uno", r)
        check(sounds(0.25, 1), "se oye bajo, y el otro igual que antes", heard()); print("  · en", round(time.time() - t, 2), "s")
        m.volume(A, 0.2); check(sounds(0.04, 1), "más bajo", heard()); m.volume(A, 0.5); sounds(0.25, 1); r = m.mute(A); check(r.get("muted") is True and sounds(0, 1), "silenciado", (r, heard()))
        m.volume(A, 1); r = m.mute(A); check(r.get("muted") is False and sounds(1, 1), "y de vuelta, entero", (r, heard())); time.sleep(3); check(sounds(1, 1), "también cuando SDM se aparta", heard())
        m.volume(B, 0); m.volume(A, 0.5); check(sounds(0.25, 0), "los dos a la vez", heard()); check(m.shows(45, 45), "los niveles son los de antes de bajarlos", m.lv); m.levels(False); c = cpu(); check(c < 3, "casi sin gastar procesador", f"{c} %")
        sh("pkill", "-f", "tono 440"); check(sounds(0, 0), "se cierra uno", heard()); musica(); check(sounds(0.25, 0, 10), "y al volver a abrirlo, sigue bajo", heard())
        # Un ambiente de sonido: varios de una vez, también uno que está cerrado.
        def mood(*l): return m.ask(t="mood", apps=[{"app": a, "name": "", "vol": v, "muted": x} for a, v, x in l])
        t = time.time(); r = mood((A, 0.8, False), (B, 0.5, False), ("org.nadie", 0.1, False)); check("ambientes" in m.hello["can"] and (r.get("done"), r.get("missing")) == (2, ["org.nadie"]) and sounds(0.64, 0.25), "un ambiente deja a cada uno como se guardó, y dice cuál falta", (r, heard())); print("  · en", round(time.time() - t, 2), "s")
        r = mood((A, 0.8, True), (B, 1, False)); check(r.get("ok") and sounds(0, 1), "otro silencia a uno y deja el otro entero", (r, heard())); r = mood(("org.nadie", 0.5, False)); check("ninguno de esos programas" in r.get("error", ""), "si no hay ninguno, lo dice", r)
        sh("pkill", "-f", "tono 440"); until(lambda: A not in m.now(), 5); r = mood((A, 0.5, False), (B, 0, False)); check(r.get("done") == 2 and sounds(0, 0), "y cuenta con el que está cerrado", (r, heard())); musica(); check(sounds(0.25, 0, 10), "que al abrirse suena a ese volumen", heard())

        pause(); check(sounds(0, 0), "en pausa", heard()); time.sleep(1); t = pause(); check(sounds(0.25, 0), "sigue tras una pausa corta", heard()); p = loudest(t); check(p < 0.35, "sin oírse de golpe", p)
        m.volume(B, 1); pause(); time.sleep(7); check(m.now().get(A, {}).get("vol") == 0.5, "en pausa, sigue en la lista"); check(not awake(), "y el Mac se puede dormir", awake()); c = cpu(); check(c < 1, "sin gastar nada", f"{c} %")
        t = pause(); check(sounds(0.25, 1), "sigue tras una pausa larga", heard()); p = loudest(t); check(p < 0.35, "sin oírse de golpe", p); time.sleep(1.5)

        # Si un programa se atasca un instante, macOS deja a veces de dar su sonido, para siempre: SDM tiene que darse cuenta y arreglarlo.
        cuts, peaks, fixed = [], [], 0
        while len(cuts) < 8 or not fixed and len(cuts) < 24:
            sh("pkill", "-STOP", "-f", "tono 440"); time.sleep(0.15); sh("pkill", "-CONT", "-f", "tono 440"); t = time.time(); time.sleep(2.2); l = every20ms(t); cuts.append(round(sum(v < 0.1 for v in l) * 0.02, 2)); peaks.append(max(l)); fixed = LOG.read_text().count("; arreglado")
        check(max(cuts) < 1 and sounds(0.25, 1), "si se atasca, vuelve enseguida", (cuts, heard())); check(max(peaks) < 0.35, "sin oírse de golpe", peaks); check(fixed, "y no por casualidad", f"{fixed} veces")
        # Callado, pero en marcha: SDM no sabe si es eso o que se ha quedado mudo. No se tiene que notar.
        hush(); check(sounds(0, 1), "callado sin pausarse", heard()); time.sleep(6); t = hush(); check(sounds(0.25, 1), "vuelve a sonar", heard()); p = loudest(t); check(p < 0.35, "sin oírse de golpe", p); time.sleep(1.5)

        sh("pkill", "-9", "-x", "SDM"); check(sounds(1, 1), "si SDM se cae, todo se oye como siempre", heard()); m.close(); m = Movil(); check(sounds(0.25, 1), "al abrirlo otra vez, sigue bajo", heard())
        m.volume(A, 0.8); check(sounds(0.64, 1), "y se puede cambiar", heard()); time.sleep(1.5); m.close(); check(sounds(1, 1), "si SDM se cierra, vuelven a su sitio", heard()); m = Movil()
        for n in ("tono 440", "tono 1000"): sh("pkill", "-f", n)

    # Los navegadores suenan desde un proceso suyo que no tiene nombre ni icono: tienen que salir con el del navegador.
    (tmp / "tono.html").write_text("<button onclick='suena()' style='width:300px;height:200px'>Suena</button><script>function suena() { const c = new AudioContext(), o = c.createOscillator(), g = c.createGain(); o.frequency.value = 440; g.gain.value = 0.2; o.connect(g).connect(c.destination); o.start(); document.title = c.state; } if (location.search) suena();</script>")
    extra.append(subprocess.Popen([sys.executable, "-m", "http.server", "4446", "-b", "127.0.0.1", "-d", str(tmp)], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL))
    # Abierto sin que suene nada: sale igual, se le puede cambiar el volumen y se va al cerrarlo.
    sh("open", "-g", "-a", "Safari"); ok = until(lambda: m.now().get("com.apple.safari", {}).get("idle"), 20); check(ok, "Safari, abierto sin sonar, sale", m.now())
    r = m.volume("com.apple.safari", 0.5); check(r.get("ok") and m.now().get("com.apple.safari", {}).get("vol") == 0.5, "y se le cambia el volumen", r); m.volume("com.apple.safari", 1); sh("pkill", "-x", "Safari"); t = time.time(); check(until(lambda: "com.apple.safari" not in m.now(), 5), "al cerrarlo, se va (s)", round(time.time() - t, 1)); time.sleep(1)
    def browser(name, id):
        ok = until(lambda: id in (x := m.now()) and not x[id].get("idle"), 30) and sounds(1, 0, 8) and m.now().get(id, {}).get("name") == name
        if not check(ok, f"{name}: sale con su nombre", (heard(), m.now())): print(sh(TOOL, "procesos").stdout, sh("bash", "-c", "ps -Ao pid,ppid,etime,pcpu,args | grep -i 'chrome\\|safari' | cut -c1-230").stdout); photo(name.split()[-1].lower())
        r = m.volume(id, 0.5); check(r.get("ok") and sounds(0.25, 0), "y se baja", (r, heard())); m.volume(id, 1)
    sh("sudo", "xattr", "-dr", "com.apple.quarantine", "/Applications/Google Chrome.app"); t = time.time()
    sh("open", "-na", "Google Chrome", "--args", f"--user-data-dir={tmp}/chrome", "--no-first-run", "--no-default-browser-check", "--use-mock-keychain", "--autoplay-policy=no-user-gesture-required", "http://127.0.0.1:4446/tono.html?ya")
    browser("Google Chrome", "com.google.chrome"); print("  · en", round(time.time() - t, 1), "s"); sh("pkill", "-f", "Google Chrome"); time.sleep(1)
    sh("sudo", "safaridriver", "--enable"); extra.append(subprocess.Popen(["safaridriver", "-p", "4445"])); time.sleep(2); t = time.time()
    def wd(path, body={}): return json.load(urllib.request.urlopen(urllib.request.Request("http://127.0.0.1:4445/session" + path, json.dumps(body).encode(), {"Content-Type": "application/json"}), timeout=40))["value"]
    try: sid = "/" + wd("", {"capabilities": {}})["sessionId"]; wd(sid + "/url", {"url": "http://127.0.0.1:4446/tono.html"}); e = wd(sid + "/element", {"using": "css selector", "value": "button"}); wd(sid + "/element/" + list(e.values())[0] + "/click", {"id": "1"}); browser("Safari", "com.apple.safari")
    except OSError as x: check(False, "Safari se abre", (repr(x), getattr(x, "read", bytes)()[:500]))
    print("  · en", round(time.time() - t, 1), "s"); sh("pkill", "-x", "Safari"); time.sleep(1)

    # Una «salida múltiple»: la que se hace para oírse y que además lo recoja otro programa.
    extra.append(subprocess.Popen([TOOL, "multi"], stdout=subprocess.PIPE, text=True)); print("  ·", extra[-1].stdout.readline().strip(), extra[-1].stdout.readline().strip()); time.sleep(1)
    musica(); juego(); check(sounds(0.64, 1, 10), "con una salida múltiple, también", heard()); r = m.volume(B, 0.5); check(sounds(0.64, 0.25), "los dos", (r, heard())); m.close()
except Exception as e: check(False, "la prueba ha llegado al final", repr(e))
finally:
    for n in ("sonido", "sdm-escritorio", "SDM", "Safari"): sh("pkill", "-x", n)
    for p in extra: p.kill()
if bad:
    photo("fallo"); print("".join(open(LOG).readlines()[-40:]) if LOG.exists() else "sin diario")
print("TODO CORRECTO" if not bad else f"FALLOS {bad}"); sys.exit(bool(bad))
