//! Registro en un archivo pequeño (se rota a los 256 KB): `sdm.log` en la carpeta de datos.

use std::fs::{self, OpenOptions};
use std::io::Write;
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};

static LOCK: Mutex<()> = Mutex::new(());

pub fn line(msg: &str) {
    let _g = LOCK.lock();
    let dir = crate::install::data_dir();
    let _ = fs::create_dir_all(&dir);
    let path = dir.join("sdm.log");
    if fs::metadata(&path).map(|m| m.len() > 256 * 1024).unwrap_or(false) {
        let _ = fs::rename(&path, dir.join("sdm.log.1"));
    }
    let secs = SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
    let (h, m, s) = ((secs / 3600) % 24, (secs / 60) % 60, secs % 60);
    let (mon, day) = month_day(secs / 86400);
    if let Ok(mut f) = OpenOptions::new().create(true).append(true).open(&path) {
        let _ = writeln!(f, "{day:02}/{mon:02} {h:02}:{m:02}:{s:02} UTC {msg}");
    }
}

/// Mes y día a partir de los días desde 1970.
fn month_day(days: u64) -> (u64, u64) {
    let z = days + 719_468;
    let doe = z % 146_097;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    (if mp < 10 { mp + 3 } else { mp - 9 }, doy - (153 * mp + 2) / 5 + 1)
}

#[cfg(test)]
mod tests {
    #[test]
    fn fechas() {
        assert_eq!(super::month_day(0), (1, 1));
        assert_eq!(super::month_day(59), (3, 1)); // 1970 no es bisiesto
        assert_eq!(super::month_day(1_797_938_363 / 86400), (12, 22));
        assert_eq!(super::month_day(1_709_164_800 / 86400), (2, 29)); // 2024
    }
}
