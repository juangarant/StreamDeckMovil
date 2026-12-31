#!/usr/bin/env python3
"""¿Se actualiza sola, y aguanta una actualización mala? En Windows, macOS y Linux.

  python3 actualizar.py <copia de pruebas> <programa publicado> <su compilación>

La copia de pruebas es la misma app compilada con SDM_BUILD=1 y SDM_BASE=http://127.0.0.1:8099/: se cree antigua y
busca las actualizaciones en este ordenador. Aquí se le ofrecen, por orden, una descarga manipulada, una versión que
no funciona y la buena, y se comprueba que siempre queda una copia funcionando.
"""
import hashlib, json, os, platform, re, socket, subprocess, sys, threading, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

SYS = {"Windows": "windows", "Darwin": "mac"}.get(platform.system(), "linux")
RELAY = SYS == "mac" or bool(os.environ.get("SDM_RELEVO"))  # la app no se cambia a sí misma: abre la versión nueva
OLD, GOOD, BUILD = Path(sys.argv[1]).resolve(), Path(sys.argv[2]).read_bytes(), int(sys.argv[3])
HOME = Path(os.environ["LOCALAPPDATA"]) / "SDM" if SYS == "windows" else Path.home() / ("Library/Application Support/SDM" if SYS == "mac" else ".local/share/sdm")
LOG, PHONE = HOME / "sdm.log", "127.0.0.2"
ASSET = {"windows": "sdm-escritorio-windows.exe", "linux": "sdm-escritorio-linux"}.get(SYS) if not RELAY else "sdm-escritorio-mac"
fails, files = [], {}
try: sys.stdout.reconfigure(encoding="utf-8")
except Exception: pass


def check(ok, what, extra=""):
    print(("  ✓ " if ok else "  ✗ ") + what + (f"  [{extra}]" if extra != "" else ""), flush=True)
    if not ok: fails.append(what)
def sh(*a): return subprocess.run(a, capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=60).stdout
def copies():
    """Programas de SDM funcionando (la app que solo espera a su programa no cuenta)."""
    if SYS == "windows": return [int(l.split('","')[1]) for l in sh("tasklist", "/FO", "CSV", "/NH").splitlines() if l.lower().startswith('"sdm-escritorio')]
    ps = [l.split(None, 3) for l in sh("ps", "-axo", "pid=,ppid=,stat=,comm=").splitlines()]
    mine = {int(a): int(b) for a, b, st, c in ps if "Z" not in st and c.split("/")[-1].strip() in ("sdm-escritorio", "SDM", OLD.name)}  # Z: ya cerrado
    return [p for p in mine if p not in mine.values()]
def log(): return LOG.read_text(encoding="utf-8", errors="replace") if LOG.exists() else ""
def wait(what, timeout):
    t = time.time()
    while time.time() - t < timeout:
        r = what()
        if r: return r
        time.sleep(0.2)
def start(exe):
    global mark
    mark = len(log())
    subprocess.Popen([str(exe)], env={**os.environ, "SDM_MOVIL": PHONE}, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
def stop():
    try:
        with socket.create_connection(("127.0.0.1", 47881), 2) as s: s.sendall(b"salir\n"); time.sleep(0.5)
    except OSError: pass
    return wait(lambda: not copies(), 10)
def hello(timeout=20):
    """Hace de móvil un momento: ¿qué compilación llama? Como él, si una cuelga sin decir nada (la que se está cerrando), espera a la siguiente."""
    with socket.socket() as s:
        s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind((PHONE, 7881)); s.listen(2); end = time.time() + timeout
        while (left := end - time.time()) > 0:
            s.settimeout(left)
            try: c, _ = s.accept()
            except OSError: return None
            try: c.settimeout(10); return json.loads(c.makefile("rb").readline())["build"]
            except (OSError, ValueError): pass
            finally: c.close()
def offer(build, data, sums=None):
    files.clear(); files.update({"build-escritorio.txt": f"{build}\n".encode(), ASSET: data, "sumas-escritorio.txt": f"{sums or hashlib.sha256(data).hexdigest()}  {ASSET}\n".encode()})


class Web(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        d = files.get(self.path.strip("/")); self.send_response(200 if d else 404); self.send_header("Content-Length", str(len(d or b""))); self.end_headers(); self.wfile.write(d or b"")
threading.Thread(target=ThreadingHTTPServer(("127.0.0.1", 8099), Web).serve_forever, daemon=True).start()

print(f"== {platform.platform()} · de la compilación 1 a la {BUILD}")
# Dónde queda: en Mac, la app se queda donde está; en Windows y Linux se copia a su sitio.
APP = OLD if RELAY else (HOME / "sdm-escritorio.exe" if SYS == "windows" else Path.home() / ".local/bin/sdm-escritorio")
new = lambda: log()[mark:]
version = lambda b: HOME / "versiones" / str(b)

offer(BUILD + 1, GOOD, "0" * 64); start(OLD)
check(wait(lambda: "no coincide con la versión publicada" in new(), 30), "rechaza una descarga manipulada", new().splitlines()[-1:])
check(hello() == 1 and len(copies()) == 1, "y sigue la que estaba")
check(not list((HOME / "versiones").glob("*/SDM")) if RELAY else not APP.with_suffix(".new").exists(), "sin dejar restos")

bad = [("que falla al abrirse", Path(os.environ.get("SystemRoot", "C:/Windows"), "System32/whoami.exe").read_bytes() if SYS == "windows" else b"#!/bin/sh\nexit 3\n")]
broken = bytearray(GOOD)  # en Mac son dos programas en uno, para Intel y para Apple Silicon: se estropean los dos
for a, b in ((0.05, 0.45), (0.55, 0.95)): i, n = int(len(broken) * a), int(len(broken) * (b - a)); broken[i:i + n] = os.urandom(n)
bad.append(("estropeada por dentro", bytes(broken) if SYS == "mac" else GOOD[:len(GOOD) // 2]))
for i, (name, data) in enumerate(bad):
    n = BUILD + 2 + i; stop(); offer(n, data); start(APP)
    ok = wait(lambda: (f"La versión {n} no funciona" if RELAY else "Actualización: ") in new() and ("no funciona" in new() or "sigo con la 1" in new() or "os error" in new()), 45)
    check(ok, f"con una versión {name}, vuelve a la anterior", [l[19:] for l in new().splitlines() if str(n) in l or "error" in l][-2:])
    check(hello() == 1 and len(copies()) == 1, "y sigue funcionando la que estaba", copies())
    if RELAY:
        stop(); start(APP); time.sleep(6); check(f"versión {n}" not in new() and hello() == 1, "sin volver a intentarlo cada vez que se abre", new().splitlines()[-2:])

stop(); offer(BUILD, GOOD); start(APP); t = time.time()
check(wait(lambda: f"instalada la versión {BUILD}" in new(), 40), "descarga la buena", new().splitlines()[-1:])
time.sleep(1.5); got = hello(30)
check(got == BUILD, "y se abre sola ya actualizada", f"compilación {got}, {time.time() - t:.0f} s")
time.sleep(1); check(len(copies()) == 1, "queda una sola copia", copies())
where = version(BUILD) / "SDM" if RELAY else APP
check(hashlib.sha256(where.read_bytes()).digest() == hashlib.sha256(GOOD).digest(), "es exactamente la publicada", where)
if SYS == "mac": check(str(APP) in (Path.home() / "Library/LaunchAgents/org.sdm.escritorio.plist").read_text(), "con el Mac sigue arrancando la app de siempre")
check(stop(), "se cierra bien"); start(APP); check(hello() == BUILD, "al abrirla otra vez, sale la actualizada")
if RELAY:
    ps = [l.split(None, 3) for l in sh("ps", "-axo", "pid=,ppid=,rss=,comm=").splitlines()]; p = copies()[0]; boss = next((int(b) for a, b, _, _ in ps if int(a) == p), 0)
    print("  · memoria de la app mientras espera (MB):", next((f"{int(r) / 1024:.1f}" for a, _, r, _ in ps if int(a) == boss), "?"))
    if SYS == "mac": print("  · la que es solo suya (app y programa):", re.findall(r"(\d+)\s+(\S+)\s*$", sh("top", "-l", "1", "-stats", "pid,mem", "-pid", str(boss)), re.M)[-1:], re.findall(r"(\d+)\s+(\S+)\s*$", sh("top", "-l", "1", "-stats", "pid,mem", "-pid", str(p)), re.M)[-1:])
    os.kill(p, 6); check(hello() == BUILD, "si el programa se cae, se abre otra vez solo"); time.sleep(1); check(len(copies()) == 1 and copies() != [p], "y es otro", [p, copies()])
    boss = next((int(b) for a, b in (l.split() for l in sh("ps", "-axo", "pid=,ppid=").splitlines()) if int(a) == copies()[0]), 0)
    if SYS == "linux": os.kill(boss, 10); time.sleep(1); check("otra vez: ya estaba funcionando" in new(), "si se abre otra vez, lo dice")
    os.kill(boss, 9); time.sleep(1.5); check(not copies(), "si se cierra la app, se cierra su programa", copies())
    start(APP); check(hello() == BUILD, "y se puede volver a abrir")
check(stop() and not copies(), "y al cerrarla no queda nada", copies())
check("Fallo interno" not in log(), "sin fallos internos")
print("\n— Registro de la app"); print("\n".join("    " + l for l in log().splitlines()[-70:]))
print(f"\n{'FALLOS: ' + str(len(fails)) if fails else 'TODO CORRECTO'}"); [print("  ✗", x) for x in fails]
os._exit(1 if fails else 0)
