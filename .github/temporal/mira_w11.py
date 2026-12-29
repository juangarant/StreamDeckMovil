"""Temporal: quién se queda con el teclado al salir la bienvenida, y si los avisos salen de verdad en Windows 11."""
import ctypes, os, shutil, sqlite3, subprocess, sys, threading, time
P = "desktop/pruebas/vista_windows.py"; T = open(P, encoding="utf-8").read(); exec(compile(T.split('print(ps("(Get-CimInstance')[0], P, "exec"))
AHORA, ANTES = [str(Path(a).resolve()) for a in sys.argv[1:3]]; k = ctypes.windll.kernel32; env = {**os.environ, "SDM_MOVIL": "127.0.0.3"}
u.GetForegroundWindow.restype = W.HWND; u.GetClassNameW.argtypes = u.GetWindowTextW.argtypes = [W.HWND, W.LPWSTR, ctypes.c_int]; u.GetWindowThreadProcessId.argtypes = [W.HWND, W.LPDWORD]
k.OpenProcess.restype = W.HANDLE; k.QueryFullProcessImageNameW.argtypes = [W.HANDLE, W.DWORD, W.LPWSTR, W.LPDWORD]; k.CloseHandle.argtypes = [W.HANDLE]
def quien(h):
    if not h: return "nada"
    c, n = ctypes.create_unicode_buffer(200), ctypes.create_unicode_buffer(200); u.GetClassNameW(h, c, 200); u.GetWindowTextW(h, n, 200)
    pid = W.DWORD(); u.GetWindowThreadProcessId(h, ctypes.byref(pid)); p = k.OpenProcess(0x1000, False, pid.value); b = ctypes.create_unicode_buffer(400); l = W.DWORD(400)
    k.QueryFullProcessImageNameW(p, 0, b, ctypes.byref(l)); k.CloseHandle(p); return f"{c.value} «{n.value}» {b.value.split(chr(92))[-1]} ({pid.value}){'' if u.IsWindowVisible(h) else ' no se ve'}"
class Vigila:
    def __init__(s): s.fin = False; s.t0 = time.time(); s.t = threading.Thread(target=s.mira, daemon=True); s.t.start()
    def mira(s):
        antes = -1
        while not s.fin:
            h = u.GetForegroundWindow()
            if h != antes: print(f"    {time.time() - s.t0:6.2f} s  delante: {quien(h)}", flush=True); antes = h
            time.sleep(0.015)
    def para(s): s.fin = True; s.t.join()
cartel = lambda: u.FindWindowW("#32770", "SDM")
def limpia(exe): subprocess.run([exe, "--desinstalar", "--silencio"], timeout=40); subprocess.run(["taskkill", "/F", "/IM", "sdm-escritorio.exe"], capture_output=True); time.sleep(4)
def suelta(exe): subprocess.Popen([exe], env=env)
def escribiendo(exe):
    subprocess.Popen(["notepad"]); until(lambda: "otepad" in quien(u.GetForegroundWindow()), 15); time.sleep(1); [tecla(0x41) for _ in range(3)]; subprocess.Popen([exe], env=env)
def a_mano(exe):
    """Como con un doble clic: la abre el Explorador, que es quien tiene el teclado."""
    for q, up in ((0x5B, 0), (0x52, 0), (0x52, 2), (0x5B, 2)): u.keybd_event(q, 0, up, 0)
    time.sleep(1.5); ps(f"Add-Type -AssemblyName System.Windows.Forms; [Windows.Forms.SendKeys]::SendWait('^a{exe}{{ENTER}}')")
def bienvenida(nombre, exe, como, n=None):
    print(f"— {nombre}", flush=True); v = Vigila(); time.sleep(0.3); como(exe); h = until(cartel, 25); print(f"    {time.time() - v.t0:6.2f} s  sale el cartel: {quien(h)}", flush=True); time.sleep(3)
    f = u.GetForegroundWindow(); print("    =>", "DELANTE" if h and f == h else "DETRÁS de " + quien(f), flush=True)
    if n: foto(n)
    tecla(0x0D); print("    => con Intro", "SE CIERRA" if h and until(lambda: not cartel(), 3) else "NO se cierra", flush=True); h and u.PostMessageW(h, 16, 0, 0); v.para(); subprocess.run(["taskkill", "/F", "/IM", "notepad.exe"], capture_output=True); limpia(exe)
def base(que):
    print(f"— Lo que Windows tiene apuntado ({que}); estado:", (lambda n: (ctypes.windll.shell32.SHQueryUserNotificationState(ctypes.byref(n)), n.value))(ctypes.c_int()))
    try:
        c = Path(os.environ["TEMP"]) / "wpn"; shutil.rmtree(c, True); c.mkdir()
        for f in (Path(os.environ["LOCALAPPDATA"]) / "Microsoft/Windows/Notifications").glob("wpndatabase.db*"): ps(f"Copy-Item '{f}' '{c}'")
        for a, t, p in sqlite3.connect(c / "wpndatabase.db").execute("select h.PrimaryId, n.Type, n.Payload from Notification n join NotificationHandler h on h.RecordId = n.HandlerId order by n.Id desc limit 8"): print("   ", a, t, (p if isinstance(p, str) else bytes(p or b"").decode("utf-8", "replace"))[:260].replace("\n", " "))
    except Exception as e: print("    (no se puede leer:", e, ")")
    print(ps("Get-ChildItem 'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Notifications\\Settings' -ErrorAction Ignore | ForEach-Object { '    ' + $_.PSChildName + ' ' + (($_.Property | ForEach-Object { $_ }) -join ',') }"), flush=True)
def centro(n, espacio=False):
    for q, up in ((0x5B, 0), (0x4E, 0), (0x4E, 2), (0x5B, 2)): u.keybd_event(q, 0, up, 0)
    time.sleep(2.5)
    if espacio: tecla(0x20); time.sleep(1.5)
    foto(n, -620, -760, 620, 760); tecla(0x1B); time.sleep(0.7)
def de_control(n):
    p = subprocess.Popen(["powershell", "-NoProfile", "-Command", "Add-Type -AssemblyName System.Windows.Forms, System.Drawing; $n = New-Object Windows.Forms.NotifyIcon; $n.Icon = [Drawing.SystemIcons]::Information; $n.Visible = $true; $n.ShowBalloonTip(5000, 'Control', 'Aviso de control', 'Info'); $t = Get-Date; while (((Get-Date) - $t).TotalSeconds -lt 8) { [Windows.Forms.Application]::DoEvents(); Start-Sleep -Milliseconds 50 }; $n.Dispose()"])
    time.sleep(5); foto(n, -800, -500, 800, 500); p.wait(); time.sleep(1)
def el_nuestro(n):
    subprocess.run(["taskkill", "/F", "/IM", "sdm-escritorio.exe"], capture_output=True); time.sleep(1); os.environ["SDM_MOVIL"] = "127.0.0.3"; os.startfile(Path(os.environ["APPDATA"]) / r"Microsoft\Windows\Start Menu\Programs\SDM Escritorio.lnk")
    for i in 1, 2: time.sleep(4.3 if i == 1 else 0.5); foto(f"{n}-{i}", -800, -500, 800, 500)
    print("   ", [l for l in (Path(os.environ["LOCALAPPDATA"]) / "SDM/sdm.log").read_text(encoding="utf-8", errors="replace").splitlines() if "viso" in l][-3:])
print(ps("(Get-CimInstance Win32_OperatingSystem).Caption")); tema(False); ps("(New-Object -ComObject Shell.Application).MinimizeAll()"); time.sleep(1)
for q, e in ("antes", ANTES), ("ahora", AHORA):
    bienvenida(q + ": abierta por otro programa", e, suelta, "b-" + q); bienvenida(q + ": mientras se escribe en otro", e, escribiendo); bienvenida(q + ": abierta a mano", e, a_mano, "b-" + q + "-a-mano")
print("— Avisos, con «No molestar» como está"); suelta(AHORA); h = until(cartel, 20); time.sleep(1); h and u.PostMessageW(h, 16, 0, 0); time.sleep(1)
el_nuestro("c-con"); de_control("c-con-control"); centro("c-con-centro"); base("con No molestar")
centro("c-quitado", True); print("— Avisos, sin «No molestar»"); el_nuestro("d-sin"); time.sleep(4); de_control("d-sin-control"); centro("d-sin-centro"); base("sin No molestar"); limpia(AHORA)
os._exit(0)
