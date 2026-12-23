#!/bin/bash
# ¿Reconoce la app la red del cable, y solo esa? Con tarjetas de red simuladas (Linux y macOS).
set -u
APP=$1; bad=0
ver() { got=$("$APP" --red | head -1); if [ "$got" = "$2" ]; then echo "  ✓ $1  [$got]"; else echo "  ✗ $1: sale «$got», se esperaba «$2»"; bad=1; fi; }
SI="cable: Some(192.168.77.2)"; NO="cable: None"
ver "sin móvil" "$NO"
if [ "$(uname)" = Darwin ]; then
  sudo ifconfig feth0 create; sudo ifconfig feth1 create; sudo ifconfig feth0 peer feth1; sudo ifconfig feth1 up
  sudo ifconfig feth0 ether 02:5d:4d:00:00:02; sudo ifconfig feth0 inet 192.168.77.2/24 up; sleep 1
  ver "con el móvil" "$SI"
  sudo ifconfig feth0 ether 02:5d:4d:00:00:09; sleep 1; ver "otra red con la misma dirección (no es el móvil)" "$NO"
  sudo ifconfig feth0 ether 02:5d:4d:00:00:02; sudo ifconfig feth0 inet 192.168.77.2/24 delete; sudo ifconfig feth0 inet 10.9.9.2/24; sleep 1
  ver "la tarjeta del móvil sin su dirección" "$NO"; sudo ifconfig feth0 destroy; sudo ifconfig feth1 destroy
else
  # La dirección física, ya al crear la tarjeta: si se pone después, Ubuntu (udev) puede cambiarla por otra un instante más tarde.
  sudo ip netns add movil; sudo ip link add sdm0 address 02:5d:4d:00:00:02 type veth peer name sdm1 netns movil
  sudo ip addr add 192.168.77.2/24 dev sdm0; sudo ip link set sdm0 up
  sudo ip netns exec movil ip addr add 192.168.77.1/24 dev sdm1; sudo ip netns exec movil ip link set sdm1 up; sleep 1
  ver "con el móvil" "$SI"
  # De verdad: conecta con quien esté en 192.168.77.1:7881 y solo si es por esa tarjeta.
  cat > /tmp/movil.py <<'PY'
import socket
s=socket.socket(); s.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1); s.bind(("192.168.77.1",7881)); s.listen(5)
while True:
    c,_=s.accept(); f=c.makefile("rb"); print("SALUDO",f.readline()[:40],flush=True); c.sendall(b'{"t":"watch","on":false}\n')
PY
  sudo ip netns exec movil python3 /tmp/movil.py > /tmp/movil.log & sleep 1
  H=$(mktemp -d); HOME=$H "$APP" & sleep 5; grep -q "Conectado con el móvil" "$H/.local/share/sdm/sdm.log" && echo "  ✓ conecta por el cable" || { echo "  ✗ no conecta por el cable"; cat "$H/.local/share/sdm/sdm.log"; bad=1; }
  pkill -x sdm-escritorio; sleep 1; n=$(grep -c SALUDO /tmp/movil.log)
  sudo ip link set sdm0 address 02:5d:4d:00:00:09; sleep 1; ver "otra red con la misma dirección (no es el móvil)" "$NO"
  HOME=$H "$H/.local/bin/sdm-escritorio" & sleep 5; pkill -x sdm-escritorio; [ "$(grep -c SALUDO /tmp/movil.log)" = "$n" ] && echo "  ✓ y no le habla" || { echo "  ✗ habla con un desconocido"; bad=1; }
  # La tarjeta, a mano: con una conexión a medio cerrar, la red «movil» y su tarjeta pueden tardar minutos en irse solas.
  sudo pkill -f /tmp/movil.py; sudo ip link del sdm0; sudo ip netns del movil
fi
exit $bad
