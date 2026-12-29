# estres.py <SDM.app> <segundos> <empujón: m el programa, c coreaudiod>: qué remedio de estres.rs devuelve el sonido
import sys, re, random; from pathlib import Path
__file__ = str(Path("desktop/pruebas/volumen_mac.py").resolve()); exec(compile(Path(__file__).read_text().split("def heard()")[0].replace("musica(); juego()\n", "musica()\n"), "volumen_mac.py", "exec"), globals())
SEG, PUSH = int(sys.argv[2]), sys.argv[3]; permit("kTCCServiceAudioCapture", "org.sdm.escritorio"); time.sleep(3); X = Path("/tmp/estres.txt"); text = lambda: X.read_text() if X.exists() else ""
sh("open", "-n", "--env", f"SDM_STRESS={SEG}:{PUSH}:{A}", str(SDM)); end = time.time() + SEG + 30; time.sleep(5)
while time.time() < end and "FIN" not in text():
    if PUSH == "c": time.sleep(5); p = sh("pgrep", "-x", "coreaudiod").stdout.split()[0]; sh("sudo", "bash", "-c", f"kill -STOP {p}; sleep {random.choice([0.02, 0.06, 0.15])}; kill -CONT {p}")
    else: time.sleep(1)
l = text().splitlines(); print("\n".join(x[:300] for x in l[:260])); print("\n".join(x for x in l[260:] if "RESUMEN" in x or "alguno no" in x or "FIN" in x or "ERROR" in x)); print("FIN DEL ENSAYO"); [sh("pkill", "-x", x) for x in ("sonido", "sdm-escritorio", "SDM")]
