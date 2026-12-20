#!/system/bin/sh
# Añade al USB del móvil un teclado y unas teclas multimedia (USB HID), sin quitar adb.
# Se ejecuta como root en el móvil (adb root). Al reenganchar el USB, adb se corta un segundo.
D=/data/local/tmp/sdm

G=""
for g in /config/usb_gadget/*; do
  if [ -n "$(cat "$g/UDC" 2>/dev/null)" ]; then G=$g; break; fi
done
if [ -z "$G" ]; then echo "ERROR: no hay ningún gadget USB activo"; exit 1; fi
UDC=$(cat "$G/UDC")
C=$(ls -d "$G"/configs/*/ | head -n 1); C=${C%/}

paths() {
  for f in kbd media; do
    dev=$(cat "$G/functions/hid.$f/dev" 2>/dev/null)
    [ -n "$dev" ] || continue
    p=/dev/hidg${dev#*:}
    # Android no siempre crea el archivo del dispositivo: lo creamos a mano.
    if [ ! -c "$p" ]; then rm -f "$p"; mknod "$p" c "${dev%:*}" "${dev#*:}"; fi
    echo "$p" > "$D/$f.path"
  done
  chmod 666 /dev/hidg* 2>/dev/null
  for f in kbd media; do echo "$f -> $(cat "$D/$f.path" 2>/dev/null)"; done
}

if [ -e "$C/hid.kbd" ] && [ -e "$C/hid.media" ]; then
  echo "Ya estaba activado ($G, $UDC)"
  paths
  echo OK
  exit 0
fi

echo "Gadget: $G  Config: $C  UDC: $UDC"
echo "" > "$G/UDC"
sleep 1

make() {  # nombre protocolo subclase longitud
  F=$G/functions/hid.$1
  if [ ! -d "$F" ]; then
    mkdir "$F" || return 1
    echo "$2" > "$F/protocol"
    echo "$3" > "$F/subclass"
    echo "$4" > "$F/report_length"
    cat "$D/$1.desc" > "$F/report_desc"
  fi
  [ -e "$C/hid.$1" ] || ln -s "$F" "$C/hid.$1"
}
make kbd 1 1 8 || echo "ERROR creando el teclado"
make media 0 0 2 || echo "ERROR creando las teclas multimedia"

echo "$UDC" > "$G/UDC"
sleep 2
paths
ls -l /dev/hidg* 2>&1
echo OK
