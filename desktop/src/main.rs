// Sin ventana de consola en Windows: la app trabaja en segundo plano.
#![cfg_attr(windows, windows_subsystem = "windows")]
//! SDM Escritorio: complemento opcional del ordenador para el panel SDM del móvil.
//!
//! El móvil funciona solo, sin nada instalado. Con esta app, además puede abrir programas sin que se
//! vea nada, reproducir sonidos por la salida de audio del ordenador, cambiar de página según la app
//! que tengas delante y controlar el micrófono del sistema.
//!
//! Diseño para gastar lo mínimo:
//! - Es ella la que se conecta al móvil por la red del cable (192.168.77.1): no abre puertos hacia
//!   fuera, así que el firewall no pregunta nada.
//! - Sin motor web ni interfaz: hilos que esperan bloqueados (0 % de CPU en reposo).
//! - La salida de audio solo se abre mientras suena algo; de la app activa avisan Windows y macOS.
//!
//! Seguridad: solo obedece al móvil que está al otro lado del cable (net.rs), solo abre programas de la
//! lista de instalados, webs http(s) y carpetas locales, y solo escucha en este mismo ordenador.

mod active;
mod apps;
#[cfg(feature = "audio")]
mod audio;
mod copias;
mod editor;
mod icon;
mod install;
#[cfg(relevo)]
mod launcher;
mod link;
mod live;
mod log;
mod media;
mod mixer;
mod net;
mod output;
#[cfg(target_os = "linux")]
mod pulse;
mod same;
mod stats;
mod system;
mod tray;
mod update;

use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::time::Duration;

pub const VERSION: &str = env!("CARGO_PKG_VERSION");
/// Puerto local que marca que SDM ya está funcionando (una sola copia a la vez).
const LOCK_PORT: u16 = 47881;

/// Cierra la app ya. Sin despedidas: hay varios hilos trabajando (el icono, el sonido) y recogerlos podría
/// acabar mal; no hay nada que guardar.
pub fn quit(code: i32) -> ! {
    #[cfg(unix)]
    unsafe {
        libc::_exit(code)
    }
    #[cfg(windows)]
    std::process::exit(code)
}

fn main() {
    harden();
    // Un fallo inesperado deja rastro en el registro (la app no tiene consola).
    std::panic::set_hook(Box::new(|i| log::line(&format!("Fallo interno: {i}"))));

    let args: Vec<String> = std::env::args().skip(1).collect();
    let has = |a: &str| args.iter().any(|x| x == a);

    #[cfg(all(unix, not(target_os = "macos")))]
    if let Some(i) = args.iter().position(|a| a == "--icono") {
        use std::io::Write;
        let png = args.get(i + 1).and_then(|p| icon::svg(std::path::Path::new(p)));
        let _ = std::io::stdout().write_all(&png.unwrap_or_default());
        return;
    }
    if has("--red") {
        println!("{}", net::describe());
        return;
    }
    if has("--desinstalar") {
        let _lock = acquire_lock(); // cierra la que esté funcionando y espera a que acabe
        install::uninstall(has("--silencio"));
        return;
    }

    #[cfg(target_os = "macos")]
    if install::must_move() {
        return;
    }
    // Mac: la app abre su programa (el suyo o uno más nuevo) y espera. De aquí en adelante, es el programa.
    #[cfg(relevo)]
    launcher::run(&args);

    // Una sola copia: si ya hay otra (p. ej. una versión anterior), se le pide que se cierre.
    let lock = match acquire_lock() {
        Some(l) => l,
        None => {
            log::line("Ya hay otra copia de SDM funcionando y no se ha cerrado");
            return;
        }
    };

    // Primera vez (o versión nueva): se copia a su sitio, se pone a arrancar con el ordenador y se
    // abre desde ahí. Esta copia (la descargada) se cierra.
    match install::ensure() {
        install::Next::Continue => {}
        install::Next::Relaunch(exe) => {
            drop(lock);
            match std::process::Command::new(&exe).arg("--bienvenida").spawn() {
                Ok(_new) => {
                    // A esta la acaba de abrir alguien, y puede ponerse delante: le cede el sitio a la bienvenida, que la enseña la otra.
                    #[cfg(windows)]
                    let _ = unsafe { windows::Win32::UI::WindowsAndMessaging::AllowSetForegroundWindow(_new.id()) };
                    return;
                }
                Err(e) => {
                    log::line(&format!("No se pudo abrir la copia instalada ({e}); sigo desde aquí"));
                    match acquire_lock() {
                        Some(l) => return run(l, true),
                        None => return,
                    }
                }
            }
        }
    }
    run(lock, has("--bienvenida"));
}

fn run(lock: TcpListener, welcome: bool) {
    log::line(&format!("SDM Escritorio {VERSION} arranca ({})", system::OS));
    // Otra copia (una versión nueva o el desinstalador) puede pedir que esta se cierre.
    std::thread::Builder::new()
        .name("sdm-control".into())
        .spawn(move || loop {
            let Ok((s, _)) = lock.accept() else {
                std::thread::sleep(Duration::from_millis(100)); // un fallo que se repite no puede ocupar el procesador
                continue;
            };
            let mut line = String::new();
            let _ = s.set_read_timeout(Some(Duration::from_secs(2)));
            if BufReader::new((&s).take(64)).read_line(&mut line).is_ok() && line.trim() == "salir" {
                log::line("Cerrando: lo pide otra copia de SDM");
                quit(0);
            }
        })
        .ok();
    #[cfg(target_os = "macos")]
    let welcome = install::first_time() || welcome;
    if welcome {
        install::welcome();
    }
    if std::env::args().any(|a| a == "--actualizado") {
        std::thread::spawn(|| {
            std::thread::sleep(Duration::from_secs(3)); // que el icono ya esté puesto
            tray::notify("SDM Escritorio se ha actualizado", &format!("Ya tienes la versión {}.", update::build()));
        });
    }
    // Abierta a mano (desde el menú Inicio o el de aplicaciones), y no por el ordenador al encenderse.
    if std::env::args().any(|a| a == "--abierta") {
        std::thread::spawn(|| {
            for _ in 0..16 {
                std::thread::sleep(Duration::from_millis(250)); // que le dé tiempo a encontrar el móvil
                if link::is_connected() {
                    break;
                }
            }
            tray::show_up();
        });
    }
    update::start();
    mixer::start();
    editor::start();
    #[cfg(all(unix, not(target_os = "macos")))]
    std::thread::spawn(|| {
        std::thread::sleep(Duration::from_secs(4)); // que el icono ya esté puesto (por el aviso)
        install::gnome_extension();
    });
    // La conexión con el móvil va en su hilo; el hilo principal atiende el icono (en Mac tiene que ser este).
    // Un fallo interno queda en el registro y se vuelve a empezar: nunca se queda sin conexión para siempre.
    let _ = std::thread::Builder::new().name("sdm-movil".into()).spawn(|| loop {
        let _ = std::panic::catch_unwind(link::run_forever);
        std::thread::sleep(Duration::from_secs(1));
    });
    #[cfg(all(unix, not(target_os = "macos")))]
    active::start();
    tray::run();
}

/// Windows busca las bibliotecas primero en la carpeta de la app: si alguien deja una con el nombre de una
/// del sistema en Descargas, se cargaría esa. Aquí se limita a las del sistema.
fn harden() {
    #[cfg(windows)]
    unsafe {
        use windows::Win32::System::LibraryLoader::{SetDefaultDllDirectories, LOAD_LIBRARY_SEARCH_SYSTEM32};
        let _ = SetDefaultDllDirectories(LOAD_LIBRARY_SEARCH_SYSTEM32);
    }
}

fn acquire_lock() -> Option<TcpListener> {
    if let Ok(l) = TcpListener::bind(("127.0.0.1", LOCK_PORT)) {
        return Some(l);
    }
    quit_running();
    for _ in 0..30 {
        std::thread::sleep(Duration::from_millis(100));
        if let Ok(l) = TcpListener::bind(("127.0.0.1", LOCK_PORT)) {
            return Some(l);
        }
    }
    None
}

/// Pide a la copia que esté funcionando que se cierre.
fn quit_running() {
    let addr = std::net::SocketAddr::from(([127, 0, 0, 1], LOCK_PORT));
    if let Ok(mut s) = TcpStream::connect_timeout(&addr, Duration::from_millis(500)) {
        let _ = s.write_all(b"salir\n");
    }
}
