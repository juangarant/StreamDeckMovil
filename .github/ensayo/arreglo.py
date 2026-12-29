# arreglo.py <SDM.app> <segundos> <qué>:   m se atasca el programa · c se atasca coreaudiod · r suena a ratos · q callado mucho rato
import sys, random; from pathlib import Path
__file__ = str(Path("desktop/pruebas/volumen_mac.py").resolve()); exec(compile(Path(__file__).read_text().split("extra = []")[0], "volumen_mac.py", "exec"), globals()); SEG, WHAT = float(sys.argv[2]), sys.argv[3]; OIDO = tmp / "Oido.txt"; hist = []; at = 0
def news(since):
    global at
    with open(OIDO) as f: f.seek(at); t = f.read(); at += t.rfind("\n") + 1; t = t[:t.rfind("\n") + 1]
    hist.extend(tuple(map(float, l.split()[1:4])) for l in t.splitlines() if l.startswith("H ") and len(l.split()) == 4); return [h for h in hist if h[0] >= since]
def used(secs):
    l = [x.rsplit(None, 1) for x in sh("bash", "-c", f"top -l 2 -s {secs} -stats command,cpu | grep '^SDM \\|^coreaudiod '").stdout.splitlines()]; l = l[len(l) // 2:]; return " · ".join(f"{a.strip()} {b} %" for a, b in l)
def log(what): return LOG.read_text(errors="replace").count(what) if LOG.exists() else 0
def spread(l): s = sorted(l); return f"{len(s)} veces, normal {s[len(s) // 2]:.2f}, lo peor {[round(x, 2) for x in s[-6:]]}" if s else "nada"
check(sounds(1, 1, 15), "se oyen los dos", heard()); permit("kTCCServiceAudioCapture", "org.sdm.escritorio")
m = Movil(); until(lambda: A in m.now())
for _ in range(6):
    r = m.volume(A, 0.5)
    if r.get("ok"): break
    print("no baja:", r); permit("kTCCServiceAudioCapture", "org.sdm.escritorio"); time.sleep(1)
check(sounds(0.25, 1, 8), "baja uno", heard()); time.sleep(3); print("gasto sonando:", used(6)); end = time.time() + SEG; t0 = time.time()
if WHAT in ("m", "c"):
    cuts, other, peaks, dead = [], [], [], 0; p = sh("pgrep", "-x", "coreaudiod").stdout.split()[0]
    while time.time() < end:
        ms = random.choice([40, 80, 120, 180, 250]); n = log("; arreglado")
        if WHAT == "m": sh("pkill", "-STOP", "-f", "tono 440"); time.sleep(ms / 1000); sh("pkill", "-CONT", "-f", "tono 440")
        else: sh("sudo", "bash", "-c", f"kill -STOP {p}; sleep {ms / 1000}; kill -CONT {p}")
        t = time.time(); time.sleep(random.choice([2.0, 2.0, 2.6, 0.7])); l = news(t); k = log("; arreglado") - n; dead += k > 0; a, b = sum(x[1] < 0.1 for x in l) * 0.02, sum(x[2] < 0.5 for x in l) * 0.02; cuts.append((a, k)); other.append(b); peaks.append(max([x[1] for x in l] or [0]))
        if a > 0.7 or peaks[-1] > 0.35: print(f"  {time.time() - t0:.0f} s, atasco de {ms} ms: callado {a:.2f} s (el otro {b:.2f}), arreglado {k}, lo más alto {peaks[-1]}:", " ".join(f"{x[1]:.2f}" for x in l[::2]))
    print("RESUMEN callado cuando macOS lo había cortado:", spread([a for a, k in cuts if k])); print("RESUMEN callado cuando no:", spread([a for a, k in cuts if not k])); print("RESUMEN el otro programa:", spread(other)); print("RESUMEN lo más alto:", max(peaks), "· atascos", len(cuts), "· cortes arreglados", log("; arreglado"), "· repuestos", log("ensayo: repuesto"))
if WHAT == "r":  # los dos tonos se callan y vuelven a la vez: uno pasa por SDM y el otro no
    late, clip, on = [], 0, True
    while time.time() < end:
        t = time.time(); sh("pkill", "-USR2", "-f", "tono "); on = not on; time.sleep(random.choice([0.25, 0.5, 0.8, 1.5, 2.5, 4]))
        if on:
            l = news(t - 0.05); a = next((x[0] for x in l if x[1] > 0.15), None); b = next((x[0] for x in l if x[2] > 0.6), None)
            if a and b: late.append(a - b)
            else: clip += 1; print("  no se oye", len(l), a, b)
            if a and b and a - b > 0.12: print(f"  {time.time() - t0:.0f} s: tarda {a - b:.2f}", " ".join(f"{x[1]:.2f}/{x[2]:.2f}" for x in l[:40]))
            if max(x[1] for x in l) > 0.35: print("  DE GOLPE", max(x[1] for x in l))
    print("RESUMEN tarda en empezar, respecto al otro:", spread(late), "· no oídos", clip, "· repuestos", log("ensayo: repuesto"), "· arreglados", log("; arreglado"))
if WHAT == "q":
    n = log("ensayo: repuesto"); hush(); time.sleep(12); print("gasto callado, en marcha:", used(20)); print("gasto callado, en marcha:", used(20)); print("RESUMEN repuestos en", round(time.time() - t0), "s:", log("ensayo: repuesto") - n); l = news(t0); print("RESUMEN el otro programa, cortes de 20 ms:", sum(x[2] < 0.5 for x in l), "de", len(l))
    t = hush(); check(sounds(0.25, 1), "vuelve", heard()); time.sleep(1); l = news(t); print("RESUMEN callado al volver:", sum(x[1] < 0.1 for x in l) * 0.02, "lo más alto", max(x[1] for x in l)); time.sleep(3); print("gasto sonando otra vez:", used(6))
    while time.time() < end: hush(); time.sleep(random.choice([5, 11, 17])); t = hush(); time.sleep(2); l = news(t); print(f"  vuelve tras el silencio: callado {sum(x[1] < 0.1 for x in l) * 0.02:.2f} s, lo más alto {max(x[1] for x in l)}")
print("apuntado:", *[l.strip() for l in LOG.read_text(errors="replace").splitlines() if "volumen" in l or "ensayo" in l][:12], sep="\n   "); m.close(); [sh("pkill", "-x", x) for x in ("sonido", "sdm-escritorio", "SDM")]; print("FIN DEL ENSAYO")
