# pila.sh <pid>: qué está haciendo cada hilo del navegador que cuelga de ese proceso
hijos() { for h in $(ps -o pid= --ppid "$1"); do echo "$h"; hijos "$h"; done; }
date -u +%T.%N; uptime; L=$(hijos "$1")
echo "-- hilos que más gastan (de todos)"; top -H -b -n1 -w 160 | sed -n '7,30p'
for p in $L; do n=$(cat /proc/$p/comm); case "$n" in *Web*|*GPU*|*Mini*|*wpe*|*WPE*) echo "-- $p $n $(tr '\0' ' ' < /proc/$p/cmdline | cut -c1-120)"; timeout 25 gdb -p "$p" -batch -ex "set pagination off" -ex "thread apply all bt 22" 2>/dev/null | grep -a "^#\|^Thread" | cut -c1-190;; esac; done
