//! Conexión con el móvil por la red del cable. Es la app la que llama al móvil (192.168.77.1:7881):
//! así no abre ningún puerto hacia fuera y el firewall no pregunta. Si el móvil no está enchufado, mira
//! cada segundo y medio si ya lo está (sin tráfico: no gasta nada).
//!
//! Mensajes: una línea JSON por mensaje. El móvil pide («t» + «id») y la app responde con «reply».

use serde_json::{json, Value};
use std::io::{BufRead, BufReader, Read, Write};
use std::net::TcpStream;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;
use std::time::Duration;

/// Mensaje más largo que se acepta del móvil (los suyos son de unos cientos de bytes).
const MAX_LINE: u64 = 256 * 1024;

static CONNECTED: AtomicBool = AtomicBool::new(false);

/// ¿Está el móvil conectado? (para el icono)
pub fn is_connected() -> bool {
    CONNECTED.load(Ordering::Relaxed)
}

fn set_connected(on: bool) {
    CONNECTED.store(on, Ordering::Relaxed);
    crate::log::line(if on { "Conectado con el móvil" } else { "Desconectado del móvil" });
    crate::tray::changed();
}

/// Conexión actual para enviar (la usan también otros hilos: app activa, respuestas).
static OUT: Mutex<Option<TcpStream>> = Mutex::new(None);

pub fn send(v: &Value) {
    if let Ok(mut g) = OUT.lock() {
        if let Some(s) = g.as_mut() {
            let mut line = v.to_string();
            line.push('\n');
            if s.write_all(line.as_bytes()).is_err() {
                *g = None;
            }
        }
    }
}

pub fn run_forever() -> ! {
    let mut fails = 0u32;
    loop {
        if crate::net::on_cable() {
            match crate::net::dial(7881, Duration::from_millis(1500)) {
                Ok(s) => {
                    fails = 0;
                    session(s);
                }
                Err(e) => {
                    fails = fails.saturating_add(1);
                    if fails == 5 {
                        crate::log::line(&format!("El móvil está enchufado pero no contesta: {e}"));
                    }
                }
            }
        } else {
            fails = 0;
        }
        // Cada 1,5 s; solo si hay cable pero el móvil no contesta muchas veces, cada 5 s.
        std::thread::sleep(Duration::from_millis(if fails < 10 { 1500 } else { 5000 }));
    }
}

fn session(s: TcpStream) {
    let _ = s.set_nodelay(true);
    // Un móvil recién desenchufado no puede dejar colgado a quien escribe.
    let _ = s.set_write_timeout(Some(Duration::from_secs(5)));
    // El móvil contesta al saludo al momento: si en 5 s no dice nada, no es el móvil.
    let _ = s.set_read_timeout(Some(Duration::from_secs(5)));
    let reader = match s.try_clone() {
        Ok(r) => r,
        Err(_) => return,
    };
    if let Ok(mut g) = OUT.lock() {
        *g = Some(s);
    }
    send(&json!({ "t": "hello", "app": "sdm-escritorio", "version": crate::VERSION, "build": crate::update::build(), "os": crate::system::OS }));
    let mut r = BufReader::new(reader);
    let mut line = Vec::new();
    let mut connected = false;
    loop {
        line.clear();
        match r.by_ref().take(MAX_LINE).read_until(b'\n', &mut line) {
            Ok(n) if n > 0 && line.ends_with(b"\n") => {}
            _ => break, // cerrada, sin noticias o una línea desmesurada
        }
        let Ok(v) = serde_json::from_slice::<Value>(&line) else { continue };
        if !connected {
            // Solo cuenta como conectado cuando el móvil ha respondido de verdad.
            if v["t"].as_str().is_none() {
                break;
            }
            connected = true;
            set_connected(true);
            // Desde aquí, el móvil manda «ping» cada 10 s: si en 25 s no llega nada, la conexión está muerta.
            let _ = r.get_ref().set_read_timeout(Some(Duration::from_secs(25)));
        }
        handle(v);
    }
    if let Ok(mut g) = OUT.lock() {
        *g = None;
    }
    if connected {
        crate::active::set_watch(false);
        set_connected(false);
    }
}

fn reply(id: &Value, mut body: Value) {
    body["t"] = json!("reply");
    body["id"] = id.clone();
    send(&body);
}

fn result(r: Result<(), String>) -> Value {
    match r {
        Ok(()) => json!({ "ok": true }),
        Err(e) => json!({ "error": e }),
    }
}

/// Cada petición en su propio hilo: leer la conexión nunca espera a abrir una app o bajar un sonido.
fn handle(v: Value) {
    let t = v["t"].as_str().unwrap_or("").to_string();
    let id = v.get("id").cloned().unwrap_or(Value::Null);
    match t.as_str() {
        "ping" => send(&json!({ "t": "pong" })),
        "watch" => crate::active::set_watch(v["on"].as_bool().unwrap_or(false)),
        "stop_sounds" => {
            #[cfg(feature = "audio")]
            crate::audio::stop();
        }
        // Sonidos que hay en las teclas: se bajan ya, para que la primera pulsación suene al instante.
        "sounds" => {
            #[cfg(feature = "audio")]
            std::thread::spawn(move || crate::audio::prepare(v["files"].as_array().map(Vec::as_slice).unwrap_or(&[])));
        }
        "apps" | "open" | "url" | "folder" | "sound" | "mic" | "recent" => {
            std::thread::spawn(move || {
                let body = match t.as_str() {
                    "apps" => json!({ "apps": crate::apps::list() }),
                    "recent" => json!({ "apps": crate::active::recent() }),
                    "open" => result(crate::apps::launch(v["app"].as_str().unwrap_or(""))),
                    "url" => result(crate::system::open_url(v["url"].as_str().unwrap_or(""))),
                    "folder" => result(crate::system::open_folder(v["path"].as_str().unwrap_or(""))),
                    "mic" => match crate::system::mic_toggle() {
                        Ok(m) => json!({ "ok": true, "muted": m }),
                        Err(e) => json!({ "error": e }),
                    },
                    "sound" => {
                        #[cfg(feature = "audio")]
                        {
                            result(crate::audio::play(
                                v["file"].as_str().unwrap_or(""),
                                v["size"].as_u64().unwrap_or(0),
                                v["mod"].as_u64().unwrap_or(0),
                                v["volume"].as_f64().unwrap_or(1.0) as f32,
                            ))
                        }
                        #[cfg(not(feature = "audio"))]
                        {
                            json!({ "error": "esta versión no tiene sonido" })
                        }
                    }
                    _ => json!({ "error": "desconocido" }),
                };
                if !id.is_null() {
                    reply(&id, body);
                }
            });
        }
        _ => {}
    }
}
