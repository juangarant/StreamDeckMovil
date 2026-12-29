#!/usr/bin/env python3
"""Pruebas de SDM Escritorio de principio a fin, con un móvil simulado, en Windows, macOS y Linux.

  python3 prueba.py <programa> [dirección del móvil simulado, por defecto 127.0.0.2]

Abre la app de verdad (la misma que se publica), hace de móvil y comprueba lo que contesta, lo que tarda,
lo que gasta y que rechaza lo que tiene que rechazar. Sale con error si algo falla: así no se publica.
"""
import base64, http.client, io, json, math, os, platform, re, shutil, socket, struct, subprocess, sys, threading, time, wave
from concurrent.futures import ThreadPoolExecutor
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

SYS = {"Windows": "windows", "Darwin": "mac"}.get(platform.system(), "linux")
EXE, PHONE = sys.argv[1], (sys.argv[2] if len(sys.argv) > 2 else "127.0.0.2")
HOME = Path(os.environ["LOCALAPPDATA"]) / "SDM" if SYS == "windows" else Path.home() / ("Library/Application Support/SDM" if SYS == "mac" else ".local/share/sdm")
LOG = HOME / "sdm.log"
fails, notes = [], []
SLOW = SYS == "windows" and platform.machine().upper() == "ARM64"  # la app es para Intel, y un Windows ARM la traduce: la primera vez tarda más
try: sys.stdout.reconfigure(encoding="utf-8")
except Exception: pass


def check(ok, what, extra=""):
    print(("  ✓ " if ok else "  ✗ ") + what + (f"  [{extra}]" if extra != "" else ""), flush=True)
    if not ok: fails.append(what)
    return ok


def measure(what, value, limit=None):
    notes.append((what, value))
    if limit is None: print(f"  · {what}: {value}", flush=True)
    else: check(float(str(value).split()[0]) <= limit, what, f"{value}, máximo {limit}")


def tone(seconds=0.4):
    b = io.BytesIO()
    with wave.open(b, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(44100)
        w.writeframes(b"".join(struct.pack("<h", int(3000 * math.sin(i / 20))) for i in range(int(44100 * seconds))))
    return b.getvalue()


class Web(BaseHTTPRequestHandler):
    """Lo que sirve el móvil en el puerto 7880: el editor, los sonidos y las peticiones del editor."""
    hits, sounds = [], {}
    protocol_version = "HTTP/1.1"
    def log_message(self, *a): pass
    def answer(self, code, body, kind="application/json"):
        self.send_response(code); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(body)))
        self.send_header("Connection", "close"); self.end_headers(); self.wfile.write(body); self.close_connection = True
    def allowed(self):
        if self.headers.get("Host") in ("localhost:7880", "127.0.0.1:7880", "192.168.77.1:7880", "192.168.77.1"): return True
        self.answer(403, b'{"error":"host"}'); return False
    def do_GET(self):
        Web.hits.append(self.path)
        if not self.allowed(): return
        if self.path.startswith("/sonidos/"):
            d = Web.sounds.get(self.path[9:]); return self.answer(200, d, "audio/wav") if d else self.answer(404, b"{}")
        self.answer(200, b"<!doctype html><title>SDM</title>editor", "text/html")
    def do_POST(self):
        n = int(self.headers.get("Content-Length", 0)); left = n
        while left > 0:
            d = self.rfile.read(min(65536, left))
            if not d: return
            left -= len(d)
        if self.allowed(): self.answer(200, json.dumps({"n": n}).encode())


class Phone:
    """El otro extremo de la conexión de la app (puerto 7881)."""
    def __init__(self):
        self.srv = socket.socket(); self.srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        self.srv.bind((PHONE, 7881)); self.srv.listen(4); self.c = None; self.id = 0; self.data = []
        threading.Thread(target=self.beat, daemon=True).start()
    def beat(self):  # el móvil de verdad manda un «ping» cada 10 s
        while True:
            time.sleep(8)
            try: self.send(t="ping")
            except Exception: pass
    def accept(self, timeout=20):
        self.srv.settimeout(timeout); c, _ = self.srv.accept(); c.settimeout(20); c.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        self.c, self.f, self.waiting, self.active, self.pongs = c, c.makefile("rb"), {}, [], threading.Semaphore(0)
        hello = json.loads(self.f.readline()); self.send(t="watch", on=False)
        threading.Thread(target=self.read, args=(self.f, self.waiting, self.active, self.pongs, self.data), daemon=True).start()
        return hello
    @staticmethod
    def read(f, waiting, active, pongs, data):
        try:
            for l in f:
                m = json.loads(l)
                if m["t"] == "reply": waiting[m["id"]] = m
                elif m["t"] == "active": active.append((time.perf_counter(), m))
                elif m["t"] == "pong": pongs.release()
                else: data.append(m)
        except Exception: pass
    def send(self, **m): self.c.sendall((json.dumps(m) + "\n").encode())
    def ask(self, timeout=15, **m):
        self.id += 1; k = str(self.id); w = self.waiting; t = time.perf_counter(); self.send(id=k, **m)
        while k not in w:
            if time.perf_counter() - t > timeout: return {"error": "sin respuesta"}, (time.perf_counter() - t) * 1000
            time.sleep(0.0005)
        return w.pop(k), (time.perf_counter() - t) * 1000
    def wait_data(self, t, want=lambda m: True, timeout=8):
        """El primer dato de ese tipo que cumpla «want» (o None)."""
        end = time.perf_counter() + timeout
        while time.perf_counter() < end:
            for m in list(self.data):
                if m["t"] == t and want(m): return m
            time.sleep(0.01)
    def wait_active(self, since, want=None, timeout=12):
        t = time.perf_counter()
        while time.perf_counter() - t < timeout:
            for at, m in self.active:
                if at >= since and (want is None or want(m)): return at, m
            time.sleep(0.005)
        return None, None


def marco():
    """En Windows, qué hay delante: su clase, su título y, si es un marco de la Tienda, el programa de dentro."""
    import ctypes as C
    from ctypes import wintypes as W
    u, k = C.windll.user32, C.windll.kernel32; u.GetForegroundWindow.restype = u.FindWindowExW.restype = W.HWND; u.FindWindowExW.argtypes = [W.HWND, W.HWND, W.LPCWSTR, W.LPCWSTR]; k.OpenProcess.restype = W.HANDLE
    def quien(h):
        pid = W.DWORD(); u.GetWindowThreadProcessId(W.HWND(h), C.byref(pid)); p = k.OpenProcess(0x1000, False, pid); b = C.create_unicode_buffer(600); n = W.DWORD(600); k.QueryFullProcessImageNameW(W.HANDLE(p), 0, b, C.byref(n)); k.CloseHandle(W.HANDLE(p)); return b.value.split("\\")[-1]
    h = u.GetForegroundWindow()
    if not h: return "nada"
    c, t = C.create_unicode_buffer(200), C.create_unicode_buffer(200); u.GetClassNameW(W.HWND(h), c, 200); u.GetWindowTextW(W.HWND(h), t, 200); d = u.FindWindowExW(h, None, "Windows.UI.Core.CoreWindow", None)
    return f"{quien(h)} {c.value} «{t.value}»" + (f" · dentro, {quien(d)}" if d else "")


def startfile(what):
    """Abre algo en Windows como lo abriría una persona. Solo puede ponerlo delante quien acaba de usar el teclado o el ratón: se mueve cero píxeles."""
    import ctypes
    ctypes.windll.user32.mouse_event(1, 0, 0, 0, 0); ctypes.windll.user32.AllowSetForegroundWindow(-1); os.startfile(what)


def type_key():
    """Pulsa una «x», como la persona que está escribiendo en otra ventana."""
    import ctypes as C
    if SYS == "windows":
        for up in (0, 2): C.windll.user32.keybd_event(0x58, 0, up, 0)
    else:
        cg = C.CDLL("/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics"); cg.CGEventCreateKeyboardEvent.restype = C.c_void_p
        cg.CGEventCreateKeyboardEvent.argtypes = [C.c_void_p, C.c_uint16, C.c_bool]; cg.CGEventPost.argtypes = [C.c_uint32, C.c_void_p]
        for down in (True, False): cg.CGEventPost(0, cg.CGEventCreateKeyboardEvent(None, 7, down))


def sh(*a, timeout=60): return subprocess.run(a, capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=timeout).stdout
def pids():
    if SYS == "windows": return [int(l.split('","')[1]) for l in sh("tasklist", "/FO", "CSV", "/NH", "/FI", f"IMAGENAME eq {APP.name}").splitlines() if l.startswith('"')]
    # En Mac, la app solo espera a su programa (launcher.rs): cuenta el programa.
    ps = [l.split(None, 3) for l in sh("ps", "-axo", "pid=,ppid=,stat=,comm=").splitlines()]
    mine = {int(a): int(b) for a, b, st, c in ps if "Z" not in st and c.split("/")[-1].strip() in ("sdm-escritorio", "SDM")}  # Z: ya cerrado
    return [p for p in mine if p not in mine.values()]
def usage(pid):
    """(segundos de procesador, MB de memoria)"""
    if SYS == "windows":
        a = sh("powershell", "-NoProfile", "-Command", f"$p=Get-Process -Id {pid}; [string]::Format([cultureinfo]::InvariantCulture,'{{0}} {{1}}',$p.TotalProcessorTime.TotalSeconds,$p.PrivateMemorySize64/1MB)").split()
        return float(a[0]), float(a[1])
    if SYS == "linux":
        s = Path(f"/proc/{pid}/stat").read_text().rsplit(")", 1)[1].split(); st = Path(f"/proc/{pid}/status").read_text()
        return (int(s[11]) + int(s[12])) / os.sysconf("SC_CLK_TCK"), int(re.search(r"RssAnon:\s+(\d+)", st)[1]) / 1024
    t, rss = sh("ps", "-o", "time=,rss=", "-p", str(pid)).split(); parts = [float(x) for x in t.split(":")]
    return sum(v * 60 ** i for i, v in enumerate(reversed(parts))), int(rss) / 1024
def logtext(): return LOG.read_text(encoding="utf-8", errors="replace") if LOG.exists() else ""
def web(method="GET", path="/", host="localhost:7880", body=None, timeout=20, port_ip="127.0.0.1"):
    c = http.client.HTTPConnection(port_ip, 7880, timeout=timeout); t = time.perf_counter()
    try:
        c.putrequest(method, path, skip_host=True); c.putheader("Host", host)
        if body is not None: c.putheader("Content-Length", str(len(body))); c.putheader("X-SDM", "1")
        c.endheaders(body); r = c.getresponse(); d = r.read(); return r.status, d, (time.perf_counter() - t) * 1000
    finally: c.close()
def start(*args):
    env = {**os.environ, "SDM_MOVIL": PHONE}
    return subprocess.Popen([str(APP), *args], env=env, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


APP = Path(EXE).resolve()
UPDATED = [p for p in (HOME / "versiones").glob("*/SDM")] if SYS == "mac" else []  # ya actualizada
print(f"== {platform.platform()} · {APP}" + (f" · actualizada: {UPDATED}" if UPDATED else ""))
class Server(ThreadingHTTPServer):
    daemon_threads = True; request_queue_size = 256
    def handle_error(self, *a): pass  # conexiones cortadas a propósito
threading.Thread(target=Server((PHONE, 7880), Web).serve_forever, daemon=True).start()
ph = Phone()

# En Mac se pasa dos veces seguidas (antes y después de actualizarse): lo que guardó la primera no cuenta en la segunda.
shutil.rmtree(HOME / "sonidos", ignore_errors=True); LOG.unlink(missing_ok=True)

print("— Instalar y conectar")
t0 = time.perf_counter(); start()
hello = ph.accept(40)
measure("de abrir la app por primera vez a conectada (ms)", f"{(time.perf_counter() - t0) * 1000:.0f}", 15000)
check(hello.get("app") == "sdm-escritorio" and hello.get("os") == SYS, "saluda con su sistema", json.dumps(hello))
time.sleep(1.5)
if UPDATED: check(any(str(hello.get("build")) in p.parts for p in UPDATED), "la app abre la versión actualizada", hello.get("build"))
if SYS == "windows": APP = HOME / "sdm-escritorio.exe"
elif SYS == "linux": APP = Path.home() / ".local/bin/sdm-escritorio"
check(len(pids()) == 1, "queda una sola copia funcionando", pids())
if SYS == "windows":
    run = sh("reg", "query", r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run", "/v", "SDM")
    check(str(APP).lower() in run.lower(), "arranca con Windows")
    lnk = Path(os.environ["APPDATA"]) / r"Microsoft\Windows\Start Menu\Programs\SDM Escritorio.lnk"
    target = sh("powershell", "-NoProfile", "-Command", f"(New-Object -ComObject WScript.Shell).CreateShortcut('{lnk}').TargetPath").strip()
    check(target.lower() == str(APP).lower(), "acceso directo en el menú Inicio", target)
    zone = sh("powershell", "-NoProfile", "-Command", f"[bool](Get-Item -LiteralPath '{APP}' -Stream Zone.Identifier -ErrorAction SilentlyContinue)").strip()
    check(zone == "False", "la copia instalada no arrastra la marca de «descargado de internet»", zone)
elif SYS == "mac":
    pl = Path.home() / "Library/LaunchAgents/org.sdm.escritorio.plist"
    txt = pl.read_text() if pl.exists() else ""
    check(str(APP) in txt and "Interactive" in txt, "arranca con el Mac y sin ir frenada")
    check(subprocess.run(["plutil", "-lint", str(pl)], capture_output=True).returncode == 0, "el archivo de arranque es válido")
    import barra; seen = barra.icono("barra-color"); check(seen is not False, "el icono está en la barra de menús, en color", "macOS no deja hacer la foto" if seen is None else "")
else: check((Path.home() / ".config/autostart/sdm-escritorio.desktop").exists(), "arranca con la sesión")

print("— Rapidez")
rtt = []
for _ in range(300):
    while ph.pongs.acquire(blocking=False): pass
    t = time.perf_counter(); ph.send(t="ping"); ph.pongs.acquire(timeout=5); rtt.append((time.perf_counter() - t) * 1000)
rtt.sort(); measure("ida y vuelta de un mensaje, mediana (ms)", f"{rtt[150]:.2f}", 5); measure("ida y vuelta, el 1 % peor (ms)", f"{rtt[297]:.2f}", 40)
r, ms = ph.ask(t="apps"); apps = r.get("apps", [])
measure("lista de aplicaciones (ms)", f"{ms:.0f}", 1500)
names = {a["name"]: a["id"] for a in apps}
check(len(apps) >= (15 if SYS != "linux" else 0) and all(a["id"] and a["name"] for a in apps), "lista de aplicaciones", len(apps))
print("   ", ", ".join(sorted(names)[:60]))
if SYS == "mac": check(any(n in names for n in ("Safari",)) and "Finder" in names and not any(n.endswith(".app") for n in names), "están Safari y Finder, sin «.app»"); check("Calculadora" in names, "con sus nombres en español", [n for n in names if n[:3] in ("Cal", "Edi", "Not")])

# El icono de cada una, como lo enseña el sistema. Los primeros, al registro, para verlos.
if apps:
    known = ("Google Chrome", "Firefox", "Navegador web Firefox", "Microsoft Edge", "Safari", "Spotify", "Discord", "Visual Studio Code", "Xcode", "Calculator", "Calculadora", "Notepad", "File Explorer", "Finder", "Settings", "Terminal", "Paint")
    some = sorted(apps, key=lambda a: a["name"] not in known)[:40]; pics, slow = {}, 0
    for a in some: r, ms = ph.ask(t="icon", app=a["id"], name=a["name"]); pics[a["name"]] = base64.b64decode(r.get("png", "")); slow = max(slow, ms)
    ok = {n: b for n, b in pics.items() if b.startswith(b"\x89PNG") and len(b) > 300}
    check(len(ok) >= len(some) * (0.9 if SYS != "linux" else 0.3), "sus iconos", f"{len(ok)} de {len(some)}; sin él: {[n for n in pics if n not in ok][:12]}"); measure("el que más tarda (ms)", f"{slow:.0f}", 3000)
    for i, (n, b) in enumerate(list(ok.items())[:16]): print(f"CAPTURA icono-{i:02}.png {base64.b64encode(b).decode()}", flush=True)
r, _ = ph.ask(t="icon", app="/etc/passwd", name="Ninguna Que Exista"); check("error" in r, "solo de las que hay", r)

print("— Abrir aplicaciones y saber cuál está delante")
ph.send(t="watch", on=True); time.sleep(0.5)
if SYS != "linux":
    pick = [n for n in (("TextEdit", "Editor de Texto", "Calculator", "Calculadora", "Stickies", "Notas adhesivas") if SYS == "mac" else ("Notepad", "Calculator", "Character Map", "Paint", "WordPad", "Task Manager")) if n in names][:3]
    check(len(pick) >= 2, "hay aplicaciones con las que probar", pick)
    for n in pick:
        t = time.perf_counter(); r, ms = ph.ask(t="open", app=names[n]); at, m = ph.wait_active(t)
        check(r.get("ok") is True, f"abre «{n}»", r); measure(f"contesta al abrir «{n}» (ms)", f"{ms:.0f}", 6000 if SLOW else 2500)
        check(at is not None, f"avisa de que está delante", (m or {}).get("name")); 
        if at: measure(f"de pulsar a «{n}» delante (ms)", f"{(at - t) * 1000:.0f}")
        time.sleep(1)
    # Volver a una ya abierta: es el caso de los perfiles automáticos.
    t = time.perf_counter(); ph.ask(t="open", app=names[pick[0]]); at, m = ph.wait_active(t)
    check(at is not None, "avisa al volver a una app ya abierta", (m or {}).get("name"))
    if at: measure("de pulsar a app ya abierta delante (ms)", f"{(at - t) * 1000:.0f}", 3000)
    since = lambda t: [m.get("name") for at, m in ph.active if at >= t]
    if SYS == "mac":  # a veces macOS avisa del cambio cuando él mismo todavía dice que está delante la anterior
        lost = []
        for i in range(1, 25):
            n = pick[i % 2]; t = time.perf_counter(); ph.ask(t="open", app=names[n]); at, m = ph.wait_active(t, lambda m: m["name"] == n, 6)
            if at is None: lost.append((i, n, since(t)))
        check(not lost, "24 cambios seguidos de una app a otra: avisa de todos", lost)
    if SYS == "windows":  # las de la Tienda salen dentro de un marco, que al principio está vacío
        t = time.perf_counter(); startfile("ms-settings:"); at, m = ph.wait_active(t, lambda m: m["app"] == "systemsettings", 25)
        if at is None and "SystemSettings" not in marco():  # hay máquinas en las que «Configuración» no llega a abrirse: vale cualquier otra de la Tienda
            print("  · «Configuración» no se ha abierto aquí:", marco(), "·", sh("tasklist", "/FI", "IMAGENAME eq SystemSettings.exe", "/NH").strip()); sh("taskkill", "/F", "/IM", "CalculatorApp.exe"); time.sleep(1.5)
            t = time.perf_counter(); startfile("calculator:"); at, m = ph.wait_active(t, lambda m: m["app"] == "calculatorapp", 25)
        check(at is not None, "avisa de las apps de la Tienda, que aparecen después que su marco (ms)", f"{(at - t) * 1000:.0f} · {m['name']}" if at else (since(t), marco()))
        sh("taskkill", "/F", "/IM", "SystemSettings.exe"); time.sleep(1)
    # Lo normal es estar escribiendo en otra ventana. Entonces Windows deja detrás lo que abre un programa que está en segundo plano.
    for what, ask, app in (("una aplicación", dict(t="open", app=names[pick[1]]), None), ("una carpeta", dict(t="folder", path="C:\\Windows" if SYS == "windows" else "/Applications"), "explorer finder"),
                           ("una web", dict(t="url", url="http://127.0.0.2:7880/"), "msedge firefox chrome safari google chrome"), ("otra web, con el navegador abierto,", dict(t="url", url="http://127.0.0.2:7880/otra"), "msedge firefox chrome safari google chrome")):
        t = time.perf_counter(); ph.ask(t="open", app=names[pick[0]]); ph.wait_active(t, timeout=6); time.sleep(0.7); type_key(); time.sleep(0.4)
        t = time.perf_counter(); r, _ = ph.ask(**ask); at, m = ph.wait_active(t, lambda m: app is None or m["app"] in app, 15)
        check(r.get("ok") is True and at is not None, f"escribiendo en otra ventana, {what} sale delante (ms)", f"{(at - t) * 1000:.0f} · {m['name']}" if at else (r, since(t)))
        time.sleep(1)
    if SYS == "windows": [sh("taskkill", "/F", "/IM", f"{n}.exe") for n in ("msedge", "firefox", "chrome")]  # lo ha abierto esta prueba
    else: sh("pkill", "-x", "Safari")
    rec = ph.ask(t="recent")[0].get("apps", []); check(len(rec) >= 2, "recuerda las últimas aplicaciones", [a["name"] for a in rec][:6])

    print("— Teclas y páginas creadas en Ubuntu")
    D = "/usr/share/applications/"; FF, CALC = "/var/lib/snapd/desktop/applications/firefox_firefox.desktop", D + "org.gnome.Calculator.desktop"
    want = {FF: ("Navegador web Firefox", "Firefox"), D + "google-chrome.desktop": ("Google Chrome", "Google Chrome"), D + "org.gnome.Nautilus.desktop": ("Archivos", "File Explorer Explorador de archivos Finder"),
            D + "org.gnome.Ptyxis.desktop": ("Terminal", "Windows Terminal Command Prompt"), CALC: ("Calculadora", "Calculator Calculadora"), D + "org.gnome.TextEditor.desktop": ("Editor de texto", "Notepad TextEdit Editor de Texto"),
            D + "org.gnome.Characters.desktop": ("Caracteres", None)}
    same = ph.ask(t="apps", keys=[dict(app=i, name=n) for i, (n, _) in want.items()])[0].get("same", {})
    for i, (n, w) in want.items(): got = (same.get(i) or {}).get("name"); check(i in same and (got in w if w and got else got == w), f"«{n}» de Ubuntu aquí es", got)
    ph.send(t="watch", on=True, apps=["org.mozilla.firefox", "org.gnome.calculator"]); time.sleep(0.3)
    for n, i, a in (("Navegador web Firefox", FF, "org.mozilla.firefox"), ("", CALC, "org.gnome.calculator")):
        t = time.perf_counter(); r, ms = ph.ask(t="open", app=i, **({"name": n} if n else {})); at, m = ph.wait_active(t, lambda m: m["app"] == a, 40)
        check(r.get("ok") is True and at is not None, f"la tecla «{n or 'Calculadora (sin nombre, de un móvil sin actualizar)'}» de Ubuntu la abre aquí, y su página salta sola", m or (r, since(t)))
        if at: measure("de pulsar a tenerla delante (ms)", f"{(at - t) * 1000:.0f}")
        # La primera vez, Firefox enseña antes una ventanita, la cierra y pone delante la de verdad: tapa lo que se abra en medio.
        end = time.time() + 30
        while SYS == "windows" and i == FF and "MozillaWindowClass" not in marco() and time.time() < end: time.sleep(0.2)
        time.sleep(1)
    r, _ = ph.ask(t="open", app=D + "org.gnome.Characters.desktop", name="Caracteres"); check("«Caracteres» no está instalada" in r.get("error", ""), "si no está, lo dice", r)
    if SYS == "windows": sh("taskkill", "/F", "/IM", "firefox.exe")  # la ha abierto esta prueba
    else: sh("pkill", "-x", "firefox")

print("— Lo que no debe hacer")
bad = [("open", {"app": "/bin/sh"}), ("open", {"app": "..\\..\\whoami.exe"}), ("open", {"app": ""}), ("open", {}), ("open", {"app": 5}),
       ("url", {"url": "file:///etc/passwd"}), ("url", {"url": "javascript:alert(1)"}), ("url", {"url": "steam://run/1"}), ("url", {"url": "-a Calculator"}), ("url", {"url": "http://a b"}),
       ("folder", {"path": "\\\\127.0.0.1\\C$"} if SYS == "windows" else {"path": "relativa"}), ("folder", {"path": "/no/existe"}), ("folder", {"path": "-a"}), ("folder", {"path": str(APP)}),
       ("sound", {"file": "../../../etc/passwd"}), ("sound", {"file": "a.wav:oculto"}), ("sound", {"file": "x\r\nHost: y"}), ("sound", {"file": "noexiste.wav"})]
for t, a in bad:
    r, _ = ph.ask(t=t, **a); check("error" in r and r["error"] != "sin respuesta", f"rechaza {t} {json.dumps(a)[:50]}", r.get("error", r))
ph.c.sendall(b'no es json\n{"t":5}\n[]\n"x"\n{"t":"raro","id":1}\n' + b"[" * 5000 + b"\n")
check("error" not in ph.ask(t="recent")[0], "sigue bien tras mensajes sin sentido")

print("— Sonidos")
Web.sounds["uno.wav"] = tone(); Web.sounds["dos%20%C3%B1.wav"] = tone(0.2); Web.hits.clear()
f1, f2 = dict(file="uno.wav", size=len(tone()), mod=111), dict(file="dos ñ.wav", size=len(tone(0.2)), mod=222)
ph.send(t="sounds", files=[f1, f2])
for _ in range(100):
    if len([h for h in Web.hits if "sonidos" in h]) >= 2: break
    time.sleep(0.05)
time.sleep(2.5); check(sorted(h for h in Web.hits if "sonidos" in h) == ["/sonidos/dos%20%C3%B1.wav", "/sonidos/uno.wav"], "copia los sonidos al conectar", Web.hits)
Web.hits.clear(); r, ms = ph.ask(t="sound", volume=0.2, **f1); audio = r.get("ok") is True
check(audio or SYS != "mac", "suena", r); check(not Web.hits, "sin volver a pedirlo al móvil", Web.hits); measure("primer sonido tras conectar (ms)", f"{ms:.0f}")
if audio:
    many = sorted(ph.ask(t="sound", volume=0.05, **f2)[1] for _ in range(12)); measure("siguientes sonidos, mediana (ms)", f"{many[6]:.1f}", 30)
else: check("error" in r, "si no hay salida de audio lo dice (y el móvil prueba por OBS)", r)
ph.ask(t="sound", volume=0.2, file="uno.wav", size=f1["size"], mod=333); check(len(Web.hits) == 1, "si el sonido cambia en el móvil, lo pide otra vez", Web.hits)
Web.sounds["roto.mp3"] = b"esto no es un sonido" * 50; r, _ = ph.ask(t="sound", file="roto.mp3", size=1000, mod=1); check("error" in r, "un archivo roto da error y nada más", r.get("error"))
ph.send(t="stop_sounds"); time.sleep(0.5)
ph.send(t="sounds", files=[f1]); time.sleep(0.6); left = os.listdir(HOME / "sonidos"); check(len(left) == 1, "borra los que ya no se usan", left)

print("— Micrófono")
a, ms = ph.ask(t="mic"); b, _ = ph.ask(t="mic")
if SYS == "mac": check(a.get("ok") and b.get("ok") and a["muted"] != b["muted"], "silencia y vuelve a activar", [a, b]); measure("silenciar el micrófono (ms)", f"{ms:.0f}", 100)
else: print("  · en esta máquina:", a, b)

print("— Datos del ordenador en las teclas")
import base64
PNG = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")
time.sleep(1.5); check(not ph.data, "sin teclas que los enseñen, no manda nada", ph.data[:3])
t = time.perf_counter(); ph.send(t="follow", stats=True, media=True, output=True); s = ph.wait_data("stats")
check(s is not None and 0 <= s.get("cpu", -1) <= 100 and 5 <= s.get("mem", -1) <= 100, "procesador y memoria", s); measure("en llegar (ms)", f"{(time.perf_counter() - t) * 1000:.0f}", 2500)
if SYS == "mac": check(s and 0 <= s.get("heat", -1) <= 3, "y si está caliente", s)
work = [subprocess.Popen([sys.executable, "-c", "import time; e = time.time() + 7\nwhile time.time() < e: pass"]) for _ in range(os.cpu_count())]
check(ph.wait_data("stats", lambda m: m.get("cpu", 0) >= 85, 8) is not None, "con todos los núcleos trabajando, se nota", [m.get("cpu") for m in ph.data if m["t"] == "stats"]); [w.wait() for w in work]
o, ms = ph.ask(t="outputs"); outs = o.get("outputs", []); now = ph.wait_data("output"); print("  · salidas de sonido:", outs)
check(o.get("ok") is True and now is not None and sum(x["on"] for x in outs) == (1 if outs else 0) and (not outs or now["name"] == next(x["name"] for x in outs if x["on"])), "las salidas de sonido y cuál está puesta", (o, now))
r, ms = ph.ask(t="output", outs=[]); check((r.get("ok") is True) if outs else "error" in r, "pasa a la siguiente", r)
if len(outs) > 1:
    check(ph.wait_data("output", lambda m: m["name"] == r["name"] != now["name"]) is not None, "y se ve en la tecla", r); measure("cambiar de salida (ms)", f"{ms:.0f}", 500)
    back = next(x for x in outs if x["on"]); r = ph.ask(t="output", outs=[{"id": back["id"], "name": back["name"]}])[0]; check(r.get("name") == back["name"], "y vuelve a la de antes", r)
r = ph.ask(t="output", outs=[{"id": "no", "name": "No existe"}])[0]; check("error" in r, "si no está conectada, lo dice", r)
def song(title, playing, artist="Rick Astley", timeout=8): return ph.wait_data("media", lambda m: m["title"] == title and m["playing"] == playing and m["artist"] == artist, timeout)
if SYS == "mac":  # como avisan Spotify y Música
    def tell(name, **info):
        js = "ObjC.import('Foundation'); $.NSDistributedNotificationCenter.defaultCenter.postNotificationNameObjectUserInfoDeliverImmediately(%s, $(), $(%s), true); delay(0.2)" % (json.dumps(name), json.dumps(info))
        sh("osascript", "-l", "JavaScript", "-e", js)
    SPOT, RICK = "com.spotify.client.PlaybackStateChanged", {"Name": "Never Gonna «Give» You Up ñ", "Artist": "Rick Astley", "Track ID": "spotify:track:4uLU6hMCjMI75M1A2tKUQC"}
    t = time.perf_counter(); tell(SPOT, **RICK, **{"Player State": "Playing"}); m = song(RICK["Name"], True); check(m is not None, "lo que suena en Spotify", [x for x in ph.data if x["t"] == "media"])
    c = ph.wait_data("cover", timeout=9); print("  · su carátula:", c and (c["id"], len(c["data"])))
    tell("com.apple.Music.playerInfo", Name="Otra", Artist="Rick Astley", **{"Player State": "Paused"}); time.sleep(0.5); check(song("Otra", False, timeout=0.2) is None, "Música en pausa no tapa a Spotify sonando")
    tell(SPOT, **RICK, **{"Player State": "Paused"}); check(song(RICK["Name"], False) is not None, "y al pausar")
    try: found = json.loads(sh("curl", "-fsS", "--max-time", "10", "https://itunes.apple.com/search?term=rick+astley+never+gonna&entity=song&limit=1"))["results"][0]["trackId"]
    except Exception: found = None
    tell("com.apple.Music.playerInfo", Name="La de Música", Artist="Rick Astley", **{"Player State": "Playing", "Store URL": f"itmss://itunes.com/album?p=1&i={found}"}); m = song("La de Música", True); check(m is not None, "lo que suena en Música")
    c = m and ph.wait_data("cover", lambda x: x["id"] == m["id"], 9); print("  · su carátula:", found, c and len(c["data"]))
if SYS == "windows":  # un reproductor de verdad, con sus mandos de Windows
    class Pic(BaseHTTPRequestHandler):
        def log_message(self, *a): pass
        def do_GET(self): self.send_response(200); self.send_header("Content-Type", "image/png"); self.send_header("Content-Length", str(len(PNG))); self.end_headers(); self.wfile.write(PNG)
    pic = ThreadingHTTPServer(("127.0.0.1", 0), Pic); threading.Thread(target=pic.serve_forever, daemon=True).start()
    seen = HOME.parent / "sdm-suena.visto"; ps = HOME.parent / "sdm-suena.ps1"; ps.write_text("""$ErrorActionPreference = 'Stop'
[Windows.Media.Playback.MediaPlayer,Windows.Media.Playback,ContentType=WindowsRuntime] | Out-Null
[Windows.Storage.Streams.RandomAccessStreamReference,Windows.Storage.Streams,ContentType=WindowsRuntime] | Out-Null
$p = [Windows.Media.Playback.MediaPlayer]::new(); $p.CommandManager.IsEnabled = $false
$s = $p.SystemMediaTransportControls; $s.IsEnabled = $true; $s.IsPlayEnabled = $true; $s.IsPauseEnabled = $true
$u = $s.DisplayUpdater; $u.Type = 'Music'; $u.MusicProperties.Title = 'Never Gonna'; $u.MusicProperties.Artist = 'Rick Astley'
$u.Thumbnail = [Windows.Storage.Streams.RandomAccessStreamReference]::CreateFromUri([Uri]'http://127.0.0.1:%d/c.png')
$u.Update(); $s.PlaybackStatus = 'Playing'; 'suena'; for ($i = 0; $i -lt 400 -and -not (Test-Path '%s'); $i++) { Start-Sleep -Milliseconds 100 }; $s.PlaybackStatus = 'Paused'; 'pausa'; Start-Sleep 4
""" % (pic.server_port, seen), encoding="utf-8-sig")
    pl = subprocess.Popen(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(ps)], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, errors="replace")
    # Suena hasta que se ve: la primera vez, Windows puede tardar más de 9 segundos en apuntar a un reproductor.
    t = time.perf_counter(); m = song("Never Gonna", True, timeout=35); measure("de abrir el reproductor a verse en el móvil (ms)", f"{(time.perf_counter() - t) * 1000:.0f}"); c = m and ph.wait_data("cover", lambda x: x["id"] == m["id"], 6); seen.touch(); paused = song("Never Gonna", False, timeout=15); out = pl.communicate(timeout=60)[0]; ps.unlink(); seen.unlink()
    check(m is not None, "lo que suena en cualquier programa", out.strip()[-900:]); check(c is not None, "con su carátula", c and len(c["data"])); check(paused is not None, "y al pausar")
ph.send(t="follow"); time.sleep(1.5); ph.data.clear(); time.sleep(3); check(not ph.data, "sin esas teclas, deja de mandar", ph.data[:3])

print("— Puente con OBS")
OBS = socket.create_server(("127.0.0.1", 0)); PORT = OBS.getsockname()[1]
def echo(c):  # un OBS de mentira: devuelve lo que recibe
    try:
        while d := c.recv(65536): c.sendall(d)
    except OSError: pass
    c.close()
def obs():
    while True: threading.Thread(target=echo, args=(OBS.accept()[0],), daemon=True).start()
threading.Thread(target=obs, daemon=True).start()
def tunnel():
    ph.id += 1; ph.send(t="obs", id=str(ph.id), port=PORT); ph.srv.settimeout(10); c, _ = ph.srv.accept(); c.settimeout(10)
    return c, json.loads(c.makefile("rb").readline()) == {"t": "tunnel", "key": str(ph.id)}
def through(c, d):
    threading.Thread(target=c.sendall, args=(d,), daemon=True).start(); got = b""
    while len(got) < len(d) and (x := c.recv(65536)): got += x
    return got == d
def handles():
    """Conexiones, archivos… que tiene abiertos la app."""
    if SYS == "windows": return int(sh("powershell", "-NoProfile", "-Command", f"(Get-Process -Id {pids()[0]}).HandleCount"))
    return len(os.listdir(f"/proc/{pids()[0]}/fd")) if SYS == "linux" else len(sh("lsof", "-p", str(pids()[0])).splitlines())
c, key = tunnel(); check(key and through(c, os.urandom(2_000_000)), "lleva la conexión del móvil hasta OBS, sin perder nada"); c.close()
time.sleep(1); n0 = handles(); good = 0
for _ in range(60): c, key = tunnel(); good += key and through(c, b"hola"); c.close()
time.sleep(2); n1 = handles(); check(good == 60 and n1 - n0 < 20, "60 conexiones seguidas: al terminar no se queda ninguna abierta", f"{n0} → {n1}")
with socket.create_server(("127.0.0.1", 0)) as x: closed = x.getsockname()[1]
for port in (closed, 22, 70000, "x"): r, _ = ph.ask(t="obs", port=port); check("error" in r and r["error"] != "sin respuesta", f"si no hay OBS, lo dice (puerto {port})", r)

print("— Editor en localhost")
s, d, ms = web(); check(s == 200 and b"editor" in d, "abre el editor"); measure("editor a través de la app (ms)", f"{ms:.1f}", 300)
check(web(host="malo.com")[0] == 403 and web(host="malo.com:7880")[0] == 403, "rechaza a una web ajena")
big = os.urandom(12_000_000); s, d, ms = web("POST", "/api/upload", body=big); check(s == 200 and json.loads(d)["n"] == len(big), "sube 12 MB enteros", f"{ms:.0f} ms")
def one(_):
    try: return web(timeout=15)[0]
    except Exception as e: return type(e).__name__
with ThreadPoolExecutor(30) as ex: res = list(ex.map(one, range(300)))
check(res.count(200) == 300, "300 peticiones seguidas, 30 a la vez", {x: res.count(x) for x in set(res)})
idle = []
for _ in range(200):
    try: x = socket.create_connection(("127.0.0.1", 7880), 3); idle.append(x)
    except OSError: break
time.sleep(0.5); [x.close() for x in idle]; time.sleep(0.7); check(web()[0] == 200, "aguanta 200 conexiones que no dicen nada")
try: lan = socket.create_connection((socket.gethostbyname(socket.gethostname()), 7880), 2); lan.close(); check(socket.gethostbyname(socket.gethostname()).startswith("127."), "no escucha en la red")
except OSError: check(True, "no escucha en la red")

p = pids()[0]
if os.environ.get("SDM_RAPIDA"): mem = usage(p)[1]  # el gasto se mide en otra pasada
else:
    print("— Gasto en reposo")
    time.sleep(22); c0, _ = usage(p); time.sleep(15); c1, mem = usage(p)
    measure("procesador en reposo, conectada (%)", f"{(c1 - c0) / 15 * 100:.2f}", 0.7); measure("memoria propia (MB)", f"{mem:.0f}", 90 if SYS == "mac" else 60 if SLOW else 40)  # traducida, ocupa más
    if SYS == "mac":
        b0, _ = usage(boss := int(sh("ps", "-o", "ppid=", "-p", str(p)))); time.sleep(5); b1, bm = usage(boss)
        measure("la app que espera al programa: procesador (%)", f"{(b1 - b0) / 5 * 100:.2f}", 0.2); measure("y memoria, contando la compartida con el sistema (MB)", f"{bm:.0f}", 60)

check("Desconectado" not in logtext(), "no se ha soltado en todo este rato")
if audio: measure("sonido tras un rato en silencio (ms)", f"{ph.ask(t='sound', volume=0.05, **f1)[1]:.0f}")

print("— Reconexión y cierre")
def hang(c):
    try: c.shutdown(socket.SHUT_RDWR)
    except OSError: pass
    c.close()
c, _ = tunnel(); t = time.perf_counter(); hang(ph.c); ph.accept(10); measure("vuelve a conectar tras un corte (ms)", f"{(time.perf_counter() - t) * 1000:.0f}", 4000)
try: cut = c.recv(1) == b""
except OSError as e: cut = not isinstance(e, TimeoutError)
check(cut, "y con el corte se ha cerrado también la conexión con OBS")
try: ph.c.sendall(b"x" * 3_000_000)
except OSError: pass
try: ph.accept(10); check(True, "corta una línea desmesurada y vuelve a conectar")
except Exception as e: check(False, "corta una línea desmesurada y vuelve a conectar", e)
check(usage(pids()[0])[1] < mem + 30, "sin que crezca la memoria")
if SYS == "windows":  # el aviso que manda Windows al despertar
    sh("powershell", "-NoProfile", "-Command", "Add-Type -Name W -Namespace U -MemberDefinition '[DllImport(\"user32.dll\")]public static extern IntPtr FindWindow(string c,string n);[DllImport(\"user32.dll\")]public static extern IntPtr SendMessage(IntPtr h,uint m,IntPtr w,IntPtr l);'; [void][U.W]::SendMessage([U.W]::FindWindow('SDMBandeja','SDM'),0x218,[IntPtr]0x12,[IntPtr]::Zero)")
    t = time.perf_counter()
    try: ph.accept(20); check("ha despertado" in logtext(), "al despertar el ordenador"); measure("vuelve a conectar (ms)", f"{(time.perf_counter() - t) * 1000:.0f}", 2500)
    except Exception as e: check(False, "al despertar el ordenador, reconecta enseguida", e)
    # El icono junto al reloj, también si el Explorador se cierra y se vuelve a abrir.
    def icon(): return sh("powershell", "-NoProfile", "-Command", '''Add-Type -Name I -Namespace U -MemberDefinition '[StructLayout(LayoutKind.Sequential)]public struct ID{public int cb;public IntPtr h;public uint id;public Guid g;}
[DllImport("user32.dll")]public static extern IntPtr FindWindow(string c,string n);[DllImport("shell32.dll")]public static extern int Shell_NotifyIconGetRect(ref ID i,int[] r);'
$i=New-Object U.I+ID; $i.cb=[Runtime.InteropServices.Marshal]::SizeOf($i); $i.h=[U.I]::FindWindow('SDMBandeja','SDM'); $i.id=1; [U.I]::Shell_NotifyIconGetRect([ref]$i,(New-Object int[] 4))''').strip()
    check(icon() == "0", "el icono está junto al reloj", icon())
    sh("taskkill", "/F", "/IM", "explorer.exe"); time.sleep(3); gone = icon()
    if "explorer.exe" not in sh("tasklist"): subprocess.Popen(["explorer.exe"])
    for _ in range(20):
        time.sleep(1)
        if icon() == "0": break
    check(icon() == "0", "y vuelve si el Explorador se reinicia", [gone, icon()])
for junk in (b"", b"GET / HTTP/1.1\r\nHost: localhost\r\n\r\nsalir\r\n", b"x" * 300_000):  # cosas raras en el puerto de control: ni caso
    try:
        with socket.create_connection(("127.0.0.1", 47881), 3) as x: x.sendall(junk)
    except OSError: pass
time.sleep(1); check(len(pids()) == 1, "solo se cierra si se lo pide otra copia de SDM")
before = pids(); start(); ph.accept(20); time.sleep(1.5); after = pids(); check(len(after) == 1 and after != before, "abrirla otra vez sustituye a la anterior", [before, after])
if SYS == "windows":  # desde el menú Inicio: con el móvil puesto, enseña el editor
    Web.hits.clear(); start("--abierta"); ph.accept(20); end = time.time() + 30
    while "/" not in Web.hits and time.time() < end: time.sleep(0.2)
    check("/" in Web.hits, "abrirla a mano enseña el editor en el navegador", Web.hits[:4]); [sh("taskkill", "/F", "/IM", f"{n}.exe") for n in ("msedge", "firefox", "chrome")]
hang(ph.c); ph.srv.close(); time.sleep(1)
s, d, _ = web(); check(s == 503 and "Enchufa" in d.decode(), "sin móvil, el editor lo dice")
if SYS == "mac": check(not barra.icono("barra-gris"), "y el icono de la barra de menús se queda en gris")
text = logtext(); start("--desinstalar", "--silencio"); time.sleep(6)
check(not pids(), "al desinstalar se cierra", pids())
if SYS == "windows": check("SDM" not in sh("reg", "query", r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run") and not APP.exists(), "y no deja rastro")
elif SYS == "mac": check(not pl.exists() and not (HOME / "versiones").exists(), "y no deja el arranque ni las versiones descargadas")
else: check(not APP.exists() and not (Path.home() / ".config/autostart/sdm-escritorio.desktop").exists(), "y no deja rastro")
check(not HOME.exists(), "ni los sonidos copiados, ni el registro", [str(x) for x in HOME.rglob("*")][:9])
text += logtext(); check("Fallo interno" not in text, "sin fallos internos", [l for l in text.splitlines() if "Fallo" in l][:3])

print("\n— Registro de la app"); print("\n".join("    " + l for l in text.splitlines()[-40:]))
if os.environ.get("GITHUB_STEP_SUMMARY"):
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as f:
        f.write(f"### {platform.platform()}\n\n| Medida | Valor |\n|---|---|\n" + "".join(f"| {a} | {b} |\n" for a, b in notes) + ("\n**Fallos:** " + "; ".join(fails) if fails else "\nTodo correcto.") + "\n")
print(f"\n{'FALLOS: ' + str(len(fails)) if fails else 'TODO CORRECTO'}"); [print("  ✗", x) for x in fails]
os._exit(1 if fails else 0)
