"""Temporal: la bienvenida de antes y la de ahora, en las mismas situaciones."""
import sys
P = "desktop/pruebas/vista_windows.py"; T = open(P, encoding="utf-8").read(); exec(compile(T.split('print(ps("(Get-CimInstance')[0], P, "exec"))
AHORA, ANTES = [str(Path(a).resolve()) for a in sys.argv[1:3]]; env = {**os.environ, "SDM_MOVIL": "127.0.0.3"}; cartel = lambda: u.FindWindowW("#32770", "SDM"); R = {}
quien = lambda h: f"{clase(h)} «{titulo(h)}»" if h else "nada"
class Vigila:
    def __init__(s): s.fin = False; s.t0 = time.time(); s.t = threading.Thread(target=s.mira, daemon=True); s.t.start()
    def mira(s):
        antes = -1
        while not s.fin:
            h = u.GetForegroundWindow()
            if h != antes: print(f"    {time.time() - s.t0:6.2f} s  delante: {quien(h)}", flush=True); antes = h
            time.sleep(0.015)
    def para(s): s.fin = True; s.t.join()
def limpia(exe): subprocess.run([exe, "--desinstalar", "--silencio"], timeout=40); subprocess.run(["taskkill", "/F", "/IM", "sdm-escritorio.exe"], capture_output=True); time.sleep(2)
def escribiendo(exe):
    subprocess.Popen(["notepad"]); until(lambda: "otepad" in quien(u.GetForegroundWindow()), 15); time.sleep(1); [tecla(0x41) for _ in range(3)]; subprocess.Popen([exe], env=env)
def con_buscar(exe):
    ps("Stop-Process -Name explorer -Force; Start-Sleep 5; if (-not (Get-Process explorer -ErrorAction Ignore)) { Start-Process explorer }"); time.sleep(6); tecla(0x1B); subprocess.Popen([exe], env=env)
def bienvenida(nombre, exe, como):
    print(f"— {nombre}", flush=True); v = Vigila(); time.sleep(0.3); como(exe); h = until(cartel, 25); a = time.time(); ok = h and until(lambda: u.GetForegroundWindow() == h, 5); print(f"    {time.time() - v.t0:6.2f} s  sale el cartel; delante: {bool(ok)}, en {time.time() - a:.2f} s", flush=True); time.sleep(1.5)
    f = u.GetForegroundWindow(); tecla(0x0D); c = h and until(lambda: not cartel(), 3); r = f"{'delante' if f == h else 'DETRÁS de ' + quien(f)}, {'con' if c else 'SIN'} el teclado"; print("    =>", r, flush=True); R.setdefault(nombre, []).append(r)
    h and u.PostMessageW(h, 16, 0, 0); v.para(); subprocess.run(["taskkill", "/F", "/IM", "notepad.exe"], capture_output=True); w = u.FindWindowW("CabinetWClass", None); w and u.PostMessageW(w, 16, 0, 0); limpia(exe)
print(ps("(Get-CimInstance Win32_OperatingSystem).Caption")); threading.Thread(target=ajenas, daemon=True).start(); tema(False)
for _ in 1, 2:
    for n, como in ("desde el Explorador", a_mano), ("otro programa, mientras se escribe", escribiendo):
        for q, e in ("antes", ANTES), ("ahora", AHORA): bienvenida(f"{n}: {q}", e, como)
for q, e in ("antes", ANTES), ("ahora", AHORA): bienvenida(f"otro programa, con «Buscar» delante: {q}", e, con_buscar)
print("\nRESUMEN"); [print(f"  {n:55} {r}") for n, r in R.items()]; sys.stdout.flush(); os._exit(0)
