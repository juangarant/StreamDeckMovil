//! Mac: cómo se actualiza sola la app sin que macOS vuelva a pedir permisos.
//!
//! macOS da el permiso de «red local» (sin él no se puede hablar con el móvil) a la app que está en
//! Aplicaciones. Si la app se cambiase a sí misma, macOS cortaría la conexión y volvería a preguntar en cada
//! actualización (comprobado en macOS 26). Así que la app de Aplicaciones no se toca nunca: las versiones
//! nuevas se guardan en «Application Support/SDM/versiones/<compilación>» y ella abre la más nueva como un
//! programa suyo, con sus mismos permisos, y se queda esperando sin gastar nada.
//!
//! Si una versión no funciona se aparta y se abre la anterior; como mal menor, siempre queda la propia app.

use std::os::unix::process::{parent_id, CommandExt, ExitStatusExt};
use std::path::{Path, PathBuf};
use std::process::{Command, ExitStatus};
use std::time::{Duration, Instant};

/// Con este código de salida, el programa pide a la app que abra la versión más nueva.
const RESTART: i32 = 75;
/// Dónde está la app: se lo dice ella al programa que abre.
const APP: &str = "SDM_APP";

/// La app tal como está en Aplicaciones.
pub fn app_exe() -> std::io::Result<PathBuf> {
    match std::env::var_os(APP) {
        Some(p) => Ok(p.into()),
        None => std::env::current_exe(),
    }
}

pub fn versions() -> PathBuf {
    crate::install::data_dir().join("versiones")
}

fn program(dir: &Path, build: u32) -> PathBuf {
    dir.join(build.to_string()).join("sdm-escritorio")
}

/// Carpeta de una versión que se probó y no funcionaba.
fn set_aside(dir: &Path, build: u32) -> PathBuf {
    dir.join(format!("{build}.mal"))
}

pub fn is_bad(build: u32) -> bool {
    set_aside(&versions(), build).exists()
}

/// La versión guardada más nueva, si es posterior a `than`.
fn newest(dir: &Path, than: u32) -> Option<u32> {
    let all = std::fs::read_dir(dir).ok()?.flatten().filter_map(|e| e.file_name().to_str()?.parse::<u32>().ok());
    all.filter(|b| *b > than && program(dir, *b).is_file()).max()
}

#[derive(Debug, PartialEq)]
enum End {
    /// Pide que se abra la versión más nueva.
    Restart,
    /// Lo ha cerrado el usuario, el sistema u otra copia de SDM.
    Closed,
    /// Funcionaba y se ha caído.
    Crashed,
    /// No ha llegado a funcionar.
    Broken,
}

fn how(st: ExitStatus, ran: Duration) -> End {
    // Tres minutos: da tiempo a que haya hecho de todo, también buscar actualizaciones (al minuto).
    let early = ran < Duration::from_secs(180);
    match (st.code(), st.signal()) {
        (Some(RESTART), _) => End::Restart,
        (Some(0), _) | (_, Some(libc::SIGTERM | libc::SIGINT | libc::SIGHUP | libc::SIGQUIT)) => End::Closed,
        // macOS mata así, nada más abrirlo, a un programa estropeado. Más tarde es «Forzar salida».
        (_, Some(libc::SIGKILL)) if ran > Duration::from_secs(10) => End::Closed,
        _ if early => End::Broken,
        _ => End::Crashed,
    }
}

/// Si hay una versión más nueva que esta app, la abre y espera hasta que se cierre. Devuelve `false` si no hay
/// ninguna (o ninguna funciona): entonces sigue la propia app.
pub fn run(args: &[String]) -> bool {
    let mine = crate::update::build();
    let Ok(me) = std::env::current_exe() else { return false };
    if mine == 0 || std::env::var_os(APP).is_some() {
        return false;
    }
    let dir = versions();
    let mut args = args.to_vec();
    let mut fails = (0, 0); // (versión, veces seguidas que no ha funcionado)
    while let Some(build) = newest(&dir, mine) {
        if fails.0 != build {
            fails = (build, 0);
        }
        let t = Instant::now();
        let r = Command::new(program(&dir, build)).args(&args).env(APP, &me).status();
        let end = match &r {
            Ok(st) => how(*st, t.elapsed()),
            Err(_) => End::Broken,
        };
        args.clear();
        match end {
            End::Closed => return true,
            End::Restart => {
                args.push("--actualizado".into());
                continue;
            }
            End::Crashed => fails.1 = 0,
            End::Broken => fails.1 += 1,
        }
        let why = r.map(|s| s.to_string()).unwrap_or_else(|e| e.to_string());
        crate::log::line(&format!("La versión {build} se ha cerrado sola ({why})"));
        // A la segunda no hay duda: se aparta y se abre la anterior.
        if fails.1 >= 2 {
            crate::log::line(&format!("La versión {build} no funciona: sigo con la anterior"));
            let (from, to) = (dir.join(build.to_string()), set_aside(&dir, build));
            let _ = std::fs::remove_dir_all(&to);
            if std::fs::rename(&from, &to).is_err() && std::fs::remove_dir_all(&from).is_err() {
                return false;
            }
        }
        std::thread::sleep(Duration::from_secs(1));
    }
    false
}

/// Cierra este programa para que se abra la versión más nueva. Solo vuelve si no se puede.
pub fn restart() -> String {
    if std::env::var_os(APP).is_some() && parent_id() != 1 {
        // La app está esperando y abre la nueva. Sin despedidas: el icono y el sonido funcionan en otros hilos.
        unsafe { libc::_exit(RESTART) };
    }
    // Esta es la propia app (o ya no hay quien espere): empieza de nuevo y ella encuentra la versión nueva.
    match app_exe() {
        Ok(app) => Command::new(app).arg("--actualizado").env_remove(APP).exec().to_string(),
        Err(e) => e.to_string(),
    }
}

/// Guarda una versión descargada (y ya comprobada) para que se abra en el próximo arranque.
pub fn store(build: u32, file: &Path) -> std::io::Result<()> {
    let to = versions().join(build.to_string());
    let from = file.parent().ok_or(std::io::ErrorKind::NotFound)?;
    let _ = std::fs::remove_dir_all(&to);
    std::fs::rename(from, to)
}

/// Carpeta en la que se descarga una versión, antes de comprobarla. Tiene dentro el programa con su nombre.
pub fn staging(build: u32) -> std::io::Result<PathBuf> {
    let dir = versions().join(format!("{build}.nueva"));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(&dir)?;
    Ok(dir.join("sdm-escritorio"))
}

/// Un rato funcionando bien: las versiones anteriores ya no hacen falta.
pub fn clean(build: u32) {
    let Ok(rd) = std::fs::read_dir(versions()) else { return };
    for e in rd.flatten() {
        let name = e.file_name().to_string_lossy().into_owned();
        let old = name.split('.').next().and_then(|n| n.parse::<u32>().ok()).is_none_or(|b| b < build);
        if old || name.ends_with(".nueva") {
            let _ = std::fs::remove_dir_all(e.path());
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn elige_la_mas_nueva() {
        let d = std::env::temp_dir().join(format!("sdm-versiones-{}", std::process::id()));
        for v in ["9", "21", "30.mal", "31.nueva", "vacia", "100"] {
            std::fs::create_dir_all(d.join(v)).unwrap();
            if v != "100" {
                std::fs::write(d.join(v).join("sdm-escritorio"), "x").unwrap();
            }
        }
        assert_eq!(newest(&d, 20), Some(21)); // la 100 está vacía, la 30 no funcionaba
        assert_eq!(newest(&d, 21), None);
        assert_eq!(newest(&d.join("no"), 1), None);
        std::fs::remove_dir_all(d).unwrap();
    }

    #[test]
    fn como_ha_terminado() {
        let (soon, late) = (Duration::from_secs(2), Duration::from_secs(300));
        let code = |c: i32| ExitStatus::from_raw(c << 8);
        assert_eq!(how(code(0), soon), End::Closed);
        assert_eq!(how(code(RESTART), late), End::Restart);
        assert_eq!(how(code(101), soon), End::Broken);
        assert_eq!(how(code(101), Duration::from_secs(70)), End::Broken); // falla al buscar actualizaciones
        assert_eq!(how(code(101), late), End::Crashed);
        assert_eq!(how(ExitStatus::from_raw(libc::SIGTERM), soon), End::Closed);
        assert_eq!(how(ExitStatus::from_raw(libc::SIGKILL), soon), End::Broken);
        assert_eq!(how(ExitStatus::from_raw(libc::SIGKILL), late), End::Closed);
        assert_eq!(how(ExitStatus::from_raw(libc::SIGSEGV), late), End::Crashed);
    }
}
