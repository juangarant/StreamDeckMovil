#!/system/bin/sh
# Añade al USB del móvil un teclado y unas teclas multimedia (USB HID), sin quitar adb.
# Con SDM_NET=1 añade también una tarjeta de red USB (NCM, sin drivers en Mac/Windows/Linux)
# para hablar con OBS por el cable: el móvil es 192.168.77.1 y el ordenador recibe 192.168.77.2.
# Se ejecuta como root en el móvil. Al reenganchar el USB, adb se corta un segundo.
D=${SDM_DIR:-/data/adb/sdm}
NET=${SDM_NET:-0}
# Con SDM_FORCE=1 se reengancha el USB aunque ya esté activado: el ordenador lo vuelve a detectar
# como si se hubiera desenchufado (arregla el primer enchufe en Windows, que a veces no lo configura).
FORCE=${SDM_FORCE:-0}

G=""
for g in /config/usb_gadget/*; do
  if [ -n "$(cat "$g/UDC" 2>/dev/null)" ]; then G=$g; break; fi
done
if [ -z "$G" ]; then echo "ERROR: no hay ningún gadget USB activo"; exit 1; fi
UDC=$(cat "$G/UDC")
C=$(ls -d "$G"/configs/*/ | head -n 1); C=${C%/}

# Red USB: el núcleo de este móvil solo admite UNA función NCM (crear otra deja el USB en mal estado y
# puede colgar el móvil al desenchufar). Se usa la que ya trae el sistema (p. ej. ncm.gs6) y solo si no
# hay ninguna se crea ncm.sdm.
NF=""
if [ -d "$G/functions/ncm.sdm" ]; then NF=$G/functions/ncm.sdm
else for f in "$G"/functions/ncm.*; do [ -d "$f" ] && { NF=$f; break; }; done; fi
[ -n "$NF" ] || NF=$G/functions/ncm.sdm

paths() {
  for f in kbd media; do
    dev=$(cat "$G/functions/hid.$f/dev" 2>/dev/null)
    [ -n "$dev" ] || continue
    p=/dev/hidg${dev#*:}
    # Android no siempre crea el archivo del dispositivo: lo creamos a mano.
    if [ ! -c "$p" ]; then rm -f "$p"; mknod "$p" c "${dev%:*}" "${dev#*:}"; fi
    echo "$p" > "$D/$f.path"
  done
  chmod 600 /dev/hidg* 2>/dev/null # solo root: ninguna otra app del móvil puede teclear en el ordenador
  for f in kbd media; do echo "$f -> $(cat "$D/$f.path" 2>/dev/null)"; done
}

net() {
  [ "$NET" = 1 ] || return 0
  IF=$(cat "$NF/ifname" 2>/dev/null)
  case "$IF" in ""|*unnamed*) echo "ERROR: la red USB no tiene interfaz"; return 1;; esac
  ip addr replace 192.168.77.1/24 dev "$IF"
  ip link set "$IF" up
  # Android elige la ruta por tablas: local_network es la que usan las apps para redes locales.
  for t in local_network 97; do
    ip route replace 192.168.77.0/24 dev "$IF" table $t 2>/dev/null &&
      ip route replace 255.255.255.255/32 dev "$IF" table $t 2>/dev/null && break
  done
  # El editor del móvil, desde el navegador del ordenador: http://192.168.77.1 (puerto 80 → 7880).
  iptables -C INPUT -i "$IF" -j ACCEPT 2>/dev/null || iptables -I INPUT -i "$IF" -j ACCEPT 2>/dev/null
  # Y al revés: Android aceptaría por el wifi algo dirigido a 192.168.77.1. Esa dirección, solo por el cable.
  # (Si la red hubiera cambiado de nombre, la regla antigua la cortaría: se quita.)
  iptables -S INPUT 2>/dev/null | grep -e '-d 192.168.77.1/32 ! -i ' | grep -v -e " $IF " | sed 's/^-A/-D/' | while read -r r; do iptables $r; done
  iptables -C INPUT ! -i "$IF" -d 192.168.77.1 -j DROP 2>/dev/null || iptables -I INPUT ! -i "$IF" -d 192.168.77.1 -j DROP 2>/dev/null
  iptables -t nat -C PREROUTING -i "$IF" -p tcp --dport 80 -j REDIRECT --to-ports 7880 2>/dev/null ||
    iptables -t nat -A PREROUTING -i "$IF" -p tcp --dport 80 -j REDIRECT --to-ports 7880 2>/dev/null
  echo "net -> $IF"
}

# ¿La descripción de las teclas guardada en el USB es la de esta versión de la app?
same() { cmp -s "$G/functions/hid.$1/report_desc" "$D/$1.desc"; }

if [ "$FORCE" != 1 ] && same kbd && same media && [ -e "$C/hid.kbd" ] && [ -e "$C/hid.media" ] && [ -e /sys/class/hidg/hidg0 ] &&
   { [ "$NET" != 1 ] || [ -e "$C/ncm.sdm" ]; }; then
  echo "Ya estaba activado ($G, $UDC)"
  paths
  net
  echo OK
  exit 0
fi

echo "Gadget: $G  Config: $C  UDC: $UDC"

make() {  # nombre protocolo subclase longitud
  F=$G/functions/hid.$1
  if [ -d "$F" ] && ! same "$1"; then
    # Descripción antigua: se suelta la función (eso desengancha el USB) y se reescribe.
    echo "Actualizando la descripción de hid.$1"
    rm -f "$C/hid.$1"
    i=0
    until cat "$D/$1.desc" > "$F/report_desc" 2>/dev/null; do
      echo "" > "$G/UDC" 2>/dev/null; sleep 0.2; i=$((i+1)); [ $i -lt 15 ] || { echo "ERROR: no se pudo actualizar hid.$1"; break; }
    done
  fi
  if [ ! -d "$F" ]; then
    mkdir "$F" || return 1
    echo "$2" > "$F/protocol"
    echo "$3" > "$F/subclass"
    echo "$4" > "$F/report_length"
    cat "$D/$1.desc" > "$F/report_desc"
  fi
  [ -e "$C/hid.$1" ] || ln -s "$F" "$C/hid.$1"
}
# Primero se enlazan las funciones y DESPUÉS se reengancha el USB: Android vuelve a enganchar
# por su cuenta en cuanto se para adb, y así siempre lo hace ya con el teclado incluido.
make kbd 1 1 8 || echo "ERROR creando el teclado"
make media 0 0 2 || echo "ERROR creando las teclas multimedia"
if [ "$NET" = 1 ]; then
  F=$NF
  if [ ! -d "$F" ]; then mkdir "$F" || echo "ERROR creando la red USB"; fi
  if [ ! -e "$C/ncm.sdm" ]; then
    # Direcciones fijas: el ordenador ve siempre la misma tarjeta de red (antes de enlazarla).
    echo 02:5d:4d:00:00:02 > "$F/host_addr" 2>/dev/null
    echo 02:5d:4d:00:00:01 > "$F/dev_addr" 2>/dev/null
    ln -s "$F" "$C/ncm.sdm"
  fi
  echo "ncm -> ${F##*/}"
  # Dispositivo compuesto con IAD: así Windows agrupa bien las dos interfaces de la red.
  echo 0xEF > "$G/bDeviceClass"; echo 0x02 > "$G/bDeviceSubClass"; echo 0x01 > "$G/bDeviceProtocol"
fi

echo "" > "$G/UDC"
sleep 1
[ -n "$(cat "$G/UDC")" ] || echo "$UDC" > "$G/UDC"
i=0
while [ ! -e /sys/class/hidg/hidg0 ] && [ $i -lt 10 ]; do sleep 1; i=$((i+1)); done
ls /sys/class/hidg
paths
sleep 1
net
ls -l /dev/hidg* 2>&1
echo OK
