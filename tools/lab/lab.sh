#!/bin/bash
# ¿Qué pasa en un Mac cuando una app sin firma de Apple se sustituye a sí misma?
exec 2>&1; cd "$(dirname "$0")"; L=/tmp/lab; rm -rf $L; mkdir -p $L; T=$(mktemp -d)
foto() { screencapture -x $L/$1.png && sips -Z 1000 -s format jpeg -s formatOptions 45 $L/$1.png --out $L/$1.jpg >/dev/null && echo "CAPTURA $1 $(base64 -i $L/$1.jpg | tr -d '\n')"; }
ver() { echo "   --- $1"; tail -${2:-4} $L/registro | sed 's/^/     /'; }
permitir() { osascript <<'A'
tell application "System Events"
  set r to ""
  repeat with p in (every process)
    set n to name of p
    if n is in {"UserNotificationCenter", "CoreServicesUIAgent", "nehelper", "NotificationCenter", "universalAccessAuthWarn"} then
      try
        repeat with w in windows of p
          set bs to name of every button of w
          set tx to ""
          try
            set tx to value of every static text of w
          end try
          set r to r & n & ": " & (bs as text) & " | " & (tx as text) & linefeed
          repeat with b in buttons of w
            if name of b is in {"Allow", "Permitir"} then
              click b
              return r & "PULSADO"
            end if
          end repeat
        end repeat
      end try
    end if
  end repeat
  return r & "(sin aviso que permitir)"
end tell
A
}
orden() { rm -f $L/orden.hecha $L/orden.salida; echo "$1" > $L/o.tmp; mv $L/o.tmp $L/orden; for i in $(seq 1 100); do [ -f $L/orden.hecha ] && break; sleep 0.2; done; sed 's/^/     > /' $L/orden.salida; }
app() { # app <destino.app> <identificador> <ejecutable> <firma>
  rm -rf "$1"; mkdir -p "$1/Contents/MacOS"; cp $3 "$1/Contents/MacOS/lab"
  printf '<?xml version="1.0" encoding="UTF-8"?><!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd"><plist version="1.0"><dict><key>CFBundleName</key><string>%s</string><key>CFBundleIdentifier</key><string>%s</string><key>CFBundleExecutable</key><string>lab</string><key>CFBundlePackageType</key><string>APPL</string><key>CFBundleVersion</key><string>1</string><key>LSUIElement</key><true/><key>NSLocalNetworkUsageDescription</key><string>Prueba</string></dict></plist>' "$(basename "$1" .app)" "$2" > "$1/Contents/Info.plist"
  codesign --force --options runtime ${KC:+--keychain $KC} -s "${4:--}" "$1" || echo "NO SE PUDO FIRMAR"
}
marca() { xattr -w com.apple.quarantine "01c3;$(printf %x $(date +%s));Safari;$(uuidgen)" "$1"; } # descargada de internet y aprobada por el usuario
probar() { # probar <nombre>: lo que se hace con la app ya puesta en /Applications/<nombre>.app
  echo; echo "######## $1"; rm -f $L/registro; marca "/Applications/$1.app"; open "/Applications/$1.app"; sleep 9; ver "recién abierta (sin permiso todavía)"; foto "$1-aviso"; echo "   aviso: $(permitir)"; sleep 6; ver "tras permitir" 3; }
echo "== $(sw_vers -productVersion) $(uname -m) · $(csrutil status) · $(spctl --status 2>&1) · $(id -un) · en admin: $(id -Gn | tr ' ' '\n' | grep -c '^admin$')"
for v in 1 2; do clang -fobjc-arc -framework Cocoa -DVER="\"$v\"" app.m -o $T/lab$v; done; clang fija.c -o $T/fija
sudo ifconfig feth0 create; sudo ifconfig feth1 create; sudo ifconfig feth0 peer feth1; sudo ifconfig feth1 up; sudo ifconfig feth0 ether 02:5d:4d:00:00:02; sudo ifconfig feth0 inet 192.168.77.2/24 up
sudo python3 ../../desktop/pruebas/movil_red.py feth1 $L/movil.log & sleep 2; nc -z -G 2 192.168.77.1 7881 && echo "el móvil simulado contesta" || { echo "el móvil simulado NO contesta"; cat $L/movil.log; }

# 1. La app entera se cambia por la nueva (firma sin certificado)
app $T/LabEntera.app org.sdm.lab.entera $T/lab1; ditto $T/LabEntera.app /Applications/LabEntera.app; probar LabEntera
A=/Applications/LabEntera.app; pkill -x lab; sleep 1
printf '<?xml version="1.0" encoding="UTF-8"?><plist version="1.0"><dict><key>Label</key><string>org.sdm.lab</string><key>ProgramArguments</key><array><string>%s</string></array><key>RunAtLoad</key><true/><key>ProcessType</key><string>Interactive</string></dict></plist>' "$A/Contents/MacOS/lab" > $T/org.sdm.lab.plist
launchctl bootstrap gui/$(id -u) $T/org.sdm.lab.plist; sleep 7; ver "abierta por el sistema, como al encender el Mac" 3; foto entera-arranque
app $T/n/LabEntera.app org.sdm.lab.entera $T/lab2; mkdir -p $L/n; ditto -c -k --keepParent $T/n/LabEntera.app $L/n.zip
echo "   se sustituye a sí misma:"; orden "cd $L && ditto -x -k n.zip n && ls n && mv $A $L/vieja.app && mv n/LabEntera.app $A && codesign --verify --strict -v $A; xattr -lr $A | cut -c1-120 | sort | uniq -c; open -n $A"
sleep 3; pkill -f "$L/vieja" ; kill $(pgrep -x lab | head -1); sleep 7; ver "la nueva" 5; foto entera-nueva; echo "   aviso: $(permitir)"; sleep 5; ver "después" 3; pgrep -lx lab; pkill -x lab; launchctl bootout gui/$(id -u)/org.sdm.lab

# 2. La app no cambia nunca; cambia un programa suyo que está en otra carpeta
P="$HOME/Library/Application Support/Lab"; mkdir -p "$P"; cp $T/lab1 "$P/programa"; codesign --force --options runtime -s - "$P/programa"
app $T/LabFija.app org.sdm.lab.fija $T/fija; ditto $T/LabFija.app /Applications/LabFija.app; probar LabFija
cp $T/lab2 $L/programa2; codesign --force --options runtime -s - $L/programa2
echo "   cambia el programa:"; orden "mv '$P/programa' '$P/programa.old' && mv $L/programa2 '$P/programa' && xattr -l '$P/programa'"; pkill -x programa; sleep 1; pkill -x lab; sleep 1; open /Applications/LabFija.app; sleep 8; ver "la nueva" 3; foto fija-nueva; echo "   aviso: $(permitir)"; sleep 4; ver "después" 3; pkill -x programa; pkill -x lab

# 3. La app entera, firmada con un certificado propio (gratis) que no cambia
KC=$T/llavero.keychain-db; security create-keychain -p x $KC; security unlock-keychain -p x $KC; security set-keychain-settings $KC
openssl req -x509 -newkey rsa:2048 -nodes -days 3650 -subj "/CN=SDM Lab" -addext "keyUsage=critical,digitalSignature" -addext "extendedKeyUsage=critical,codeSigning" -keyout $T/k.pem -out $T/c.pem 2>/dev/null
openssl pkcs12 -export -legacy -passout pass:x -inkey $T/k.pem -in $T/c.pem -out $T/c.p12 2>/dev/null || openssl pkcs12 -export -passout pass:x -inkey $T/k.pem -in $T/c.pem -out $T/c.p12
security import $T/c.p12 -k $KC -P x -T /usr/bin/codesign; security set-key-partition-list -S apple-tool:,apple:,codesign: -s -k x $KC >/dev/null; security list-keychains -d user -s $KC $(security list-keychains -d user | tr -d '"')
app $T/LabPropia.app org.sdm.lab.propia $T/lab1 "SDM Lab"; codesign -d -r- $T/LabPropia.app; ditto $T/LabPropia.app /Applications/LabPropia.app; probar LabPropia
app $T/m/LabPropia.app org.sdm.lab.propia $T/lab2 "SDM Lab"; ditto -c -k --keepParent $T/m/LabPropia.app $L/m.zip; A=/Applications/LabPropia.app
echo "   se sustituye a sí misma:"; orden "cd $L && ditto -x -k m.zip m && mv $A $L/vieja2.app && mv m/LabPropia.app $A && open -n $A"; sleep 3; kill $(pgrep -x lab | head -1); sleep 7; ver "la nueva" 4; foto propia-nueva; echo "   aviso: $(permitir)"; sleep 4; ver "después" 3; pkill -x lab

echo; echo "######## lo que dice el sistema"
log show --last 6m --style compact --predicate 'subsystem == "com.apple.TCC" AND eventMessage CONTAINS "SystemPolicyAppBundles"' 2>/dev/null | cut -c1-260 | tail -15
log show --last 6m --style compact --predicate 'eventMessage CONTAINS "org.sdm.lab" AND (eventMessage CONTAINS[c] "local network" OR eventMessage CONTAINS[c] "localnetwork" OR eventMessage CONTAINS[c] "multicast")' 2>/dev/null | cut -c1-300 | tail -25
log show --last 6m --style compact --predicate 'eventMessage CONTAINS "Security policy would not allow"' 2>/dev/null | cut -c1-220 | tail
true
