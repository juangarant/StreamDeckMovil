"""Fotos del icono, el menú y los avisos de SDM Escritorio en Windows.   vista_windows.py <programa>"""
import base64, ctypes, os, socket, subprocess, sys, threading, time, json
from pathlib import Path
from ctypes import wintypes as W
u = ctypes.windll.user32; u.SetProcessDPIAware(); APP = str(Path(sys.argv[1]).resolve())
u.FindWindowW.restype = W.HWND; u.PostMessageW.argtypes = [W.HWND, W.UINT, W.WPARAM, W.LPARAM]
def ps(t): r = subprocess.run(["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", t], capture_output=True, text=True, encoding="utf-8", errors="replace"); return (r.stdout + r.stderr).strip()
def foto(n, x=0, y=0, w=0, h=0):
    sw, sh = u.GetSystemMetrics(0), u.GetSystemMetrics(1); w, h = w or sw, h or sh; x = x if x >= 0 else sw + x; y = y if y >= 0 else sh + y
    r = ps(f"""Add-Type -AssemblyName System.Drawing; $b = New-Object Drawing.Bitmap {w}, {h}; $g = [Drawing.Graphics]::FromImage($b); $g.CopyFromScreen({x}, {y}, 0, 0, $b.Size)
$c = [Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() | ? MimeType -eq 'image/jpeg'; $p = New-Object Drawing.Imaging.EncoderParameters 1; $p.Param[0] = New-Object Drawing.Imaging.EncoderParameter ([Drawing.Imaging.Encoder]::Quality), 80L; $m = New-Object IO.MemoryStream; $b.Save($m, $c, $p); [Convert]::ToBase64String($m.ToArray())""")
    print(f"CAPTURA {n}.jpg {r}", flush=True)
print("pantalla", u.GetSystemMetrics(0), u.GetSystemMetrics(1), "explorer:", ps("(Get-Process explorer -ErrorAction Ignore | Measure-Object).Count"), ps("(Get-CimInstance Win32_OperatingSystem).Caption"))
live = []
def phone():
    s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(("127.0.0.2", 7881)); s.listen(4)
    while True:
        c, _ = s.accept(); live.append(c); c.makefile("rb").readline(); c.sendall(b'{"t":"watch","on":false,"apps":[]}\n')
def click(kind, x=-260, y=-60):
    h = u.FindWindowW("SDMBandeja", None); u.SetCursorPos(u.GetSystemMetrics(0) + x, u.GetSystemMetrics(1) + y); u.PostMessageW(h, 0x8000 + 1, 0, kind); return h
def tecla(k): u.keybd_event(k, 0, 0, 0); u.keybd_event(k, 0, 2, 0)
def tema(claro):
    ps(f"$k='HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize'; New-Item $k -Force -ErrorAction Ignore | Out-Null; foreach ($n in 'AppsUseLightTheme','SystemUsesLightTheme') {{ Set-ItemProperty $k $n {int(claro)} -Type DWord }}; Stop-Process -Name explorer -Force; Start-Sleep 5; if (-not (Get-Process explorer -ErrorAction Ignore)) {{ Start-Process explorer }}"); time.sleep(6)
foto("w-inicio"); env = {**os.environ, "SDM_MOVIL": "127.0.0.2"}; tema(False); p = subprocess.Popen([APP], env=env); time.sleep(6); foto("w-aviso")
print(ps("Get-ChildItem 'HKCU:\\Control Panel\\NotifyIconSettings' -ErrorAction Ignore | ForEach-Object { $p = Get-ItemProperty $_.PSPath; $p.ExecutablePath + ' | ' + $p.InitialTooltip; if ($p.ExecutablePath -like '*sdm*') { Set-ItemProperty $_.PSPath IsPromoted 1 -Type DWord } }")); time.sleep(3)
foto("w-esperando", -700, -300, 700, 300); print("ventana:", click(0x205)); time.sleep(1.5); foto("w-menu-esperando", -800, -500, 800, 500); tecla(0x1B); time.sleep(1)
threading.Thread(target=phone, daemon=True).start(); time.sleep(8); foto("w-conectado", -700, -300, 700, 300); click(0x205); time.sleep(1.5); tecla(0x28); time.sleep(0.5); foto("w-menu-conectado", -800, -500, 800, 500)
tecla(0x42); time.sleep(4); foto("w-buscando", -800, -500, 800, 500)  # «Buscar actualizaciones»
tema(True); foto("w-claro", -800, -500, 800, 500); click(0x205); time.sleep(1.5); foto("w-claro-menu", -800, -500, 800, 500); tecla(0x1B)
subprocess.run(["taskkill", "/F", "/IM", "sdm-escritorio.exe"], capture_output=True); os._exit(0)
