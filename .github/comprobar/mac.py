# Temporal: lo mismo en el Mac.
import ctypes, os, subprocess, time
AQUI = os.path.dirname(os.path.abspath(__file__)); P = os.path.join(AQUI, "..", "..", "desktop", "pruebas", "prueba.py")
src = open(P, encoding="utf-8").read().split('print("— Rapidez")')[0]; exec(compile(src, P, "exec"))
cg = ctypes.CDLL("/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics"); cg.CGEventCreateKeyboardEvent.restype = ctypes.c_void_p; cg.CGEventCreateKeyboardEvent.argtypes = [ctypes.c_void_p, ctypes.c_uint16, ctypes.c_bool]; cg.CGEventPost.argtypes = [ctypes.c_uint32, ctypes.c_void_p]
cg.CGPreflightPostEventAccess.restype = ctypes.c_bool; print("¿puede teclear?", cg.CGPreflightPostEventAccess())
cg.CGEventSourceSecondsSinceLastEventType.restype = ctypes.c_double; cg.CGEventSourceSecondsSinceLastEventType.argtypes = [ctypes.c_int32, ctypes.c_uint32]
def teclea():
    for d in (True, False): cg.CGEventPost(0, cg.CGEventCreateKeyboardEvent(None, 7, d)); time.sleep(.02)
def front(): a = sh("lsappinfo", "front").strip(); return sh("lsappinfo", "info", "-only", "name", a).split("=")[-1].strip().strip('"')
ph.send(t="watch", on=True); names = {a["name"]: a["id"] for a in ph.ask(t="apps")[0]["apps"]}; ED = "Editor de Texto" if "Editor de Texto" in names else "TextEdit"; CA = "Calculadora" if "Calculadora" in names else "Calculator"
open("/tmp/nota.txt", "w").write("hola\n"); cuenta = [0, 0]
def prueba(nombre, quien, pedir, espera=8):
    subprocess.run(["open", "-a", "TextEdit", "/tmp/nota.txt"]); time.sleep(1.2); teclea(); teclea(); time.sleep(.5)
    antes = front(); texto = f"{cg.CGEventSourceSecondsSinceLastEventType(0, 10):.1f} s desde la última tecla"
    t = time.perf_counter(); r = pedir(); fin = time.time() + espera
    while time.time() < fin and front() == antes: time.sleep(.05)
    ms = int((time.perf_counter() - t) * 1000); time.sleep(.5); f = front(); ok = f in quien; cuenta[0] += ok; cuenta[1] += 1
    print(f"  {'DELANTE' if ok else 'detrás '} {nombre} · antes {antes} ({texto}), ahora {f} · {ms} ms · avisos {[x.get('name') for at, x in ph.active if at >= t]} · {r}", flush=True)
def abre(n): return lambda: ph.ask(t="open", app=names[n])[0].get("ok")
for v in range(2):
    prueba("Calculadora", ("Calculadora", "Calculator"), abre(CA)); prueba("Calculadora, ya abierta", ("Calculadora", "Calculator"), abre(CA)); sh("pkill", "-x", "Calculator")
    prueba("Firefox", ("Firefox",), abre("Firefox"), 15); time.sleep(6); prueba("Firefox, ya abierto", ("Firefox",), abre("Firefox")); sh("pkill", "-x", "firefox"); time.sleep(1)
    prueba("carpeta", ("Finder",), lambda: ph.ask(t="folder", path="/Applications")[0].get("ok")); prueba("la misma carpeta", ("Finder",), lambda: ph.ask(t="folder", path="/Applications")[0].get("ok"))
    prueba("web", ("Safari",), lambda: ph.ask(t="url", url="http://127.0.0.2:7880/")[0].get("ok")); prueba("web, ya abierto", ("Safari",), lambda: ph.ask(t="url", url="http://127.0.0.2:7880/otra")[0].get("ok")); sh("pkill", "-x", "Safari")
print(f"== {cuenta[0]} de {cuenta[1]} delante"); os._exit(0)
