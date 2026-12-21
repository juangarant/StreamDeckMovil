//! Aplicaciones instaladas: lista para el editor del móvil y abrirlas al instante, sin que se vea nada.
//! - Windows: las del menú Inicio (también las de la Microsoft Store), abiertas por su identificador.
//! - Mac: las de las carpetas Aplicaciones.
//! - Linux: los lanzadores (.desktop) del sistema, de Flatpak y de Snap.

use serde_json::{json, Value};
use std::collections::HashMap;
use std::process::Command;
use std::sync::Mutex;

/// Última lista (id → nombre): solo se abren apps que estén en ella.
static KNOWN: Mutex<Option<HashMap<String, String>>> = Mutex::new(None);

pub fn list() -> Value {
    let mut apps = list_os();
    apps.sort_by(|a, b| a.1.to_lowercase().cmp(&b.1.to_lowercase()));
    apps.dedup_by(|a, b| a.1.eq_ignore_ascii_case(&b.1));
    let map: HashMap<String, String> = apps.iter().cloned().collect();
    if let Ok(mut k) = KNOWN.lock() {
        *k = Some(map);
    }
    Value::Array(apps.into_iter().map(|(id, name)| json!({ "id": id, "name": name })).collect())
}

pub fn launch(id: &str) -> Result<(), String> {
    let known = KNOWN.lock().ok().and_then(|k| k.as_ref().map(|m| m.contains_key(id))).unwrap_or(false);
    if !known {
        let _ = list(); // tras arrancar la app aún no hay lista
        let ok = KNOWN.lock().ok().and_then(|k| k.as_ref().map(|m| m.contains_key(id))).unwrap_or(false);
        if !ok {
            return Err("esa aplicación ya no está instalada en este ordenador".into());
        }
    }
    launch_os(id)
}

// ---------------------------------------------------------------- Windows

#[cfg(windows)]
fn list_os() -> Vec<(String, String)> {
    use std::os::windows::process::CommandExt;
    // Get-StartApps da todas las del menú Inicio (también las de la Store) con su identificador.
    let out = Command::new("powershell")
        .args([
            "-NoProfile",
            "-NonInteractive",
            "-Command",
            "[Console]::OutputEncoding=[Text.Encoding]::UTF8; Get-StartApps | Select-Object Name,AppID | ConvertTo-Json -Compress",
        ])
        .creation_flags(0x0800_0000)
        .output();
    let text = match out {
        Ok(o) => String::from_utf8_lossy(&o.stdout).into_owned(),
        Err(_) => return Vec::new(),
    };
    let v: Value = serde_json::from_str(text.trim().trim_start_matches('\u{feff}')).unwrap_or(Value::Null);
    let items = match v {
        Value::Array(a) => a,
        Value::Object(_) => vec![v],
        _ => Vec::new(),
    };
    items
        .iter()
        .filter_map(|it| {
            let name = it.get("Name")?.as_str()?.trim().to_string();
            let id = it.get("AppID")?.as_str()?.trim().to_string();
            // Fuera desinstaladores y ayudas.
            let low = name.to_lowercase();
            if name.is_empty() || id.is_empty() || low.contains("uninstall") || low.starts_with("desinstalar") {
                return None;
            }
            Some((id, name))
        })
        .collect()
}

#[cfg(windows)]
fn launch_os(id: &str) -> Result<(), String> {
    let mut c = Command::new("explorer.exe");
    c.arg(format!("shell:AppsFolder\\{id}"));
    crate::system::spawn_detached(c)
}

// ---------------------------------------------------------------- Mac

#[cfg(target_os = "macos")]
fn list_os() -> Vec<(String, String)> {
    let home = std::env::var("HOME").unwrap_or_default();
    let dirs = [
        "/Applications".to_string(),
        "/Applications/Utilities".to_string(),
        "/System/Applications".to_string(),
        "/System/Applications/Utilities".to_string(),
        format!("{home}/Applications"),
    ];
    let mut out = Vec::new();
    for d in dirs {
        let Ok(rd) = std::fs::read_dir(&d) else { continue };
        for e in rd.flatten() {
            let p = e.path();
            if p.extension().map(|x| x == "app").unwrap_or(false) {
                if let Some(stem) = p.file_stem() {
                    out.push((p.display().to_string(), stem.to_string_lossy().into_owned()));
                }
            }
        }
    }
    out
}

#[cfg(target_os = "macos")]
fn launch_os(id: &str) -> Result<(), String> {
    let mut c = Command::new("open");
    c.arg(id);
    crate::system::spawn_detached(c)
}

// ---------------------------------------------------------------- Linux

#[cfg(all(unix, not(target_os = "macos")))]
fn list_os() -> Vec<(String, String)> {
    use std::path::PathBuf;
    let home = PathBuf::from(std::env::var("HOME").unwrap_or_default());
    let mut dirs: Vec<PathBuf> = Vec::new();
    dirs.push(std::env::var_os("XDG_DATA_HOME").map(PathBuf::from).unwrap_or_else(|| home.join(".local/share")).join("applications"));
    let data = std::env::var("XDG_DATA_DIRS").unwrap_or_else(|_| "/usr/local/share:/usr/share".into());
    for d in data.split(':').filter(|d| !d.is_empty()) {
        dirs.push(PathBuf::from(d).join("applications"));
    }
    dirs.push(home.join(".local/share/flatpak/exports/share/applications"));
    dirs.push(PathBuf::from("/var/lib/flatpak/exports/share/applications"));
    dirs.push(PathBuf::from("/var/lib/snapd/desktop/applications"));

    let lang = std::env::var("LANG").unwrap_or_default();
    let full = lang.split('.').next().unwrap_or("").to_string(); // es_ES
    let short = full.split('_').next().unwrap_or("").to_string(); // es
    let mut seen = std::collections::HashSet::new();
    let mut out = Vec::new();
    for d in dirs {
        let Ok(rd) = std::fs::read_dir(&d) else { continue };
        for e in rd.flatten() {
            let p = e.path();
            if p.extension().map(|x| x != "desktop").unwrap_or(true) {
                continue;
            }
            // El mismo lanzador en varias carpetas: vale el primero (el del usuario manda).
            let file = p.file_name().map(|f| f.to_string_lossy().into_owned()).unwrap_or_default();
            if !seen.insert(file) {
                continue;
            }
            if let Some(name) = desktop_name(&p, &full, &short) {
                out.push((p.display().to_string(), name));
            }
        }
    }
    out
}

/// Nombre visible de un .desktop (en el idioma del sistema), o None si no es una app que se vea.
#[cfg(all(unix, not(target_os = "macos")))]
fn desktop_name(p: &std::path::Path, full: &str, short: &str) -> Option<String> {
    let text = std::fs::read_to_string(p).ok()?;
    let mut in_entry = false;
    let (mut name, mut name_full, mut name_short) = (None, None, None);
    let mut is_app = false;
    for line in text.lines() {
        let l = line.trim();
        if l.starts_with('[') {
            in_entry = l == "[Desktop Entry]";
            continue;
        }
        if !in_entry {
            continue;
        }
        let Some((k, v)) = l.split_once('=') else { continue };
        let (k, v) = (k.trim(), v.trim());
        match k {
            "Type" => is_app = v == "Application",
            "NoDisplay" | "Hidden" if v.eq_ignore_ascii_case("true") => return None,
            "Name" => name = Some(v.to_string()),
            _ if !full.is_empty() && k == format!("Name[{full}]") => name_full = Some(v.to_string()),
            _ if !short.is_empty() && k == format!("Name[{short}]") => name_short = Some(v.to_string()),
            _ => {}
        }
    }
    if !is_app {
        return None;
    }
    name_full.or(name_short).or(name).filter(|n| !n.is_empty())
}

#[cfg(all(unix, not(target_os = "macos")))]
fn launch_os(id: &str) -> Result<(), String> {
    // gio (de GLib, en cualquier escritorio GNOME/Ubuntu); si no está, gtk-launch.
    let mut c = Command::new("gio");
    c.args(["launch", id]);
    if crate::system::spawn_detached(c).is_ok() {
        return Ok(());
    }
    let base = std::path::Path::new(id).file_stem().map(|s| s.to_string_lossy().into_owned()).unwrap_or_default();
    let mut c = Command::new("gtk-launch");
    c.arg(base);
    crate::system::spawn_detached(c)
}
