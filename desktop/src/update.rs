//! Se actualiza sola: cada hora y al enchufar el móvil mira si hay una compilación nueva en GitHub; si la
//! hay, la descarga, comprueba que es exactamente la publicada, se sustituye y se vuelve a abrir, siempre con
//! el móvil desenchufado. Si la versión nueva no arranca, se vuelve a la anterior.
//! En Mac la app no se cambia a sí misma: guarda la versión nueva aparte y la abre (ver launcher.rs).
//! Para no meter una biblioteca de internet dentro de la app, usa `curl` (viene con Windows 10/11,
//! macOS y Ubuntu; en Linux, si no está, `wget`).

use std::path::Path;
use std::process::Command;
use std::time::Duration;

use std::sync::atomic::{AtomicU32, Ordering};

/// Versión nueva disponible (0 = ninguna).
static AVAILABLE: AtomicU32 = AtomicU32::new(0);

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

/// Versión que no arrancó y se deshizo: no se vuelve a intentar.
static BAD: AtomicU32 = AtomicU32::new(0);
static BUSY: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

fn is_bad(build: u32) -> bool {
    #[cfg(relevo)]
    if crate::launcher::is_bad(build) {
        return true;
    }
    build == BAD.load(Ordering::Relaxed)
}

/// «Actualizar ahora» del menú del icono.
pub fn apply_now() {
    std::thread::spawn(|| {
        if let Err(e) = apply() {
            crate::log::line(&format!("Actualización: {e}"));
            crate::tray::notify("No se ha podido actualizar SDM Escritorio", &format!("{e}. Lo vuelvo a intentar más tarde."));
        }
    });
}

/// De dónde se bajan. `SDM_BASE` solo existe al compilar la copia de las pruebas (pruebas/actualizar.py).
const TEST: Option<&str> = option_env!("SDM_BASE");
const BASE: &str = match TEST {
    Some(b) => b,
    None => "https://github.com/juangarant/StreamDeckMovil/releases/download/desktop-dev/",
};

/// Número de compilación (lo pone GitHub al compilar; 0 = compilada a mano: no se actualiza).
pub fn build() -> u32 {
    option_env!("SDM_BUILD").and_then(|s| s.trim().parse().ok()).unwrap_or(0)
}

pub fn start() {
    if build() == 0 {
        return;
    }
    let _ = std::thread::Builder::new().name("sdm-actualizar".into()).spawn(|| {
        std::thread::sleep(Duration::from_secs(MINUTE + 1));
        // Un minuto funcionando bien: la copia anterior ya no hace falta.
        #[cfg(relevo)]
        crate::launcher::clean(build());
        #[cfg(not(relevo))]
        if let Ok(exe) = std::env::current_exe() {
            let _ = std::fs::remove_file(exe.with_extension("old"));
        }
        let (tx, rx) = std::sync::mpsc::channel();
        if let Ok(mut g) = ASK.lock() {
            *g = Some(tx);
        }
        let mut next = 0u64; // segundos hasta la próxima consulta
        let mut since = 0u64; // segundos desde la última
        let mut hold = 0u64; // tras una instalación fallida, segundos hasta volver a intentarlo
        let mut manual = false;
        let mut was_connected = crate::link::is_connected();
        loop {
            // Al enchufar el móvil también se mira (como mucho cada 10 minutos).
            let connected = crate::link::is_connected();
            let plugged = connected && !was_connected && since >= 600;
            // Dos vueltas seguidas sin móvil (o recién abierta): un cable que se mueve un instante no cuenta.
            let away = !connected && !was_connected;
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
            if available() > 0 && hold == 0 && away && !crate::link::is_connected() {
                if let Err(e) = apply() {
                    crate::log::line(&format!("Actualización: {e}"));
                    hold = 600;
                }
            }
            manual = rx.recv_timeout(Duration::from_secs(MINUTE)).is_ok();
            let step = if manual { 0 } else { 60 };
            next = next.saturating_sub(step);
            hold = hold.saturating_sub(step);
            since += step;
        }
    });
}

/// En la copia de las pruebas, los minutos pasan en 2 segundos.
const MINUTE: u64 = if TEST.is_some() { 2 } else { 60 };

/// Solo conexiones cifradas y con certificado comprobado (en las pruebas, un servidor de este mismo ordenador).
const PROTO: &str = if TEST.is_some() { "=http" } else { "=https" };

fn fetch_text(url: &str) -> Result<String, String> {
    for c in [tool("curl", &["-q", "-fsSL", "--proto", PROTO, "--proto-redir", PROTO, "--max-time", "20", url]), tool("wget", &["--no-config", "--https-only", "-qO-", "--timeout=20", url])] {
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
    let ok = tool("curl", &["-q", "-fsSL", "--proto", PROTO, "--proto-redir", PROTO, "--max-time", "300", "-o", &d, url]).status().map(|s| s.success()).unwrap_or(false)
        || tool("wget", &["--no-config", "--https-only", "-q", "--timeout=60", "-O", &d, url]).status().map(|s| s.success()).unwrap_or(false);
    if ok { Ok(()) } else { Err("no se pudo descargar la versión nueva".into()) }
}

fn tool(prog: &str, args: &[&str]) -> Command {
    let mut c = crate::system::tool(prog);
    c.args(args);
    c
}

/// Suma SHA-256 que GitHub publica para un archivo de la versión: «<suma>  <archivo>» en cada línea.
fn published_sum(list: &str, asset: &str) -> Option<String> {
    list.lines().find_map(|l| {
        let (sum, name) = l.split_once(char::is_whitespace)?;
        (name.trim().trim_start_matches('*') == asset && sum.len() == 64).then(|| sum.to_ascii_lowercase())
    })
}

fn file_sum(p: &Path) -> Result<String, String> {
    use sha2::{Digest, Sha256};
    let data = std::fs::read(p).map_err(|e| e.to_string())?;
    Ok(Sha256::digest(&data).iter().map(|b| format!("{b:02x}")).collect())
}

/// Mira si hay versión nueva. `manual`: lo ha pedido el usuario, así que se le contesta siempre.
fn check(manual: bool) -> Result<(), String> {
    let latest: u32 = fetch_text(&format!("{BASE}build-escritorio.txt"))?.trim().parse().map_err(|_| "versión publicada no válida")?;
    if latest <= build() || is_bad(latest) {
        AVAILABLE.store(0, Ordering::Relaxed);
        crate::tray::changed();
        if manual {
            crate::tray::notify("SDM Escritorio está al día", &format!("Tienes la última versión (compilación {}).", build()));
        }
        return Ok(());
    }
    let first = AVAILABLE.swap(latest, Ordering::Relaxed) != latest;
    crate::tray::changed();
    if !first && !manual {
        return Ok(());
    }
    crate::log::line(&format!("Actualización: hay una versión nueva ({} → {latest})", build()));
    if crate::link::is_connected() {
        crate::tray::notify("Hay una versión nueva de SDM Escritorio", "Se instalará sola al desenchufar el móvil. Si quieres ya: menú del icono → «Actualizar ahora».");
    }
    Ok(())
}

/// Descarga e instala la versión nueva y reinicia la app.
fn apply() -> Result<(), String> {
    let latest = available();
    if latest == 0 || BUSY.swap(true, Ordering::Relaxed) {
        return Ok(());
    }
    let r = install(latest);
    BUSY.store(false, Ordering::Relaxed);
    r
}

/// Descarga un archivo de la versión publicada y comprueba que es exactamente ese: ni cortado, ni de otra
/// versión, ni una página de error.
fn download(asset: &str, new: &Path) -> Result<(), String> {
    let _ = std::fs::remove_file(new);
    fetch_file(&format!("{BASE}{asset}"), new)?;
    let want = fetch_text(&format!("{BASE}sumas-escritorio.txt")).ok().and_then(|t| published_sum(&t, asset));
    let got = file_sum(new)?;
    if want.as_deref() != Some(got.as_str()) {
        let _ = std::fs::remove_file(new);
        return Err("la descarga no coincide con la versión publicada".into());
    }
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let _ = std::fs::set_permissions(new, std::fs::Permissions::from_mode(0o755));
    }
    Ok(())
}

#[cfg(relevo)]
fn install(latest: u32) -> Result<(), String> {
    let new = crate::launcher::staging(latest).map_err(|e| e.to_string())?;
    download("sdm-escritorio-mac", &new)?;
    crate::launcher::store(latest, &new).map_err(|e| e.to_string())?;
    crate::log::line(&format!("Actualización: instalada la versión {latest}; reiniciando"));
    crate::launcher::restart()
}

#[cfg(not(relevo))]
fn install(latest: u32) -> Result<(), String> {
    let asset = if cfg!(windows) { "sdm-escritorio-windows.exe" } else { "sdm-escritorio-linux" };
    let exe = std::env::current_exe().map_err(|e| e.to_string())?;
    let new = exe.with_extension("new");
    download(asset, &new)?;
    // La copia que está funcionando no se puede sobrescribir, pero sí cambiar de nombre: pasa a .old, y de
    // ahí se recupera si algo sale mal.
    let old = exe.with_extension("old");
    let _ = std::fs::remove_file(&old);
    std::fs::rename(&exe, &old).map_err(|e| e.to_string())?;
    let undo = |why: String| {
        let _ = std::fs::remove_file(&exe);
        let _ = std::fs::rename(&old, &exe);
        BAD.store(latest, Ordering::Relaxed);
        AVAILABLE.store(0, Ordering::Relaxed);
        crate::tray::changed();
        why
    };
    if let Err(e) = std::fs::rename(&new, &exe) {
        return Err(undo(e.to_string()));
    }
    crate::log::line(&format!("Actualización: instalada la versión {latest}; reiniciando"));
    // La nueva copia pide a esta que se cierre (por el puerto de control) y sigue ella. Si se cierra ella
    // antes, es que no funciona: se vuelve a la anterior.
    let mut child = Command::new(&exe).arg("--actualizado").spawn().map_err(|e| undo(e.to_string()))?;
    for _ in 0..100 {
        std::thread::sleep(Duration::from_millis(100));
        if let Ok(Some(st)) = child.try_wait() {
            return Err(undo(format!("la versión {latest} no arranca ({st}); sigo con la {}", build())));
        }
    }
    crate::quit(0)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn sumas() {
        let h = "a".repeat(64);
        let t = format!("{h}  sdm-escritorio-linux\n{}  otro\ncorta  sdm-mal\n", "B".repeat(64));
        assert_eq!(published_sum(&t, "sdm-escritorio-linux"), Some(h));
        assert_eq!(published_sum(&t, "otro"), Some("b".repeat(64)));
        assert_eq!(published_sum(&t, "sdm-mal"), None);
        assert_eq!(published_sum(&t, "sdm-escritorio"), None);
        let p = std::env::temp_dir().join(format!("sdm-suma-{}", std::process::id()));
        std::fs::write(&p, b"abc").unwrap();
        assert_eq!(file_sum(&p).unwrap(), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        let _ = std::fs::remove_file(p);
    }
}
