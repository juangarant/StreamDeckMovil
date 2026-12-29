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
sh("gsettings", "set", "org.gnome.desktop.interface", "enable-hot-corners", "false") # el ratón de la prueba nace en la esquina de arriba, y ahí se abre la vista general
shell = subprocess.Popen(["gnome-shell", "--headless", "--wayland", "--no-x11", "--unsafe-mode", "--virtual-monitor", "1280x800"], stdout=open("gnome-shell.log", "w"), stderr=subprocess.STDOUT)
print("arranca", wait(ready, 60), sh("gnome-shell", "--version")); js("import('resource:///org/gnome/shell/ui/main.js').then(m => { globalThis.Main = m; }); 1")
wait(lambda: js("!Main.layoutManager._startingUp && Main.overview.visible")); js("Main.overview.hide(); 1")
for e in ("ubuntu-appindicators@ubuntu.com", "appindicatorsupport@rgcjonas.gmail.com"): print(e, sh("gnome-extensions", "enable", e))
os.environ["WAYLAND_DISPLAY"] = "wayland-0"; sh("pkill", "-x", "sdm-escritorio"); time.sleep(0.5); start(); ph.accept(30); ph.send(t="watch", on=True); time.sleep(12)
MENU = "const k = Object.keys(Main.panel.statusArea).find(x => /appindicator/i.test(x)), m = k && Main.panel.statusArea[k].menu;"
print("barra:", js("Object.keys(Main.panel.statusArea)")); foto("u-conectado")
RATON = "const { Clutter } = imports.gi, b = global.stage.get_context?.().get_backend?.() ?? Clutter.get_default_backend(); globalThis._raton ??= b.get_default_seat().create_virtual_device(Clutter.InputDeviceType.POINTER_DEVICE);"
def toca(actor):
    """Un clic de verdad en el medio de algo de la pantalla, cuando el puntero ya ha llegado."""
    ya = wait(lambda: js("(() => { " + MENU + RATON + " const a = " + actor + "; if (!a) return false; const [x, y] = a.get_transformed_position(), [w, h] = a.get_transformed_size(), X = x + w / 2, Y = y + h / 2, [px, py] = global.get_pointer(); if (w > 0 && Math.abs(px - X) < 3 && Math.abs(py - Y) < 3) return [X, Y].map(Math.round); globalThis._raton.notify_absolute_motion(0, X, Y); return false; })()"), 8); time.sleep(0.3)
    for s in ("PRESSED", "RELEASED"): js("(() => { const { Clutter } = imports.gi; globalThis._raton.notify_button(0, Clutter.BUTTON_PRIMARY, Clutter.ButtonState." + s + "); return 1; })()"); time.sleep(0.08)
    return ya
# Los avisos de la propia máquina de pruebas se pondrían delante del nuestro.
js("Main.messageTray.getSources().forEach(s => s.destroy()); 1")
print("toca el icono:", toca("Main.panel.statusArea[k]")); time.sleep(1.5); foto("u-menu")
print("toca «Buscar actualizaciones»:", toca("m._getMenuItems().find(x => x.label && /Buscar/.test(x.label.text))")); time.sleep(0.5); js("global.stage && globalThis._raton.notify_absolute_motion(0, 300, 500); 1")
salen = lambda: js("Main.messageTray.getSources().flatMap(s => s.notifications.map(n => s.title + ': ' + n.title))")
ok = wait(lambda: "SDM" in (js("Main.messageTray._banner?.notification?.title ?? ''") or ""), 15); time.sleep(1); print("  ✓" if ok else "  ✗", "el aviso sale en la pantalla:", salen(), js("Main.messageTray._banner?.notification?.title ?? null")); foto("u-aviso")
print("\n".join(logtext().splitlines()[-6:]), flush=True); shell.terminate(); sh("pkill", "-x", "sdm-escritorio"); os._exit(0 if ok else 1)
