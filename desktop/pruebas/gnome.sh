#!/bin/bash
# gnome.sh <programa>: pasa gnome.py en un escritorio GNOME sin pantalla, con su propia casa y su propia sesión.
d=$(mktemp -d); export HOME=$d/casa XDG_RUNTIME_DIR=$d/run XDG_SESSION_TYPE=wayland XDG_CURRENT_DESKTOP=ubuntu:GNOME
unset DISPLAY WAYLAND_DISPLAY XDG_CONFIG_HOME XDG_DATA_HOME XDG_CACHE_HOME XDG_STATE_HOME; mkdir -p "$HOME/.config" "$XDG_RUNTIME_DIR"; chmod 700 "$XDG_RUNTIME_DIR"
printf '[Default Applications]\nx-scheme-handler/http=firefox.desktop\ninode/directory=org.gnome.Nautilus.desktop\n' > "$HOME/.config/mimeapps.list"
[ -S /run/dbus/system_bus_socket ] || export DBUS_SYSTEM_BUS_ADDRESS=$(dbus-daemon --session --fork --print-address) # en un contenedor no hay
exec timeout 300 dbus-run-session -- "${PY:-/usr/bin/python3}" "$(dirname "$0")/gnome.py" "$1"
