#!/usr/bin/env python3
"""Prueba de latencia de StreamDeckMovil (fase 0).

1. Mide el ida y vuelta del canal USB (ADB) entre el móvil y el ordenador.
2. Muestra cada toque de la pantalla en cuanto llega al ordenador.

Uso: python3 latency_test.py   (con el móvil enchufado y la depuración USB activada)
"""
import statistics
import subprocess
import sys
import time


def rtt_test(n=300):
    p = subprocess.Popen(["adb", "shell"], stdin=subprocess.PIPE,
                         stdout=subprocess.PIPE, text=True, bufsize=1)
    p.stdin.write("echo listo\n")
    p.stdin.flush()
    p.stdout.readline()
    times = []
    for i in range(n):
        t0 = time.perf_counter()
        p.stdin.write(f"echo {i}\n")
        p.stdin.flush()
        p.stdout.readline()
        times.append((time.perf_counter() - t0) * 1000)
    p.stdin.write("exit\n")
    p.stdin.flush()
    p.wait(timeout=5)
    times.sort()
    med = statistics.median(times)
    p95 = times[int(len(times) * 0.95)]
    print(f"Canal USB (ida y vuelta, {n} pruebas): mediana {med:.2f} ms · "
          f"p95 {p95:.2f} ms · máximo {times[-1]:.2f} ms")
    print(f"→ Solo ida, aproximadamente: {med / 2:.2f} ms\n")


def watch_touches():
    print("Toca la pantalla del móvil (Ctrl+C para terminar).")
    print("Cada toque debería aparecer aquí al instante.\n")
    # stdin=DEVNULL evita que adb deje la terminal en modo "crudo" (líneas en escalera).
    p = subprocess.Popen(["adb", "shell", "-tt", "getevent", "-l"],
                         stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                         text=True, bufsize=1)
    count, last = 0, None
    try:
        for line in p.stdout:
            # Protocolo multitáctil: un dedo nuevo trae un TRACKING_ID distinto de ffffffff.
            if "ABS_MT_TRACKING_ID" in line and "ffffffff" not in line:
                count += 1
                now = time.perf_counter()
                gap = f" ({(now - last) * 1000:.0f} ms desde el anterior)" if last else ""
                print(f"Toque {count}{gap}", flush=True)
                last = now
    except KeyboardInterrupt:
        pass
    finally:
        p.terminate()
        print(f"\nTotal: {count} toques.")


if __name__ == "__main__":
    if subprocess.run(["adb", "get-state"], capture_output=True, text=True).stdout.strip() != "device":
        sys.exit("No veo el móvil: comprueba el cable y que la depuración USB esté activada.")
    rtt_test()
    watch_touches()
