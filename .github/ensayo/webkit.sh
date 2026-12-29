# Va al final de pruebas.sh (sin sus pruebas): repite lo que a veces se queda parado en WebKit, con el móvil de verdad y el ordenador igual de ocupado.
export SOLO='crear una tecla|cambiar lo que hace' FIN=$(($(date +%s) + ${SEGUNDOS:-300}))
vuelta() { cd "$T/d$1" || return; export T="$T/d$1"; while [ "$(date +%s)" -lt "$FIN" ]; do ip netns exec "w$1" bash -c "navegador recorrido-movil webkit" > v.log 2>&1; echo "vuelta $1: $(grep -c '✓' v.log) bien, $(grep -c '✗' v.log) mal"; if grep -q '✗' v.log; then grep -A3 '✗' v.log | cut -c1-1800; fi; done; }
for w in 1 2 3 4 5 6 7; do ip netns add w$w; mkdir -p "d$w"; ln -s "$T/out" "$T/stubs" "$T/$JAR" "d$w/"; vuelta $w & done; wait
