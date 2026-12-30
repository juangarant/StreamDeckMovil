//! El volumen de cada programa por separado: bajar el juego sin tocar la música.
//!
//! - Windows: es el mismo que enseña su «Mezclador de volumen», y lo recuerda él para la próxima vez.
//! - Linux: el de cada programa en PipeWire o PulseAudio.
//! - Mac: macOS no lo tiene. SDM recoge lo que suena en el programa y lo pone al volumen elegido (mixer_mac.rs).

use crate::same::{same, who};
use serde_json::{json, Value};

/// ¿Este sistema deja cambiarlo?
pub fn here() -> bool {
    #[cfg(target_os = "macos")]
    return os::here();
    #[cfg(not(target_os = "macos"))]
    true
}

/// Al abrir SDM. En Windows y Linux, el volumen de cada programa lo recuerda el sistema; en Mac, SDM.
pub fn start() {
    #[cfg(target_os = "macos")]
    os::start();
}

/// Lo que sabe hacer, para que el móvil no ofrezca lo que aquí no se puede. «descargar»: hay que volver a descargar la app.
pub fn can() -> &'static [&'static str] {
    #[cfg(target_os = "macos")]
    if os::old_app() {
        return &["volumen", "volumenes", "directo", "descargar"];
    }
    #[cfg(target_os = "macos")]
    if here() {
        return &["volumen", "volumenes", "directo"];
    }
    if here() { &["volumen", "volumenes"] } else { &[] }
}

/// Un programa que tiene sonido abierto (aunque ahora esté callado). Puede tener varios a la vez, como las pestañas del
/// navegador: aquí van juntos.
#[derive(Clone, Debug, PartialEq)]
pub struct App {
    pub id: String,
    pub name: String,
    /// De 0 a 1, como lo enseña el sistema (en Linux puede pasar de 1).
    pub vol: f32,
    pub muted: bool,
    /// En Mac, cómo se llama de verdad la app (con sus mayúsculas) y qué proceso es: con eso la recoge OBS (Directo.kt).
    pub origin: Option<(String, i32)>,
    /// Se sabe que el programa está abierto: cuando deje de salir, es que se ha cerrado.
    pub open: bool,
    /// Abierto, pero sin haber abierto el sonido todavía (open.rs).
    pub idle: bool,
}

/// Uno de los sonidos abiertos de un programa. `T` es con lo que se maneja en cada sistema.
struct Stream<T> {
    app: App,
    handle: T,
}

/// Lo que cambia una tecla: dónde queda el volumen, o silenciar y volver a oír.
#[derive(Clone, Copy)]
pub enum Change {
    Volume(f32),
    Toggle,
}

/// Todos los sonidos de un programa, en uno: manda el más alto, y está silenciado si lo están todos.
fn group(all: impl Iterator<Item = App>) -> Vec<App> {
    let mut out: Vec<App> = Vec::new();
    for a in all {
        match out.iter_mut().find(|o| o.id == a.id) {
            Some(o) => {
                o.vol = o.vol.max(a.vol);
                o.muted &= a.muted;
                o.origin = o.origin.take().into_iter().chain(a.origin).min_by_key(|(_, pid)| *pid); // siempre el mismo
            }
            None => out.push(a),
        }
    }
    out.sort_by_key(|a| a.name.to_lowercase());
    out
}

/// Cuál de estos es el de la tecla: el mismo o, si se eligió en otro ordenador, el que le corresponde en este.
fn pick<'a>(apps: &'a [App], id: &str, name: &str) -> Option<&'a App> {
    let want = who(id, name);
    apps.iter().find(|a| !id.is_empty() && a.id.eq_ignore_ascii_case(id)).or_else(|| apps.iter().find(|a| same(&want, &who(&a.id, &a.name))))
}

fn row(a: &App) -> Value {
    let mut r = json!({ "id": a.id, "name": a.name, "vol": (a.vol as f64 * 1000.0).round() / 1000.0, "muted": a.muted });
    if a.open {
        r["open"] = json!(true);
    }
    if a.idle {
        r["idle"] = json!(true); // sin decir quién es: OBS no lo puede recoger hasta que suene
    } else if let Some((bundle, pid)) = &a.origin {
        r["bundle"] = json!(bundle);
        r["pid"] = json!(pid);
    }
    r
}

/// ¿Hay alguno al que cambiarle el volumen en cuanto suene?
pub fn waiting() -> bool {
    crate::open::waiting()
}

/// Los programas con sonido que están abiertos, suenen o no, y lo que tiene abierto cada uno.
fn look() -> Result<(Vec<App>, Vec<Stream<os::Handle>>), String> {
    #[cfg_attr(target_os = "macos", allow(unused_mut))]
    let mut all = os::streams()?;
    // El que se cambió antes de sonar, en cuanto suena se pone como se dejó.
    #[cfg(not(target_os = "macos"))]
    for s in &mut all {
        if let Some((vol, muted)) = crate::open::wanted(&s.app.id) {
            if os::set_volume(&s.handle, vol).and_then(|_| os::set_mute(&s.handle, muted)).is_ok() {
                (s.app.vol, s.app.muted) = (vol, muted);
            }
        }
    }
    let mut apps = group(all.iter().map(|s| s.app.clone()));
    #[cfg(target_os = "macos")]
    crate::open::add(&mut apps, |id| Some(os::now(id)));
    #[cfg(not(target_os = "macos"))]
    crate::open::add(&mut apps, |_| None);
    Ok((apps, all))
}

/// Para elegirlos en el editor.
pub fn list() -> Value {
    match look() {
        Ok((l, _)) => json!({ "ok": true, "volumes": l.iter().map(row).collect::<Vec<_>>() }),
        Err(e) => json!({ "error": e }),
    }
}

/// Para las teclas. `keys` son los programas que tienen una: cada uno va con el nombre que lleva en el móvil. Con `all`,
/// van también todos los que hay, con el suyo: para la página que se llena sola.
pub fn message(keys: &[(String, String)], all: bool) -> Value {
    let apps = look().map(|l| l.0).unwrap_or_default();
    let found = keys.iter().filter_map(|(id, name)| {
        let mut r = row(pick(&apps, id, name)?);
        r["id"] = json!(id);
        r["name"] = json!(name);
        Some(r)
    });
    let mut m = json!({ "t": "volumes", "apps": found.collect::<Vec<_>>() });
    if all {
        m["all"] = apps.iter().map(row).collect();
    }
    m
}

/// Cómo se llama a sí mismo un programa.
#[cfg(windows)]
pub fn title(path: &str) -> Option<String> {
    os::title(path)
}

/// Dónde está un programa que se ha visto, para poder dar su icono.
#[cfg(windows)]
pub fn remember(id: &str, path: &str) {
    os::remember(id, path);
}

/// El icono de un programa que suena, o que se acaba de usar.
pub fn icon(id: &str, name: &str) -> Option<Vec<u8>> {
    let installed = || crate::apps::icon(id, name);
    #[cfg(windows)]
    {
        let own = os::path(id);
        // Los de la Microsoft Store no lo llevan en su archivo, sino en el menú Inicio.
        let store = own.as_ref().is_none_or(|p| p.to_lowercase().contains("\\windowsapps\\"));
        let first = if store { installed() } else { None };
        first.or_else(|| crate::icon::shell(&own?)).or_else(|| if store { None } else { installed() })
    }
    #[cfg(target_os = "macos")]
    {
        let apps = look().map(|l| l.0).unwrap_or_default();
        pick(&apps, id, name).and_then(|a| crate::icon::running(a.origin.as_ref()?.1)).or_else(installed)
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    installed().or_else(|| crate::icon::named(id)).or_else(|| crate::icon::named(&name.to_lowercase()))
}

pub fn change(id: &str, name: &str, to: Change) -> Result<Value, String> {
    let (apps, all) = look()?;
    let label = if name.is_empty() { id } else { name };
    let app = pick(&apps, id, name).ok_or_else(|| format!("«{label}» no está abierto en el ordenador, o aún no ha sonado"))?;
    let muted = match to {
        Change::Toggle => !app.muted,
        Change::Volume(_) => app.muted,
    };
    if app.idle {
        #[cfg(target_os = "macos")]
        match to {
            Change::Volume(v) => os::set_volume(&app.id, if v.is_finite() { v.clamp(0.0, 1.0) } else { 1.0 }),
            Change::Toggle => os::set_mute(&app.id, muted),
        }?;
        #[cfg(not(target_os = "macos"))]
        crate::open::want(app, if let Change::Volume(v) = to { if v.is_finite() { v.clamp(0.0, 1.5) } else { 1.0 } } else { app.vol }, muted);
        crate::live::poke();
        return Ok(json!({ "ok": true, "muted": muted }));
    }
    let mut last = Ok(());
    let mut done = false;
    for s in all.iter().filter(|s| s.app.id == app.id) {
        let r = match to {
            Change::Volume(v) => os::set_volume(&s.handle, if v.is_finite() { v.clamp(0.0, 1.5) } else { 1.0 }),
            Change::Toggle => os::set_mute(&s.handle, muted),
        };
        // Uno puede acabarse justo ahora (se cierra una pestaña): vale con que haya otro.
        match r {
            Ok(()) => done = true,
            Err(e) => last = Err(e),
        }
    }
    if !done {
        last?;
    }
    crate::live::poke();
    Ok(json!({ "ok": true, "muted": muted }))
}

// ---------------------------------------------------------------- Windows

#[cfg(windows)]
mod os {
    use super::{App, Stream};
    use windows::core::Interface;
    use windows::Win32::Media::Audio::{eRender, AudioSessionStateExpired, IAudioSessionControl2, IAudioSessionManager2, IMMDeviceEnumerator, ISimpleAudioVolume, MMDeviceEnumerator, DEVICE_STATE_ACTIVE};
    use windows::Win32::System::Com::{CoCreateInstance, CoTaskMemFree, CLSCTX_ALL};

    /// Mantiene COM en marcha mientras se usa lo que hay dentro: se suelta primero el volumen y después COM.
    pub struct Handle(ISimpleAudioVolume, #[allow(dead_code)] crate::system::Com);

    /// De todas las salidas, no solo la puesta: hay quien manda la música a unos cascos y el juego a otros.
    pub fn streams() -> Result<Vec<Stream<Handle>>, String> {
        let _com = crate::system::Com::new();
        let mut out = Vec::new();
        let mut look = || unsafe {
            let en: IMMDeviceEnumerator = CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)?;
            let c = en.EnumAudioEndpoints(eRender, DEVICE_STATE_ACTIVE)?;
            for d in 0..c.GetCount()? {
                // Una salida que falla no quita las demás.
                let Ok(m) = c.Item(d).and_then(|d| d.Activate::<IAudioSessionManager2>(CLSCTX_ALL, None)) else { continue };
                let Ok(l) = m.GetSessionEnumerator() else { continue };
                for i in 0..l.GetCount().unwrap_or(0) {
                    if let Ok(Some(s)) = l.GetSession(i).and_then(|s| read(&s.cast()?)) {
                        out.push(s);
                    }
                }
            }
            Ok::<_, windows::core::Error>(())
        };
        look().map_err(|e| format!("Windows no dice qué está sonando: {}", e.message()))?;
        Ok(out)
    }

    unsafe fn read(s: &IAudioSessionControl2) -> windows::core::Result<Option<Stream<Handle>>> {
        if s.GetState()? == AudioSessionStateExpired {
            return Ok(None); // de un programa ya cerrado
        }
        let (id, name) = if s.IsSystemSoundsSession().0 == 0 {
            ("sonidos-del-sistema".to_string(), "Sonidos de Windows".to_string())
        } else {
            let pid = s.GetProcessId().unwrap_or(0);
            if pid == std::process::id() {
                return Ok(None);
            }
            // Algunos juegos no dejan que se les mire: el propio Windows lleva apuntado su archivo.
            let Some(path) = crate::active::exe_path(pid).or_else(|| of_session(s)) else { return Ok(None) };
            let stem = crate::active::stem(&path);
            let id = stem.to_lowercase();
            remember(&id, &path);
            (id, title(&path).unwrap_or(stem))
        };
        let v: ISimpleAudioVolume = s.cast()?;
        let app = App { id, name, vol: v.GetMasterVolume()?, muted: v.GetMute()?.as_bool(), origin: None, open: false, idle: false };
        Ok(Some(Stream { app, handle: Handle(v, crate::system::Com::new()) }))
    }

    /// El archivo de cada programa que ha sonado o ha estado delante, para su icono.
    static PATHS: std::sync::Mutex<std::collections::BTreeMap<String, String>> = std::sync::Mutex::new(std::collections::BTreeMap::new());
    pub fn remember(id: &str, path: &str) {
        if let Ok(mut p) = PATHS.lock() {
            if p.get(id).is_none_or(|x| x != path) {
                p.insert(id.into(), path.into());
            }
        }
    }
    pub fn path(id: &str) -> Option<String> {
        PATHS.lock().ok()?.get(id).cloned()
    }

    unsafe fn of_session(s: &IAudioSessionControl2) -> Option<String> {
        let p = s.GetSessionIdentifier().ok()?;
        let t = p.to_string().unwrap_or_default();
        CoTaskMemFree(Some(p.0 as *const _));
        super::session_path(&t)
    }

    /// El nombre que se pone el propio programa («OBS Studio», no «obs64»). Mirarlo abre el archivo: solo la primera vez.
    pub(super) fn title(path: &str) -> Option<String> {
        use std::collections::HashMap;
        static SEEN: std::sync::Mutex<Option<HashMap<String, Option<String>>>> = std::sync::Mutex::new(None);
        let mut g = SEEN.lock().ok()?;
        g.get_or_insert_with(HashMap::new).entry(path.to_string()).or_insert_with(|| description(path)).clone()
    }

    pub(super) fn description(path: &str) -> Option<String> {
        use windows::core::{w, HSTRING, PCWSTR};
        use windows::Win32::Storage::FileSystem::{GetFileVersionInfoSizeW, GetFileVersionInfoW, VerQueryValueW};
        let file = HSTRING::from(path);
        unsafe {
            let size = GetFileVersionInfoSizeW(&file, None);
            if size == 0 {
                return None;
            }
            let mut data = vec![0u8; size as usize];
            GetFileVersionInfoW(&file, None, size, data.as_mut_ptr() as *mut _).ok()?;
            let (mut p, mut n) = (std::ptr::null_mut(), 0u32);
            // En qué idioma y con qué letras está escrito.
            if !VerQueryValueW(data.as_ptr() as *const _, w!("\\VarFileInfo\\Translation"), &mut p, &mut n).as_bool() || n < 4 {
                return None;
            }
            let (lang, page) = (*(p as *const u16), *(p as *const u16).add(1));
            let key = HSTRING::from(format!("\\StringFileInfo\\{lang:04x}{page:04x}\\FileDescription"));
            if !VerQueryValueW(data.as_ptr() as *const _, PCWSTR(key.as_ptr()), &mut p, &mut n).as_bool() || n == 0 {
                return None;
            }
            let t = String::from_utf16_lossy(std::slice::from_raw_parts(p as *const u16, n as usize));
            let t = t.trim_end_matches('\0').trim();
            (!t.is_empty() && t.chars().count() <= 60).then(|| t.to_string())
        }
    }

    pub fn set_volume(h: &Handle, v: f32) -> Result<(), String> {
        unsafe { h.0.SetMasterVolume(v.min(1.0), std::ptr::null()) }.map_err(|e| e.message())
    }

    pub fn set_mute(h: &Handle, on: bool) -> Result<(), String> {
        unsafe { h.0.SetMute(on, std::ptr::null()) }.map_err(|e| e.message())
    }
}

/// «{0.0.0.00000000}.{…}|\Device\HarddiskVolume3\Juegos\juego.exe%b{…}» → «\Device\HarddiskVolume3\Juegos\juego.exe»
#[cfg(any(windows, test))]
fn session_path(id: &str) -> Option<String> {
    let p = id.split_once('|')?.1;
    let p = p.rsplit_once("%b").map_or(p, |x| x.0);
    p.to_ascii_lowercase().ends_with(".exe").then(|| p.to_string())
}

// ---------------------------------------------------------------- Mac

#[cfg(target_os = "macos")]
#[path = "mixer_mac.rs"]
mod os;

// ---------------------------------------------------------------- Linux (PipeWire o PulseAudio)

#[cfg(target_os = "linux")]
mod os {
    use super::{App, Stream};
    use crate::pulse::{self, Pulse, Val};

    /// Su número y el volumen de cada canal: al cambiarlo se guarda lo que suene más un lado que el otro.
    pub type Handle = (u32, Vec<u32>);

    pub fn streams() -> Result<Vec<Stream<Handle>>, String> {
        Ok(parse(&Pulse::open()?.ask(pulse::STREAMS, &[])?, std::process::id()))
    }

    /// Programas que ponen en marcha a otros: su nombre no dice cuál es. (Los juegos de Windows con Proton, por ejemplo.)
    fn vague(bin: &str) -> bool {
        bin.is_empty() || bin == "java" || bin == "electron" || ["wine", "python", "pw-", "gst-", "gjs", "node"].iter().any(|p| bin.starts_with(p))
    }

    pub(super) fn parse(all: &[Val], me: u32) -> Vec<Stream<Handle>> {
        let one = |s: &[Val]| {
            let (Val::Vol(vols), Val::Props(props)) = (&s[7], &s[13]) else { return None };
            let prop = |k: &str| props.get(k).map(|t| t.trim().to_string()).unwrap_or_default();
            if prop("application.process.id") == me.to_string() {
                return None;
            }
            let bin = prop("application.process.binary");
            let mut name = prop("application.name");
            // Los avisos y pitidos del escritorio (los toca «libcanberra»): duran un instante y no son de ningún programa.
            if prop("media.role") == "event" || [&bin, &name].iter().any(|t| t.to_lowercase().contains("canberra")) || crate::open::desktop(&bin.to_lowercase()) {
                return None;
            }
            // «ALSA plug-in [mpv]», y lo que dicen los programas que usan el sonido de Chrome por dentro, como Discord.
            if let Some(n) = name.strip_prefix("ALSA plug-in [").and_then(|n| n.strip_suffix(']')) {
                name = n.to_string();
            } else if (name.is_empty() || name.starts_with("WEBRTC") || name == "Chromium") && !vague(&bin.to_lowercase()) {
                name = bin.clone();
            }
            let id = if vague(&bin.to_lowercase()) { name.to_lowercase() } else { bin.to_lowercase() };
            if id.is_empty() {
                return None; // no es de ningún programa (un cable virtual entre salidas)
            }
            let vol = (vols.iter().copied().max()? as f32 / pulse::FULL * 100.0).round() / 100.0;
            Some(Stream { app: App { id, name, vol, muted: s[12].flag(), origin: None, open: false, idle: false }, handle: (s[0].num(), vols.clone()) })
        };
        all.chunks_exact(pulse::STREAM).filter_map(one).collect()
    }

    pub(super) fn scale(vols: &[u32], v: f32) -> Vec<u32> {
        let (top, to) = (vols.iter().copied().max().unwrap_or(0) as f32, (v * pulse::FULL).round());
        vols.iter().map(|c| if top > 0.0 { (*c as f32 / top * to).round() as u32 } else { to as u32 }).collect()
    }

    pub fn set_volume(h: &Handle, v: f32) -> Result<(), String> {
        Pulse::open()?.ask(pulse::STREAM_VOLUME, &[Val::Num(h.0 as u64), Val::Vol(scale(&h.1, v))]).map(|_| ())
    }

    pub fn set_mute(h: &Handle, on: bool) -> Result<(), String> {
        Pulse::open()?.ask(pulse::STREAM_MUTE, &[Val::Num(h.0 as u64), Val::Flag(on)]).map(|_| ())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn app(id: &str, name: &str, vol: f32, muted: bool) -> App {
        App { id: id.into(), name: name.into(), vol, muted, origin: None, open: false, idle: false }
    }

    #[test]
    fn juntos() {
        let l = group([app("firefox", "Firefox", 0.2, true), app("spotify", "Spotify", 1.0, true), app("firefox", "Firefox", 0.7, false), app("abc", "abc", 0.0, false)].into_iter());
        assert_eq!(l, [app("abc", "abc", 0.0, false), app("firefox", "Firefox", 0.7, false), app("spotify", "Spotify", 1.0, true)]);
    }

    #[test]
    fn el_de_la_tecla() {
        let l = [app("chrome", "Google Chrome", 1.0, false), app("discord", "Discord", 1.0, false), app("eldenring", "ELDEN RING", 1.0, false)];
        let p = |id: &str, name: &str| pick(&l, id, name).map(|a| a.id.as_str());
        assert_eq!(p("chrome", ""), Some("chrome"));
        assert_eq!(p("Discord", "Discord"), Some("discord"));
        assert_eq!(p("google-chrome", "Google Chrome"), Some("chrome")); // elegida en otro ordenador
        assert_eq!(p("spotify", "Spotify"), None);
        assert_eq!(p("", ""), None);
    }

    #[test]
    fn de_la_sesion() {
        assert_eq!(session_path(r"{0.0.0.00000000}.{aa-bb}|\Device\HarddiskVolume3\Juegos\Mi juego\Juego.exe%b{00000000-0000}").as_deref(), Some(r"\Device\HarddiskVolume3\Juegos\Mi juego\Juego.exe"));
        assert_eq!(session_path("{0.0.0.00000000}.{aa-bb}|#%b{A9EF3FD9}"), None);
        assert_eq!(session_path(""), None);
    }

    #[cfg(windows)]
    #[test]
    fn windows_contesta() {
        // En un ordenador sin salidas de sonido, la lista está vacía y no hay error.
        assert!(os::streams().is_ok());
        let root = std::env::var("SystemRoot").unwrap();
        assert!(os::description(&format!(r"{root}\explorer.exe")).is_some_and(|d| d.contains("Windows")));
        assert_eq!(os::description(r"C:\no-existe.exe"), None);
    }

    #[cfg(target_os = "linux")]
    #[test]
    fn lista() {
        use crate::pulse::{Val, FULL};
        let s = |i: u32, name: &str, bin: &str, l: f32, r: f32| {
            let mut v = vec![Val::Other; crate::pulse::STREAM];
            v[0] = Val::Num(i as u64);
            v[7] = Val::Vol(vec![(l * FULL) as u32, (r * FULL) as u32]);
            v[13] = Val::Props([("application.name", name), ("application.process.binary", bin), ("application.process.id", &i.to_string())].map(|(k, t)| (k.to_string(), t.to_string())).into());
            v
        };
        let t = [s(1, "Firefox", "firefox", 0.4, 0.5), s(2, "WEBRTC VoiceEngine", "Discord", 1.0, 1.0), s(3, "Hades.exe", "wine64-preloader", 0.0, 0.0), s(4, "ALSA plug-in [mpv]", "mpv", 1.2, 1.2), s(5, "SDM", "sdm-escritorio", 0.01, 0.01), s(6, "", "", 0.09, 0.09)].concat();
        let l: Vec<App> = os::parse(&t, 5).into_iter().map(|s| s.app).collect();
        assert_eq!(l, [app("firefox", "Firefox", 0.5, false), app("discord", "Discord", 1.0, false), app("hades.exe", "Hades.exe", 0.0, false), app("mpv", "mpv", 1.2, false)]);
        assert!(os::parse(&[], 0).is_empty() && os::parse(&t[..5], 0).is_empty() && os::parse(&vec![Val::Other; 28], 0).is_empty());
        assert_eq!(os::scale(&[32768, 65536], 0.5), [16384, 32768]); // un lado más bajo que el otro: sigue igual
        assert_eq!(os::scale(&[0, 0], 1.0), [65536, 65536]);
    }
}
