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
    if let Ok(mut f) = OpenOptions::new().create(true).append(true).open(&path) {
        let _ = writeln!(f, "{h:02}:{m:02}:{s:02} UTC {msg}");
    }
}
