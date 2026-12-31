//! Cuánto suena cada programa en este momento, para que su barra se mueva en el móvil: así se ve cuál es el que molesta.
//!
//! Solo mientras el móvil tiene delante alguna barra de volumen (lo dice él); el resto del tiempo, el hilo duerme.
//! - Windows ya lo mide él: es lo que mueve las rayas verdes de su mezclador.
//! - Mac: lo oye y lo mide SDM (mixer_mac.rs), y solo si ya tiene el permiso.
//! - Linux: habría que grabar lo que suena, y el escritorio enseñaría el icono del micrófono todo el rato. Allí solo se sabe
//!   cuáles están en pausa (`App::quiet`).

use serde_json::{json, Map, Value};
use std::sync::{Condvar, Mutex, Once};
use std::time::Duration;

/// Cada cuánto se mira. Entre una vez y la siguiente, el movimiento lo pone el móvil.
const EVERY: Duration = Duration::from_millis(80);

static ON: Mutex<bool> = Mutex::new(false);
static CHANGED: Condvar = Condvar::new();

/// El móvil los quiere, o ya no.
pub fn follow(on: bool) {
    static START: Once = Once::new();
    if on {
        START.call_once(|| {
            let _ = std::thread::Builder::new().name("sdm-niveles".into()).spawn(run);
        });
    }
    if let Ok(mut g) = ON.lock() {
        *g = on;
    }
    CHANGED.notify_all();
}

fn run() {
    loop {
        let _ = std::panic::catch_unwind(watch);
        std::thread::sleep(Duration::from_secs(2));
    }
}

fn watch() {
    loop {
        let Ok(on) = ON.lock() else { return };
        drop(CHANGED.wait_while(on, |on| !*on));
        let mut meter = crate::mixer::Meter::new();
        let mut sent: Option<Map<String, Value>> = None;
        loop {
            let Ok(on) = ON.lock() else { return };
            let Ok((on, _)) = CHANGED.wait_timeout_while(on, EVERY, |on| *on) else { return };
            if !*on {
                break;
            }
            drop(on);
            let Some(all) = meter.read() else {
                // Ahora no se puede saber: que no se quede con lo último que se oyó.
                if sent.take().is_some() {
                    crate::link::send(&json!({ "t": "levels" }));
                }
                continue;
            };
            let now: Map<String, Value> = all.into_iter().filter_map(|(id, peak)| Some((id, json!(height(peak)?)))).collect();
            if sent.as_ref() != Some(&now) {
                crate::link::send(&json!({ "t": "levels", "l": now }));
                sent = Some(now);
            }
        }
    }
}

/// De 1 a 100, más o menos como lo nota el oído. Los que no van es que están callados.
fn height(peak: f32) -> Option<u32> {
    (peak > 0.001).then(|| (peak.min(1.0).sqrt() * 100.0).round().max(1.0) as u32)
}

#[cfg(test)]
mod tests {
    use super::height;

    #[test]
    fn altura() {
        assert_eq!([0.0, 0.0005, 0.0011, 0.01, 0.25, 1.0, 3.0].map(height), [None, None, Some(3), Some(10), Some(50), Some(100), Some(100)]);
        assert_eq!(height(f32::NAN), None);
    }
}
