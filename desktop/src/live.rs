//! Datos del ordenador que el móvil enseña en sus teclas: qué está sonando, cómo va de procesador y memoria, y por
//! dónde sale el sonido y el volumen de los programas que tienen tecla.
//!
//! Solo se mira lo que el móvil pide, y solo mientras está conectado: sin esas teclas, el hilo duerme y no gasta nada.
//! Se manda cuando cambia, no cada vez que se mira.

use crate::{media, mixer, output, stats};
use serde_json::{json, Value};
use std::sync::{Condvar, Mutex, Once};
use std::time::{Duration, Instant};

#[derive(Clone, Default, PartialEq)]
pub struct Want {
    pub stats: bool,
    pub media: bool,
    pub output: bool,
    /// Los programas que tienen una tecla de volumen: identificador y nombre.
    pub volumes: Vec<(String, String)>,
    /// Hay una página que los enseña todos.
    pub all: bool,
}

struct State {
    want: Want,
    /// Sube cada vez que el móvil lo pide: hay que mandárselo todo otra vez.
    asked: u64,
    poke: bool,
}

static STATE: Mutex<State> = Mutex::new(State { want: Want { stats: false, media: false, output: false, volumes: Vec::new(), all: false }, asked: 0, poke: false });
static CHANGED: Condvar = Condvar::new();

/// El móvil dice qué enseñan sus teclas. Todo a «no» = nada que mirar.
pub fn follow(want: Want) {
    static START: Once = Once::new();
    if want != Want::default() {
        START.call_once(|| {
            let _ = std::thread::Builder::new().name("sdm-datos".into()).spawn(run);
        });
    }
    if let Ok(mut s) = STATE.lock() {
        s.want = want;
        s.asked += 1;
    }
    CHANGED.notify_all();
}

/// Algo ha cambiado: se mira ya, sin esperar a la siguiente vuelta.
pub fn poke() {
    if let Ok(mut s) = STATE.lock() {
        s.poke = true;
    }
    CHANGED.notify_all();
}

/// Lo último que se ha mandado de cada cosa.
#[derive(Default)]
struct Sent {
    stats: Option<Value>,
    media: Option<media::Track>,
    output: Option<String>,
    volumes: Option<Value>,
}

fn run() {
    loop {
        // Un fallo por dentro (un reproductor que contesta cosas raras) no puede dejar las teclas paradas para siempre.
        let _ = std::panic::catch_unwind(watch);
        std::thread::sleep(Duration::from_secs(2));
    }
}

fn watch() {
    let mut sent = Sent::default();
    let mut asked = 0;
    let mut cpu = stats::Cpu::default();
    let mut player = media::Player::new();
    let mut stats_at = Instant::now();
    loop {
        let wait = Duration::from_millis(if mixer::waiting() { 200 } else { 1000 });
        let want = {
            let Ok(mut s) = STATE.lock() else { return };
            if s.want == Want::default() {
                while s.want == Want::default() {
                    let Ok(next) = CHANGED.wait(s) else { return };
                    s = next;
                }
            } else if !s.poke && s.asked == asked {
                let Ok((next, _)) = CHANGED.wait_timeout(s, wait) else { return };
                s = next;
            }
            s.poke = false;
            if s.asked != asked {
                asked = s.asked;
                sent = Sent::default();
                cpu.look(); // desde aquí se empieza a contar
                stats_at = Instant::now();
            }
            s.want.clone()
        };
        if want.media {
            let now = player.now();
            if sent.media.as_ref() != Some(&now) {
                let new = !sent.media.as_ref().is_some_and(|b| b.same_song(&now));
                static SONG: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
                let id = SONG.fetch_add(new as u64, std::sync::atomic::Ordering::Relaxed) + new as u64;
                crate::link::send(&json!({ "t": "media", "id": id, "title": now.title, "artist": now.artist, "playing": now.playing }));
                if new && !now.title.is_empty() {
                    let song = now.clone();
                    let _ = std::thread::Builder::new().name("sdm-caratula".into()).spawn(move || cover(id, song, &SONG));
                }
                sent.media = Some(now);
            }
        }
        if want.output {
            let now = output::current().map(|d| d.name).unwrap_or_default();
            if sent.output.as_ref() != Some(&now) {
                crate::link::send(&json!({ "t": "output", "name": now }));
                sent.output = Some(now);
            }
        }
        if !want.volumes.is_empty() || want.all {
            let now = mixer::message(&want.volumes, want.all);
            if sent.volumes.as_ref() != Some(&now) {
                crate::link::send(&now);
                sent.volumes = Some(now);
            }
        }
        // El procesador se mide entre una mirada y la siguiente: con menos de un segundo, el número baila.
        if want.stats && stats_at.elapsed() >= Duration::from_millis(if sent.stats.is_none() { 400 } else { 1900 }) {
            stats_at = Instant::now();
            let now = stats::message(&mut cpu);
            if sent.stats.as_ref() != Some(&now) {
                crate::link::send(&now);
                sent.stats = Some(now);
            }
        }
    }
}

/// La carátula va aparte: a veces hay que bajarla y no puede retrasar lo demás. Algunos reproductores ponen el título
/// nuevo antes que la carátula, y al momento darían la de la canción anterior: por eso se mira otra vez.
fn cover(id: u64, song: media::Track, last: &std::sync::atomic::AtomicU64) {
    let mut before: Option<Vec<u8>> = None;
    for wait in media::COVER_AT {
        std::thread::sleep(Duration::from_millis(*wait));
        if last.load(std::sync::atomic::Ordering::Relaxed) != id || !crate::link::is_connected() {
            return; // ya suena otra
        }
        let now = media::cover(&song).filter(|b| b.len() <= media::MAX_COVER && media::is_image(b));
        if now.is_some() && now != before {
            crate::link::send(&json!({ "t": "cover", "id": id, "data": base64(now.as_deref().unwrap_or(&[])) }));
            before = now;
        }
    }
}

pub fn base64(b: &[u8]) -> String {
    const ABC: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity(b.len().div_ceil(3) * 4);
    for c in b.chunks(3) {
        let n = (c[0] as u32) << 16 | (*c.get(1).unwrap_or(&0) as u32) << 8 | *c.get(2).unwrap_or(&0) as u32;
        for i in 0..4 {
            out.push(if i <= c.len() { ABC[(n >> (18 - 6 * i)) as usize & 63] as char } else { '=' });
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::base64;

    #[test]
    fn base_64() {
        for (a, b) in [("", ""), ("f", "Zg=="), ("fo", "Zm8="), ("foo", "Zm9v"), ("foobar", "Zm9vYmFy")] {
            assert_eq!(base64(a.as_bytes()), b);
        }
        assert_eq!(base64(&[255, 254, 253, 0]), "//79AA==");
    }
}
