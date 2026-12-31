//! Conexión con el móvil por la red del cable. Es la app la que llama al móvil (192.168.77.1:7881):
//! así no abre ningún puerto hacia fuera y el firewall no pregunta. Si el móvil no está enchufado, mira
//! cada segundo si ya lo está (sin tráfico: no gasta nada).
//!
//! Mensajes: una línea JSON por mensaje. El móvil pide («t» + «id») y la app responde con «reply».

use crate::net::cut;
use serde_json::{json, Value};
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{Shutdown, TcpStream};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::mpsc::{channel, RecvTimeoutError, Sender};
use std::sync::Mutex;
use std::time::Duration;

/// Mensaje más largo que se acepta del móvil (los suyos son de unos cientos de bytes).
const MAX_LINE: u64 = 256 * 1024;

static CONNECTED: AtomicBool = AtomicBool::new(false);

/// ¿Está el móvil conectado? (para el icono)
pub fn is_connected() -> bool {
    CONNECTED.load(Ordering::Relaxed)
}

/// Mac: el móvil está enchufado, pero macOS no deja hablar con él (falta el permiso de «red local»).
#[cfg(target_os = "macos")]
pub mod permission {
    use std::sync::atomic::{AtomicBool, Ordering};

    static MISSING: AtomicBool = AtomicBool::new(false);

    pub fn missing() -> bool {
        MISSING.load(Ordering::Relaxed)
    }

    pub(super) fn set_missing(on: bool) {
        if MISSING.swap(on, Ordering::Relaxed) != on {
            if on {
                crate::log::line("macOS no deja hablar con el móvil: falta el permiso de «red local»");
            }
            crate::tray::changed();
        }
    }

    /// Ajustes del Sistema → Privacidad y seguridad. (macOS 26 no tiene manera de ir directo a «Red local».)
    pub fn open_settings() {
        let mut c = crate::system::tool("open");
        c.arg("x-apple.systempreferences:com.apple.settings.PrivacySecurity.extension?Privacy_LocalNetwork");
        std::thread::spawn(move || crate::system::spawn_detached(c));
    }
}

fn set_connected(on: bool) {
    CONNECTED.store(on, Ordering::Relaxed);
    crate::log::line(if on { "Conectado con el móvil" } else { "Desconectado del móvil" });
    crate::tray::changed();
}

/// Conexión actual para enviar (la usan también otros hilos: app activa, respuestas).
static OUT: Mutex<Option<TcpStream>> = Mutex::new(None);

pub fn send(v: &Value) {
    if let Ok(mut g) = OUT.lock() {
        if let Some(s) = g.as_mut() {
            let mut line = v.to_string();
            line.push('\n');
            if s.write_all(line.as_bytes()).is_err() {
                // Ha podido llegar a medias, y lo siguiente no se entendería: se cierra y se vuelve a conectar.
                cut(s);
                *g = None;
            }
        }
    }
}

/// El ordenador acaba de despertar: la conexión de antes de dormirse seguramente ya no vale, y darse cuenta
/// sola le llevaría hasta 25 s. Se cierra y se vuelve a conectar enseguida.
#[cfg_attr(all(unix, not(target_os = "macos")), allow(dead_code))]
pub fn woke_up() {
    crate::log::line("El ordenador ha despertado");
    if let Ok(g) = OUT.lock() {
        if let Some(s) = g.as_ref() {
            cut(s);
        }
    }
}

pub fn run_forever() {
    let mut fails = 0u32;
    loop {
        if crate::net::on_cable() {
            match crate::net::dial(7881, Duration::from_millis(1500)) {
                Ok(s) => {
                    fails = 0;
                    #[cfg(target_os = "macos")]
                    permission::set_missing(false);
                    session(s);
                }
                Err(e) => {
                    fails = fails.saturating_add(1);
                    if fails == 5 {
                        crate::log::line(&format!("El móvil está enchufado pero no contesta: {e}"));
                    }
                    // Sin el permiso, macOS responde siempre que no hay manera de llegar.
                    #[cfg(target_os = "macos")]
                    permission::set_missing(fails >= 5 && e.raw_os_error() == Some(libc::EHOSTUNREACH));
                }
            }
        } else {
            fails = 0;
            #[cfg(target_os = "macos")]
            permission::set_missing(false);
        }
        // Cada segundo; solo si hay cable pero el móvil no contesta muchas veces, cada 5 s.
        std::thread::sleep(Duration::from_millis(if fails < 10 { 1000 } else { 5000 }));
    }
}

/// Al acabar la conexión (también si algo falla por dentro), todo queda como desconectado.
struct Session {
    connected: bool,
}

impl Drop for Session {
    fn drop(&mut self) {
        if let Ok(mut g) = OUT.lock() {
            *g = None;
        }
        if self.connected {
            crate::active::set_watch(false, std::iter::empty());
            crate::live::follow(Default::default());
            #[cfg(not(target_os = "linux"))]
            crate::levels::follow(false);
            set_connected(false);
            if let Ok(mut b) = BRIDGES.lock() {
                for (_, s) in b.drain(..) {
                    cut(&s);
                }
            }
        }
    }
}

/// Mientras dura la conexión, mira cada segundo si el móvil sigue enchufado (sin tráfico: no gasta nada). Al quitar el cable,
/// a la conexión no se lo dice nadie: el icono seguía en color hasta 25 s. Acaba al soltar lo que devuelve.
fn watch_cable(s: &TcpStream) -> Option<Sender<()>> {
    let ip = s.local_addr().ok()?.ip();
    let s = s.try_clone().ok()?;
    let (alive, ended) = channel::<()>();
    let watch = move || {
        while ended.recv_timeout(Duration::from_secs(1)) == Err(RecvTimeoutError::Timeout) {
            if crate::net::unplugged(ip) {
                crate::log::line("Se ha desenchufado el móvil");
                return cut(&s);
            }
        }
    };
    std::thread::Builder::new().stack_size(128 * 1024).spawn(watch).ok()?;
    Some(alive)
}

fn session(s: TcpStream) {
    let _ = s.set_nodelay(true);
    // Un móvil recién desenchufado no puede dejar colgado a quien escribe.
    let _ = s.set_write_timeout(Some(Duration::from_secs(5)));
    // El móvil contesta al saludo al momento: si en 5 s no dice nada, no es el móvil.
    let _ = s.set_read_timeout(Some(Duration::from_secs(5)));
    let reader = match s.try_clone() {
        Ok(r) => r,
        Err(_) => return,
    };
    let mut state = Session { connected: false };
    let _watch = watch_cable(&s);
    if let Ok(mut g) = OUT.lock() {
        *g = Some(s);
    }
    let can = [&["copias", "iconos"], crate::mixer::can()].concat();
    send(&json!({ "t": "hello", "app": "sdm-escritorio", "version": crate::VERSION, "build": crate::update::build(), "os": crate::system::OS, "can": can }));
    let mut r = BufReader::new(reader);
    let mut line = Vec::new();
    loop {
        line.clear();
        match r.by_ref().take(MAX_LINE).read_until(b'\n', &mut line) {
            Ok(n) if n > 0 && line.ends_with(b"\n") => {}
            _ => break, // cerrada, sin noticias o una línea desmesurada
        }
        let Ok(v) = serde_json::from_slice::<Value>(&line) else { continue };
        if !state.connected {
            // Solo cuenta como conectado cuando el móvil ha respondido de verdad.
            if v["t"].as_str().is_none() {
                break;
            }
            state.connected = true;
            set_connected(true);
            std::thread::spawn(crate::apps::refresh); // para que la primera tecla que abra algo no espere
            // Desde aquí, el móvil manda «ping» cada 10 s: si en 25 s no llega nada, la conexión está muerta.
            let _ = r.get_ref().set_read_timeout(Some(Duration::from_secs(25)));
        }
        handle(v);
    }
}

fn reply(id: &Value, mut body: Value) {
    body["t"] = json!("reply");
    body["id"] = id.clone();
    send(&body);
}

fn result(r: Result<(), String>) -> Value {
    match r {
        Ok(()) => json!({ "ok": true }),
        Err(e) => json!({ "error": e }),
    }
}

/// Puentes abiertos con OBS: se cierran todos al desenchufar el móvil.
static BRIDGES: Mutex<Vec<(u64, TcpStream)>> = Mutex::new(Vec::new());

/// Un puente apuntado en [`BRIDGES`]. Se borra de ahí en cuanto termina, sea como sea: mientras quede una copia suya,
/// el sistema no libera la conexión.
struct Listed(u64);

impl Listed {
    fn new(s: &TcpStream) -> Option<Self> {
        static NEXT: AtomicU64 = AtomicU64::new(0);
        let copy = s.try_clone().ok()?;
        let id = NEXT.fetch_add(1, Ordering::Relaxed);
        BRIDGES.lock().ok()?.push((id, copy));
        Some(Self(id))
    }
}

impl Drop for Listed {
    fn drop(&mut self) {
        if let Ok(mut b) = BRIDGES.lock() {
            b.retain(|(id, _)| *id != self.0);
        }
    }
}

/// Une al móvil con el OBS de este ordenador. Solo a programas de este mismo ordenador (127.0.0.1).
fn bridge(port: u64, key: &str) -> Result<(), String> {
    let port = u16::try_from(port).ok().filter(|p| *p >= 1024).ok_or("puerto no válido")?;
    let obs = TcpStream::connect_timeout(&([127, 0, 0, 1], port).into(), Duration::from_secs(1)).map_err(|_| "OBS no está abierto o no tiene activado el servidor WebSocket")?;
    let mut phone = crate::net::dial(7881, Duration::from_secs(2)).map_err(|e| e.to_string())?;
    let hello = format!("{}\n", json!({ "t": "tunnel", "key": key }));
    phone.write_all(hello.as_bytes()).map_err(|e| e.to_string())?;
    let _listed = Listed::new(&phone);
    if !is_connected() {
        cut(&phone); // justo ahora: los puentes ya se han cerrado sin contar con este
        return Err("el móvil se ha desconectado".into());
    }
    join(obs, phone);
    Ok(())
}

/// Pasa los datos entre dos conexiones, en los dos sentidos, hasta que una se cierra.
pub fn join(mut a: TcpStream, mut b: TcpStream) {
    let _ = a.set_nodelay(true);
    let _ = b.set_nodelay(true);
    let (Ok(mut a2), Ok(mut b2)) = (a.try_clone(), b.try_clone()) else { return };
    let up = std::thread::Builder::new().stack_size(128 * 1024).spawn(move || {
        let _ = std::io::copy(&mut a2, &mut b2);
        let _ = b2.shutdown(Shutdown::Write);
    });
    let _ = std::io::copy(&mut b, &mut a);
    cut(&a);
    cut(&b);
    if let Ok(t) = up {
        let _ = t.join();
    }
}

/// Los programas que tienen una tecla de volumen en el móvil.
fn programs(v: &Value) -> Vec<(String, String)> {
    let text = |a: &Value, k: &str| a[k].as_str().unwrap_or("").to_string();
    v.as_array().map(|l| l.iter().take(200).map(|a| (text(a, "app"), text(a, "name"))).collect()).unwrap_or_default()
}

/// Cada petición en su propio hilo: leer la conexión nunca espera a abrir una app o bajar un sonido.
fn handle(v: Value) {
    let t = v["t"].as_str().unwrap_or("").to_string();
    let id = v.get("id").cloned().unwrap_or(Value::Null);
    match t.as_str() {
        "ping" => send(&json!({ "t": "pong" })),
        "watch" => {
            let apps = v["apps"].as_array().map(Vec::as_slice).unwrap_or(&[]);
            crate::active::set_watch(v["on"].as_bool().unwrap_or(false), apps.iter().filter_map(|a| a.as_str()));
        }
        // Teclas con datos del ordenador: se mandan mientras haya alguna.
        "follow" => {
            let on = |k: &str| v[k].as_bool().unwrap_or(false);
            crate::live::follow(crate::live::Want { stats: on("stats"), media: on("media"), output: on("output"), volumes: programs(&v["volumes"]), all: on("all_volumes") });
        }
        // Hay barras de volumen en pantalla: se mueven con lo que suena.
        #[cfg(not(target_os = "linux"))]
        "levels" => crate::levels::follow(v["on"].as_bool().unwrap_or(false)),
        // La configuración del móvil ha cambiado (o acaba de conectarse): se guarda una copia.
        "backup" => {
            std::thread::spawn(move || crate::copias::make(v["name"].as_str().unwrap_or("")));
        }
        "stop_sounds" => {
            #[cfg(feature = "audio")]
            crate::audio::stop();
        }
        // Sonidos que hay en las teclas: se bajan ya, para que la primera pulsación suene al instante.
        "sounds" => {
            #[cfg(feature = "audio")]
            std::thread::spawn(move || crate::audio::prepare(v["files"].as_array().map(Vec::as_slice).unwrap_or(&[])));
        }
        // El móvil no llega a OBS (p. ej. lo corta el firewall): la app le lleva la conexión por dentro del ordenador.
        "obs" => {
            std::thread::spawn(move || {
                if let Err(e) = bridge(v["port"].as_u64().unwrap_or(0), id.as_str().unwrap_or("")) {
                    reply(&id, json!({ "error": e }));
                }
            });
        }
        "apps" | "open" | "url" | "folder" | "sound" | "mic" | "recent" | "outputs" | "output" | "volumes" | "volume" | "mood" | "icon" | "backups" | "backup_read" => {
            std::thread::spawn(move || {
                let body = match t.as_str() {
                    "apps" => crate::apps::list(v["keys"].as_array().map(Vec::as_slice).unwrap_or(&[])),
                    "recent" => json!({ "apps": crate::active::recent() }),
                    "open" => result(crate::apps::launch(v["app"].as_str().unwrap_or(""), v["name"].as_str().unwrap_or(""))),
                    "url" => result(crate::system::open_url(v["url"].as_str().map_or("", |u| if u == crate::editor::HERE { crate::editor::url() } else { u }))),
                    "folder" => result(crate::system::open_folder(v["path"].as_str().unwrap_or(""))),
                    "mic" => match crate::system::mic_toggle() {
                        Ok(m) => json!({ "ok": true, "muted": m }),
                        Err(e) => json!({ "error": e }),
                    },
                    "backups" => crate::copias::list(),
                    "backup_read" => crate::copias::read(v["name"].as_str().unwrap_or(""), v["at"].as_u64().unwrap_or(0)),
                    "outputs" => crate::output::list(),
                    "output" => match crate::output::switch(v["outs"].as_array().map(Vec::as_slice).unwrap_or(&[])) {
                        Ok(name) => json!({ "ok": true, "name": name }),
                        Err(e) => json!({ "error": e }),
                    },
                    "volumes" => crate::mixer::list(),
                    "icon" => crate::icon::find(v["app"].as_str().unwrap_or(""), v["name"].as_str().unwrap_or(""), v["sound"].as_bool().unwrap_or(false)),
                    // Con «vol», lo pone ahí; sin él, silencia o vuelve a oírse.
                    "volume" => {
                        let to = v["vol"].as_f64().map_or(crate::mixer::Change::Toggle, |x| crate::mixer::Change::Volume(x as f32));
                        crate::mixer::change(v["app"].as_str().unwrap_or(""), v["name"].as_str().unwrap_or(""), to).unwrap_or_else(|e| json!({ "error": e }))
                    }
                    // Varios a la vez, cada uno con su volumen y su silencio.
                    "mood" => {
                        let text = |a: &Value, k: &str| a[k].as_str().unwrap_or("").to_string();
                        let one = |a: &Value| crate::mixer::Wish { id: text(a, "app"), name: text(a, "name"), vol: a["vol"].as_f64().unwrap_or(1.0) as f32, muted: a["muted"].as_bool().unwrap_or(false) };
                        let all: Vec<_> = v["apps"].as_array().map(|l| l.iter().take(200).map(one).collect()).unwrap_or_default();
                        crate::mixer::apply(&all).unwrap_or_else(|e| json!({ "error": e }))
                    }
                    "sound" => {
                        #[cfg(feature = "audio")]
                        {
                            result(crate::audio::play(
                                v["file"].as_str().unwrap_or(""),
                                v["size"].as_u64().unwrap_or(0),
                                v["mod"].as_u64().unwrap_or(0),
                                v["volume"].as_f64().unwrap_or(1.0) as f32,
                            ))
                        }
                        #[cfg(not(feature = "audio"))]
                        {
                            json!({ "error": "esta versión no tiene sonido" })
                        }
                    }
                    _ => json!({ "error": "desconocido" }),
                };
                if !id.is_null() {
                    reply(&id, body);
                }
            });
        }
        _ => {}
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::net::TcpListener;

    /// Un puente terminado no deja nada abierto, y al desenchufar el móvil se cierran los que siguen en marcha.
    #[test]
    fn puentes() {
        let l = TcpListener::bind("127.0.0.1:0").unwrap();
        let open = || {
            let c = TcpStream::connect(l.local_addr().unwrap()).unwrap();
            let other = l.accept().unwrap().0;
            other.set_read_timeout(Some(Duration::from_secs(5))).unwrap();
            (Listed::new(&c).unwrap(), c, other)
        };
        let count = || BRIDGES.lock().unwrap().len();
        let (a, _c1, _o1) = open();
        let (b, _c2, mut o2) = open();
        assert_eq!(count(), 2);
        drop(a);
        assert_eq!(count(), 1);
        drop(Session { connected: true });
        assert_eq!((count(), o2.read(&mut [0; 1]).unwrap()), (0, 0)); // el otro lado ve que se ha cerrado
        drop(b);
        assert_eq!(count(), 0);
    }

    /// Cortar una conexión despierta al hilo que la está leyendo, aunque el otro lado siga ahí sin decir nada.
    #[test]
    fn cortar() {
        let l = TcpListener::bind("127.0.0.1:0").unwrap();
        let c = TcpStream::connect(l.local_addr().unwrap()).unwrap();
        let _quiet = l.accept().unwrap().0;
        let mut r = c.try_clone().unwrap();
        r.set_read_timeout(Some(Duration::from_secs(6))).unwrap();
        let reading = std::thread::spawn(move || r.read_to_end(&mut Vec::new()).map_err(|e| e.kind()));
        std::thread::sleep(Duration::from_millis(300));
        let t = std::time::Instant::now();
        cut(&c);
        let end = reading.join().unwrap();
        assert!(t.elapsed() < Duration::from_secs(1), "{end:?} a los {:?}", t.elapsed());
    }
}
