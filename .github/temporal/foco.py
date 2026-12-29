"""Temporal: qué pasa en Windows 11 al pulsar la Calculadora justo después de Firefox.   foco.py <programa> <espera en segundos>"""
import ctypes, os, sys, threading, time
from ctypes import wintypes as W
P = "desktop/pruebas/prueba.py"; T = open(P, encoding="utf-8").read(); ESPERA = float(sys.argv.pop(2))
u, k = ctypes.windll.user32, ctypes.windll.kernel32
u.GetForegroundWindow.restype = W.HWND; u.GetClassNameW.argtypes = u.GetWindowTextW.argtypes = [W.HWND, W.LPWSTR, ctypes.c_int]; u.GetWindowThreadProcessId.argtypes = [W.HWND, W.LPDWORD]; u.IsWindowVisible.argtypes = u.IsIconic.argtypes = [W.HWND]
k.OpenProcess.restype = W.HANDLE; k.QueryFullProcessImageNameW.argtypes = [W.HANDLE, W.DWORD, W.LPWSTR, W.LPDWORD]; k.CloseHandle.argtypes = [W.HANDLE]
PROC = ctypes.WINFUNCTYPE(W.BOOL, W.HWND, W.LPARAM); u.EnumWindows.argtypes = [PROC, W.LPARAM]
def quien(h):
    if not h: return "nada"
    c, n, b, l, pid = ctypes.create_unicode_buffer(200), ctypes.create_unicode_buffer(200), ctypes.create_unicode_buffer(400), W.DWORD(400), W.DWORD()
    u.GetClassNameW(h, c, 200); u.GetWindowTextW(h, n, 200); u.GetWindowThreadProcessId(h, ctypes.byref(pid)); p = k.OpenProcess(0x1000, False, pid.value); k.QueryFullProcessImageNameW(p, 0, b, ctypes.byref(l)); k.CloseHandle(p)
    return f"{b.value.split(chr(92))[-1]} {pid.value} · {c.value} «{n.value}» {h:#x}{' MINIMIZADA' if u.IsIconic(h) else ''}"
def todas():
    r = []
    def una(h, _):
        if u.IsWindowVisible(h):
            q = quien(h)
            if any(x in q for x in ("irefox", "alcul", "ApplicationFrame", "otepad")): r.append(q)
        return True
    u.EnumWindows(PROC(una), 0); return r
T0 = time.perf_counter()
def di(x): print(f"      {time.perf_counter() - T0:7.2f} s  {x}", flush=True)
def vigila():
    antes, lista = -1, []
    while True:
        h = u.GetForegroundWindow()
        if h != antes: di("DELANTE " + quien(h)); antes = h
        l = todas()
        for x in l:
            if x not in lista: di("   sale  " + x)
        for x in lista:
            if x not in l: di("   se va " + x)
        lista = l; time.sleep(0.02)
a = '    ph.send(t="watch", on=True, apps=["org.mozilla.firefox", "org.gnome.calculator"]); time.sleep(0.3)\n'; assert T.count(a) == 1
T = T.replace(a, '    threading.Thread(target=vigila, daemon=True).start(); di("EMPIEZA")\n' + a)
a = '        t = time.perf_counter(); r, ms = ph.ask(t="open", app=i, **({"name": n} if n else {}))'; assert T.count(a) == 1
T = T.replace(a, '        di(f"PULSO {n or \'Calculadora\'}")\n' + a).replace("lambda m: m[\"app\"] == a, 40)\n", "lambda m: m[\"app\"] == a, 12)\n")
a = '        time.sleep(1)\n    r, _ = ph.ask(t="open", app=D + "org.gnome.Characters.desktop"'; assert T.count(a) == 1
T = T.replace(a, '''        time.sleep(ESPERA)
    for n in range(3):
        di("PULSO otra vez la Calculadora"); t = time.perf_counter(); r, ms = ph.ask(t="open", app=CALC); at, m = ph.wait_active(t, lambda m: m["app"] == "org.gnome.calculator", 8); di(f"   => {r} {(at - t) * 1000 if at else None}"); time.sleep(1)
        di("PULSO Firefox"); t = time.perf_counter(); r, ms = ph.ask(t="open", app=FF); at, m = ph.wait_active(t, lambda m: m["app"] == "org.mozilla.firefox", 8); di(f"   => {r} {(at - t) * 1000 if at else None}"); time.sleep(1)
    os._exit(0)
    r, _ = ph.ask(t="open", app=D + "org.gnome.Characters.desktop"''')
import subprocess, traceback
def fin():
    di("— registro de la app"); print("\n".join((HOME / "sdm.log").read_text(encoding="utf-8", errors="replace").splitlines()[-45:]))
    print(subprocess.run(["powershell", "-NoProfile", "-Command", "Get-Process sdm-escritorio -ErrorAction Ignore | Format-Table Id, StartTime, CPU; Get-WinEvent -FilterHashtable @{LogName='Application'; StartTime=(Get-Date).AddMinutes(-6)} -ErrorAction Ignore | Where-Object { $_.LevelDisplayName -in 'Error', 'Warning' -or $_.ProviderName -match 'Error Reporting' } | Select-Object -First 8 | ForEach-Object { '{0:HH:mm:ss} {1}: {2}' -f $_.TimeCreated, $_.ProviderName, ($_.Message -replace '\\s+', ' ').Substring(0, [Math]::Min(300, ($_.Message -replace '\\s+', ' ').Length)) }; Get-MpThreatDetection -ErrorAction Ignore | Format-List ProcessName, Resources, ThreatID"], capture_output=True, text=True, encoding="utf-8", errors="replace").stdout, flush=True); os._exit(0)
T = T.replace("    os._exit(0)\n    r, _ = ph.ask", "    fin()\n    r, _ = ph.ask")
try: exec(compile(T, P, "exec"))
except BaseException: traceback.print_exc(); fin()
