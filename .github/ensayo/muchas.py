# ¿Se queda alguna vez mudo un programa bajado? Se repite lo mismo muchas veces: abrir SDM otra vez, cambiar, ir al máximo y volver, pausa larga, abrir otra vez el programa.
#   muchas.py <SDM.app> <segundos con cada forma de arrancar>
import sys, os; from pathlib import Path; from collections import Counter
__file__ = str(Path("desktop/pruebas/volumen_mac.py").resolve()); src = Path(__file__).read_text().split("extra = []")[0].replace('"SDM_MOVIL=127.0.0.2",', '"SDM_MOVIL=127.0.0.2", "--env", "SDM_AUTO=" + AUTO,'); assert "SDM_AUTO" in src
AUTO = "1"; exec(compile(src, "volumen_mac.py", "exec"), globals()); SEG = float(sys.argv[2]); OIDO = tmp / "Oido.txt"; hist = []; at = 0
def news():
    global at
    with open(OIDO) as f: f.seek(at); t = f.read(); at += t.rfind("\n") + 1; t = t[:t.rfind("\n") + 1]
    hist.extend(tuple(map(float, l.split()[1:4])) for l in t.splitlines() if l.startswith("H ") and len(l.split()) == 4)
def steady(want, limit, since=None):  # 0,3 s seguidos en su sitio
    since = since or time.time(); end = since + limit
    while time.time() < end + 0.5:
        news(); run = 0
        for t, a, b in hist[-int((time.time() - since + 1) * 60):]:
            if t < since: continue
            run = run + 1 if abs(a - want) < 0.06 else 0
            if run >= 15: return round(t - since - 0.3, 2) if t < end else None
        time.sleep(0.04)
def line(since): news(); l = [h for h in hist if h[0] >= since]; return " ".join(f"{sum(x[1] for x in l[i:i+10]) / len(l[i:i+10]):.2f}" for i in range(0, len(l), 10))
n, bad_, slow = Counter(), Counter(), {}
def one(kind, act, want, limit):
    k = f"{kind} (auto {AUTO})"; log0 = LOG.stat().st_size if LOG.exists() else 0; t = time.time(); act(); r = steady(want, limit, time.time()); n[k] += 1
    if r is not None: slow.setdefault(k, []).append(r); return
    bad_[k] += 1; print(f"✗ {k}: no llega a {want} en {limit} s, vez {n[k]}"); time.sleep(5); print("   cada 0,2 s:", line(t)); print("   " + "   ".join(open(LOG, "rb").read()[log0 if log0 < LOG.stat().st_size else -6000:].decode(errors="replace").splitlines(True)[-28:]), flush=True)
    m.volume(A, 1); time.sleep(3); m.volume(A, 0.5); print("   y volviendo a empezar:", steady(0.25, 3), flush=True)
check(sounds(1, 1, 15), "se oyen los dos", heard()); permit("kTCCServiceAudioCapture", "org.sdm.escritorio")
def again(kill):
    global m
    if kill: sh("pkill", "-9", "-x", "SDM"); time.sleep(0.5)
    m.close(); m = Movil()
def restart(): sh("pkill", "-f", "tono 440"); time.sleep(0.4); musica()
for AUTO in ("1", "0") if len(sys.argv) < 4 else sys.argv[3]:
    if "m" in globals(): m.close()
    m = Movil(); until(lambda: A in m.now()); m.volume(A, 0.5); time.sleep(2.5); print("empieza con", AUTO, steady(0.25, 5), flush=True); end = time.time() + SEG; i = 0
    while time.time() < end:
        i += 1
        try:
            one("abrir SDM otra vez" if i % 2 else "SDM se cae y se abre", lambda: again(i % 2 == 0), 0.25, 3)
            one("cambiar", lambda: m.volume(A, 0.8), 0.64, 1.5); one("cambiar", lambda: m.volume(A, 0.5), 0.25, 1.5)
            m.volume(A, 1); time.sleep(3.2); one("al máximo y volver", lambda: m.volume(A, 0.5), 0.25, 2)
            pause(); time.sleep(4.5 + i % 3); one("pausa larga", pause, 0.25, 2)
            one("abrir otra vez el programa", restart, 0.25, 6)
        except Exception as e: print("  excepción", repr(e)); m.close(); m = Movil()
    print(f"-- auto {AUTO}: {i} vueltas", flush=True)
for k in n: s = sorted(slow.get(k, [])); print(f"{k}: {bad_[k]} mal de {n[k]} · tarda {s[len(s) // 2] if s else '-'} s, lo más {s[-3:]}")
m.close(); [sh("pkill", "-x", x) for x in ("sonido", "sdm-escritorio", "SDM")]; print("FIN")
