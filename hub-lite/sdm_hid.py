"""Teclado USB (HID): el móvil se presenta al ordenador como teclado + teclas multimedia.

Necesita LineageOS con «Depuración con root». El hub lo activa por adb al conectar el cable; después
cada pulsación sale del móvil como una tecla real, así que funciona igual en Mac, Windows y Linux
(y Ubuntu muestra la barra de volumen, sin avisos de permisos).
"""
import os
import subprocess
import tempfile
import threading
import time

D = "/data/local/tmp/sdm"
SETUP = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "tools", "hid", "hid_setup.sh")

# Teclado estándar: 8 bytes = modificadores, reservado, 6 teclas.
KBD_DESC = bytes.fromhex(
    "05010906a101050719e029e715002501750195088102950175088103"
    "950575010508190129059102950175039103950675081500256505071900296581 00c0".replace(" ", ""))
# Teclas multimedia (Consumer Control): 2 bytes = código de uso.
MEDIA_DESC = bytes.fromhex("050c0901a1011500 26ff031900 2aff0375109501 8100c0".replace(" ", ""))

CTRL, SHIFT, ALT, GUI, ALTGR = 0x01, 0x02, 0x04, 0x08, 0x40
MODS = {"ctrl": CTRL, "shift": SHIFT, "alt": ALT, "cmd": GUI, "altgr": ALTGR}
MEDIA = {"play_pause": 0xCD, "next": 0xB5, "previous": 0xB6,
         "volume_up": 0xE9, "volume_down": 0xEA, "mute": 0xE2}

KEYS = {chr(ord("a") + i): 0x04 + i for i in range(26)}
KEYS.update({str(i): 0x1E + i - 1 for i in range(1, 10)})
KEYS.update({"0": 0x27, "enter": 0x28, "esc": 0x29, "backspace": 0x2A, "tab": 0x2B, "space": 0x2C,
             "capslock": 0x39, "printscreen": 0x46, "print_screen": 0x46, "scrolllock": 0x47,
             "pause": 0x48, "insert": 0x49, "home": 0x4A, "pageup": 0x4B, "page_up": 0x4B,
             "delete": 0x4C, "end": 0x4D, "pagedown": 0x4E, "page_down": 0x4E,
             "right": 0x4F, "left": 0x50, "down": 0x51, "up": 0x52, "menu": 0x65})
KEYS.update({f"f{i}": 0x3A + i - 1 for i in range(1, 13)})
KEYS.update({f"f{i}": 0x68 + i - 13 for i in range(13, 25)})


def spanish_layout(mac):
    """Carácter → lista de pulsaciones (modificadores, tecla) con el teclado en español (España)."""
    ag = ALT if mac else ALTGR  # en Mac los símbolos van con Opción; en Windows/Linux con AltGr
    m = {}
    for c, code in KEYS.items():
        if len(c) == 1:
            m[c] = [(0, code)]
            if c.isalpha():
                m[c.upper()] = [(SHIFT, code)]
    m.update({" ": [(0, 0x2C)], "\n": [(0, 0x28)], "\t": [(0, 0x2B)],
              "ñ": [(0, 0x33)], "Ñ": [(SHIFT, 0x33)], "ç": [(0, 0x31)], "Ç": [(SHIFT, 0x31)]})
    for ch, code in zip('!"·$%&/()=', [0x1E, 0x1F, 0x20, 0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27]):
        m[ch] = [(SHIFT, code)]
    for ch, mod, code in [("'", 0, 0x2D), ("?", SHIFT, 0x2D), ("¡", 0, 0x2E), ("¿", SHIFT, 0x2E),
                          ("+", 0, 0x30), ("*", SHIFT, 0x30), (",", 0, 0x36), (";", SHIFT, 0x36),
                          (".", 0, 0x37), (":", SHIFT, 0x37), ("-", 0, 0x38), ("_", SHIFT, 0x38),
                          ("<", 0, 0x64), (">", SHIFT, 0x64), ("º", 0, 0x35), ("ª", SHIFT, 0x35),
                          ("\\", ag, 0x35), ("|", ag, 0x1E), ("@", ag, 0x1F), ("#", ag, 0x20),
                          ("€", ag, 0x08), ("¬", ag, 0x23), ("[", ag, 0x2F), ("]", ag, 0x30),
                          ("{", ag, 0x34), ("}", ag, 0x31)]:
        m[ch] = [(mod, code)]
    m["~"] = [(ag, 0x33)] if mac else [(ag, 0x21)]
    # Tildes: tecla muerta + vocal.
    for dead, vowels in [((0, 0x34), "áéíóú"), ((0, 0x2F), "àèìòù"), ((SHIFT, 0x34), "äëïöü"),
                         ((SHIFT, 0x2F), "âêîôû")]:
        for v, base in zip(vowels, "aeiou"):
            m[v] = [dead, (0, KEYS[base])]
            m[v.upper()] = [dead, (SHIFT, KEYS[base])]
    m.update({"´": [(0, 0x34), (0, 0x2C)], "`": [(0, 0x2F), (0, 0x2C)],
              "^": [(SHIFT, 0x2F), (0, 0x2C)], "¨": [(SHIFT, 0x34), (0, 0x2C)]})
    return m


class Hid:
    def __init__(self, adb, log, mac=False):
        self.adb = adb  # función: adb(*args, timeout=…) → CompletedProcess
        self.log = log
        self.layout = spanish_layout(mac)
        self.ready = False
        self.disabled = False
        self.proc = None
        self.paths = {}
        self.lock = threading.Lock()
        self.last_setup = 0
        self.warned = set()

    # ---------------------------------------------------------------- activación

    def sh(self, cmd, timeout=15):
        r = self.adb("shell", cmd, timeout=timeout)
        return r.stdout.strip()

    def ensure(self):
        """Se llama al conectar el móvil. Puede reenganchar el USB (el móvil se reconecta solo)."""
        if self.disabled:
            return
        try:
            self._ensure()
        except Exception as e:  # nunca debe tumbar el hub: se sigue con el método antiguo
            self.ready = False
            self.log(f"Teclado USB: {e}")

    def _ensure(self):
        if self.ready and self.proc and self.proc.poll() is None:
            return
        self.ready = False
        if self.sh("id -u") != "0":
            out = self.adb("root", timeout=15)
            text = (out.stdout + out.stderr).lower()
            if "production" in text or "cannot" in text:
                self.disabled = True
                self.log("Teclado USB no disponible: hace falta LineageOS con «Depuración con root».")
            else:
                self.log("Teclado USB: activando root en adb (el móvil se reconecta)…")
            return
        state = self.sh(f'k=$(cat {D}/kbd.path 2>/dev/null); m=$(cat {D}/media.path 2>/dev/null); '
                        f'[ -e /sys/class/hidg/hidg0 ] && [ -c "$k" ] && [ -c "$m" ] && echo "$k $m"')
        if not state:
            if time.time() - self.last_setup < 60:
                log = self.sh(f"cat {D}/hid.log 2>/dev/null")
                self.disabled = True
                self.log("Teclado USB: no se pudo activar. Registro del móvil:\n" + log)
                return
            self.last_setup = time.time()
            self._push()
            self.log("Teclado USB: activándolo (el móvil se reconecta un momento)…")
            self.sh(f"nohup sh {D}/hid_setup.sh > {D}/hid.log 2>&1 &")
            return
        kbd, media = state.split()
        if self.sh("printf '\\101\\000\\026' | od -An -tx1").split() != ["41", "00", "16"]:
            self.disabled = True
            self.log("Teclado USB: el móvil no tiene printf compatible.")
            return
        self.paths = {"kbd": kbd, "media": media}
        self.proc = subprocess.Popen(["adb", "shell", "-T", "sh"], stdin=subprocess.PIPE,
                                     stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        self.ready = True
        self.log("Teclado USB activo ✔ (atajos, texto y multimedia salen por el móvil)")

    def _push(self):
        self.sh(f"mkdir -p {D}")
        with tempfile.TemporaryDirectory() as tmp:
            for name, data in (("kbd.desc", KBD_DESC), ("media.desc", MEDIA_DESC)):
                p = os.path.join(tmp, name)
                with open(p, "wb") as f:
                    f.write(data)
                self.adb("push", p, f"{D}/{name}", timeout=30)
        self.adb("push", SETUP, f"{D}/hid_setup.sh", timeout=30)

    # ---------------------------------------------------------------- envío

    def _write(self, dev, reports):
        lines = "".join("printf '%s' > %s\n" % ("".join("\\%03o" % b for b in r), self.paths[dev])
                        for r in reports)
        with self.lock:
            try:
                self.proc.stdin.write(lines.encode())
                self.proc.stdin.flush()
            except (OSError, AttributeError, ValueError):
                self.ready = False
                raise RuntimeError("se perdió la conexión con el teclado USB")

    @staticmethod
    def _kbd(mods, codes=()):
        codes = list(codes)[:6]
        return bytes([mods, 0] + codes + [0] * (6 - len(codes)))

    def combo(self, combo):
        mods, codes = 0, []
        for part in [p.strip().lower() for p in combo.split("+") if p.strip()]:
            if part in MODS:
                mods |= MODS[part]
            elif part in KEYS:
                codes.append(KEYS[part])
            elif part in self.layout and len(self.layout[part]) == 1:
                m, c = self.layout[part][0]
                mods |= m
                codes.append(c)
            else:
                raise ValueError(f"tecla desconocida: {part}")
        return mods, codes

    def hotkey(self, combo):
        mods, codes = self.combo(combo)
        self._write("kbd", [self._kbd(mods, codes), self._kbd(0)])

    def hold(self, combo, down):
        mods, codes = self.combo(combo)
        self._write("kbd", [self._kbd(mods, codes) if down else self._kbd(0)])

    def media(self, key):
        u = MEDIA[key]
        self._write("media", [bytes([u & 0xFF, u >> 8]), bytes(2)])

    def text(self, text):
        reports = []
        for ch in text:
            seq = self.layout.get(ch)
            if not seq:
                if ch not in self.warned:
                    self.warned.add(ch)
                    self.log(f"Teclado USB: no sé escribir «{ch}», se omite.")
                continue
            for mods, code in seq:
                reports += [self._kbd(mods, [code]), self._kbd(0)]
        self._write("kbd", reports)
