# estres.py <SDM.app> <segundos> <cuántos programas> <segunda escucha 0|1>: SDM entero, matarlo y abrirlo cada pocos segundos; si un camino se queda mudo, lo apunta él (estres.rs)
import sys, random; from pathlib import Path
__file__ = str(Path("desktop/pruebas/volumen_mac.py").resolve()); src = Path(__file__).read_text().split("extra = []")[0].replace('musica(); juego()\n', 'musica()\n').replace('"SDM_MOVIL=127.0.0.2",', '"SDM_MOVIL=127.0.0.2", "--env", "SDM_DOS=" + DOS,'); assert "SDM_DOS" in src
SEG, N, DOS = int(sys.argv[2]), int(sys.argv[3]), sys.argv[4]; exec(compile(src, "volumen_mac.py", "exec"), globals()); permit("kTCCServiceMicrophone", "org.sdm.prueba.otra"); permit("kTCCServiceAudioCapture", "org.sdm.escritorio"); ids = [A, B, "org.sdm.prueba.otra"][:N]
if N > 1: juego()
if N > 2: app("Otra", "tono", "700")()
time.sleep(3); X = Path("/tmp/estres.txt"); text = lambda: X.read_text() if X.exists() else ""
print(sh("sw_vers").stdout.replace("\n", " ")); m = Movil(); until(lambda: all(i in m.now() for i in ids)); [m.volume(i, 0.5) for i in ids]; V = LOG.parent / "volumenes.json"; until(V.exists, 8); time.sleep(1); print(heard(), V.exists() and V.read_text(), flush=True)
def macos(a, b, tag):
    d = lambda s: time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(s)); r = sh("log", "show", "--start", d(a), "--end", d(b + 1), "--style", "compact", "--predicate", 'process == "coreaudiod" OR (process == "SDM" AND subsystem == "com.apple.coreaudio")').stdout.splitlines()
    def at(l):
        try: return time.mktime(time.strptime(l[:19], "%Y-%m-%d %H:%M:%S")) + float(l[19:23])
        except ValueError: return 0
    r = [l for l in r if "ExclaveRecording" not in l and a <= at(l) <= b]
    for l in r: print("LOG", tag, l[11:300])
end = time.time() + SEG; n = 0; bad_ = []; good = None; import collections; from itertools import cycle; done, fail = collections.Counter(), collections.Counter()
if len(sys.argv) > 5: [subprocess.Popen(["yes"], stdout=subprocess.DEVNULL) for _ in range(int(sys.argv[5]))]  # con el procesador ocupado
def steady(): return until(lambda: (h := heard()) and abs(h[0] - 0.25) < 0.03, 4)
for way in cycle(["reabrir", "pausa larga", "reabrir", "pausa corta"]):
    if time.time() > end: break
    n += 1; kill = n % 3; s0 = len(text()); t0 = time.time()
    if way == "reabrir": sh("pkill", "-f", "tono 440"); time.sleep(0.4); musica()
    else: pause(); time.sleep(4 if way == "pausa larga" else random.choice([0.2, 0.6, 1.2])); pause()
    ok = steady(); time.sleep(random.choice([0, 0.5, 1.5]))
    if kill: sh("pkill", "-9", "-x", "SDM|sdm-escritorio")
    else: sh("pkill", "-x", "SDM|sdm-escritorio")
    m.c.close(); time.sleep(random.choice([0.5, 1, 2])); t1 = time.time()
    try: m = Movil()
    except Exception as e: print("no arranca", repr(e)); continue
    time.sleep(1.8); t = text()[s0:]; k = way + (" -9" if kill else ""); done[k] += 1
    if "MUDO" in t: until(lambda: text()[s0:].count("FIN DEL EXAMEN") == text()[s0:].count("MUDO"), 8); time.sleep(0.3); t = text()[s0:]; fail[k] += 1; print(f"### vez {n} ({k}) antes {ok} SDM abierto en {t1:.3f}\n{t}", flush=True); bad_.append((float(next(l for l in t.splitlines() if "MUDO" in l).split()[0]) - 1.6, float(next(l for l in t.splitlines() if "MUDO" in l).split()[0]), n))
    elif "de verdad" not in t: print("vez", n, "sin camino:", t.strip()[-300:], heard())
    elif n > 6 and not good: good = (t1, time.time())
print({k: f"{fail[k]} de {v}" for k, v in done.items()})
print("VUELTAS", n, "MUDOS", len(bad_), [b[2] for b in bad_], flush=True); m.c.close()
if bad_: [macos(a, b, f"MAL{k}") for a, b, k in bad_[:3]]; macos(good[0], good[1], "BIEN")
print("FIN DEL ENSAYO")
