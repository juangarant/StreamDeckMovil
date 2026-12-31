//! El sonido de Linux, hablando directamente con PipeWire o PulseAudio (los dos entienden lo mismo) por su conexión de siempre.
//! Sin «pactl»: Ubuntu no lo trae, y SDM no tiene que pedir que se instale nada.

use std::collections::HashMap;
use std::io::{Read, Write};
use std::os::fd::AsRawFd;
use std::os::unix::net::UnixStream;
use std::path::PathBuf;
use std::time::Duration;

/// Las órdenes que se usan, con su número.
pub const SERVER: u32 = 20;
pub const SINKS: u32 = 22;
pub const SOURCE: u32 = 23;
const STREAMS: u32 = 30;
pub const STREAM_VOLUME: u32 = 37;
pub const SOURCE_MUTE: u32 = 40;
pub const DEFAULT_SINK: u32 = 44;
pub const STREAM_MUTE: u32 = 69;
const ERROR: u32 = 0;
const REPLY: u32 = 2;
const AUTH: u32 = 8;
const NAME: u32 = 9;
/// Con esta versión, lo que contesta de los aparatos lleva justo lo que hace falta y siempre lo mismo.
const VERSION: u32 = 13;
/// Desde esta, de cada programa dice también si está en pausa.
const PAUSES: u32 = 19;
/// Cuántos datos trae cada salida o micrófono, y cada programa que suena (con [`Pulse::streams`]).
pub const DEVICE: usize = 15;
pub const STREAM: usize = 15;
/// «El que tenga este nombre», en vez de un número.
pub const BY_NAME: u32 = u32::MAX;
/// El 100 %.
pub const FULL: f32 = 65536.0;

/// Un dato de los que se mandan o llegan.
#[derive(Clone, Debug, PartialEq)]
pub enum Val {
    Text(Option<String>),
    Num(u64),
    Flag(bool),
    /// El volumen de cada canal.
    Vol(Vec<u32>),
    Props(HashMap<String, String>),
    Blob(Vec<u8>),
    /// Algo que no se usa.
    Other,
}

impl Val {
    pub fn text(&self) -> &str {
        if let Val::Text(Some(t)) = self { t } else { "" }
    }
    pub fn num(&self) -> u32 {
        if let Val::Num(n) = self { *n as u32 } else { 0 }
    }
    pub fn flag(&self) -> bool {
        *self == Val::Flag(true)
    }
}

pub fn name(t: &str) -> Val {
    Val::Text(Some(t.into()))
}

fn write(out: &mut Vec<u8>, v: &Val) {
    let tag = |out: &mut Vec<u8>, t: u8, n: u32| {
        out.push(t);
        out.extend(n.to_be_bytes());
    };
    let text = |out: &mut Vec<u8>, t: &str| {
        out.push(b't');
        out.extend(t.bytes().filter(|b| *b != 0));
        out.push(0);
    };
    match v {
        Val::Text(Some(t)) => text(out, t),
        Val::Num(n) => tag(out, b'L', *n as u32),
        Val::Flag(b) => out.push(if *b { b'1' } else { b'0' }),
        Val::Vol(l) => {
            out.extend([b'v', l.len() as u8]);
            l.iter().for_each(|c| out.extend(c.to_be_bytes()));
        }
        Val::Blob(b) => {
            tag(out, b'x', b.len() as u32);
            out.extend(b);
        }
        Val::Props(l) => {
            out.push(b'P');
            for (k, t) in l {
                text(out, k);
                tag(out, b'L', t.len() as u32 + 1);
                tag(out, b'x', t.len() as u32 + 1);
                out.extend(t.bytes());
                out.push(0);
            }
            out.push(b'N');
        }
        Val::Text(None) | Val::Other => out.push(b'N'),
    }
}

fn take<'a>(d: &mut &'a [u8], n: usize) -> Option<&'a [u8]> {
    let (a, b) = d.split_at_checked(n)?;
    *d = b;
    Some(a)
}

fn long(d: &mut &[u8]) -> Option<u32> {
    take(d, 4).map(|b| u32::from_be_bytes([b[0], b[1], b[2], b[3]]))
}

/// El siguiente dato, o nada si está a medias o no se entiende.
fn read(d: &mut &[u8]) -> Option<Val> {
    let kind = take(d, 1)?[0];
    Some(match kind {
        b't' => {
            let n = d.iter().position(|b| *b == 0)?;
            let t = String::from_utf8_lossy(take(d, n)?).into_owned();
            take(d, 1)?;
            Val::Text(Some(t))
        }
        b'N' => Val::Text(None),
        b'L' | b'V' => Val::Num(long(d)? as u64),
        b'B' => Val::Num(take(d, 1)?[0] as u64),
        b'1' => Val::Flag(true),
        b'0' => Val::Flag(false),
        b'R' | b'r' | b'U' | b'T' => take(d, 8).map(|_| Val::Other)?,
        b'a' => take(d, 6).map(|_| Val::Other)?,
        b'm' => {
            let n = take(d, 1)?[0] as usize;
            take(d, n).map(|_| Val::Other)?
        }
        b'v' => {
            let n = take(d, 1)?[0];
            Val::Vol((0..n).map(|_| long(d)).collect::<Option<_>>()?)
        }
        b'x' => {
            let n = long(d)? as usize;
            Val::Blob(take(d, n)?.to_vec())
        }
        b'P' => {
            let mut l = HashMap::new();
            while let Val::Text(Some(k)) = read(d)? {
                read(d)?; // cuánto ocupa, que ya lo dice lo siguiente
                let Val::Blob(b) = read(d)? else { return None };
                l.insert(k, String::from_utf8_lossy(&b).trim_end_matches('\0').to_string());
            }
            Val::Props(l)
        }
        _ => return None,
    })
}

fn read_all(mut d: &[u8]) -> Option<Vec<Val>> {
    let mut out = Vec::new();
    while !d.is_empty() {
        out.push(read(&mut d)?);
    }
    Some(out)
}

fn socket() -> Vec<PathBuf> {
    let var = |k: &str| std::env::var(k).ok().filter(|v| !v.is_empty());
    let own = unsafe { libc::getuid() };
    let mut l: Vec<PathBuf> = var("PULSE_SERVER").iter().flat_map(|s| s.split_whitespace()).filter_map(|s| s[s.find("unix:")? + 5..].to_string().into()).map(PathBuf::from).collect();
    l.extend(var("PULSE_RUNTIME_PATH").map(|d| PathBuf::from(d).join("native")));
    l.push(PathBuf::from(var("XDG_RUNTIME_DIR").unwrap_or_else(|| format!("/run/user/{own}"))).join("pulse/native"));
    l
}

/// Una conversación con el sonido del ordenador. Abrirla cuesta menos de una milésima: se hace una cada vez.
pub struct Pulse {
    s: UnixStream,
    tag: u32,
}

impl Pulse {
    pub fn open() -> Result<Self, String> {
        Self::speak(VERSION)
    }

    /// Los programas que suenan.
    pub fn streams() -> Result<Vec<Val>, String> {
        Self::speak(PAUSES)?.ask(STREAMS, &[])
    }

    fn speak(version: u32) -> Result<Self, String> {
        let s = socket().iter().find_map(|p| UnixStream::connect(p).ok()).ok_or("el sonido del ordenador no está en marcha")?;
        let limit = Some(Duration::from_secs(2));
        s.set_read_timeout(limit).and_then(|_| s.set_write_timeout(limit)).map_err(|e| e.to_string())?;
        // PulseAudio mira de quién es la conexión. Pidiéndolo también aquí, Linux lo dice siempre; si no, a veces no llega a tiempo.
        let on: libc::c_int = 1;
        unsafe { libc::setsockopt(s.as_raw_fd(), libc::SOL_SOCKET, libc::SO_PASSCRED, (&on as *const libc::c_int).cast(), size_of_val(&on) as libc::socklen_t) };
        let mut p = Pulse { s, tag: 0 };
        let var = |k: &str| std::env::var_os(k).map(PathBuf::from);
        let home = var("HOME").unwrap_or_default();
        let config = var("XDG_CONFIG_HOME").unwrap_or_else(|| home.join(".config"));
        let mut key = [config.join("pulse/cookie"), home.join(".pulse-cookie")].iter().find_map(|f| std::fs::read(f).ok()).unwrap_or_default();
        key.resize(256, 0);
        p.ask(AUTH, &[Val::Num(version as u64), Val::Blob(key)])?;
        p.ask(NAME, &[Val::Props(HashMap::from([("application.name".into(), "SDM".into()), ("application.process.id".into(), std::process::id().to_string())]))])?;
        Ok(p)
    }

    pub fn ask(&mut self, what: u32, args: &[Val]) -> Result<Vec<Val>, String> {
        self.talk(what, args).ok_or_else(|| "el sonido del ordenador no contesta".to_string())?
    }

    fn talk(&mut self, what: u32, args: &[Val]) -> Option<Result<Vec<Val>, String>> {
        self.tag += 1;
        let mut body = Vec::new();
        [Val::Num(what as u64), Val::Num(self.tag as u64)].iter().chain(args).for_each(|v| write(&mut body, v));
        let mut out = Vec::with_capacity(20 + body.len());
        for n in [body.len() as u32, u32::MAX, 0, 0, 0] {
            out.extend(n.to_be_bytes());
        }
        out.extend(body);
        self.s.write_all(&out).ok()?;
        loop {
            let mut head = [0; 20];
            self.s.read_exact(&mut head).ok()?;
            let size = u32::from_be_bytes([head[0], head[1], head[2], head[3]]) as usize;
            if size > 16 << 20 {
                return None;
            }
            let mut body = vec![0; size];
            self.s.read_exact(&mut body).ok()?;
            let mut l = read_all(&body)?;
            if l.len() < 2 || l[1].num() != self.tag {
                continue; // un aviso suyo, que no es la respuesta
            }
            let kind = l[0].num();
            l.drain(..2);
            return match kind {
                REPLY => Some(Ok(l)),
                ERROR => Some(Err(format!("el sonido del ordenador dice que no (error {})", l.first().map_or(0, Val::num)))),
                _ => None,
            };
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ida_y_vuelta() {
        let l = vec![Val::Num(7), name("Canción ñ"), Val::Text(None), Val::Flag(true), Val::Vol(vec![65536, 0]), Val::Blob(vec![1, 2]), Val::Props(HashMap::from([("application.name".into(), "Firefox".into())]))];
        let mut b = Vec::new();
        l.iter().for_each(|v| write(&mut b, v));
        assert_eq!(read_all(&b).unwrap(), l);
        // A medias o con basura, no se cae.
        for n in 1..b.len() {
            let _ = read_all(&b[..n]);
        }
        assert_eq!(read_all(b"?"), None);
        assert_eq!(read_all(&[b'x', 255, 255, 255, 255]), None);
    }
}
