//! Los programas con sonido que están abiertos, aunque todavía no suene nada en ellos, y cómo tienen el volumen.
//!
//! El sistema solo cuenta los que ya han abierto el sonido (mixer.rs). Aquí se añaden los demás que se sabe que suenan: los que
//! ya lo han hecho alguna vez en este ordenador (se apuntan) y, sin esperar a eso, los navegadores, la música, las llamadas…
//! - Mac: los del Dock. También valen los que dicen ser de música, vídeo, juegos o para hablar.
//! - Windows: los que tienen una ventana.
//! - Linux: los que están en marcha.

use crate::mixer::App;
use std::collections::{BTreeMap, HashMap};
use std::sync::Mutex;
use std::time::{Duration, Instant};

/// Un programa abierto. `likely`: tiene pinta de sonar, aunque aún no se le haya oído nunca.
struct Open {
    id: String,
    name: String,
    origin: Option<(String, i32)>,
    likely: bool,
}

/// Lo apuntado de uno: su nombre, cómo tenía el volumen, si se le ha cambiado sin estar sonando (se le pone al empezar) y cómo
/// lo llama el sistema (`App::kept`).
type Note = (String, f32, bool, bool, String);

/// Se lee uno a uno: los que apuntó una versión anterior no traen lo último.
fn read(t: &[u8]) -> BTreeMap<String, Note> {
    let all: BTreeMap<String, serde_json::Value> = serde_json::from_slice(t).unwrap_or_default();
    all.into_iter().filter_map(|(id, n)| Some((id, (n[0].as_str()?.into(), n[1].as_f64()? as f32, n[2] == true, n[3] == true, n[4].as_str().unwrap_or("").into())))).collect()
}

#[derive(Default)]
struct Memory {
    apps: BTreeMap<String, Note>,
    /// Desde cuándo se oye a los que aún no están apuntados: un pitido suelto no cuenta.
    fresh: HashMap<String, Instant>,
    changed: Option<Instant>,
    /// Cuándo ha sonado cada uno por última vez.
    heard: HashMap<String, Instant>,
    /// Hay alguno abierto al que cambiarle el volumen en cuanto suene.
    due: bool,
}

static MEMORY: Mutex<Option<Memory>> = Mutex::new(None);

fn file() -> std::path::PathBuf {
    crate::install::data_dir().join("con-sonido.json")
}

fn memory<T>(f: impl FnOnce(&mut Memory) -> T) -> Option<T> {
    let mut g = MEMORY.lock().ok()?;
    Some(f(g.get_or_insert_with(|| Memory { apps: std::fs::read(file()).ok().map(|t| read(&t)).unwrap_or_default(), ..Memory::default() })))
}

/// Navegadores, reproductores y programas para hablar. Los juegos no hacen falta: abren el sonido nada más empezar.
const KNOWN: &[&str] = &[
    "chrome", "chromium", "firefox", "safari", "msedge", "edge", "opera", "brave", "vivaldi", "arc", "zen", "librewolf", "waterfox", "spotify", "itunes", "tidal", "deezer", "vlc", "mpv", "foobar2000",
    "aimp", "winamp", "musicbee", "rhythmbox", "totem", "showtime", "clementine", "strawberry", "audacity", "discord", "vesktop", "teams", "zoom", "slack", "skype", "telegram", "whatsapp", "signal", "steam", "twitch", "netflix", "plex",
];

#[cfg(any(not(target_os = "linux"), test))]
fn known(id: &str, name: &str) -> bool {
    if id.contains("webview") {
        return false; // el trozo de Edge que llevan dentro otros programas
    }
    let t = format!("{id} {name}").to_lowercase();
    t.split(|c: char| !c.is_alphanumeric()).any(|w| KNOWN.contains(&w))
}

/// Los que nunca se enseñan por estar abiertos: el escritorio, que lo está siempre, y OBS, que solo suena si se monitoriza.
fn never(id: &str) -> bool {
    desktop(id) || ["sonidos-del-sistema", "explorer", "com.apple.finder", "org.sdm.escritorio"].contains(&id) || id.starts_with("sdm-escritorio") || id.starts_with("obs") || id.starts_with("com.obsproject")
}

/// Los que forman parte del escritorio de Linux: lo que suena en ellos son avisos.
pub fn desktop(id: &str) -> bool {
    ["gnome-shell", "plasmashell", "cinnamon"].contains(&id) || id.starts_with("gsd-") || id.starts_with("speech-dispatcher") || id.starts_with("sd_")
}

/// A los que tienen el sonido abierto les añade los demás. `now`: cómo está uno que no suena, si se sabe: es como
/// empezará (`id`, nombre y `App::kept`).
pub fn add(apps: &mut Vec<App>, now: impl Fn(&str, &str, &str) -> Option<(f32, bool)>) {
    let open = running();
    memory(|m| join(apps, open, m, now));
}

fn join(apps: &mut Vec<App>, open: Vec<Open>, m: &mut Memory, now: impl Fn(&str, &str, &str) -> Option<(f32, bool)>) {
    m.fresh.retain(|id, _| apps.iter().any(|a| a.id == *id));
    m.due = open.iter().any(|o| m.apps.get(&o.id).is_some_and(|n| n.3) && !apps.iter().any(|a| a.id == o.id));
    for a in apps.iter_mut() {
        a.open = open.iter().any(|o| o.id == a.id);
        if never(&a.id) {
            continue;
        }
        let since = *m.fresh.entry(a.id.clone()).or_insert_with(Instant::now);
        m.heard.insert(a.id.clone(), Instant::now());
        let note: Note = (a.name.clone(), a.vol, a.muted, false, a.kept.clone());
        match m.apps.get_mut(&a.id) {
            Some(n) if *n != note => *n = note,
            None if since.elapsed() >= Duration::from_secs(3) => drop(m.apps.insert(a.id.clone(), note)),
            _ => continue,
        }
        m.changed.get_or_insert_with(Instant::now);
    }
    for o in open {
        if never(&o.id) || apps.iter().any(|a| a.id == o.id) {
            continue;
        }
        let note = m.apps.get(&o.id);
        if note.is_none() && !o.likely {
            continue;
        }
        // Manda lo que se le ha puesto sin sonar. Si no, lo que tiene guardado el sistema, que tarda un par de segundos en
        // apuntarlo: hasta entonces, lo último que se le ha visto.
        let mine = note.map(|n| (n.1, n.2));
        let sure = note.is_some_and(|n| n.3) || m.heard.get(&o.id).is_some_and(|t| t.elapsed() < Duration::from_secs(4));
        let real = || now(&o.id, note.map_or(&o.name, |n| &n.0), note.map_or("", |n| &n.4));
        let (vol, muted) = mine.filter(|_| sure).or_else(real).or(mine).unwrap_or((1.0, false));
        apps.push(App { name: note.map_or(o.name, |n| n.0.clone()), id: o.id, vol, muted, origin: o.origin, open: true, idle: true, quiet: false, kept: String::new() });
    }
    apps.sort_by_key(|a| a.name.to_lowercase());
    if m.changed.is_some_and(|t| t.elapsed() > Duration::from_secs(2)) {
        m.changed = None;
        if let Err(e) = serde_json::to_vec(&m.apps).map_err(|e| e.to_string()).and_then(|t| std::fs::write(file(), t).map_err(|e| e.to_string())) {
            crate::log::line(&format!("programas con sonido: no se han podido apuntar ({e})"));
        }
    }
}

/// Uno que ha sonado aquí alguna vez, aunque ahora esté cerrado.
pub fn noted(id: &str, name: &str) -> Option<App> {
    memory(|m| find(m, id, name))?
}

fn find(m: &Memory, id: &str, name: &str) -> Option<App> {
    let all: Vec<App> = m.apps.iter().map(|(id, n)| App { id: id.clone(), name: n.0.clone(), vol: n.1, muted: n.2, origin: None, open: false, idle: true, quiet: false, kept: String::new() }).collect();
    crate::mixer::pick(&all, id, name).cloned()
}

/// Cambiar uno que no suena: se le pone en cuanto empiece. (En Mac lo hace mixer_mac.rs.)
#[cfg(not(target_os = "macos"))]
pub fn want(a: &App, vol: f32, muted: bool) {
    memory(|m| {
        let kept = m.apps.get(&a.id).map(|n| n.4.clone()).unwrap_or_default();
        m.apps.insert(a.id.clone(), (a.name.clone(), vol, muted, true, kept));
        m.changed.get_or_insert_with(Instant::now);
        m.due |= a.open;
    });
}

/// Lo que se le había puesto a este sin estar sonando.
#[cfg(not(target_os = "macos"))]
pub fn wanted(id: &str) -> Option<(f32, bool)> {
    memory(|m| m.apps.get(id).filter(|n| n.3).map(|n| (n.1, n.2)))?
}

/// ¿Hay alguno esperando? Entonces se mira más a menudo, para que no se le oiga empezar a su volumen de antes. Los cerrados
/// no cuentan hasta que se abren: podrían ser días.
pub fn waiting() -> bool {
    memory(|m| m.due).unwrap_or(false)
}

// ---------------------------------------------------------------- Windows

#[cfg(windows)]
fn running() -> Vec<Open> {
    use windows::core::BOOL;
    use windows::Win32::Foundation::{HWND, LPARAM};
    use windows::Win32::UI::WindowsAndMessaging::{EnumWindows, GetWindowLongW, GetWindowTextLengthW, IsWindowVisible, GWL_EXSTYLE, WS_EX_TOOLWINDOW};
    unsafe extern "system" fn each(h: HWND, p: LPARAM) -> BOOL {
        // Con título y en la barra de tareas; minimizadas también cuentan.
        if IsWindowVisible(h).as_bool() && GetWindowTextLengthW(h) > 0 && GetWindowLongW(h, GWL_EXSTYLE) as u32 & WS_EX_TOOLWINDOW.0 == 0 {
            (*(p.0 as *mut Vec<HWND>)).push(h);
        }
        true.into()
    }
    let mut all: Vec<HWND> = Vec::new();
    unsafe {
        let _ = EnumWindows(Some(each), LPARAM(&mut all as *mut _ as isize));
    }
    let mut out: Vec<Open> = Vec::new();
    for path in all.into_iter().filter_map(crate::active::path_of) {
        let stem = crate::active::stem(&path);
        let id = stem.to_lowercase();
        if out.iter().any(|o| o.id == id) {
            continue;
        }
        crate::mixer::remember(&id, &path); // para su icono
        let name = crate::mixer::title(&path).unwrap_or(stem);
        out.push(Open { likely: known(&id, &name), id, name, origin: None });
    }
    out
}

// ---------------------------------------------------------------- Mac

#[cfg(target_os = "macos")]
fn running() -> Vec<Open> {
    use objc2_app_kit::{NSApplicationActivationPolicy, NSWorkspace};
    let me = std::process::id() as i32;
    objc2::rc::autoreleasepool(|_| {
        let all = NSWorkspace::sharedWorkspace().runningApplications();
        let one = |a: &objc2_app_kit::NSRunningApplication| {
            let pid = a.processIdentifier();
            if pid <= 0 || pid == me || a.isTerminated() || a.activationPolicy() != NSApplicationActivationPolicy::Regular {
                return None;
            }
            // Igual que en mixer_mac.rs (owner): tiene que ser el mismo cuando suene.
            let name = a.localizedName()?.to_string();
            let bundle = a.bundleIdentifier().map(|b| b.to_string());
            let id = bundle.as_ref().unwrap_or(&name).to_lowercase();
            (!name.is_empty()).then(|| Open { likely: known(&id, &name) || sounds(&id, a), id, name, origin: bundle.map(|b| (b, pid)) })
        };
        all.to_vec().iter().filter_map(|a| one(a)).collect()
    })
}

/// ¿Dice la propia app que es de música, vídeo, juegos o para hablar? Se mira una vez.
#[cfg(target_os = "macos")]
fn sounds(id: &str, a: &objc2_app_kit::NSRunningApplication) -> bool {
    use objc2::rc::Retained;
    use objc2::runtime::AnyObject;
    use objc2::{class, msg_send};
    use objc2_foundation::NSString;
    static SEEN: Mutex<BTreeMap<String, bool>> = Mutex::new(BTreeMap::new());
    if let Some(s) = SEEN.lock().ok().and_then(|s| s.get(id).copied()) {
        return s;
    }
    let kind = || -> Option<String> {
        unsafe {
            let url: Option<Retained<AnyObject>> = msg_send![a, bundleURL];
            let url = url?;
            let path: Option<Retained<NSString>> = msg_send![&*url, path];
            let path = path?.to_string();
            // En Descargas o en el Escritorio, macOS pediría permiso para mirar: esas, cuando suenen.
            if !path.starts_with("/Applications/") && !path.starts_with("/System/") && !path.contains("/Applications/") {
                return None;
            }
            let b: Option<Retained<AnyObject>> = msg_send![class!(NSBundle), bundleWithURL: &*url];
            let k: Option<Retained<AnyObject>> = msg_send![&*b?, objectForInfoDictionaryKey: &*NSString::from_str("LSApplicationCategoryType")];
            Some(k?.downcast::<NSString>().ok()?.to_string())
        }
    };
    let yes = kind().is_some_and(|k| category(&k));
    if let Ok(mut s) = SEEN.lock() {
        s.insert(id.into(), yes);
    }
    yes
}

#[cfg(any(target_os = "macos", test))]
fn category(k: &str) -> bool {
    k.strip_prefix("public.app-category.").is_some_and(|k| k.ends_with("games") || ["music", "video", "entertainment", "social-networking"].contains(&k))
}

// ---------------------------------------------------------------- Linux

#[cfg(target_os = "linux")]
fn running() -> Vec<Open> {
    // Repasar todos los procesos cuesta algo: con una vez cada segundo y medio basta.
    static LAST: Mutex<Option<(Instant, Vec<String>)>> = Mutex::new(None);
    let Ok(mut last) = LAST.lock() else { return Vec::new() };
    if last.as_ref().is_none_or(|l| l.0.elapsed() > Duration::from_millis(1500)) {
        *last = Some((Instant::now(), processes()));
    }
    last.iter().flat_map(|l| &l.1).map(|id| Open { id: id.clone(), name: pretty(id), origin: None, likely: exact(id) }).collect()
}

/// Cómo se llama el archivo de cada proceso en marcha: es lo mismo que dice el sonido de quién es (application.process.binary).
#[cfg(target_os = "linux")]
fn processes() -> Vec<String> {
    let mut out = std::collections::BTreeSet::new();
    for p in std::fs::read_dir("/proc").into_iter().flatten().flatten().filter(|p| p.file_name().to_string_lossy().bytes().all(|b| b.is_ascii_digit())) {
        // Los del propio sistema no tienen orden, ni los que ya se han cerrado.
        let Some(line) = std::fs::read(p.path().join("cmdline")).ok().filter(|l| !l.is_empty()) else { continue };
        let first = String::from_utf8_lossy(line.split(|b| *b == 0).next().unwrap_or(&[])).into_owned();
        let exe = std::fs::read_link(p.path().join("exe")).ok().map(|e| e.to_string_lossy().trim_end_matches(" (deleted)").to_string());
        for path in [Some(first), exe].into_iter().flatten() {
            let name = path.rsplit('/').next().unwrap_or("").to_lowercase();
            if !name.is_empty() && !name.contains(' ') {
                out.insert(name);
            }
        }
    }
    out.into_iter().collect()
}

/// En Linux se ven todos los procesos, también los ayudantes de cada programa: tiene que ser justo el que suena.
#[cfg(target_os = "linux")]
fn exact(id: &str) -> bool {
    id != "steam" && KNOWN.contains(&id) || ["steamwebhelper", "signal-desktop", "telegram-desktop", "zoom.real"].contains(&id)
}

#[cfg(target_os = "linux")]
fn pretty(id: &str) -> String {
    match id {
        "chrome" => "Google Chrome".into(),
        "vlc" => "VLC".into(),
        "msedge" => "Microsoft Edge".into(),
        "steamwebhelper" => "Steam".into(),
        "signal-desktop" => "Signal".into(),
        "telegram-desktop" => "Telegram".into(),
        "zoom.real" => "Zoom".into(),
        _ => id.chars().take(1).flat_map(char::to_uppercase).chain(id.chars().skip(1)).collect(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn app(id: &str, vol: f32) -> App {
        App { id: id.into(), name: id.to_uppercase(), vol, muted: false, origin: None, open: false, idle: false, quiet: false, kept: String::new() }
    }
    fn open(id: &str) -> Open {
        Open { id: id.into(), name: id.into(), origin: None, likely: known(id, "") }
    }

    #[test]
    fn los_conocidos() {
        assert!(known("com.spotify.client", "Spotify") && known("us.zoom.xos", "zoom.us") && known("steamwebhelper", "Steam Client WebHelper") && known("com.microsoft.edgemac", "Microsoft Edge"));
        assert!(!known("com.apple.notes", "Notas") && !known("notepad", "Bloc de notas") && !known("monarch", "Search"));
        assert!(category("public.app-category.music") && category("public.app-category.role-playing-games") && !category("public.app-category.productivity") && !category(""));
    }

    #[cfg(target_os = "linux")]
    #[test]
    fn sin_ayudantes() {
        assert!(exact("chrome") && exact("firefox") && exact("signal-desktop"));
        assert!(!exact("chrome_crashpad_handler") && !exact("chrome-devtools-mcp") && !exact("steam"));
    }

    #[test]
    fn abiertos_sin_sonar() {
        let mut m = Memory::default();
        m.apps.insert("juego".into(), ("Mi juego".into(), 0.4, true, false, String::new()));
        let mut l = vec![app("discord", 0.5)];
        join(&mut l, vec![open("spotify"), open("juego"), open("notas"), open("discord"), open("gnome-shell"), open("obs")], &mut m, |_, _, _| None);
        let got: Vec<_> = l.iter().map(|a| (a.name.as_str(), a.vol, a.muted, a.open, a.idle)).collect();
        assert_eq!(got, [("DISCORD", 0.5, false, true, false), ("Mi juego", 0.4, true, true, true), ("spotify", 1.0, false, true, true)]);
        // Se cierran todos: no queda ninguno, ni los apuntados.
        let mut l = vec![];
        join(&mut l, vec![open("notas")], &mut m, |_, _, _| None);
        assert!(l.is_empty());
    }

    #[test]
    fn como_esta_de_verdad() {
        let mut m = Memory { apps: read(br#"{"juego":["Mi juego",0.4,true,false],"roto":[1]}"#), ..Memory::default() };
        let see = |m: &mut Memory, now: Option<(f32, bool)>| {
            let mut l = vec![];
            join(&mut l, vec![open("juego"), open("spotify")], m, |id, _, _| now.filter(|_| id == "juego" || id == "spotify"));
            l.iter().map(|a| (a.id.clone(), a.vol, a.muted)).collect::<Vec<_>>()
        };
        // Lo que tiene guardado el sistema; si no lo dice, lo último que se vio.
        assert_eq!(see(&mut m, Some((0.7, false))), [("juego".into(), 0.7, false), ("spotify".into(), 0.7, false)]);
        assert_eq!(see(&mut m, None), [("juego".into(), 0.4, true), ("spotify".into(), 1.0, false)]);
        // Recién callado, el sistema aún no lo ha guardado. Y lo que se le deja puesto sin sonar manda siempre.
        m.heard.insert("juego".into(), Instant::now());
        m.apps.insert("spotify".into(), ("spotify".into(), 0.2, true, true, String::new()));
        assert_eq!(see(&mut m, Some((0.7, false))), [("juego".into(), 0.4, true), ("spotify".into(), 0.2, true)]);
    }

    #[test]
    fn los_cerrados() {
        let mut m = Memory { apps: read(br#"{"chrome":["Google Chrome",0.4,true,true],"juego":["Mi juego",0.4,false,false]}"#), ..Memory::default() };
        // Uno guardado en otro ordenador, con otro nombre, es el mismo.
        assert_eq!(find(&m, "com.google.chrome", "Google Chrome").map(|a| (a.id, a.idle, a.open)), Some(("chrome".into(), true, false)));
        assert!(find(&m, "juego", "").is_some() && find(&m, "spotify", "Spotify").is_none());
        // Cerrado, no hay que estar mirando; al abrirse, sí, hasta que suene.
        let mut see = |apps: &mut Vec<App>, o: Vec<Open>| {
            join(apps, o, &mut m, |_, _, _| None);
            m.due
        };
        assert!(!see(&mut vec![], vec![open("juego")]) && see(&mut vec![], vec![open("chrome")]) && !see(&mut vec![app("chrome", 0.4)], vec![open("chrome")]));
    }

    #[test]
    fn un_pitido_no_se_apunta() {
        let mut m = Memory::default();
        join(&mut vec![app("terminal", 1.0)], vec![], &mut m, |_, _, _| None);
        assert!(m.apps.is_empty());
        m.fresh.insert("terminal".into(), Instant::now() - Duration::from_secs(4));
        join(&mut vec![app("terminal", 1.0)], vec![], &mut m, |_, _, _| None);
        assert!(m.apps.contains_key("terminal"));
    }
}
