"""¿Se ve el icono de SDM en la barra de menús del Mac, y en color? Lo mira en una foto de la pantalla, que deja en el registro."""
import base64, struct, subprocess, zlib
from pathlib import Path

TECLAS = [(255, 77, 77), (139, 92, 246), (59, 130, 246), (20, 184, 166), (245, 158, 11), (34, 197, 94)]


def filas(png, n):
    """Las «n» primeras filas de un PNG, en RGB (sin más herramientas que las de Python)."""
    i, datos = 8, b""
    while i < len(png):
        largo, tipo = struct.unpack(">I4s", png[i:i + 8]); d = png[i + 8:i + 8 + largo]; i += 12 + largo
        if tipo == b"IHDR": ancho, alto, bits, clase = struct.unpack(">IIBB", d[:10])
        elif tipo == b"IDAT": datos += d
    b, c = bits // 8, {2: 3, 6: 4}[clase]; salto = b * c; fila = ancho * salto; n = min(n, alto)
    crudo = zlib.decompressobj().decompress(datos, (fila + 1) * n); antes, out = bytearray(fila), []
    for y in range(n):
        filtro, r = crudo[y * (fila + 1)], bytearray(crudo[y * (fila + 1) + 1:(y + 1) * (fila + 1)])
        if filtro:
            for x in range(fila):
                izq, arr, esq = (r[x - salto], antes[x], antes[x - salto]) if x >= salto else (0, antes[x], 0)
                if filtro == 4:
                    pi, pa, pe = abs(arr - esq), abs(izq - esq), abs(izq + arr - 2 * esq); p = izq if pi <= pa and pi <= pe else arr if pa <= pe else esq
                else: p = (0, izq, arr, (izq + arr) // 2)[filtro]
                r[x] = (r[x] + p) & 255
        out.append(bytes(v for x in range(ancho) for v in r[x * salto:x * salto + 3 * b:b])); antes = r
    return ancho, out


def escribe(ancho, rgb):
    trozo = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    return b"\x89PNG\r\n\x1a\n" + trozo(b"IHDR", struct.pack(">IIBBBBB", ancho, len(rgb), 8, 2, 0, 0, 0)) + trozo(b"IDAT", zlib.compress(b"".join(b"\0" + r for r in rgb), 9)) + trozo(b"IEND", b"")


def icono(nombre):
    """True si las seis teclas de colores están juntas arriba del todo; False si no; None si macOS no deja hacer la foto."""
    f = Path(nombre + ".png"); f.unlink(missing_ok=True)
    subprocess.run(["screencapture", "-x", str(f)], capture_output=True)
    if not f.exists(): return None
    ancho, rgb = filas(f.read_bytes(), 60); cerca = [set() for _ in TECLAS]
    for r in rgb:
        for x in range(ancho):
            p = r[x * 3:x * 3 + 3]
            if max(p) - min(p) > 70:
                for i, t in enumerate(TECLAS):
                    if max(abs(a - b) for a, b in zip(p, t)) < 45: cerca[i].add(x)
    desde = max(0, ancho - 900); print(f"CAPTURA {nombre}.png {base64.b64encode(escribe(ancho - desde, [r[desde * 3:] for r in rgb])).decode()}", flush=True)
    return any(all(any(x <= z < x + 36 for z in c) for c in cerca) for x in cerca[0])
