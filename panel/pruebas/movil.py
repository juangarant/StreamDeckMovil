#!/usr/bin/env python3
"""Pruebas de SDM Panel en un Android emulado:  movil.py <apk nuevo> [apk publicado antes]

El emulador no tiene Magisk ni cable USB: aquí se comprueba que la app se actualiza sin perder nada, arranca,
dibuja, abre el editor, no gasta en reposo y que los programas que se ejecutan con root escriben lo que deben.
"""
import http.client, json, os, re, struct, subprocess, sys, threading, time

NEW, OLD = sys.argv[1], (sys.argv[2] if len(sys.argv) > 2 and os.path.exists(sys.argv[2]) else None)
PKG, bad = "org.sdm.panel", []
def adb(*a, timeout=120, raw=False, inp=None):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=timeout, input=inp); return r.stdout if raw else (r.stdout + r.stderr).decode("utf-8", "replace").strip()
def sh(c, **k): return adb("shell", c, **k)
def check(ok, w, x=""):
    print(("  ✓ " if ok else "  ✗ ") + w + (f"  [{x}]" if x != "" else ""), flush=True)
    if not ok: bad.append(w)
def http_(method, path, body=None, host="127.0.0.1:7880"):
    c = http.client.HTTPConnection("127.0.0.1", 17880, timeout=15); c.request(method, path, body, {"Host": host, "X-SDM": "1"}); r = c.getresponse(); d = r.read(); return r.status, d, dict(r.getheaders())
def ready(t=40):
    e = time.time() + t
    while time.time() < e:
        try:
            if http_("GET", "/api/status")[0] == 200: return True
        except Exception: pass
        time.sleep(0.5)
def shot(n):  # guarda la pantalla y dice cuánto mide
    for i in range(3):
        d = adb("exec-out", "screencap", "-p", raw=True)
        if d[:4] == b"\x89PNG": open(n, "wb").write(d); return struct.unpack(">II", d[16:24])
        time.sleep(2)
    lost(f"no se puede guardar la pantalla ({n})")
def lost(what):  # el emulador ha dejado de contestar: todo lo que se pueda saber de por qué
    check(False, what); print("  ", adb("devices").replace("\n", " ")); print("  ", sh("uptime; ls -la /data/tombstones; pidof surfaceflinger system_server " + PKG))
    print(sh("logcat -d -b crash | tail -n 60")); print(sh("logcat -d *:E | tail -n 60"))
    if os.path.exists("emulador.log"): print("--- emulador\n" + open("emulador.log", errors="replace").read()[-3000:])
    print("\nFALLOS: " + "; ".join(bad)); sys.exit(1)
def pixels(): d = adb("exec-out", "screencap", raw=True); w, h = struct.unpack("<II", d[:8]); return w, h, d[len(d) - w * h * 4:]  # la pantalla, sin comprimir
def pixel(p, x, y): i = (int(y) * p[0] + int(x)) * 4; return tuple(p[2][i:i + 3])
def moved(y0, y1, shots=4):  # de una foto de la pantalla a la siguiente, cuántas filas han cambiado
    s = [pixels() for _ in range(shots)]; n = s[0][0] * 4; return [sum(a[2][y * n:y * n + n] != b[2][y * n:y * n + n] for y in range(int(y0), int(y1))) for a, b in zip(s, s[1:])]
def pid(): return sh(f"pidof {PKG}")
def start(): return sh(f"am start -W -n {PKG}/.MainActivity")
def hid(orders, want, n):
    """El escritor del teclado, con la entrada abierta hasta que conteste n veces: así funciona en el móvil (al cerrársela, termina sin esperar a nada)."""
    p = subprocess.Popen(["adb", "shell", f"CLASSPATH={apk} app_process /system/bin {PKG}.RootHid /data/local/tmp/k /data/local/tmp/m"], stdin=subprocess.PIPE, stdout=subprocess.PIPE)
    limit = threading.Timer(20, p.kill); limit.start(); out = ""; p.stdin.write(orders); p.stdin.flush()
    for l in p.stdout:
        out += l.decode().strip() + " "
        if out.count(want) >= n: break
    p.stdin.close(); p.wait(); limit.cancel(); return out

adb("logcat", "-c")
print("—", sh("getprop ro.build.fingerprint"))
sh("wm size 1080x2340; wm density 420; settings put system accelerometer_rotation 0; settings put system user_rotation 1; svc power stayon true; settings put global window_animation_scale 1; settings put secure immersive_mode_confirmations confirmed")
adb("forward", "tcp:17880", "tcp:7880")
colors = ["#C0392B", "#8E44AD", "#2C3E50", "#16A085", "#6C5CE7", "#D35400"]
cfg = {"version": 1, "saved": 5, "cols": 5, "rows": 3, "iconos_lucide": 1, "salvapantallas": 0, "marca": "conservar", "pages": [
    {"name": "Página A", "keys": [{"pos": i, "label": f"Tecla {i}", "icon": "🎮", "color": colors[i % 6], "action": {"type": "counter", "step": 1}} for i in range(12)]}, {"name": "Página B", "keys": []}]}
if OLD:
    print("— Actualizar desde la versión publicada"); print("  ", adb("install", "-r", OLD)); start(); check(ready(), "arranca la anterior"); http_("PUT", "/api/config", json.dumps(cfg)); time.sleep(2)
    before = sh(f"dumpsys package {PKG} | grep versionCode")
r = adb("install", "-r", NEW); check("Success" in r, "la nueva se instala encima", r)
print("  ", sh(f"dumpsys package {PKG} | grep -E 'versionCode|versionName'")); print("  ", sh("dumpsys webviewupdate | grep -i 'current webview'"), "·", sh("dumpsys SurfaceFlinger | grep GLES:")[:160])
t = start(); m = re.search(r"(?:Total|Wait)Time: (\d+)", t); check(ready(), "arranca", f"{m and m[1]} ms"); time.sleep(4)
s, d, h = http_("GET", "/api/config"); check(s == 200 and (not OLD or json.loads(d).get("marca") == "conservar"), "conserva la configuración")
if not OLD: http_("PUT", "/api/config", json.dumps(cfg)); time.sleep(2)
st = json.loads(http_("GET", "/api/status")[1]); print("  ", {k: st.get(k) for k in ("app_version", "hid", "net", "obs")})
check("not debuggable" in sh(f"run-as {PKG} id"), "no se puede curiosear ni depurar desde fuera"); check("Content-Security-Policy" in h or "content-security-policy" in {k.lower() for k in h}, "el servidor manda sus protecciones")
s, d, _ = http_("GET", "/"); check(s == 200 and b"<script>" in d and len(d) > 100_000, "sirve el editor entero", len(d)); check(http_("GET", "/api/config", host="malo.com")[0] == 403, "rechaza a otras webs")
ports = sh("cat /proc/net/tcp /proc/net/tcp6 | awk '$4==\"0A\"{print $2}'"); check(":1EC6" not in ports, "ya no está abierto el puerto del antiguo SDM Hub (7878)")

print("— Panel"); W, H = shot("panel.png"); print("  ", f"pantalla de {W}×{H}")
tab = [f"input tap {W // 2 + x} {H - 34}" for x in (-80, 80)]  # las dos pestañas: con nombres igual de largos, quedan una a cada lado del centro
P0 = pid()
def tap(x, y): sh(f"input tap {x} {y}")
for x in (300, 700, 1100, 1500): tap(x, 250); time.sleep(0.25)
time.sleep(1); shot("panel-pulsado.png"); check(pid() == P0, "pulsar teclas no la cierra")
sh(f"dumpsys gfxinfo {PKG} reset"); time.sleep(12); g = sh(f"dumpsys gfxinfo {PKG}"); n = int((re.search(r"Total frames rendered: (\d+)", g) or [0, 999])[1]); check(n <= 6, "en reposo no redibuja sin parar", f"{n} fotogramas en 12 s")
print("  ", adb("root"))  # para leer lo que gasta
time.sleep(12)  # y de paso se pasa de los 20 s desde el arranque, cuando busca el wifi
check(pid() == P0, "sigue abierta aunque no haya root (sin Magisk)", (P0, pid()))
for _ in range(30):
    time.sleep(1)
    if "uid=0" in sh("id"): break
adb("forward", "tcp:17880", "tcp:7880")
def cpu():
    t = sh(f"cat /proc/{pid()}/stat")
    if ")" not in t: print("   sin datos:", repr(t[:200]), repr(pid())); return None
    f = t.rsplit(")", 1)[1].split(); return (int(f[11]) + int(f[12])) / 100
c0 = cpu(); time.sleep(20); c1 = cpu()
if c0 is not None and c1 is not None: c = (c1 - c0) / 20 * 100; check(c < 6, "procesador en reposo (%)", f"{c:.1f}")
sh(f"dumpsys gfxinfo {PKG} reset")
for _ in range(6): sh(tab[1]); time.sleep(0.4); sh(tab[0]); time.sleep(0.4)
g = sh(f"dumpsys gfxinfo {PKG}"); print("  · fluidez al cambiar de página:", " · ".join(l.strip() for l in g.splitlines() if re.search(r"Total frames|Janky frames:|50th|90th|99th", l))[:300])

# Dos dedos de verdad. «input» solo sabe usar uno: se escribe en la pantalla táctil del emulador, que por dentro va en vertical.
def touchpad():
    all_ = []
    for b in re.split(r"add device \d+: ", sh("getevent -p"))[1:]:
        n, x, y = re.search(r'name:\s+"([^"]*)"', b), re.search(r"0035\s*:.*?max (\d+)", b), re.search(r"0036\s*:.*?max (\d+)", b)
        if n and x and y: all_.append((n[1], b.split()[0], int(x[1]), int(y[1])))
    return next((p for p in all_ if p[0].endswith("_1")), all_[0] if all_ else None)
PAD = touchpad(); print("   pantalla táctil:", PAD)
def fingers(dx, x=None, ys=(0.35, 0.62)):  # desliza dos dedos a la vez, dx píxeles
    _, dev, mx, my = PAD; x = W / 2 - dx / 2 if x is None else x; e = lambda t, c, v: struct.pack("<qqHHi", 0, 0, t, c, v)
    at = lambda i, x: e(3, 0x2F, i) + e(3, 0x35, round((1 - ys[i]) * mx)) + e(3, 0x36, round(x / W * my)) + e(3, 0x3A, 1024)
    p = subprocess.Popen(["adb", "shell", f"cat > {dev}"], stdin=subprocess.PIPE)
    def send(b, wait=0.016): p.stdin.write(b + e(0, 0, 0)); p.stdin.flush(); time.sleep(wait)
    for i in (0, 1): send(e(3, 0x2F, i) + e(3, 0x39, 50 + i) + at(i, x) + e(1, 0x14A, 1), 0.01)
    for s in range(1, 13): send(at(0, x + dx * s / 12) + at(1, x + dx * s / 12))
    send(e(3, 0x2F, 0) + e(3, 0x39, -1)); send(e(3, 0x2F, 1) + e(3, 0x39, -1) + e(1, 0x14A, 0)); p.stdin.close(); p.wait()

print("— Toque, doble toque y mantener")
def count(): return json.loads(sh(f"cat /data/data/{PKG}/files/contadores.json") or "{}").get("a", 0)
more = lambda n: {"type": "counter", "step": n, "id": "a"}
http_("PUT", "/api/config", json.dumps({**cfg, "pages": [{"name": "Página A", "keys": [{"pos": 0, "label": "A", "action": {**more(1), "doble": more(10), "mantener": more(100)}}, {"pos": 1, "label": "B", "action": {"type": "page", "to": 2}}]}, cfg["pages"][1]]})); time.sleep(2)
sh(tab[0]); time.sleep(1); shot("gestos.png"); got = []  # a la primera página
for c in ("input tap 250 250", "input tap 250 250; input tap 250 250", "input swipe 250 250 252 250 900", "input tap 700 250; sleep 1; input tap 250 250"): sh(c); time.sleep(1.5); got.append(count())
check(got == [1, 11, 111, 111], "cada gesto hace lo suyo, y en otra página no hace nada", got)
pa, pb = ({"id": i, "name": f"Página {n}", "keys": [{"pos": 0, "label": n, "action": more(s)}]} for i, n, s in (("pa", "A", 1000), ("pb", "B", 5000)))
http_("PUT", "/api/config", json.dumps({**cfg, "pages": [pa, pb]})); time.sleep(1.5); sh(tab[1]); time.sleep(0.8); n = count(); http_("PUT", "/api/config", json.dumps({**cfg, "pages": [pb, pa]})); time.sleep(1.5); sh("input tap 250 250"); time.sleep(1)
check(count() - n == 5000, "si desde el ordenador se cambian las páginas de orden, el panel sigue en la misma", count() - n)
got = []
for dx in (-W // 3, W // 3): fingers(dx); time.sleep(0.8); n = count(); sh("input tap 250 250"); time.sleep(1); got.append(count() - n)  # a la siguiente y a la anterior
check(got == [1000, 5000], "con dos dedos, el panel pasa de página y vuelve", got)
http_("PUT", "/api/config", json.dumps(cfg)); time.sleep(2)

def where(t):  # el centro de lo que se llama «t» en la pantalla
    for _ in range(5):
        x = sh("uiautomator dump /sdcard/v.xml >/dev/null; cat /sdcard/v.xml")
        for n in re.findall(r"<node [^>]*>", x):
            if f'text="{t}"' in n or f'content-desc="{t}"' in n: a = [int(v) for v in re.findall(r"\d+", re.search(r'bounds="([^"]*)"', n)[1])]; return (a[0] + a[2]) // 2, (a[1] + a[3]) // 2
        time.sleep(1)
names = lambda: [p["name"][-1] for p in json.loads(http_("GET", "/api/config")[1])["pages"]]
# Sin animaciones: con las teclas temblando, uiautomator no encuentra el momento de mirar la pantalla. Que tiemblan se mira más abajo.
print("— Editor en el móvil"); sh("settings put global animator_duration_scale 0"); tap(200, H - 30); time.sleep(6); shot("editor.png"); f = sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumed'"); check("EditorActivity" in f, "se abre", f[:120])
check(where("Editando"), "si el móvil no quiere animaciones, en lugar de temblar dice «Editando»"); m = moved(0, H); check(min(m) == 0, "y no se mueve nada", m)
a, b = where("Página A"), where("Página B"); check(a and b and a[0] < b[0], "se ven sus pestañas", (a, b))
if a and b:  # mantener pulsada la primera y llevarla detrás de la segunda, con un dedo
    sh(f"input draganddrop {a[0]} {a[1]} {b[0] + 40} {b[1]} 500"); time.sleep(1.5); shot("editor-paginas.png"); check(names() == ["B", "A"], "manteniendo pulsada una página y arrastrándola, cambia de sitio", names()); f = sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumed'")
    sh(f"dumpsys gfxinfo {PKG} reset"); before = http_("GET", "/api/config")[1]; fingers(W // 3); time.sleep(1); shot("editor-dedos.png"); e = where("Página vacía"); fingers(-W // 3); time.sleep(1); t = where("Tecla 0")
    check(e and t and http_("GET", "/api/config")[1] == before, "con dos dedos, el editor pasa de página y vuelve, sin mover ninguna tecla", (e, t))
    h = where("Crear una tecla aquí")
    if t and h: sh(f"input draganddrop {t[0]} {t[1]} {h[0]} {h[1]} 1300"); time.sleep(2); p = [x["pos"] for x in json.loads(http_("GET", "/api/config")[1])["pages"][1]["keys"] if x["label"] == "Tecla 0"]; check(p == [12], "con un dedo, una tecla se arrastra a un hueco", p)
    g = sh(f"dumpsys gfxinfo {PKG}"); print("  · fluidez en el editor:", " · ".join(l.strip() for l in g.splitlines() if re.search(r"Total frames|Janky frames:|50th|90th|99th", l))[:300])
    p = where("Personalizar"); p and tap(*p); time.sleep(2.5); shot("editor-personalizar.png"); n = where("El unicornio"); n and tap(*n); time.sleep(2.5); shot("editor-temas.png"); a = json.loads(http_("GET", "/api/config")[1]).get("aspecto", {}); check(a.get("colores") == "tema" and a.get("fondo", {}).get("obra") == "unicornio", "«Personalizar» pone un tema de un toque", (p, n, a))
    sh("input keyevent 4"); time.sleep(1.5); shot("editor-neon.png"); check("EditorActivity" in sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumed'"), "«Atrás» cierra «Personalizar» y sigue en el editor")
if "EditorActivity" in f: sh("input keyevent 4"); time.sleep(2); check("MainActivity" in sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumed'"), "y vuelve al panel")
margin = lambda: (lambda p: [pixel(p, 8, y) for y in range(H // 4, 3 * H // 4, 12)])(pixels())  # el fondo, a la izquierda de las teclas
shot("panel-neon.png"); m = margin(); check(len(set(m)) > 4 and (11, 13, 17) not in m, "el panel se dibuja con el tema", m[::12])
# Una foto de fondo, un poco oscurecida, y la misma llenando una tecla.
FOTO = "data:image/jpeg;base64,/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAA0JCgsKCA0LCgsODg0PEyAVExISEyccHhcgLikxMC4pLSwzOko+MzZGNywtQFdBRkxOUlNSMj5aYVpQYEpRUk//2wBDAQ4ODhMREyYVFSZPNS01T09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT09PT0//wAARCAAQABADASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAP/xAAUEAEAAAAAAAAAAAAAAAAAAAAA/8QAFQEBAQAAAAAAAAAAAAAAAAAABQb/xAAUEQEAAAAAAAAAAAAAAAAAAAAA/9oADAMBAAIRAxEAPwCAAZRP/9k="  # (201, 89, 39)
http_("PUT", "/api/config", json.dumps({**cfg, "aspecto": {"fondo": {"foto": "f", "velo": 0.3, "b": "#8c3e1b"}, "letra": "mano", "nombres": "grandes", "forma": "redonda"}, "fotos": {"f": FOTO}, "pages": [{"name": "Página A", "keys": [{"pos": 0, "label": "Foto", "image": FOTO, "lleno": True, "action": {"type": "media", "key": "next"}}, *cfg["pages"][0]["keys"][1:9]]}, cfg["pages"][1]]})); time.sleep(2.5)
shot("panel-foto.png"); m = margin(); mid = pixel(pixels(), W * .1, H * .15); near = lambda a, b: max(abs(x - y) for x, y in zip(a, b)) <= 14; check(all(near(c, (141, 62, 27)) for c in m), "una foto de fondo, con su velo", m[::12]); check(near(mid, (201, 89, 39)), "y una tecla llena con una foto", mid)
# Y ahora con animaciones, como estará el móvil. Se abre otra vez: el navegador de dentro solo mira ese ajuste al arrancar.
sh(f"settings put global animator_duration_scale 1; am force-stop {PKG}"); start(); check(ready(), "se vuelve a abrir"); time.sleep(5); P0 = pid()

print("— Con iconos, carpeta, reloj y nombres largos")
k = lambda pos, label, icon, color, action, **m: {"pos": pos, "label": label, "icon": icon, "color": color, "action": action, **m}
obs = lambda r, **d: {"type": "obs", "request": r, **({"data": d} if d else {})}
rich = {"version": 1, "saved": 9, "cols": 6, "rows": 3, "salvapantallas": 0, "pages": [{"name": "Directo", "keys": [
    k(0, "Directo", "🔴", "#E5484D", obs("ToggleStream")), k(1, "Grabar", "⏺️", "#8E4EC6", obs("ToggleRecord")), k(2, "Silenciar el micrófono", "🎙️", "#0091FF", obs("ToggleInputMute", inputName="Mic")),
    k(3, "Música", "🎵", "#30A46C", {"type": "media", "key": "play_pause"}), k(4, "Pausa", "☕", "#E2A400", obs("SetCurrentProgramScene", sceneName="Pausa"), text_color="#111111"), k(5, "Sonidos", "", "#3E63DD", {"type": "folder", "page": 3}),
    k(6, "Muertes", "", "#7A5C3E", {"type": "counter", "step": 1, "id": "m"}), k(7, "Hora", "", "#2A2F3A", {"type": "clock"}), k(8, "Descanso", "", "#12A594", {"type": "timer", "mode": "countdown", "seconds": 300, "id": "t"}),
    k(9, "Solo texto", "", "#4A5160", {"type": "text", "text": "a"}), k(10, "Chat", "💬", "#6E56CF", {"type": "chat"}), k(12, "Empezar el directo", "🎬", "#D6409F", {"type": "media", "key": "next"}, w=2)]}, {"name": "Juegos", "keys": []},
    {"name": "Sonidos", "folder": True, "keys": [k(0, "Aplausos", "👏", "#E2A400", {"type": "media", "key": "next"}), k(1, "Risas", "😂", "#D6409F", {"type": "media", "key": "next"}), k(2, "Fiesta", "🎉", "#12A594", {"type": "media", "key": "next"})]}]}
key = lambda pos: tap(W * (pos % 6 * 2 + 1) // 12, H * (pos // 6 * 2 + 1) // 6)  # más o menos: cae dentro de la tecla
http_("PUT", "/api/config", json.dumps(rich)); time.sleep(1); sh(tab[0]); time.sleep(0.6); key(6); time.sleep(0.5); key(6); time.sleep(0.5); key(8); time.sleep(1); tap(200, H - 30); time.sleep(5); shot("editor-iconos.png")
sh(f"dumpsys gfxinfo {PKG} reset"); m, top = moved(H * .2, H), moved(0, H * .1); check(min(m) > H * .3 and min(top) == 0, "las teclas tiemblan (y la barra de arriba, no)", (m, top))
g = sh(f"dumpsys gfxinfo {PKG}"); print("  · fluidez con las teclas temblando:", " · ".join(l.strip() for l in g.splitlines() if re.search(r"Total frames|Janky frames:|50th|90th|99th", l))[:300])
c = json.loads(http_("GET", "/api/config")[1]); check(sum("image" in x for x in c["pages"][0]["keys"]) == 7, "el editor, en el móvil, pone los iconos nuevos", [x["label"] for x in c["pages"][0]["keys"] if "image" in x])
key(9); time.sleep(2); shot("editor-tecla.png"); m = moved(0, H); check(min(m) == 0, "con una tecla abierta no se mueve nada", m); sh("input keyevent 4"); time.sleep(1); check("EditorActivity" in sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumed'"), "«Atrás» cierra la tecla y sigue en el editor"); sh("input keyevent 4"); time.sleep(2)
shot("panel-iconos.png"); key(5); time.sleep(1); shot("carpeta.png"); tap(60, H // 2); time.sleep(1)
sh("settings put global animator_duration_scale 20"); time.sleep(1); key(5); time.sleep(0.7); shot("carpeta-abriendo.png"); time.sleep(7)  # a cámara lenta, para verla a medias
sh("settings put global animator_duration_scale 1"); time.sleep(0.5); tap(60, H // 2); time.sleep(1)
key(10); time.sleep(1.5); shot("chat.png"); sh("input keyevent 4"); time.sleep(0.5)
sh(f"input swipe 200 {H - 30} 200 {H - 30} 10600"); time.sleep(1); shot("aviso.png"); check("kiosco" in sh("uiautomator dump /sdcard/v.xml >/dev/null; cat /sdcard/v.xml"), "«Editar» 10 segundos: sale el menú"); sh("input keyevent 4"); time.sleep(0.5)
def says(what, do):  # cuánto tarda el móvil en apuntar «what» en su registro después de «do» (ms)
    said = lambda: int(sh(f"grep -c '{what}' /data/data/{PKG}/files/sdm.log") or 0)
    n = said(); sh(do); t = time.time()
    while said() == n:
        if time.time() - t > 15: return 99_999
        time.sleep(0.05)
    return round((time.time() - t) * 1000)
ms = says("Desenchufado del ordenador", "dumpsys battery unplug"); check(ms < 2500, "al quitar el cable, se entera enseguida (ms)", ms); time.sleep(1); shot("sin-cable.png")
ms = says("Enchufado al ordenador", "dumpsys battery reset"); check(ms < 2500, "y al ponerlo, también (ms)", ms); time.sleep(1)
sh(tab[1]); time.sleep(0.8); shot("pagina-vacia.png"); tap(W // 2, H // 2); time.sleep(3); check("EditorActivity" in sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumed'"), "tocar el cartel de una página vacía abre el editor"); sh("input keyevent 4"); time.sleep(2); sh(tab[0]); time.sleep(1)
sh(f"dumpsys gfxinfo {PKG} reset")
for _ in range(5): key(5); time.sleep(0.6); tap(60, H // 2); time.sleep(0.6)
g = sh(f"dumpsys gfxinfo {PKG}"); print("  · fluidez al abrir y cerrar una carpeta:", " · ".join(l.strip() for l in g.splitlines() if re.search(r"Total frames|Janky frames:|50th|90th|99th", l))[:300]); check(pid() == P0, "y sigue abierta", (P0, pid()))

print("— Avisos, reposo y movimiento")
top = lambda: "MainActivity" if "MainActivity" in sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumed'") else "otra"
LUCES = {"id": "x", "c": ["#0a0f2c", "#1b1440"], "a": 160, "luces": [[.2, .2, .5, .7, "#3E63DD", .8], [.8, .7, .5, .7, "#D6409F", .7]], "trama": ["estrellas", "#ffffff", .5], "b": "#10122f"}
GIF = "data:image/gif;base64,R0lGODlhKAAoAIEAAP8AAAAAAAAAAAAAACH/C05FVFNDQVBFMi4wAwEAAAAh+QQACgAAACwAAAAAKAAoAAAIQwABCBxIsKDBgwgTKlzIsKHDhxAjSpxIsaLFixgzatzIsaPHjyBDihxJsqTJkyhTqlzJsqXLlzBjypxJs6bNmzgJBgQAIfkEAQoAAQAsAAAAACgAKACBAAD/AAAAAAAAAAAACEMAAQgcSLCgwYMIEypcyLChw4cQI0qcSLGixYsYM2rcyLGjx48gQ4ocSbKkyZMoU6pcybKly5cwY8qcSbOmzZs4CQYEADs="
conf = lambda **m: (http_("PUT", "/api/config", json.dumps({**rich, **m})), time.sleep(2))
conf(aspecto={"fondo": LUCES}); m = moved(0, H); check(min(m) == 0, "con un fondo quieto no se mueve nada", m); conf(aspecto={"fondo": {**LUCES, "mueve": True}}); m = moved(0, H); shot("fondo-mueve.png"); check(min(m) > H * .3, "un fondo con movimiento se mueve", m)
sh(f"dumpsys gfxinfo {PKG} reset"); time.sleep(4); g = sh(f"dumpsys gfxinfo {PKG}"); n = int(re.search(r"Total frames rendered: (\d+)", g)[1]); print("  · fluidez con el fondo en movimiento:", " · ".join(l.strip() for l in g.splitlines() if re.search(r"Total frames|Janky frames:|50th|90th|99th", l))[:300]); check(n < 150, "y no dibuja más de lo necesario (en 4 s)", n)
TEMAS = json.loads(subprocess.run(["node", os.path.join(os.path.dirname(os.path.abspath(__file__)), "temas.js")], capture_output=True, text=True, check=True).stdout)
huellas = set()
for i, (n, a) in enumerate(t for t in TEMAS if (t[1].get("fondo") or {}).get("obra")): conf(aspecto=a); shot(f"tema-{i:02}.png"); huellas.add(open(f"tema-{i:02}.png", "rb").read()[-4000:])
check(i == 14 and len(huellas) == 15 and pid() == P0, "las obras se ven, cada una la suya", (i + 1, len(huellas))); a["fondo"]["mueve"] = True; conf(aspecto=a); m = moved(0, H); check(max(m) > 0 and pid() == P0, "y también se mueven, si se quiere", m)
a = TEMAS[-1][1]; conf(aspecto=a); shot("tema-antes.png"); a["fondo"]["mueve"] = True; conf(aspecto=a); m = moved(0, H); check(max(m) > 0 and pid() == P0, "un tema con dibujos de los de antes se sigue viendo", m)
conf(aspecto={"fondo": {"foto": "f", "velo": 0, "b": "#c95927", "mueve": True}}, fotos={"f": FOTO}); check(pid() == P0, "también una foto")
conf(pages=[{"name": "GIF", "keys": [k(0, "", "", "#2A2F3A", {"type": "clock"}), {**k(2, "GIF", "", "#2A2F3A", {"type": "media", "key": "next"}), "image": GIF, "lleno": True}]}]); s = set()
for _ in range(14): s.add(tuple(v > 128 for v in pixel(pixels(), W * 5 / 12, H * .12)))
shot("gif.png"); check(len(s) == 2 and pid() == P0, "un GIF se mueve en su tecla", s)
conf(); http_("POST", "/api/twitch", json.dumps({"action": "avisos"})); time.sleep(1.2); shot("aviso-twitch.png"); a = pixels(); time.sleep(22); b = pixels(); shot("aviso-twitch-fin.png"); y = int(H * .1); check(any(pixel(a, x, y) != pixel(b, x, y) for x in range(W // 4, 3 * W // 4, 6)), "los avisos de quién llega salen arriba y se van solos")
conf(pages=[{"name": "Resumen", "keys": [k(0, "Resumen", "🏆", "#8E4EC6", {"type": "summary"})]}]); key(0); time.sleep(1.5); shot("resumen.png"); x = sh("uiautomator dump /sdcard/v.xml >/dev/null; cat /sdcard/v.xml"); check("directo" in x.lower() and pid() == P0, "la tecla del resumen lo abre", re.findall(r'text="([^"]+)"', x)[:4]); sh("input keyevent 4"); time.sleep(1); check(top() == "MainActivity", "y «Atrás» lo cierra")
x, y = W * 5 // 12, H // 2; sh(f"input swipe {x} {y} {x} {y} 250"); time.sleep(1.5); a = top(); sh(f"input swipe {x} {y} {x} {y} 1000"); time.sleep(3); b = top(); check((a, b) == ("MainActivity", "otra"), "mantener un hueco vacío abre el editor; tocarlo, no", (a, b)); sh("input keyevent 4"); time.sleep(2)
conf(barra_sin=["hora", "cpu", "fps"], reposo="fondo", aspecto={"fondo": LUCES}, salvapantallas=1, reposo_cable=True); time.sleep(75); shot("reposo-fondo.png"); m = margin(); check(len(set(m)) > 4 and pid() == P0, "en reposo, con el fondo y la hora", m[::12]); m = moved(0, H); check(min(m) == 0, "y sin gastar", m); tap(W // 2, H // 2); time.sleep(1); shot("reposo-despierta.png")
conf(salvapantallas=1); a = pixels(); sh("input keyevent 26"); time.sleep(5); w = sh("dumpsys power | grep mWakefulness="); check("Awake" in w and top() == "MainActivity", "con el cable puesto, la pantalla apagada se vuelve a encender", w.strip()); time.sleep(62); m = margin(); check(sum(pixel(a, W * 5 / 12, H * .2)) == sum(pixel(pixels(), W * 5 / 12, H * .2)), "y no salta el salvapantallas"); conf()

# Con Twitch de verdad: a un ID inventado tiene que contestar que no lo conoce. Solo informa: que Twitch falle no es culpa de la app.
sh("svc wifi enable"); time.sleep(8); http_("POST", "/api/twitch", json.dumps({"action": "login", "client": "a1" * 15})); t = {}
for _ in range(60):
    t = json.loads(http_("GET", "/api/status")[1]).get("twitch") or {}
    if t.get("problem") or t.get("code"): break
    time.sleep(0.5)
print("  · Twitch de verdad, con un ID inventado:", json.dumps(t, ensure_ascii=False))

print("— Programas con root"); apk = sh(f"pm path {PKG}").replace("package:", "")
sh("mount -t tmpfs t /sys/class/udc && mkdir /sys/class/udc/x && echo configured > /sys/class/udc/x/state")  # como con el cable puesto
sh("rm -f /data/local/tmp/k /data/local/tmp/m; touch /data/local/tmp/k /data/local/tmp/m")
out = hid(b"kbd 0800060000000000\ns 30\nkbd 0000000000000000\nmedia e900\nbasura\nkbd zz\n", "__OK__", 3); k, m = (sh(f"xxd -p /data/local/tmp/{x} 2>/dev/null || od -An -tx1 /data/local/tmp/{x}").replace(" ", "") for x in "km")
check("READY" in out, "el escritor del teclado arranca", out[:90]); check(out.count("__OK__") == 3 and k == "0" * 16 and m == "0000", "escribe las pulsaciones y, al cerrarse la app, suelta lo que quedaba pulsado", (out[:120], k, m))
out = hid(b"", "__USB__", 1); check("__USB__ 1" in out, "y dice que hay un ordenador al otro lado", out[:90])
sh("echo 'not attached' > /sys/class/udc/x/state; rm /data/local/tmp/k; touch /data/local/tmp/k")
out = hid(b"kbd 0800060000000000\n", "__ERR__", 1); check("sin ordenador" in out and sh("wc -c < /data/local/tmp/k") == "0", "sin cable no toca el teclado USB", out[:90])
out = hid(b"", "__USB__", 1); check("__USB__ 0" in out, "y dice que no hay ningún ordenador", out[:90])
p = subprocess.Popen(["adb", "shell", f"CLASSPATH={apk} timeout 8 app_process /system/bin {PKG}.RootDhcp lo /data/local/tmp/so"], stdout=subprocess.PIPE); time.sleep(6); p.terminate(); check(b"DHCP escuchando" in p.stdout.read(), "el servidor de direcciones arranca")
lg = sh("cat /data/data/org.sdm.panel/files/sdm.log"); print("  registro:\n" + "\n".join("    " + l for l in lg.splitlines()[-14:]))
crash = sh("logcat -d -b crash | grep -A12 org.sdm.panel"); check(not crash, "ningún cierre inesperado", crash[:900])
print("\nTODO CORRECTO" if not bad else "\nFALLOS: " + "; ".join(bad)); sys.exit(1 if bad else 0)
