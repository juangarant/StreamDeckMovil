#!/usr/bin/env python3
"""SDM Hub (versión mínima): une el móvil (SDM Panel) con el ordenador por el cable USB.

- Abre el canal por ADB, lanza la app en el móvil y recibe las pulsaciones.
- Ejecuta la acción de cada tecla: OBS, atajos de teclado, multimedia, texto, webs y comandos.
- La configuración vive en un archivo JSON. Si lo editas y guardas, el móvil se actualiza al momento.
- Si este ordenador no tiene configuración, adopta la que lleva guardada el móvil (su "memoria").

Uso:  python3 sdm_hub.py            (Ctrl+C para salir)
Requisitos: adb en el PATH. Opcionales: pip install pynput websocket-client
"""
import argparse
import base64
import hashlib
import json
import os
import platform
import queue
import shutil
import socket
import subprocess
import sys
import threading
import time
import urllib.request
import uuid
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = 7878
EDITOR_PORT = 7879
HERE = os.path.dirname(os.path.abspath(__file__))
STATE = {"connected": False, "build": "", "app_version": 0}
OFFERED = set()  # versiones de la app ya ofrecidas al móvil en esta ejecución
CHECK_EVERY = 300  # segundos entre comprobaciones de actualizaciones
RELEASE = "https://github.com/juangarant/StreamDeckMovil/releases/download/panel-dev/"
APP = "org.sdm.panel/.MainActivity"
SYSTEM = platform.system()  # "Linux", "Darwin" (Mac) o "Windows"


def config_path():
    if SYSTEM == "Windows":
        base = os.environ.get("APPDATA", os.path.expanduser("~"))
        return os.path.join(base, "SDM", "layout.json")
    if SYSTEM == "Darwin":
        return os.path.expanduser("~/Library/Application Support/SDM/layout.json")
    return os.path.join(os.environ.get("XDG_CONFIG_HOME", os.path.expanduser("~/.config")), "sdm", "layout.json")


DEBUG = False


def log(msg):
    print(time.strftime("%H:%M:%S"), msg, flush=True)


# ---------------------------------------------------------------- OBS (obs-websocket v5)

def obs_password_from_obs():
    """Lee la contraseña del servidor WebSocket de OBS para no tener que copiarla a mano."""
    if SYSTEM == "Windows":
        base = os.path.join(os.environ.get("APPDATA", ""), "obs-studio")
    elif SYSTEM == "Darwin":
        base = os.path.expanduser("~/Library/Application Support/obs-studio")
    else:
        base = os.path.expanduser("~/.config/obs-studio")
    for p in (os.path.join(base, "plugin_config", "obs-websocket", "config.json"),
              os.path.expanduser("~/.var/app/com.obsproject.Studio/config/obs-studio/plugin_config/obs-websocket/config.json")):
        try:
            with open(p, encoding="utf-8") as f:
                c = json.load(f)
            if c.get("auth_required", True):
                return c.get("server_password", "")
            return ""
        except (OSError, ValueError):
            continue
    return ""


class OBS:
    def __init__(self, quiet=False):
        self.ws = None
        self.lock = threading.Lock()
        self.quiet = quiet        # el sondeo de estados no llena la terminal de avisos
        self.down_until = 0       # tras un fallo, no reintenta en unos segundos

    def _connect(self, cfg):
        try:
            import websocket  # pip install websocket-client
        except ImportError:
            raise RuntimeError("falta el paquete websocket-client (pip install websocket-client)")
        url = f"ws://{cfg.get('host', 'localhost')}:{cfg.get('port', 4455)}"
        ws = websocket.create_connection(url, timeout=3)
        hello = json.loads(ws.recv())["d"]
        ident = {"rpcVersion": 1, "eventSubscriptions": 0}
        if "authentication" in hello:
            pw = cfg.get("password") or obs_password_from_obs()
            a = hello["authentication"]
            secret = base64.b64encode(hashlib.sha256((pw + a["salt"]).encode()).digest()).decode()
            ident["authentication"] = base64.b64encode(
                hashlib.sha256((secret + a["challenge"]).encode()).digest()).decode()
        ws.send(json.dumps({"op": 1, "d": ident}))
        if json.loads(ws.recv()).get("op") != 2:
            raise RuntimeError("OBS rechazó la conexión (¿contraseña?)")
        self.ws = ws
        log(f"OBS conectado en {url}")

    def request(self, cfg, rtype, data=None):
        if rtype == "ToggleSourceVisibility":
            return self.toggle_source(cfg, (data or {}).get("sourceName", ""))
        if self.quiet and time.time() < self.down_until:
            return None
        with self.lock:
            for attempt in (1, 2):
                try:
                    if self.ws is None:
                        self._connect(cfg)
                    rid = uuid.uuid4().hex
                    self.ws.send(json.dumps({"op": 6, "d": {"requestType": rtype, "requestId": rid,
                                                            "requestData": data or {}}}))
                    while True:
                        m = json.loads(self.ws.recv())
                        if m.get("op") == 7 and m["d"].get("requestId") == rid:
                            st = m["d"]["requestStatus"]
                            if not st.get("result") and not self.quiet:
                                log(f"OBS: {rtype} falló: {st.get('comment', st.get('code'))}")
                            return m["d"].get("responseData")
                except Exception as e:  # conexión caída u OBS cerrado: reintenta una vez
                    self.ws = None
                    if attempt == 2:
                        self.down_until = time.time() + 5
                        if not self.quiet:
                            log(f"OBS no disponible: {e}")

    def scene_item(self, cfg, source):
        scene = (self.request(cfg, "GetCurrentProgramScene") or {}).get("currentProgramSceneName")
        if not scene:
            return None, None
        r = self.request(cfg, "GetSceneItemId", {"sceneName": scene, "sourceName": source})
        return scene, (r or {}).get("sceneItemId")

    def toggle_source(self, cfg, source):
        scene, item = self.scene_item(cfg, source)
        if item is None:
            log(f"OBS: la escena actual no tiene la fuente «{source}»")
            return None
        st = self.request(cfg, "GetSceneItemEnabled", {"sceneName": scene, "sceneItemId": item}) or {}
        return self.request(cfg, "SetSceneItemEnabled", {"sceneName": scene, "sceneItemId": item,
                                                         "sceneItemEnabled": not st.get("sceneItemEnabled", True)})


# ---------------------------------------------------------------- Contadores (se guardan entre reinicios)

class Counters:
    def __init__(self):
        self.path = os.path.join(os.path.dirname(config_path()), "contadores.json")
        self.lock = threading.Lock()
        try:
            with open(self.path, encoding="utf-8") as f:
                self.values = json.load(f)
        except (OSError, ValueError):
            self.values = {}

    def get(self, key_id):
        return self.values.get(key_id, 0)

    def bump(self, key_id, step=1, value=None):
        with self.lock:
            self.values[key_id] = value if value is not None else self.values.get(key_id, 0) + step
            os.makedirs(os.path.dirname(self.path), exist_ok=True)
            with open(self.path, "w", encoding="utf-8") as f:
                json.dump(self.values, f)


COUNTERS = Counters()


# ---------------------------------------------------------------- Acciones

class Actions:
    MEDIA = {"play_pause": "media_play_pause", "next": "media_next", "previous": "media_previous",
             "volume_up": "media_volume_up", "volume_down": "media_volume_down", "mute": "media_volume_mute"}
    ALIASES = {"control": "ctrl", "win": "cmd", "super": "cmd", "meta": "cmd", "command": "cmd",
               "option": "alt", "return": "enter", "escape": "esc", "del": "delete"}

    def __init__(self):
        self.obs = OBS()
        self._kb = None
        self.hid = None  # teclado USB del móvil (sdm_hid.Hid), si está disponible

    def via_hid(self, fn, *args):
        """Intenta hacerlo con el teclado USB del móvil; si no está, devuelve False y se usa el método antiguo."""
        if self.hid and self.hid.ready:
            try:
                fn(*args)
                return True
            except RuntimeError as e:
                log(f"Teclado USB: {e}. Uso el método antiguo.")
        return False

    def kb(self):
        if self._kb is None:
            try:
                from pynput.keyboard import Controller
            except ImportError:
                raise RuntimeError("falta el paquete pynput (pip install pynput)")
            self._kb = Controller()
        return self._kb

    def _key(self, name):
        from pynput.keyboard import Key
        n = self.ALIASES.get(name.lower(), name.lower())
        if len(n) == 1:
            return n
        k = getattr(Key, n, None)
        if k is None:
            raise ValueError(f"tecla desconocida: {name}")
        return k

    def hold_keys(self, combo, down):
        if self.via_hid(self.hid and self.hid.hold, combo, down):
            return
        kb = self.kb()
        keys = [self._key(p.strip()) for p in combo.split("+") if p.strip()]
        for k in (keys if down else reversed(keys)):
            (kb.press if down else kb.release)(k)

    def hotkey(self, combo):
        if self.via_hid(self.hid and self.hid.hotkey, combo):
            return
        kb = self.kb()
        keys = [self._key(p.strip()) for p in combo.split("+") if p.strip()]
        for k in keys:
            kb.press(k)
        for k in reversed(keys):
            kb.release(k)

    # En Linux, música y volumen van por el sistema de audio: sin simular teclas, Ubuntu no pide permiso.
    LINUX_MEDIA = {
        "play_pause": [["playerctl", "play-pause"]], "next": [["playerctl", "next"]], "previous": [["playerctl", "previous"]],
        "volume_up": [["wpctl", "set-volume", "-l", "1.0", "@DEFAULT_AUDIO_SINK@", "5%+"], ["pactl", "set-sink-volume", "@DEFAULT_SINK@", "+5%"]],
        "volume_down": [["wpctl", "set-volume", "@DEFAULT_AUDIO_SINK@", "5%-"], ["pactl", "set-sink-volume", "@DEFAULT_SINK@", "-5%"]],
        "mute": [["wpctl", "set-mute", "@DEFAULT_AUDIO_SINK@", "toggle"], ["pactl", "set-sink-mute", "@DEFAULT_SINK@", "toggle"]],
    }

    def media(self, key):
        if self.via_hid(self.hid and self.hid.media, key):
            return
        if SYSTEM == "Linux":
            for cmd in self.LINUX_MEDIA[key]:
                if shutil.which(cmd[0]):
                    r = subprocess.run(cmd, capture_output=True, text=True, timeout=5)
                    if r.returncode == 0:
                        return
                    log(f"«{' '.join(cmd)}» falló: {(r.stderr or r.stdout).strip() or r.returncode}")
            if key in ("play_pause", "next", "previous"):
                log("Para controlar la música sin permisos instala playerctl: sudo apt install playerctl")
        from pynput.keyboard import Key
        k = getattr(Key, self.MEDIA[key])
        self.kb().press(k)
        self.kb().release(k)

    def sound(self, path):
        if not os.path.isfile(path):
            raise ValueError(f"no encuentro el sonido {path}")
        if SYSTEM == "Darwin":
            subprocess.Popen(["afplay", path])
        elif SYSTEM == "Windows":
            ps = ("Add-Type -AssemblyName presentationCore; $p = New-Object System.Windows.Media.MediaPlayer; "
                  f"$p.Open([uri]'{path}'); $p.Play(); Start-Sleep -Milliseconds 300; "
                  "while (-not $p.NaturalDuration.HasTimeSpan) { Start-Sleep -Milliseconds 50 }; "
                  "Start-Sleep -Milliseconds ($p.NaturalDuration.TimeSpan.TotalMilliseconds)")
            subprocess.Popen(["powershell", "-NoProfile", "-WindowStyle", "Hidden", "-Command", ps])
        else:
            for player in (["pw-play"], ["paplay"], ["ffplay", "-nodisp", "-autoexit", "-loglevel", "quiet"], ["aplay", "-q"]):
                if shutil.which(player[0]):
                    subprocess.Popen(player + [path])
                    return
            raise RuntimeError("no hay reproductor de audio (instala pipewire-bin o ffmpeg)")

    def run(self, action, cfg, phase="down", key_id=""):
        """phase: "down" al tocar, "up" al soltar (para las teclas de «mantener pulsado»)."""
        t = action.get("type")
        hold = action.get("hold") or action.get("ptt")
        if phase == "up" and not hold:
            return
        if t == "obs":
            if action.get("ptt") and action.get("request") == "ToggleInputMute":
                # Pulsar para hablar: el micro se abre mientras mantienes la tecla.
                name = (action.get("data") or {}).get("inputName", "")
                self.obs.request(cfg.get("obs", {}), "SetInputMute", {"inputName": name, "inputMuted": phase == "up"})
            else:
                self.obs.request(cfg.get("obs", {}), action["request"], action.get("data"))
        elif t == "hotkey":
            combo = action.get("mac") if SYSTEM == "Darwin" and action.get("mac") else action["keys"]
            if action.get("hold"):
                self.hold_keys(combo, phase == "down")
            else:
                self.hotkey(combo)
        elif t == "media":
            self.media(action["key"])
        elif t == "sound":
            self.sound(action.get("file", ""))
        elif t == "counter":
            COUNTERS.bump(key_id, int(action.get("step", 1)))
        elif t in ("clock", "folder"):
            pass  # el reloj lo pinta el estado; la carpeta la abre el móvil
        elif t == "text":
            if not self.via_hid(self.hid and self.hid.text, action["text"]):
                self.kb().type(action["text"])
        elif t == "url":
            webbrowser.open(action["url"])
        elif t == "command":
            subprocess.Popen(action["command"], shell=True)
        elif t == "multi":
            for a in action.get("actions", []):
                if a.get("type") == "wait":
                    time.sleep(a.get("ms", 500) / 1000)
                    continue
                self.run(a, cfg, "down", key_id)
                time.sleep(action.get("delay_ms", 50) / 1000)
        elif t == "page":
            pass  # lo resuelve el móvil
        else:
            raise ValueError(f"tipo de acción desconocido: {t}")


# ---------------------------------------------------------------- Sesión con el móvil

class Session:
    def __init__(self, sock, path, actions, autoupdate=True):
        self.autoupdate = autoupdate
        self.sock = sock
        self.path = path
        self.actions = actions
        self.cfg = {}
        self.send_lock = threading.Lock()
        self.jobs = queue.Queue()
        self.poke = threading.Event()
        self.state_obs = OBS(quiet=True)
        self.alive = True

    def send(self, obj):
        data = (json.dumps(obj, ensure_ascii=False) + "\n").encode("utf-8")
        with self.send_lock:
            self.sock.sendall(data)

    def load_file(self):
        with open(self.path, encoding="utf-8") as f:
            return json.load(f)

    def sync(self, hello):
        phone = hello.get("layout") or {}
        if os.path.exists(self.path):
            try:
                self.cfg = self.load_file()
            except ValueError as e:
                log(f"Tu configuración tiene un error y no se ha cargado: {e}")
                self.cfg = phone
                return
            if self.cfg == phone:
                log("El móvil ya tiene la misma configuración.")
            elif phone.get("pages") and phone.get("saved", 0) >= self.cfg.get("saved", 0):
                # El móvil manda: se puede editar en él sin ordenador; aquí se guarda una copia.
                write_atomic(self.path, phone)
                self.cfg = phone
                log("Configuración del móvil copiada a este ordenador.")
            else:
                self.send({"t": "layout", "layout": self.cfg})
                log("Configuración de este ordenador enviada al móvil.")
        else:
            os.makedirs(os.path.dirname(self.path), exist_ok=True)
            with open(self.path, "w", encoding="utf-8") as f:
                json.dump(phone, f, ensure_ascii=False, indent=2)
            self.cfg = phone
            log(f"Configuración copiada desde el móvil a {self.path}")

    def compute_states(self):
        """Qué teclas están «activas» ahora (grabando, en directo, silenciado…) y qué texto muestran."""
        cfg = self.cfg
        obs_cfg = cfg.get("obs", {})
        keys = [(pi, k) for pi, p in enumerate(cfg.get("pages", [])) for k in p.get("keys", []) if k.get("action")]
        need = {k["action"].get("request") for _, k in keys if k["action"].get("type") == "obs"}
        cache = {}

        def q(rtype, data=None):
            ck = rtype + json.dumps(data or {}, sort_keys=True)
            if ck not in cache:
                cache[ck] = self.state_obs.request(obs_cfg, rtype, data)
            return cache[ck]

        out = {}
        if need:
            q("GetVersion")  # ¿OBS abierto? Si no, el resto se salta solo durante unos segundos.
        for pi, k in keys:
            a, kid = k["action"], f"{pi}:{k.get('pos')}"
            t = a.get("type")
            if t == "counter":
                out[kid] = {"on": False, "icon": str(COUNTERS.get(kid))}
            elif t == "clock":
                out[kid] = {"on": False, "icon": time.strftime("%H:%M")}
            elif t == "obs":
                r, d = a.get("request"), a.get("data") or {}
                if r == "ToggleStream":
                    st = q("GetStreamStatus") or {}
                    if st.get("outputActive"):
                        out[kid] = {"on": True, "label": "EN DIRECTO\n" + st.get("outputTimecode", "")[:8]}
                elif r in ("ToggleRecord", "ToggleRecordPause"):
                    st = q("GetRecordStatus") or {}
                    if r == "ToggleRecord" and st.get("outputActive"):
                        out[kid] = {"on": True, "label": ("⏸ " if st.get("outputPaused") else "● ") + st.get("outputTimecode", "")[:8]}
                    elif r == "ToggleRecordPause" and st.get("outputPaused"):
                        out[kid] = {"on": True, "label": "En pausa"}
                elif r == "SaveReplayBuffer":
                    if (q("GetReplayBufferStatus") or {}).get("outputActive"):
                        out[kid] = {"on": True}
                elif r == "ToggleVirtualCam":
                    if (q("GetVirtualCamStatus") or {}).get("outputActive"):
                        out[kid] = {"on": True}
                elif r == "SetCurrentProgramScene":
                    if (q("GetCurrentProgramScene") or {}).get("currentProgramSceneName") == d.get("sceneName"):
                        out[kid] = {"on": True}
                elif r == "ToggleInputMute":
                    if (q("GetInputMute", {"inputName": d.get("inputName", "")}) or {}).get("inputMuted"):
                        out[kid] = {"on": True, "icon": "🔇", "label": "Silenciado"}
                elif r == "ToggleSourceVisibility":
                    scene = (q("GetCurrentProgramScene") or {}).get("currentProgramSceneName")
                    if scene:
                        item = (q("GetSceneItemId", {"sceneName": scene, "sourceName": d.get("sourceName", "")}) or {}).get("sceneItemId")
                        if item is not None and (q("GetSceneItemEnabled", {"sceneName": scene, "sceneItemId": item}) or {}).get("sceneItemEnabled"):
                            out[kid] = {"on": True}
        return out

    def states_loop(self):
        last = None
        while self.alive:
            try:
                st = self.compute_states()
                if st != last:
                    self.send({"t": "state", "keys": st})
                    last = st
            except OSError:
                return
            except Exception as e:
                log(f"Estados: {e}")
            self.poke.wait(0.5)
            self.poke.clear()

    def update_loop(self):
        while self.alive:
            self.update_app(STATE["app_version"])
            for _ in range(CHECK_EVERY):
                if not self.alive:
                    return
                time.sleep(1)

    def update_app(self, current):
        """Si hay una versión nueva de la app en GitHub, se la pasa al móvil por el cable."""
        try:
            with urllib.request.urlopen(RELEASE + "version.txt", timeout=8) as r:
                latest = int(r.read().decode().strip())
            if latest <= current or latest in OFFERED:
                return
            OFFERED.add(latest)
            log(f"Hay una versión nueva de la app del móvil ({current} → {latest}). Descargando…")
            with urllib.request.urlopen(RELEASE + "sdm-panel.apk", timeout=60) as r:
                apk = r.read()
            try:  # LineageOS: permite a SDM instalar sus propias actualizaciones (sin ir a Ajustes)
                adb("shell", "appops", "set", "org.sdm.panel", "REQUEST_INSTALL_PACKAGES", "allow")
            except Exception:
                pass
            self.send({"t": "update", "version": latest, "apk": base64.b64encode(apk).decode()})
            log("Enviada al móvil: toca «Actualizar» en la pantalla del móvil.")
        except Exception as e:
            log(f"No se pudo comprobar si hay actualización de la app ({e}).")

    def watch(self):
        last = os.stat(self.path).st_mtime_ns if os.path.exists(self.path) else 0
        while self.alive:
            time.sleep(0.5)
            try:
                m = os.stat(self.path).st_mtime_ns
            except OSError:
                continue
            if m == last:
                continue
            last = m
            try:
                new = self.load_file()
            except ValueError as e:
                log(f"No se aplica el cambio: el archivo tiene un error ({e})")
                continue
            self.cfg = new
            try:
                self.send({"t": "layout", "layout": new})
                log("Cambio guardado → móvil actualizado.")
            except OSError:
                return

    def worker(self):
        while self.alive:
            try:
                page, pos, phase = self.jobs.get(timeout=0.5)
            except queue.Empty:
                continue
            try:
                keys = self.cfg.get("pages", [])[page].get("keys", [])
                key = next((k for k in keys if k.get("pos") == pos), None)
                if DEBUG:
                    log(f"Tecla {phase}: página {page + 1}, posición {pos} → {key.get('action') if key else 'sin tecla'}")
                if key and key.get("action"):
                    self.actions.run(key["action"], self.cfg, phase, f"{page}:{pos}")
                    self.poke.set()  # actualiza enseguida el estado de las teclas
            except Exception as e:
                log(f"Error en la tecla (página {page + 1}, posición {pos}): {e}")

    def answer(self, m):
        """Peticiones del editor del móvil: probar una tecla o leer las escenas de OBS."""
        try:
            if m["t"] == "test":
                a = m.get("action") or {}
                self.actions.run(a, self.cfg)
                if a.get("hold") or a.get("ptt"):
                    time.sleep(0.4)
                    self.actions.run(a, self.cfg, "up")
                self.send({"t": "test_result", "id": m.get("id")})
            else:
                obs_cfg = self.cfg.get("obs", {})
                scenes = self.actions.obs.request(obs_cfg, "GetSceneList")
                inputs = self.actions.obs.request(obs_cfg, "GetInputList")
                if scenes is None:
                    self.send({"t": "obs_list", "id": m.get("id"),
                               "error": "OBS no está abierto o no tiene activado el servidor WebSocket"})
                else:
                    self.send({"t": "obs_list", "id": m.get("id"),
                               "scenes": [x["sceneName"] for x in reversed(scenes.get("scenes", []))],
                               "inputs": [x["inputName"] for x in (inputs or {}).get("inputs", [])]})
        except Exception as e:
            try:
                self.send({"t": "test_result" if m["t"] == "test" else "obs_list", "id": m.get("id"), "error": str(e)})
            except OSError:
                pass

    def run(self):
        f = self.sock.makefile("r", encoding="utf-8")
        self.sock.settimeout(5)
        line = f.readline()
        if not line:
            raise ConnectionError("el móvil no respondió")
        hello = json.loads(line)
        self.sock.settimeout(None)
        log("Móvil conectado ✔")
        STATE["connected"] = True
        self.sync(hello)
        if self.autoupdate:
            STATE["app_version"] = int(hello.get("version", 0))
            threading.Thread(target=self.update_loop, daemon=True).start()
        threading.Thread(target=self.watch, daemon=True).start()
        threading.Thread(target=self.worker, daemon=True).start()
        threading.Thread(target=self.states_loop, daemon=True).start()
        if self.actions.hid:
            threading.Thread(target=self.actions.hid.ensure, daemon=True).start()
        try:
            for line in f:
                m = json.loads(line)
                t = m.get("t")
                if t in ("down", "up"):
                    self.jobs.put((m["page"], m["pos"], t))
                elif t == "error":
                    log(f"El móvil informa de un error: {m.get('msg')}")
                elif t == "layout_changed" and isinstance(m.get("layout"), dict):
                    # Editado en el móvil: se guarda la copia del ordenador.
                    self.cfg = m["layout"]
                    write_atomic(self.path, self.cfg)
                    log("Cambio hecho en el móvil → guardado en este ordenador.")
                elif t in ("test", "obs_list"):
                    threading.Thread(target=self.answer, args=(m,), daemon=True).start()
        finally:
            self.alive = False
            STATE["connected"] = False


# ---------------------------------------------------------------- Editor visual (http://127.0.0.1:7879)

def write_atomic(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, indent=2)
        f.flush()
        os.fsync(f.fileno())
    os.replace(tmp, path)


def make_editor(path, actions):
    allowed_hosts = {f"127.0.0.1:{EDITOR_PORT}", f"localhost:{EDITOR_PORT}"}

    class H(BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def reply(self, code, body, ctype="application/json; charset=utf-8"):
            if not isinstance(body, bytes):
                body = json.dumps(body, ensure_ascii=False).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", ctype)
            self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def safe(self):
            # Solo este equipo y solo la propia página (protege de webs que intenten cambiar tus teclas).
            if self.headers.get("Host") not in allowed_hosts:
                self.reply(403, {"error": "host"})
                return False
            if self.command != "GET" and self.headers.get("X-SDM") != "1":
                self.reply(403, {"error": "origen"})
                return False
            return True

        def body(self):
            n = int(self.headers.get("Content-Length", 0))
            return json.loads(self.rfile.read(n).decode("utf-8"))

        def load(self):
            try:
                with open(path, encoding="utf-8") as f:
                    return json.load(f)
            except (OSError, ValueError):
                return {}

        def do_GET(self):
            if not self.safe():
                return
            if self.path.split("?")[0] in ("/", "/index.html"):
                with open(os.path.join(HERE, "..", "shared", "editor.html"), "rb") as f:
                    self.reply(200, f.read(), "text/html; charset=utf-8")
            elif self.path == "/api/config":
                self.reply(200, self.load())
            elif self.path == "/api/status":
                self.reply(200, {"connected": STATE["connected"], "system": SYSTEM, "build": STATE["build"], "app_version": STATE["app_version"]})
            elif self.path == "/api/obs":
                cfg = self.load().get("obs", {})
                scenes = actions.obs.request(cfg, "GetSceneList")
                inputs = actions.obs.request(cfg, "GetInputList")
                if scenes is None:
                    self.reply(200, {"error": "OBS no está abierto o no tiene activado el servidor WebSocket"})
                else:
                    self.reply(200, {"scenes": [x["sceneName"] for x in reversed(scenes.get("scenes", []))],
                                     "inputs": [x["inputName"] for x in (inputs or {}).get("inputs", [])]})
            else:
                self.reply(404, {"error": "no existe"})

        def do_PUT(self):
            if not self.safe():
                return
            if self.path != "/api/config":
                return self.reply(404, {"error": "no existe"})
            try:
                cfg = self.body()
                if not isinstance(cfg, dict) or not isinstance(cfg.get("pages"), list):
                    raise ValueError("formato")
                write_atomic(path, cfg)
                self.reply(200, {"ok": True})
            except (ValueError, OSError) as e:
                self.reply(400, {"error": str(e)})

        def do_POST(self):
            if not self.safe():
                return
            if self.path.startswith("/api/upload"):
                # Guarda un sonido junto a la configuración y devuelve su ruta.
                from urllib.parse import parse_qs, urlparse
                name = os.path.basename(parse_qs(urlparse(self.path).query).get("name", ["sonido"])[0]) or "sonido"
                folder = os.path.join(os.path.dirname(path), "sonidos")
                os.makedirs(folder, exist_ok=True)
                dest = os.path.join(folder, name)
                n = int(self.headers.get("Content-Length", 0))
                with open(dest, "wb") as f:
                    f.write(self.rfile.read(n))
                return self.reply(200, {"ok": True, "file": dest})
            if self.path == "/api/counter":
                b = self.body()
                COUNTERS.bump(b["id"], value=int(b.get("value", 0)))
                return self.reply(200, {"ok": True})
            if self.path != "/api/test":
                return self.reply(404, {"error": "no existe"})
            try:
                a = self.body()
                actions.run(a, self.load())
                if a.get("hold") or a.get("ptt"):
                    time.sleep(0.4)
                    actions.run(a, self.load(), "up")
                self.reply(200, {"ok": True})
            except Exception as e:
                self.reply(200, {"error": str(e)})

    return ThreadingHTTPServer(("127.0.0.1", EDITOR_PORT), H)


def git(repo, *args, timeout=20):
    return subprocess.run(["git", "-C", repo, *args], capture_output=True, text=True, timeout=timeout)


def self_update():
    """Si SDM Hub está en una copia del repositorio (git clone), se pone al día y se reinicia solo."""
    repo = os.path.dirname(HERE)
    if not os.path.isdir(os.path.join(repo, ".git")) or not shutil.which("git"):
        return
    try:
        before = git(repo, "rev-parse", "HEAD").stdout.strip()
        STATE["build"] = before
        git(repo, "fetch", "-q")
        if git(repo, "rev-parse", "@{u}").stdout.strip() in ("", before):
            return
        git(repo, "pull", "--ff-only", "-q")
        if git(repo, "rev-parse", "HEAD").stdout.strip() != before:
            log("Actualización de SDM Hub instalada. Reiniciando (el móvil se reconecta solo)…")
            os.execv(sys.executable, [sys.executable] + sys.argv)
    except Exception as e:
        log(f"No se pudo buscar actualizaciones de SDM Hub ({e}).")


def self_update_loop():
    while True:
        time.sleep(CHECK_EVERY)
        self_update()


def adb(*args, timeout=10):
    return subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)


def main():
    ap = argparse.ArgumentParser(description="SDM Hub mínimo")
    ap.add_argument("--config", default=config_path(), help="archivo de configuración")
    ap.add_argument("--sin-adb", action="store_true", help="conectar directamente a localhost (pruebas)")
    ap.add_argument("--sin-navegador", action="store_true", help="no abrir el editor al arrancar")
    ap.add_argument("--sin-actualizar", action="store_true", help="no buscar actualizaciones")
    ap.add_argument("--sin-teclado-usb", action="store_true", help="no usar el móvil como teclado USB")
    ap.add_argument("--depurar", action="store_true", help="muestra cada pulsación en la terminal")
    args = ap.parse_args()
    global DEBUG
    DEBUG = args.depurar

    if not args.sin_adb and not shutil.which("adb"):
        sys.exit("No encuentro adb. Instálalo (Ubuntu: sudo apt install adb · Mac: brew install android-platform-tools).")
    if not args.sin_actualizar:
        self_update()
        threading.Thread(target=self_update_loop, daemon=True).start()
    log(f"Configuración: {args.config}")
    actions = Actions()
    if not args.sin_adb and not args.sin_teclado_usb:
        from sdm_hid import Hid
        actions.hid = Hid(adb, log, mac=SYSTEM == "Darwin")
    try:
        server = make_editor(args.config, actions)
        threading.Thread(target=server.serve_forever, daemon=True).start()
        url = f"http://127.0.0.1:{EDITOR_PORT}"
        log(f"Editor visual: {url}")
        if not args.sin_navegador:
            webbrowser.open(url)
    except OSError as e:
        try:
            with urllib.request.urlopen(f"http://127.0.0.1:{EDITOR_PORT}/api/status", timeout=2):
                pass
            sys.exit("Ya hay un SDM Hub en marcha (en otra terminal). Usa ese o ciérralo antes con Ctrl+C.")
        except OSError:
            log(f"No se pudo abrir el editor visual ({e}).")
    waiting = False
    while True:
        try:
            if not args.sin_adb:
                if adb("get-state").stdout.strip() != "device":
                    if not waiting:
                        log("Esperando al móvil… (conéctalo por cable)")
                        waiting = True
                    time.sleep(1)
                    continue
                waiting = False
                adb("forward", f"tcp:{PORT}", f"tcp:{PORT}")
                adb("reverse", f"tcp:{EDITOR_PORT}", f"tcp:{EDITOR_PORT}")  # editor dentro del móvil
                adb("shell", "am", "start", "-n", APP)
            for _ in range(20):  # la app puede tardar un poco en abrir el puerto
                try:
                    sock = socket.create_connection(("127.0.0.1", PORT), timeout=2)
                    sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                    Session(sock, args.config, actions, not args.sin_actualizar).run()
                    break
                except (OSError, ConnectionError, ValueError):
                    time.sleep(0.5)
            log("Móvil desconectado.")
            time.sleep(1)
        except KeyboardInterrupt:
            log("Hasta luego.")
            return
        except subprocess.TimeoutExpired:
            time.sleep(1)


if __name__ == "__main__":
    main()
