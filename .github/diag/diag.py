#!/usr/bin/env python3
"""Temporal: por qué se apaga el Android emulado al personalizar. diag.py <apk> <variante>"""
import glob, http.client, json, os, struct, subprocess, sys, time
APK, V = sys.argv[1], sys.argv[2]
PKG, T0 = "org.sdm.panel", time.time()
NEON = {"fondo": {"id": "neon", "c": ["#0b0618", "#170a30"], "a": 180, "luces": [[0.14, 0.95, 0.6, 0.85, "#ff2fb3", 0.36], [0.86, 0.05, 0.6, 0.85, "#18d7ff", 0.32]], "trama": ["cuadros", "#b26bff", 0.17], "b": "#201639"}, "estilo": "neon", "letra": "futurista"}
def adb(*a, timeout=60, raw=False):
    try: r = subprocess.run(["adb", *a], capture_output=True, timeout=timeout)
    except subprocess.TimeoutExpired: return b"" if raw else "(sin respuesta)"
    return r.stdout if raw else (r.stdout + r.stderr).decode("utf-8", "replace").strip()
def sh(c, **k): return adb("shell", c, **k)
def say(*a): print(f"{time.time() - T0:6.1f}", *a, flush=True)
def http_(m, p, b=None):
    c = http.client.HTTPConnection("127.0.0.1", 17880, timeout=15); c.request(m, p, b, {"Host": "127.0.0.1:7880", "X-SDM": "1"}); r = c.getresponse(); return r.status, r.read()
def dumps():
    for f in sorted(glob.glob("/tmp/**/*.dmp", recursive=True) + glob.glob(os.path.expanduser("~/.android/**/*.dmp"), recursive=True)):
        d = open(f, "rb").read()
        if d[:4] != b"MDMP": continue
        n, rva = struct.unpack("<II", d[8:16]); st = {}
        for i in range(n): t, s, r = struct.unpack("<III", d[rva + i * 12:rva + i * 12 + 12]); st[t] = (s, r)
        mods = []
        if 4 in st:
            r = st[4][1]
            for i in range(struct.unpack("<I", d[r:r + 4])[0]):
                o = r + 4 + i * 108; base, size, _, _, nm = struct.unpack("<QIIII", d[o:o + 24]); l = struct.unpack("<I", d[nm:nm + 4])[0]; mods.append((base, size, d[nm + 4:nm + 4 + l].decode("utf-16-le", "replace")))
        at = lambda a: next((f"{m.split('/')[-1]}+{a - b:#x}" for b, s, m in mods if b <= a < b + s), None)
        print("volcado", f, len(d))
        if 6 not in st: continue
        r = st[6][1]; tid = struct.unpack("<I", d[r:r + 4])[0]; code, fl, rec, addr = struct.unpack("<IIQQ", d[r + 8:r + 32]); cs, cr = struct.unpack("<II", d[r + 160:r + 168]); rip = struct.unpack("<Q", d[cr + 0xF8:cr + 0x100])[0]; rsp = struct.unpack("<Q", d[cr + 0x98:cr + 0xA0])[0]
        print("  señal", code, "dirección", hex(addr), "en", at(rip) or hex(rip)); r = st[3][1]; seen = []
        for i in range(struct.unpack("<I", d[r:r + 4])[0]):
            o = r + 4 + i * 48
            if struct.unpack("<I", d[o:o + 4])[0] != tid: continue
            a, sz, sr = struct.unpack("<QII", d[o + 24:o + 40])
            for p in range(max(0, rsp - a) & ~7, sz - 7, 8):
                w = at(struct.unpack("<Q", d[sr + p:sr + p + 8])[0])
                if w and not w.startswith(("ld-linux", "libc.so")): seen.append(w)
        print("  pila:", " < ".join(seen[:70]))
def stacks():  # qué está haciendo cada hilo del emulador
    pid = subprocess.run("pgrep -f qemu-system | head -1", shell=True, capture_output=True, text=True).stdout.strip()
    if not pid: print("ya no hay emulador"); return
    o = subprocess.run(f"sudo timeout 60 gdb -p {pid} -batch -ex 'set pagination off' -ex 'thread apply all bt 22' 2>/dev/null", shell=True, capture_output=True, text=True).stdout; open("pilas.txt", "w").write(o); same = {}
    for t in o.split("\nThread ")[1:]:
        name = t.split('"')[1] if '"' in t.split("\n")[0] else "?"; f = []
        for l in t.split("\n")[1:]:
            if l.startswith("#"): w = l.split(" in ", 1)[-1] if " in " in l else l.split(None, 1)[-1]; f.append((w.split(" (")[0] if not w.startswith("??") else "?" + (l.rsplit("/", 1)[-1] if " from " in l else ""))[:90])
        same.setdefault(" < ".join(f), []).append(name)
    print("--- hilos"); [print(len(n), ",".join(sorted(set(n)))[:120], "::", k[:1500]) for k, n in sorted(same.items(), key=lambda x: -len(x[0]))]
def lost(where_):
    say("SIN RESPUESTA:", where_); stacks(); time.sleep(25); print("dispositivos:", adb("devices", timeout=10).replace("\n", " "), "· contesta:", sh("echo si", timeout=10))
    print(subprocess.run("ps aux | grep -i [q]emu | cut -c1-160; free -m | head -2; sudo dmesg | tail -n 4", shell=True, capture_output=True, text=True).stdout)
    if V == "gdb": time.sleep(8); print("--- depurador"); print("\n".join(l[:300] for l in open("gdb.txt", errors="replace").read().split("\n") if not l.startswith(("[New", "[Thread", "warning"))) [-9000:])
    print("--- emulador\n" + open("emulador.log", errors="replace").read()[-900:]); print("--- logcat"); print(subprocess.run("tail -n 25 logcat.txt | cut -c1-200", shell=True, capture_output=True, text=True).stdout); sys.exit(1)
def look(what, n=1, wait=1):
    for i in range(n):
        d = adb("exec-out", "screencap", "-p", raw=True, timeout=12)
        if d[:4] != b"\x89PNG": lost(f"{what} ({i})")
        open(f"{what}.png", "wb").write(d); time.sleep(wait)
    if n > 0 and not what.startswith("bucle"): say("bien:", what)
adb("logcat", "-c"); subprocess.Popen("adb logcat -b all -v time > logcat.txt", shell=True)
sh("wm size 1080x2340; wm density 420; settings put system accelerometer_rotation 0; settings put system user_rotation 1; svc power stayon true; settings put global animator_duration_scale 0"); adb("forward", "tcp:17880", "tcp:7880")
say(sh("getprop ro.build.fingerprint"), sh("dumpsys SurfaceFlinger | grep -i GLES"), sh("dumpsys webviewupdate | grep -i current")); say(adb("install", "-r", APK, timeout=120)); sh(f"am start -W -n {PKG}/.MainActivity"); time.sleep(6)
colors = ["#C0392B", "#8E44AD", "#2C3E50", "#16A085", "#6C5CE7", "#D35400"]
cfg = {"version": 1, "saved": 5, "cols": 5, "rows": 3, "iconos_lucide": 1, "salvapantallas": 0, "pages": [{"name": "Página A", "keys": [{"pos": i, "label": f"Tecla {i}", "icon": "🎮", "color": colors[i % 6], "action": {"type": "counter", "step": 1}} for i in range(12)]}, {"name": "Página B", "keys": []}]}
say("PUT", http_("PUT", "/api/config", json.dumps(cfg))[0]); time.sleep(3); look("panel")
TEMAS = json.load(open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "temas.json")))
def loop(what, secs):
    e = time.time() + secs; i = 0
    while time.time() < e:
        for n, t in TEMAS.items():
            i += 1; c = {**cfg, "saved": 5 + i, "aspecto": t} if t else {**cfg, "saved": 5 + i}; c["pages"] = [{**cfg["pages"][0], "keys": [{**k, "label": f"{n} {k['pos']}"} for k in cfg["pages"][0]["keys"]]}, cfg["pages"][1]]
            try: http_("PUT", "/api/config", json.dumps(c))
            except Exception as x: lost(f"{what} {n} (vuelta {i}): {x!r}")
            time.sleep(0.7); look(f"{what} {n} (vuelta {i})".replace(" ", "-"), 1, 0)
            if time.time() > e: break
    say("bien:", what, i, "cambios")
if V == "fondo": TEMAS = {k: {"fondo": v["fondo"]} for k, v in TEMAS.items() if v and v.get("fondo")}
if V == "teclas": TEMAS = {k: {x: y for x, y in v.items() if x != "fondo"} for k, v in TEMAS.items() if v}
if V == "uno": TEMAS = {f"aurora{i}": TEMAS["aurora"] for i in range(6)}
if V == "clasico": TEMAS = {f"clasico{i}": None for i in range(6)}
if V == "gdb":  # con el depurador puesto: dónde se cierra
    q = subprocess.run("pgrep -f qemu-system | head -1", shell=True, capture_output=True, text=True).stdout.strip(); g = open("gdb.txt", "w")
    subprocess.Popen(f"sudo gdb -p {q} -batch -ex 'set pagination off' -ex 'handle SIGUSR1 SIGUSR2 SIGPIPE SIGCHLD SIGALRM SIG34 SIG35 SIG36 nostop noprint pass' -ex 'continue' -ex 'bt 40' -ex 'info registers rip rsp' -ex 'x/6i $rip' -ex 'info threads' -ex 'kill'", shell=True, stdout=g, stderr=g); time.sleep(25); say("depurador puesto", sh("echo contesta"))
if V != "panel":
    if V == "tiembla": sh("settings put global animator_duration_scale 1")
    sh("input tap 200 1050"); time.sleep(6); look("editor", 2); loop("bucle-editor", 80)
else: loop("bucle-panel", 80)
say("TODO BIEN", V)
