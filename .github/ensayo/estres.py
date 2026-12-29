# estres.py <SDM.app> <segundos> <empujón: m el programa, c coreaudiod>: ¿algo distingue «callado» de «mudo»?
import sys, re; from pathlib import Path
__file__ = str(Path("desktop/pruebas/volumen_mac.py").resolve()); exec(compile(Path(__file__).read_text().split("def heard()")[0].replace("musica(); juego()\n", "musica()\n"), "volumen_mac.py", "exec"), globals())
SEG, PUSH = int(sys.argv[2]), sys.argv[3]; permit("kTCCServiceAudioCapture", "org.sdm.escritorio"); time.sleep(2); X = Path("/tmp/estres.txt"); text = lambda: X.read_text() if X.exists() else ""
sh("open", "-n", "--env", f"SDM_STRESS={SEG}:{PUSH}:{A}", str(SDM)); end = time.time() + SEG + 90; done, last = 0, time.time()
while time.time() < end and " FIN" not in text():
    time.sleep(0.02); t = text()
    if "con permiso" not in t:
        if time.time() - last > 8: print("otra vez el permiso"); permit("kTCCServiceAudioCapture", "org.sdm.escritorio"); last = time.time()
        continue
    asked = re.findall(r"EMPUJA (\d+)", t)
    if len(asked) > done: done += 1; p = sh("pgrep", "-x", "coreaudiod").stdout.split()[0]; sh("sudo", "bash", "-c", f"kill -STOP {p}; sleep {int(asked[done - 1]) / 1000}; kill -CONT {p}"); Path("/tmp/empujado.txt").write_text(str(done))
print("\n".join(x[:1900] for x in text().splitlines() if "EMPUJA" not in x)); print("FIN DEL ENSAYO"); [sh("pkill", "-x", x) for x in ("sonido", "sdm-escritorio", "SDM")]
