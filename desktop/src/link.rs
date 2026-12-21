//! Conexión con el móvil por la red del cable. Es la app la que llama al móvil (192.168.77.1:7881):
//! así no abre ningún puerto hacia fuera y el firewall no pregunta. Si el móvil no está enchufado,
//! lo vuelve a intentar cada pocos segundos (una conexión que falla al instante no gasta nada).
//!
//! Mensajes: una línea JSON por mensaje. El móvil pide («t» + «id») y la app responde con «reply».

use serde_json::{json, Value};
use std::io::{BufRead, BufReader, Write};
use std::net::{SocketAddr, TcpStream};
use std::sync::Mutex;
use std::time::Duration;

/// Dirección del móvil en la red del cable (SDM_MOVIL la cambia, solo para pruebas).
pub fn phone_ip() -> std::net::IpAddr {
    std::env::var("SDM_MOVIL").ok().and_then(|s| s.parse().ok()).unwrap_or(std::net::IpAddr::from([192, 168, 77, 1]))
}

static CONNECTED: std::sync::atomic::AtomicBool = std::sync::atomic::AtomicBool::new(false);

/// ¿Está el móvil conectado? (para el icono)
pub fn is_connected() -> bool {
    CONNECTED.load(std::sync::atomic::Ordering::Relaxed)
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
    let addr = SocketAddr::new(phone_ip(), 7881);
    let mut fails = 0u32;
    loop {
        match TcpStream::connect_timeout(&addr, Duration::from_millis(1500)) {
            Ok(s) => {
                fails = 0;
                session(s);
            }
            Err(_) => fails = fails.saturating_add(1),
        }
        // Reintento rápido al principio; con el móvil desenchufado mucho rato, cada 5 s.
        std::thread::sleep(Duration::from_millis(if fails < 10 { 1500 } else { 5000 }));
    }
}

fn session(s: TcpStream) {
    let _ = s.set_nodelay(true);
    // El móvil manda «ping» cada 10 s: si en 35 s no llega nada, la conexión está muerta.
    let _ = s.set_read_timeout(Some(Duration::from_secs(35)));
    let reader = match s.try_clone() {
        Ok(r) => r,
        Err(_) => return,
    };
    if let Ok(mut g) = OUT.lock() {
        *g = Some(s);
    }
    send(&json!({ "t": "hello", "app": "sdm-escritorio", "version": crate::VERSION, "build": crate::update::build(), "os": crate::system::OS }));
    CONNECTED.store(true, std::sync::atomic::Ordering::Relaxed);
    crate::log::line("Conectado con el móvil");
    let mut r = BufReader::new(reader);
    let mut line = String::new();
    loop {
        line.clear();
        match r.read_line(&mut line) {
            Ok(0) | Err(_) => break,
            Ok(_) => {}
        }
        if let Ok(v) = serde_json::from_str::<Value>(line.trim()) {
            handle(v);
        }
    }
    if let Ok(mut g) = OUT.lock() {
        *g = None;
    }
    CONNECTED.store(false, std::sync::atomic::Ordering::Relaxed);
    crate::active::set_watch(false);
    crate::log::line("Desconectado del móvil");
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
