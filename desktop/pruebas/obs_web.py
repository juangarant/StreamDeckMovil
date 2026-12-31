#!/usr/bin/env python3
"""Una conexión con un OBS de verdad, para las pruebas: mira cómo está y hace lo que haría a mano quien lo usa."""
import base64, hashlib, json, math, queue, socket, threading, time


class Web:
    def __init__(s, clave="", host="127.0.0.1", wait=15):
        s.wait = wait
        s.s = socket.create_connection((host, 4455), 5); s.s.sendall(b"GET / HTTP/1.1\r\nHost: x\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: AAAAAAAAAAAAAAAAAAAAAA==\r\nSec-WebSocket-Version: 13\r\n\r\n"); s.f = s.s.makefile("rb")
        while s.f.readline().strip(): pass
        s.levels, s.n, s.q = {}, 0, queue.Queue(); a = s.get()["d"].get("authentication"); d = {"rpcVersion": 1, "eventSubscriptions": 1 << 16}
        if a: b = lambda x: base64.b64encode(hashlib.sha256(x.encode()).digest()).decode(); d["authentication"] = b(b(clave + a["salt"]) + a["challenge"])
        s.put({"op": 1, "d": d}); s.get(); s.s.settimeout(None); threading.Thread(target=s.loop, daemon=True).start()
    def put(s, m): b = json.dumps(m).encode(); n = len(b); s.s.sendall(bytes([0x81]) + (bytes([0x80 | n]) if n < 126 else bytes([0xFE]) + n.to_bytes(2, "big")) + b"\0\0\0\0" + b)
    def get(s):
        while True:
            h = s.f.read(2); n = h[1] & 127; n = int.from_bytes(s.f.read(2), "big") if n == 126 else int.from_bytes(s.f.read(8), "big") if n == 127 else n; b = s.f.read(n)
            if h[0] & 15 == 1: return json.loads(b)
    def loop(s):
        try:
            while True:
                m = s.get()
                if m["op"] == 5: [s.levels.update({i["inputName"]: (time.time(), max((c[2] for c in i["inputLevelsMul"]), default=0) / 0.2)}) for i in m["d"]["eventData"].get("inputs", [])]
                elif m["op"] == 7: s.q.put(m["d"])
        except Exception: pass
    def ask(s, t, **d): s.n += 1; s.put({"op": 6, "d": {"requestType": t, "requestId": str(s.n), "requestData": d}}); r = s.q.get(timeout=s.wait); return r.get("responseData") or {} if r["requestStatus"]["result"] else {"error": r["requestStatus"]}
    def gets(s, name): t, v = s.levels.get(name, (0, 0)); return v if time.time() - t < 1 else 0


def level(p, hz, rate):
    """Cuánto suena un tono: 1 si suena tal cual lo tocan los programas de prueba."""
    n = len(p); return math.hypot(sum(x * math.cos(2 * math.pi * hz * i / rate) for i, x in enumerate(p)), sum(x * math.sin(2 * math.pi * hz * i / rate) for i, x in enumerate(p))) * 2 / n / 0.2
def steady(p, hz, rate):
    """Lo mismo en toda una grabación: lo que suena casi todo el rato. Los huecos de una máquina de prueba que no da abasto no cuentan, pero se dicen."""
    n = rate // 10; l = [level(p[i:i + n], hz, rate) for i in range(0, len(p) - n + 1, n)]; m = sorted(l)[len(l) // 2] if l else 0.0; gaps = sum(x < m * 0.7 for x in l[2:-2])
    if m > 0.1 and gaps: print(f"  · grabación con huecos: {gaps} de {len(l)} décimas de segundo ({hz} Hz)", flush=True)
    return m
def near(got, want, room=0.08): return len(got) == 2 and all(isinstance(g, float) and abs(g - x) <= room for g, x in zip(got, want))
