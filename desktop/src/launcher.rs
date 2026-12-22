//! Mac: cómo se actualiza sola la app sin que macOS vuelva a pedir permisos.
//!
//! macOS da el permiso de «red local» (sin él no se puede hablar con el móvil) a la app que está en
//! Aplicaciones. Si la app se cambiase a sí misma, macOS cortaría la conexión y volvería a preguntar en cada
//! actualización (comprobado en macOS 26). Así que la app de Aplicaciones no se toca nunca y son dos procesos:
//!  - la app, que solo abre el programa, con sus mismos permisos, y espera sin gastar nada;
//!  - el programa, que lo hace todo. Es el que trae la app o, si se ha descargado una versión más nueva, ese:
//!    se guardan en «Application Support/SDM/versiones/<compilación>».
//!
//! Si una versión no funciona se aparta y se abre la anterior; como mal menor, siempre queda la de la app.
//! Lo de la app (este archivo) solo cambia descargándola de nuevo: cuanto menos haga, mejor.

use std::io::Write;
use std::os::unix::process::ExitStatusExt;
use std::path::{Path, PathBuf};
use std::process::{ChildStdin, Command, ExitStatus, Stdio};
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

/// Con este código de salida, el programa pide a la app que abra la versión más nueva.
const RESTART: i32 = 75;
/// Dónde está la app: se lo dice ella al programa que abre.
const APP: &str = "SDM_APP";
static APP_EXE: OnceLock<PathBuf> = OnceLock::new();
static SINCE: OnceLock<Instant> = OnceLock::new();
/// Nombre del programa: macOS lo enseña al pedir el permiso de «red local» («¿Permitir que SDM…?»).
const PROGRAM: &str = "SDM";

/// La app tal como está en Aplicaciones.
pub fn app_exe() -> std::io::Result<PathBuf> {
    APP_EXE.get().cloned().map_or_else(std::env::current_exe, Ok)
}

/// Cuánto lleva abierto el programa.
pub fn up_time() -> Duration {
    SINCE.get().map(Instant::elapsed).unwrap_or_default()
}

pub fn versions() -> PathBuf {
    crate::install::data_dir().join("versiones")
}

fn program(dir: &Path, build: u32) -> PathBuf {
    dir.join(build.to_string()).join(PROGRAM)
}

/// El programa que trae la app. Es el mismo que se publica para las actualizaciones: un archivo aparte.
fn own(app: &Path) -> PathBuf {
    let helper = app.parent().and_then(Path::parent).map(|contents| contents.join("Helpers").join(PROGRAM));
    helper.filter(|p| p.is_file()).unwrap_or_else(|| app.to_path_buf())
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

/// Por aquí le habla la app a su programa (su entrada estándar). Si la app se cierra, se corta y él lo nota.
static TALK: Mutex<Option<ChildStdin>> = Mutex::new(None);

/// Si esto es la app: abre su programa, lo cuida y no vuelve. Si es el programa, sigue adelante.
pub fn run(args: &[String]) {
    if let Some(app) = std::env::var_os(APP) {
        std::env::remove_var(APP); // que no lo hereden las apps que abra
        let _ = (APP_EXE.set(app.into()), SINCE.set(Instant::now()));
        listen();
        return;
    }
    let (mine, Ok(me)) = (crate::update::build(), std::env::current_exe()) else { return };
    if mine == 0 {
        return; // compilada a mano: todo en un proceso
    }
    let args = args.to_vec();
    std::thread::spawn(move || crate::quit(supervise(mine, &me, args)));
    attend();
    loop {
        std::thread::park(); // nunca debe seguir adelante: habría dos programas
    }
}

/// Abre el programa más nuevo que funcione, y otra vez si se cae. Devuelve el código con el que cerrar la app.
fn supervise(mine: u32, me: &Path, mut args: Vec<String>) -> i32 {
    let dir = versions();
    let mut fails = (0, 0); // (versión, veces seguidas que no ha funcionado)
    loop {
        let newer = newest(&dir, mine);
        let build = newer.unwrap_or(mine);
        if fails.0 != build {
            fails = (build, 0);
        }
        let exe = newer.map_or_else(|| own(me), |b| program(&dir, b));
        let t = Instant::now();
        let r = Command::new(exe).args(&args).env(APP, me).stdin(Stdio::piped()).spawn().and_then(|mut c| {
            if let Ok(mut talk) = TALK.lock() {
                *talk = c.stdin.take();
            }
            c.wait()
        });
        args.clear();
        match r.as_ref().map_or(End::Broken, |st| how(*st, t.elapsed())) {
            End::Closed => return 0,
            End::Restart => {
                args.push("--actualizado".into());
                continue;
            }
            End::Crashed => fails.1 = 0,
            End::Broken => fails.1 += 1,
        }
        let why = r.map(|s| s.to_string()).unwrap_or_else(|e| e.to_string());
        crate::log::line(&format!("La versión {build} se ha cerrado sola ({why})"));
        if newer.is_none() && fails.1 >= 5 {
            return 1; // la de la propia app tampoco funciona: no hay más que probar
        }
        // A la segunda no hay duda: se aparta y se abre la anterior.
        if newer.is_some() && fails.1 >= 2 {
            crate::log::line(&format!("La versión {build} no funciona: sigo con la anterior"));
            let (from, to) = (dir.join(build.to_string()), set_aside(&dir, build));
            let _ = std::fs::remove_dir_all(&to);
            if std::fs::rename(&from, &to).is_err() && std::fs::remove_dir_all(&from).is_err() {
                return 1;
            }
        }
        std::thread::sleep(Duration::from_secs(1));
    }
}

/// La app atiende a macOS: si no contestase, al hacer doble clic en ella estando ya abierta saldría un error.
#[cfg(target_os = "macos")]
fn attend() {
    use objc2::rc::Retained;
    use objc2::runtime::{NSObject, NSObjectProtocol, ProtocolObject};
    use objc2::{define_class, msg_send, MainThreadMarker, MainThreadOnly};
    use objc2_app_kit::{NSApplication, NSApplicationActivationPolicy, NSApplicationDelegate};

    define_class!(
        #[unsafe(super(NSObject))]
        #[thread_kind = MainThreadOnly]
        #[name = "SDMApp"]
        struct Portero;

        unsafe impl NSObjectProtocol for Portero {}

        unsafe impl NSApplicationDelegate for Portero {
            // La han abierto otra vez: que lo diga el programa.
            #[unsafe(method(applicationShouldHandleReopen:hasVisibleWindows:))]
            fn otra_vez(&self, _app: &NSApplication, _ventanas: bool) -> bool {
                tell(OPENED);
                false
            }
        }
    );

    let Some(mtm) = MainThreadMarker::new() else { return };
    let app = NSApplication::sharedApplication(mtm);
    app.setActivationPolicy(NSApplicationActivationPolicy::Accessory); // sin icono en el Dock
    let porter: Retained<Portero> = unsafe { msg_send![Portero::alloc(mtm), init] };
    app.setDelegate(Some(ProtocolObject::from_ref(&*porter)));
    app.run();
}

/// En Linux esto solo se compila para las pruebas.
#[cfg(not(target_os = "macos"))]
fn attend() {
    unsafe { libc::signal(libc::SIGUSR1, again as *const () as usize) };
    extern "C" fn again(_: i32) {
        tell(OPENED);
    }
}

/// Mensaje de la app al programa: la han abierto otra vez.
const OPENED: &str = "abrir";

fn tell(what: &str) {
    if let Ok(mut talk) = TALK.lock() {
        if let Some(w) = talk.as_mut() {
            let _ = w.write_all(format!("{what}\n").as_bytes());
        }
    }
}

/// El programa escucha a la app. Si ella se cierra, él también: sin ella no tendría sus permisos.
fn listen() {
    let _ = std::thread::Builder::new().name("sdm-app".into()).stack_size(128 * 1024).spawn(|| {
        for l in std::io::stdin().lines() {
            match l.as_deref() {
                Ok(OPENED) => crate::install::opened_again(),
                Ok(_) => {} // algo de una app más nueva
                Err(_) => break,
            }
        }
        crate::log::line("Cerrando: se ha cerrado la app");
        crate::quit(0);
    });
}

/// Cierra el programa para que la app abra la versión más nueva.
pub fn restart() -> ! {
    crate::quit(RESTART)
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
    Ok(dir.join(PROGRAM))
}

/// Un rato funcionando bien: las versiones viejas ya no hacen falta. La anterior a esta se queda, por si acaso.
pub fn clean(build: u32) {
    clean_in(&versions(), build);
}

fn clean_in(dir: &Path, build: u32) {
    let names = || std::fs::read_dir(dir).into_iter().flatten().flatten().map(|e| e.file_name().to_string_lossy().into_owned());
    let previous = names().filter_map(|n| n.parse::<u32>().ok()).filter(|b| *b < build).max();
    for name in names() {
        let number = name.split('.').next().and_then(|n| n.parse::<u32>().ok());
        let keep = number.is_some_and(|b| b >= build || (Some(b) == previous && !name.contains('.')));
        if !keep || name.ends_with(".nueva") {
            let _ = std::fs::remove_dir_all(dir.join(name));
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
                std::fs::write(d.join(v).join(PROGRAM), "x").unwrap();
            }
        }
        assert_eq!(newest(&d, 20), Some(21)); // la 100 está vacía, la 30 no funcionaba
        assert_eq!(newest(&d, 21), None);
        assert_eq!(newest(&d.join("no"), 1), None);
        clean_in(&d, 21);
        let mut left: Vec<_> = std::fs::read_dir(&d).unwrap().map(|e| e.unwrap().file_name().into_string().unwrap()).collect();
        left.sort();
        assert_eq!(left, ["100", "21", "30.mal", "9"]); // la 9 era la anterior; la 30 se recuerda para no repetirla
        clean_in(&d, 30);
        assert!(!d.join("9").exists() && d.join("21").exists());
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
