//! Sonidos por la salida de audio del ordenador (la que esté por defecto: tus auriculares).
//! Los archivos viven en el móvil: se descargan una vez por el cable y se guardan en caché.
//! La salida de audio solo está abierta mientras suena algo (y 5 s más): en reposo no gasta nada.

use std::fs::File;
use std::io::{BufReader, Read, Write};
use std::net::{SocketAddr, TcpStream};
use std::path::PathBuf;
use std::sync::mpsc::{channel, Receiver, RecvTimeoutError, Sender};
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

enum Cmd {
    Play(PathBuf, f32),
    Stop,
}

static TX: OnceLock<Mutex<Sender<Cmd>>> = OnceLock::new();

fn tx() -> Option<Sender<Cmd>> {
    let m = TX.get_or_init(|| {
        let (t, r) = channel();
        let _ = std::thread::Builder::new().name("sdm-audio".into()).spawn(move || run(r));
        Mutex::new(t)
    });
    m.lock().ok().map(|s| s.clone())
}

pub fn play(file: &str, size: u64, volume: f32) -> Result<(), String> {
    let name = safe_name(file).ok_or("nombre de sonido no válido")?;
    let dir = crate::install::data_dir().join("sonidos");
    let path = dir.join(&name);
    let cached = std::fs::metadata(&path).map(|m| size == 0 || m.len() == size).unwrap_or(false);
    if !cached {
        std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
        download(&name, &path)?;
    }
    tx().ok_or("audio no disponible")?
        .send(Cmd::Play(path, volume.clamp(0.0, 1.0)))
        .map_err(|_| "audio no disponible".to_string())
}

pub fn stop() {
    if let Some(t) = tx() {
        let _ = t.send(Cmd::Stop);
    }
}

/// Solo nombres sencillos (los mismos que guarda el móvil): nada de rutas.
fn safe_name(f: &str) -> Option<String> {
    let n = f.rsplit(['/', '\\']).next()?.trim();
    if n.is_empty() || n.starts_with('.') || n.len() > 200 {
        return None;
    }
    Some(n.to_string())
}

fn url_encode(s: &str) -> String {
    let mut o = String::new();
    for b in s.bytes() {
        if b.is_ascii_alphanumeric() || b"-._~".contains(&b) {
            o.push(b as char);
        } else {
            o.push_str(&format!("%{b:02X}"));
        }
    }
    o
}

/// Descarga el sonido del móvil (http://192.168.77.1:7880/sonidos/…).
fn download(name: &str, dest: &PathBuf) -> Result<(), String> {
    let addr = SocketAddr::new(crate::link::phone_ip(), 7880);
    let mut s = TcpStream::connect_timeout(&addr, Duration::from_secs(2)).map_err(|e| format!("no llego al móvil: {e}"))?;
    let _ = s.set_read_timeout(Some(Duration::from_secs(15)));
    write!(s, "GET /sonidos/{} HTTP/1.1\r\nHost: 192.168.77.1:7880\r\nConnection: close\r\n\r\n", url_encode(name)).map_err(|e| e.to_string())?;
    let mut buf = Vec::new();
    s.read_to_end(&mut buf).map_err(|e| e.to_string())?;
    let split = buf.windows(4).position(|w| w == b"\r\n\r\n").ok_or("respuesta del móvil no válida")?;
    let head = String::from_utf8_lossy(&buf[..split]);
    if !head.starts_with("HTTP/1.1 200") && !head.starts_with("HTTP/1.0 200") {
        return Err("el móvil no tiene ese sonido".into());
    }
    let tmp = dest.with_extension("descarga");
    File::create(&tmp).and_then(|mut f| f.write_all(&buf[split + 4..])).map_err(|e| e.to_string())?;
    std::fs::rename(&tmp, dest).map_err(|e| e.to_string())
}

fn run(rx: Receiver<Cmd>) {
    let mut sink: Option<rodio::MixerDeviceSink> = None;
    let mut players: Vec<rodio::Player> = Vec::new();
    let mut idle = Instant::now();
    loop {
        match rx.recv_timeout(Duration::from_millis(500)) {
            Ok(Cmd::Play(path, vol)) => {
                if sink.is_none() {
                    match rodio::DeviceSinkBuilder::open_default_sink() {
                        Ok(mut s) => {
                            s.log_on_drop(false);
                            sink = Some(s);
                        }
                        Err(e) => {
                            crate::log::line(&format!("Sonido: no se pudo abrir la salida de audio: {e}"));
                            continue;
                        }
                    }
                }
                let Some(s) = sink.as_ref() else { continue };
                match File::open(&path) {
                    Ok(f) => match rodio::play(s.mixer(), BufReader::new(f)) {
                        Ok(p) => {
                            p.set_volume(vol as rodio::Float);
                            players.push(p);
                        }
                        Err(e) => crate::log::line(&format!("Sonido: no se pudo reproducir {}: {e}", path.display())),
                    },
                    Err(e) => crate::log::line(&format!("Sonido: {e}")),
                }
            }
            Ok(Cmd::Stop) => {
                for p in players.drain(..) {
                    p.stop();
                }
            }
            Err(RecvTimeoutError::Timeout) => {}
            Err(RecvTimeoutError::Disconnected) => return,
        }
        players.retain(|p| !p.empty());
        if !players.is_empty() {
            idle = Instant::now();
        } else if sink.is_some() && idle.elapsed() > Duration::from_secs(5) {
            // Nada sonando: se suelta la tarjeta de sonido (0 % de CPU en reposo).
            sink = None;
        }
    }
}
