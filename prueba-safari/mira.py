"""Provisional: ¿dibuja Safari las páginas en esta máquina? Compara una página sencilla con el editor, entero y a trozos."""
import base64, hashlib, json, re, subprocess, sys, threading, time, urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]; sys.path.insert(0, str(ROOT / "desktop/pruebas"))
import barra
t = (ROOT / "shared/editor.html").read_text(encoding="utf-8")
code = t[t.index("<script>") + 8:t.rindex("</script>")]
kt = (ROOT / "panel/app/src/main/java/org/sdm/panel/EditorServer.kt").read_text(encoding="utf-8"); kt = kt[kt.index("\"default-src 'none'; script-src"):]
POLICY = "".join(re.findall(r'"([^"]*)"', kt[:kt.index("frame-ancestors 'none'\"") + 24])).replace("$hash", base64.b64encode(hashlib.sha256(code.encode()).digest()).decode())
cfg = {"version": 1, "saved": 1, "cols": 5, "rows": 3, "iconos_lucide": 1, "pages": [{"name": "Inicio", "keys": [{"pos": i, "label": n, "color": c, "icon": "🔴", "action": {"type": "media", "key": "next"}} for i, (n, c) in enumerate([("Uno", "#FF4A40"), ("Dos", "#3DD68C"), ("Tres", "#2F6FEB")])]}, {"name": "Juego", "keys": []}]}
P = {"/hola": ("<!doctype html><meta charset=utf-8><body style='margin:0;background:#fff'><h1 style='font:80px sans-serif;color:#000'>Hola</h1><div style='width:500px;height:300px;background:#2f6feb'></div>", None),
     "/": (t, POLICY), "/sin-politica": (t, None),
     "/sin-estilos": (t[:t.index("<style>")] + t[t.index("</style>") + 8:], None),
     "/sin-codigo": (t[:t.index("<script>")] + t[t.rindex("</script>") + 9:], None)}
class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def out(self, b, kind="application/json", policy=None):
        self.send_response(200); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(b)))
        if policy: self.send_header("Content-Security-Policy", policy)
        self.end_headers(); self.wfile.write(b)
    def do_GET(self):
        p = self.path.split("?")[0]
        if p in P: return self.out(P[p][0].encode(), "text/html; charset=utf-8", P[p][1])
        if p == "/letra.ttf": return self.out((ROOT / "panel/app/src/main/assets/letra.ttf").read_bytes(), "font/ttf")
        self.out(json.dumps({"/api/config": cfg, "/api/status": {"connected": True, "phone": True, "hid": True, "net": True, "obs": False, "system": "Darwin", "detected": "mac", "app_version": 170, "saved": 1, "update": {"latest": 170, "state": ""}, "agent": {"connected": False}}}.get(p, {"ok": True})).encode())
    def do_PUT(self): self.rfile.read(int(self.headers["Content-Length"])); self.out(b'{"ok":true}')
    do_POST = do_PUT
threading.Thread(target=ThreadingHTTPServer(("127.0.0.1", 7880), H).serve_forever, daemon=True).start()
sh = lambda c: subprocess.run(c, shell=True, capture_output=True, text=True, errors="replace").stdout
print(sh("sw_vers; system_profiler SPDisplaysDataType | grep -E 'Chipset|Metal|Resolution|Vendor'"), flush=True)
def wd(m, path, body=None):
    r = urllib.request.Request("http://localhost:4444" + path, method=m, data=json.dumps(body).encode() if body is not None else None, headers={"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(r, timeout=60))["value"]
def vuelta(nombre):
    drv = subprocess.Popen(["safaridriver", "-p", "4444"]); time.sleep(2); sid = None
    try:
        s = wd("POST", "/session", {"capabilities": {"alwaysMatch": {"browserName": "safari"}}}); sid = "/session/" + s["sessionId"]; print("—", nombre, "Safari", s["capabilities"].get("browserVersion"), flush=True)
        wd("POST", sid + "/window/rect", {"width": 1440, "height": 900})
        for p in P:
            wd("POST", sid + "/url", {"url": "http://localhost:7880" + p}); time.sleep(1.6)
            subprocess.run(["screencapture", "-x", "p.png"]); subprocess.run(["sips", "-Z", "640", "p.png", "--out", "m.png"], capture_output=True)
            ancho, f = barra.filas(Path("m.png").read_bytes(), 900); alto = len(f); zona = f[int(alto * .13):int(alto * .88)]
            c = {}
            for r in zona:
                for x in range(0, ancho * 3, 3): k = tuple(v >> 3 for v in r[x:x + 3]); c[k] = c.get(k, 0) + 1
            top = max(c.values()) / sum(c.values()); print(f"  {'DIBUJA' if len(c) > 12 else 'VACÍA '} {p:14} {len(c)} colores; el principal ocupa {top:.0%}; canvas:", wd("POST", sid + "/execute/sync", {"script": "const c=document.createElement('canvas');c.width=c.height=20;c.getContext('2d').fillRect(0,0,9,9);return c.toDataURL().length+' webgl '+!!document.createElement('canvas').getContext('webgl')", "args": []}), flush=True)
            subprocess.run("sips -s format jpeg -s formatOptions 50 -Z 900 p.png --out p.jpg", shell=True, capture_output=True); print(f"CAPTURA {nombre}-{p.strip('/') or 'editor'}.jpg {base64.b64encode(Path('p.jpg').read_bytes()).decode()}", flush=True)
    except Exception as e: print("  no se ha podido:", repr(e)[:300], flush=True)
    finally:
        if sid:
            try: wd("DELETE", sid)
            except Exception: pass
        drv.terminate(); time.sleep(1); subprocess.run(["killall", "Safari"], capture_output=True); time.sleep(1)
sh("sudo safaridriver --enable"); vuelta("normal")
print(sh("log show --last 3m --style compact --predicate 'process CONTAINS \"WebKit.GPU\" AND (messageType == error OR messageType == fault)' | tail -12 | cut -c1-260"), flush=True)
