# Temporal: lo que abre SDM en Windows, ¿sale delante o detrás? Con y sin alguien escribiendo en otra ventana justo antes.
import ctypes, ctypes.wintypes as w, os, subprocess, sys, time
AQUI = os.path.dirname(os.path.abspath(__file__)); P = os.path.join(AQUI, "..", "..", "desktop", "pruebas", "prueba.py")
src = open(P, encoding="utf-8").read().split('print("— Rapidez")')[0]; exec(compile(src, P, "exec"))
u, k = ctypes.windll.user32, ctypes.windll.kernel32
k.OpenProcess.restype = w.HANDLE; k.OpenProcess.argtypes = [w.DWORD, w.BOOL, w.DWORD]; k.CloseHandle.argtypes = [w.HANDLE]; k.QueryFullProcessImageNameW.argtypes = [w.HANDLE, w.DWORD, w.LPWSTR, ctypes.POINTER(w.DWORD)]; u.GetForegroundWindow.restype = w.HWND
u.GetWindowThreadProcessId.argtypes = [w.HWND, ctypes.POINTER(w.DWORD)]; ENUM = ctypes.WINFUNCTYPE(w.BOOL, w.HWND, w.LPARAM); u.EnumWindows.argtypes = [ENUM, w.LPARAM]; u.GetWindowTextW.argtypes = [w.HWND, w.LPWSTR, ctypes.c_int]
def exe(h):
    if not h: return "NADA"
    p = w.DWORD(); u.GetWindowThreadProcessId(h, ctypes.byref(p)); h2 = k.OpenProcess(0x1000, False, p.value); b = ctypes.create_unicode_buffer(1024); n = w.DWORD(1024)
    if not h2: return "?"
    k.QueryFullProcessImageNameW(h2, 0, b, ctypes.byref(n)); k.CloseHandle(h2); return os.path.splitext(os.path.basename(b.value))[0].lower()
front = lambda: exe(u.GetForegroundWindow())
def ventanas():
    out = []
    def each(h, _):
        t = ctypes.create_unicode_buffer(200); u.GetWindowTextW(h, t, 200)
        if u.IsWindowVisible(h) and t.value and exe(h) not in ("explorer", "textinputhost"): out.append(exe(h))
        return True
    u.EnumWindows(ENUM(each), 0); return out
LANZA = r'''
import ctypes, sys, ctypes.wintypes as w
class MI(ctypes.Structure): _fields_ = [("dx", w.LONG), ("dy", w.LONG), ("d", w.DWORD), ("f", w.DWORD), ("t", w.DWORD), ("e", ctypes.c_size_t)]
class INPUT(ctypes.Structure): _fields_ = [("type", w.DWORD), ("mi", MI)]
u = ctypes.windll.user32; ctypes.windll.ole32.CoInitialize(None)
for l in sys.stdin:
    que, arg = l.rstrip("\n").split(" ", 1); n = a = ""
    if que == "teclea": u.keybd_event(0x58, 0, 0, 0); u.keybd_event(0x58, 0, 2, 0); print("ok", flush=True); continue
    if que == "truco": i = INPUT(); n = u.SendInput(1, ctypes.byref(i), ctypes.sizeof(i)); a = u.AllowSetForegroundWindow(-1)
    print(ctypes.windll.shell32.ShellExecuteW(None, "open", arg, None, None, 1), n, a, flush=True)
'''
def otro(): return subprocess.Popen([sys.executable, "-c", LANZA], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, creationflags=0x08000000)
def pide(p, x): p.stdin.write(x + "\n"); p.stdin.flush(); return p.stdout.readline().strip()
persona, lanza = otro(), otro(); ph.send(t="watch", on=True); time.sleep(.5)
names = {a["name"]: a["id"] for a in ph.ask(t="apps")[0]["apps"]}; print({n: names.get(n) for n in ("Notepad", "Calculator", "Firefox", "Character Map", "Settings")})
ph.ask(t="open", app=names["Notepad"]); time.sleep(2); print("de base:", front(), flush=True)
def prueba(nombre, app, proc, escribe, como, espera=5):
    if front() != "notepad": subprocess.run("taskkill /F /IM notepad.exe", shell=True, capture_output=True); time.sleep(.5); pide(lanza, "truco shell:AppsFolder\\" + names["Notepad"]); time.sleep(2)
    antes = front()
    if escribe: pide(persona, "teclea x"); time.sleep(.6)
    t = time.perf_counter(); r = ph.ask(t="open", app=names[app])[0].get("ok") if como == "sdm" else pide(lanza, como + " shell:AppsFolder\\" + names[app])
    fin = time.time() + espera; f = front()
    while time.time() < fin and f == antes: time.sleep(.05); f = front()
    time.sleep(.5); avisos = [m.get("app") for at, m in ph.active if at >= t]
    print(f"  {'DELANTE' if front() == proc else 'detrás '} {nombre}: {app} · antes {antes}, ahora {front()} · avisos de SDM {avisos} · ventanas {ventanas()} · {r}", flush=True)
    subprocess.run(f"taskkill /F /IM {proc}.exe", shell=True, capture_output=True); time.sleep(1.2)
for v in range(2):
    for escribe in (False, True):
        for como in ("sdm", "abre", "truco"):
            for app, proc, s in (("Calculator", "win32calc", 5), ("Character Map", "charmap", 5), ("Firefox", "firefox", 12)):
                prueba(f"{'escribiendo' if escribe else 'sin escribir'}, {como}", app, proc, escribe, como, s)
if "Settings" in names:
    for como in ("sdm", "truco"): prueba(f"escribiendo, {como}", "Settings", "systemsettings", True, como, 6)
    prueba("tras Configuración, sdm", "Calculator", "win32calc", False, "sdm", 5)
os._exit(0)
