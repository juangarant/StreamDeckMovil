// SDM: app activa. En Wayland, GNOME no deja a los programas saber qué ventana está delante, ni ponerse delante;
// esta extensión mínima lo hace para SDM Escritorio por D-Bus (org.gnome.Shell, /org/sdm/Ventana).
// Solo responde cuando se le pregunta: no guarda ni envía nada por su cuenta.
import Gio from 'gi://Gio';
import Shell from 'gi://Shell';
import * as Main from 'resource:///org/gnome/shell/ui/main.js';
import {Extension} from 'resource:///org/gnome/shell/extensions/extension.js';

const IFACE = `<node><interface name="org.sdm.Ventana">
  <method name="Actual"><arg type="s" direction="out" name="clase"/><arg type="s" direction="out" name="nombre"/></method>
  <method name="Abrir"><arg type="s" direction="in" name="que"/><arg type="b" direction="out" name="hecho"/></method>
</interface></node>`;

export default class SdmVentana extends Extension {
    enable() {
        this._dbus = Gio.DBusExportedObject.wrapJSObject(IFACE, this);
        this._dbus.export(Gio.DBus.session, '/org/sdm/Ventana');
    }

    disable() {
        this._dbus?.unexport();
        this._dbus = null;
    }

    Actual() {
        const w = global.display.focus_window;
        if (!w)
            return ['', ''];
        const app = Shell.WindowTracker.get_default().get_window_app(w);
        return [w.get_wm_class() || '', app ? app.get_name() : (w.get_wm_class() || '')];
    }

    // Como pulsar su icono en la barra: si la app ya está abierta, la pone delante. «que»: «app.desktop», una dirección o una ruta.
    Abrir(que) {
        const ahora = global.display.get_current_time_roundtrip();
        Main.overview.hide(); // la vista de actividades taparía lo que se abre
        if (!que.includes('/')) {
            const app = Shell.AppSystem.get_default().lookup_app(que);
            app?.activate_full(-1, ahora);
            return !!app;
        }
        const uri = que.startsWith('/') ? Gio.File.new_for_path(que).get_uri() : que;
        return Gio.AppInfo.launch_default_for_uri(uri, global.create_app_launch_context(ahora, -1));
    }
}
