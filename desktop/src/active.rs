//! App que tienes delante (para los perfiles automáticos del móvil).
//! Solo se vigila si el móvil lo pide (tiene alguna página con perfil): si no, este hilo duerme.
//! - Windows: la ventana en primer plano → nombre del programa (p. ej. «obs64»).
//! - Mac: la primera ventana normal de la lista de ventanas en pantalla → nombre de la app.
//! - Linux (X11): la ventana activa → su clase (WM_CLASS). En Wayland solo se ven apps X11.

use serde_json::json;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Mutex, Once};
use std::time::Duration;

static WATCH: AtomicBool = AtomicBool::new(false);
static START: Once = Once::new();
/// Últimas apps vistas (id, nombre), la más reciente primero: el editor las ofrece para los perfiles.
static RECENT: Mutex<Vec<(String, String)>> = Mutex::new(Vec::new());

pub fn set_watch(on: bool) {
    WATCH.store(on, Ordering::Relaxed);
    if on {
        start();
    }
}

/// Con el móvil conectado se apuntan las apps que usas (cada 1,5 s), para poder elegirlas en
/// «Mostrar esta página al usar…» aunque aún no haya perfiles. Con perfiles, cada 0,4 s.
pub fn start() {
    START.call_once(|| {
        let _ = std::thread::Builder::new().name("sdm-app-activa".into()).spawn(watch_loop);
    });
}

pub fn recent() -> serde_json::Value {
    let r = RECENT.lock().map(|r| r.clone()).unwrap_or_default();
    serde_json::Value::Array(r.into_iter().map(|(id, name)| json!({ "id": id, "name": name })).collect())
}

fn watch_loop() {
    let mut last: Option<String> = None;
    let mut os = Os::new();
    loop {
        let watch = WATCH.load(Ordering::Relaxed);
        if !crate::link::is_connected() {
            last = None;
            std::thread::sleep(Duration::from_millis(1500));
            continue;
        }
        if let Some((id, name)) = os.current() {
            if last.as_deref() != Some(id.as_str()) {
                last = Some(id.clone());
                if let Ok(mut r) = RECENT.lock() {
                    r.retain(|x| x.0 != id);
                    r.insert(0, (id.clone(), name.clone()));
                    r.truncate(20);
                }
                if watch {
                    crate::link::send(&json!({ "t": "active", "app": id, "name": name }));
                }
            }
        }
        if !watch {
            last = None; // al activar los perfiles se manda la app actual
        }
        std::thread::sleep(Duration::from_millis(if watch { 400 } else { 1500 }));
    }
}

// ---------------------------------------------------------------- Windows

#[cfg(windows)]
struct Os;

#[cfg(windows)]
impl Os {
    fn new() -> Self {
        Os
    }
    fn current(&mut self) -> Option<(String, String)> {
        use windows::core::PWSTR;
        use windows::Win32::Foundation::CloseHandle;
        use windows::Win32::System::Threading::{OpenProcess, QueryFullProcessImageNameW, PROCESS_NAME_WIN32, PROCESS_QUERY_LIMITED_INFORMATION};
        use windows::Win32::UI::WindowsAndMessaging::{GetForegroundWindow, GetWindowThreadProcessId};
        unsafe {
            let hwnd = GetForegroundWindow();
            if hwnd.0.is_null() {
                return None;
            }
            let mut pid = 0u32;
            GetWindowThreadProcessId(hwnd, Some(&mut pid));
            if pid == 0 {
                return None;
            }
            let h = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid).ok()?;
            let mut buf = [0u16; 1024];
            let mut len = buf.len() as u32;
            let ok = QueryFullProcessImageNameW(h, PROCESS_NAME_WIN32, PWSTR(buf.as_mut_ptr()), &mut len).is_ok();
            let _ = CloseHandle(h);
            if !ok {
                return None;
            }
            let path = String::from_utf16_lossy(&buf[..len as usize]);
            let file = path.rsplit('\\').next().unwrap_or(&path).to_string();
            let stem = file.strip_suffix(".exe").or_else(|| file.strip_suffix(".EXE")).unwrap_or(&file).to_string();
            Some((stem.to_lowercase(), stem))
        }
    }
}

// ---------------------------------------------------------------- Mac

#[cfg(target_os = "macos")]
struct Os;

#[cfg(target_os = "macos")]
impl Os {
    fn new() -> Self {
        Os
    }
    fn current(&mut self) -> Option<(String, String)> {
        use core_foundation::base::{CFType, TCFType};
        use core_foundation::dictionary::CFDictionary;
        use core_foundation::number::CFNumber;
        use core_foundation::string::CFString;
        use core_graphics::window::{copy_window_info, kCGNullWindowID, kCGWindowListExcludeDesktopElements, kCGWindowListOptionOnScreenOnly};
        // Ventanas en pantalla, de delante hacia atrás: la primera de capa 0 es la de la app activa.
        let arr = copy_window_info(kCGWindowListOptionOnScreenOnly | kCGWindowListExcludeDesktopElements, kCGNullWindowID)?;
        unsafe {
            let arr: core_foundation::array::CFArray<CFDictionary<CFString, CFType>> = core_foundation::array::CFArray::wrap_under_get_rule(arr.as_concrete_TypeRef());
            let layer_key = CFString::from_static_string("kCGWindowLayer");
            let owner_key = CFString::from_static_string("kCGWindowOwnerName");
            for d in arr.iter() {
                let layer = d.find(&layer_key).and_then(|v| v.downcast::<CFNumber>()).and_then(|n| n.to_i64()).unwrap_or(-1);
                if layer != 0 {
                    continue;
                }
                let name = d.find(&owner_key).and_then(|v| v.downcast::<CFString>()).map(|s| s.to_string())?;
                if name.is_empty() {
                    continue;
                }
                return Some((name.to_lowercase(), name));
            }
            None
        }
    }
}

// ---------------------------------------------------------------- Linux (X11 y GNOME con Wayland)

#[cfg(all(unix, not(target_os = "macos")))]
struct Os {
    conn: Option<(x11rb::rust_connection::RustConnection, u32, u32, u32)>, // (conexión, raíz, átomo activa, átomo WM_CLASS)
    tried: bool,
    /// GNOME con Wayland: se pregunta a la extensión «SDM: app activa» (la instala la app).
    gnome: Option<zbus::blocking::Connection>,
    gnome_ok: bool,
    gnome_retry: u32,
}

#[cfg(all(unix, not(target_os = "macos")))]
impl Os {
    fn new() -> Self {
        let gnome = if std::env::var("XDG_SESSION_TYPE").is_ok_and(|v| v == "wayland")
            && std::env::var("XDG_CURRENT_DESKTOP").is_ok_and(|v| v.to_uppercase().contains("GNOME"))
        {
            zbus::blocking::Connection::session().ok()
        } else {
            None
        };
        Os { conn: None, tried: false, gnome, gnome_ok: false, gnome_retry: 0 }
    }
    fn from_gnome(&mut self) -> Option<Option<(String, String)>> {
        let c = self.gnome.as_ref()?;
        if !self.gnome_ok && self.gnome_retry > 0 {
            self.gnome_retry -= 1; // sin la extensión aún (falta cerrar sesión): se reintenta de vez en cuando
            return None;
        }
        match c.call_method(Some("org.gnome.Shell"), "/org/sdm/Ventana", Some("org.sdm.Ventana"), "Actual", &()) {
            Ok(m) => {
                if !self.gnome_ok {
                    self.gnome_ok = true;
                    crate::log::line("App activa: uso la extensión de GNOME");
                }
                let (class, name): (String, String) = m.body().deserialize().ok()?;
                Some(if class.is_empty() { None } else { Some((class.to_lowercase(), if name.is_empty() { class } else { name })) })
            }
            Err(_) => {
                if self.gnome_ok {
                    crate::log::line("App activa: la extensión de GNOME no responde");
                }
                self.gnome_ok = false;
                self.gnome_retry = 40;
                None
            }
        }
    }
    fn connect(&mut self) {
        use x11rb::connection::Connection;
        use x11rb::protocol::xproto::ConnectionExt;
        if self.tried {
            return;
        }
        self.tried = true;
        let Ok((c, screen)) = x11rb::connect(None) else { return };
        let root = c.setup().roots[screen].root;
        let active = c.intern_atom(false, b"_NET_ACTIVE_WINDOW").ok().and_then(|r| r.reply().ok()).map(|r| r.atom);
        if let Some(a) = active {
            self.conn = Some((c, root, a, u32::from(x11rb::protocol::xproto::AtomEnum::WM_CLASS)));
        }
    }
    fn current(&mut self) -> Option<(String, String)> {
        use x11rb::protocol::xproto::{AtomEnum, ConnectionExt};
        if let Some(r) = self.from_gnome() {
            return r;
        }
        self.connect();
        let (c, root, active, wm_class) = self.conn.as_ref()?;
        let win = c.get_property(false, *root, *active, AtomEnum::WINDOW, 0, 1).ok()?.reply().ok()?;
        let w = win.value32()?.next()?;
        if w == 0 {
            return None;
        }
        let cls = c.get_property(false, w, *wm_class, AtomEnum::STRING, 0, 256).ok()?.reply().ok()?;
        // WM_CLASS = «instancia\0Clase\0»: se usa la clase.
        let parts: Vec<&[u8]> = cls.value.split(|b| *b == 0).filter(|p| !p.is_empty()).collect();
        let class = String::from_utf8_lossy(parts.last()?).into_owned();
        Some((class.to_lowercase(), class))
    }
}
