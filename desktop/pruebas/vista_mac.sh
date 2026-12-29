#!/bin/bash
# Fotos del menú y de los avisos de SDM Escritorio en Mac.   vista_mac.sh <SDM.app>
foto() { screencapture -x $1.png; sips -Z 1400 -s format jpeg -s formatOptions 70 $1.png --out $1.jpg > /dev/null; echo "CAPTURA $1.jpg $(base64 -i $1.jpg)"; }
python3 - <<'PY' &
import socket, time
s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(("192.168.77.1", 7881)); s.listen(4)
while True: c, _ = s.accept(); c.makefile("rb").readline(); c.sendall(b'{"t":"watch","on":false,"apps":[]}\n'); globals().setdefault("k", []).append(c)
PY
osascript -e 'tell application "System Events" to tell appearance preferences to set dark mode to true'
open --env SDM_MOVIL=192.168.77.1 "$1"; sleep 5; foto m-inicio; sleep 4
for p in SDM sdm-escritorio; do osascript -e "tell application \"System Events\" to tell process \"$p\" to get {name, count of menu bars, count of menu bar items of menu bar 1, description of menu bar items of menu bar 1}" 2>&1; done
for b in 1 2; do for p in SDM sdm-escritorio; do osascript -e "tell application \"System Events\" to tell process \"$p\" to click menu bar item 1 of menu bar $b" & done; sleep 3; foto m-menu$b; pkill osascript; osascript -e 'tell application "System Events" to key code 53'; done
osascript -e 'tell application "System Events" to key code 53'; osascript -e 'display notification "Tienes la última versión (compilación 63)." with title "SDM Escritorio está al día"'; sleep 1.5; foto m-aviso
