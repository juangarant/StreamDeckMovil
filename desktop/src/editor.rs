//! El editor del móvil en http://localhost:7880. Los navegadores marcan «No es seguro» cualquier web sin
//! certificado, menos las de este mismo ordenador (localhost). Aquí solo se pasan los datos, tal cual,
//! entre el navegador y el móvil por el cable: el móvil sigue comprobando que las peticiones sean de su
//! propia página. Solo escucha en 127.0.0.1: nadie de la red puede entrar.

use std::io::{Read, Write};
use std::net::{Shutdown, SocketAddr, TcpListener, TcpStream};
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Duration;

const PORT: u16 = 7880;
static READY: AtomicBool = AtomicBool::new(false);

/// Dirección para abrir el editor; si el puerto está ocupado por otro programa, la del móvil.
pub fn url() -> &'static str {
    // «movil»: los móviles con una versión anterior no reconocen localhost como su editor.
    if READY.load(Ordering::Relaxed) { "http://localhost:7880/?movil=1" } else { "http://192.168.77.1" }
}

pub fn start() {
    let _ = std::thread::Builder::new().name("sdm-editor".into()).spawn(|| {
        // Al actualizarse, la copia anterior puede tardar un momento en soltar el puerto.
        let listener = (0..20).find_map(|i| {
            if i > 0 {
                std::thread::sleep(Duration::from_millis(500));
            }
            TcpListener::bind(("127.0.0.1", PORT)).ok()
        });
        let Some(l) = listener else {
            crate::log::line("Editor: el puerto 7880 está ocupado; se abrirá en http://192.168.77.1");
            return;
        };
        READY.store(true, Ordering::Relaxed);
        for c in l.incoming().flatten() {
            let _ = std::thread::Builder::new().stack_size(128 * 1024).spawn(move || serve(c));
        }
    });
}

fn serve(mut browser: TcpStream) {
    let phone = if crate::link::is_connected() {
        TcpStream::connect_timeout(&SocketAddr::new(crate::link::phone_ip(), PORT), Duration::from_secs(3)).ok()
    } else {
        None
    };
    let Some(mut phone) = phone else {
        // Se lee la petición antes de contestar: si no, el navegador muestra un error de conexión.
        let _ = browser.set_read_timeout(Some(Duration::from_secs(5)));
        let _ = browser.read(&mut [0u8; 8192]);
        let body = "<!doctype html><html lang=es><meta charset=utf-8><meta http-equiv=refresh content=3><title>SDM</title>\
<body style=\"background:#000;color:#fff;font:18px system-ui;display:grid;place-items:center;height:95vh\">Enchufa el móvil al ordenador: el editor se abrirá solo.";
        let _ = write!(browser, "HTTP/1.1 503 Service Unavailable\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}", body.len());
        return;
    };
    let (Ok(mut b2), Ok(mut p2)) = (browser.try_clone(), phone.try_clone()) else { return };
    // Si se desenchufa el móvil a mitad, la conexión no se queda colgada.
    let _ = phone.set_read_timeout(Some(Duration::from_secs(60)));
    let up = std::thread::Builder::new().stack_size(128 * 1024).spawn(move || {
        let _ = std::io::copy(&mut b2, &mut p2);
        let _ = p2.shutdown(Shutdown::Write);
    });
    let _ = std::io::copy(&mut phone, &mut browser);
    let _ = browser.shutdown(Shutdown::Both);
    let _ = phone.shutdown(Shutdown::Both);
    if let Ok(t) = up {
        let _ = t.join();
    }
}
