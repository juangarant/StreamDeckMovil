#!/bin/bash
# Pruebas del código del móvil en un ordenador Linux (hace falta root para simular la red del cable):
#   pruebas.sh <sdm-escritorio ya compilado>
# NAVEGADORES: con cuáles se prueba el editor: chromium (si no se dice nada), webkit (el motor de Safari) o firefox. Lo que no
# depende del navegador va con chromium: sin él, solo se prueba el editor y no hace falta la app compilada.
set -u
AQUI=$(cd "$(dirname "$0")" && pwd); RAIZ=$(cd "$AQUI/../../.." && pwd); NAVEGADORES=${NAVEGADORES:-chromium}; [[ " $NAVEGADORES " == *" chromium "* ]] && todo=1 || todo=; APP=$(realpath -m "${1:-.}"); T=${SDM_TMP:-$(mktemp -d)}; cd "$T" || exit 1; mal=0
JAR=android-all-14-robolectric-10818077.jar; SUMA=6be2218c6a53fe3c57bc22ebdc723edcb7270a8a6f187545708aa5c0ed813977
# De Maven Central o, si no deja (a veces contesta «demasiadas peticiones»), de su copia oficial en Google. La suma comprueba que es el mismo archivo.
for M in https://repo1.maven.org/maven2 https://maven-central.storage-download.googleapis.com/maven2; do
  [ -s $JAR ] || curl -fsSL --retry 2 --retry-delay 3 --retry-all-errors -o $JAR $M/org/robolectric/android-all/14-robolectric-10818077/$JAR
done
echo "$SUMA  $JAR" | sha256sum -c - || exit 1
rm -rf out stubs vista r src junto h; mkdir -p stubs vista r src/org/sdm/panel h
echo 'package org.sdm.panel; public final class R { public static final class mipmap { public static final int ic_launcher=1; } public static final class string { public static final int app_name=1; } }' > src/org/sdm/panel/R.java
javac -d r src/org/sdm/panel/R.java && javac -cp "$JAR" -d stubs "$AQUI"/android/*.java || exit 1
STD=${KOTLIN_STD:-$(dirname "$(dirname "$(readlink -f "$(command -v kotlinc)")")")/lib/kotlin-stdlib.jar}
${KOTLINC:-kotlinc} -nowarn -no-reflect -jvm-target 17 -cp "stubs:$JAR:r" -d out "$RAIZ"/panel/app/src/main/java/org/sdm/panel/*.kt "$AQUI"/*.kt || exit 1
javac -cp "out:$STD:$JAR" -d vista "$AQUI"/vista/*.java || exit 1
movil() { java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Djava.net.preferIPv4Stack=true -Drecursos="$RAIZ/shared:$RAIZ/panel/app/src/main/assets" -cp "out:stubs:$STD:$JAR" org.sdm.panel.PruebaKt "$@"; }
red() { movil dhcp | grep -E "✓|✗"; return "${PIPESTATUS[0]}"; }
toques() { node "$RAIZ/panel/pruebas/temas.js" > temas.json; java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "vista:stubs:out:$STD:$JAR" Toques; }
# Cada paso es un arranque distinto de la app (con un «su» de mentira, que solo apunta lo que se le pide).
wifi() { rm -rf wifi-*; mkdir -p su; printf '%s\n' '#!/bin/bash' 'echo "$2" >> "$PASO/su.log"' 'case "$2" in *list-networks*) printf "Network Id SSID Security\n0 Mi casa wpa2-psk\n1 Bar open\n";; *list-scan*) cat "$RAIZ/panel/pruebas/pc/redes.txt";; esac' > su/su; chmod +x su/su
  paso() { PATH="$T/su:$PATH" PASO="wifi-$2" movil wifi "$1"; }; paso antes antes || return 1; paso despues antes & a=$!; paso vieja vieja & b=$!; paso nueva nueva & c=$!; r=0; for p in $a $b $c; do wait $p || r=1; done; return $r; }
con_obs() { python3 "$AQUI/obs_falso.py" "$2" & O=$!; for i in $(seq 1 100); do (exec 3<> /dev/tcp/$2/4456) 2> /dev/null && break; sleep 0.1; done; movil "$1" "$2"; r=$?; kill $O; return $r; }
# El editor de verdad (EditorServer) y un navegador, en una red aparte: así caben varios a la vez, todos en el puerto 7880.
navegador() { mkdir -p "tmp-$1"; ip link set lo up; TMPDIR="$T/tmp-$1" JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=$T/tmp-$1" movil editor 7880 > "editor-$1.log" 2>&1 & E=$!
  for i in $(seq 1 60); do curl -s -o /dev/null http://127.0.0.1:7880/ && break; sleep 0.25; done; (cd "$AQUI" && NAVEGADOR=$2 timeout -k 5 240 node "${1%%-*}.js" "${1#*-}"); r=$?; [ $r != 124 ] || echo "  ✗ se ha quedado esperando después de lo último de arriba"; [[ "$1" != @(dos|azar) ]] || ! grep -m3 "PANEL DISTINTO" "editor-$1.log" || r=1; pkill -P $E; kill $E 2>/dev/null; return $r; }
export -f movil navegador; export AQUI RAIZ STD JAR T
# Varias a la vez, cada una con su registro, y después se enseñan en orden.
declare -A P; lanza() { "${@:2}" > "paso-$1.log" 2>&1 & P[$1]=$!; }
recoge() { wait "${P[$1]}" || mal=1; echo "== $2"; cat "paso-$1.log"; }
if [ -n "$todo" ]; then
lanza dhcp red; lanza teclas movil teclas; lanza twitch movil twitch; lanza reposo movil reposo; lanza toques toques; lanza obs con_obs obs 127.0.0.3; lanza directo con_obs directo 127.0.0.4; lanza programas con_obs programas 127.0.0.5; lanza rutinas con_obs rutinas 127.0.0.6; lanza wifi wifi
recoge dhcp "Direcciones de red (DHCP)"; recoge teclas "Teclado y acciones"; recoge twitch "Cuenta de Twitch"; recoge reposo "Teclado con el ordenador en reposo"; recoge toques "Toques en el panel"; recoge wifi "Actualizaciones y wifi"
fi
# Dos funciones con el mismo nombre no dan error: la segunda anula a la primera sin avisar.
rep=$(grep -oE '^(async )?function [A-Za-z0-9_]+' "$RAIZ/shared/editor.html" | sed 's/.* //' | sort | uniq -d); [ -z "$rep" ] || { echo "  ✗ nombres repetidos en el editor: $rep"; mal=1; }
export SEMILLA=${GITHUB_RUN_NUMBER:-1} # cada vez, un recorrido distinto
abre() { for e in "$@"; do ip netns add "sdm-$e" 2>/dev/null; lanza $e ip netns exec "sdm-$e" bash -c "navegador $e $n"; done; }; cierra() { for e in "$@"; do ip netns del "sdm-$e"; done; }
for n in $NAVEGADORES; do
  # El recorrido va en trozos y lo demás después: con todo a la vez, al ordenador no le da tiempo.
  R=$(echo recorrido-{movil,ordenador}-{1,2,3}); E="editor edicion-1 edicion-2 dos azar"; abre $R
  [ "$n" != chromium ] || { recoge obs "OBS"; recoge directo "En directo: mezclador, emergencia, textos y avisos"; recoge programas "Cada programa por su cuenta en el directo"; recoge rutinas "Ambientes de sonido y rutinas del directo"; }
  for e in $R; do recoge $e "Editor en $n: recorrido (${e#*-})"; done; cierra $R; abre $E
  recoge editor "Editor en $n"; recoge edicion-1 "Editor en $n: editar sin perder nada"; recoge edicion-2 "Editor en $n: editar sin perder nada (y 2)"; recoge dos "Editor en $n: dos a la vez"; recoge azar "Editor en $n: usado al azar"; cierra $E
done
fin() { [ $mal = 0 ] && echo "TODO CORRECTO" || echo "HAY FALLOS"; exit $mal; }
[ -n "$todo" ] || fin
echo "== El móvil y SDM Escritorio, por el cable"
# La dirección física, ya al crear la tarjeta: si se pone después, Ubuntu (udev) puede cambiarla por otra un instante más tarde.
ip netns add movil 2>/dev/null && { ip link add sdm0 address 02:5d:4d:00:00:02 type veth peer name sdm1 netns movil; ip addr add 192.168.77.2/24 dev sdm0; ip link set sdm0 up
  ip netns exec movil ip addr add 192.168.77.1/24 dev sdm1; ip netns exec movil ip link set sdm1 up; ip netns exec movil ip link set lo up; }
mkdir -p h/.local/share/applications junto; printf '[Desktop Entry]\nType=Application\nName=SDM Prueba\nExec=touch %s\n' "$T/junto/abierta" > h/.local/share/applications/org.sdm.prueba.desktop
# Con un sonido que no se oye y un programa sonando («musica»), para la tecla de volumen.
mkdir -p -m 700 pulso; export PULSE_SERVER=unix:$T/pulso/native; HOME=$T/pulso XDG_RUNTIME_DIR=$T/pulso pulseaudio -n --daemonize=no --exit-idle-time=-1 -L "module-native-protocol-unix socket=$T/pulso/native auth-anonymous=1" -L "module-null-sink sink_name=nada" 2> pulso.log & P=$!
cp "$(command -v paplay)" musica; head -c 32M /dev/zero > musica.raw; for i in $(seq 1 50); do pactl info > /dev/null 2>&1 && break; sleep 0.2; done; ./musica --client-name=Musica musica.raw & M=$!
python3 "$AQUI/obs_falso.py" 127.0.0.1 & O=$!; HOME=$T/h "$APP" & sleep 1
nsenter --net=/var/run/netns/movil bash -c "movil junto" || { mal=1; echo "--- lo que ve la app:"; "$APP" --red; tail -n 8 h/.local/share/sdm/sdm.log; }
kill $O $M $P; pkill -x sdm-escritorio; fin
