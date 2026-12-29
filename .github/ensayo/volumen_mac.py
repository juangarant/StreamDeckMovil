#!/usr/bin/env python3
"""El volumen de cada programa en Mac, oyéndolo: dos apps tocan un tono distinto y se mide cuánto se oye cada uno.   volumen_mac.py <SDM.app>

Hace falta el BlackHole (una salida que se puede volver a oír) y poder dar los permisos a mano: solo en las máquinas de prueba.
"""
import base64, json, os, queue, shutil, socket, subprocess, sys, tempfile, threading, time, urllib.request
from pathlib import Path

SDM = Path(sys.argv[1]).resolve(); old = sys.argv[2:] == ["antigua"]; here = Path(__file__).parent; tmp = Path(tempfile.mkdtemp()); bad = 0
LOG = Path.home() / "Library/Application Support/SDM/sdm.log"
def check(ok, what, extra=""):
    global bad; bad += not ok; print(("  ✓ " if ok else "  ✗ ") + what + (f"  [{extra}]" if extra != "" else ""), flush=True); return ok
def until(f, limit=8):
    end = time.time() + limit
    while time.time() < end:
        if (r := f()): return r
        time.sleep(0.05)
def sh(*a): return subprocess.run(list(a), capture_output=True, text=True)
sh("swiftc", "-O", str(here / "sonido.swift"), "-o", str(tmp / "sonido")).stderr and None
print(sh(str(tmp / "sonido"), "salida", "BlackHole").stdout)
def app(name, *args):
    b = tmp / (name + ".app"); (b / "Contents/MacOS").mkdir(parents=True, exist_ok=True); shutil.copy(tmp / "sonido", b / "Contents/MacOS/sonido")
    (b / "Contents/Info.plist").write_text(f'<plist version="1.0"><dict><key>CFBundleName</key><string>{name}</string><key>CFBundleIdentifier</key><string>org.sdm.prueba.{name.lower()}</string><key>CFBundleExecutable</key><string>sonido</string><key>CFBundlePackageType</key><string>APPL</string><key>NSMicrophoneUsageDescription</key><string>x</string></dict></plist>')
    sh("codesign", "--force", "-s", "-", str(b)); return lambda: print("  · abre", name, sh("open", "-n", "--stdout", str(tmp / (name + ".txt")), "--stderr", str(tmp / (name + ".txt")), str(b), "--args", *args).stderr, flush=True)
def foto(name):
    sh("screencapture", "-x", f"{tmp}/f.png"); sh("sips", "-Z", "1000", "-s", "format", "jpeg", "-s", "formatOptions", "40", f"{tmp}/f.png", "--out", f"{tmp}/f.jpg"); b = base64.b64encode((tmp / "f.jpg").read_bytes()).decode()
    print("\n".join(f"F:{name}:" + b[i:i + 900] for i in range(0, len(b), 900)), flush=True)
def permit(service, client):
    now = int(time.time()); q = f"INSERT OR REPLACE INTO access (service,client,client_type,auth_value,auth_reason,auth_version,indirect_object_identifier,flags,last_modified) VALUES ('{service}','{client}',0,2,4,1,'UNUSED',0,{now});"
    for db in (str(Path.home() / "Library/Application Support/com.apple.TCC/TCC.db"), "/Library/Application Support/com.apple.TCC/TCC.db"): print("  · permiso", service, client, sh("sudo", "sqlite3", db, q).stderr or "puesto")
    sh("sudo", "killall", "tccd"); time.sleep(1)

for n in ("oido", "musica", "juego"): permit("kTCCServiceMicrophone", "org.sdm.prueba." + n) # el altavoz de mentira también es micrófono
permit("kTCCServiceScreenCapture", "org.sdm.prueba.obs")
level = tmp / "nivel.txt"; app("Oido", "oido", str(level))(); musica = app("Musica", "tono", "440"); juego = app("Juego", "tono", "1000"); musica(); juego()
app("Obs", "obs", str(tmp / "todo.nivel"), str(tmp / "uno.nivel"), "org.sdm.prueba.musica")()
def heard(f=level):
    try: t, a, b = map(float, f.read_text().split()); return (a, b) if time.time() - t < 1 else None
    except Exception: return None
near = lambda a, b, d=0.05: abs(a - b) < d
def sounds(a, b, limit=5): return until(lambda: (h := heard()) and near(h[0], a) and near(h[1], b) and h, limit)
check(sounds(1, 1, 15), "se oyen los dos, enteros", heard())
def obs(when): time.sleep(1); print("  · OBS,", when + ": el escritorio", heard(tmp / "todo.nivel"), "· solo Musica", heard(tmp / "uno.nivel"), flush=True)
obs("con todo entero")
print(sh(str(tmp / "sonido"), "procesos").stdout, sh("bash", "-c", f"grep -hv '^H ' {tmp}/*.txt; ps -Ao pid,ppid,args | grep sonido; ls -t ~/Library/Logs/DiagnosticReports | head").stdout, flush=True)
if bad:
    foto("sin-sonido")
    for f in sorted((Path.home() / "Library/Logs/DiagnosticReports").glob("sonido*"))[-1:]: print(f.read_text()[:3500])
    sh("pkill", "-x", "sonido"); sys.exit(1)

srv = socket.socket(); srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); srv.bind(("127.0.0.2", 7881)); srv.listen(2); srv.settimeout(25)
class Movil:
    def __init__(s):
        print("  · abre SDM", sh("open", "--env", "SDM_MOVIL=127.0.0.2", str(SDM)).stderr); s.c, _ = srv.accept(); f = s.c.makefile("rb"); s.hello = json.loads(f.readline()); s.n = 0; s.q = queue.Queue(); s.said = []
        def read():
            try:
                for l in f: m = json.loads(l); (s.q.put if m["t"] == "reply" else s.said.append)(m)
            except Exception: pass
        threading.Thread(target=read, daemon=True).start(); s.send(t="watch", on=False)
    def send(s, **m): s.c.sendall((json.dumps(m) + "\n").encode())
    def ask(s, **m): s.n += 1; s.send(id=str(s.n), **m); return s.q.get(timeout=10)
    def close(s): sh("pkill", "-x", "sdm-escritorio"); sh("pkill", "-x", "SDM"); s.c.close(); time.sleep(1.5)
A, B = "org.sdm.prueba.musica", "org.sdm.prueba.juego"
try:
    m = Movil(); check("volumen" in m.hello["can"], "dice que sabe hacerlo", m.hello)
    now = lambda: {a["id"]: a for a in m.ask(t="volumes").get("volumes", [])}
    l = until(lambda: (x := now()) and A in x and B in x and x) or m.ask(t="volumes"); check(A in l and B in l, "ve los dos programas", l)
    r = m.ask(t="volume", app=A, name="Musica", vol=0.5); check("permiso" in r.get("error", ""), "sin permiso, lo dice", r); time.sleep(2)
    check(("descárgala otra vez" in r.get("error", "")) == old == ("descargar" in m.hello["can"]), "si la app instalada no puede pedirlo, dice que hay que descargarla", m.hello["can"]); check(sounds(1, 1), "y no deja mudo a nadie", heard()); m.close()
    permit("kTCCServiceAudioCapture", "org.sdm.escritorio"); m = Movil()
    until(lambda: A in now()); t = time.time(); r = m.ask(t="volume", app=A, name="Musica", vol=0.5); check(r.get("ok"), "con permiso, baja uno", r)
    check(sounds(0.25, 1), "se oye bajo, y el otro igual que antes", heard()); print("  · en", round(time.time() - t, 2), "s")
    t = time.time(); m.ask(t="volume", app=A, name="", vol=0.2); check(sounds(0.04, 1, 3), "más bajo", heard()); print("  · en", round(time.time() - t, 2), "s")
    obs("con Musica a 0,04")
    r = m.ask(t="volume", app=A, name=""); check(r.get("muted") is True and sounds(0, 1), "silenciado", (r, heard())); obs("con Musica en silencio")
    r = m.ask(t="volume", app=A, name="", vol=1); r = m.ask(t="volume", app=A, name=""); check(r.get("muted") is False and sounds(1, 1), "y de vuelta, entero", (r, heard())); time.sleep(3); check(sounds(1, 1), "también cuando SDM se aparta", heard())
    m.ask(t="volume", app=B, name="", vol=0); m.ask(t="volume", app=A, name="", vol=0.5); check(sounds(0.25, 0), "los dos a la vez", heard())
    sh("pkill", "-x", "Musica"); sh("pkill", "-f", "tono 440"); check(sounds(0, 0), "se cierra uno", heard()); musica(); check(sounds(0.25, 0, 10), "y al volver a abrirlo, sigue bajo", heard())
    def cpu(when): print("  · procesador,", when + ":", " · ".join(l.strip() for l in sh("bash", "-c", "top -l 2 -s 4 -stats command,cpu | grep -i '^sdm'").stdout.splitlines()[2:]), flush=True)
    def pause(): sh("pkill", "-USR1", "-f", "tono 440")
    def peak(since): time.sleep(0.6); return max([float(l.split()[2]) for l in (tmp / "Oido.txt").read_text().splitlines() if l.startswith("H ") and float(l.split()[1]) >= since] or [-1])
    awake = lambda: [l.strip() for l in sh("pmset", "-g", "assertions").stdout.splitlines() if "sdm" in l.lower() or "SDM" in l]
    cpu("uno bajado y otro en silencio"); print("  · despierto:", awake())
    pause(); check(sounds(0, 0), "en pausa", heard()); time.sleep(1); t = time.time(); pause(); check(sounds(0.25, 0), "sigue tras una pausa corta", heard()); p = peak(t); check(p < 0.35, "sin oírse de golpe", p)
    m.ask(t="volume", app=B, name="", vol=1); pause(); time.sleep(7); check(A in now(), "en pausa, sigue en la lista"); check(not awake(), "y el Mac se puede dormir", awake()); cpu("en pausa"); t = time.time(); pause(); check(sounds(0.25, 1), "sigue tras una pausa larga", heard()); p = peak(t); check(p < 0.35, "sin oírse de golpe", p); time.sleep(1.5); sh("pkill", "-9", "-x", "SDM"); check(sounds(1, 1, 3), "si SDM se cae, se oye como siempre", heard()); obs("sin SDM"); m.close()
    m = Movil(); check(sounds(0.25, 1, 6), "al abrirlo otra vez, sigue bajo", heard()); m.ask(t="volume", app=A, name="", vol=0.8); check(sounds(0.64, 1), "y se puede cambiar", heard())
    time.sleep(1.5); m.close(); check(sounds(1, 1), "si SDM se cierra, vuelven a su sitio", heard()); m = Movil()
    for n in ("tono 440", "tono 1000"): sh("pkill", "-f", n)
    # Los navegadores suenan desde un proceso suyo que no tiene nombre ni icono: tienen que salir con el suyo.
    (tmp / "tono.html").write_text("<button onclick='suena()' style='width:300px;height:200px'>Suena</button><script>function suena() { const c = new AudioContext(), o = c.createOscillator(), g = c.createGain(); o.frequency.value = 440; g.gain.value = 0.2; o.connect(g).connect(c.destination); o.start(); document.title = c.state; } if (location.search) suena();</script>")
    def browser(name, id):
        l = until(lambda: (x := now()) and id in x and x, 20) or now(); print("  · suena:", heard(), list(l.values())); check(id in l and l[id]["name"] == name, f"{name}: sale con su nombre", list(l)); r = m.ask(t="volume", app=id, name=name, vol=0.5); check(r.get("ok") and sounds(0.25, 0, 8), f"{name}: se baja", (r, heard())); m.ask(t="volume", app=id, name=name, vol=1)
    sh("open", "-na", "Google Chrome", "--args", f"--user-data-dir={tmp}/chrome", "--no-first-run", "--autoplay-policy=no-user-gesture-required", f"file://{tmp}/tono.html?ya"); browser("Google Chrome", "com.google.chrome"); sh("pkill", "-f", "Google Chrome"); time.sleep(1)
    sh("sudo", "safaridriver", "--enable"); driver = subprocess.Popen(["safaridriver", "-p", "4445"]); srv2 = subprocess.Popen([sys.executable, "-m", "http.server", "4446", "-d", str(tmp)], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL); time.sleep(2)
    def wd(path, body={}): return json.load(urllib.request.urlopen(urllib.request.Request("http://127.0.0.1:4445/session" + path, json.dumps(body).encode(), {"Content-Type": "application/json"}), timeout=60))["value"]
    try: sid = "/" + wd("", {"capabilities": {}})["sessionId"]; wd(sid + "/url", {"url": "http://127.0.0.1:4446/tono.html"}); e = wd(sid + "/element", {"using": "css selector", "value": "button"}); wd(sid + "/element/" + list(e.values())[0] + "/click"); browser("Safari", "com.apple.safari")
    except Exception as x: check(False, "Safari", repr(x)); print(getattr(x, "read", lambda: b"")())
    driver.kill(); srv2.kill(); sh("pkill", "-x", "Safari"); time.sleep(1)
    multi = subprocess.Popen([str(tmp / "sonido"), "multi"], stdout=subprocess.PIPE, text=True); print("  ·", multi.stdout.readline().strip(), multi.stdout.readline().strip()); time.sleep(1); musica(); juego(); check(sounds(0.64, 1, 10), "con una salida múltiple, también", heard())
    r = m.ask(t="volume", app=B, name="", vol=0.5); check(sounds(0.64, 0.25), "los dos", (r, heard())); sh("pkill", "-f", "Oido.app"); sh("pkill", "-f", "Obs.app"); time.sleep(2); foto("indicador"); multi.kill(); m.close()
except Exception as e: check(False, "la prueba ha llegado al final", repr(e))
finally:
    for n in ("sonido", "sdm-escritorio", "SDM"): sh("pkill", "-x", n)
print(sh("bash", "-c", f"cat {tmp}/Obs.txt; ls -t ~/Library/Logs/DiagnosticReports | head").stdout)
print("".join(open(LOG).readlines()[-40:]) if LOG.exists() else "sin diario")
print("TODO CORRECTO" if not bad else f"FALLOS {bad}"); sys.exit(bool(bad))
