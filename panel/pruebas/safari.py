#!/usr/bin/env python3
"""El editor del móvil en el Safari de verdad (macOS): se sirve igual que el móvil, con sus mismas protecciones."""
import base64, hashlib, json, os, re, subprocess, sys, threading, time, urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]; sys.path.insert(0, str(ROOT / "desktop/pruebas")); sys.dont_write_bytecode = True
import barra
page = (ROOT / "shared/editor.html").read_bytes(); t = page.decode()
code = t[t.index("<script>") + 8:t.rindex("</script>")]
kt = (ROOT / "panel/app/src/main/java/org/sdm/panel/EditorServer.kt").read_text(encoding="utf-8"); kt = kt[kt.index("\"default-src 'none'; script-src"):]
POLICY = "".join(re.findall(r'"([^"]*)"', kt[:kt.index("frame-ancestors 'none'\"") + 24])).replace("$hash", base64.b64encode(hashlib.sha256(code.encode()).digest()).decode())  # la misma que pone el móvil
cfg = {"version": 1, "saved": 1, "cols": 5, "rows": 3, "iconos_lucide": 2, "pages": [{"name": "Inicio", "keys": []}, {"name": "Juego", "keys": []}]}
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
        if p.startswith("/letra"): return self.out(200, (ROOT / "panel/app/src/main/assets" / Path(p).name).read_bytes(), "font/ttf")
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
COLORES = {"rojo": (255, 74, 64), "verde": (61, 214, 140), "azul": (47, 111, 235), "marrón": (138, 90, 60), "amarillo": (242, 179, 61)}
def foto(name):  # la pantalla del Mac, que queda en el registro en pequeño. Devuelve cuánto se ve de cada color, sin contar la barra de arriba ni el Dock.
    subprocess.run(["screencapture", "-x", "pantalla.png"]); subprocess.run(["sips", "-s", "format", "jpeg", "-s", "formatOptions", "60", "-Z", "1300", "pantalla.png", "--out", "pantalla.jpg"], capture_output=True)
    print(f"CAPTURA {name}.jpg {base64.b64encode(Path('pantalla.jpg').read_bytes()).decode()}", flush=True)
    subprocess.run(["sips", "-Z", "640", "pantalla.png", "--out", "mini.png"], capture_output=True); ancho, f = barra.filas(Path("mini.png").read_bytes(), 640)
    return {n: sum(max(abs(r[x + i] - c[i]) for i in range(3)) < 50 for r in f[len(f) // 6:len(f) * 7 // 8] for x in range(0, ancho * 3, 3)) for n, c in COLORES.items()}
for vez in range(3):  # a veces Safari no se abre a la primera en estos Mac: se vuelve a intentar, con su mando recién arrancado
    try: s = wd("POST", "/session", {"capabilities": {"alwaysMatch": {"browserName": "safari"}}}); break
    except OSError as e:
        print("  · Safari no se ha abierto:", e, getattr(e, "read", bytes)()[:500], flush=True)
        if vez == 2: raise
        drv.kill(); drv.wait(); subprocess.run(["pkill", "-x", "Safari"]); time.sleep(5); drv = subprocess.Popen(["safaridriver", "-p", "4444"]); time.sleep(3)
sid = "/session/" + s["sessionId"]; print("  Safari", s["capabilities"].get("browserVersion"))
js = lambda code, *a: wd("POST", sid + "/execute/sync", {"script": code, "args": list(a)})
try:
    t0 = time.time(); wd("POST", sid + "/url", {"url": "http://localhost:7880/"}); time.sleep(1.5)
    js("window.fallos=[]; addEventListener('error',e=>fallos.push(e.message)); addEventListener('securitypolicyviolation',e=>fallos.push(e.violatedDirective+' '+e.blockedURI));")
    check(js("return document.querySelectorAll('.slot').length") >= 15, "se ve la cuadrícula", js("return document.querySelectorAll('.slot').length"))
    check(js("return isSecureContext") is True, "Safari lo trata como seguro")
    print("  · dibujo en Safari:", js("""const o={}; for (const [n,opt] of [['normal',undefined],['en memoria',{willReadFrequently:true}]]) { const c=document.createElement('canvas'); c.width=c.height=20; const x=c.getContext('2d',opt); x.fillRect(0,0,9,9); o[n]=c.toDataURL('image/png').length; } return o;"""))
    letras = "return [...document.fonts].map(f=>f.family.replace(/\\W/g,'')+':'+f.status).join(' ')"; check("SDM:loaded" in js(letras) and js(letras).count(":loaded") == 1, "con su letra, y sin bajar las que no usa", js(letras))
    js("document.querySelector('.slot').click()"); time.sleep(0.6)
    js("document.querySelector('[data-act=app]').click()"); time.sleep(1.2)
    js("[...document.querySelectorAll('.applist .row')].find(c=>c.textContent.includes('Safari')).click()"); time.sleep(1.5)
    k = (cfg["pages"][0]["keys"] or [{}])[0]; check(k.get("action", {}).get("app") == "/Applications/Safari.app", "elige una aplicación y se guarda en el móvil", k.get("action")); check(str(k.get("image", "")).startswith("data:image/png"), "con su icono dibujado", str(k.get("image"))[:30])
    foto("safari-tecla"); js("closeSheet(true)"); time.sleep(0.5); js("goPage(1); openPage()"); time.sleep(0.8)
    js("[...document.querySelectorAll('button')].find(b=>b.textContent.includes('Añadir un programa')).click()"); time.sleep(1)
    js("[...document.querySelectorAll('.row.pick')].find(b=>b.textContent.includes('Final Cut')).click()"); time.sleep(1); check(cfg["pages"][1].get("perfil") == ["final cut pro"], "página que cambia sola con una app del Mac", cfg["pages"][1].get("perfil"))
    check(js("return [...document.images].filter(i=>i.complete&&!i.naturalWidth).length") == 0, "todas las imágenes se ven")
    check(js("return fallos") == [], "sin errores", js("return fallos"))
    check(all(x[1] in (None, "same-origin", "none") for x in H.seen), "Safari se identifica bien ante el móvil", sorted({(str(x[1]), x[2]) for x in H.seen}))
    # Un panel lleno, para verlo: las teclas encendidas, sus letras y una carpeta.
    cfg = {**cfg, "saved": 99, "pages": [{"name": "Directo", "keys": [{"pos": i, "label": n, "color": c, "icon": e, "action": a} for i, (n, c, e, a) in enumerate([
        ("Directo", "#FF4A40", "🔴", {"type": "obs", "request": "ToggleStream"}), ("Micro", "#3DD68C", "🎤", {"type": "obs", "request": "ToggleInputMute", "data": {"inputName": "Mic"}}), ("Sonidos", "#2F6FEB", "📁", {"type": "folder", "page": 2}),
        ("Muertes", "#8A5A3C", "", {"type": "counter"}), ("Pausa", "#F2B33D", "☕", {"type": "media", "key": "playpause"})])]}, {"name": "Sonidos", "folder": True, "keys": [{"pos": 0, "label": "Aplausos", "color": "#F2B33D", "action": {"type": "sound", "file": "a.mp3"}}]}, {"name": "Juegos", "keys": []}]}
    wd("POST", sid + "/window/rect", {"width": 1440, "height": 900}); wd("POST", sid + "/url", {"url": "http://localhost:7880/"}); time.sleep(2)
    js("window.fallos=[]; addEventListener('error',e=>fallos.push(e.message)); addEventListener('securitypolicyviolation',e=>fallos.push(e.violatedDirective+' '+e.blockedURI));")
    check(js("return document.querySelectorAll('#grid .key').length") == 5 and js("return document.querySelector('.face, .key').getBoundingClientRect().width") > 40, "en grande, con sus teclas", js("return innerWidth+'x'+innerHeight+' '+document.querySelectorAll('#grid .key').length"))
    ve = foto("safari-panel"); check(min(ve.values()) > 1000, "y se ven de verdad en la pantalla, cada una de su color", ve)
    # Escribir de verdad en el nombre de una carpeta y salir con Escape: al lado tiene que quedar la página.
    js("openFolderEditor(cfg.pages[0].keys[2])"); time.sleep(0.8); js("document.querySelector('[data-lado=page]').click()"); time.sleep(0.3); e = list(wd("POST", sid + "/element", {"using": "css selector", "value": "#s-name"}).values())[0]
    wd("POST", sid + f"/element/{e}/click", {}); wd("POST", sid + f"/element/{e}/value", {"text": " míos"}); wd("POST", sid + "/actions", {"actions": [{"type": "key", "id": "t", "actions": [{"type": "keyDown", "value": "\ue00c"}, {"type": "keyUp", "value": "\ue00c"}]}]}); time.sleep(1.5)
    l = js("const t=document.querySelector('[data-lado=page]'); t.click(); return [cfg.pages[1].name, t.textContent, document.querySelector('#s-name').value].join()"); check(l == "Sonidos míos,Página,Directo", "al salir de una carpeta a medio escribir su nombre, al lado está la página", l)
    js("openKey(cfg.pages[0].keys[1])"); time.sleep(0.8); foto("safari-abierta"); check(js("return fallos") == [], "y sin errores", js("return fallos"))
    # Personalizar: un tema de un toque, con su fondo y su letra, y una foto de fondo hecha aquí mismo.
    js("closeSheet(true); openLook()"); time.sleep(0.6); js("document.querySelector('[data-tema=\"Neón\"]').click()"); time.sleep(1.5); a = cfg.get("aspecto", {}); foto("safari-tema")
    check(a.get("estilo") == "neon" and js("return document.querySelectorAll('#grid .key.neon').length") == 5 and "futurista:loaded" in js(letras) and "gradient" in js("return document.querySelector('#screen').style.background"), "«Personalizar» pone un tema, con su letra y su fondo", (a, js(letras)))
    js("""const c=document.createElement('canvas'); c.width=1600; c.height=1200; const x=c.getContext('2d',{willReadFrequently:true}); x.fillStyle='#e0702a'; x.fillRect(0,0,1600,1200); c.toBlob(b=>{ lookTab='fondo'; drawLook(); const d=new DataTransfer(); d.items.add(new File([b],'una.jpg',{type:'image/jpeg'})); const f=document.querySelector('#f-foto'); f.files=d.files; f.dispatchEvent(new Event('change')); },'image/jpeg',.9);"""); time.sleep(3)
    f = (cfg.get("aspecto") or {}).get("fondo", {}); g = (cfg.get("fotos") or {}).get(f.get("foto"), ""); check(g.startswith("data:image/jpeg") and len(g) > 3000 and f.get("b", "")[:2] == "#a", "y una foto de fondo", (f, len(g))); foto("safari-foto"); check(js("return fallos") == [], "sin errores", js("return fallos"))
finally:
    try: wd("DELETE", sid)
    except Exception: pass
    drv.terminate()
print("TODO CORRECTO" if not bad else f"FALLOS: {bad}"); os._exit(1 if bad else 0)
