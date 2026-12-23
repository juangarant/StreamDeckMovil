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
ph.send(t="watch", on=True); names = {a["name"]: a["id"] for a in ph.ask(t="apps")[0]["apps"]}
def pide(que, s=3, **a): print(f"  {ms()} se pide {que}", flush=True); ph.send(id="x", **a); espera(s)
pide("Bloc de notas", 2, t="open", app=names["Notepad"]); pide("web", 6, t="url", url="http://127.0.0.2:7880/")
for i in range(3):
    pide("Bloc de notas", 2.5, t="open", app=names["Notepad"]); type_key(); espera(.6); pide("otra web, ya abierto", 6, t="url", url=f"http://127.0.0.2:7880/{i}")
pide("Configuración", 5, t="open", app=names["Settings"]); pide("Bloc de notas", 2, t="open", app=names["Notepad"]); pide("Configuración, ya abierta", 4, t="open", app=names["Settings"])
print(logtext()[-600:]); os._exit(0)
