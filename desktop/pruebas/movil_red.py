#!/usr/bin/env python3
"""Un móvil simulado al otro lado de una tarjeta de red (de mentira), para probar la app como con el cable.

  sudo python3 movil_red.py <tarjeta> [registro]

El sistema no puede distinguirlo de un aparato de verdad: contesta a ARP y habla TCP lo justo para el puerto
7881 (recibe el saludo de la app, contesta y manda un «ping» cada 5 s). Así macOS aplica también su permiso
de «red local», que no se aplica a las conexiones dentro del mismo Mac.
"""
import fcntl, json, os, select, socket, struct, sys, time

CARD, LOG = sys.argv[1], (sys.argv[2] if len(sys.argv) > 2 else "/dev/stdout")
MAC, IP, PORT = bytes.fromhex("025d4d000001"), socket.inet_aton("192.168.77.1"), 7881


def log(*a):
    with open(LOG, "a") as f: print(time.strftime("%H:%M:%S"), *a, file=f, flush=True)


if sys.platform == "darwin":
    for n in range(64):
        try: fd = os.open(f"/dev/bpf{n}", os.O_RDWR); break
        except OSError: pass
    fcntl.ioctl(fd, 0x8020426C, struct.pack("16s16x", CARD.encode()))  # BIOCSETIF
    for req in (0x80044270, 0x80044275): fcntl.ioctl(fd, req, struct.pack("I", 1))  # BIOCIMMEDIATE, BIOCSHDRCMPLT
    fcntl.ioctl(fd, 0x80044277, struct.pack("I", 0))  # BIOCSSEESENT: no ver lo que manda uno mismo
    SIZE = struct.unpack("I", fcntl.ioctl(fd, 0x40044266, bytes(4)))[0]
    def frames():
        b = os.read(fd, SIZE); i = 0
        while i + 18 <= len(b):
            cap, _, head = struct.unpack_from("IIH", b, i + 8)
            yield b[i + head:i + head + cap]
            i += (head + cap + 3) & ~3
    def out(f): os.write(fd, f)
else:
    sk = socket.socket(socket.AF_PACKET, socket.SOCK_RAW, socket.htons(3)); sk.bind((CARD, 0)); fd = sk.fileno()
    def frames():
        f, a = sk.recvfrom(65535)
        if a[2] != 4: yield f  # 4 = lo que manda uno mismo
    def out(f): sk.send(f)


def total(b):
    b += b"\0" * (len(b) % 2); s = sum(struct.unpack(f"!{len(b) // 2}H", b))
    while s >> 16: s = (s & 0xFFFF) + (s >> 16)
    return ~s & 0xFFFF


class Conn:
    def __init__(self, mac, ip, port, seq):
        self.mac, self.ip, self.port, self.ack, self.seq, self.data, self.hello, self.asked = mac, ip, port, (seq + 1) & 0xFFFFFFFF, 1000, b"", False, 0
        self.send(0x12, options=b"\x02\x04" + struct.pack("!H", 1400)); self.seq += 1
    def send(self, flags, data=b"", options=b""):
        t = struct.pack("!HHIIBBHHH", PORT, self.port, self.seq & 0xFFFFFFFF, self.ack, (5 + len(options) // 4) << 4, flags, 65535, 0, 0) + options
        t = t[:16] + struct.pack("!H", total(IP + self.ip + struct.pack("!BBH", 0, 6, len(t) + len(data)) + t + data)) + t[18:]
        h = struct.pack("!BBHHHBBH4s4s", 0x45, 0, 20 + len(t) + len(data), 0, 0x4000, 64, 6, 0, IP, self.ip); h = h[:10] + struct.pack("!H", total(h)) + h[12:]
        out(self.mac + MAC + b"\x08\0" + h + t + data); self.seq += len(data)
    def json(self, **m): self.send(0x18, (json.dumps(m) + "\n").encode())
    def got(self, d):
        self.data += d
        while b"\n" in self.data:
            l, self.data = self.data.split(b"\n", 1); pong = b'"pong"' in l and self.asked
            log("RECIBE", l.decode(errors="replace")[:300], *([f"{(time.time() - self.asked) * 1000:.1f} ms"] if pong else []))
            if not self.hello: self.hello = True; self.json(t="watch", on=False)


conns, beat = {}, time.time()
log("LISTO", CARD)
while True:
    if select.select([fd], [], [], 1)[0]:
        for f in frames():
            if len(f) < 42: continue
            kind = f[12:14]
            if kind == b"\x08\x06" and f[20:22] == b"\0\1" and f[38:42] == IP:  # ¿quién tiene 192.168.77.1?
                out(f[6:12] + MAC + f[12:20] + b"\0\2" + MAC + IP + f[22:32])
            elif kind == b"\x08\0" and f[23] == 6 and f[30:34] == IP:
                n = (f[14] & 15) * 4; size = struct.unpack("!H", f[16:18])[0]; t = f[14 + n:14 + size]
                sport, dport, seq, ack = struct.unpack("!HHII", t[:12]); flags = t[13]; d = t[(t[12] >> 4) * 4:]; k = (f[26:30], sport); c = conns.get(k)
                if dport != PORT: continue
                if flags & 2: conns[k] = Conn(f[6:12], f[26:30], sport, seq); log("LLAMADA", socket.inet_ntoa(f[26:30]), sport); continue
                if flags & 4: conns.pop(k, None); log("CORTADA", sport); continue
                if not c: continue
                if d and seq == c.ack: c.ack = (c.ack + len(d)) & 0xFFFFFFFF; c.send(0x10); c.got(d)
                if flags & 1: c.ack = (c.ack + 1) & 0xFFFFFFFF; c.send(0x11); conns.pop(k, None); log("COLGADA", sport)
    if time.time() - beat > 5:
        beat = time.time()
        for c in list(conns.values()):
            if c.hello: c.asked = time.time(); c.json(t="ping")
