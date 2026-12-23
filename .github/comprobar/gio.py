#!/usr/bin/env python3
"""En un Ubuntu con GNOME de verdad (Wayland, sin pantalla): ¿sale delante lo que se abre desde el móvil, y salta su página?

  bash gnome.sh <programa>      (hace falta gnome-shell y algunas apps de GNOME)

GNOME no deja a los programas saber qué ventana está delante, ni poner una delante: lo hace la extensión que instala la app.
"""
import json, os, subprocess, sys, time
from gi.repository import Gio, GLib

# El móvil simulado y la conexión son los de prueba.py: se usa tal cual su principio.
P = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "desktop", "pruebas", "prueba.py")
exec(compile(open(P, encoding="utf-8").read().split('print("— Rapidez")')[0], P, "exec"))

def wait(what, timeout=20):
    end = time.time() + timeout
    while time.time() < end:
        r = what()
        if r: return r
        time.sleep(0.05)
bus = Gio.bus_get_sync(Gio.BusType.SESSION)
def call(name, path, iface, method, args=None): return bus.call_sync(name, path, iface, method, args, None, 0, 15000, None).unpack()
def js(code):
    """Algo dentro de GNOME Shell (con --unsafe-mode)."""
    ok, r = call("org.gnome.Shell", "/org/gnome/Shell", "org.gnome.Shell", "Eval", GLib.Variant("(s)", (code,)))
    if not ok: raise RuntimeError(r)
    return json.loads(r) if r else None
def ready():
    try: return js("1") == 1
    except GLib.Error: return False

print("— GNOME")
check(wait(lambda: "Instalada la extensión" in logtext()), "la app instala su extensión")
shell = subprocess.Popen(["gnome-shell", "--headless", "--wayland", "--no-x11", "--unsafe-mode", "--virtual-monitor", "1280x800"], stdout=open("gnome-shell.log", "w"), stderr=subprocess.STDOUT)
if not check(wait(ready, 60), "arranca el escritorio", sh("gnome-shell", "--version").strip()): os._exit(1)
js("import('resource:///org/gnome/shell/ui/main.js').then(m => { globalThis.Main = m; }); 1")
check(wait(lambda: js("!Main.layoutManager._startingUp && Main.overview.visible")), "empieza en la vista de actividades, como al entrar en la sesión"); js("Main.overview.hide(); 1")
# Como al entrar en la sesión: la app arranca con el escritorio ya puesto.
os.environ["WAYLAND_DISPLAY"] = "wayland-0"; sh("pkill", "-x", "sdm-escritorio"); time.sleep(0.5); start(); ph.accept(30); ph.send(t="watch", on=True)
ses = call("org.gnome.Mutter.RemoteDesktop", "/org/gnome/Mutter/RemoteDesktop", "org.gnome.Mutter.RemoteDesktop", "CreateSession")[0]
def desk(method, args=None): return call("org.gnome.Mutter.RemoteDesktop", ses, "org.gnome.Mutter.RemoteDesktop.Session", method, args)
desk("Start")
front = lambda: (js("global.display.focus_window?.get_wm_class() ?? ''") or "").lower()
def write():
    """La persona pone delante el editor de texto y escribe algo."""
    js("(() => { const a = imports.gi.Shell.AppSystem.get_default().lookup_app('org.gnome.TextEditor.desktop'), w = a.get_windows()[0]; w ? w.activate(global.display.get_current_time_roundtrip()) : a.activate(); return 1; })()")
    ok = wait(lambda: "texteditor" in front()); time.sleep(0.5)
    for i in range(6): desk("NotifyKeyboardKeycode", GLib.Variant("(ub)", (45, i % 2 == 0))); time.sleep(0.02)
    time.sleep(0.7); return ok  # la app mira cada 0,4 s qué hay delante


win = lambda: js("global.get_window_actors().map(a => a.meta_window.get_wm_class() + (a.meta_window.demands_attention ? ' (pide atención)' : ''))")
def mira(que, *orden, app="clocks", seg=5):
    write(); t = time.time(); p = subprocess.Popen(orden, stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try: r = f"sale con {p.wait(1.5)} en {time.time() - t:.2f} s"
    except subprocess.TimeoutExpired: r = "sigue abierto"
    ok = wait(lambda: any(app in x.lower() for x in win()), seg); print(f"  {'SE ABRE' if ok else 'NO SALE'} {que}: {r} · {time.time() - t:.2f} s · {win()} · delante «{front()}»", flush=True)
    sh("pkill", "-f", "gnome-clocks"); sh("pkill", "-x", "nautilus"); sh("pkill", "-f", "gnome-calculator"); time.sleep(1.2)
sh("gnome-extensions", "disable", "sdm-ventana@streamdeckmovil"); time.sleep(1); print("GLib", GLib.MAJOR_VERSION, GLib.MINOR_VERSION, sh("dbus-daemon", "--version").splitlines()[0], flush=True)
D = "/usr/share/applications/"; os.system(f"grep -l '^DBusActivatable=true' {D}*.desktop")
for v in range(3):
    mira("gio launch clocks", "gio", "launch", D + "org.gnome.clocks.desktop"); mira("gtk-launch clocks", "gtk-launch", "org.gnome.clocks")
    mira("D-Bus Activate clocks", "gdbus", "call", "--session", "--dest", "org.gnome.clocks", "--object-path", "/org/gnome/clocks", "--method", "org.freedesktop.Application.Activate", "{}")
    mira("gio launch calculator", "gio", "launch", D + "org.gnome.Calculator.desktop", app="calculator"); mira("xdg-open carpeta", "xdg-open", "/usr", app="nautilus"); mira("gio launch nautilus", "gio", "launch", D + "org.gnome.Nautilus.desktop", app="nautilus")
shell.terminate(); os._exit(0)
