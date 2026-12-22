//! Aplicaciones instaladas: lista para el editor del móvil y abrirlas al instante, sin que se vea nada.
//! - Windows: las del menú Inicio (también las de la Microsoft Store), abiertas por su identificador.
//! - Mac: las de las carpetas Aplicaciones, con el nombre que enseña el Finder.
//! - Linux: los lanzadores (.desktop) del sistema, de Flatpak y de Snap.

use serde_json::{json, Value};
use std::collections::HashMap;
use std::sync::Mutex;

/// Última lista (id → nombre): solo se abren apps que estén en ella.
static KNOWN: Mutex<Option<HashMap<String, String>>> = Mutex::new(None);

/// Desinstaladores, ayudas y manuales: están en los menús pero no son lo que se quiere poner en una tecla.
fn is_noise(name: &str) -> bool {
    let low = name.to_lowercase();
    ["uninstall", "desinstalar", "desinstalador"].iter().any(|w| low.contains(w))
}

pub fn list() -> Value {
    let mut apps = list_os();
    apps.retain(|a| !a.0.is_empty() && !a.1.is_empty() && !is_noise(&a.1));
    apps.sort_by_cached_key(|a| a.1.to_lowercase());
    // Todas se pueden abrir (una tecla puede apuntar a cualquiera); en la lista, un nombre sale una vez.
    if let Ok(mut k) = KNOWN.lock() {
        *k = Some(apps.iter().cloned().collect());
    }
    apps.dedup_by(|a, b| a.1.eq_ignore_ascii_case(&b.1));
    Value::Array(apps.into_iter().map(|(id, name)| json!({ "id": id, "name": name })).collect())
}

fn known(id: &str) -> bool {
    KNOWN.lock().ok().and_then(|k| k.as_ref().map(|m| m.contains_key(id))).unwrap_or(false)
}

pub fn launch(id: &str) -> Result<(), String> {
    if !known(id) {
        let _ = list(); // recién abierta la app, o recién instalado el programa: se mira de nuevo
        if !known(id) {
            return Err("esa aplicación ya no está instalada en este ordenador".into());
        }
    }
    launch_os(id)
}

// ---------------------------------------------------------------- Windows

/// La carpeta «Aplicaciones» de Windows (la misma que enseña el menú Inicio), leída directamente: tarda
/// milésimas, y no hace falta lanzar PowerShell a escondidas (lento, y algo que un antivirus mira mal).
#[cfg(windows)]
fn list_os() -> Vec<(String, String)> {
    unsafe fn read() -> windows::core::Result<Vec<(String, String)>> {
        use windows::Win32::System::Com::CoTaskMemFree;
        use windows::Win32::UI::Shell::{
            BHID_EnumItems, FOLDERID_AppsFolder, IEnumShellItems, IShellItem, SHGetKnownFolderItem, KF_FLAG_DEFAULT, SIGDN, SIGDN_NORMALDISPLAY,
            SIGDN_PARENTRELATIVEPARSING,
        };
        unsafe fn text(it: &IShellItem, what: SIGDN) -> Option<String> {
            let p = it.GetDisplayName(what).ok()?;
            let s = p.to_string().ok();
            CoTaskMemFree(Some(p.0 as _));
            s.map(|s| s.trim().to_string())
        }
        let folder: IShellItem = SHGetKnownFolderItem(&FOLDERID_AppsFolder, KF_FLAG_DEFAULT, None)?;
        let items: IEnumShellItems = folder.BindToHandler(None, &BHID_EnumItems)?;
        let mut out = Vec::new();
        loop {
            let mut one = [None];
            let mut n = 0u32;
            if items.Next(&mut one, Some(&mut n)).is_err() || n == 0 {
                break;
            }
            let Some(it) = one[0].take() else { break };
            if let (Some(id), Some(name)) = (text(&it, SIGDN_PARENTRELATIVEPARSING), text(&it, SIGDN_NORMALDISPLAY)) {
                out.push((id, name));
            }
        }
        Ok(out)
    }
    let _com = crate::system::Com::new();
    match unsafe { read() } {
        Ok(mut v) => {
            // Fuera los accesos a manuales y webs que algunos programas dejan en el menú Inicio.
            v.retain(|(id, _)| {
                let low = id.to_lowercase();
                !low.starts_with("http") && ![".txt", ".url", ".html", ".htm", ".pdf", ".chm", ".rtf", ".hlp", ".md"].iter().any(|e| low.ends_with(e))
            });
            v
        }
        Err(e) => {
            crate::log::line(&format!("Aplicaciones: Windows no da la lista: {e}"));
            Vec::new()
        }
    }
}

#[cfg(windows)]
fn launch_os(id: &str) -> Result<(), String> {
    crate::system::shell_open(&format!("shell:AppsFolder\\{id}"))
}

// ---------------------------------------------------------------- Mac

#[cfg(target_os = "macos")]
fn list_os() -> Vec<(String, String)> {
    use objc2_foundation::{NSFileManager, NSString};
    use std::path::PathBuf;
    let home = PathBuf::from(std::env::var_os("HOME").unwrap_or_default());
    let mut paths = vec![PathBuf::from("/System/Library/CoreServices/Finder.app")];
    for d in ["/Applications".into(), "/System/Applications".into(), home.join("Applications")] {
        find_apps(&d, 2, &mut paths);
    }
    objc2::rc::autoreleasepool(|_| {
        let fm = NSFileManager::defaultManager();
        paths
            .into_iter()
            .filter_map(|p| {
                let id = p.to_str()?.to_string();
                // El nombre que enseña el Finder («Calculadora», no «Calculator»).
                let shown = fm.displayNameAtPath(&NSString::from_str(&id)).to_string();
                let name = shown.strip_suffix(".app").unwrap_or(&shown).to_string();
                Some((id, name))
            })
            .collect()
    })
}

/// Apps de una carpeta y de sus subcarpetas («Utilidades», «Adobe Photoshop 2026»…), sin entrar en las apps.
#[cfg(target_os = "macos")]
fn find_apps(dir: &std::path::Path, depth: u32, out: &mut Vec<std::path::PathBuf>) {
    let Ok(rd) = std::fs::read_dir(dir) else { return };
    for e in rd.flatten() {
        let p = e.path();
        if e.file_name().to_string_lossy().starts_with('.') || !p.is_dir() {
            continue;
        }
        if p.extension().is_some_and(|x| x == "app") {
            out.push(p);
        } else if depth > 1 && !e.file_type().is_ok_and(|t| t.is_symlink()) {
            find_apps(&p, depth - 1, out);
        }
    }
}

#[cfg(target_os = "macos")]
fn launch_os(id: &str) -> Result<(), String> {
    let mut c = crate::system::tool("open");
    c.arg(id); // ruta completa de la lista: nunca se confunde con una opción de «open»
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
    let mut c = crate::system::tool("gio");
    c.args(["launch", id]);
    if crate::system::spawn_detached(c).is_ok() {
        return Ok(());
    }
    let base = std::path::Path::new(id).file_stem().map(|s| s.to_string_lossy().into_owned()).unwrap_or_default();
    let mut c = crate::system::tool("gtk-launch");
    c.arg(base);
    crate::system::spawn_detached(c)
}
