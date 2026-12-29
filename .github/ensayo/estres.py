# estres.py <SDM.app> <segundos> <variantes> <programas>: abre SDM con estres.rs dentro y cuenta cuántas veces se queda mudo un camino, y con qué se arregla
import sys, re; from pathlib import Path
__file__ = str(Path("desktop/pruebas/volumen_mac.py").resolve()); exec(compile(Path(__file__).read_text().split("def heard()")[0].replace("app(\"Juego\", \"tono\", \"1000\"); musica(); juego()", 'app("Juego", "tono", "1000"); musica()'), "volumen_mac.py", "exec"), globals())
SEG, VAR, N = int(sys.argv[2]), sys.argv[3], int(sys.argv[4]); permit("kTCCServiceMicrophone", "org.sdm.prueba.otra"); permit("kTCCServiceAudioCapture", "org.sdm.escritorio")
if N > 1: juego()
if N > 2: app("Otra", "tono", "700")()
time.sleep(3); out = Path("/tmp/estres.txt"); ids = ",".join([A, B, "org.sdm.prueba.otra"][:N]); print(sh("sw_vers").stdout)
sh("open", "-n", "--env", f"SDM_STRESS={SEG}:{VAR}:{ids}", str(SDM)); text = lambda: out.read_text() if out.exists() else ""
until(lambda: "FIN" in text(), SEG + 60); l = text().splitlines(); print("líneas", len(l)); print("\n".join(l[:3] + [x for x in l[3:] if "org.sdm" in x][:120]))
bad = [x for x in l if " MUDO " in x or "SIN SONIDO" in x]
for x in bad[:3]:  # qué decía macOS en ese momento
    t = float(x.split()[0]); d = lambda s: time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(s)); r = sh("log", "show", "--start", d(t - 2), "--end", d(t + 1), "--style", "compact", "--predicate", 'process == "coreaudiod" OR (process CONTAINS "sdm" AND subsystem CONTAINS "audio")').stdout.splitlines()
    print("=== macOS alrededor de", x[:60], "hora", d(t), len(r)); print("\n".join(y[:330] for y in r[-170:]))
print("FIN DEL ENSAYO")
