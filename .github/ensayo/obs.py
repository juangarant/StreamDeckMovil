#!/usr/bin/env python3
# Ensayo: OBS de verdad recogiendo el audio de cada programa, con SDM bajándolos.
import sys, re
from pathlib import Path
V = Path("desktop/pruebas/volumen_mac.py").resolve(); __file__ = str(V)
exec(V.read_text().split("extra = []\n")[0])
photo_ = photo
def photo(n):
    try: photo_(n)
    except OSError as e: print("sin foto", e)
def crash():
    time.sleep(6)
    for f in sorted((Path.home() / "Library/Logs/DiagnosticReports").glob("OBS*.ips"))[-1:]:
        j = json.loads(f.read_text().split("\n", 1)[1]); im = j["usedImages"]; print("CAÍDA de OBS", j.get("exception"), j.get("asi"), j.get("lastExceptionBacktrace") is not None)
        for t in j["threads"]:
            if t.get("triggered"): print("  hilo", t.get("name"), t.get("queue")); [print("   ", im[x["imageIndex"]].get("name"), x.get("symbol"), x.get("symbolLocation")) for x in t["frames"][:22]]
        f.unlink()
    logs = sorted((HOME / "logs").glob("*")); print("REGISTRO", logs[-1].read_text()[-3000:] if logs else "sin registro", flush=True)
OBS, HOME = "com.obsproject.obs-studio", Path.home() / "Library/Application Support/obs-studio"
class Web:
    def __init__(s, events=0):
        s.s = socket.create_connection(("127.0.0.1", 4455), 5); s.s.sendall(b"GET / HTTP/1.1\r\nHost: x\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: AAAAAAAAAAAAAAAAAAAAAA==\r\nSec-WebSocket-Version: 13\r\n\r\n")
        s.f = s.s.makefile("rb")
        while s.f.readline().strip(): pass
        s.levels = {}; s.n = 0; s.q = queue.Queue(); s.get(); s.put({"op": 1, "d": {"rpcVersion": 1, "eventSubscriptions": events}}); s.get(); s.s.settimeout(None); threading.Thread(target=s.loop, daemon=True).start()
    def put(s, m):
        b = json.dumps(m).encode(); n = len(b); s.s.sendall(bytes([0x81]) + (bytes([0x80 | n]) if n < 126 else bytes([0xFE]) + n.to_bytes(2, "big")) + b"\0\0\0\0" + b)
    def get(s):
        while True:
            h = s.f.read(2); n = h[1] & 127; n = int.from_bytes(s.f.read(2), "big") if n == 126 else int.from_bytes(s.f.read(8), "big") if n == 127 else n; b = s.f.read(n)
            if h[0] & 15 == 1: return json.loads(b)
    def loop(s):
        try:
            while True:
                m = s.get()
                if m["op"] == 5 and m["d"]["eventType"] == "InputVolumeMeters":
                    for i in m["d"]["eventData"]["inputs"]: s.levels[i["inputName"]] = (time.time(), [round(max(c[k] for c in i["inputLevelsMul"]) / 0.2, 2) for k in (1, 2)] if i["inputLevelsMul"] else [0, 0])
                elif m["op"] == 7: s.q.put(m["d"])
        except Exception as e: print("  · conexión de OBS cerrada", repr(e))
    def ask(s, t, **d):
        s.n += 1; s.put({"op": 6, "d": {"requestType": t, "requestId": str(s.n), "requestData": d}}); 
        try: r = s.q.get(timeout=12)
        except queue.Empty: print("RESUMEN OBS no contesta a", t, d); crash(); sys.stdout.flush(); os._exit(1)
        return r.get("responseData") or {} if r["requestStatus"]["result"] else {"error": r["requestStatus"]}
    def now(s): return {k: v[1] for k, v in s.levels.items() if time.time() - v[0] < 1}
def show(w, what, wait=2.5): time.sleep(wait); print(f"RESUMEN {what}: yo oigo {heard()} · OBS (tras su volumen, antes) {w.now()}", flush=True)

for s in ("kTCCServiceScreenCapture", "kTCCServiceAudioCapture", "kTCCServiceMicrophone"): permit(s, OBS)
permit("kTCCServiceAudioCapture", "org.sdm.escritorio")
c = HOME / "plugin_config/obs-websocket"; c.mkdir(parents=True, exist_ok=True); (c / "config.json").write_text('{"alerts_enabled":false,"auth_required":false,"first_load":false,"server_enabled":true,"server_password":"x","server_port":4455}')
for f in ("global.ini", "user.ini"): (HOME / f).write_text("[General]\nFirstRun=true\nMacOSPermissionsDialogLastShown=9\nEnableAutoUpdates=false\nLastVersion=553648128\n")
sh("sudo", "xattr", "-dr", "com.apple.quarantine", "/Applications/OBS.app")
sh("open", "/Applications/OBS.app", "--args", "--multi", "--disable-shutdown-check", "--disable-updater")
def link():
    try: return Web(1 << 16)
    except OSError: return None
w = until(link, 60); time.sleep(6); photo("obs")
print("versión", {k: v for k, v in w.ask("GetVersion").items() if k in ("obsVersion", "obsWebSocketVersion", "platformDescription")}); print("clases", w.ask("GetInputKindList")); print("tiene", w.ask("GetInputList"), w.ask("GetSpecialInputs"))
scene = w.ask("GetCurrentProgramScene")["currentProgramSceneName"]
def make(name, kind="sck_audio_capture", **st): r = w.ask("CreateInput", sceneName=scene, inputName=name, inputKind=kind, inputSettings=st, sceneItemEnabled=True); print("crea", name, r, flush=True)
make("fuente musica", type=1, application=A); print(w.ask("GetVersion").get("obsVersion")); show(w, "una fuente", 3); make("fuente juego", type=1, application=B)
print("ajustes", w.ask("GetInputSettings", inputName="fuente musica")); show(w, "dos fuentes, nadie bajado", 4)
m = Movil(); until(lambda: A in m.now() and B in m.now())
print(m.volume(A, 0.5)); show(w, "SDM baja la música"); print(m.mute(A)); show(w, "SDM silencia la música"); m.mute(A); w.ask("SetInputVolume", inputName="fuente musica", inputVolumeMul=0.3); show(w, "música bajada en los dos (0.25 y 0.3)")
m.volume(B, 0.5); show(w, "SDM baja también el juego"); m.volume(A, 1); m.volume(B, 1); show(w, "SDM los devuelve")
make("todo el escritorio", type=0); show(w, "con todo el escritorio"); m.volume(A, 0.5); show(w, "con todo el escritorio y la música bajada"); print("quita", w.ask("RemoveInput", inputName="todo el escritorio"))
make("fuente SDM", type=1, application="org.sdm.escritorio"); show(w, "solo SDM"); w.ask("RemoveInput", inputName="fuente SDM"); m.volume(A, 1)
# Cerrar y volver a abrir un programa; y una fuente hecha antes de abrirlo.
sh("pkill", "-f", "tono 440"); time.sleep(3); show(w, "música cerrada"); musica(); show(w, "música abierta otra vez", 6)
sh("pkill", "-f", "tono 1000"); time.sleep(2); w.ask("RemoveInput", inputName="fuente juego"); make("fuente juego 2", type=1, application=B); time.sleep(2); juego(); show(w, "la fuente estaba antes que el juego", 6)
for n in ("fuente musica", "fuente juego 2"):
    print("propiedad", n, w.ask("PressInputPropertiesButton", inputName=n, propertyName="reactivate_capture")); show(w, "tras «Reiniciar captura» en " + n, 3)
    st = w.ask("GetInputSettings", inputName=n).get("inputSettings", {}); w.ask("SetInputSettings", inputName=n, inputSettings={**st, "application": "org.nadie"}, overlay=True); time.sleep(1); print(w.ask("SetInputSettings", inputName=n, inputSettings=st, overlay=True)); show(w, "tras cambiar y devolver los ajustes de " + n, 3)
# Navegadores
sh("pkill", "-f", "tono"); d = tmp / "web"; d.mkdir(); (d / "tono.html").write_text("""<title>tono</title><button onclick="go()">x</button><script>function go(){const c=new AudioContext(),o=c.createOscillator(),g=c.createGain();o.frequency.value=440;g.gain.value=.2;o.connect(g).connect(c.destination);o.start()} if(location.search)go()</script>""")
subprocess.Popen([sys.executable, "-m", "http.server", "4446", "-d", str(d)], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL); sh("sudo", "xattr", "-dr", "com.apple.quarantine", "/Applications/Google Chrome.app")
make("fuente chrome", type=1, application="com.google.Chrome"); make("fuente safari", type=1, application="com.apple.Safari")
sh("open", "-na", "Google Chrome", "--args", f"--user-data-dir={tmp}/chrome", "--no-first-run", "--no-default-browser-check", "--use-mock-keychain", "--autoplay-policy=no-user-gesture-required", "http://127.0.0.1:4446/tono.html?ya")
until(lambda: "com.google.chrome" in m.now(), 25); show(w, "Chrome, fuente hecha antes", 3); make("fuente chrome 2", type=1, application="com.google.Chrome"); show(w, "Chrome, fuente hecha después", 3); print(m.volume("com.google.chrome", 0.5)); show(w, "Chrome bajado"); photo("chrome"); sh("pkill", "-f", "Google Chrome")
sh("sudo", "safaridriver", "--enable"); subprocess.Popen(["safaridriver", "-p", "4447"]); time.sleep(2)
def wd(p, b): return json.loads(urllib.request.urlopen(urllib.request.Request("http://127.0.0.1:4447/session" + p, json.dumps(b).encode(), {"Content-Type": "application/json"}), timeout=60).read())["value"]
try:
    sid = "/" + wd("", {"capabilities": {}})["sessionId"]; wd(sid + "/url", {"url": "http://127.0.0.1:4446/tono.html"}); e = wd(sid + "/element", {"using": "css selector", "value": "button"}); wd(sid + "/element/" + list(e.values())[0] + "/click", {"id": "1"})
    until(lambda: "com.apple.safari" in m.now(), 15); show(w, "Safari, fuente hecha antes", 3); make("fuente safari 2", type=1, application="com.apple.Safari"); show(w, "Safari, fuente hecha después", 3); print(m.volume("com.apple.safari", 0.5)); show(w, "Safari bajado")
except Exception as x: print("Safari", repr(x), getattr(x, "read", bytes)()[:300])
apps = w.ask("GetInputPropertiesListPropertyItems", inputName="fuente musica", propertyName="application"); print("RESUMEN ofrece", [(i["itemName"], i["itemValue"]) for i in apps.get("propertyItems", [])], apps.get("error"))
photo("fin"); logs = sorted((HOME / "logs").glob("*")); print(logs[-1].read_text()[-6000:] if logs else "sin registro"); print("FIN DEL ENSAYO", flush=True); os._exit(0)
