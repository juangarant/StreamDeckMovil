#!/usr/bin/env python3
# Ensayo: OBS de verdad recogiendo el audio de cada programa, con SDM bajándolos.
import sys, re
from pathlib import Path
V = Path("desktop/pruebas/volumen_mac.py").resolve(); __file__ = str(V)
W = V.with_name("sonido_mac.swift"); t = W.read_text(); a = 'case "tono":\n    let app = NSApplication.shared; app.setActivationPolicy(.accessory)\n'; assert a in t
W.write_text(t.replace(a, 'case "tono":\n    let app = NSApplication.shared; app.setActivationPolicy(.regular); let win = NSWindow(contentRect: NSRect(x: 100, y: 100, width: 300, height: 200), styleMask: [.titled], backing: .buffered, defer: false); win.title = "tono"; win.makeKeyAndOrderFront(nil)\n'))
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
def ins(n, st): return w.ask("SetInputSettings", inputName=n, inputSettings=st, overlay=True)
make("M", type=1, application=A); make("J", type=1, application=B); show(w, "dos fuentes", 3)
item = w.ask("GetSceneItemId", sceneName=scene, sourceName="M")["sceneItemId"]
def seen(on): w.ask("SetSceneItemEnabled", sceneName=scene, sceneItemId=item, sceneItemEnabled=on)
def otra(v): ins("M", {"application": "org.nadie"}); time.sleep(v); ins("M", {"application": A})
def tipo(v): ins("M", {"type": 0}); time.sleep(v); ins("M", {"type": 1})
def dos(): ins("M", {"application": "org.nadie"}); time.sleep(0.5); ins("M", {"application": "org.nadie2"}); time.sleep(0.5); ins("M", {"application": A})
def ajena(): ins("M", {"application": B}); time.sleep(0.5); ins("M", {"application": A})
ways = {"nada": lambda: 0, "apagar y encender": lambda: (seen(False), time.sleep(0.5), seen(True)), "otro programa 0": lambda: otra(0), "otro programa 3 s": lambda: otra(3), "dos veces otro": dos, "uno que existe": ajena, "tipo 0": lambda: tipo(0), "tipo 0,5": lambda: tipo(0.5), "marca": lambda: ins("M", {"sdm": 5})}
res = {}
for vuelta in range(3):
    for n, f in ways.items():
        sh("pkill", "-f", "tono 440"); until(lambda: w.now().get("M", [0, 9])[1] < 0.1, 3); time.sleep(0.7); musica(); until(lambda: (heard() or [0])[0] > 0.9, 8); time.sleep(2); a = w.now()["M"][1]; f(); t = time.time(); b = until(lambda: w.now()["M"][1] > 0.9, 4); t = time.time() - t; time.sleep(1)
        res.setdefault(n, []).append(f"{a}→{w.now()['M'][1]} en {t:.1f}" ); print(n, res[n][-1], "J", w.now()["J"], flush=True)
        if w.now()["M"][1] < 0.9: w.ask("RemoveInput", inputName="M"); time.sleep(0.5); make("M", type=1, application=A); time.sleep(1.5); item = w.ask("GetSceneItemId", sceneName=scene, sourceName="M")["sceneItemId"]; print("  rehecha:", w.now()["M"])
for n, l in res.items(): print("RESUMEN", n, l)
print(w.ask("GetInputSettings", inputName="M"))
photo("fin"); logs = sorted((HOME / "logs").glob("*")); print(logs[-1].read_text()[-6000:] if logs else "sin registro"); print("FIN DEL ENSAYO", flush=True); os._exit(0)
