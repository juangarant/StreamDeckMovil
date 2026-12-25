#!/usr/bin/env python3
"""En un Ubuntu con GNOME de verdad (Wayland, sin pantalla): ¿sale delante lo que se abre desde el móvil, y salta su página?

  bash gnome.sh <programa>      (hace falta gnome-shell y algunas apps de GNOME)

GNOME no deja a los programas saber qué ventana está delante, ni poner una delante: lo hace la extensión que instala la app.
"""
import json, os, subprocess, sys, time
from gi.repository import Gio, GLib

# El móvil simulado y la conexión son los de prueba.py: se usa tal cual su principio.
P = os.path.join(os.path.dirname(os.path.abspath(__file__)), "prueba.py")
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

print("— Lo que suena y por dónde")
# Un reproductor de mentira, como los de verdad (MPRIS), y un «pactl» de mentira si no hay uno.
import base64, tempfile, urllib.parse
PNG = base64.b64decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==")
pic = os.path.join(tempfile.mkdtemp(), "carátula 1.png"); open(pic, "wb").write(PNG)
XML = "<node><interface name='org.mpris.MediaPlayer2.Player'><property name='PlaybackStatus' type='s' access='read'/><property name='Metadata' type='a{sv}' access='read'/></interface></node>"
play = {"status": "Playing", "title": "Canción ñ", "art": "file://" + urllib.parse.quote(pic)}
def prop(c, who, path, iface, name):
    if name == "PlaybackStatus": return GLib.Variant("s", play["status"])
    return GLib.Variant("a{sv}", {"xesam:title": GLib.Variant("s", play["title"]), "xesam:artist": GLib.Variant("as", ["Uno", "Dos"]), "mpris:artUrl": GLib.Variant("s", play["art"])})
def player():
    ctx = GLib.MainContext(); ctx.push_thread_default(); own = Gio.DBusConnection.new_for_address_sync(os.environ["DBUS_SESSION_BUS_ADDRESS"], Gio.DBusConnectionFlags.AUTHENTICATION_CLIENT | Gio.DBusConnectionFlags.MESSAGE_BUS_CONNECTION, None, None)
    own.register_object("/org/mpris/MediaPlayer2", Gio.DBusNodeInfo.new_for_xml(XML).interfaces[0], None, prop, None)
    own.call_sync("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "RequestName", GLib.Variant("(su)", ("org.mpris.MediaPlayer2.prueba", 0)), None, 0, 5000, None); GLib.MainLoop(ctx).run()
threading.Thread(target=player, daemon=True).start()
if not os.path.exists("/usr/bin/pactl"):
    d = tempfile.mkdtemp(); f = os.path.join(d, "pactl"); open(os.path.join(d, "puesta"), "w").write("altavoces")
    open(f, "w").write(f"""#!/bin/sh
case "$1" in get-default-sink) cat {d}/puesta;; set-default-sink) printf %s "$2" > {d}/puesta;; list) printf 'Sink #1\\n\\tName: altavoces\\n\\tDescription: Altavoces de casa\\nSink #2\\n\\tName: cascos\\n\\tDescription: Cascos\\n';; esac
"""); os.chmod(f, 0o755); os.environ["PATH"] = d + ":" + os.environ["PATH"]
    sh("pkill", "-x", "sdm-escritorio"); time.sleep(0.5); start(); ph.accept(30)
ph.data.clear(); ph.send(t="follow", media=True, output=True)
song = lambda **w: ph.wait_data("media", lambda m: all(m[k] == v for k, v in w.items()))
m = song(title="Canción ñ", artist="Uno, Dos", playing=True); check(m is not None, "lo que suena en cualquier programa", ph.data[:4])
c = m and ph.wait_data("cover", lambda x: x["id"] == m["id"]); check(c is not None and base64.b64decode(c["data"]) == PNG, "con su carátula", c)
play["status"] = "Paused"; check(song(title="Canción ñ", playing=False) is not None, "al pausar")
play.update(status="Playing", title="Otra", art="file:///etc/passwd"); m = song(title="Otra", playing=True); check(m is not None, "al cambiar de canción")
check(m and ph.wait_data("cover", lambda x: x["id"] == m["id"], 2) is None, "algo que no es una imagen no se manda"); play["status"] = "Stopped"; check(song(title="") is not None, "y al parar")
if not os.path.exists("/usr/bin/pactl"):
    r = ph.ask(t="output", outs=[])[0]; check(r.get("name") == "Cascos" and ph.wait_data("output", lambda m: m["name"] == "Cascos") is not None, "cambia de salida de sonido", (r, ph.data[-3:]))
ph.send(t="follow")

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

apps = {os.path.basename(a["id"]): a["id"] for a in ph.ask(t="apps")[0]["apps"]}
def opens(what, name, limit=12, **ask):
    if not check(write(), "se escribe en otra ventana"): return
    t = time.perf_counter(); r, busy = ph.ask(**ask); ok = wait(lambda: name in front(), limit); ms = (time.perf_counter() - t) * 1000
    page = ph.wait_active(t, lambda m: name in m["app"], 3)[1] if ok else None
    check(r.get("ok") is True and ok and page is not None, f"escribiendo en otra ventana, {what} sale delante y su página salta (ms)", f"{ms:.0f}" if ok else (r, front(), js("global.get_window_actors().map(a => a.meta_window.get_wm_class() + (a.meta_window.demands_attention ? ' pide atención' : ''))")))
    check(busy < 700, "sin parar el escritorio mientras se abre (ms)", f"{busy:.0f}")
for f, n in (("org.gnome.clocks.desktop", "clocks"), ("org.gnome.Calculator.desktop", "calculator")):
    if check(f in apps, f"está {f}"): opens(f"«{n}»", n, t="open", app=apps[f]); opens(f"«{n}», que ya estaba abierta,", n, t="open", app=apps[f])
write(); js("Main.overview.show(); 1"); time.sleep(1); ph.ask(t="open", app=apps["org.gnome.Calculator.desktop"])
check(wait(lambda: "calculator" in front() and not js("Main.overview.visible"), 8), "con la vista de actividades abierta, también la enseña", (front(), js("Main.overview.visible")))
check(js("imports.gi.Shell.AppSystem.get_default().lookup_app('org.gnome.Calculator.desktop').get_windows().length") == 1, "si ya está abierta, no abre otra")
opens("una carpeta", "nautilus", t="folder", path="/usr"); opens("la misma carpeta, ya abierta,", "nautilus", t="folder", path="/usr")
web = Gio.AppInfo.get_default_for_uri_scheme("http")
if check(web and web.get_id() == "firefox.desktop", "está Firefox", web and web.get_id()):  # la primera vez que se abre en su vida tarda
    opens("una web", "firefox", 60, t="url", url="http://127.0.0.2:7880/"); time.sleep(3); opens("otra web, con el navegador abierto,", "firefox", t="url", url="http://127.0.0.2:7880/otra")
r = ph.ask(t="folder", path="/no/existe")[0]; check("error" in r, "si no existe, lo dice", r)
# Sin la extensión (recién instalada, o apagada por la persona), abre igualmente; GNOME 50 lo deja detrás.
sh("gnome-extensions", "disable", "sdm-ventana@streamdeckmovil"); sh("pkill", "-f", "gnome-clocks"); sh("pkill", "-x", "nautilus"); time.sleep(1)
for what, name, ask in (("una app", "org.gnome.clocks", {"t": "open", "app": apps["org.gnome.clocks.desktop"]}), ("una carpeta", "org.gnome.Nautilus", {"t": "folder", "path": "/usr"})):
    write(); t = time.perf_counter(); r = ph.ask(**ask)[0]; ok = wait(lambda: name in js("global.get_window_actors().map(a => a.meta_window.get_wm_class())"))
    check(r.get("ok") is True and ok, f"sin la extensión, {what} también se abre (ms)", (f"{(time.perf_counter() - t) * 1000:.0f}", "delante" if name.lower() in front() else "detrás", r))
check(shell.poll() is None, "el escritorio sigue en pie"); shell.terminate(); sh("pkill", "-x", "sdm-escritorio")
print(f"\n{'TODO CORRECTO' if not fails else 'HAY FALLOS: ' + ' · '.join(fails)}"); sys.stdout.flush(); os._exit(1 if fails else 0)
