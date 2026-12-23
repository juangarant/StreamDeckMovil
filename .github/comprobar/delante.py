# Temporal: al abrir apps en Windows (también de las «de la Tienda», que van dentro de un marco): ¿qué hay delante cuando avisa?
import ctypes, ctypes.wintypes as w, os, subprocess, time
u, k = ctypes.windll.user32, ctypes.windll.kernel32; t0 = time.time(); ms = lambda: int((time.time() - t0) * 1000)
k.OpenProcess.restype = w.HANDLE; k.OpenProcess.argtypes = [w.DWORD, w.BOOL, w.DWORD]; k.CloseHandle.argtypes = [w.HANDLE]; k.QueryFullProcessImageNameW.argtypes = [w.HANDLE, w.DWORD, w.LPWSTR, ctypes.POINTER(w.DWORD)]; u.GetForegroundWindow.restype = w.HWND
ENUM = ctypes.WINFUNCTYPE(w.BOOL, w.HWND, w.LPARAM); PROC = ctypes.WINFUNCTYPE(None, w.HANDLE, w.DWORD, w.HWND, w.LONG, w.LONG, w.DWORD, w.DWORD)
u.EnumChildWindows.argtypes = [w.HWND, ENUM, w.LPARAM]; u.GetWindowThreadProcessId.argtypes = [w.HWND, ctypes.POINTER(w.DWORD)]
u.SetWinEventHook.argtypes = [w.DWORD, w.DWORD, w.HMODULE, PROC, w.DWORD, w.DWORD, w.DWORD]; u.SetWinEventHook.restype = w.HANDLE
def pid(h): p = w.DWORD(); u.GetWindowThreadProcessId(h, ctypes.byref(p)); return p.value
def exe(p):
    h = k.OpenProcess(0x1000, False, p); b = ctypes.create_unicode_buffer(1024); n = w.DWORD(1024)
    if not h: return f"?{p}"
    k.QueryFullProcessImageNameW(h, 0, b, ctypes.byref(n)); k.CloseHandle(h); return os.path.splitext(os.path.basename(b.value))[0]
def who(h):
    if not h: return "NADA"
    p = pid(h); n = exe(p)
    if n.lower() != "applicationframehost": return n
    found = []
    def each(c, _):
        q = pid(c)
        if q and q != p: found.append(q); return False
        return True
    u.EnumChildWindows(h, ENUM(each), 0); return exe(found[0]) if found else "MARCO VACÍO"
@PROC
def aviso(hook, ev, h, obj, child, th, t): print(f"    {ms()} aviso «{who(h)}», delante «{who(u.GetForegroundWindow())}»", flush=True)
hook = u.SetWinEventHook(3, 3, None, aviso, 0, 0, 0); antes = ""
def espera(s):
    global antes; m = w.MSG(); fin = time.time() + s
    while time.time() < fin:
        while u.PeekMessageW(ctypes.byref(m), None, 0, 0, 1): u.TranslateMessage(ctypes.byref(m)); u.DispatchMessageW(ctypes.byref(m))
        n = who(u.GetForegroundWindow())
        if n != antes: antes = n; print(f"    {ms()} delante: {n}", flush=True)
        time.sleep(0.01)
espera(1)
for v in range(2):
    for n, f in (("Bloc de notas", lambda: subprocess.Popen(["notepad.exe"])), ("Configuración (de la Tienda)", lambda: os.startfile("ms-settings:")), ("Calculadora", lambda: subprocess.Popen(["calc.exe"])), ("Configuración otra vez", lambda: os.startfile("ms-settings:display"))):
        print(f"  {ms()} se pide {n}", flush=True); f(); espera(6)
    subprocess.run("taskkill /F /IM SystemSettings.exe", shell=True, capture_output=True); espera(1.5)
