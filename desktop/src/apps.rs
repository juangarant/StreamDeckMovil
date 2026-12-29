//! Aplicaciones instaladas: lista para el editor del móvil y abrirlas al instante, sin que se vea nada.
//! - Windows: las del menú Inicio (también las de la Microsoft Store), abiertas por su identificador.
//! - Mac: las de las carpetas Aplicaciones, con el nombre que enseña el Finder.
//! - Linux: los lanzadores (.desktop) del sistema, de Flatpak y de Snap.

use crate::same::{find, who, Who};
use serde_json::{json, Value};
use std::sync::Mutex;

struct App {
    id: String,
    name: String,
    who: Who,
}

/// Última lista de las instaladas: solo se abren apps que estén en ella.
static KNOWN: Mutex<Vec<App>> = Mutex::new(Vec::new());

/// Desinstaladores, ayudas y manuales: están en los menús pero no son lo que se quiere poner en una tecla.
fn is_noise(name: &str) -> bool {
    let low = name.to_lowercase();
    ["uninstall", "desinstalar", "desinstalador"].iter().any(|w| low.contains(w))
}

/// Lee las aplicaciones instaladas. Se hace al conectar el móvil (así la primera pulsación ya es instantánea),
/// cada vez que el editor pide la lista y cuando una tecla pide una que no está.
pub fn refresh() {
    let mut apps = list_os();
    apps.retain(|a| !a.0.is_empty() && !a.1.is_empty() && !is_noise(&a.1));
    apps.sort_by_cached_key(|a| a.1.to_lowercase());
    let apps = apps.into_iter().map(|(id, name)| App { who: who(&id, &name), id, name }).collect();
    if let Ok(mut k) = KNOWN.lock() {
        *k = apps;
    }
}

/// La lista para el editor y, de las teclas del móvil que se crearon en otro ordenador (`keys`), con qué
/// aplicación de este se corresponden.
pub fn list(keys: &[Value]) -> Value {
    refresh();
    let Ok(all) = KNOWN.lock() else { return json!({ "error": "lista ocupada" }) };
    // Todas se pueden abrir (una tecla puede apuntar a cualquiera); en la lista, un nombre sale una vez.
    let mut apps: Vec<&App> = all.iter().collect();
    apps.dedup_by(|a, b| a.name.eq_ignore_ascii_case(&b.name));
    let mut same = serde_json::Map::new();
    for k in keys.iter().take(2000) {
        let id = k["app"].as_str().unwrap_or("");
        let here = pick(&all, id, k["name"].as_str().unwrap_or(""));
        same.insert(id.into(), here.map_or(Value::Null, |a| json!({ "id": a.id, "name": a.name }))); // null: no está
    }
    json!({ "apps": apps.iter().map(|a| json!({ "id": a.id, "name": a.name })).collect::<Vec<_>>(), "same": same })
}

/// La aplicación de este ordenador que abre una tecla: la suya o, si se creó en otro sistema, la equivalente.
fn pick<'a>(all: &'a [App], id: &str, name: &str) -> Option<&'a App> {
    all.iter().find(|a| a.id == id).or_else(|| find(&who(id, name), all.iter().map(|a| &a.who)).map(|i| &all[i]))
}

/// El icono de una de las instaladas.
pub fn icon(id: &str, name: &str) -> Option<Vec<u8>> {
    if KNOWN.lock().is_ok_and(|k| k.is_empty()) {
        refresh();
    }
    let id = {
        let all = KNOWN.lock().ok()?;
        pick(&all, id, name)?.id.clone()
    };
    #[cfg(windows)]
    return crate::icon::shell(&format!("shell:AppsFolder\\{id}"));
    #[cfg(target_os = "macos")]
    return crate::icon::file(&id);
    #[cfg(all(unix, not(target_os = "macos")))]
    crate::icon::launcher(&id)
}

pub fn launch(id: &str, name: &str) -> Result<(), String> {
    let local = || KNOWN.lock().ok().and_then(|all| pick(&all, id, name).map(|a| a.id.clone()));
    let found = local().or_else(|| {
        refresh(); // recién abierta la app, o recién instalado el programa: se mira de nuevo
        local()
    });
    match found {
        Some(id) => launch_os(&id),
        None if name.is_empty() => Err("esa aplicación no está instalada en este ordenador".into()),
        None => Err(format!("«{name}» no está instalada en este ordenador")),
    }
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
        let mut files = Vec::new();
        desktop_files(&d, 6, &mut files);
        for p in files {
            // El mismo lanzador en varias carpetas: vale el primero (el del usuario manda). «kde/a» y «kde-a» son el mismo.
            let file = p.strip_prefix(&d).unwrap_or(&p).to_string_lossy().replace('/', "-");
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

/// Lanzadores de una carpeta y de sus subcarpetas (Wine pone ahí los suyos), sin seguir enlaces a otras carpetas.
#[cfg(all(unix, not(target_os = "macos")))]
fn desktop_files(dir: &std::path::Path, depth: u32, out: &mut Vec<std::path::PathBuf>) {
    let Ok(rd) = std::fs::read_dir(dir) else { return };
    for e in rd.flatten() {
        let p = e.path();
        if e.file_type().is_ok_and(|t| t.is_dir()) {
            if depth > 1 {
                desktop_files(&p, depth - 1, out);
            }
        } else if p.extension().is_some_and(|x| x == "desktop") {
            out.push(p);
        }
    }
}

/// Nombre visible de un .desktop (en el idioma del sistema), o None si no es una app que se vea.
#[cfg(all(unix, not(target_os = "macos")))]
fn desktop_name(p: &std::path::Path, full: &str, short: &str) -> Option<String> {
    // Solo archivos normales: leer otra cosa (una tubería, por ejemplo) podría esperar para siempre.
    std::fs::metadata(p).ok().filter(|m| m.is_file() && m.len() < 1024 * 1024)?;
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
    // «…/applications/wine/Juego.desktop» es, para el escritorio, «wine-Juego.desktop».
    let short = id.rsplit_once("/applications/").map_or(id, |(_, f)| f).replace('/', "-");
    if crate::system::gnome_open(&short) {
        return Ok(());
    }
    let by_message = std::fs::read_to_string(id).is_ok_and(|t| {
        t.lines().filter_map(|l| l.split_once('=')).any(|(k, v)| k.trim() == "DBusActivatable" && v.trim() == "true")
    });
    if by_message && crate::system::dbus_open(short.strip_suffix(".desktop").unwrap_or(&short)) {
        return Ok(());
    }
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

#[cfg(all(test, unix, not(target_os = "macos")))]
mod tests {
    use super::{desktop_files, desktop_name};
    use std::fs;

    /// Subcarpetas (Wine), enlaces en bucle, y cosas que se llaman .desktop y no son un archivo: ninguna puede dejarla esperando.
    #[test]
    fn lanzadores() {
        let d = std::env::temp_dir().join(format!("sdm-lanzadores-{}", std::process::id()));
        fs::create_dir_all(d.join("wine/Programs/Juego")).unwrap();
        fs::create_dir_all(d.join("carpeta.desktop")).unwrap();
        fs::write(d.join("a.desktop"), "[Desktop Entry]\nType=Application\nName=Calculator\nName[es]=Calculadora\n[Desktop Action x]\nName=Otra\n").unwrap();
        fs::write(d.join("wine/Programs/Juego/j.desktop"), "[Desktop Entry]\r\nType = Application\r\nName = Juego\r\n").unwrap();
        fs::write(d.join("oculta.desktop"), "[Desktop Entry]\nType=Application\nName=X\nNoDisplay=true\n").unwrap();
        fs::write(d.join("rota.desktop"), [0xff, 0xfe, 0, 1]).unwrap();
        std::os::unix::fs::symlink(&d, d.join("wine/bucle")).unwrap();
        std::os::unix::fs::symlink("/no/existe", d.join("suelto.desktop")).unwrap();
        let pipe = std::ffi::CString::new(d.join("tubo.desktop").to_str().unwrap()).unwrap();
        assert_eq!(unsafe { libc::mkfifo(pipe.as_ptr(), 0o600) }, 0);
        let mut files = Vec::new();
        desktop_files(&d, 6, &mut files);
        let mut names: Vec<_> = files.iter().filter_map(|p| desktop_name(p, "es_ES", "es")).collect();
        names.sort();
        fs::remove_dir_all(&d).unwrap();
        assert_eq!(names, ["Calculadora", "Juego"]);
    }
}
