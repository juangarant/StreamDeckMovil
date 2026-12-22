// SDM: app activa. En Wayland, GNOME no deja a los programas saber qué ventana está delante;
// esta extensión mínima se lo dice a SDM Escritorio por D-Bus (org.gnome.Shell, /org/sdm/Ventana).
// Solo responde cuando se le pregunta: no guarda ni envía nada por su cuenta.
import Gio from 'gi://Gio';
import Shell from 'gi://Shell';
import {Extension} from 'resource:///org/gnome/shell/extensions/extension.js';

const IFACE = `<node><interface name="org.sdm.Ventana">
  <method name="Actual"><arg type="s" direction="out" name="clase"/><arg type="s" direction="out" name="nombre"/></method>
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
}
