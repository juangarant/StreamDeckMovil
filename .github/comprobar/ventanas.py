# Temporal: lo que abre SDM en Windows, ¿sale delante o detrás de donde se está escribiendo? Con cada manera de pedirlo.
import ctypes, ctypes.wintypes as w, os, subprocess, sys, tempfile, time
AQUI = os.path.dirname(os.path.abspath(__file__)); P = os.path.join(AQUI, "..", "..", "desktop", "pruebas", "prueba.py"); TRUCO = os.path.join(tempfile.gettempdir(), "truco.txt")
open(TRUCO, "w").write("0")
src = open(P, encoding="utf-8").read().split('print("— Rapidez")')[0]; exec(compile(src, P, "exec"))
u, k = ctypes.windll.user32, ctypes.windll.kernel32
k.OpenProcess.restype = w.HANDLE; k.OpenProcess.argtypes = [w.DWORD, w.BOOL, w.DWORD]; k.CloseHandle.argtypes = [w.HANDLE]; k.QueryFullProcessImageNameW.argtypes = [w.HANDLE, w.DWORD, w.LPWSTR, ctypes.POINTER(w.DWORD)]; u.GetForegroundWindow.restype = w.HWND
u.GetWindowThreadProcessId.argtypes = [w.HWND, ctypes.POINTER(w.DWORD)]; ENUM = ctypes.WINFUNCTYPE(w.BOOL, w.HWND, w.LPARAM); u.EnumWindows.argtypes = [ENUM, w.LPARAM]; u.GetWindowTextW.argtypes = u.GetClassNameW.argtypes = [w.HWND, w.LPWSTR, ctypes.c_int]; u.PostMessageW.argtypes = [w.HWND, w.UINT, w.WPARAM, w.LPARAM]; u.IsWindowVisible.argtypes = [w.HWND]
def exe(h):
    if not h: return "NADA"
    p = w.DWORD(); u.GetWindowThreadProcessId(h, ctypes.byref(p)); h2 = k.OpenProcess(0x1000, False, p.value); b = ctypes.create_unicode_buffer(1024); n = w.DWORD(1024)
    if not h2: return "?"
    k.QueryFullProcessImageNameW(h2, 0, b, ctypes.byref(n)); k.CloseHandle(h2); return os.path.splitext(os.path.basename(b.value))[0].lower()
def txt(f, h): t = ctypes.create_unicode_buffer(300); f(h, t, 300); return t.value
front = lambda: exe(u.GetForegroundWindow())
def ventanas():
    out = []
    def each(h, _):
        if u.IsWindowVisible(h) and txt(u.GetWindowTextW, h): out.append((h, exe(h), txt(u.GetClassNameW, h), txt(u.GetWindowTextW, h)))
        return True
    u.EnumWindows(ENUM(each), 0); return out
PERSONA = r'''
import ctypes, sys, ctypes.wintypes as w
class MI(ctypes.Structure): _fields_ = [("dx", w.LONG), ("dy", w.LONG), ("d", w.DWORD), ("f", w.DWORD), ("t", w.DWORD), ("e", ctypes.c_size_t)]
class INPUT(ctypes.Structure): _fields_ = [("type", w.DWORD), ("mi", MI)]
u = ctypes.windll.user32; u.SetForegroundWindow.argtypes = [w.HWND]
for l in sys.stdin:
    if l.startswith("teclea"): u.keybd_event(0x58, 0, 0, 0); u.keybd_event(0x58, 0, 2, 0); r = 1
    else: i = INPUT(); u.SendInput(1, ctypes.byref(i), ctypes.sizeof(i)); r = u.SetForegroundWindow(int(l))
    print(r, flush=True)
'''
persona = subprocess.Popen([sys.executable, "-c", PERSONA], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, creationflags=0x08000000)
def pide(x): persona.stdin.write(f"{x}\n"); persona.stdin.flush(); return persona.stdout.readline().strip()
mata = lambda *n: [subprocess.run(f"taskkill /F /IM {x}.exe", shell=True, capture_output=True) for x in n]
def al_bloc():
    for _ in range(5):
        h = [v[0] for v in ventanas() if v[1] == "notepad"]
        if not h: subprocess.Popen(["notepad.exe"]); time.sleep(1.5); continue
        pide(h[0]); time.sleep(.3)
        if front() == "notepad": break
    pide("teclea"); time.sleep(.6); return front()
cuenta = {}
def prueba(m, nombre, quien, pedir, espera=6):
    antes = al_bloc(); t = time.perf_counter(); r = pedir(); fin = time.time() + espera
    while time.time() < fin and front() == antes: time.sleep(.03)
    ms = int((time.perf_counter() - t) * 1000); time.sleep(.3); f = front(); ok = f in quien; cuenta.setdefault(m, []).append(ok)
    print(f"  [{m:>2}] {'DELANTE' if ok else 'detrás '} {nombre} · antes {antes}, ahora {f} «{txt(u.GetWindowTextW, u.GetForegroundWindow())[:40]}» · {ms} ms · avisos {[x.get('app') for at, x in ph.active if at >= t]} · {r}", flush=True)
def abre(app): return lambda: ph.ask(t="open", app=names[app])[0].get("ok")
FF = ("firefox",); EX = ("explorer",); SE = ("applicationframehost", "systemsettings"); NAV = ("msedge", "firefox", "chrome")
def carpetas(): [u.PostMessageW(h, 0x10, 0, 0) for h, e, c, _ in ventanas() if c == "CabinetWClass"]
for vuelta, m in enumerate(("0", "12", "2", "1", "0", "12")):
    if vuelta:
        mata("sdm-escritorio"); time.sleep(1); open(TRUCO, "w").write(m); start(); ph.accept(30); time.sleep(1)
    print(f"— Manera {m}", flush=True); ph.send(t="watch", on=True); names = {a["name"]: a["id"] for a in ph.ask(t="apps")[0]["apps"]}
    prueba(m, "Calculadora", ("win32calc",), abre("Calculator"), 4)
    prueba(m, "Calculadora, ya abierta una", ("win32calc",), abre("Calculator"), 4); mata("win32calc")
    prueba(m, "Firefox", FF, abre("Firefox"), 9); time.sleep(1.5)
    prueba(m, "Firefox, ya abierto", FF, abre("Firefox"), 6); mata("firefox")
    prueba(m, "carpeta", EX, lambda: ph.ask(t="folder", path="C:\\Windows")[0].get("ok"), 5)
    prueba(m, "la misma carpeta, ya abierta", EX, lambda: ph.ask(t="folder", path="C:\\Windows")[0].get("ok"), 5); carpetas()
    prueba(m, "web", NAV, lambda: ph.ask(t="url", url="http://127.0.0.2:7880/")[0].get("ok"), 7)
    prueba(m, "web, con el navegador ya abierto", NAV, lambda: ph.ask(t="url", url="http://127.0.0.2:7880/otra")[0].get("ok"), 5); mata(*NAV)
    prueba(m, "Configuración", SE, abre("Settings"), 6); time.sleep(1)
    prueba(m, "Configuración, ya abierta", SE, abre("Settings"), 5); mata("SystemSettings"); time.sleep(.5)
for m, v in cuenta.items(): print(f"== manera {m}: {sum(v)} de {len(v)} delante", flush=True)
os._exit(0)
