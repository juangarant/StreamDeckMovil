# Temporal: con el navegador ya abierto y otra ventana delante, al abrir otra web, ¿qué dice Windows y qué dice SDM?
import ctypes, ctypes.wintypes as w, os, subprocess, sys, time
AQUI = os.path.dirname(os.path.abspath(__file__)); P = os.path.join(AQUI, "..", "..", "desktop", "pruebas", "prueba.py")
exec(compile(open(P, encoding="utf-8").read().split('print("— Rapidez")')[0], P, "exec"))
u, k = ctypes.windll.user32, ctypes.windll.kernel32; t0 = time.perf_counter(); ms = lambda t=None: int(((t or time.perf_counter()) - t0) * 1000)
k.OpenProcess.restype = w.HANDLE; k.OpenProcess.argtypes = [w.DWORD, w.BOOL, w.DWORD]; k.CloseHandle.argtypes = [w.HANDLE]; k.QueryFullProcessImageNameW.argtypes = [w.HANDLE, w.DWORD, w.LPWSTR, ctypes.POINTER(w.DWORD)]; u.GetForegroundWindow.restype = w.HWND
PROC = ctypes.WINFUNCTYPE(None, w.HANDLE, w.DWORD, w.HWND, w.LONG, w.LONG, w.DWORD, w.DWORD); u.GetWindowThreadProcessId.argtypes = [w.HWND, ctypes.POINTER(w.DWORD)]; u.GetClassNameW.argtypes = [w.HWND, w.LPWSTR, ctypes.c_int]
u.SetWinEventHook.argtypes = [w.DWORD, w.DWORD, w.HMODULE, PROC, w.DWORD, w.DWORD, w.DWORD]; u.SetWinEventHook.restype = w.HANDLE
def exe(h):
    if not h: return "NADA"
    p = w.DWORD(); u.GetWindowThreadProcessId(h, ctypes.byref(p)); x = k.OpenProcess(0x1000, False, p.value); b = ctypes.create_unicode_buffer(1024); n = w.DWORD(1024); c = ctypes.create_unicode_buffer(100); u.GetClassNameW(h, c, 100)
    if not x: return f"?{p.value}"
    k.QueryFullProcessImageNameW(x, 0, b, ctypes.byref(n)); k.CloseHandle(x); return f"{os.path.splitext(os.path.basename(b.value))[0]} [{c.value} {h:x}]"
@PROC
def aviso(hook, ev, h, obj, child, th, t): print(f"    {ms()} Windows avisa «{exe(h)}», delante «{exe(u.GetForegroundWindow())}»", flush=True)
hook = u.SetWinEventHook(3, 3, None, aviso, 0, 0, 0); antes = ""; vistos = 0
def espera(s):
    global antes, vistos; m = w.MSG(); fin = time.time() + s
    while time.time() < fin:
        while u.PeekMessageW(ctypes.byref(m), None, 0, 0, 1): u.TranslateMessage(ctypes.byref(m)); u.DispatchMessageW(ctypes.byref(m))
        n = exe(u.GetForegroundWindow())
        if n != antes: antes = n; print(f"    {ms()} delante: {n}", flush=True)
        for at, x in ph.active[vistos:]: print(f"    {ms(at)} SDM dice «{x['name']}»", flush=True); vistos += 1
        time.sleep(0.005)
ENUM = ctypes.WINFUNCTYPE(w.BOOL, w.HWND, w.LPARAM); u.EnumWindows.argtypes = [ENUM, w.LPARAM]; u.GetWindowTextW.argtypes = [w.HWND, w.LPWSTR, ctypes.c_int]; u.IsWindowVisible.argtypes = u.IsIconic.argtypes = u.SetForegroundWindow.argtypes = [w.HWND]
def ventanas(que):
    out = []
    def each(h, _):
        t = ctypes.create_unicode_buffer(300); u.GetWindowTextW(h, t, 300)
        if u.IsWindowVisible(h) and t.value and exe(h).lower().startswith(que): out.append((h, t.value[:70]))
        return True
    u.EnumWindows(ENUM(each), 0); return out
class MI(ctypes.Structure): _fields_ = [("dx", w.LONG), ("dy", w.LONG), ("d", w.DWORD), ("f", w.DWORD), ("t", w.DWORD), ("e", ctypes.c_size_t)]
class INPUT(ctypes.Structure): _fields_ = [("type", w.DWORD), ("mi", MI)]
def clic(que):  # como quien pulsa en esa ventana: la pone delante otra persona, no SDM
    v = ventanas(que)
    if not v: print(f"  {ms()} {que} no tiene ninguna ventana", flush=True); return
    h = v[0][0]; i = INPUT(); u.SendInput(1, ctypes.byref(i), ctypes.sizeof(i)); print(f"  {ms()} la persona pasa a {que}: {u.SetForegroundWindow(h)}", flush=True); espera(1.5); type_key(); espera(.6)
ph.send(t="watch", on=True); names = {a["name"]: a["id"] for a in ph.ask(t="apps")[0]["apps"]}
def pide(que, s=3, **a): print(f"  {ms()} se pide {que}", flush=True); ph.send(id="x", **a); espera(s)
pide("Bloc de notas", 2, t="open", app=names["Notepad"])
for nav, proc in (("Edge", "msedge"), ("Edge otra vez, ya sin estrenar", "msedge"), ("Firefox", "firefox")):
    print(f"— {nav}", flush=True)
    if nav == "Edge": subprocess.run("start msedge", shell=True); espera(7); subprocess.run("taskkill /F /IM msedge.exe", shell=True, capture_output=True); espera(1.5); continue
    if nav == "Firefox": pide("Firefox", 7, t="open", app=names["Firefox"])
    else: pide("web", 6, t="url", url="http://127.0.0.2:7880/")
    for i in range(3):
        clic("notepad")
        if nav == "Firefox": pide("Firefox, ya abierto", 3, t="open", app=names["Firefox"])
        else: pide(f"otra web ({i}), ya abierto", 3, t="url", url=f"http://127.0.0.2:7880/{i}")
        print(f"    {ms()} ventanas: {ventanas(proc)}", flush=True)
    clic("notepad"); print("  la persona vuelve al navegador", flush=True); clic(proc)
    subprocess.run(f"taskkill /F /IM {proc}.exe", shell=True, capture_output=True); espera(1.5)
os._exit(0)
