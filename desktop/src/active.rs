//! App que tienes delante: para los perfiles automáticos del móvil («Mostrar esta página al usar…»).
//! - Windows y Mac avisan ellos mismos cuando cambia la app de delante: no se vigila nada y la página
//!   cambia al instante. El aviso llega al hilo del icono (tray.rs), que llama a `check()`.
//! - Linux no avisa: un hilo lo mira cada 0,4 s si el móvil tiene perfiles, y cada 1,5 s si no.
//!   En X11 es la ventana activa (WM_CLASS); en GNOME con Wayland lo dice la extensión que instala la app.
//!
//! Al móvil solo se le manda la app si tiene alguna página con perfil. Las últimas 20 se recuerdan (en
//! memoria, sin guardarlas) para ofrecerlas en el editor.

use crate::same::{same, who, Who};
use serde_json::json;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;

static WATCH: AtomicBool = AtomicBool::new(false);
/// Apps que tienen página propia en el móvil, tal como están apuntadas allí (quizá desde otro ordenador).
static PAGES: Mutex<Vec<(String, Who)>> = Mutex::new(Vec::new());
/// Últimas apps vistas (id, nombre), la más reciente primero.
static RECENT: Mutex<Vec<(String, String)>> = Mutex::new(Vec::new());

/// El móvil pide (o deja de pedir) que se le avise. Al pedirlo se le manda ya la app actual.
pub fn set_watch<'a>(on: bool, pages: impl Iterator<Item = &'a str>) {
    if let Ok(mut p) = PAGES.lock() {
        *p = pages.map(|a| (a.to_string(), who(a, ""))).collect();
    }
    WATCH.store(on, Ordering::Relaxed);
    if on {
        let cur = RECENT.lock().ok().and_then(|r| r.first().cloned());
        if let Some((id, name)) = cur {
            tell(id, name);
        }
    }
}

/// Avisa al móvil de la app que está delante. Si es una de las que tienen página allí, con el nombre con el
/// que está apuntada: «obs64» en Windows es la «com.obsproject.studio» que se apuntó en Ubuntu.
fn tell(id: String, name: String) {
    let saved = PAGES.lock().ok().and_then(|p| {
        let now = who(&id, &name);
        p.iter().find(|a| a.0.eq_ignore_ascii_case(&id)).or_else(|| p.iter().find(|a| same(&a.1, &now))).map(|a| a.0.clone())
    });
    crate::link::send(&json!({ "t": "active", "app": saved.unwrap_or(id), "name": name }));
}

pub fn recent() -> serde_json::Value {
    let r = RECENT.lock().map(|r| r.clone()).unwrap_or_default();
    serde_json::Value::Array(r.into_iter().map(|(id, name)| json!({ "id": id, "name": name })).collect())
}

/// Apunta la app que está delante y, si ha cambiado, avisa al móvil.
fn seen(id: String, name: String) {
    {
        let Ok(mut r) = RECENT.lock() else { return };
        if r.first().is_some_and(|x| x.0 == id) {
            return;
        }
        r.retain(|x| x.0 != id);
        r.insert(0, (id.clone(), name.clone()));
        r.truncate(20);
    }
    if WATCH.load(Ordering::Relaxed) {
        tell(id, name);
    }
}

/// Mira qué app está delante ahora (Windows: al avisar el sistema; Mac: al empezar, y solo desde el hilo principal).
/// Devuelve si se sabe cuál es.
#[cfg(any(windows, target_os = "macos"))]
pub fn check() -> bool {
    current().map(|(id, name)| seen(id, name)).is_some()
}

#[cfg(all(unix, not(target_os = "macos")))]
pub fn start() {
    use std::sync::Once;
    use std::time::Duration;
    static START: Once = Once::new();
    START.call_once(|| {
        let _ = std::thread::Builder::new().name("sdm-app-activa".into()).spawn(|| {
            let mut os = Os::new();
            loop {
                if crate::link::is_connected() {
                    if let Some((id, name)) = os.current() {
                        seen(id, name);
                    }
                }
                std::thread::sleep(Duration::from_millis(if WATCH.load(Ordering::Relaxed) && crate::link::is_connected() { 400 } else { 1500 }));
            }
        });
    });
}

// ---------------------------------------------------------------- Windows

#[cfg(windows)]
fn current() -> Option<(String, String)> {
    use windows::Win32::UI::WindowsAndMessaging::{GetForegroundWindow, GetWindowThreadProcessId};
    unsafe {
        let hwnd = GetForegroundWindow();
        if hwnd.0.is_null() {
            return None;
        }
        let mut pid = 0u32;
        GetWindowThreadProcessId(hwnd, Some(&mut pid));
        if pid == std::process::id() {
            return None; // un aviso de la propia app
        }
        let mut stem = exe_name(pid)?;
        // Las apps de la Store van dentro de un marco común de Windows: la app de verdad es la ventana de dentro.
        if stem.eq_ignore_ascii_case("ApplicationFrameHost") {
            stem = exe_name(inner_pid(hwnd, pid)?)?;
        }
        Some((stem.to_lowercase(), stem))
    }
}

/// Nombre del programa de un proceso, sin «.exe» (p. ej. «obs64»).
#[cfg(windows)]
fn exe_name(pid: u32) -> Option<String> {
    use windows::core::PWSTR;
    use windows::Win32::Foundation::CloseHandle;
    use windows::Win32::System::Threading::{OpenProcess, QueryFullProcessImageNameW, PROCESS_NAME_WIN32, PROCESS_QUERY_LIMITED_INFORMATION};
    if pid == 0 {
        return None;
    }
    let mut buf = [0u16; 1024];
    let mut len = buf.len() as u32;
    unsafe {
        let h = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, false, pid).ok()?;
        let ok = QueryFullProcessImageNameW(h, PROCESS_NAME_WIN32, PWSTR(buf.as_mut_ptr()), &mut len).is_ok();
        let _ = CloseHandle(h);
        if !ok {
            return None;
        }
    }
    let path = String::from_utf16_lossy(&buf[..len as usize]);
    let file = path.rsplit('\\').next().unwrap_or(&path);
    let stem = if file.to_ascii_lowercase().ends_with(".exe") { &file[..file.len() - 4] } else { file };
    Some(stem.to_string())
}

/// Proceso de la ventana que hay dentro del marco de una app de la Store.
#[cfg(windows)]
fn inner_pid(frame: windows::Win32::Foundation::HWND, frame_pid: u32) -> Option<u32> {
    use windows::core::BOOL;
    use windows::Win32::Foundation::{HWND, LPARAM};
    use windows::Win32::UI::WindowsAndMessaging::{EnumChildWindows, GetWindowThreadProcessId};
    unsafe extern "system" fn each(h: HWND, p: LPARAM) -> BOOL {
        let found = &mut *(p.0 as *mut (u32, u32)); // (proceso del marco, proceso encontrado)
        let mut pid = 0u32;
        GetWindowThreadProcessId(h, Some(&mut pid));
        if pid != 0 && pid != found.0 {
            found.1 = pid;
            return false.into();
        }
        true.into()
    }
    let mut found = (frame_pid, 0u32);
    unsafe {
        let _ = EnumChildWindows(Some(frame), Some(each), LPARAM(&mut found as *mut _ as isize));
    }
    (found.1 != 0).then_some(found.1)
}

// ---------------------------------------------------------------- Mac

/// macOS avisa de que esta app ha pasado delante. Vale lo que dice el aviso: si en ese momento se le pregunta cuál hay
/// delante, a veces contesta aún la anterior (medido: una de cada muchas, al cambiar deprisa), y ya no vuelve a avisar.
#[cfg(target_os = "macos")]
pub fn activated(app: &objc2_app_kit::NSRunningApplication) {
    if let Some((id, name)) = named(app) {
        seen(id, name);
    }
}

#[cfg(target_os = "macos")]
fn current() -> Option<(String, String)> {
    named(&*objc2_app_kit::NSWorkspace::sharedWorkspace().frontmostApplication()?)
}

#[cfg(target_os = "macos")]
fn named(app: &objc2_app_kit::NSRunningApplication) -> Option<(String, String)> {
    let name = app.localizedName()?.to_string();
    // «osascript» son los avisos de la propia SDM (install.rs): no es una app del usuario.
    (!name.is_empty() && name != "osascript").then(|| (name.to_lowercase(), name))
}

// ---------------------------------------------------------------- Linux (X11 y GNOME con Wayland)

#[cfg(all(unix, not(target_os = "macos")))]
struct Os {
    conn: Option<(x11rb::rust_connection::RustConnection, u32, u32, u32)>, // (conexión, raíz, átomo activa, átomo WM_CLASS)
    /// Vueltas que faltan para volver a probar (al abrir la sesión, X11 puede no estar listo todavía).
    x11_retry: u32,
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
        Os { conn: None, x11_retry: 0, gnome, gnome_ok: false, gnome_retry: 0 }
    }
    fn ask_gnome(&mut self) -> Option<Option<(String, String)>> {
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
        if self.conn.is_some() {
            return;
        }
        if self.x11_retry > 0 {
            self.x11_retry -= 1;
            return;
        }
        self.x11_retry = 40;
        let Ok((c, screen)) = x11rb::connect(None) else { return };
        let root = c.setup().roots[screen].root;
        let active = c.intern_atom(false, b"_NET_ACTIVE_WINDOW").ok().and_then(|r| r.reply().ok()).map(|r| r.atom);
        if let Some(a) = active {
            self.conn = Some((c, root, a, u32::from(x11rb::protocol::xproto::AtomEnum::WM_CLASS)));
        }
    }
    fn current(&mut self) -> Option<(String, String)> {
        use x11rb::protocol::xproto::{AtomEnum, ConnectionExt};
        if let Some(r) = self.ask_gnome() {
            return r;
        }
        self.connect();
        let (c, root, active, wm_class) = self.conn.as_ref()?;
        let Ok(ask) = c.get_property(false, *root, *active, AtomEnum::WINDOW, 0, 1) else {
            self.conn = None; // se ha cortado: se vuelve a conectar
            return None;
        };
        let win = ask.reply().ok()?;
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
