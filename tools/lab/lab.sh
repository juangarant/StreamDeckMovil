#!/bin/bash
# La app de verdad en un Mac: permiso de red local, actualización sola con el «cable», y abrirla de todas las maneras.
exec 2>&1; cd "$(dirname "$0")/../../desktop"; L=/tmp/lab; rm -rf $L; mkdir -p $L; A=/Applications/SDM.app; D="$HOME/Library/Application Support/SDM"
foto() { screencapture -x $L/$1.png && sips -Z 1000 -s format jpeg -s formatOptions 45 $L/$1.png --out $L/$1.jpg >/dev/null && echo "CAPTURA $1 $(base64 -i $L/$1.jpg | tr -d '\n')"; }
ventanas() { osascript <<'X'
tell application "System Events"
  set r to ""
  repeat with n in {"UserNotificationCenter", "CoreServicesUIAgent", "NotificationCenter", "osascript", "Finder", "SDM", "sdm-escritorio", "firefox"}
    repeat with p in (every process whose name is (n as text))
      try
        repeat with w in windows of p
          set tx to ""
          try
            set tx to (value of every static text of w) as text
          end try
          set r to r & "     [" & n & "] " & tx & linefeed
        end repeat
      end try
    end repeat
  end repeat
  return r
end tell
X
}
permitir() { osascript <<'X'
tell application "System Events"
  repeat with p in (every process whose name is "UserNotificationCenter")
    repeat with w in windows of p
      repeat with b in buttons of w
        if name of b is in {"Allow", "Permitir"} then
          set t to (value of every static text of w) as text
          click b
          return "PERMITIDO: " & t
        end if
      end repeat
    end repeat
  end repeat
  return "(sin aviso)"
end tell
X
}
espera() { for i in $(seq 1 $(($2 * 5))); do [ "$(grep -c "$1" $L/movil.log)" -gt "${3:-0}" ] && { echo "  ✓ $4 ($(($i / 5)) s)"; return 0; }; sleep 0.2; done; echo "  ✗ $4"; return 1; }
saludos() { grep -c "\"build\":$1" $L/movil.log; }
procesos() { ps -axo pid,ppid,rss,stat,comm | grep -E "/(sdm-escritorio|SDM)$" | sed 's/^/     /'; }
compilar() { SDM_BUILD=$1 SDM_BASE=http://127.0.0.1:8099/ cargo build --release --locked --target aarch64-apple-darwin 2>&1 | grep -E "^(warning|error)" -A7; }
export MACOSX_DEPLOYMENT_TARGET=11.0; rustup update stable --no-self-update >/dev/null 2>&1; rustup default stable >/dev/null 2>&1
compilar 1; mkdir -p $A/Contents/MacOS $A/Contents/Helpers $A/Contents/Resources; cp ../assets/icono/sdm.icns $A/Contents/Resources/; for f in MacOS/sdm-escritorio Helpers/SDM; do cp target/aarch64-apple-darwin/release/sdm-escritorio $A/Contents/$f; done; sed "s/COMPILACION/1/" mac/Info.plist > $A/Contents/Info.plist
codesign --force --options runtime --identifier org.sdm.escritorio.programa -s - $A/Contents/Helpers/SDM; codesign --force --options runtime -s - $A; codesign --verify --strict --deep --verbose=2 $A
[ "${1:-}" != normal ] || { compilar 2; mkdir -p $L/web; cp target/aarch64-apple-darwin/release/sdm-escritorio $L/web/sdm-escritorio-mac; codesign --force --options runtime --identifier org.sdm.escritorio.programa -s - $L/web/sdm-escritorio-mac; }
xattr -w com.apple.quarantine "01c3;$(printf %x $(date +%s));Safari;$(uuidgen)" $A # descargada de internet y aprobada por el usuario
echo "== $(sw_vers -productVersion) $(uname -m) · $(spctl --status 2>&1)"; defaults write -g AppleLanguages -array es-ES en; defaults write -g AppleLocale es_ES
sudo ifconfig feth0 create; sudo ifconfig feth1 create; sudo ifconfig feth0 peer feth1; sudo ifconfig feth1 up; sudo ifconfig feth0 ether 02:5d:4d:00:00:02; sudo ifconfig feth0 inet 192.168.77.2/24 up
sudo python3 pruebas/movil_red.py feth1 $L/movil.log & sleep 2

menu() { osascript - "$1" <<'X'
on run argv
  tell application "System Events"
    repeat with p in (every process whose name is "sdm-escritorio" or name is "SDM")
      repeat with mb in menu bars of p
        repeat with i in menu bar items of mb
          click i
          delay 1
          set ns to name of every menu item of menu 1 of i
          if (item 1 of argv) is not "" then
            repeat with m in menu items of menu 1 of i
              if name of m contains (item 1 of argv) then
                click m
                return "pulsado: " & (name of m)
              end if
            end repeat
          end if
          set AppleScript's text item delimiters to " | "
          return ns as text
        end repeat
      end repeat
    end repeat
  end tell
  return "(sin menú)"
end run
X
}
if [ "${1:-}" = permiso ]; then
  swiftc -O -o $L/dedo ../tools/lab/dedo.swift || exit 1
  echo "— Se pulsa «No permitir»"; open $A; sleep 7; pkill -x osascript; osascript -e 'tell application "System Events" to tell process "UserNotificationCenter" to click (first button of window 1 whose name is "Don’t Allow" or name is "Don'"'"'t Allow" or name is "No permitir")'
  for i in $(seq 1 30); do grep -q "falta el permiso" "$D/sdm.log" && break; sleep 1; done; echo "  avisa tras $i s"; sleep 1; menu ""; sleep 1; foto menu; osascript -e 'tell application "System Events" to key code 53'; sleep 1; menu "Dar permiso"; sleep 6; foto ajustes
  echo "— Se busca «Red local» y se activa"; leer() { screencapture -x $L/p.png; $L/dedo leer $L/p.png; }
  for i in 1 2 3 4 5 6; do p=$(leer | grep -i "Red local$" | tail -1); [ -n "$p" ] && break; $L/dedo bajar 717 512 200; sleep 1; done; echo "  $p"; $L/dedo pulsar ${p%% Red*}; sleep 4; foto red-local
  leer | sed 's/^/     /' | tail -25; y=$(leer | awk '$1 > 420 && $2 > 100 && $3 == "SDM" {print $2; exit}'); echo "  SDM en $y"; $L/dedo pulsar 948 $y; date -u +"  pulsado a las %T"
  espera '"build":1' 30 0 "conecta al dar el permiso"; foto activado; menu ""; sleep 1; foto menu2; echo "######## registro"; cat "$D/sdm.log"; exit 0
fi
descargada() { xattr -w com.apple.quarantine "01c3;$(printf %x $(date +%s));Safari;$(uuidgen)" $A; }
if [ "${1:-}" = cambio ]; then
  echo "— La versión publicada hasta ahora"; mv $A $L/nueva.app; curl -fsSL -o $L/v.zip https://github.com/juangarant/StreamDeckMovil/releases/download/desktop-dev/SDM-mac.zip; ditto -x -k $L/v.zip /Applications; descargada; plutil -p $A/Contents/Info.plist | grep ShortVersion
  open $A; sleep 6; echo "  $(permitir)"; espera '"os":"mac"' 15 0 "conecta"; procesos; pkill -x osascript; cp ~/Library/LaunchAgents/org.sdm.escritorio.plist $L/antes.plist
  echo "— Salir de SDM, cambiarla por la nueva y abrirla"; menu "Salir de SDM"; sleep 2; echo "  (cerrada:)"; procesos; rm -rf $A; ditto $L/nueva.app $A; descargada; time open $A; sleep 7; foto cambio; echo "  $(permitir)"; espera '"build":1,' 20 0 "conecta la nueva"; procesos; ventanas
  cmp $L/antes.plist ~/Library/LaunchAgents/org.sdm.escritorio.plist && echo "  ✓ el arranque con el Mac no cambia"
  echo "— Y otra vez, sin haber salido antes"; n=$(saludos 1,); rm -rf $A; ditto $L/nueva.app $A; descargada; open $A; echo "  open: $?"; sleep 7; ventanas; echo "  $(permitir)"; sleep 3; echo "  saludos nuevos: $(($(saludos 1,) - n))"; procesos; foto sin-salir
  echo "######## registro"; cat "$D/sdm.log"; exit 0
fi
P2="$D/versiones/2/SDM"; programa() { pgrep -x SDM | tail -1; }
echo "— 1. Primera vez: doble clic en la app descargada"; open $A; sleep 6; foto 1-primera; echo "  $(permitir)"; espera '"build":1' 15 0 "conecta con el móvil por el cable"; procesos; pkill -x osascript
echo "— 2. Doble clic otra vez, estando ya abierta (con una ventana delante)"; open /Applications; sleep 2; time open $A; echo "  salida de open: $?"; sleep 3; ventanas; foto 2-doble; pkill -x osascript; procesos
echo "— 3. Sale una versión nueva: se instala al desenchufar"; (cd $L/web; shasum -a 256 sdm-escritorio-mac > sumas-escritorio.txt; echo 2 > build-escritorio.txt; python3 -m http.server 8099 --bind 127.0.0.1 >/dev/null 2>&1 &) ; for i in $(seq 1 150); do grep -q "hay una versión nueva" "$D/sdm.log" && break; sleep 1; done; echo "  detectada tras $i s"; sleep 3; [ -e "$P2" ] && echo "  ✗ se ha instalado estando enchufado" || echo "  ✓ enchufado, espera"
sudo ifconfig feth0 down; for i in $(seq 1 60); do pgrep -f "versiones/2/" >/dev/null && break; sleep 1; done; echo "  instalada $i s después de desenchufar"; sleep 3; procesos; codesign -dv "$P2" 2>&1 | grep -E "Identifier|flags"; xattr "$P2"
echo "— 4. Se enchufa"; sudo ifconfig feth0 up; espera '"build":2' 20 0 "la nueva conecta"; sleep 2; ventanas; foto 4-nueva; echo "  $(permitir)"
echo "— 5. Doble clic con la versión nueva funcionando"; n=$(saludos 2); time open $A; echo "  salida de open: $?"; sleep 3; ventanas; foto 5-doble; pkill -x osascript; procesos; echo "  saludos nuevos: $(($(saludos 2) - n))"
echo "— 6. Si el programa se cae"; n=$(saludos 2); p=$(programa); echo "  era $p"; kill -ABRT $p; espera '"build":2' 15 $n "vuelve solo y conecta"; sleep 1; ventanas; procesos
echo "— 7. Salir desde fuera, y como al encender el Mac"; echo salir | nc -w 2 127.0.0.1 47881; sleep 2; echo "  (cerrada:)"; procesos; n=$(saludos 2); launchctl bootstrap gui/$(id -u) ~/Library/LaunchAgents/org.sdm.escritorio.plist; espera '"build":2' 20 $n "arranca y conecta"; sleep 11; ventanas; echo "  $(permitir)"; procesos; foto 7-arranque; echo "  respuestas (ms): $(grep -o '[0-9.]* ms' $L/movil.log | tail -3 | tr '\n' ' ')"
echo "— 8. macOS la reabre nada más arrancar con el Mac (sin aviso)"; n=$(saludos 2); open $A; echo "  salida de open: $?"; sleep 3; ventanas; tail -2 "$D/sdm.log"; pkill -x osascript; procesos; echo "  saludos nuevos: $(($(saludos 2) - n))"
echo "— 9. Cerrar sesión"; launchctl bootout gui/$(id -u)/org.sdm.escritorio; sleep 2; echo "  (cerrada:)"; procesos
echo "— 10. Memoria"; open $A; sleep 6; pkill -x osascript; for p in $(pgrep -x "sdm-escritorio|SDM"); do footprint $p 2>/dev/null | grep -E "Footprint|phys_footprint:" | head -2; done; procesos
echo "— Firefox"; F=/Applications/Firefox.app; sudo xattr -dr com.apple.quarantine $F; (time perl -e 'alarm 40; exec @ARGV' open $F); echo "  open: $?"; for i in $(seq 1 30); do lsappinfo info -only name $(lsappinfo front) | grep -i firefox && break; sleep 1; done; echo "  $i s"; foto firefox; pkill -x firefox
echo; echo "######## registro de la app"; tail -70 "$D/sdm.log"; echo "######## móvil"; cat $L/movil.log | cut -c1-160; ls -la "$D" "$D/versiones"; ls ~/Library/Logs/DiagnosticReports 2>/dev/null | grep -i sdm
true
