"""Fotos del icono, el menú y los avisos de SDM Escritorio en el GNOME de Ubuntu (se lanza con gnome.sh)."""
import base64, os, sys, time
P = os.path.join(os.path.dirname(os.path.abspath(__file__)), "gnome.py"); t = open(P, encoding="utf-8").read(); sys.argv[0] = P; __file__ = P
exec(compile(t.split('print("— Lo que suena")')[0], P, "exec"))
def foto(n):
    f = f"/tmp/{n}.png"; js("globalThis._foto = 0; (() => { const { Shell, Gio } = imports.gi; const f = Gio.File.new_for_path('" + f + "'), st = f.replace(null, false, 0, null), s = new Shell.Screenshot(); s.screenshot(false, st, (o, r) => { try { s.screenshot_finish(r); } catch (e) { globalThis._foto = String(e); } st.close(null); globalThis._foto = globalThis._foto || 1; }); return 1; })()")
    print(" ", n, wait(lambda: js("globalThis._foto"), 10)); time.sleep(0.3); sh("ffmpeg", "-y", "-v", "error", "-i", f, "-q:v", "3", f + ".jpg")
    print(f"CAPTURA {n}.jpg " + base64.b64encode(open(f + ".jpg", "rb").read()).decode(), flush=True)
wait(lambda: "Instalada la extensión" in logtext())
print(sh("gnome-extensions", "list")); sh("gsettings", "set", "org.gnome.desktop.interface", "color-scheme", "prefer-dark"); sh("gsettings", "set", "org.gnome.desktop.interface", "gtk-theme", "Yaru-dark"); sh("gsettings", "set", "org.gnome.desktop.interface", "icon-theme", "Yaru")
shell = subprocess.Popen(["gnome-shell", "--headless", "--wayland", "--no-x11", "--unsafe-mode", "--virtual-monitor", "1280x800"], stdout=open("gnome-shell.log", "w"), stderr=subprocess.STDOUT)
print("arranca", wait(ready, 60), sh("gnome-shell", "--version")); js("import('resource:///org/gnome/shell/ui/main.js').then(m => { globalThis.Main = m; }); 1")
wait(lambda: js("!Main.layoutManager._startingUp && Main.overview.visible")); js("Main.overview.hide(); 1")
for e in ("ubuntu-appindicators@ubuntu.com", "appindicatorsupport@rgcjonas.gmail.com"): print(e, sh("gnome-extensions", "enable", e))
os.environ["WAYLAND_DISPLAY"] = "wayland-0"; sh("pkill", "-x", "sdm-escritorio"); time.sleep(0.5); start(); ph.accept(30); ph.send(t="watch", on=True); time.sleep(12)
MENU = "const k = Object.keys(Main.panel.statusArea).find(x => /appindicator/i.test(x)), m = k && Main.panel.statusArea[k].menu;"
print("barra:", js("Object.keys(Main.panel.statusArea)")); foto("u-conectado")
js("(() => { " + MENU + " if (m) m.open(); return k || ''; })()"); time.sleep(1.5); foto("u-menu")
print(js("(() => { " + MENU + " const i = m && m._getMenuItems().find(x => x.label && /Buscar/.test(x.label.text)); if (i) i.activate(imports.gi.Clutter.get_current_event()); if (m) m.close(); return i ? i.label.text : 'no está'; })()"))
time.sleep(4); print("avisos:", js("Main.messageTray.getSources().map(s => s.title + ': ' + s.notifications.map(n => n.title).join()).join(' | ')")); foto("u-aviso"); shell.terminate(); sh("pkill", "-x", "sdm-escritorio"); os._exit(0)
