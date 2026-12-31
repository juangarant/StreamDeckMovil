#!/usr/bin/env python3
"""El panel en un Android emulado, enchufado a un ordenador:  movil_pc.py <apk>

El ordenador es de mentira, pero el móvil no lo nota: un «su» que hace lo que se le pide, como el de Magisk; una red como la del
cable; al otro lado, alguien que contesta como SDM Escritorio; y un OBS simulado (pc/obs_falso.py). Se tocan las teclas en la
pantalla y se mira qué le llega a cada uno: las barras de volumen, los ambientes y las rutinas del directo. Y que la conexión no se
corta: hay cosas que Android no deja hacer en el hilo de la pantalla, y eso solo se ve aquí.
"""
import base64, os, socket, sys, tempfile, zlib
HERE = os.path.dirname(os.path.abspath(__file__))
exec(open(os.path.join(HERE, "movil.py"), encoding="utf-8").read().split('\nadb("logcat", "-c")')[0])  # lo mismo que allí: la pantalla y el editor
def until(ok, t=10):
    e = time.time() + t
    while not (r := ok()) and time.time() < e: time.sleep(0.2)
    return r

# ---------------------------------------------------------------- el cable

SU = r"""#!/system/bin/sh
# Lo que se le pide lo hace un intérprete de root que espera en este puerto. El teclado USB no se puede montar aquí: se dice que ya está.
P='sh() { case "$1" in */hid_setup.sh) echo "kbd -> /dev/hidg0"; echo "media -> /dev/hidg1"; echo "net -> dummy0"; echo OK;; *) command sh "$@";; esac; }'
if [ "$1" != -c ]; then { printf '%s\n' "$P"; while IFS= read -r l; do printf '%s\n' "${l//\/sys\/class\/hidg\/hidg0//dev/hidg0}"; done; } | nc 127.0.0.1 9998
elif [ "${2#*RootHid}" != "$2" ]; then { printf '%s\n' "$P" "$2"; cat; } | nc 127.0.0.1 9998
else printf '%s\n' "$P" "$2" exit | nc 127.0.0.1 9998; fi
"""
CABLE = """setenforce 0; cmd wifi add-network Prueba open
ip link add dummy0 type dummy; ip link set dummy0 up; ip addr add 192.168.77.1/24 dev dummy0; ip addr add 192.168.77.2/24 dev dummy0
touch /dev/hidg0 /dev/hidg1; chmod 666 /dev/hidg0 /dev/hidg1; mount -t tmpfs t /sys/class/udc; mkdir /sys/class/udc/x; echo configured > /sys/class/udc/x/state
cd /data/local/tmp; mkdir -p xbin; cp -a /system/xbin/. xbin/; cp su.sh xbin/su.sdm; mv xbin/su.sdm xbin/su; chown 0:0 xbin/su; chmod 755 xbin xbin/su; mount -o bind /data/local/tmp/xbin /system/xbin
nohup nc -s 127.0.0.1 -p 9998 -L sh > /dev/null 2>&1 < /dev/null &
nohup nc -s 192.168.77.2 -p 4455 -L nc 127.0.0.1 4455 > /dev/null 2>&1 < /dev/null &
"""
print("—", sh("getprop ro.build.fingerprint")); adb("logcat", "-c"); adb("root")
if not until(lambda: "uid=0" in sh("id"), 40): lost("el emulador no deja ser root")
sh("wm size 1080x2340; wm density 420; settings put system accelerometer_rotation 0; settings put system user_rotation 1; svc power stayon true; settings put secure immersive_mode_confirmations confirmed")
adb("forward", "tcp:17880", "tcp:7880"); adb("reverse", "tcp:4455", "tcp:4455")
with tempfile.NamedTemporaryFile("w", suffix=".sh", delete=False) as f: f.write(SU)
adb("push", f.name, "/data/local/tmp/su.sh"); out = sh(CABLE); time.sleep(1)
print("  ", out.replace("\n", " · ")[:600]); print("  ", sh("ip addr show dummy0 | grep inet; ls -la /system/xbin/su; pidof nc; getenforce").replace("\n", " · "))

# ---------------------------------------------------------------- el ordenador

falso = subprocess.Popen([sys.executable, os.path.join(HERE, "pc", "obs_falso.py"), "127.0.0.1"])
def mando():
    try: return socket.create_connection(("127.0.0.1", 4456), 2)
    except OSError: return None
ctl = until(mando); ctl.settimeout(10); rd = ctl.makefile("r", encoding="utf-8")
def ask(q): ctl.sendall((q + "\n").encode()); return rd.readline().strip()
def did(): return " · ".join(" ".join(str(x) for x in e[1:]) for e in json.loads(ask("diario")))  # lo que se le ha mandado hacer a OBS desde la última vez
live = lambda: ask("dime live") != "false"
scene = lambda: json.loads(ask("dime scene"))

def png(c, n=48):
    part = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    return base64.b64encode(b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", n, n, 8, 2, 0, 0, 0)) + part(b"IDAT", zlib.compress((b"\0" + bytes(c) * n) * n)) + part(b"IEND", b"")).decode()

class Escritorio:
    """SDM Escritorio, de mentira: contesta lo que contestaría el de verdad y apunta lo que se le pide."""
    def __init__(s):
        s.apps = {i: {"id": i, "name": n, "vol": v, "muted": False, "open": True, "bundle": i, "pid": p} for p, i, n, v in ((101, "com.spotify.client", "Spotify", 0.6), (102, "com.juego", "El juego", 0.8), (103, "com.hnc.Discord", "Discord", 1.0))}
        s.got, s.times, s.on, s.want, s.p, s.lock = [], 0, False, {}, None, threading.Lock()
        threading.Thread(target=s.loop, daemon=True).start(); threading.Thread(target=s.sound, daemon=True).start()
    def loop(s):
        while True:
            p = subprocess.Popen(["adb", "shell", "nc -s 192.168.77.2 192.168.77.1 7881"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL); first = True; s.p = p
            s.send({"t": "hello", "app": "sdm-escritorio", "version": "2.0", "build": 999, "os": "mac", "can": ["copias", "iconos", "volumen", "volumenes", "ambientes", "niveles"]})
            for l in p.stdout:
                try: m = json.loads(l)
                except ValueError: continue  # «Connection refused», mientras la app no está
                if first: first = False; s.times += 1
                s.hear(m)
            p.wait(); s.on = False; time.sleep(0.5)
    def send(s, m):
        with s.lock:
            try: s.p.stdin.write((json.dumps(m) + "\n").encode()); s.p.stdin.flush()
            except OSError: pass
    def tell(s):
        rows = [dict(s.apps[a["app"]], id=a["app"], name=a["name"]) for a in s.want.get("volumes", []) if a["app"] in s.apps]
        s.send({"t": "volumes", "apps": rows, **({"all": list(s.apps.values())} if s.want.get("all_volumes") else {})})
    def sound(s):  # cuánto suena cada uno, diez veces por segundo
        n = 0
        while True:
            time.sleep(0.1); n += 1
            if s.on: s.send({"t": "levels", "l": {i: 20 + (n * 17 + 31 * j) % 75 for j, i in enumerate(s.apps)}})
    def hear(s, m):
        t = m.get("t"); s.got.append((time.time(), m)); r = {}
        if t == "ping": s.send({"t": "pong"})
        elif t == "follow": s.want = m; s.tell()
        elif t == "levels": s.on = m["on"]
        elif t == "volumes": r = {"ok": True, "volumes": list(s.apps.values())}
        elif t == "icon": r = {"ok": True, "png": png({"com.spotify.client": (30, 215, 96), "com.juego": (220, 60, 60)}.get(m["app"], (88, 101, 242)))}
        elif t in ("volume", "mood"):
            for v in [m] if t == "volume" else m["apps"]:
                a = s.apps[v["app"]]
                if "vol" in v: a["vol"] = round(v["vol"], 3)
                a["muted"] = v.get("muted", a["muted"] if "vol" in v else not a["muted"])
            r = {"ok": True, "done": 1, "missing": []}; s.tell()
        elif "id" in m: r = {"error": "esto no lo hace la prueba"}
        if "id" in m: s.send({"t": "reply", "id": m["id"], **r})
    def new(s, *t): l = [m for _, m in s.got if m.get("t") in t]; s.got = [x for x in s.got if x[1].get("t") not in t]; return l  # lo que ha pedido desde la última vez

MUSICA = {"app": "com.spotify.client", "name": "Spotify"}
rut = lambda op, scene, **m: {"type": "rutina", "op": op, "scene": scene, **m}
k = lambda pos, label, icon, color, action: {"pos": pos, "label": label, "icon": icon, "color": color, "action": action}
cfg = {"version": 1, "saved": 5, "cols": 4, "rows": 2, "iconos_lucide": 1, "salvapantallas": 0, "obs": {"host": "192.168.77.2", "port": 4455, "password": "secreta"}, "pages": [{"name": "Directo", "keys": [
    k(0, "Empezar directo", "🔴", "#E5484D", rut("empezar", "Juego", mic="off", vols=[{**MUSICA, "vol": 0.7}], confirm=True)), k(1, "Ahora vuelvo", "☕", "#E2A400", rut("vuelvo", "Pausa")),
    k(2, "Terminar directo", "👋", "#8E4EC6", rut("terminar", "Con chat", mic="off", wait=7, apps=[MUSICA], confirm=True)), k(3, "Silenciar el micrófono", "🎙️", "#0091FF", {"type": "obs", "request": "ToggleInputMute", "data": {"inputName": "Mic"}}),
    k(4, "Jugar", "🎮", "#30A46C", {"type": "ambiente"}), k(5, "Siguiente", "⏭️", "#3E63DD", {"type": "media", "key": "next"})]}, {"name": "Volumen", "volumenes": True, "keys": []}]}

pc = Escritorio(); r = adb("install", "-r", NEW); check("Success" in r, "se instala", r); print("  ", sh(f"dumpsys package {PKG} | grep -E 'versionCode|versionName'"))
start(); check(ready(), "arranca"); http_("PUT", "/api/config", json.dumps(cfg)); st = {}
def linked(): st.update(json.loads(http_("GET", "/api/status")[1])); return st["hid"] and st["net"] and st["obs"] and st["agent"]["connected"]
ok = until(linked, 40); check(ok, "ve el cable, el ordenador, SDM Escritorio y OBS", {x: st.get(x) for x in ("hid", "hid_problem", "net", "obs")} | {"agent": st["agent"]["connected"], "os": st["system"]})
if not ok: print(sh(f"cat /data/data/{PKG}/files/sdm.log | tail -40")); lost("sin conexión no se puede seguir")
time.sleep(22)  # lo que hace al arrancar (buscar el wifi, prepararse para ir más rápido), que no moleste
W, H = shot("pc-panel.png"); P0 = pid(); T0 = pc.times; check(T0 == 1, "y no se ha soltado mientras arrancaba", T0)
tab = [f"input tap {W // 2 + x} {H - 34}" for x in (-80, 80)]  # las dos pestañas: con nombres igual de largos, quedan una a cada lado del centro
at = lambda pos: (W * (pos % 4 * 2 + 1) // 8, H * (pos // 4 * 2 + 1) // 4)
def tap(pos): x, y = at(pos); sh(f"input tap {x} {y}")
def hold(pos): x, y = at(pos); sh(f"input swipe {x} {y} {x} {y} 1300")
def where(t):  # el centro de lo que se llama «t» en la pantalla
    for _ in range(5):
        for n in re.findall(r"<node [^>]*>", sh("uiautomator dump /sdcard/v.xml >/dev/null; cat /sdcard/v.xml")):
            if f'text="{t}"' in n: a = [int(v) for v in re.findall(r"\d+", re.search(r'bounds="([^"]*)"', n)[1])]; return (a[0] + a[2]) // 2, (a[1] + a[3]) // 2
        time.sleep(1)
frames = lambda: " · ".join(l.strip() for l in sh(f"dumpsys gfxinfo {PKG}").splitlines() if re.search(r"Total frames|Janky frames:|50th|90th|99th", l))[:200]

print("— Las barras de volumen"); pc.new("levels", "volume"); sh(tab[1]); ok = until(lambda: pc.on and pc.want.get("all_volumes"), 5); time.sleep(3); shot("pc-volumenes.png")
check(ok, "al abrir la página pide los programas y cuánto suenan", pc.want); m = moved(H * .2, H * .8); check(min(m) > 0, "las barras se mueven con el sonido", m)
sh(f"dumpsys gfxinfo {PKG} reset"); time.sleep(5); print("  · fluidez con tres barras moviéndose, 5 s:", frames())
x = W // 6; sh(f"input swipe {x} {int(H * .72)} {x} {int(H * .42)} 600"); time.sleep(0.8); v = pc.new("volume"); shot("pc-volumenes-dedo.png")
check(len(v) > 1 and v[0]["app"] == "com.spotify.client" and v[-1].get("vol", 0) > 0.75 and [y["vol"] for y in v] == sorted(y["vol"] for y in v), "con el dedo, sube el volumen de ese programa y solo el de ese", [(y["app"], y.get("vol")) for y in v][-4:])
sh(f"input tap {x} {H // 2}"); a = until(lambda: pc.apps["com.spotify.client"]["muted"], 3); time.sleep(0.6); shot("pc-volumenes-silencio.png"); sh(f"input tap {x} {H // 2}"); check(a and until(lambda: not pc.apps["com.spotify.client"]["muted"], 3), "un toque lo silencia, y otro lo devuelve", pc.new("volume"))
sh(tab[0]); check(until(lambda: not pc.on, 10), "al salir de la página, el ordenador deja de medir")  # espera un poco: se puede estar pasando de página
for i in range(12): sh(tab[i % 2 ^ 1]); time.sleep(0.3)
time.sleep(1); check(pc.times == T0 and pid() == P0 and linked(), "de una página a otra, muchas veces: la conexión no se corta", (T0, pc.times))

print("— Los ambientes"); sh(tab[0]); time.sleep(1); pc.new("mood"); tap(4); time.sleep(1.2); shot("pc-ambiente-vacio.png"); check(not pc.new("mood"), "sin nada guardado, tocarla no cambia nada")
for a, v in zip(pc.apps.values(), (0.35, 0.9, 0.5)): a["vol"] = v
hold(4); time.sleep(1.5); shot("pc-ambiente-guardar.png"); g = where("Guardar"); g and sh("input tap %d %d" % g)
vols = lambda: {v["name"]: v["vol"] for v in json.loads(http_("GET", "/api/config")[1])["pages"][0]["keys"][4]["action"].get("vols", [])}
check(g and until(lambda: len(vols()) == 3, 5), "manteniéndola, pregunta y guarda cómo están", vols()); time.sleep(1); shot("pc-ambiente-guardado.png")
for a in pc.apps.values(): a["vol"] = 1.0; a["muted"] = a["name"] == "Discord"
pc.tell(); time.sleep(0.5); tap(4); m = until(lambda: pc.new("mood"), 4) or []; check(len(m) == 1 and {a["name"]: (a["vol"], a.get("muted", False)) for a in m[0]["apps"]} == {"Spotify": (0.35, False), "El juego": (0.9, False), "Discord": (0.5, False)}, "un toque los deja como se guardaron, todos de una vez", m)

print("— Las rutinas del directo"); did(); tap(0); time.sleep(1.5); check(not live() and "StartStream" not in did(), "«Empezar», con un toque de pasada, no empieza"); hold(0); ok = until(live, 8); time.sleep(1.5); shot("pc-directo.png"); d = did()
check(ok and d == "SetInputMute Mic True · SetInputMute Mic 2 True · SetCurrentProgramScene Juego · StartStream True" and pc.apps["com.spotify.client"]["vol"] == 0.7, "manteniéndola: los micros, la música, la escena y, cuando ya está todo, a emitir", (d, pc.apps["com.spotify.client"]["vol"]))
tap(3); time.sleep(1); did(); tap(1); time.sleep(2.2); shot("pc-vuelvo.png"); a = did(); tap(1); time.sleep(1.2); b = did(); check((a, b) == ("SetInputMute Mic True · SetCurrentProgramScene Pausa", "SetInputMute Mic False · SetCurrentProgramScene Juego"), "«Ahora vuelvo» cierra el micro y pone la escena, y con otro toque vuelve todo", (a, b))
pc.new("mood"); hold(2); time.sleep(2); shot("pc-terminar.png"); a = scene(); tap(2); time.sleep(1.5); shot("pc-terminar-no.png"); b = did(); check(a == "Con chat" and scene() == "Juego" and live() and "StopStream" not in b, "«Terminar» espera, y mientras tanto un toque lo deja como estaba", b)
hold(2); ok = until(lambda: not live(), 14); time.sleep(1.5); shot("pc-terminado.png"); d = did(); v = [m["apps"][0]["vol"] for m in pc.new("mood")]
check(ok and scene() == "Con chat" and d == "SetInputMute Mic True · SetCurrentProgramScene Con chat · StopStream · SetInputMute Mic False", "si no, corta, y después devuelve el micro", d); check(len(v) > 5 and v[:-1] == sorted(v[:-1], reverse=True) and min(v) < 0.1 and v[-1] == 0.7, "la música se va apagando, y luego vuelve a su volumen", v)

print("— El cable"); check(pc.times == T0 and pid() == P0, "después de todo, la misma conexión", (T0, pc.times)); sh("echo 'not attached' > /sys/class/udc/x/state; ip link set dummy0 down"); ok = until(lambda: not linked() and not st["agent"]["connected"], 6); time.sleep(1); shot("pc-sin-cable.png"); check(ok, "al quitarlo, se entera")
sh("ip link set dummy0 up; echo configured > /sys/class/udc/x/state"); t = time.time(); ok = until(linked, 25); check(ok, "y al ponerlo, vuelve todo solo", f"{time.time() - t:.1f} s"); sh(tab[1]); check(until(lambda: pc.on, 5), "también las barras"); time.sleep(1.5); shot("pc-volumenes-fin.png")
lg = sh(f"cat /data/data/{PKG}/files/sdm.log"); print("  registro:\n" + "\n".join("    " + l[:200] for l in lg.splitlines()[-30:]))
n = sh("logcat -d | grep -E 'NetworkOnMainThread|ANR in org.sdm' | head -5"); check(not n, "nada en el hilo que no es", n[:400]); crash = sh("logcat -d -b crash | grep -A12 org.sdm.panel"); check(not crash, "ningún cierre inesperado", crash[:900]); falso.kill()
print("\nTODO CORRECTO" if not bad else "\nFALLOS: " + "; ".join(bad)); os._exit(1 if bad else 0)
