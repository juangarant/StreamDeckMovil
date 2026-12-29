#!/bin/bash
# Fotos de la bienvenida, el menú y los avisos de SDM Escritorio en Mac.   vista_mac.sh <SDM.app>
foto() { screencapture -x $1.png; sips -Z 1400 -s format jpeg -s formatOptions 70 $1.png --out $1.jpg > /dev/null; echo "CAPTURA $1.jpg $(base64 -i $1.jpg)"; }
sistema() { osascript -e "tell application \"System Events\" to $1"; }
menu() { sistema 'tell process "SDM" to click menu bar item 1 of menu bar 1' & sleep 2.5; }
python3 - <<'PY' &
import socket, time
s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(("192.168.77.1", 7881)); s.listen(4)
while True: c, _ = s.accept(); c.makefile("rb").readline(); c.sendall(b'{"t":"watch","on":false,"apps":[]}\n'); globals().setdefault("k", []).append(c)
PY
sistema 'tell appearance preferences to set dark mode to true'
open --env SDM_MOVIL=192.168.77.1 "$1"; sleep 7; foto m-inicio; pkill osascript; sleep 1
menu; foto m-menu; pkill osascript; sistema 'keystroke "bu"'; sleep 0.5; sistema 'key code 36'; sleep 4; foto m-aviso   # «Buscar actualizaciones»
sleep 6; sistema 'tell appearance preferences to set dark mode to false'; sleep 1; menu; pkill osascript; sistema 'keystroke "bu"'; sleep 0.5; sistema 'key code 36'; sleep 4; foto m-aviso-claro
tail -5 ~/Library/Application\ Support/SDM/sdm.log
