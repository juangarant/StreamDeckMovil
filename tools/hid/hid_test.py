#!/usr/bin/env python3
"""Prueba del teclado USB: convierte el móvil (LineageOS, adb root) en teclado + teclas multimedia.

Uso (móvil conectado por cable, «Depuración con root» activada):
    python3 tools/hid/hid_test.py

Qué hace:
 1. Sube al móvil el script hid_setup.sh y las descripciones del teclado.
 2. Lo ejecuta como root: el USB se reengancha (adb se corta un momento).
 3. Sube el volumen una vez (debe salir la barra de volumen) y escribe «sdm» donde tengas el cursor.
"""
import os
import subprocess
import sys
import tempfile
import time

D = "/data/local/tmp/sdm"
HERE = os.path.dirname(os.path.abspath(__file__))

# Teclado estándar (boot keyboard): 8 bytes = modificadores, reservado, 6 teclas.
KBD_DESC = bytes.fromhex(
    "05010906a101050719e029e715002501750195088102950175088103"
    "950575010508190129059102950175039103950675081500256505071900296581 00c0".replace(" ", ""))
# Teclas multimedia (Consumer Control): 2 bytes = código de uso (16 bits, little endian).
MEDIA_DESC = bytes.fromhex("050c0901a1011501 269c021901 2a9c0275109501 8100c0".replace(" ", ""))


def adb(*args, check=True, timeout=60):
    r = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)
    if check and r.returncode != 0:
        sys.exit(f"Falló «adb {' '.join(args)}»: {(r.stderr or r.stdout).strip()}")
    return r.stdout.strip()


def wait_device(seconds=40):
    end = time.time() + seconds
    while time.time() < end:
        if adb("get-state", check=False, timeout=5) == "device":
            return True
        time.sleep(1)
    return False


def main():
    print("1/4 Activando root en adb…")
    adb("root", check=False)
    time.sleep(2)
    if not wait_device():
        sys.exit("El móvil no aparece en adb. Revisa el cable y «Depuración con root».")
    if adb("shell", "id -u") != "0":
        sys.exit("adb no es root: activa «Depuración con root» en Opciones para desarrolladores.")

    print("2/4 Subiendo archivos al móvil…")
    adb("shell", f"mkdir -p {D}")
    keys = {"s": 0x16, "d": 0x07, "m": 0x10}
    files = {"kbd.desc": KBD_DESC, "media.desc": MEDIA_DESC,
             "r8.bin": bytes(8), "r2.bin": bytes(2), "volup.bin": bytes([0xE9, 0])}
    for ch, code in keys.items():
        files[f"k_{ch}.bin"] = bytes([0, 0, code, 0, 0, 0, 0, 0])
    with tempfile.TemporaryDirectory() as tmp:
        for name, data in files.items():
            with open(os.path.join(tmp, name), "wb") as f:
                f.write(data)
            adb("push", os.path.join(tmp, name), f"{D}/{name}")
    adb("push", os.path.join(HERE, "..", "..", "shared", "hid_setup.sh"), f"{D}/hid_setup.sh")

    print("3/4 Activando el teclado USB (adb se cortará un momento)…")
    adb("shell", f"nohup sh {D}/hid_setup.sh > {D}/hid.log 2>&1 &", check=False, timeout=15)
    time.sleep(4)
    if not wait_device():
        sys.exit("adb no ha vuelto. Desconecta y conecta el cable; si sigue sin volver, reinicia el móvil "
                 "(se deshace todo) y pásame el error.")
    time.sleep(1)
    log = adb("shell", f"cat {D}/hid.log", check=False)
    print("   ---- registro del móvil ----")
    print("   " + log.replace("\n", "\n   "))
    if "OK" not in log:
        sys.exit("No se pudo activar. Pásame el registro de arriba.")
    kbd = adb("shell", f"cat {D}/kbd.path", check=False)
    media = adb("shell", f"cat {D}/media.path", check=False)

    print("4/4 Prueba: en 5 segundos subo el volumen y escribo «sdm».")
    print("    Haz clic ahora en un editor de texto (por ejemplo, Text Editor) para que escriba ahí.")
    for i in range(5, 0, -1):
        print(f"    {i}…", flush=True)
        time.sleep(1)
    cmds = [f"cat {D}/volup.bin > {media}", f"cat {D}/r2.bin > {media}"]
    for ch in "sdm":
        cmds += [f"cat {D}/k_{ch}.bin > {kbd}", f"cat {D}/r8.bin > {kbd}"]
    out = adb("shell", "; ".join(cmds), check=False)
    if out:
        print("   " + out)
    print("Hecho. ¿Ha salido la barra de volumen y se ha escrito «sdm»?")


if __name__ == "__main__":
    main()
