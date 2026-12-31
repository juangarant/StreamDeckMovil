//! El volumen de cada programa por separado: bajar el juego sin tocar la música.
//!
//! - Windows: es el mismo que enseña su «Mezclador de volumen», y lo recuerda él para la próxima vez.
//! - Linux: el de cada programa en PipeWire o PulseAudio.
//! - Mac: macOS no lo tiene. SDM recoge lo que suena en el programa y lo pone al volumen elegido (mixer_mac.rs).

use crate::same::{same, who};
use serde_json::{json, Value};

/// Al abrir SDM. En Windows y Linux, el volumen de cada programa lo recuerda el sistema; en Mac, SDM.
pub fn start() {
    #[cfg(target_os = "macos")]
    os::start();
}

/// Lo que sabe hacer, para que el móvil no ofrezca lo que aquí no se puede. «descargar»: hay que volver a descargar la app.
pub fn can() -> &'static [&'static str] {
    #[cfg(target_os = "macos")]
    return match (os::here(), os::old_app()) {
        (false, _) => &[],
        (_, true) => &["volumen", "volumenes", "directo", "ambientes", "descargar"],
        _ => &["volumen", "volumenes", "directo", "ambientes", "niveles"],
    };
    #[cfg(windows)]
    return &["volumen", "volumenes", "ambientes", "niveles"];
    #[cfg(target_os = "linux")]
    &["volumen", "volumenes", "ambientes"]
}

/// Mide cuánto suena cada programa (levels.rs).
#[cfg(not(target_os = "linux"))]
pub use os::Meter;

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
    /// En pausa: el sonido lo tiene abierto, pero no está mandando nada.
    pub quiet: bool,
    /// Dónde guarda el sistema su volumen para la próxima vez: en Linux, con qué nombre; en Windows, en qué salida.
    pub kept: String,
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
                o.quiet &= a.quiet;
                o.origin = o.origin.take().into_iter().chain(a.origin).min_by_key(|(_, pid)| *pid); // siempre el mismo
            }
            None => out.push(a),
        }
    }
    out.sort_by_key(|a| a.name.to_lowercase());
    out
}

/// Cuál de estos es el de la tecla: el mismo o, si se eligió en otro ordenador, el que le corresponde en este.
pub fn pick<'a>(apps: &'a [App], id: &str, name: &str) -> Option<&'a App> {
    let want = who(id, name);
    apps.iter().find(|a| !id.is_empty() && a.id.eq_ignore_ascii_case(id)).or_else(|| apps.iter().find(|a| same(&want, &who(&a.id, &a.name))))
}

fn row(a: &App) -> Value {
    let mut r = json!({ "id": a.id, "name": a.name, "vol": (a.vol as f64 * 1000.0).round() / 1000.0, "muted": a.muted });
    if a.open {
        r["open"] = json!(true);
    }
    if a.quiet {
        r["quiet"] = json!(true);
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
    crate::open::add(&mut apps, |id, _, _| Some(os::now(id)));
    #[cfg(not(target_os = "macos"))]
    {
        let saved = std::cell::OnceCell::new();
        crate::open::add(&mut apps, |id, name, kept| os::now(saved.get_or_init(os::saved), id, name, kept));
    }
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
        let a = pick(&apps, id, name)?;
        let mut r = row(a);
        if a.id != *id {
            r["here"] = json!(a.id); // cómo se llama en este ordenador: así viene en los niveles (levels.rs)
        }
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

/// Cómo hay que dejar un programa.
pub struct Wish {
    pub id: String,
    pub name: String,
    pub vol: f32,
    pub muted: bool,
}

/// Deja varios programas como se guardaron, de una vez: los ambientes de sonido. A los que no suenan, y a los cerrados que ya
/// han sonado aquí alguna vez, se les pone en cuanto empiecen. `missing`: los que no se sabe cuáles son.
pub fn apply(wishes: &[Wish]) -> Result<Value, String> {
    let (apps, all) = look()?;
    let mut missing = Vec::new();
    let mut found: Vec<(App, f32, bool)> = Vec::new();
    for w in wishes {
        match pick(&apps, &w.id, &w.name).cloned().or_else(|| crate::open::noted(&w.id, &w.name)) {
            Some(a) if found.iter().any(|f| f.0.id == a.id) => {} // guardado dos veces, de dos ordenadores: vale el primero
            Some(a) => found.push((a, if w.vol.is_finite() { w.vol.clamp(0.0, 1.5) } else { 1.0 }, w.muted)),
            None => missing.push(if w.name.is_empty() { &w.id } else { &w.name }),
        }
    }
    if found.is_empty() {
        return Err("ninguno de esos programas está abierto en el ordenador".into());
    }
    let wrong = put(&found, &all);
    crate::live::poke();
    match wrong {
        Some(e) => Err(e),
        None => Ok(json!({ "ok": true, "done": found.len(), "missing": missing })),
    }
}

/// Se les cambia a todos, aunque alguno falle. Devuelve lo que ha fallado.
#[cfg(target_os = "macos")]
fn put(found: &[(App, f32, bool)], _: &[Stream<os::Handle>]) -> Option<String> {
    os::put(&found.iter().map(|(a, vol, muted)| (a.id.clone(), *vol, *muted)).collect::<Vec<_>>()).err()
}

#[cfg(not(target_os = "macos"))]
fn put(found: &[(App, f32, bool)], all: &[Stream<os::Handle>]) -> Option<String> {
    let mut wrong = None;
    for (a, vol, muted) in found {
        if a.idle {
            crate::open::want(a, *vol, *muted);
            continue;
        }
        let one = |s: &Stream<os::Handle>| {
            let volume = || if (s.app.vol - vol).abs() > 0.004 { os::set_volume(&s.handle, *vol) } else { Ok(()) };
            let mute = || if s.app.muted != *muted { os::set_mute(&s.handle, *muted) } else { Ok(()) };
            // Que no se oiga un instante a otro volumen.
            if *muted { mute().and_then(|_| volume()) } else { volume().and_then(|_| mute()) }
        };
        // Uno puede acabarse justo ahora (se cierra una pestaña): vale con que haya otro.
        let did: Vec<_> = all.iter().filter(|s| s.app.id == a.id).map(one).collect();
        if !did.iter().any(|r| r.is_ok()) {
            wrong = did.into_iter().find_map(|r| r.err()).map(|e| format!("«{}»: {e}", a.name)).or(wrong);
        }
    }
    wrong
}

// ---------------------------------------------------------------- Windows

#[cfg(windows)]
mod os {
    use super::{App, Stream};
    use windows::core::Interface;
    use windows::Win32::Media::Audio::{eMultimedia, eRender, AudioSessionStateActive, AudioSessionStateExpired, IAudioSessionControl2, IAudioSessionManager2, IDeviceTopology, IMMDevice, IMMDeviceEnumerator, ISimpleAudioVolume, MMDeviceEnumerator, DEVICE_STATE_ACTIVE};
    use windows::Win32::Media::Audio::Endpoints::IAudioMeterInformation;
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
                let Ok(d) = c.Item(d) else { continue };
                let Ok(m) = d.Activate::<IAudioSessionManager2>(CLSCTX_ALL, None) else { continue };
                let out_at = wire(&d);
                let Ok(l) = m.GetSessionEnumerator() else { continue };
                for i in 0..l.GetCount().unwrap_or(0) {
                    if let Ok(Some(mut s)) = l.GetSession(i).and_then(|s| read(&s.cast()?)) {
                        s.app.kept = out_at.clone();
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
        let quiet = s.GetState()? != AudioSessionStateActive;
        let app = App { id, name, vol: v.GetMasterVolume()?, muted: v.GetMute()?.as_bool(), origin: None, open: false, idle: false, quiet, kept: String::new() };
        Ok(Some(Stream { app, handle: Handle(v, crate::system::Com::new()) }))
    }

    /// Cómo llama Windows a una salida donde guarda los volúmenes («{2}.\\?\…»): no es su nombre de siempre.
    unsafe fn wire(d: &IMMDevice) -> String {
        static SEEN: std::sync::Mutex<std::collections::BTreeMap<String, String>> = std::sync::Mutex::new(std::collections::BTreeMap::new());
        let text = |p: windows::core::PWSTR| {
            let t = p.to_string().unwrap_or_default();
            CoTaskMemFree(Some(p.0 as *const _));
            t
        };
        let Ok(id) = d.GetId().map(text) else { return String::new() };
        let mut seen = SEEN.lock().unwrap_or_else(|e| e.into_inner());
        if let Some(w) = seen.get(&id) {
            return w.clone();
        }
        let w = d.Activate::<IDeviceTopology>(CLSCTX_ALL, None).and_then(|t| t.GetConnector(0)).and_then(|c| c.GetConnectorIdConnectedTo()).map(text).unwrap_or_default();
        seen.insert(id, w.clone());
        w
    }

    /// Cómo dejó Windows el volumen de cada programa en cada salida, y si estaba silenciado: así volverá a sonar.
    pub struct Saved {
        /// Salida, archivo del programa, volumen y silencio.
        all: Vec<(String, String, f32, bool)>,
        /// La salida puesta ahora.
        main: String,
    }

    pub fn saved() -> Saved {
        use windows::core::{w, HSTRING, PWSTR};
        use windows::Win32::System::Registry::{RegCloseKey, RegEnumKeyExW, RegGetValueW, RegOpenKeyExW, HKEY, HKEY_CURRENT_USER, KEY_READ, RRF_RT_ANY, RRF_RT_REG_SZ};
        let _com = crate::system::Com::new();
        let mut out = Saved { all: Vec::new(), main: String::new() };
        unsafe {
            let main = CoCreateInstance::<_, IMMDeviceEnumerator>(&MMDeviceEnumerator, None, CLSCTX_ALL).and_then(|e| e.GetDefaultAudioEndpoint(eRender, eMultimedia));
            out.main = main.map(|d| wire(&d)).unwrap_or_default();
            let mut store = HKEY::default();
            if RegOpenKeyExW(HKEY_CURRENT_USER, w!("Software\\Microsoft\\Internet Explorer\\LowRegistry\\Audio\\PolicyConfig\\PropertyStore"), None, KEY_READ, &mut store).is_err() {
                return out;
            }
            for i in 0.. {
                let (mut name, mut n) = ([0u16; 256], 256u32);
                if RegEnumKeyExW(store, i, Some(PWSTR(name.as_mut_ptr())), &mut n, None, None, None, None).is_err() {
                    break;
                }
                let name = String::from_utf16_lossy(&name[..n as usize]);
                let (mut text, mut size) = ([0u16; 1024], 2048u32);
                if RegGetValueW(store, &HSTRING::from(&name), None, RRF_RT_REG_SZ, None, Some(text.as_mut_ptr() as _), Some(&mut size)).is_err() {
                    continue;
                }
                let whole = String::from_utf16_lossy(&text[..(size as usize / 2).saturating_sub(1)]);
                let Some((at, file)) = whole.split_once('|').map(|w| w.0).zip(super::session_path(&whole)) else { continue };
                let inside = HSTRING::from(format!("{name}\\{{219ED5A0-9CBF-4F3A-B927-37C9E5C5F14F}}"));
                let blob = |k: windows::core::PCWSTR| {
                    let (mut b, mut size) = ([0u8; 64], 64u32);
                    RegGetValueW(store, &inside, k, RRF_RT_ANY, None, Some(b.as_mut_ptr() as _), Some(&mut size)).is_ok().then(|| b[..size as usize].to_vec())
                };
                // El que nunca se ha tocado no lleva nada dentro: está entero.
                let vol = blob(w!("3")).and_then(|b| super::kept_volume(&b)).unwrap_or(1.0);
                let muted = blob(w!("5")).is_some_and(|b| super::kept_mute(&b));
                out.all.push((at.to_string(), file, vol, muted));
            }
            let _ = RegCloseKey(store);
        }
        out
    }

    /// El de uno que no suena: en la salida donde se le oyó o, si no, en la que está puesta.
    pub fn now(s: &Saved, id: &str, _name: &str, kept: &str) -> Option<(f32, bool)> {
        let at = if kept.is_empty() { &s.main } else { kept };
        let at = super::port(at);
        let same: Vec<_> = s.all.iter().filter(|a| !at.is_empty() && super::port(&a.0) == at && crate::active::stem(&a.1).eq_ignore_ascii_case(id)).collect();
        // Puede haber otro que se llame igual, o el mismo en la carpeta de una versión anterior: cada uno tiene el suyo.
        let own = path(id).map(|p| super::tail(&p));
        let one = same.iter().find(|a| own.as_ref() == Some(&super::tail(&a.1))).or(if same.len() == 1 { same.first() } else { None });
        one.map(|a| (a.2, a.3))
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

    /// Lo que mueve las rayas verdes del mezclador de Windows. (Se suelta antes que COM: por eso va primero.)
    pub struct Meter {
        all: Vec<(String, IAudioMeterInformation)>,
        looked: Option<std::time::Instant>,
        _com: crate::system::Com,
    }

    impl Meter {
        pub fn new() -> Self {
            Meter { all: Vec::new(), looked: None, _com: crate::system::Com::new() }
        }

        /// Lo más fuerte que está sonando cada uno, antes de aplicarle su volumen.
        pub fn read(&mut self) -> Option<Vec<(String, f32)>> {
            if self.looked.is_none_or(|t| t.elapsed().as_millis() > 1000) {
                self.all = streams().unwrap_or_default().into_iter().filter_map(|s| Some((s.app.id, s.handle.0.cast().ok()?))).collect();
                self.looked = Some(std::time::Instant::now());
            }
            let mut out: Vec<(String, f32)> = Vec::new();
            for (id, m) in &self.all {
                let peak = unsafe { m.GetPeakValue() }.unwrap_or(0.0);
                match out.iter_mut().find(|o| o.0 == *id) {
                    Some(o) => o.1 = o.1.max(peak),
                    None => out.push((id.clone(), peak)),
                }
            }
            Some(out)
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

/// El volumen y el silencio como los guarda Windows en el registro: el tipo del dato (4: decimal; 11: sí o no) y, en el octavo, el dato.
#[cfg(any(windows, test))]
fn kept_volume(b: &[u8]) -> Option<f32> {
    let v = f32::from_le_bytes(b.get(8..12)?.try_into().ok()?);
    (b.starts_with(&[4, 0]) && (0.0..=1.0).contains(&v)).then_some(v)
}
/// Una salida, sin qué número de aparato es: «{2}.\\?\root#media#0000#{…}\topo/1» → «{2}.\\?\root#media#{…}\topo/1». Así la apunta el registro.
#[cfg(any(windows, test))]
fn port(id: &str) -> String {
    let mut parts: Vec<&str> = id.split('#').collect();
    if parts.len() > 3 && parts[3].starts_with('{') {
        parts.remove(2);
    }
    parts.join("#").to_lowercase()
}
/// Un archivo sin decir en qué disco: «C:\Juegos\juego.exe» y «\Device\HarddiskVolume3\Juegos\juego.exe» son el mismo.
#[cfg(any(windows, test))]
fn tail(p: &str) -> String {
    let p = p.to_lowercase();
    if p.starts_with("\\device\\") { p.split('\\').skip(3).collect::<Vec<_>>().join("\\") } else { p.split_once(":\\").map_or(p.as_str(), |x| x.1).to_string() }
}
#[cfg(any(windows, test))]
fn kept_mute(b: &[u8]) -> bool {
    b.starts_with(&[11, 0]) && b.get(8..10).is_some_and(|b| b != [0, 0])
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
        Ok(parse(&Pulse::streams()?, std::process::id()))
    }

    /// Programas que ponen en marcha a otros: su nombre no dice cuál es. (Los juegos de Windows con Proton, por ejemplo.)
    fn vague(bin: &str) -> bool {
        bin.is_empty() || bin == "java" || bin == "electron" || ["wine", "python", "pw-", "gst-", "gjs", "node"].iter().any(|p| bin.starts_with(p))
    }

    fn inside(name: &str) -> Option<&str> {
        ["ALSA plug-in [", "PipeWire ALSA ["].iter().find_map(|p| name.strip_prefix(p)?.strip_suffix(']'))
    }

    /// Cómo dejó el sistema el volumen de cada programa, y si estaba silenciado: así volverá a sonar. Lo guarda WirePlumber
    /// (Ubuntu) en un archivo, un segundo después de cada cambio: «Output/Audio:application.name:Firefox={…}».
    pub type Saved = Vec<(String, f32, bool)>;
    pub fn saved() -> Saved {
        let home = std::env::var_os("XDG_STATE_HOME").filter(|d| !d.is_empty()).map(std::path::PathBuf::from).or_else(|| Some(std::path::PathBuf::from(std::env::var_os("HOME")?).join(".local/state")));
        let Some(dir) = home.map(|h| h.join("wireplumber")) else { return Vec::new() };
        // El segundo es el de las versiones 0.4 (Ubuntu 24.04). Si están los dos, es que se actualizó.
        std::fs::read_to_string(dir.join("stream-properties")).map(|t| read_saved(&t)).or_else(|_| std::fs::read_to_string(dir.join("restore-stream")).map(|t| read_saved(&t))).unwrap_or_default()
    }

    pub(super) fn read_saved(t: &str) -> Saved {
        let mut out: std::collections::BTreeMap<String, (Option<f32>, bool)> = Default::default();
        for l in t.lines() {
            let Some((key, value)) = l.strip_prefix("Output/Audio:").and_then(|l| l.split_once('=')) else { continue };
            // Las letras que no caben en ese archivo: «\s» es un espacio, «\o» un corchete…
            let mut plain = String::new();
            let mut c = key.chars();
            while let Some(x) = c.next() {
                plain.push(if x != '\\' { x } else { match c.next() { Some('s') => ' ', Some('o') => '[', Some('c') => ']', Some('e') => '=', x => x.unwrap_or('\\') } });
            }
            let top = |l: &mut dyn Iterator<Item = f32>| l.reduce(f32::max);
            if value.starts_with('{') {
                let Ok(v) = serde_json::from_str::<serde_json::Value>(value) else { continue };
                let vol = v["channelVolumes"].as_array().and_then(|l| top(&mut l.iter().filter_map(|x| Some(x.as_f64()? as f32))));
                out.insert(plain, (vol, v["mute"] == true));
            } else if let Some(k) = plain.strip_suffix(":channelVolumes") {
                out.entry(k.into()).or_default().0 = top(&mut value.split(';').filter_map(|x| x.trim().parse().ok()));
            } else if let Some(k) = plain.strip_suffix(":mute") {
                out.entry(k.into()).or_default().1 = value.trim() == "true";
            }
        }
        // Lo que se guarda es la fuerza del sonido; lo que se enseña, su raíz cúbica.
        out.into_iter().filter_map(|(k, (v, m))| Some((k, (v?.max(0.0).cbrt() * 100.0).round() / 100.0, m))).collect()
    }

    /// El de uno que no suena. Si aún no se le ha oído (`kept` vacío), se le busca por su nombre.
    pub fn now(all: &Saved, id: &str, name: &str, kept: &str) -> Option<(f32, bool)> {
        if !kept.is_empty() {
            return all.iter().find(|s| s.0 == kept).map(|s| (s.1, s.2));
        }
        let apps: Vec<App> = all.iter().filter_map(|s| {
            let n = s.0.strip_prefix("application.name:").map(|n| inside(n).unwrap_or(n)).or_else(|| s.0.strip_prefix("application.id:"))?;
            Some(App { id: n.to_lowercase(), name: n.into(), vol: s.1, muted: s.2, origin: None, open: false, idle: false, quiet: false, kept: String::new() })
        }).collect();
        super::pick(&apps, id, name).map(|a| (a.vol, a.muted))
    }

    pub(super) fn parse(all: &[Val], me: u32) -> Vec<Stream<Handle>> {
        let one = |s: &[Val]| {
            let (Val::Vol(vols), Val::Props(props)) = (&s[7], &s[13]) else { return None };
            let prop = |k: &str| props.get(k).map(|t| t.trim().to_string()).unwrap_or_default();
            if prop("application.process.id") == me.to_string() {
                return None;
            }
            // Así lo apunta WirePlumber: con lo primero que diga de esto.
            let kept = ["media.role", "application.id", "application.name", "media.name", "node.name"].iter().find_map(|k| Some(format!("{k}:{}", props.get(*k)?))).unwrap_or_default();
            let mut bin = prop("application.process.binary");
            let mut name = prop("application.name");
            // Los avisos y pitidos del escritorio (los toca «libcanberra»): duran un instante y no son de ningún programa.
            if prop("media.role") == "event" || [&bin, &name].iter().any(|t| t.to_lowercase().contains("canberra")) || crate::open::desktop(&bin.to_lowercase()) {
                return None;
            }
            // «ALSA plug-in [mpv]» o «PipeWire ALSA [mpv]» (este no dice ni el proceso ni el archivo: solo queda el nombre),
            // y lo que dicen los programas que usan el sonido de Chrome por dentro, como Discord.
            if let Some(n) = inside(&name) {
                name = n.to_string();
                if bin.is_empty() {
                    bin = name.clone();
                }
            } else if (name.is_empty() || name.starts_with("WEBRTC") || name == "Chromium") && !vague(&bin.to_lowercase()) {
                name = bin.clone();
            }
            let id = if vague(&bin.to_lowercase()) { name.to_lowercase() } else { bin.to_lowercase() };
            if id.is_empty() || id.starts_with("sdm-escritorio") {
                return None; // no es de ningún programa (un cable virtual entre salidas), o son los sonidos de SDM
            }
            let vol = (vols.iter().copied().max()? as f32 / pulse::FULL * 100.0).round() / 100.0;
            Some(Stream { app: App { id, name, vol, muted: s[12].flag(), origin: None, open: false, idle: false, quiet: s[14].flag(), kept }, handle: (s[0].num(), vols.clone()) })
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
        App { id: id.into(), name: name.into(), vol, muted, origin: None, open: false, idle: false, quiet: false, kept: String::new() }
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
        let t = [s(1, "Firefox", "firefox", 0.4, 0.5), s(2, "WEBRTC VoiceEngine", "Discord", 1.0, 1.0), s(3, "Hades.exe", "wine64-preloader", 0.0, 0.0), s(4, "ALSA plug-in [mpv]", "mpv", 1.2, 1.2), s(5, "SDM", "sdm-escritorio", 0.01, 0.01), s(6, "", "", 0.09, 0.09), s(7, "PipeWire ALSA [sdm-escritorio]", "", 1.0, 1.0), s(8, "PipeWire ALSA [Juego]", "", 1.0, 1.0)].concat();
        let l: Vec<App> = os::parse(&t, 5).into_iter().map(|s| s.app).collect();
        assert_eq!(os::parse(&t, 5)[0].app.kept, "application.name:Firefox");
        let l: Vec<App> = l.into_iter().map(|a| App { kept: String::new(), ..a }).collect();
        assert_eq!(l, [app("firefox", "Firefox", 0.5, false), app("discord", "Discord", 1.0, false), app("hades.exe", "Hades.exe", 0.0, false), app("mpv", "mpv", 1.2, false), app("juego", "Juego", 1.0, false)]);
        assert!(os::parse(&[], 0).is_empty() && os::parse(&t[..5], 0).is_empty() && os::parse(&vec![Val::Other; 28], 0).is_empty());
        assert_eq!(os::scale(&[32768, 65536], 0.5), [16384, 32768]); // un lado más bajo que el otro: sigue igual
        assert_eq!(os::scale(&[0, 0], 1.0), [65536, 65536]);
    }

    /// Copiado del registro de un Windows, con un programa al 37 % y silenciado.
    #[test]
    fn registro_de_windows() {
        assert_eq!(kept_volume(b"\x04\x00\x00\x00\x00\x00\x00\x00\xa4p\xbd>\x00\x00\x00\x00"), Some(0.37));
        assert!(kept_mute(b"\x0b\x00\x00\x00\x00\x00\x00\x00\xff\xff\x00\x00") && !kept_mute(b"\x0b\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00\x00"));
        assert!(kept_volume(b"\x04\x00").is_none() && kept_volume(b"\x04 \x00\x00\x00\x00\x00\x00\x18\x00\x00\x00").is_none() && !kept_mute(b""));
        assert_eq!(tail(r"C:\Juegos\Juego.exe"), tail(r"\Device\HarddiskVolume3\juegos\juego.exe"));
        assert_ne!(tail(r"C:\Discord\app-1\Discord.exe"), tail(r"\Device\HarddiskVolume3\Discord\app-2\Discord.exe"));
        let (own, noted) = (r"{2}.\\?\root#media#0000#{6994AD04}\out1_topo/00010001", r"{2}.\\?\root#media#{6994ad04}\out1_topo/00010001");
        assert!(port(own) == port(noted) && port(own) != port(r"{2}.\\?\root#media#0000#{6994ad04}\out2_topo/00010001") && port("").is_empty());
        assert_eq!(session_path(r"{2}.\\?\root#media#{6994}\topo/00010001|\Device\HarddiskVolume3\Python\python.exe%b{0}").as_deref(), Some(r"\Device\HarddiskVolume3\Python\python.exe"));
    }

    /// Lo que guardan de verdad WirePlumber 0.5 (Ubuntu 26.04) y 0.4 (24.04).
    #[cfg(target_os = "linux")]
    #[test]
    fn guardado() {
        let s = os::read_saved("[stream-properties]\nAudio/Sink:node.name:nada={\"mute\":false, \"channelVolumes\":[1.000000]}\nOutput/Audio:application.name:Firefox={\"volume\":1.000000, \"channelMap\":[\"FL\", \"FR\"], \"mute\":true, \"channelVolumes\":[0.063997, 0.01]}\nOutput/Audio:application.name:Google\\sChrome={\"mute\":false, \"channelVolumes\":[0.125]}\nOutput/Audio:application.name:WEBRTC\\sVoiceEngine={\"mute\":false, \"channelVolumes\":[0.027]}\n");
        assert_eq!(os::now(&s, "firefox", "Firefox", ""), Some((0.4, true)));
        assert_eq!(os::now(&s, "chrome", "Google Chrome", ""), Some((0.5, false)));
        assert_eq!(os::now(&s, "discord", "Discord", ""), None);
        assert_eq!(os::now(&s, "discord", "Discord", "application.name:WEBRTC VoiceEngine"), Some((0.3, false)));
        let s = os::read_saved("[restore-stream]\nOutput/Audio:application.name:PipeWire\\sALSA\\s\\ojuego\\c:channelVolumes=0.125;0.125;\nOutput/Audio:application.name:PipeWire\\sALSA\\s\\ojuego\\c:mute=true\n");
        assert_eq!(os::now(&s, "juego", "Juego", ""), Some((0.5, true)));
        assert!(os::read_saved("x\n=\nOutput/Audio:a={\nOutput/Audio:b\\").is_empty());
    }
}
