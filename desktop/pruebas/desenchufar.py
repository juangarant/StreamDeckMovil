#!/usr/bin/env python3
"""¿Se entera la app enseguida de que se ha quitado el cable, y vuelve sola al ponerlo?   desenchufar.py <programa>

Al desenchufar el móvil, su tarjeta de red desaparece del ordenador, pero a la conexión no se lo dice nadie. Aquí se hace una
tarjeta como la suya (con su misma dirección física), se conecta la app por ella y se quita de golpe.
"""
import json, os, platform, shutil, socket, subprocess, sys, tempfile, threading, time
from pathlib import Path

SYS = {"Windows": "windows", "Darwin": "mac"}.get(platform.system(), "linux"); APP = str(Path(sys.argv[1]).resolve()); env = dict(os.environ); bad = 0
try: sys.stdout.reconfigure(encoding="utf-8")
except Exception: pass
if SYS == "windows": LOG = Path(os.environ["LOCALAPPDATA"]) / "SDM/sdm.log"
elif SYS == "mac": LOG = Path.home() / "Library/Application Support/SDM/sdm.log"
else: env["HOME"] = tempfile.mkdtemp(); env.pop("XDG_DATA_HOME", None); LOG = Path(env["HOME"]) / ".local/share/sdm/sdm.log"
def check(ok, what, extra=""):
    global bad; bad += not ok; print(("  ✓ " if ok else "  ✗ ") + what + (f"  [{extra}]" if extra != "" else ""), flush=True); return ok
def sh(*a): return subprocess.run((["sudo"] if SYS != "windows" and os.geteuid() else []) + list(a), capture_output=True, text=True, encoding="utf-8", errors="replace")
def ps(t): return subprocess.run(["powershell", "-NoProfile", "-Command", t], capture_output=True, text=True, encoding="utf-8", errors="replace")
def said(what): return LOG.read_text(encoding="utf-8", errors="replace").count(what) if LOG.exists() else 0
def until(f, limit):
    t = time.perf_counter()
    while not f():
        if time.perf_counter() - t > limit: return None
        time.sleep(0.02)
    return round((time.perf_counter() - t) * 1000)

# El móvil simulado y la app están en el mismo ordenador: la dirección del móvil es la de la propia tarjeta. (En Linux, la de
# la prueba anterior puede tardar un instante en irse del todo.)
def plug():
    if SYS == "linux": until(lambda: sh("ip", "link", "add", "sdm0", "address", "02:5d:4d:00:00:02", "type", "veth", "peer", "name", "sdm1").returncode == 0, 10); sh("ip", "addr", "add", "192.168.77.1/24", "dev", "sdm0"); sh("ip", "link", "set", "sdm1", "up"); return sh("ip", "link", "set", "sdm0", "up").stderr
    if SYS == "mac": sh("ifconfig", "feth0", "create"); sh("ifconfig", "feth0", "ether", "02:5d:4d:00:00:02"); return sh("ifconfig", "feth0", "inet", "192.168.77.1/24", "up").stderr
    return ps("$ErrorActionPreference='Stop'; if (-not (Get-VMSwitch -Name sdm -ErrorAction Ignore)) { New-VMSwitch -Name sdm -SwitchType Internal | Out-Null }; Add-VMNetworkAdapter -ManagementOS -SwitchName sdm -Name movil -StaticMacAddress '025D4D000002'; Start-Sleep 2; New-NetIPAddress -InterfaceAlias 'vEthernet (movil)' -IPAddress 192.168.77.1 -PrefixLength 24 | Out-Null").stderr
def unplug():
    if SYS == "linux": sh("ip", "link", "del", "sdm0")
    elif SYS == "mac": sh("ifconfig", "feth0", "destroy")
    else: ps("Remove-VMNetworkAdapter -ManagementOS -Name movil")
def seen(): return "02:5d:4d:00:00:02 192.168.77.1" in subprocess.run([APP, "--red"], capture_output=True, text=True, encoding="utf-8", errors="replace").stdout

err = plug()
if until(seen, 15) is None: print("  · esta máquina no deja hacer una tarjeta de red como la del móvil:", err.strip()[:300]); sys.exit(0 if SYS == "windows" else 1)
hellos, live = [], []
def phone():
    s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    while True:
        try: s.bind(("192.168.77.1", 7881)); break
        except OSError: time.sleep(0.2)
    s.listen(5)
    while True:
        c, _ = s.accept(); live.append(c)
        def talk(c=c):
            try: m = json.loads(c.makefile("rb").readline()); c.sendall(b'{"t":"watch","on":false,"apps":[]}\n'); hellos.append(m)
            except Exception: pass
        threading.Thread(target=talk, daemon=True).start()
threading.Thread(target=phone, daemon=True).start()
LOG.unlink(missing_ok=True); p = subprocess.Popen([APP], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
try:
    if check(until(lambda: said("Conectado con el móvil") == 1, 30) is not None, "conecta por la tarjeta del móvil"):
        time.sleep(3); check(said("Desconectado") == 0, "con el cable puesto, no la suelta")
        t = time.perf_counter(); unplug(); took = round((time.perf_counter() - t) * 1000); ms = until(lambda: said("Desconectado del móvil") == 1, 40)
        check(ms is not None and ms < 2500, "al quitar el cable, se entera enseguida (ms)", f"{ms}, y quitar la tarjeta ha tardado {took}")
        time.sleep(1); print("   ", plug().strip()[:200]); ms = until(lambda: said("Conectado con el móvil") == 2, 40); check(ms is not None and ms < 8000, "y al volver a ponerlo, conecta sola (ms)", ms)
finally:
    print("\n".join("    " + l for l in (LOG.read_text(encoding="utf-8", errors="replace").splitlines()[-8:] if LOG.exists() else ["(sin registro)"])))
    subprocess.run([APP, "--desinstalar", "--silencio"], env=env, timeout=60); time.sleep(3); unplug()
    if SYS == "linux": shutil.rmtree(env["HOME"], ignore_errors=True)
sys.stdout.flush(); os._exit(1 if bad else 0)
