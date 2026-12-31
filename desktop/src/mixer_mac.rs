//! El volumen de cada programa en Mac (macOS 14.2 o posterior).
//!
//! macOS no tiene un mando para cada programa, pero deja que una app recoja lo que suena en otro: SDM lo recoge, lo pone
//! al volumen elegido y lo manda a la misma salida. Solo con los programas que se han bajado o silenciado: los demás
//! suenan por su camino de siempre, y uno que vuelve al máximo también. Si SDM se cierra, macOS los devuelve a su sitio.
//!
//! Hace falta el permiso de grabar el audio del sistema. Sin él, macOS no da un error: da silencio. Por eso nunca se calla
//! el original hasta haber recibido de verdad algo de sonido.

use super::{App, Stream};
use crate::system::core_audio::{code, get, list, text, Address, GLOBAL, SYSTEM};
use objc2::rc::{autoreleasepool, Retained};
use objc2::runtime::{AnyClass, AnyObject, Bool};
use objc2::{class, msg_send};
use objc2_foundation::NSString;
use std::collections::{BTreeMap, HashMap};
use std::ffi::{c_void, CStr};
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering::Relaxed};
use std::sync::{Arc, Condvar, Mutex, Once, OnceLock};
use std::time::{Duration, Instant};

const OLD: &str = "para cambiar el volumen de cada programa hace falta macOS 14.2 o posterior";
const ASK: &str = "el Mac te está pidiendo permiso para el audio: acéptalo y vuelve a probar";
const DENIED: &str = "falta un permiso en el Mac: Ajustes del Sistema → Privacidad y seguridad → «Grabación de pantalla y del audio del sistema», y activa SDM";
const OLD_APP: &str = "la app de SDM del Mac es antigua y no puede pedir el permiso del audio: descárgala otra vez, solo esta vez";

const fn sys(s: &[u8; 4]) -> Address {
    Address { selector: code(s), scope: GLOBAL, element: 0 }
}
const OUTPUT: u32 = code(b"outp");
const INPUT: u32 = code(b"inpt");

// ---------------------------------------------------------------- Lo que solo tienen los macOS nuevos

type IoProc = unsafe extern "C" fn(u32, *const c_void, *const Buffers, *const c_void, *mut Buffers, *const c_void, *mut c_void) -> i32;

/// Funciones que en un macOS anterior no existen: se buscan al usarlas, o SDM no se abriría en él.
struct Api {
    create_tap: unsafe extern "C" fn(*const AnyObject, *mut u32) -> i32,
    destroy_tap: unsafe extern "C" fn(u32) -> i32,
    class: &'static AnyClass,
}

fn symbol(name: &CStr) -> Option<*mut c_void> {
    let p = unsafe { libc::dlsym(libc::RTLD_DEFAULT, name.as_ptr()) };
    (!p.is_null()).then_some(p)
}

fn api() -> Option<&'static Api> {
    static API: OnceLock<Option<Api>> = OnceLock::new();
    API.get_or_init(|| unsafe {
        Some(Api {
            create_tap: std::mem::transmute::<*mut c_void, unsafe extern "C" fn(*const AnyObject, *mut u32) -> i32>(symbol(c"AudioHardwareCreateProcessTap")?),
            destroy_tap: std::mem::transmute::<*mut c_void, unsafe extern "C" fn(u32) -> i32>(symbol(c"AudioHardwareDestroyProcessTap")?),
            class: AnyClass::get(c"CATapDescription")?,
        })
    })
    .as_ref()
}

pub fn here() -> bool {
    api().is_some()
}

#[link(name = "CoreAudio", kind = "framework")]
extern "C" {
    fn AudioHardwareCreateAggregateDevice(desc: *const AnyObject, out: *mut u32) -> i32;
    fn AudioHardwareDestroyAggregateDevice(id: u32) -> i32;
    fn AudioDeviceCreateIOProcID(dev: u32, f: IoProc, data: *mut c_void, out: *mut Option<IoProc>) -> i32;
    fn AudioDeviceDestroyIOProcID(dev: u32, f: Option<IoProc>) -> i32;
    fn AudioDeviceStart(dev: u32, f: Option<IoProc>) -> i32;
    fn AudioDeviceStop(dev: u32, f: Option<IoProc>) -> i32;
    fn AudioObjectSetPropertyData(id: u32, a: *const Address, qsize: u32, q: *const c_void, size: u32, data: *const c_void) -> i32;
    fn AudioObjectAddPropertyListener(id: u32, a: *const Address, f: Listener, data: *mut c_void) -> i32;
}
type Listener = unsafe extern "C" fn(u32, u32, *const Address, *mut c_void) -> i32;

// ---------------------------------------------------------------- El permiso

#[derive(PartialEq)]
enum Permit {
    Yes,
    No,
    Unasked,
}

/// macOS no tiene una forma pública de preguntarlo: se hace como los demás programas que recogen audio.
fn tcc(name: &CStr) -> Option<*mut c_void> {
    static LIB: OnceLock<usize> = OnceLock::new();
    let lib = *LIB.get_or_init(|| unsafe { libc::dlopen(c"/System/Library/PrivateFrameworks/TCC.framework/TCC".as_ptr(), libc::RTLD_NOW) } as usize);
    if lib == 0 {
        return None;
    }
    let p = unsafe { libc::dlsym(lib as *mut c_void, name.as_ptr()) };
    (!p.is_null()).then_some(p)
}

fn permit() -> Permit {
    let Some(f) = tcc(c"TCCAccessPreflight") else { return Permit::Yes }; // si hiciera falta, macOS lo pide al empezar
    let f: unsafe extern "C" fn(*const NSString, *const c_void) -> i32 = unsafe { std::mem::transmute(f) };
    match unsafe { f(&*NSString::from_str("kTCCServiceAudioCapture"), std::ptr::null()) } {
        0 => Permit::Yes,
        1 => Permit::No,
        _ => Permit::Unasked,
    }
}

/// La app que ya estaba instalada antes de existir esto no dice para qué quiere el permiso, y entonces macOS lo niega sin
/// preguntar. SDM no se cambia a sí mismo (launcher.rs), así que hay que descargarla otra vez.
pub fn old_app() -> bool {
    let plist = crate::launcher::app_exe().ok().and_then(|p| std::fs::read(p.parent()?.parent()?.join("Info.plist")).ok());
    here() && plist.is_some_and(|t| !String::from_utf8_lossy(&t).contains("NSAudioCaptureUsageDescription")) && permit() != Permit::Yes
}

fn request() {
    let Some(f) = tcc(c"TCCAccessRequest") else { return };
    let f: unsafe extern "C" fn(*const NSString, *const c_void, *const c_void) = unsafe { std::mem::transmute(f) };
    let done = block2::RcBlock::new(|yes: u8| crate::log::line(&format!("permiso del audio del Mac: {}", if yes != 0 { "sí" } else { "no" })));
    unsafe { f(&*NSString::from_str("kTCCServiceAudioCapture"), std::ptr::null(), &*done as *const _ as *const c_void) };
}

// ---------------------------------------------------------------- Quién suena

/// De qué app es un proceso: Chrome o Safari suenan desde otro suyo, que no tiene icono en el Dock y a veces sí un nombre raro.
fn owner(pid: i32) -> Option<App> {
    static RESPONSIBLE: OnceLock<Option<usize>> = OnceLock::new();
    let find = RESPONSIBLE.get_or_init(|| symbol(c"responsibility_get_pid_responsible_for_pid").map(|p| p as usize));
    let boss = find.map(|p| unsafe { std::mem::transmute::<usize, unsafe extern "C" fn(i32) -> i32>(p)(pid) }).filter(|p| *p > 0 && *p != pid);
    let app = |p: i32, dock: bool| {
        let app = objc2_app_kit::NSRunningApplication::runningApplicationWithProcessIdentifier(p)?;
        if dock && app.activationPolicy() != objc2_app_kit::NSApplicationActivationPolicy::Regular {
            return None;
        }
        let name = app.localizedName()?.to_string();
        if name.is_empty() {
            return None;
        }
        let bundle = app.bundleIdentifier().map(|b| b.to_string());
        let id = bundle.as_ref().unwrap_or(&name).to_lowercase();
        Some(App { id, name, vol: 1.0, muted: false, origin: bundle.map(|b| (b, p)), open: false, idle: false, quiet: false, kept: String::new() })
    };
    // Si no está en el Dock y trabaja para otra app, cuenta como ella. Si esa otra no tiene nombre, el suyo es mejor que nada.
    app(pid, true).or_else(|| app(boss?, false)).or_else(|| app(pid, false))
}

struct Sound {
    app: App,
    /// Los procesos con los que suena, como los llama CoreAudio. En pausa, ninguno.
    procs: Vec<u32>,
    device: Option<u32>,
}

/// Los que han sonado desde que se abrió SDM y siguen abiertos: en pausa también se les puede cambiar el volumen.
static SEEN: Mutex<Vec<u32>> = Mutex::new(Vec::new());

fn programs() -> Vec<Sound> {
    autoreleasepool(|_| {
        let me = std::process::id() as i32;
        let all = list(SYSTEM, &sys(b"prs#"));
        let Ok(mut seen) = SEEN.lock() else { return Vec::new() };
        seen.retain(|p| all.contains(p));
        let mut out: Vec<Sound> = Vec::new();
        for p in all {
            let on = get::<u32>(p, &sys(b"piro")).unwrap_or(0) != 0;
            if !on && !seen.contains(&p) {
                continue;
            }
            let Some(app) = get::<i32>(p, &sys(b"ppid")).filter(|p| *p > 0 && *p != me).and_then(owner) else { continue };
            if on && !seen.contains(&p) {
                seen.push(p);
            }
            let i = out.iter().position(|s| s.app.id == app.id).unwrap_or_else(|| {
                out.push(Sound { app, procs: Vec::new(), device: None });
                out.len() - 1
            });
            if on {
                out[i].procs.push(p);
                out[i].device = out[i].device.or_else(|| list(p, &Address { selector: code(b"pdv#"), scope: OUTPUT, element: 0 }).first().copied());
            }
        }
        out.iter_mut().for_each(|s| s.procs.sort());
        out
    })
}

// ---------------------------------------------------------------- Un programa por el camino de SDM

#[repr(C)]
struct Buffer {
    channels: u32,
    bytes: u32,
    data: *mut f32,
}

#[repr(C)]
struct Buffers {
    count: u32,
    list: [Buffer; 1],
}

impl Buffers {
    unsafe fn all<'a>(p: *const Buffers) -> &'a [Buffer] {
        if p.is_null() { &[] } else { std::slice::from_raw_parts((*p).list.as_ptr(), (*p).count as usize) }
    }
}

/// Lo que comparten quien manda y el hilo del sonido, que no puede esperar a nadie.
struct Gain {
    want: AtomicU32,
    now: AtomicU32,
    /// Lo que ha llegado, contado en muestras: las que no son silencio, las que lo son y las que van seguidas sin un hueco.
    heard: AtomicU32,
    silence: AtomicU32,
    solid: AtomicU32,
    /// Por dónde tiene que seguir el sonido, y cuántas veces se ha saltado un trozo: el Mac se ha atascado.
    next: AtomicU64,
    skips: AtomicU32,
    /// Lo más fuerte que ha sonado (peak_of).
    peak: Arc<AtomicU32>,
    /// El original está callado: ahora suena esto.
    live: bool,
    left: usize,
    right: usize,
}

/// El sonido de un programa, recogido por SDM. Al soltarlo se deshace todo, y el programa sigue como si nada.
struct Line<T> {
    tap: u32,
    device: u32,
    run: Option<IoProc>,
    /// Lo que usa el hilo del sonido.
    data: Arc<T>,
}

struct Route {
    line: Line<Gain>,
    procs: Vec<u32>,
    out: u32,
    rate: f64,
    born: Instant,
    /// Desde cuándo está en pausa el programa, y si ya se ha parado esto.
    quiet: Option<Instant>,
    resting: bool,
    /// Para saber si sigue llegando sonido (Route::listen): cuántas veces se había atascado el Mac, y con cuántos segundos de
    /// silencio se duda, ahora y la próxima vez.
    skips: u32,
    due: f64,
    wait: f64,
    doubt: bool,
    /// Otro igual, que no suena, por si este se ha quedado mudo. Y lo que había oído este cuando empezó a oír el otro.
    spare: Option<Box<Route>>,
    from: u32,
}

unsafe extern "C" fn play(_: u32, _: *const c_void, input: *const Buffers, time: *const c_void, output: *mut Buffers, _: *const c_void, data: *mut c_void) -> i32 {
    let g = &*(data as *const Gain);
    let outs = Buffers::all(output);
    for o in outs {
        if !o.data.is_null() {
            std::ptr::write_bytes(o.data as *mut u8, 0, o.bytes as usize);
        }
    }
    // Los de la propia salida (el micrófono de unos cascos) van antes: lo del programa es siempre lo último.
    let Some(src) = Buffers::all(input).last().filter(|b| !b.data.is_null() && b.channels > 0) else { return 0 };
    let (n, frames) = (src.channels as usize, src.bytes as usize / 4 / src.channels as usize);
    let src = std::slice::from_raw_parts(src.data, frames * n);
    let (mut heard, mut peak) = (0, 0.0f32);
    for f in src.chunks_exact(n) {
        let top = f.iter().fold(0.0f32, |m, s| m.max(s.abs()));
        heard += (top > 1e-6) as usize;
        peak = peak.max(top);
    }
    g.peak.fetch_max(peak.to_bits(), Relaxed);
    g.heard.fetch_add(heard as u32, Relaxed);
    if heard * 20 < frames * 19 {
        g.silence.fetch_add((frames - heard) as u32, Relaxed);
        g.solid.store(0, Relaxed);
    } else {
        g.solid.fetch_add(frames as u32, Relaxed);
    }
    let at = *(time as *const f64); // lo primero de AudioTimeStamp: el momento, contado en muestras
    if at > f64::from_bits(g.next.swap((at + frames as f64).to_bits(), Relaxed)) + 1.0 {
        g.skips.fetch_add(1, Relaxed);
    }
    if !g.live {
        return 0;
    }
    // De un volumen a otro, poco a poco: de golpe se oiría un chasquido.
    let (from, to) = (f32::from_bits(g.now.load(Relaxed)), f32::from_bits(g.want.load(Relaxed)));
    let step = (to - from) / frames.max(1) as f32;
    g.now.store(to.to_bits(), Relaxed);
    let total: usize = outs.iter().map(|o| o.channels as usize).sum();
    let mut base = 0;
    for o in outs {
        let c = o.channels as usize;
        if !o.data.is_null() && c > 0 {
            let room = (o.bytes as usize / 4 / c).min(frames);
            let dst = std::slice::from_raw_parts_mut(o.data, room * c);
            for i in 0..room {
                let v = from + step * i as f32;
                let (l, r) = (src[i * n], src[i * n + n.min(2) - 1]);
                if total == 1 {
                    dst[i] = (l + r) * 0.5 * v;
                    continue;
                }
                if (base..base + c).contains(&g.left) {
                    dst[i * c + g.left - base] = l * v;
                }
                if (base..base + c).contains(&g.right) {
                    dst[i * c + g.right - base] = r * v;
                }
            }
        }
        base += c;
    }
    0
}

fn number(n: u32) -> Retained<AnyObject> {
    unsafe { msg_send![class!(NSNumber), numberWithUnsignedInt: n] }
}
fn array(items: &[&AnyObject]) -> Retained<AnyObject> {
    unsafe { msg_send![class!(NSArray), arrayWithObjects: items.as_ptr() as *const *const AnyObject, count: items.len()] }
}
fn dict(items: &[(&str, &AnyObject)]) -> Retained<AnyObject> {
    let d: Retained<AnyObject> = unsafe { msg_send![class!(NSMutableDictionary), dictionary] };
    for (k, v) in items {
        let _: () = unsafe { msg_send![&*d, setObject: *v, forKey: &*NSString::from_str(k)] };
    }
    d
}

/// De qué se compone una salida: qué aparatos, cuál manda y si suenan todos lo mismo. Lo normal es uno; una «salida múltiple»
/// (la que se hace para oírse y que OBS lo recoja) no puede ir dentro de otra, así que se usan los suyos.
unsafe fn parts(out: u32, uid: &str) -> (Retained<AnyObject>, Retained<AnyObject>, Retained<AnyObject>) {
    let own = get::<usize>(out, &sys(b"acom")).filter(|p| *p != 0).and_then(|p| Retained::from_raw(p as *mut AnyObject));
    let of = |k: &str| own.as_ref().and_then(|d| -> Option<Retained<AnyObject>> { msg_send![&**d, objectForKey: &*NSString::from_str(k)] });
    if let (Some(subs), Some(main)) = (of("subdevices"), of("master")) {
        let n: usize = msg_send![&*subs, count];
        if n > 0 {
            return (subs, main, of("stacked").unwrap_or_else(|| number(0)));
        }
    }
    let uid: Retained<AnyObject> = Retained::cast_unchecked(NSString::from_str(uid));
    (array(&[&dict(&[("uid", &uid)])]), uid, number(0))
}

/// Permiso comprobado de verdad: ya ha llegado sonido de un programa.
static HEARD: AtomicBool = AtomicBool::new(false);

impl<T> Line<T> {
    /// Se queda parada: falta [`Line::start`]. `mute`: el programa deja de oírse por su cuenta. `out`: por dónde lo va a sacar
    /// SDM; si solo se quiere oír, ninguna.
    fn new(s: &Sound, mute: bool, out: Option<u32>, f: IoProc, data: T) -> Result<Line<T>, String> {
        autoreleasepool(|_| unsafe {
            let api = api().ok_or(OLD)?;
            let fail = |what: &str, e: i32| fail(s, what, e);
            let ids: Vec<_> = s.procs.iter().map(|p| number(*p)).collect();
            let ids = array(&ids.iter().map(|n| &**n).collect::<Vec<_>>());
            let desc: objc2::rc::Allocated<AnyObject> = msg_send![api.class, alloc];
            let desc: Retained<AnyObject> = msg_send![desc, initStereoMixdownOfProcesses: &*ids];
            let _: () = msg_send![&*desc, setName: &*NSString::from_str("SDM")];
            let _: () = msg_send![&*desc, setPrivate: Bool::YES];
            // 1: callado. Es de SDM: si se cierra o se cae, macOS lo quita y el programa vuelve a oírse solo.
            let _: () = msg_send![&*desc, setMuteBehavior: if mute { 1isize } else { 0isize }];
            let uuid: Retained<AnyObject> = msg_send![&*desc, UUID];
            let uuid: Retained<NSString> = msg_send![&*uuid, UUIDString];

            let mut l = Line { tap: 0, device: 0, run: None, data: Arc::new(data) };
            let e = (api.create_tap)(&*desc, &mut l.tap);
            if e != 0 || l.tap == 0 {
                return Err(fail("recogerlo", e));
            }
            let yes = number(1);
            let tap = dict(&[("uid", &uuid), ("drift", &yes)]);
            static N: AtomicU32 = AtomicU32::new(0);
            let mine = NSString::from_str(&format!("org.sdm.escritorio.{}.{}", std::process::id(), N.fetch_add(1, Relaxed)));
            let (name, taps) = (NSString::from_str("SDM"), array(&[&tap]));
            let mut d: Vec<(&str, &AnyObject)> = vec![("uid", &mine), ("name", &name), ("private", &yes), ("tapautostart", &yes), ("taps", &taps)];
            let own = match out {
                Some(o) => Some(parts(o, &text(o, &sys(b"uid ")).ok_or("el Mac no tiene por dónde sonar")?)),
                None => None,
            };
            if let Some((subs, main, stacked)) = &own {
                d.extend([("subdevices", &**subs), ("master", &**main), ("stacked", &**stacked)]);
            }
            let e = AudioHardwareCreateAggregateDevice(&*dict(&d), &mut l.device);
            if e != 0 || l.device == 0 {
                return Err(fail("juntarlo con la salida", e));
            }
            let e = AudioDeviceCreateIOProcID(l.device, f, Arc::as_ptr(&l.data) as *mut c_void, &mut l.run);
            if e != 0 || l.run.is_none() {
                return Err(fail("prepararlo", e));
            }
            Ok(l)
        })
    }

    fn start(&self, s: &Sound) -> Result<(), String> {
        match unsafe { AudioDeviceStart(self.device, self.run) } {
            0 => Ok(()),
            e => Err(fail(s, "ponerlo en marcha", e)),
        }
    }

    fn set(&self, a: &Address, m: &[u32]) -> i32 {
        unsafe { AudioObjectSetPropertyData(self.device, a, 0, std::ptr::null(), m.len() as u32 * 4, m.as_ptr() as *const c_void) }
    }

    /// Unos cascos con micrófono son un solo aparato: que no se encienda, que aquí no hace falta.
    fn only_the_tap(&self) {
        let n = list(self.device, &Address { selector: code(b"stm#"), scope: INPUT, element: 0 }).len();
        if n < 2 {
            return;
        }
        // La función (8 bytes), cuántos son y, de cada uno, si se usa.
        let f = self.run.map_or(0usize, |f| f as usize) as u64;
        let mut m = vec![f as u32, (f >> 32) as u32, n as u32];
        m.extend((0..n).map(|i| (i == n - 1) as u32));
        let e = self.set(&Address { selector: code(b"suse"), scope: INPUT, element: 0 }, &m);
        if e != 0 {
            crate::log::line(&format!("volumen: no se ha podido dejar aparte el micrófono de la salida ({e})"));
        }
    }
}

impl<T> Drop for Line<T> {
    fn drop(&mut self) {
        unsafe {
            if self.run.is_some() {
                AudioDeviceStop(self.device, self.run);
                AudioDeviceDestroyIOProcID(self.device, self.run); // desde aquí ya no se usa «data»
            }
            if self.device != 0 {
                AudioHardwareDestroyAggregateDevice(self.device);
            }
            if let Some(api) = api().filter(|_| self.tap != 0) {
                (api.destroy_tap)(self.tap);
            }
        }
    }
}

fn fail(s: &Sound, what: &str, e: i32) -> String {
    format!("el Mac no deja recoger el sonido de «{}» ({what}: {e})", s.app.name)
}

impl Route {
    fn new(s: &Sound, out: u32, vol: f32) -> Result<Route, String> {
        let live = HEARD.load(Relaxed);
        let pair = list(out, &Address { selector: code(b"dch2"), scope: OUTPUT, element: 0 });
        let at = |i: usize| pair.get(i).copied().filter(|c| *c > 0).unwrap_or(i as u32 + 1) as usize - 1;
        let gain = Gain { want: AtomicU32::new(vol.to_bits()), now: AtomicU32::new(vol.to_bits()), heard: AtomicU32::new(0), silence: AtomicU32::new(0), solid: AtomicU32::new(0), next: AtomicU64::new(f64::MAX.to_bits()), skips: AtomicU32::new(0), peak: peak_of(&s.app.id), live, left: at(0), right: at(1) };
        let r = Route { line: Line::new(s, live, Some(out), play, gain)?, procs: s.procs.clone(), out, rate: rate(out), born: Instant::now(), quiet: None, resting: false, skips: 0, due: START, wait: SOON, doubt: false, spare: None, from: 0 };
        r.line.only_the_tap();
        r.line.start(s)?;
        Ok(r)
    }
}

/// Segundos de silencio con los que se duda: normalmente, con un programa que va a ratos y al empezar, que tarda algo en llegar.
const SOON: f64 = 0.12;
const LATE: f64 = 2.0;
const START: f64 = 0.4;

impl Route {
    /// Mira si sigue llegando sonido, solo con los contadores. Cierto si hay que hacer uno de repuesto.
    ///
    /// Si el Mac se atasca un instante, macOS deja a veces de dar bien el sonido de un programa a quien ya lo recogía, para siempre
    /// y sin avisar: llega silencio, igual que si el programa estuviera callado, o a trozos. A uno nuevo sí se lo da. Así que, si
    /// falta sonido, se hace otro que no suena, y se queda el que más oiga. Si es el de siempre, no se ha notado nada.
    fn listen(&mut self, id: &str, now: Instant) -> bool {
        if self.quiet.is_some() {
            return false;
        }
        let rate = self.rate.max(8000.0);
        let solid = self.line.data.solid.load(Relaxed) as f64 / rate;
        if let Some(new) = &self.spare {
            let (mine, its) = (self.line.data.heard.load(Relaxed), new.line.data.heard.load(Relaxed));
            if its == 0 {
                self.from = mine; // se compara desde que el nuevo empieza a oír
            }
            let least = (3 * get::<u32>(self.line.device, &sys(b"fsiz")).unwrap_or(512)).max((rate * 0.03) as u32);
            let better = its > mine.wrapping_sub(self.from).saturating_add(least);
            let old = now - new.born > Duration::from_secs(2);
            if better || old && its < 4 * least && solid < 0.1 {
                let Some(mut new) = self.spare.take() else { return false };
                if better {
                    crate::log::line(&format!("volumen: el Mac había dejado de dar bien el sonido de {id}; arreglado"));
                } else {
                    (new.due, new.wait) = (self.due, self.wait); // nadie oye nada: con uno basta, y el nuevo es más de fiar
                }
                new.line.data.want.store(self.line.data.want.load(Relaxed), Relaxed);
                *self = *new; // el de antes se suelta con el nuevo ya puesto: así no se oye ni un instante a su volumen de siempre
                return false;
            }
            if solid > 0.5 || old {
                // Era el programa, que estaba callado. Una llamada va a ratos: se espera más cada vez, o se haría uno en cada silencio.
                (self.spare, self.wait) = (None, (self.wait * 2.0).min(LATE));
            }
        }
        if solid > 0.3 {
            self.line.data.silence.store(0, Relaxed);
            if solid > 15.0 {
                self.wait = SOON;
            }
            self.due = self.wait;
        }
        let skips = self.line.data.skips.load(Relaxed);
        if skips != self.skips {
            (self.skips, self.wait, self.due) = (skips, SOON, SOON);
        }
        let silence = self.line.data.silence.load(Relaxed) as f64 / rate;
        if silence < self.due || self.spare.as_ref().is_some_and(|s| now - s.born < Duration::from_secs(1)) {
            return false;
        }
        // El nuevo también se puede quedar mudo: mientras no llegue nada se van haciendo más, cada vez más de tarde en tarde.
        self.line.data.silence.store(0, Relaxed);
        (self.due, self.doubt) = ((self.due * 2.0).clamp(0.5, 10.0), true);
        true
    }

    /// Con el programa en pausa no se tiene nada en marcha, o el Mac no se dormiría nunca. Al volver a sonar lo arranca macOS
    /// («tapautostart»), sin que se escape ni un instante a su volumen de antes. Falso si no se ha podido.
    fn rest(&mut self, on: bool, now: Instant) -> bool {
        if on {
            if self.quiet.take().is_some() {
                self.line.data.silence.store(0, Relaxed);
                (self.resting, self.due) = (false, START);
            }
            return true;
        }
        self.spare = None;
        if !self.resting && now - *self.quiet.get_or_insert(now) > Duration::from_secs(3) {
            self.resting = true;
            return unsafe { AudioDeviceStop(self.line.device, self.line.run) == 0 && AudioDeviceStart(self.line.device, self.line.run) == 0 };
        }
        true
    }
}

fn rate(dev: u32) -> f64 {
    get::<f64>(dev, &sys(b"nsrt")).unwrap_or(0.0)
}

// ---------------------------------------------------------------- Quien lleva los volúmenes

#[derive(Clone, Copy, PartialEq)]
struct Level {
    vol: f32,
    muted: bool,
}

impl Level {
    const FULL: Level = Level { vol: 1.0, muted: false };
    fn gain(self) -> f32 {
        // Como el oído: a la mitad del recorrido, se oye la mitad.
        if self.muted { 0.0 } else { self.vol * self.vol }
    }
}

struct State {
    /// Los que no están al máximo.
    levels: HashMap<String, Level>,
    /// Sube con cada cambio: de un volumen, o de lo que suena en el Mac.
    turn: u64,
    /// Hasta qué cambio se ha llegado, y a cuáles no se ha podido y por qué.
    done: u64,
    failed: HashMap<String, (Instant, String)>,
}
static STATE: Mutex<Option<State>> = Mutex::new(None);
static CHANGED: Condvar = Condvar::new();

fn level(id: &str) -> Level {
    STATE.lock().ok().and_then(|s| s.as_ref()?.levels.get(id).copied()).unwrap_or(Level::FULL)
}

/// macOS avisa: un programa empieza a sonar o se calla, se abre o se cierra otro, cambia la salida.
unsafe extern "C" fn moved(_: u32, _: u32, _: *const Address, _: *mut c_void) -> i32 {
    if let Some(s) = STATE.lock().ok().as_mut().and_then(|g| g.as_mut()) {
        s.turn += 1;
    }
    CHANGED.notify_all();
    0
}

/// macOS no recuerda estos volúmenes, así que se apuntan: al volver a abrir SDM, o al actualizarse, siguen como estaban.
fn file() -> std::path::PathBuf {
    crate::install::data_dir().join("volumenes.json")
}

fn saved() -> HashMap<String, Level> {
    let all: HashMap<String, (f32, bool)> = std::fs::read(file()).ok().and_then(|t| serde_json::from_slice(&t).ok()).unwrap_or_default();
    all.into_iter().map(|(id, (vol, muted))| (id, Level { vol: vol.clamp(0.0, 1.0), muted })).filter(|(_, l)| *l != Level::FULL).collect()
}

fn save(levels: &HashMap<String, Level>) {
    let all: HashMap<&String, (f32, bool)> = levels.iter().map(|(id, l)| (id, (l.vol, l.muted))).collect();
    if let Err(e) = serde_json::to_vec(&all).map_err(|e| e.to_string()).and_then(|t| std::fs::write(file(), t).map_err(|e| e.to_string())) {
        crate::log::line(&format!("volumen: no se ha podido apuntar ({e})"));
    }
}

/// Al abrir SDM: los programas que se dejaron bajados.
pub fn start() {
    if here() && permit() == Permit::Yes && !saved().is_empty() {
        ready();
    }
}

fn ready() {
    static START: Once = Once::new();
    START.call_once(|| {
        if let Ok(mut g) = STATE.lock() {
            *g = Some(State { levels: saved(), turn: 1, done: 0, failed: HashMap::new() });
        }
        let _ = std::thread::Builder::new().name("sdm-volumen".into()).spawn(keep);
    });
}

pub type Handle = String;

/// Cómo está el volumen de uno, suene o no.
pub fn now(id: &str) -> (f32, bool) {
    let l = level(id);
    (l.vol, l.muted)
}

pub fn streams() -> Result<Vec<Stream<Handle>>, String> {
    if !here() {
        return Err(OLD.into());
    }
    Ok(programs()
        .into_iter()
        .map(|s| {
            let l = level(&s.app.id);
            Stream { handle: s.app.id.clone(), app: App { vol: l.vol, muted: l.muted, quiet: s.procs.is_empty(), ..s.app } }
        })
        .collect())
}

pub fn set_volume(id: &String, v: f32) -> Result<(), String> {
    change(&[id], |l| l.entry(id.clone()).or_insert(Level::FULL).vol = v.min(1.0))
}

pub fn set_mute(id: &String, on: bool) -> Result<(), String> {
    change(&[id], |l| l.entry(id.clone()).or_insert(Level::FULL).muted = on)
}

/// Varios a la vez: su nombre, su volumen y si están silenciados.
pub fn put(all: &[(String, f32, bool)]) -> Result<(), String> {
    change(&all.iter().map(|a| &a.0).collect::<Vec<_>>(), |l| l.extend(all.iter().map(|(id, v, muted)| (id.clone(), Level { vol: v.min(1.0), muted: *muted }))))
}

fn change(ids: &[&String], f: impl FnOnce(&mut HashMap<String, Level>)) -> Result<(), String> {
    match permit() {
        Permit::Yes => {}
        _ if old_app() => return Err(OLD_APP.into()),
        Permit::No => return Err(DENIED.into()),
        Permit::Unasked => {
            static ASKED: Mutex<Option<Instant>> = Mutex::new(None);
            if let Ok(mut a) = ASKED.lock() {
                if a.is_none_or(|a| a.elapsed() > Duration::from_secs(30)) {
                    *a = Some(Instant::now());
                    request();
                }
            }
            return Err(ASK.into());
        }
    }
    ready();
    let mut g = STATE.lock().map_err(|_| "el volumen está ocupado")?;
    let s = g.as_mut().ok_or("el volumen no está en marcha")?;
    f(&mut s.levels);
    s.levels.retain(|_, l| *l != Level::FULL);
    s.turn += 1;
    let mine = s.turn;
    CHANGED.notify_all();
    // Se espera a que esté hecho: si no se puede, hay que decirlo.
    let (g, _) = CHANGED.wait_timeout_while(g, Duration::from_millis(500), |g| g.as_ref().is_some_and(|s| s.done < mine)).map_err(|_| "el volumen está ocupado")?;
    match g.as_ref().and_then(|s| ids.iter().find_map(|id| s.failed.get(*id))) {
        Some((_, e)) => Err(e.clone()),
        None => Ok(()),
    }
}

/// Tiene en marcha un camino para cada programa bajado, y lo rehace si cambia la salida o si empieza a sonar desde otro proceso.
fn keep() {
    let mut routes: HashMap<String, Route> = HashMap::new();
    let mut idle: HashMap<String, Instant> = HashMap::new();
    let mut watched: Vec<(u32, u32)> = Vec::new();
    let mut written = saved();
    let mut touched: Option<Instant> = None;
    let (mut allowed, mut asked) = (true, Instant::now());
    let (mut turn, mut last) = (0, Instant::now());
    // Que macOS avise de lo que cambia, en vez de estar mirando.
    let mut watch = |id: u32, what: Address| {
        if !watched.contains(&(id, what.selector)) && unsafe { AudioObjectAddPropertyListener(id, &what, moved, std::ptr::null_mut()) } == 0 {
            watched.push((id, what.selector));
        }
        if watched.len() > 2000 {
            watched.clear();
        }
    };
    watch(SYSTEM, sys(b"prs#"));
    watch(SYSTEM, sys(b"dOut"));
    loop {
        // Mientras suena alguno se mira a cada momento que siga llegando (Route::listen); todo lo demás, de vez en cuando.
        let proving = !HEARD.load(Relaxed) && routes.values().any(|r| r.born.elapsed() < Duration::from_secs(3));
        let every = Duration::from_millis(if proving { 50 } else if touched.is_some() || !idle.is_empty() { 500 } else { 2000 });
        let look = if routes.values().any(|r| r.quiet.is_none()) { Duration::from_millis(40) } else { every };
        let (levels, changed) = {
            let Ok(mut g) = STATE.lock() else { return };
            loop {
                let Some(s) = g.as_ref() else { return };
                // Nadie bajado y nada en marcha: a dormir hasta que haga falta.
                let busy = !s.levels.is_empty() || !routes.is_empty() || touched.is_some();
                if busy && s.turn != turn {
                    break;
                }
                if !busy {
                    let Ok(next) = CHANGED.wait(g) else { return };
                    g = next;
                    continue;
                }
                let Ok((next, late)) = CHANGED.wait_timeout(g, look.min(every.saturating_sub(last.elapsed()))) else { return };
                g = next;
                if late.timed_out() {
                    break;
                }
            }
            let Some(s) = g.as_ref() else { return };
            let changed = s.turn != turn;
            turn = s.turn;
            (s.levels.clone(), changed)
        };
        let now = Instant::now();
        let mut doubt = false;
        for (id, r) in &mut routes {
            r.line.data.want.store(levels.get(id).copied().unwrap_or(Level::FULL).gain().to_bits(), Relaxed);
            if r.line.data.heard.load(Relaxed) > 0 {
                HEARD.store(true, Relaxed);
            }
            doubt |= r.listen(id, now);
        }
        if !changed && !doubt && now - last < every {
            continue;
        }
        last = now;
        // Mientras se arrastra el dedo no se escribe nada: solo cuando lleva un momento quieto.
        if levels != written {
            touched.get_or_insert(now);
        } else {
            touched = None;
        }
        if touched.is_some_and(|t| now - t > Duration::from_secs(1)) {
            save(&levels);
            (written, touched) = (levels.clone(), None);
        }
        // Si se quita el permiso, macOS da silencio: hay que soltarlos todos, o se quedarían mudos.
        if now - asked > Duration::from_secs(5) {
            (allowed, asked) = (permit() == Permit::Yes, now);
        }
        let mut all = programs();
        for p in list(SYSTEM, &sys(b"prs#")) {
            watch(p, sys(b"piro"));
            watch(p, Address { selector: code(b"pdv#"), scope: OUTPUT, element: 0 }); // se pasa a otra salida
        }
        all.retain(|s| !s.procs.is_empty());
        let main = get::<u32>(SYSTEM, &sys(b"dOut")).filter(|d| *d != 0);
        // El que vuelve al máximo sigue un momento por aquí: al arrastrar el dedo se pasa por ahí.
        for id in routes.keys() {
            if levels.contains_key(id) {
                idle.remove(id);
            } else {
                idle.entry(id.clone()).or_insert(now);
            }
        }
        routes.retain(|id, r| {
            let done = idle.get(id).is_some_and(|t| now - *t > Duration::from_secs(2));
            let s = all.iter().find(|s| s.app.id == *id);
            // Con otra salida, otros procesos u otra velocidad, hay que hacerlo de nuevo. En pausa se deja como está.
            let same = s.is_none_or(|s| s.procs == r.procs && s.device.or(main) == Some(r.out)) && rate(r.out) == r.rate && get::<u32>(r.line.device, &sys(b"livn")).unwrap_or(0) != 0;
            let proven = r.line.data.live || !HEARD.load(Relaxed);
            let gone = s.is_none() && r.procs.iter().all(|p| get::<i32>(*p, &sys(b"ppid")).is_none());
            allowed && !done && same && proven && !gone && r.rest(s.is_some(), now)
        });
        idle.retain(|id, _| routes.contains_key(id));
        let mut wrong: HashMap<String, (Instant, String)> = HashMap::new();
        let old = STATE.lock().ok().and_then(|g| Some(g.as_ref()?.failed.clone())).unwrap_or_default();
        for s in all.iter().filter(|_| allowed) {
            let Some(l) = levels.get(&s.app.id) else { continue };
            // El que ya tiene el suyo solo necesita otro, de repuesto, si se duda de él.
            let doubt = routes.get_mut(&s.app.id).map(|r| std::mem::take(&mut r.doubt));
            if doubt == Some(false) {
                continue;
            }
            let spare = doubt.is_some();
            // Si no se ha podido, se vuelve a probar al rato, no sin parar.
            if let Some(o) = old.get(&s.app.id).filter(|o| now - o.0 < Duration::from_secs(5)) {
                wrong.insert(s.app.id.clone(), o.clone());
                continue;
            }
            match s.device.or(main).ok_or_else(|| "el Mac no tiene por dónde sonar".to_string()).and_then(|d| Route::new(s, d, if spare { 0.0 } else { l.gain() })) {
                Ok(new) => match routes.get_mut(&s.app.id) {
                    Some(r) => (r.from, r.spare) = (r.line.data.heard.load(Relaxed), Some(Box::new(new))),
                    None => drop(routes.insert(s.app.id.clone(), new)),
                },
                Err(e) => {
                    crate::log::line(&format!("volumen: {e}"));
                    if !spare {
                        wrong.insert(s.app.id.clone(), (now, e));
                    }
                }
            }
        }
        for r in routes.values() {
            watch(r.out, sys(b"nsrt"));
            watch(r.line.device, sys(b"livn"));
        }
        if let Some(s) = STATE.lock().ok().as_mut().and_then(|g| g.as_mut()) {
            (s.done, s.failed) = (turn, wrong);
        }
        CHANGED.notify_all();
    }
}

// ---------------------------------------------------------------- Cuánto suena cada uno (levels.rs)

/// Lo más fuerte que ha sonado cada programa desde la última vez que se miró. Lo apunta el hilo del sonido, lo recoja quien lo recoja.
static PEAKS: Mutex<BTreeMap<String, Arc<AtomicU32>>> = Mutex::new(BTreeMap::new());

fn peak_of(id: &str) -> Arc<AtomicU32> {
    PEAKS.lock().unwrap_or_else(|e| e.into_inner()).entry(id.into()).or_default().clone()
}

/// Un programa al que solo se le oye: su sonido sigue por su camino de siempre.
struct Ear {
    _line: Line<Arc<AtomicU32>>,
    procs: Vec<u32>,
    /// Desde cuándo no se le oye nada, y cuánto se espera antes de pensar que es macOS, que ha dejado de darlo (Route::listen).
    quiet: Instant,
    wait: Duration,
}

unsafe extern "C" fn hear(_: u32, _: *const c_void, input: *const Buffers, _: *const c_void, _: *mut Buffers, _: *const c_void, data: *mut c_void) -> i32 {
    if let Some(b) = Buffers::all(input).last().filter(|b| !b.data.is_null()) {
        let peak = std::slice::from_raw_parts(b.data, b.bytes as usize / 4).iter().fold(0.0f32, |m, s| m.max(s.abs()));
        (*(data as *const Arc<AtomicU32>)).fetch_max(peak.to_bits(), Relaxed);
    }
    0
}

impl Ear {
    const PATIENCE: Duration = Duration::from_secs(4);

    fn new(s: &Sound, wait: Duration) -> Result<Ear, String> {
        let line = Line::new(s, false, None, hear, peak_of(&s.app.id))?;
        line.set(&sys(b"fsiz"), &[2048]); // para mirarlo unas veces por segundo no hacen falta trozos tan pequeños
        line.start(s)?;
        Ok(Ear { _line: line, procs: s.procs.clone(), quiet: Instant::now(), wait })
    }
}

pub struct Meter {
    ears: HashMap<String, Ear>,
    failed: HashMap<String, Instant>,
    looked: Option<Instant>,
    allowed: bool,
}

impl Meter {
    pub fn new() -> Self {
        if let Ok(p) = PEAKS.lock() {
            p.values().for_each(|p| p.store(0, Relaxed)); // lo que sonó cuando nadie miraba
        }
        Meter { ears: HashMap::new(), failed: HashMap::new(), looked: None, allowed: false }
    }

    /// Lo más fuerte que ha sonado cada uno desde la última vez, antes de aplicarle su volumen. Nada si no hay permiso.
    pub fn read(&mut self) -> Option<Vec<(String, f32)>> {
        let now = Instant::now();
        if self.looked.is_none_or(|t| now - t >= Duration::from_secs(1)) {
            self.looked = Some(now);
            self.look(now);
        }
        if !self.allowed {
            return None;
        }
        let all: Vec<(String, f32)> = PEAKS.lock().ok()?.iter().map(|(id, p)| (id.clone(), f32::from_bits(p.swap(0, Relaxed)))).collect();
        for (id, e) in &mut self.ears {
            if all.iter().any(|(i, p)| i == id && *p > 0.0) {
                (e.quiet, e.wait) = (now, Ear::PATIENCE);
                HEARD.store(true, Relaxed);
            }
        }
        Some(all)
    }

    /// Oye a los que suenan y no pasan ya por SDM: a esos se les mide de camino (`play`).
    fn look(&mut self, now: Instant) {
        self.allowed = permit() == Permit::Yes;
        if !self.allowed {
            return self.ears.clear();
        }
        let mine: Vec<String> = STATE.lock().ok().and_then(|g| Some(g.as_ref()?.levels.keys().cloned().collect())).unwrap_or_default();
        let all: Vec<Sound> = programs().into_iter().filter(|s| !s.procs.is_empty() && !mine.contains(&s.app.id)).collect();
        self.ears.retain(|id, e| all.iter().any(|s| s.app.id == *id && s.procs == e.procs));
        self.failed.retain(|_, t| now - *t < Duration::from_secs(30));
        for s in &all {
            let deaf = self.ears.get(&s.app.id).filter(|e| now - e.quiet > e.wait).map(|e| (e.wait * 2).min(Duration::from_secs(60)));
            if self.failed.contains_key(&s.app.id) || self.ears.contains_key(&s.app.id) && deaf.is_none() {
                continue;
            }
            match Ear::new(s, deaf.unwrap_or(Ear::PATIENCE)) {
                Ok(e) => drop(self.ears.insert(s.app.id.clone(), e)),
                Err(e) => {
                    crate::log::line(&format!("niveles: {e}"));
                    self.failed.insert(s.app.id.clone(), now);
                }
            }
        }
    }
}
