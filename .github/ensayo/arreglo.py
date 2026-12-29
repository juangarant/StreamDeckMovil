# arreglo.py <SDM.app> <segundos> <qué>:   m se atasca el programa · c se atasca coreaudiod · n el Mac muy cargado · g si el repuesto molesta a los demás · q callado mucho rato
import sys, random, re; from pathlib import Path
SEG, WHAT = float(sys.argv[2]), sys.argv[3]; __file__ = str(Path("desktop/pruebas/volumen_mac.py").resolve()); src = Path(__file__).read_text().split("extra = []")[0]
if WHAT == "g": src = src.replace('"SDM_MOVIL=127.0.0.2",', '"SDM_MOVIL=127.0.0.2", "--env", "SDM_CADA=0.5",'); assert "SDM_CADA" in src
exec(compile(src, "volumen_mac.py", "exec"), globals()); OIDO = tmp / "Oido.txt"; hist = []; at = 0
def say(*a, **k): print(*a, flush=True, **k)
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
    say("no baja:", r); permit("kTCCServiceAudioCapture", "org.sdm.escritorio"); time.sleep(1)
check(sounds(0.25, 1, 8), "baja uno", heard()); time.sleep(3); say("gasto sonando:", used(6)); end = time.time() + SEG; t0 = time.time()
if WHAT in ("m", "c"):
    cuts, other, peaks, rare = [], [], [], 0; p = sh("pgrep", "-x", "coreaudiod").stdout.split()[0]
    while time.time() < end:
        ms = random.choice([20, 40, 80, 120, 180]); n = log("; arreglado")
        if WHAT == "m": sh("pkill", "-STOP", "-f", "tono 440"); time.sleep(ms / 1000); sh("pkill", "-CONT", "-f", "tono 440")
        else: sh("sudo", "bash", "-c", f"kill -STOP {p}; sleep {ms / 1000}; kill -CONT {p}")
        t = time.time(); time.sleep(3); l = news(t); k = log("; arreglado") - n; a, b = sum(x[1] < 0.1 for x in l) * 0.02, sum(x[2] < 0.5 for x in l) * 0.02; cuts.append((a, k)); other.append(b); peaks.append(max([x[1] for x in l] or [0]))
        odd = [x for x in l if x[0] > t + 1.2 and not 0.2 < x[1] < 0.3]; rare += len(odd) > 4
        if a > 0.7 or peaks[-1] > 0.35 or len(odd) > 4: say(f"  {time.time() - t0:.0f} s, atasco de {ms} ms: callado {a:.2f} s (el otro {b:.2f}), arreglado {k}, raros {len(odd)}, lo más alto {peaks[-1]}:", " ".join(f"{x[1]:.2f}" for x in l[::2]))
    say("RESUMEN callado cuando macOS lo había cortado:", spread([a for a, k in cuts if k])); say("RESUMEN callado cuando no:", spread([a for a, k in cuts if not k])); say("RESUMEN el otro programa:", spread(other)); say("RESUMEN sin quedarse bien:", rare, "· lo más alto:", max(peaks), "· atascos", len(cuts), "· cortes arreglados", log("; arreglado"), "· repuestos", log("ensayo: repuesto"))
if WHAT == "p":  # el camino, estropeado a propósito de cuatro maneras
    took = {}
    while time.time() < end:
        for k, name in {1: "a trozos sueltos", 2: "le falta el 70 %", 3: "le falta el 15 %", 4: "mudo"}.items():
            time.sleep(random.choice([1.0, 2.0, 3.0])); n = log("; arreglado"); t = time.time(); Path("/tmp/roto.x").write_text(str(k)); Path("/tmp/roto.x").rename("/tmp/roto"); ok = until(lambda: log("; arreglado") > n, 8); d = time.time() - t; time.sleep(0.5); l = news(t + d + 0.1)
            took.setdefault(name, []).append(d if ok else 99)
            if not ok or d > 1 or max(x[1] for x in l) > 0.35 or min(x[1] for x in l) < 0.2: say(f"  {time.time() - t0:.0f} s {name}: {d:.2f} s", " ".join(f"{x[1]:.2f}" for x in l[:30])); Path("/tmp/roto").write_text("0")
    for k, v in took.items(): say("RESUMEN", k + ": arreglado en", spread(v))
if WHAT == "r":  # los dos tonos se callan y vuelven a la vez: uno pasa por SDM y el otro no
    late, clip, on = [], 0, True
    while time.time() < end:
        t = time.time(); sh("pkill", "-USR2", "-f", "tono "); on = not on; time.sleep(random.choice([0.4, 0.5, 0.8, 1.5, 2.5, 4]))
        if on:
            l = news(t - 0.05); a = next((x[0] for x in l if x[1] > 0.15), None); b = next((x[0] for x in l if x[2] > 0.6), None); late += [a - b] if a and b else []; holes = sum(x[1] < 0.1 for x in l if a and a + 0.03 < x[0] < l[-1][0] - 0.05) * 0.02
            if not a or not b or a - b > 0.12 or holes > 0.04 or max(x[1] for x in l) > 0.35: clip += 1; say(f"  {time.time() - t0:.0f} s: tarda {a and b and a - b}, huecos {holes:.2f}", " ".join(f"{x[1]:.2f}/{x[2]:.2f}" for x in l[:60]))
    say("RESUMEN tarda en empezar, respecto al otro:", spread(late), "· raros", clip, "· repuestos", log("ensayo: repuesto"), "· arreglados", log("; arreglado")); say("gasto:", used(5))
if WHAT == "n":  # el Mac muy cargado, sin tocar nada más
    hogs = [subprocess.Popen(["bash", "-c", "while :; do for i in 1 2 3 4 5 6; do :; done; done"]) for _ in range(9)] + [subprocess.Popen(["bash", "-c", "while :; do dd if=/dev/zero of=/dev/null bs=64m count=20 2>/dev/null; done"]) for _ in range(3)]
    while time.time() < end: time.sleep(5); news(t0)
    l = news(t0); [h.kill() for h in hogs]; runs, k = [], 0
    for x in l + [(0, 1, 1)]:
        if x[1] < 0.1: k += 1
        else: runs += [k * 0.02] if k else []; k = 0
    say("RESUMEN muy cargado: silencios", spread(runs), "· el otro, cortes de 20 ms", sum(x[2] < 0.5 for x in l), "· raros", sum(not 0.2 < x[1] < 0.3 for x in l), "de", len(l), "· lo más alto", max(x[1] for x in l), "· cortes arreglados", log("; arreglado"), "· repuestos", log("ensayo: repuesto")); time.sleep(3); say("al final", sounds(0.25, 1), heard())
if WHAT == "g":  # ¿se nota en otro programa cuando se hace un repuesto? Sonando (no se hacen), callado (uno por segundo), y otra vez
    for turn in range(4):
        t = time.time(); time.sleep(SEG / 8); l = news(t); bad1 = [x for x in l if x[2] < 0.95]; say(f"RESUMEN sin repuestos: {len(bad1)} trozos mal de {len(l)}, lo más bajo {min(x[2] for x in l)}")
        hush(); time.sleep(0.5); t = time.time(); time.sleep(SEG / 8); l = news(t); made = [float(x) for x in re.findall(r"a las ([\d.]+)", LOG.read_text(errors="replace"))]; made = [x for x in made if x > t]; bad2 = [x for x in l if x[2] < 0.95]
        say(f"RESUMEN con {len(made)} repuestos: {len(bad2)} trozos mal de {len(l)}, lo más bajo {min(x[2] for x in l)}; al lado de uno, {sum(any(-0.15 < x[0] - y < 0.3 for y in made) for x in bad2)}", [(round(x[0] - min(made, key=lambda y: abs(y - x[0])), 2), x[2]) for x in bad2][:12] if made else ""); hush(); time.sleep(1.5)
if WHAT == "q":
    n = log("ensayo: repuesto"); hush(); time.sleep(25); say("gasto callado, en marcha:", used(20)); say("gasto callado, en marcha:", used(20)); say("RESUMEN repuestos en", round(time.time() - t0), "s:", log("ensayo: repuesto") - n)
    t = hush(); check(sounds(0.25, 1), "vuelve", heard()); time.sleep(1); l = news(t); say("RESUMEN callado al volver:", sum(x[1] < 0.1 for x in l) * 0.02, "lo más alto", max(x[1] for x in l)); time.sleep(3); say("gasto sonando otra vez:", used(10))
    late = []
    while time.time() < end: hush(); time.sleep(random.choice([1, 3, 6, 11, 14])); t = hush(); time.sleep(2); l = news(t); late.append(sum(x[1] < 0.1 for x in l) * 0.02); check(max(x[1] for x in l) < 0.35, "sin oírse de golpe", max(x[1] for x in l))
    say("RESUMEN vuelve tras el silencio:", spread(late), "· arreglados", log("; arreglado"))
say("apuntado:", *[l.strip() for l in LOG.read_text(errors="replace").splitlines() if "volumen" in l or "ensayo" in l][:8], sep="\n   "); m.close(); [sh("pkill", "-x", x) for x in ("sonido", "sdm-escritorio", "SDM")]; say("FIN DEL ENSAYO")
