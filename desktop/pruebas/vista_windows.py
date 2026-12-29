"""El icono, el menú, la bienvenida y los avisos de SDM Escritorio en Windows, pulsados con el ratón y con fotos.   vista_windows.py <programa>"""
import base64, ctypes, os, socket, subprocess, sys, threading, time
from pathlib import Path
from ctypes import wintypes as W
u, g = ctypes.windll.user32, ctypes.windll.gdi32; u.SetProcessDPIAware(); APP = str(Path(sys.argv[1]).resolve()); bad = 0
sys.stdout.reconfigure(encoding="utf-8")
for f in u.FindWindowW, u.FindWindowExW, u.GetDC, u.GetForegroundWindow: f.restype = W.HANDLE
u.PostMessageW.argtypes = [W.HWND, W.UINT, W.WPARAM, W.LPARAM]; u.FindWindowExW.argtypes = [W.HWND, W.HWND, W.LPCWSTR, W.LPCWSTR]; u.GetWindowRect.argtypes = [W.HWND, W.LPRECT]; u.IsWindowVisible.argtypes = [W.HWND]; u.GetWindowTextW.argtypes = [W.HWND, W.LPWSTR, ctypes.c_int]; ctypes.windll.dwmapi.DwmGetWindowAttribute.argtypes = [W.HWND, W.DWORD, W.LPDWORD, W.DWORD]; g.GetPixel.argtypes = [W.HDC, ctypes.c_int, ctypes.c_int]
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
def pulsa(derecho=True):
    x, y = icono() or (0, 0); u.SetCursorPos(x, y); time.sleep(0.4); a, b = (8, 16) if derecho else (2, 4); u.mouse_event(a, 0, 0, 0, 0); u.mouse_event(b, 0, 0, 0, 0)
def menu():
    """Abre el menú con el ratón y dice lo claro que es (0, negro; 255, blanco)."""
    pulsa(); h = until(lambda: (h := u.FindWindowW("#32768", None)) and u.IsWindowVisible(h) and h, 6); time.sleep(0.8)
    if not h: return None
    r = W.RECT(); u.GetWindowRect(h, ctypes.byref(r)); d = u.GetDC(None); p = sorted(g.GetPixel(d, r.left + 12, y) & 255 for y in range(r.top + 8, r.bottom - 8, 3)); return p[len(p) // 2]
def titulo(h): b = ctypes.create_unicode_buffer(200); u.GetWindowTextW(h, b, 200); return b.value
def aviso(n, limit=8):
    """Lo que pone en el aviso que Windows está enseñando, con su foto."""
    def sale(): h = u.FindWindowW("Windows.UI.Core.CoreWindow", "New notification"); tapada = W.DWORD(1); return h if h and not ctypes.windll.dwmapi.DwmGetWindowAttribute(h, 14, ctypes.byref(tapada), 4) and not tapada.value else None
    h = until(sale, limit)
    if not h: return []
    time.sleep(0.8); foto(n, -800, -500, 800, 500)
    return ps(f"Add-Type -AssemblyName UIAutomationClient, UIAutomationTypes; [Windows.Automation.AutomationElement]::FromHandle([IntPtr]{h}).FindAll('Descendants', [Windows.Automation.Condition]::TrueCondition) | % {{ $_.Current.Name }}").splitlines()
def no_molestar():
    """Lo cambia, en el centro de notificaciones (Windows + N), donde su botón ya está elegido. En una máquina recién puesta está activado, y se come los avisos."""
    for k, up in ((0x5B, 0), (0x4E, 0), (0x4E, 2), (0x5B, 2)): u.keybd_event(k, 0, up, 0)
    time.sleep(2.5); tecla(0x20); time.sleep(1); foto("w-no-molestar", -620, -760, 620, 760); tecla(0x1B); time.sleep(1)
def tema(claro):
    ps(f"$k='HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize'; New-Item $k -Force -ErrorAction Ignore | Out-Null; foreach ($n in 'AppsUseLightTheme','SystemUsesLightTheme') {{ Set-ItemProperty $k $n {int(claro)} -Type DWord }}; Stop-Process -Name explorer -Force; Start-Sleep 5; if (-not (Get-Process explorer -ErrorAction Ignore)) {{ Start-Process explorer }}"); time.sleep(6); tecla(0x1B)

print(ps("(Get-CimInstance Win32_OperatingSystem).Caption"), u.GetSystemMetrics(0), "×", u.GetSystemMetrics(1)); env = {**os.environ, "SDM_MOVIL": "127.0.0.2"}; tema(False); u.SystemParametersInfoW(0x2017, 0, ctypes.c_void_p(20), 0) # los avisos, 20 segundos en la pantalla
# Ventanas de la máquina de pruebas que taparían las fotos.
ps("(New-Object -ComObject Shell.Application).MinimizeAll()"); time.sleep(1)
subprocess.Popen([APP], env=env); cartel = lambda: u.FindWindowW("#32770", "SDM"); h = until(cartel, 30)
check(h and until(lambda: u.GetForegroundWindow() == h, 4), "la bienvenida sale delante de las demás ventanas, y con el teclado", titulo(u.GetForegroundWindow())); time.sleep(1.5)
check(h and u.FindWindowExW(h, None, "DirectUIHWND", None), "con el aspecto de los carteles de ahora"); foto("w-bienvenida")
for _ in range(4): # a veces, justo entonces, sale una ventana de la propia máquina de pruebas
    if (f := u.GetForegroundWindow()) in (h, None): break
    print("  se cierra la que ha salido encima:", titulo(f)); u.PostMessageW(f, 16, 0, 0); time.sleep(1)
tecla(0x0D)
if not check(until(lambda: not cartel(), 4), "y se cierra con Intro", titulo(u.GetForegroundWindow())): u.PostMessageW(h, 16, 0, 0)
print(ps("Get-ChildItem 'HKCU:\\Control Panel\\NotifyIconSettings' -ErrorAction Ignore | ForEach-Object { $p = Get-ItemProperty $_.PSPath; $p.ExecutablePath + ' | ' + $p.InitialTooltip; if ($p.ExecutablePath -like '*sdm*') { Set-ItemProperty $_.PSPath IsPromoted 1 -Type DWord } }")); time.sleep(3)
check(until(icono), "el icono está junto al reloj", icono()); foto("w-esperando", -700, -300, 700, 300)
c = menu(); foto("w-menu-esperando", -800, -500, 800, 500); check(c is not None and c < 90, "con la barra oscura, el menú sale oscuro", c); tecla(0x1B)
threading.Thread(target=phone, daemon=True).start(); check(until(lambda: live, 20), "se conecta con el móvil"); time.sleep(1); c = menu(); tecla(0x28); foto("w-menu-conectado", -800, -500, 800, 500)
tecla(0x42); d = aviso("w-aviso")
if not d: no_molestar(); menu(); tecla(0x42); d = aviso("w-aviso")
check("SDM Escritorio" in d and "SDM Escritorio acaba de abrirse" in d, "«Buscar actualizaciones»: el aviso se ve, con su nombre entero", d)
tema(True); c = menu(); foto("w-claro-menu", -800, -500, 800, 500); check(c is not None and c > 180, "con la barra clara, claro", c); tecla(0x1B)
# Desde el menú Inicio, sin el móvil: dice que ya está y dónde.
subprocess.run(["taskkill", "/F", "/IM", "sdm-escritorio.exe"], capture_output=True); os.environ["SDM_MOVIL"] = "127.0.0.3"; os.startfile(Path(os.environ["APPDATA"]) / r"Microsoft\Windows\Start Menu\Programs\SDM Escritorio.lnk"); d = aviso("w-aviso-claro", 15)
check("SDM ya está funcionando" in d, "abierta desde el menú Inicio, dice dónde está", d)
subprocess.run(["taskkill", "/F", "/IM", "sdm-escritorio.exe"], capture_output=True); print("TODO CORRECTO" if not bad else f"FALLOS {bad}", flush=True); os._exit(bool(bad))
