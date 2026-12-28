//! Copias de seguridad de la configuración del móvil, solas: al conectarse y cuando se cambia algo. Se guardan en la
//! carpeta de datos de la app y solo las puede leer su usuario (llevan la contraseña de OBS). Desde el editor se elige
//! una y se restaura.

use serde_json::{json, Value};
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::sync::Mutex;

/// Una configuración con muchas fotos ocupa unos megas; el móvil no admite más de 25.
const MAX: u64 = 26 * 1024 * 1024;
/// Las últimas, siempre; además, la última de cada día.
const LAST: usize = 10;
const DAYS: usize = 30;
/// Lo que se manda de una vez al leerla: en la conexión con el móvil, cada mensaje tiene un tope.
const PIECE: usize = 512 * 1024;

fn dir() -> PathBuf {
    crate::install::data_dir().join("copias")
}

/// «2026-12-28 21-03-11», como los pone el móvil (la fecha es la suya). Nada más: así no puede señalar otra carpeta.
fn valid(name: &str) -> bool {
    let b = name.as_bytes();
    b.len() == 19 && b.iter().enumerate().all(|(i, c)| match i {
        4 | 7 | 13 | 16 => *c == b'-',
        10 => *c == b' ',
        _ => c.is_ascii_digit(),
    })
}

/// Las que hay, de la más nueva a la más vieja.
fn names(dir: &Path) -> Vec<String> {
    let mut v: Vec<String> = std::fs::read_dir(dir)
        .into_iter()
        .flatten()
        .flatten()
        .filter_map(|e| e.file_name().to_str()?.strip_suffix(".json").filter(|n| valid(n)).map(String::from))
        .collect();
    v.sort_unstable_by(|a, b| b.cmp(a));
    v
}

fn file(dir: &Path, name: &str) -> PathBuf {
    dir.join(format!("{name}.json"))
}

/// El móvil avisa de que hay algo que guardar: se le pide y se guarda, si no es lo mismo que la última.
pub fn make(name: &str) {
    static ONE: Mutex<()> = Mutex::new(());
    let _one = ONE.lock();
    if !valid(name) {
        return;
    }
    let r = crate::net::get("/api/config", MAX).and_then(|b| store(&dir(), name, &b));
    match r {
        Ok(true) => crate::log::line("Copia de seguridad guardada"),
        Ok(false) => {}
        Err(e) => crate::log::line(&format!("Copia de seguridad: {e}")),
    }
}

fn store(dir: &Path, name: &str, body: &[u8]) -> Result<bool, String> {
    // Que sea de verdad una configuración, y entera.
    let v: Value = serde_json::from_slice(body).map_err(|_| "lo que ha mandado el móvil no se entiende")?;
    if v["pages"].as_array().is_none_or(Vec::is_empty) {
        return Err("la configuración del móvil está vacía".into());
    }
    let have = names(dir);
    if have.first().is_some_and(|n| std::fs::read(file(dir, n)).is_ok_and(|old| old == body)) {
        return Ok(false);
    }
    make_dir(dir).map_err(|e| e.to_string())?;
    let tmp = dir.join("a-medias");
    let r = private(&tmp).and_then(|mut f| f.write_all(body).and_then(|_| f.sync_all())).and_then(|_| std::fs::rename(&tmp, file(dir, name)));
    if let Err(e) = r {
        let _ = std::fs::remove_file(&tmp);
        return Err(e.to_string());
    }
    for n in extra(&names(dir)).into_iter().filter(|n| *n != name) {
        let _ = std::fs::remove_file(file(dir, &n));
    }
    Ok(true)
}

/// Las que ya sobran, de una lista de la más nueva a la más vieja.
fn extra(all: &[String]) -> Vec<String> {
    let mut days: Vec<&str> = Vec::new();
    let mut out = Vec::new();
    for (i, n) in all.iter().enumerate() {
        let first = !days.contains(&&n[..10]);
        if first {
            days.push(&n[..10]);
        }
        if i >= LAST && !(first && days.len() <= DAYS) {
            out.push(n.clone());
        }
    }
    out
}

fn make_dir(p: &Path) -> std::io::Result<()> {
    std::fs::create_dir_all(p)?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        std::fs::set_permissions(p, std::fs::Permissions::from_mode(0o700))?;
    }
    Ok(())
}

fn private(p: &Path) -> std::io::Result<std::fs::File> {
    let _ = std::fs::remove_file(p);
    let mut o = std::fs::OpenOptions::new();
    o.write(true).create_new(true);
    #[cfg(unix)]
    {
        use std::os::unix::fs::OpenOptionsExt;
        o.mode(0o600);
    }
    o.open(p)
}

pub fn list() -> Value {
    list_in(&dir())
}

fn list_in(dir: &Path) -> Value {
    json!({ "copias": names(dir).iter().map(|n| json!({ "name": n, "size": std::fs::metadata(file(dir, n)).map_or(0, |m| m.len()) })).collect::<Vec<_>>() })
}

/// Un trozo de una copia, desde el byte `at`.
pub fn read(name: &str, at: u64) -> Value {
    read_in(&dir(), name, at)
}

fn read_in(dir: &Path, name: &str, at: u64) -> Value {
    if !valid(name) {
        return json!({ "error": "esa copia no existe" });
    }
    let piece = || -> std::io::Result<(Vec<u8>, u64)> {
        let mut f = std::fs::File::open(file(dir, name))?;
        let size = f.metadata()?.len();
        f.seek(SeekFrom::Start(at))?;
        let mut b = Vec::new();
        f.take(PIECE as u64).read_to_end(&mut b)?;
        Ok((b, size))
    };
    match piece() {
        Ok((b, size)) => json!({ "data": crate::live::base64(&b), "size": size }),
        Err(_) => json!({ "error": "esa copia ya no está en el ordenador" }),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn copias() {
        let d = std::env::temp_dir().join(format!("sdm-copias-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&d);
        let body = |n: usize| format!(r#"{{"pages":[{{"name":"{n}"}}]}}"#).into_bytes();
        assert_eq!(store(&d, "2026-12-01 10-00-00", &body(1)), Ok(true));
        assert_eq!(store(&d, "2026-12-01 10-00-05", &body(1)), Ok(false)); // lo mismo: no se repite
        assert!(store(&d, "2026-12-01 10-00-06", b"{\"pages\":[]}").is_err() && store(&d, "2026-12-01 10-00-07", b"{\"pages\":[{").is_err());
        // Muchas en un día y una por día durante mes y medio.
        for i in 0..25 {
            assert_eq!(store(&d, &format!("2026-12-01 11-{i:02}-00"), &body(i + 2)), Ok(true));
        }
        assert_eq!(names(&d).len(), LAST);
        for i in 0..45 {
            assert_eq!(store(&d, &format!("2027-{:02}-{:02} 09-00-00", 1 + i / 28, 1 + i % 28), &body(100 + i)), Ok(true));
        }
        let all = names(&d);
        assert_eq!((all.len(), all[0].as_str()), (DAYS, "2027-02-17 09-00-00"));
        // Con el reloj del móvil atrasado, la recién hecha tampoco se borra.
        assert_eq!(store(&d, "1970-01-01 00-00-09", &body(999)), Ok(true));
        assert!(names(&d).contains(&"1970-01-01 00-00-09".to_string()));
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            assert_eq!(std::fs::metadata(file(&d, &all[0])).unwrap().permissions().mode() & 0o777, 0o600);
        }
        // Una grande se lee a trozos; lo que no es una copia, no se lee.
        let big = format!(r#"{{"pages":[1],"x":"{}"}}"#, "a".repeat(PIECE + 100)).into_bytes();
        store(&d, "2028-01-01 00-00-00", &big).unwrap();
        let (a, b) = (read_in(&d, "2028-01-01 00-00-00", 0), read_in(&d, "2028-01-01 00-00-00", PIECE as u64));
        assert_eq!((a["size"].as_u64(), a["data"].as_str().unwrap().len()), (Some(big.len() as u64), PIECE.div_ceil(3) * 4));
        assert_eq!(b["data"].as_str().unwrap(), crate::live::base64(&big[PIECE..]));
        for n in ["../../../etc/passwd", "2028-01-01 00-00-0/", "", "2099-01-01 00-00-00"] {
            assert!(read_in(&d, n, 0)["error"].is_string());
        }
        assert_eq!(list_in(&d)["copias"][0]["name"], "2028-01-01 00-00-00");
        std::fs::remove_dir_all(&d).unwrap();
    }
}
