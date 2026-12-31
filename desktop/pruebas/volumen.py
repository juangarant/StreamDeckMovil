#!/usr/bin/env python3
"""El volumen de cada programa: dos programas sonando de verdad, y se le cambia solo a uno.   volumen.py <programa> [pipewire]

En Linux pone en marcha su propio PulseAudio (o PipeWire, que es el de Ubuntu), con dos salidas que no se oyen. En Windows necesita que haya una salida de sonido.
"""
import json, math, os, platform, queue, shutil, socket, struct, subprocess, sys, tempfile, threading, time, wave
from pathlib import Path

SYS = {"Windows": "windows", "Darwin": "mac"}.get(platform.system(), "linux"); APP = str(Path(sys.argv[1]).resolve()); bad = 0
try: sys.stdout.reconfigure(encoding="utf-8")
except Exception: pass
tmp = Path(tempfile.mkdtemp()); env = {**os.environ, "SDM_MOVIL": "127.0.0.2"}; open_ = []
def check(ok, what, extra=""):
    global bad; bad += not ok; print(("  ✓ " if ok else "  ✗ ") + what + (f"  [{extra}]" if extra != "" else ""), flush=True); return ok
def until(f, limit=8):
    end = time.time() + limit
    while time.time() < end:
        if (r := f()): return r
        time.sleep(0.05)
def run(*a, **k): p = subprocess.Popen(list(a), stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, env=env, **k); open_.append(p); return p
def pactl(*a): return subprocess.run(["pactl", *a], capture_output=True, text=True, env=env).stdout

with wave.open(str(tmp / "tono.wav"), "wb") as w:
    w.setnchannels(2); w.setsampwidth(2); w.setframerate(44100); w.writeframes(b"".join(struct.pack("<hh", *(int(2000 * math.sin(i / 20)),) * 2) for i in range(44100 * 60)))
if SYS == "linux":
    (tmp / "run").mkdir(mode=0o700); env.update(HOME=str(tmp), XDG_RUNTIME_DIR=str(tmp / "run")); [env.pop(k, None) for k in ("XDG_DATA_HOME", "XDG_CONFIG_HOME", "PULSE_SERVER", "DISPLAY", "WAYLAND_DISPLAY")]
    SINKS = [["module-null-sink", "sink_name=" + n, "sink_properties=device.description=" + n.capitalize()] for n in ("nada", "cascos")]
    if "pipewire" in sys.argv:
        for p in "pipewire", "wireplumber", "pipewire-pulse": run("dbus-run-session", "--", p) if p == "wireplumber" else run(p); until(lambda: (tmp / "run/pipewire-0").exists())
        until(lambda: "PipeWire" in pactl("info")); [pactl("load-module", *m) for m in SINKS]
    else: run("pulseaudio", "-n", "--daemonize=no", "--exit-idle-time=-1", "-L", "module-native-protocol-unix", *sum((["-L", " ".join(m)] for m in SINKS), []))
    if not check(until(lambda: "nada" in (t := pactl("list", "short", "sinks")) and "cascos" in t), "hay por dónde sonar", pactl("info").split("Server Name: ")[-1].split("\n")[0]): [p.kill() for p in open_]; sys.exit(1)
    pactl("set-default-sink", "nada"); pactl("set-default-source", "nada.monitor"); until(lambda: "Default Sink: nada" in pactl("info"))
# Un programa que abre el sonido en pausa y, al aparecer un archivo, empieza a sonar.
PAUSED = '''import ctypes as c, os, sys, time
p = c.CDLL("libpulse.so.0"); new = lambda f, *a: (setattr(getattr(p, f), "restype", c.c_void_p), getattr(p, f)(*a))[1]; P = c.c_void_p
class Spec(c.Structure): _fields_ = [("format", c.c_int), ("rate", c.c_uint32), ("channels", c.c_uint8)]
m = P(new("pa_threaded_mainloop_new")); p.pa_threaded_mainloop_start(m); x = P(new("pa_context_new", P(new("pa_threaded_mainloop_get_api", m)), b"Pausado")); p.pa_context_connect(x, None, 0, None)
while p.pa_context_get_state(x) != 4: time.sleep(0.05)
s = P(new("pa_stream_new", x, b"x", c.byref(Spec(3, 44100, 2)), None)); p.pa_stream_connect_playback(s, None, None, 1, None, None)
while p.pa_stream_get_state(s) != 2: time.sleep(0.05)
while not os.path.exists(sys.argv[1]): time.sleep(0.05)
p.pa_threaded_mainloop_lock(m); p.pa_stream_cork(s, 0, None, None); p.pa_threaded_mainloop_unlock(m)
while True: p.pa_threaded_mainloop_lock(m); n = getattr(p, "pa_stream_writable_size")(s) & 0xfffff; p.pa_stream_write(s, bytes(n), c.c_size_t(n), None, c.c_int64(0), 0) if n else 0; p.pa_threaded_mainloop_unlock(m); time.sleep(0.02)
'''
def play(name):
    if SYS == "windows":
        if name == "musica": return run("powershell", "-NoProfile", "-Command", f"(New-Object Media.SoundPlayer '{tmp / 'tono.wav'}').PlaySync()")
        return run(sys.executable, "-c", f"import winsound; winsound.PlaySound(r'{tmp / 'tono.wav'}', winsound.SND_FILENAME)")
    if not (tmp / name).exists(): shutil.copy(shutil.which("paplay"), tmp / name)
    return run(str(tmp / name), "--client-name=" + name.capitalize(), str(tmp / "tono.wav"))

srv = socket.socket(); srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); srv.bind(("127.0.0.2", 7881)); srv.listen(2); srv.settimeout(25)
try:
    check(b"pactl" not in Path(APP).read_bytes(), "no depende de «pactl»") if SYS == "linux" else None
    if SYS == "linux":
        for f in [*tmp.rglob("*cookie")]: f.unlink()  # sin la clave, PulseAudio solo se fía si ve de quién es la conexión
    run(APP); c, _ = srv.accept(); f = c.makefile("rb"); hello = json.loads(f.readline()); said, replies, levels, n = [], queue.Queue(), [], 0
    def send(**m): c.sendall((json.dumps(m) + "\n").encode())
    def read():
        try:
            for l in f: m = json.loads(l); (replies.put if m["t"] == "reply" else levels.append if m["t"] == "levels" else said.append)(m)
        except Exception: pass
    send(t="watch", on=False); threading.Thread(target=read, daemon=True).start()
    def ask(**m):
        global n; n += 1; send(id=str(n), **m); return replies.get(timeout=10)
    if SYS == "mac": # aquí no hay sonido: oírlo de verdad es cosa de volumen_mac.py
        check("volumen" in hello["can"], "dice que sabe hacerlo"); r = ask(t="volumes"); check(r.get("ok") and isinstance(r["volumes"], list), "dice qué programas suenan", r); raise SystemExit
    check("volumen" in hello["can"], "dice que sabe hacerlo")
    if SYS == "windows" and not ask(t="outputs")["outputs"]: check(ask(t="volumes").get("volumes") == [], "este Windows no tiene salida de sonido: la lista está vacía"); raise SystemExit
    now = lambda: {a["id"]: a for a in ask(t="volumes").get("volumes", [])}
    A, B = ("powershell", Path(sys.executable).stem.lower()) if SYS == "windows" else ("musica", "juego")
    pa = play("musica"); play("juego"); l = until(lambda: (x := now()) and A in x and B in x and x) or now()
    if not check(A in l and B in l, "ve los dos programas", l): raise SystemExit
    print("  · se llaman:", [a["name"] for a in l.values()]); before = l[B]
    send(t="follow", volumes=[{"app": A, "name": "Mi música"}, {"app": "no-existe", "name": "No existe"}])
    last = lambda: next((m["apps"] for m in reversed(said) if m["t"] == "volumes"), None)
    check(until(lambda: last() is not None) and [(a["id"], a["name"]) for a in last()] == [(A, "Mi música")], "manda al móvil solo los que tienen tecla, con su nombre de allí", last())
    t = time.time(); r = ask(t="volume", app=A, name="Mi música", vol=0.3); ms = (time.time() - t) * 1000; l = now()
    check(r.get("ok") and abs(l[A]["vol"] - 0.3) < 0.011 and all(l[B][k] == before[k] for k in ('vol', 'muted')), "baja uno y el otro sigue igual", (r, l)); check(ms < 200, "al momento (ms)", round(ms))
    check(until(lambda: abs(last()[0]["vol"] - 0.3) < 0.011, 3), "y se ve en la tecla", last())
    r = ask(t="volume", app=A, name=""); l = now(); check(r.get("muted") is True and l[A]["muted"] and not l[B]["muted"] and abs(l[A]["vol"] - 0.3) < 0.011, "un toque lo silencia, sin perder el volumen", (r, l))
    r = ask(t="volume", app=A, name=""); check(r.get("muted") is False and not now()[A]["muted"], "y otro lo devuelve", r)
    for i in range(1, 41): r = ask(t="volume", app=A, name="", vol=i / 40)
    check(r.get("ok") and now()[A]["vol"] == 1, "arrastrando deprisa, acaba donde se suelta el dedo", now()[A])
    ask(t="volume", app=A, name="", vol=0); check(now()[A]["vol"] == 0, "hasta el cero"); ask(t="volume", app=A, name="", vol=0.6)
    # Un ambiente de sonido: varios de una vez, cada uno a lo suyo.
    t = time.time(); r = ask(t="mood", apps=[{"app": A, "name": "Mi música", "vol": 0.3, "muted": True}, {"app": B, "name": "", "vol": 0.7}, {"app": "no-existe", "name": "Nadie", "vol": 0.1}, {"app": A, "vol": 0.9}]); ms = (time.time() - t) * 1000; l = now()
    check("ambientes" in hello["can"] and (r.get("done"), r.get("missing")) == (2, ["Nadie"]) and abs(l[A]["vol"] - 0.3) < 0.011 and l[A]["muted"] and abs(l[B]["vol"] - 0.7) < 0.011 and not l[B]["muted"], "un ambiente deja a cada uno como se guardó, y dice cuál falta", (r, l)); check(ms < 300, "de una vez (ms)", round(ms))
    ask(t="mood", apps=[{"app": A, "vol": 0.6}, {"app": B, "vol": before["vol"]}]); l = now(); check(abs(l[A]["vol"] - 0.6) < 0.011 and not l[A]["muted"] and l[B]["vol"] == before["vol"], "y otro, de vuelta", l)
    r = ask(t="mood", apps=[{"app": "no-existe", "name": "Nadie", "vol": 0.1}]); check("ninguno de esos programas" in r.get("error", ""), "si no hay ninguno, lo dice", r)
    # Cuánto suena cada uno, para que se muevan las barras. El tono está a 2000 de 32768: en la escala de 1 a 100, un 25.
    if SYS == "windows":
        check("niveles" in hello["can"] and not levels, "los niveles no los manda si no se los piden", levels[:2]); send(t="levels", on=True); lv = lambda: levels[-1]["l"] if levels else {}; near = lambda *p: until(lambda: all(abs(lv().get(x, 0) - 25) <= 3 for x in p), 5)
        check(near(A, B), "dice cuánto suena cada uno", lv()); ask(t="volume", app=A, name="", vol=0.1); time.sleep(0.5); check(near(A, B), "lo que suena de verdad, aunque se baje", lv()); ask(t="volume", app=A, name="", vol=0.6)
        spent = lambda: float(subprocess.run(["powershell", "-NoProfile", "-Command", "(Get-Process sdm-escritorio | Measure-Object CPU -Sum).Sum.ToString([cultureinfo]::InvariantCulture)"], capture_output=True, text=True).stdout.strip() or 0); k = len(levels); a, t = spent(), time.time(); time.sleep(8); x = (spent() - a) / (time.time() - t) * 100; check(x < 4, "casi sin gastar procesador (%)", (round(x, 1), len(levels) - k))
        send(t="levels", on=False); time.sleep(0.5); k = len(levels); time.sleep(1); check(len(levels) == k, "y al dejar de pedirlos, para")
    if SYS == "linux":
        # Uno en pausa: tiene el sonido abierto, pero no manda nada.
        run(sys.executable, "-c", PAUSED, str(tmp / "sigue")); check("niveles" not in hello["can"] and until(lambda: now().get("pausado", {}).get("quiet")) and not now()[A].get("quiet"), "sabe cuál está en pausa", now()); (tmp / "sigue").touch(); check(until(lambda: "quiet" not in now().get("pausado", {"quiet": 1})), "y cuándo sigue", now().get("pausado")); open_.pop().kill(); until(lambda: "pausado" not in now())
        t = pactl("list", "sink-inputs"); check("60%" in t.split("Musica")[0] + t and t.count("60%") >= 1 and "100%" in t, "el sistema dice lo mismo")
        play("musica"); check(until(lambda: pactl("list", "short", "sink-inputs").count("\n") == 3), "el mismo programa, sonando dos veces"); ask(t="volume", app=A, name="", vol=0.2); check(pactl("list", "sink-inputs").count(" 20%") == 4 and sum(not a.get("idle") for a in now().values()) == 2, "cuenta como uno, y cambian los dos", now())
        o = ask(t="outputs")["outputs"]; check({x["name"]: x["on"] for x in o} == {"Nada": True, "Cascos": False}, "ve las salidas y cuál está puesta", o)
        send(t="follow", output=True); heard = lambda n: until(lambda: any(m["t"] == "output" and m["name"] == n for m in said)); check(heard("Nada"), "la dice en la tecla")
        r = ask(t="output", outs=[]); check(r.get("name") == "Cascos" and until(lambda: "Default Sink: cascos" in pactl("info")), "cambia de salida", r); check(heard("Cascos"), "y la tecla se entera", said[-3:]); send(t="follow", volumes=[{"app": A, "name": "Mi música"}])
        for on in True, False: r = ask(t="mic"); check(r.get("muted") is on and until(lambda: f"Mute: {'yes' if on else 'no'}" in pactl("get-source-mute", "nada.monitor")), f"micrófono {'silenciado' if on else 'abierto'}", r)
        n_ = sum("volumes" not in ask(t="volumes") for _ in range(600)); check(n_ == 0, "600 preguntas seguidas, ninguna sin respuesta", n_)
    r = [ask(t="icon", app=x, name=l[x]["name"], sound=True) for x in (A, B)]; check(all("error" in x or x.get("png", "").startswith("iVBOR") for x in r) and (SYS != "windows" or "png" in r[0]), "su icono, si lo tiene", [list(x)[1:] for x in r])
    r = ask(t="volume", app="no-existe", name="Spotify", vol=0.5); check("«Spotify» no está abierto" in r.get("error", ""), "si no está abierto, lo dice", r)
    time.sleep(3.2)  # lo que tarda en apuntarse que ese programa suena
    for p in open_[2:] if SYS == "linux" else [pa]: 
        if p.args[0].endswith("musica") or p is pa: p.kill(); p.wait()
    check(until(lambda: last() == [], 6), "al cerrarlo, la tecla se entera", last())
    # Abiertos sin sonar: salen igual, se les puede dejar el volumen puesto, y se van al cerrarlos.
    if SYS == "linux":
        def quiet(name): shutil.copy(shutil.which("bash"), tmp / ("q" + name)); (tmp / "q").mkdir(exist_ok=True); shutil.move(tmp / ("q" + name), tmp / "q" / name); return run(str(tmp / "q" / name), "-c", "read x", stdin=subprocess.PIPE)
        Q, q = "spotify", quiet("spotify"); m_ = quiet("musica"); quiet("notas"); sound = lambda: play("spotify")
        pit = run("paplay", "--client-name=libcanberra", "--property=media.role=event", str(tmp / "tono.wav")); until(lambda: "libcanberra" in pactl("list", "sink-inputs"))
        l = until(lambda: (x := now()) and "spotify" in x and "musica" in x and x) or now(); check(l.get("musica", {}).get("idle") is True and "notas" not in l, "el que ya ha sonado sale con solo estar abierto; uno sin sonido, no", l)
        check(not any("canberra" in str(a) for a in l.values()) and "paplay" not in l, "los pitidos del sistema no salen", list(l)); pit.kill()
    else:
        Q = B; [p.kill() for p in open_ if p.args[0] == sys.executable]; until(lambda: B not in now())
        q = run(sys.executable, "-c", f"import tkinter, winsound, os; t = tkinter.Tk(); t.title('Prueba'); f = lambda: winsound.PlaySound(r'{tmp / 'tono.wav'}', winsound.SND_FILENAME | winsound.SND_ASYNC) if os.path.exists(r'{tmp / 'ya'}') else t.after(100, f); f(); t.mainloop()"); sound = lambda: (tmp / "ya").touch()
    send(t="follow", all_volumes=True); every = lambda: next(({a["id"]: a for a in m["all"]} for m in reversed(said) if "all" in m), {})
    check(until(lambda: every().get(Q, {}).get("idle") and every()[Q].get("open")), "un programa abierto que no suena sale solo en la página", every())
    r = ask(t="volume", app=Q, name="", vol=0.4); check(r.get("ok") and until(lambda: abs(every()[Q]["vol"] - 0.4) < 0.011, 3), "y se le puede dejar el volumen puesto", (r, every().get(Q)))
    sound(); check(until(lambda: Q in (x := every()) and not x[Q].get("idle") and abs(now()[Q]["vol"] - 0.4) < 0.011, 12), "al ponerse a sonar, suena a ese", (every().get(Q), pactl("list", "sink-inputs")[-900:] if SYS == "linux" else ""))
    [p.kill() for p in open_ if p is q or p.args[0].endswith("/spotify")]; t = time.time(); check(until(lambda: Q not in every(), 6), "al cerrarlo, se va solo (s)", round(time.time() - t, 1))
    # A uno que se ha cerrado, un ambiente le deja el volumen puesto para cuando vuelva.
    r = ask(t="mood", apps=[{"app": Q, "name": "", "vol": 0.25}]); check(r.get("done") == 1 and r.get("missing") == [], "un ambiente cuenta también con el que está cerrado", r); again = play("spotify" if SYS == "linux" else "juego")
    check(until(lambda: Q in (x := now()) and not x[Q].get("idle") and abs(x[Q]["vol"] - 0.25) < 0.011, 12), "y al abrirlo, suena a ese", now().get(Q)); again.kill(); until(lambda: Q not in every(), 6)
    if SYS == "linux": m_.kill()
    # Uno que SDM no tiene apuntado (suena muy poco): cerrado y abierto otra vez, se ve como lo tiene guardado el sistema y no al 100 %.
    if SYS == "windows" or "pipewire" in sys.argv:
        if SYS == "windows":
            ff = str(tmp / "firefox.exe"); shutil.copy(shutil.which("powershell"), ff); ps = lambda c: run(ff, "-NoProfile", "-Command", c); player = f"(New-Object Media.SoundPlayer '{tmp / 'tono.wav'}')"
            for d in "a", "b", "c":  # otros con el mismo nombre en otras carpetas, que se quedan al 100 %
                (tmp / d).mkdir(); shutil.copy(ff, tmp / d / "firefox.exe"); x = run(str(tmp / d / "firefox.exe"), "-NoProfile", "-Command", player + ".PlaySync()"); until(lambda: "firefox" in now() and not now().get("firefox", {}).get("idle"), 15); x.kill(); until(lambda: "firefox" not in now())
            x = ps(player + ".PlaySync()"); idle = lambda: ps(f"Add-Type -A System.Windows.Forms; $f = New-Object Windows.Forms.Form; $f.Text = 'Prueba'; $t = New-Object Windows.Forms.Timer; $t.Interval = 100; $t.add_Tick({{ if (Test-Path '{tmp / 'ya2'}') {{ $t.Stop(); {player}.Play() }} }}); $t.Start(); $f.ShowDialog()"); again = lambda: (tmp / "ya2").touch()
        else: x = play("firefox"); idle = lambda: quiet("firefox"); again = lambda: play("firefox")
        until(lambda: "firefox" in now() and not now().get("firefox", {}).get("idle"), 15); ask(t="volume", app="firefox", name="", vol=0.35); ask(t="volume", app="firefox", name=""); time.sleep(1.4); x.kill(); check(until(lambda: "firefox" not in every(), 6), "suena un momento y se cierra", every().get("firefox"))
        idle(); f1 = until(lambda: every().get("firefox"), 20) or {}; check(f1.get("idle") and f1["muted"] and abs(f1["vol"] - 0.35) < 0.011, "al volver a abrirlo sale como se quedó, no al 100 %", f1)
        again(); until(lambda: (y := every().get("firefox")) and not y.get("idle"), 12); time.sleep(1.2); f2 = every().get("firefox", {}); check(not f2.get("idle") and f2["muted"] == f1.get("muted") and abs(f2["vol"] - f1.get("vol", 9)) < 0.011, "y al sonar, está igual que se veía", f2)
        [p.kill() for p in open_ if "firefox" in p.args[0]]
    # Los sonidos del propio SDM no son un programa más. Y los que suenan por ALSA, con su nombre (así los llama PipeWire: «PipeWire ALSA [juego]»).
    if "pipewire" in sys.argv and shutil.which("aplay"):
        import http.server; (tmp / "web/sonidos").mkdir(parents=True); shutil.copy(tmp / "tono.wav", tmp / "web/sonidos/tono.wav")
        class Web(http.server.SimpleHTTPRequestHandler):
            def __init__(self, *a): super().__init__(*a, directory=str(tmp / "web"))
            def log_message(self, *a): pass
        web = http.server.ThreadingHTTPServer(("127.0.0.2", 7880), Web); threading.Thread(target=web.serve_forever, daemon=True).start()
        r = ask(t="sound", file="tono.wav", size=(tmp / "tono.wav").stat().st_size, mod=1, volume=0.2); shutil.copy(shutil.which("aplay"), tmp / "hades"); run("bash", "-c", f"exec -a aplay {tmp / 'hades'} -D pipewire {tmp / 'tono.wav'}")
        both = until(lambda: "ALSA [sdm-escritorio" in (s := pactl("list", "sink-inputs")) and "ALSA [hades" in s); check(both, "suenan SDM y un programa, los dos por ALSA", (r, "" if both else pactl("list", "sink-inputs")[-1500:]))
        time.sleep(1.5); l = every(); check(l.get("hades", {}).get("name", "").lower() == "hades" and not any("sdm" in k or "alsa" in k for k in l), "SDM no sale en las barras, y el otro sale con su nombre", l)
    time.sleep(3); k = len(said); time.sleep(2.5); check(len(said) == k, "si nada cambia, no manda nada")
except SystemExit: pass
finally:
    for p in reversed(open_): p.kill()
    if SYS == "linux": subprocess.run(["pkill", "-f", f"^{tmp}/"])  # la app se instala y sigue desde ahí
print("TODO CORRECTO" if not bad else f"FALLOS {bad}"); sys.exit(bool(bad))
