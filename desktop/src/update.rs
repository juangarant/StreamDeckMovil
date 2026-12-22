//! Se actualiza sola: al minuto de arrancar y luego cada 6 horas mira si hay una compilación nueva
//! en GitHub; si la hay, la descarga, se sustituye y se vuelve a abrir. Sin preguntar nada.
//! Para no meter una biblioteca de internet dentro de la app, usa `curl` (viene con Windows 10/11,
//! macOS y Ubuntu; en Linux, si no está, `wget`). En Mac solo avisa en el registro: cambiar el
//! programa dentro de la .app rompería su firma.

use std::path::Path;
use std::process::Command;
use std::time::Duration;

use std::sync::atomic::{AtomicU32, Ordering};

/// Versión nueva disponible (0 = ninguna). En Mac se queda hasta que se descarga a mano.
static AVAILABLE: AtomicU32 = AtomicU32::new(0);
pub const PAGE: &str = "https://github.com/juangarant/StreamDeckMovil/releases/tag/desktop-dev";

pub fn available() -> u32 {
    AVAILABLE.load(Ordering::Relaxed)
}

/// Aviso al hilo de actualizaciones de que se ha pulsado «Buscar actualizaciones».
static ASK: std::sync::Mutex<Option<std::sync::mpsc::Sender<()>>> = std::sync::Mutex::new(None);

/// «Buscar actualizaciones» del menú del icono: mira ahora y dice siempre el resultado.
pub fn check_now() {
    let sent = ASK.lock().ok().and_then(|g| g.as_ref().map(|t| t.send(()).is_ok())).unwrap_or(false);
    if !sent {
        crate::tray::notify("SDM Escritorio acaba de abrirse", "Buscará actualizaciones en menos de un minuto.");
    }
}

static BUSY: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

/// «Actualizar ahora» del menú del icono (Windows y Linux).
#[allow(dead_code)]
pub fn apply_now() {
    std::thread::spawn(|| {
        if let Err(e) = apply() {
            crate::log::line(&format!("Actualización: {e}"));
            crate::tray::notify("No se ha podido actualizar SDM Escritorio", &format!("{e}. Lo vuelvo a intentar más tarde."));
        }
    });
}

const BASE: &str = "https://github.com/juangarant/StreamDeckMovil/releases/download/desktop-dev/";

/// Número de compilación (lo pone GitHub al compilar; 0 = compilada a mano: no se actualiza).
pub fn build() -> u32 {
    option_env!("SDM_BUILD").and_then(|s| s.trim().parse().ok()).unwrap_or(0)
}

pub fn start() {
    // Restos de una actualización anterior.
    if let Ok(exe) = std::env::current_exe() {
        let _ = std::fs::remove_file(exe.with_extension("old"));
    }
    if build() == 0 {
        return;
    }
    let _ = std::thread::Builder::new().name("sdm-actualizar".into()).spawn(|| {
        std::thread::sleep(Duration::from_secs(60));
        let (tx, rx) = std::sync::mpsc::channel();
        if let Ok(mut g) = ASK.lock() {
            *g = Some(tx);
        }
        let mut next = 0u64; // segundos hasta la próxima consulta
        let mut since = 0u64; // segundos desde la última
        let mut manual = false;
        let mut was_connected = crate::link::is_connected();
        loop {
            // Al enchufar el móvil también se mira (como mucho cada 10 minutos).
            let connected = crate::link::is_connected();
            let plugged = connected && !was_connected && since >= 600;
            was_connected = connected;
            if next == 0 || manual || plugged {
                since = 0;
                // Si falla (sin internet, GitHub publicando…), se reintenta a los 10 minutos.
                let r = check(manual);
                next = if r.is_ok() { 3600 } else { 600 };
                if let Err(e) = r {
                    crate::log::line(&format!("Actualización: {e} (reintento en 10 min)"));
                    if manual {
                        crate::tray::notify("No se ha podido buscar actualizaciones", "Comprueba que tienes internet y vuelve a intentarlo.");
                    }
                }
            }
            // Hay versión nueva: se instala sola en cuanto el móvil no está conectado (nunca a mitad
            // de un directo). Mientras, el icono lo señala y el menú ofrece «Actualizar ahora».
            if available() > 0 && !cfg!(target_os = "macos") && !crate::link::is_connected() {
                if let Err(e) = apply() {
                    crate::log::line(&format!("Actualización: {e}"));
                    next = next.min(600);
                }
            }
            manual = rx.recv_timeout(Duration::from_secs(60)).is_ok();
            let step = if manual { 0 } else { 60 };
            next = next.saturating_sub(step);
            since += step;
        }
    });
}

fn fetch_text(url: &str) -> Result<String, String> {
    for c in [command("curl", &["-fsSL", "--max-time", "20", url]), command("wget", &["-qO-", "--timeout=20", url])] {
        let mut c = c;
        if let Ok(out) = c.output() {
            if out.status.success() {
                return Ok(String::from_utf8_lossy(&out.stdout).into_owned());
            }
        }
    }
    Err("no se pudo consultar GitHub".into())
}

fn fetch_file(url: &str, dest: &Path) -> Result<(), String> {
    let d = dest.display().to_string();
    let ok = command("curl", &["-fsSL", "--max-time", "300", "-o", &d, url]).status().map(|s| s.success()).unwrap_or(false)
        || command("wget", &["-q", "--timeout=60", "-O", &d, url]).status().map(|s| s.success()).unwrap_or(false);
    if ok { Ok(()) } else { Err("no se pudo descargar la versión nueva".into()) }
}

fn command(prog: &str, args: &[&str]) -> Command {
    let mut c = Command::new(prog);
    c.args(args);
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        c.creation_flags(0x0800_0000); // sin ventana
    }
    c
}

/// Mira si hay versión nueva. `manual`: lo ha pedido el usuario, así que se le contesta siempre.
fn check(manual: bool) -> Result<(), String> {
    let latest: u32 = fetch_text(&format!("{BASE}build-escritorio.txt"))?.trim().parse().map_err(|_| "versión publicada no válida")?;
    if latest <= build() {
        if manual {
            crate::tray::notify("SDM Escritorio está al día", &format!("Tienes la última versión (compilación {}).", build()));
        }
        return Ok(());
    }
    let first = AVAILABLE.swap(latest, Ordering::Relaxed) != latest;
    if !first && !manual {
        return Ok(());
    }
    crate::log::line(&format!("Actualización: hay una versión nueva ({} → {latest})", build()));
    if cfg!(target_os = "macos") {
        // En Mac se actualiza descargando la app de nuevo.
        crate::tray::notify("Hay una versión nueva de SDM Escritorio", "Descárgala desde el menú del icono (arriba, en la barra de menús).");
    } else if crate::link::is_connected() {
        crate::tray::notify("Hay una versión nueva de SDM Escritorio", "Se instalará sola al desenchufar el móvil. Si quieres ya: menú del icono → «Actualizar ahora».");
    }
    Ok(())
}

/// Descarga e instala la versión nueva y reinicia la app (Windows y Linux).
fn apply() -> Result<(), String> {
    let latest = available();
    if latest == 0 || cfg!(target_os = "macos") || BUSY.swap(true, Ordering::Relaxed) {
        return Ok(());
    }
    let r = install(latest);
    BUSY.store(false, Ordering::Relaxed);
    r
}

fn install(latest: u32) -> Result<(), String> {
    let asset = if cfg!(windows) { "sdm-escritorio-windows.exe" } else { "sdm-escritorio-linux" };
    let exe = std::env::current_exe().map_err(|e| e.to_string())?;
    let new = exe.with_extension("new");
    let _ = std::fs::remove_file(&new);
    fetch_file(&format!("{BASE}{asset}"), &new)?;
    // Una descarga cortada o una página de error no puede sustituir a la app.
    let size = std::fs::metadata(&new).map(|m| m.len()).unwrap_or(0);
    if size < 500_000 {
        let _ = std::fs::remove_file(&new);
        return Err(format!("descarga incompleta ({size} bytes)"));
    }
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let _ = std::fs::set_permissions(&new, std::fs::Permissions::from_mode(0o755));
    }
    // Windows no deja sobrescribir un programa en marcha, pero sí renombrarlo: el viejo pasa a .old.
    let old = exe.with_extension("old");
    let _ = std::fs::remove_file(&old);
    if cfg!(windows) {
        std::fs::rename(&exe, &old).map_err(|e| e.to_string())?;
    }
    if let Err(e) = std::fs::rename(&new, &exe) {
        if cfg!(windows) {
            let _ = std::fs::rename(&old, &exe); // deja todo como estaba
        }
        return Err(e.to_string());
    }
    crate::log::line(&format!("Actualización: instalada la versión {latest}; reiniciando"));
    // La nueva copia pide a esta que se cierre (por el puerto de control) y sigue ella.
    Command::new(&exe).arg("--actualizado").spawn().map_err(|e| e.to_string())?;
    std::thread::sleep(Duration::from_secs(5));
    std::process::exit(0);
}
