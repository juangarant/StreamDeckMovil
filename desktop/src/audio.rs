//! Sonidos por la salida de audio del ordenador (la que esté por defecto: tus auriculares).
//! Los archivos viven en el móvil: se copian por el cable al conectarlo y se guardan en caché, así que la
//! tecla suena al instante. La salida de audio solo está abierta mientras suena algo (y 20 s más).

use serde_json::Value;
use std::fs::File;
use std::io::{Cursor, Read, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::mpsc::{channel, Receiver, RecvTimeoutError, Sender};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant};

/// Sonido más grande que se acepta (el editor no deja subir más de 25 MB).
const MAX_SOUND: u64 = 26 * 1024 * 1024;
/// Rato que la salida de audio sigue abierta después del último sonido: abrirla tarda, y más en Bluetooth.
const KEEP_OPEN: Duration = Duration::from_secs(20);

type Answer = Sender<Result<(), String>>;

enum Cmd {
    Play(PathBuf, f32, Answer),
    /// Abrir la salida de audio sin que suene nada (la primera vez puede tardar un segundo en Mac).
    Warm,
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

fn cache_dir() -> PathBuf {
    crate::install::data_dir().join("sonidos")
}

/// Nombre en la caché. Lleva la fecha y el tamaño que tiene en el móvil: si allí se cambia el sonido por
/// otro con el mismo nombre, no se confunde con el antiguo.
fn cache_name(name: &str, size: u64, modified: u64) -> String {
    format!("{modified:x}-{size:x}-{name}")
}

/// Devuelve el sonido en este ordenador; si no está, lo baja del móvil.
fn fetch(file: &str, size: u64, modified: u64) -> Result<PathBuf, String> {
    let name = safe_name(file).ok_or("nombre de sonido no válido")?;
    let dir = cache_dir();
    let path = dir.join(cache_name(&name, size, modified));
    let ready = std::fs::metadata(&path).map(|m| m.is_file() && (size == 0 || m.len() == size)).unwrap_or(false);
    if !ready {
        std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
        download(&name, &path)?;
    }
    Ok(path)
}

pub fn play(file: &str, size: u64, modified: u64, volume: f32) -> Result<(), String> {
    let path = fetch(file, size, modified)?;
    let volume = if volume.is_finite() { volume.clamp(0.0, 1.0) } else { 1.0 };
    let (t, r) = channel();
    tx().ok_or("audio no disponible")?.send(Cmd::Play(path, volume, t)).map_err(|_| "audio no disponible")?;
    // Se espera a saber si suena: si no, el móvil lo intenta por OBS.
    r.recv_timeout(Duration::from_secs(5)).unwrap_or_else(|_| Err("la salida de audio no responde".into()))
}

pub fn stop() {
    if let Some(t) = tx() {
        let _ = t.send(Cmd::Stop);
    }
}

/// Baja los sonidos que usa el móvil y borra de la caché los que ya no.
pub fn prepare(files: &[Value]) {
    static ONE: Mutex<()> = Mutex::new(());
    let _one = ONE.lock();
    let mut keep = std::collections::HashSet::new();
    for f in files.iter().take(500) {
        let (name, size, modified) = (f["file"].as_str().unwrap_or(""), f["size"].as_u64().unwrap_or(0), f["mod"].as_u64().unwrap_or(0));
        let Some(n) = safe_name(name) else { continue };
        keep.insert(cache_name(&n, size, modified));
        if let Err(e) = fetch(name, size, modified) {
            crate::log::line(&format!("Sonido «{n}»: {e}"));
        }
        if !crate::link::is_connected() {
            return;
        }
    }
    if !keep.is_empty() {
        if let Some(t) = tx() {
            let _ = t.send(Cmd::Warm);
        }
    }
    let Ok(rd) = std::fs::read_dir(cache_dir()) else { return };
    let mine = format!("descarga-{}-", std::process::id()); // la que esté guardando otra tecla ahora mismo
    for e in rd.flatten() {
        let name = e.file_name();
        let name = name.to_string_lossy();
        if !keep.contains(&*name) && !name.starts_with(&mine) && e.file_type().is_ok_and(|t| t.is_file()) {
            let _ = std::fs::remove_file(e.path());
        }
    }
}

/// Solo nombres sencillos, como los que guarda el móvil: nada de rutas ni de nombres especiales de Windows
/// («sonido.mp3:oculto», «CON»…: el prefijo de la caché ya impide estos últimos).
fn safe_name(f: &str) -> Option<String> {
    let n = f.rsplit(['/', '\\']).next()?.trim();
    let ok = !n.is_empty() && n.len() <= 180 && !n.starts_with('.') && !n.ends_with('.') && n.chars().all(|c| c.is_alphanumeric() || " ._-()".contains(c));
    ok.then(|| n.to_string())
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
fn download(name: &str, dest: &Path) -> Result<(), String> {
    let mut s = crate::net::dial(7880, Duration::from_secs(2)).map_err(|e| format!("no llego al móvil: {e}"))?;
    let _ = s.set_read_timeout(Some(Duration::from_secs(15)));
    write!(s, "GET /sonidos/{} HTTP/1.1\r\nHost: 192.168.77.1:7880\r\nConnection: close\r\n\r\n", url_encode(name)).map_err(|e| e.to_string())?;
    let mut buf = Vec::new();
    s.take(MAX_SOUND).read_to_end(&mut buf).map_err(|e| e.to_string())?;
    let split = buf.windows(4).position(|w| w == b"\r\n\r\n").ok_or("respuesta del móvil no válida")?;
    let head = String::from_utf8_lossy(&buf[..split]).to_ascii_lowercase();
    if !head.starts_with("http/1.1 200") && !head.starts_with("http/1.0 200") {
        return Err("el móvil no tiene ese sonido".into());
    }
    let body = &buf[split + 4..];
    // Si el cable se suelta a mitad, el archivo llega cortado: no se guarda.
    let want = head.lines().find_map(|l| l.strip_prefix("content-length:")).and_then(|v| v.trim().parse::<usize>().ok());
    if want.is_some_and(|w| w != body.len()) {
        return Err("la copia se ha cortado".into());
    }
    static N: AtomicU32 = AtomicU32::new(0);
    let tmp = dest.with_file_name(format!("descarga-{}-{}", std::process::id(), N.fetch_add(1, Ordering::Relaxed)));
    let r = File::create(&tmp).and_then(|mut f| f.write_all(body)).and_then(|_| std::fs::rename(&tmp, dest));
    if r.is_err() {
        let _ = std::fs::remove_file(&tmp);
    }
    r.map_err(|e| e.to_string())
}

/// Salida de audio abierta; `broken` se enciende si el aparato desaparece (se quitan los auriculares…).
struct Out {
    sink: rodio::MixerDeviceSink,
    broken: Arc<AtomicBool>,
}

fn open() -> Result<Out, String> {
    use rodio::cpal::{BufferSize, ErrorKind};
    let broken = Arc::new(AtomicBool::new(false));
    // Unos 10-20 ms de margen en vez de los 50 de serie: el sonido sale en cuanto se pulsa.
    let small = BufferSize::Fixed(if cfg!(target_os = "macos") { 512 } else { 1024 });
    let build = |size: BufferSize| {
        let flag = broken.clone();
        rodio::DeviceSinkBuilder::from_default_device()
            .map_err(|e| e.to_string())?
            .with_buffer_size(size)
            .with_error_callback(move |e: rodio::cpal::Error| {
                // Un chasquido suelto o un cambio de auriculares no es un fallo: la salida sigue sola.
                if matches!(e.kind(), ErrorKind::DeviceNotAvailable | ErrorKind::HostUnavailable | ErrorKind::StreamInvalidated) {
                    flag.store(true, Ordering::Relaxed);
                }
            })
            .open_sink_or_fallback()
            .map_err(|e| e.to_string())
    };
    let mut sink = build(small).or_else(|_| build(BufferSize::Default))?;
    sink.log_on_drop(false);
    Ok(Out { sink, broken })
}

/// Empieza a sonar (abriendo la salida de audio si hace falta).
fn start(out: &mut Option<Out>, path: &Path, vol: f32) -> Result<rodio::Player, String> {
    // Entero en memoria: leer del disco mientras suena podría dar cortes.
    let data = std::fs::read(path).map_err(|e| e.to_string())?;
    if out.is_none() {
        *out = Some(open().map_err(|e| format!("la salida de audio no se abre: {e}"))?);
    }
    let o = out.as_ref().ok_or("sin salida de audio")?;
    let p = rodio::play(o.sink.mixer(), Cursor::new(data)).map_err(|e| format!("el archivo no se entiende: {e}"))?;
    p.set_volume(vol as rodio::Float);
    Ok(p)
}

fn run(rx: Receiver<Cmd>) {
    let mut out: Option<Out> = None;
    let mut players: Vec<rodio::Player> = Vec::new();
    let mut last = Instant::now();
    loop {
        // Con la salida cerrada se espera sin gastar nada; abierta, se mira cada medio segundo si ha acabado.
        let cmd = if out.is_some() { rx.recv_timeout(Duration::from_millis(500)) } else { rx.recv().map_err(|_| RecvTimeoutError::Disconnected) };
        if out.as_ref().is_some_and(|o| o.broken.load(Ordering::Relaxed)) {
            players.clear();
            out = None;
        }
        match cmd {
            Ok(Cmd::Play(path, vol, answer)) => {
                let r = start(&mut out, &path, vol).map(|p| players.push(p));
                if let Err(e) = &r {
                    crate::log::line(&format!("Sonido: no se pudo reproducir: {e}"));
                }
                last = Instant::now();
                let _ = answer.send(r);
            }
            Ok(Cmd::Warm) => {
                if out.is_none() {
                    out = open().ok();
                    last = Instant::now();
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
            last = Instant::now();
        } else if out.is_some() && last.elapsed() > KEEP_OPEN {
            out = None;
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn nombres() {
        assert_eq!(safe_name("sonidos/Risa (1).mp3").as_deref(), Some("Risa (1).mp3"));
        assert_eq!(safe_name("canción ñ.wav").as_deref(), Some("canción ñ.wav"));
        for bad in ["", "..", ".oculto", "a.mp3:flujo", "a\0b", "a\r\nHost: x", "fin.", "a|b", "..\\..\\"] {
            assert_eq!(safe_name(bad), None, "{bad:?}");
        }
        assert_eq!(safe_name("../../etc/passwd").as_deref(), Some("passwd"));
    }
}
