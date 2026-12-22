#!/usr/bin/env python3
"""El editor del móvil en el Safari de verdad (macOS): se sirve igual que el móvil, con sus mismas protecciones."""
import base64, hashlib, json, os, subprocess, sys, threading, time, urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
page = (ROOT / "shared/editor.html").read_bytes(); t = page.decode()
code = t[t.index("<script>") + 8:t.rindex("</script>")]
POLICY = f"default-src 'none'; script-src 'self' 'sha256-{base64.b64encode(hashlib.sha256(code.encode()).digest()).decode()}'; style-src 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self'; media-src 'self' blob:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
cfg = {"version": 1, "saved": 1, "cols": 5, "rows": 3, "iconos_lucide": 1, "pages": [{"name": "Inicio", "keys": []}, {"name": "Juego", "keys": []}]}
bad = 0

class H(BaseHTTPRequestHandler):
    seen = []
    def log_message(self, *a): pass
    def out(self, code, b, kind="application/json", policy="default-src 'none'"):
        self.send_response(code)
        for k, v in (("Content-Type", kind), ("Content-Length", str(len(b))), ("Content-Security-Policy", policy), ("X-Frame-Options", "DENY"), ("X-Content-Type-Options", "nosniff"), ("Cross-Origin-Resource-Policy", "same-origin"), ("Cache-Control", "no-store")): self.send_header(k, v)
        self.end_headers(); self.wfile.write(b)
    def do_GET(self):
        p = self.path.split("?")[0]; H.seen.append((p, self.headers.get("Sec-Fetch-Site"), self.headers.get("Host")))
        if p == "/": return self.out(200, page, "text/html; charset=utf-8", POLICY)
        if p == "/jsqr.js": return self.out(200, (ROOT / "panel/app/src/main/assets/jsQR.min.js").read_bytes(), "application/javascript")
        o = {"/api/config": cfg, "/api/status": {"connected": True, "phone": True, "hid": True, "net": True, "obs": True, "system": "Darwin", "detected": "mac", "app_version": 170, "saved": cfg["saved"], "update": {"latest": 170, "state": ""}, "agent": {"connected": True, "os": "mac", "version": "0.1.0", "build": 14}},
             "/api/obs": {"scenes": ["Juego", "Charla"], "inputs": ["Mic"], "filters": {}}, "/api/pc/apps": {"apps": [{"id": "/Applications/Safari.app", "name": "Safari"}]}, "/api/pc/recent": {"apps": [{"id": "final cut pro", "name": "Final Cut Pro"}]}, "/api/wifi": {"networks": [], "saved": ["x"]}}.get(p, {"ok": True})
        self.out(200, json.dumps(o).encode())
    def do_PUT(self):
        global cfg
        cfg = json.loads(self.rfile.read(int(self.headers["Content-Length"]))); self.out(200, b'{"ok":true}')
    def do_POST(self): self.rfile.read(int(self.headers.get("Content-Length", 0))); self.out(200, b'{"ok":true}')

threading.Thread(target=ThreadingHTTPServer(("127.0.0.1", 7880), H).serve_forever, daemon=True).start()
subprocess.run(["sudo", "safaridriver", "--enable"])
drv = subprocess.Popen(["safaridriver", "-p", "4444"]); time.sleep(2)
def wd(m, path, body=None):
    r = urllib.request.Request("http://localhost:4444" + path, method=m, data=json.dumps(body).encode() if body is not None else None, headers={"Content-Type": "application/json"})
    return json.load(urllib.request.urlopen(r, timeout=60))["value"]
def check(ok, w, x=""):
    global bad
    print(("  ✓ " if ok else "  ✗ ") + w + (f"  [{x}]" if x != "" else ""), flush=True); bad += not ok
s = wd("POST", "/session", {"capabilities": {"alwaysMatch": {"browserName": "safari"}}}); sid = "/session/" + s["sessionId"]; print("  Safari", s["capabilities"].get("browserVersion"))
js = lambda code, *a: wd("POST", sid + "/execute/sync", {"script": code, "args": list(a)})
try:
    t0 = time.time(); wd("POST", sid + "/url", {"url": "http://localhost:7880/?movil=1"}); time.sleep(1.5)
    js("window.fallos=[]; addEventListener('error',e=>fallos.push(e.message)); addEventListener('securitypolicyviolation',e=>fallos.push(e.violatedDirective+' '+e.blockedURI));")
    check(js("return document.querySelectorAll('.slot').length") >= 15, "se ve la cuadrícula", js("return document.querySelectorAll('.slot').length"))
    check(js("return isSecureContext") is True, "Safari lo trata como seguro")
    print("  · dibujo en Safari:", js("""const o={}; for (const [n,opt] of [['normal',undefined],['en memoria',{willReadFrequently:true}]]) { const c=document.createElement('canvas'); c.width=c.height=20; const x=c.getContext('2d',opt); x.fillRect(0,0,9,9); o[n]=c.toDataURL('image/png').length; } return o;"""))
    js("document.querySelector('.slot').click()"); time.sleep(0.6)
    js("[...document.querySelectorAll('#sheet .cat')].find(c=>c.textContent.includes('Aplicación')).click()"); time.sleep(1.2)
    js("[...document.querySelectorAll('.applist .row')].find(c=>c.textContent.includes('Safari')).click()"); time.sleep(1.5)
    k = (cfg["pages"][0]["keys"] or [{}])[0]; check(k.get("action", {}).get("app") == "/Applications/Safari.app", "elige una aplicación y se guarda en el móvil", k.get("action")); check(str(k.get("image", "")).startswith("data:image/png"), "con su icono dibujado", str(k.get("image"))[:30])
    js("closeSheet(true)"); time.sleep(0.5); js("page=1; render(); document.querySelector('#settingsBtn').click()"); time.sleep(0.8)
    js("[...document.querySelectorAll('button')].find(b=>b.textContent.includes('Añadir app')).click()"); time.sleep(1)
    js("[...document.querySelectorAll('.row.pick')].find(b=>b.textContent.includes('Final Cut')).click()"); time.sleep(1); check(cfg["pages"][1].get("perfil") == ["final cut pro"], "página que cambia sola con una app del Mac", cfg["pages"][1].get("perfil"))
    check(js("return [...document.images].filter(i=>i.complete&&!i.naturalWidth).length") == 0, "todas las imágenes se ven")
    check(js("return fallos") == [], "sin errores", js("return fallos"))
    check(all(x[1] in (None, "same-origin", "none") for x in H.seen), "Safari se identifica bien ante el móvil", sorted({(str(x[1]), x[2]) for x in H.seen}))
    Path("safari.png").write_bytes(base64.b64decode(wd("GET", sid + "/screenshot")))
finally:
    try: wd("DELETE", sid)
    except Exception: pass
    drv.terminate()
print("TODO CORRECTO" if not bad else f"FALLOS: {bad}"); os._exit(1 if bad else 0)
