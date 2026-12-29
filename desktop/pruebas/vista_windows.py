"""El icono, el menú, la bienvenida y los avisos de SDM Escritorio en Windows, pulsados con el ratón y con fotos.   vista_windows.py <programa>"""
import base64, ctypes, os, socket, subprocess, sys, threading, time
from pathlib import Path
from ctypes import wintypes as W
u, g = ctypes.windll.user32, ctypes.windll.gdi32; u.SetProcessDPIAware(); APP = str(Path(sys.argv[1]).resolve()); bad = 0
sys.stdout.reconfigure(encoding="utf-8")
for f in u.FindWindowW, u.FindWindowExW, u.GetDC, u.GetForegroundWindow, u.SendMessageW: f.restype = W.HANDLE
for f, a in (u.PostMessageW, [W.HWND, W.UINT, W.WPARAM, W.LPARAM]), (u.SendMessageW, [W.HWND, W.UINT, W.WPARAM, W.LPARAM]), (u.FindWindowExW, [W.HWND, W.HWND, W.LPCWSTR, W.LPCWSTR]), (u.GetWindowRect, [W.HWND, W.LPRECT]), (u.IsWindowVisible, [W.HWND]), \
    (u.GetWindowTextW, [W.HWND, W.LPWSTR, ctypes.c_int]), (u.GetClassNameW, [W.HWND, W.LPWSTR, ctypes.c_int]), (g.GetPixel, [W.HDC, ctypes.c_int, ctypes.c_int]), (u.GetMenuItemCount, [W.HMENU]), \
    (u.GetMenuStringW, [W.HMENU, W.UINT, W.LPWSTR, ctypes.c_int, W.UINT]), (u.GetMenuItemRect, [W.HWND, W.HMENU, W.UINT, W.LPRECT]), (ctypes.windll.dwmapi.DwmGetWindowAttribute, [W.HWND, W.DWORD, W.LPDWORD, W.DWORD]): f.argtypes = a
class Quien(ctypes.Structure): _fields_ = [("cbSize", W.DWORD), ("hWnd", W.HWND), ("uID", W.UINT), ("guid", W.DWORD * 4)]
def check(ok, what, extra=""):
    global bad; bad += not ok; print(("  ✓ " if ok else "  ✗ ") + what + (f"  [{extra}]" if extra != "" else ""), flush=True); return ok
def until(f, limit=15):
    end = time.time() + limit
    while time.time() < end:
        if (r := f()): return r
        time.sleep(0.1)
def ps(t): r = subprocess.run(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", t], capture_output=True, text=True, encoding="utf-8", errors="replace"); return (r.stdout + r.stderr).strip()
def foto(n, x=0, y=0, w=0, h=0):
    sw, sh = u.GetSystemMetrics(0), u.GetSystemMetrics(1); w, h = w or sw, h or sh; x = x if x >= 0 else sw + x; y = y if y >= 0 else sh + y
    r = ps(f"""Add-Type -AssemblyName System.Drawing; $b = New-Object Drawing.Bitmap {w}, {h}; $g = [Drawing.Graphics]::FromImage($b); $g.CopyFromScreen({x}, {y}, 0, 0, $b.Size)
$c = [Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() | ? MimeType -eq 'image/jpeg'; $p = New-Object Drawing.Imaging.EncoderParameters 1; $p.Param[0] = New-Object Drawing.Imaging.EncoderParameter ([Drawing.Imaging.Encoder]::Quality), 80L; $m = New-Object IO.MemoryStream; $b.Save($m, $c, $p); [Convert]::ToBase64String($m.ToArray())""")
    print(f"CAPTURA {n}.jpg {r}", flush=True)
live = []
def phone():
    s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(("127.0.0.2", 7881)); s.listen(4)
    while True:
        c, _ = s.accept(); live.append(c); c.makefile("rb").readline(); c.sendall(b'{"t":"watch","on":false,"apps":[]}\n')
def tecla(k): u.keybd_event(k, 0, 0, 0); u.keybd_event(k, 0, 2, 0); time.sleep(0.3)
def icono():
    """Dónde está el icono, según Windows."""
    q = Quien(ctypes.sizeof(Quien), u.FindWindowW("SDMBandeja", None), 1); r = W.RECT()
    return None if ctypes.windll.shell32.Shell_NotifyIconGetRect(ctypes.byref(q), ctypes.byref(r)) else ((r.left + r.right) // 2, (r.top + r.bottom) // 2)
def clic(x, y, derecho=False): u.SetCursorPos(x, y); time.sleep(0.4); a, b = (8, 16) if derecho else (2, 4); u.mouse_event(a, 0, 0, 0, 0); u.mouse_event(b, 0, 0, 0, 0)
def texto(f, h): b = ctypes.create_unicode_buffer(200); f(h, b, 200); return b.value
titulo, clase = (lambda h: texto(u.GetWindowTextW, h)), (lambda h: texto(u.GetClassNameW, h))
def abierto():
    """El menú, si está en la pantalla: su ventana y dónde está."""
    h, r = u.FindWindowW("#32768", None), W.RECT(); return (h, r) if h and u.IsWindowVisible(h) and u.GetWindowRect(h, ctypes.byref(r)) and r.bottom - r.top > 60 else None
def menu():
    """Abre el menú con el ratón y dice lo claro que es (0, negro; 255, blanco)."""
    x, y = icono() or (0, 0); clic(x, y, True); m = until(abierto, 6); time.sleep(0.8)
    if not m: return None
    r = m[1]; d = u.GetDC(None); p = sorted(g.GetPixel(d, r.left + 12, y) & 255 for y in range(r.top + 8, r.bottom - 8, 3)); return p[len(p) // 2]
def elige(que, pulsa=True):
    """Lleva el ratón a la opción del menú que empieza así, y la pulsa."""
    m = until(abierto, 3)
    if not m: return False
    n = u.SendMessageW(m[0], 0x1E1, 0, 0); r = W.RECT()
    for i in range(u.GetMenuItemCount(n)):
        b = ctypes.create_unicode_buffer(200); u.GetMenuStringW(n, i, b, 200, 0x400)
        if b.value.startswith(que) and u.GetMenuItemRect(None, n, i, ctypes.byref(r)):
            x, y = (r.left + r.right) // 2, (r.top + r.bottom) // 2; u.SetCursorPos(x, y); time.sleep(0.5); pulsa and clic(x, y); return not pulsa or until(lambda: not abierto(), 3) is True
    return False
def nombres(h, mas=""):
    """Lo que Windows dice que pone en una ventana."""
    return ps("Add-Type -AssemblyName UIAutomationClient, UIAutomationTypes; [Windows.Automation.AutomationElement]::FromHandle([IntPtr]%d).FindAll('Descendants', [Windows.Automation.Condition]::TrueCondition) | %% { $_.Current.Name%s }" % (h or 0, mas)).splitlines()
def aviso(n, que):
    """Lo que pone en el aviso que Windows está enseñando, cuando es el que dice eso, con su foto."""
    def sale():
        h, tapada = u.FindWindowW("Windows.UI.Core.CoreWindow", "New notification"), W.DWORD(1)
        l = nombres(h) if h and not ctypes.windll.dwmapi.DwmGetWindowAttribute(h, 14, ctypes.byref(tapada), 4) and not tapada.value else []; return l if que in l else None
    l = until(sale, 30); foto(n, -800, -500, 800, 500); return l or []
def no_molestar():
    """Quita «No molestar» con su botón del centro de notificaciones (Windows + N). En una máquina recién puesta está activado, y se come los avisos."""
    for k, up in ((0x5B, 0), (0x4E, 0), (0x4E, 2), (0x5B, 2)): u.keybd_event(k, 0, up, 0)
    time.sleep(2.5); l = nombres(u.GetForegroundWindow(), "; $p = $null; if ($_.TryGetCurrentPattern([Windows.Automation.TogglePattern]::Pattern, [ref]$p) -and $_.Current.Name -match 'disturb|olest') { '= ' + $p.Current.ToggleState; if ($p.Current.ToggleState -eq 'On') { $p.Toggle(); Start-Sleep 1; '= ' + $p.Current.ToggleState } }")
    print("  «No molestar»:", [x for x in l if x.startswith("= ")] or l, flush=True)
    foto("w-no-molestar", -620, -760, 620, 760); tecla(0x1B); time.sleep(1)
def ajenas():
    """A estas máquinas les saltan ventanas suyas cuando menos se espera (WSL, el archivo de paginación), y se llevan el teclado: se van cerrando."""
    while True:
        for h in u.FindWindowW("#32770", "System Properties"), u.FindWindowW("CASCADIA_HOSTING_WINDOW_CLASS", None):
            if h and u.IsWindowVisible(h) and ("wsl" in titulo(h) or clase(h) == "#32770"): print("  (se cierra una ventana de la máquina:", titulo(h) + ")", flush=True); u.PostMessageW(h, 16, 0, 0)
        time.sleep(0.4)
def a_mano(exe):
    """La abre el Explorador, con la carpeta delante: como al abrir lo que se acaba de descargar."""
    subprocess.Popen(f'explorer /select,"{exe}"'); until(lambda: clase(u.GetForegroundWindow()) == "CabinetWClass", 20); time.sleep(2); print("  delante, al abrirla:", clase(u.GetForegroundWindow()), titulo(u.GetForegroundWindow()), flush=True); tecla(0x0D)
def tema(claro):
    ps(f"$k='HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize'; New-Item $k -Force -ErrorAction Ignore | Out-Null; foreach ($n in 'AppsUseLightTheme','SystemUsesLightTheme') {{ Set-ItemProperty $k $n {int(claro)} -Type DWord }}; Stop-Process -Name explorer -Force; Start-Sleep 5; if (-not (Get-Process explorer -ErrorAction Ignore)) {{ Start-Process explorer }}"); time.sleep(6); tecla(0x1B); ps("(New-Object -ComObject Shell.Application).MinimizeAll()"); time.sleep(1)
    clic(u.GetSystemMetrics(0) // 2, u.GetSystemMetrics(1) - 110) # al volver el Explorador, delante se queda «Buscar», que no deja ponerse delante a nadie

print(ps("(Get-CimInstance Win32_OperatingSystem).Caption"), u.GetSystemMetrics(0), "×", u.GetSystemMetrics(1)); env = {**os.environ, "SDM_MOVIL": "127.0.0.2"}
threading.Thread(target=ajenas, daemon=True).start(); tema(False); u.SystemParametersInfoW(0x2017, 0, ctypes.c_void_p(20), 0) # los avisos, 20 segundos en la pantalla
cartel = lambda: u.FindWindowW("#32770", "SDM"); a_mano(APP); h = until(cartel, 30)
check(h and until(lambda: u.GetForegroundWindow() == h, 4), "la bienvenida sale delante de las demás ventanas, y con el teclado", titulo(u.GetForegroundWindow())); time.sleep(1.5)
check(h and u.FindWindowExW(h, None, "DirectUIHWND", None), "con el aspecto de los carteles de ahora"); foto("w-bienvenida"); tecla(0x0D)
if not check(until(lambda: not cartel(), 4), "y se cierra con Intro", titulo(u.GetForegroundWindow())): u.PostMessageW(h, 16, 0, 0)
# Otra vez, ya instalada, y con el móvil de mentira.
subprocess.run(["taskkill", "/F", "/IM", "sdm-escritorio.exe"], capture_output=True); time.sleep(1); subprocess.Popen([Path(os.environ["LOCALAPPDATA"]) / "SDM/sdm-escritorio.exe"], env=env); time.sleep(3)
print(ps("Get-ChildItem 'HKCU:\\Control Panel\\NotifyIconSettings' -ErrorAction Ignore | ForEach-Object { $p = Get-ItemProperty $_.PSPath; $p.ExecutablePath + ' | ' + $p.InitialTooltip; if ($p.ExecutablePath -like '*sdm*') { Set-ItemProperty $_.PSPath IsPromoted 1 -Type DWord } }")); time.sleep(3)
check(until(icono), "el icono está junto al reloj", icono()); foto("w-esperando", -700, -300, 700, 300)
c = menu(); foto("w-menu-esperando", -800, -500, 800, 500); check(c is not None and c < 90, "con la barra oscura, el menú sale oscuro", c); tecla(0x1B)
threading.Thread(target=phone, daemon=True).start(); check(until(lambda: live, 20), "se conecta con el móvil"); time.sleep(1); no_molestar(); menu(); elige("Abrir el editor", False); foto("w-menu-conectado", -800, -500, 800, 500)
check(elige("Buscar actualizaciones"), "«Buscar actualizaciones», con el ratón"); d = aviso("w-aviso", "SDM Escritorio acaba de abrirse"); check("SDM Escritorio" in d, "el aviso se ve, con el nombre entero", d[1:])
tema(True); c = menu(); foto("w-claro-menu", -800, -500, 800, 500); check(c is not None and c > 180, "con la barra clara, claro", c); tecla(0x1B)
# Desde el menú Inicio, sin el móvil: dice que ya está y dónde.
subprocess.run(["taskkill", "/F", "/IM", "sdm-escritorio.exe"], capture_output=True); os.environ["SDM_MOVIL"] = "127.0.0.3"; os.startfile(Path(os.environ["APPDATA"]) / r"Microsoft\Windows\Start Menu\Programs\SDM Escritorio.lnk"); d = aviso("w-aviso-claro", "SDM ya está funcionando"); check(d, "abierta desde el menú Inicio, dice dónde está", d[1:])
subprocess.run(["taskkill", "/F", "/IM", "sdm-escritorio.exe"], capture_output=True); print("TODO CORRECTO" if not bad else f"FALLOS {bad}", flush=True); os._exit(bool(bad))
