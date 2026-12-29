# estres.py <SDM.app> <segundos> <empujón: n nada, s el hilo de SDM, m el programa, c coreaudiod, l procesador ocupado>: cuáles de los caminos de estres.rs se quedan mudos, y qué decía macOS
import sys, re, random; from pathlib import Path
__file__ = str(Path("desktop/pruebas/volumen_mac.py").resolve()); exec(compile(Path(__file__).read_text().split("def heard()")[0].replace("musica(); juego()\n", "musica()\n"), "volumen_mac.py", "exec"), globals())
SEG, PUSH = int(sys.argv[2]), sys.argv[3]; permit("kTCCServiceAudioCapture", "org.sdm.escritorio"); time.sleep(3); X = Path("/tmp/estres.txt"); text = lambda: X.read_text() if X.exists() else ""
print(sh("sw_vers").stdout.replace("\n", " "), sh("sysctl", "-n", "hw.ncpu").stdout.strip(), "procesadores")
sh("open", "-n", "--env", f"SDM_STRESS={SEG}:{PUSH}:{A}", str(SDM)); end = time.time() + SEG + 30; mine = []; time.sleep(4)
while time.time() < end and "FIN" not in text():
    if PUSH == "c": time.sleep(2.7); ms = random.choice([20, 60, 150, 400]); p = sh("pgrep", "-x", "coreaudiod").stdout.split()[0]; sh("sudo", "bash", "-c", f"kill -STOP {p}; sleep {ms / 1000}; kill -CONT {p}"); mine.append((time.time(), f"coreaudiod parado {ms} ms"))
    elif PUSH == "l": time.sleep(2); q = [subprocess.Popen(["sudo", "nice", "-n", "-20", "yes"], stdout=subprocess.DEVNULL) for _ in range(8)]; mine.append((time.time(), "8 a tope")); time.sleep(1.5); sh("sudo", "killall", "yes")
    else: time.sleep(1)
l = text().splitlines(); print("\n".join(x[:420] for x in l[:3] + [y for y in l[3:] if "RESUMEN" in y or "MUERE" in y or "REVIVE" in y or "segunda escucha" in y or "ERROR" in y][:140])); dead = []
for x in l:
    if (g := re.search(r"MUERE (.*) ÚLTIMO (\d+\.\d+)", x)) and (not dead or float(g[2]) - dead[-1][0] > 1): dead.append((float(g[2]), g[1]))
print("MUERTES", len(dead), "empujones míos justo antes:", [next((f"{m} hace {t - a:.2f} s" for a, m in reversed(mine) if a - 0.6 <= t), "") for t, _ in dead][:20])
def at(l):
    try: return time.mktime(time.strptime(l[:19], "%Y-%m-%d %H:%M:%S")) + float(l[19:23])
    except ValueError: return 0
d = lambda s: time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(s))
for t, n in dead[:6]:
    r = sh("log", "show", "--start", d(t - 1), "--end", d(t + 2), "--style", "compact", "--predicate", 'process == "coreaudiod" OR process == "kernel" OR process == "sonido" OR (process BEGINSWITH "sdm" AND subsystem BEGINSWITH "com.apple.coreaudio")').stdout.splitlines(); r = [y for y in r if "ExclaveRecording" not in y and "(TCC)" not in y and "xpc:connection" not in y and t - 0.6 <= at(y) <= t + 0.3]
    print(f"=== {n}: {t:.3f} = {d(t)}", len(r)); print("\n".join("LOG " + f"{at(y) - t:+.3f} " + y[24:330] for y in r[:120]))
print("FIN DEL ENSAYO"); [sh("pkill", "-x", x) for x in ("sonido", "sdm-escritorio", "SDM")]
