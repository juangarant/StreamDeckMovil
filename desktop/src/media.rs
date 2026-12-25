//! Qué está sonando en el ordenador: canción, autor, si está en marcha y la carátula.
//!
//! - Windows lo sabe de cualquier programa (Spotify, el navegador…): es lo mismo que enseña junto al volumen.
//! - Linux, igual (MPRIS).
//! - Mac ya no se lo dice a nadie (desde macOS 15.4). Spotify y Música sí avisan ellos mismos de cada cambio, sin pedir
//!   permisos. Lo que suene en el navegador no se puede saber, y hasta el primer cambio no se sabe qué sonaba.

/// Más grande no cabe en un mensaje al móvil.
pub const MAX_COVER: usize = 1_400_000;

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Track {
    pub title: String,
    pub artist: String,
    pub playing: bool,
    /// De dónde sale la carátula (en Windows se pide al sistema).
    pub cover: String,
}

impl Track {
    pub fn same_song(&self, o: &Track) -> bool {
        self.title == o.title && self.artist == o.artist && self.cover == o.cover
    }
}

/// Cuándo mirar la carátula tras cambiar la canción (ms, uno detrás de otro).
pub const COVER_AT: &[u64] = if cfg!(windows) { &[100, 900, 2500] } else { &[0] };

pub fn is_image(b: &[u8]) -> bool {
    b.starts_with(b"\xFF\xD8\xFF") || b.starts_with(b"\x89PNG") || b.starts_with(b"GIF8") || (b.starts_with(b"RIFF") && b.get(8..12) == Some(b"WEBP".as_slice()))
}

/// Carátula de internet. Solo de donde las guardan Spotify y Apple: la dirección la da otro programa.
#[cfg(unix)]
fn download(url: &str) -> Option<Vec<u8>> {
    let host = url.strip_prefix("https://")?.split('/').next()?;
    let ok = ["scdn.co", "spotifycdn.com", "mzstatic.com"].iter().any(|d| host.strip_suffix(d).is_some_and(|r| r.is_empty() || r.ends_with('.')));
    if ok && host.bytes().all(|c| c.is_ascii_alphanumeric() || b".-".contains(&c)) { get(url) } else { None }
}

#[cfg(unix)]
fn get(url: &str) -> Option<Vec<u8>> {
    let max = MAX_COVER.to_string();
    let out = crate::system::tool("curl").args(["-q", "-fsS", "-g", "--proto", "=https", "--max-time", "8", "--max-filesize", &max, "--", url]).output().ok()?;
    out.status.success().then_some(out.stdout)
}

pub use os::{cover, Player};

// ---------------------------------------------------------------- Windows

#[cfg(windows)]
mod os {
    use super::Track;
    use windows::Media::Control::{GlobalSystemMediaTransportControlsSession as Session, GlobalSystemMediaTransportControlsSessionManager as Manager, GlobalSystemMediaTransportControlsSessionPlaybackStatus as Status};
    use windows::Storage::Streams::DataReader;
    use windows::Win32::System::Com::{CoIncrementMTAUsage, CO_MTA_USAGE_COOKIE};

    /// Mantiene en marcha lo que necesitan estas funciones en los hilos que no lo han preparado.
    fn ready() {
        static READY: std::sync::OnceLock<Option<usize>> = std::sync::OnceLock::new();
        READY.get_or_init(|| unsafe { CoIncrementMTAUsage() }.ok().map(|c: CO_MTA_USAGE_COOKIE| c.0 as usize));
    }

    pub struct Player(Option<Manager>);

    impl Player {
        pub fn new() -> Self {
            ready();
            Player(None)
        }

        pub fn now(&mut self) -> Track {
            if self.0.is_none() {
                self.0 = manager();
            }
            let Some(s) = self.0.as_ref().and_then(session) else { return Track::default() };
            read(&s).unwrap_or_default()
        }
    }

    fn manager() -> Option<Manager> {
        Manager::RequestAsync().ok()?.get().ok()
    }

    /// La que está sonando; si no suena ninguna, la que Windows da por principal.
    fn session(m: &Manager) -> Option<Session> {
        let playing = |s: &Session| s.GetPlaybackInfo().and_then(|i| i.PlaybackStatus()).is_ok_and(|p| p == Status::Playing);
        let main = m.GetCurrentSession().ok();
        if main.as_ref().is_some_and(playing) {
            return main;
        }
        m.GetSessions().ok().and_then(|l| l.into_iter().find(playing)).or(main)
    }

    fn read(s: &Session) -> windows::core::Result<Track> {
        let p = s.TryGetMediaPropertiesAsync()?.get()?;
        let playing = s.GetPlaybackInfo()?.PlaybackStatus()? == Status::Playing;
        Ok(Track { title: p.Title()?.to_string(), artist: p.Artist()?.to_string(), playing, cover: String::new() })
    }

    pub fn cover(song: &Track) -> Option<Vec<u8>> {
        ready();
        let p = session(&manager()?)?.TryGetMediaPropertiesAsync().ok()?.get().ok()?;
        if p.Title().ok()? != song.title.as_str() {
            return None;
        }
        let s = p.Thumbnail().ok()?.OpenReadAsync().ok()?.get().ok()?;
        let n = u32::try_from(s.Size().ok()?).ok().filter(|n| *n > 0 && *n as usize <= super::MAX_COVER)?;
        let r = DataReader::CreateDataReader(&s).ok()?;
        let n = r.LoadAsync(n).ok()?.get().ok()?;
        let mut b = vec![0; n as usize];
        r.ReadBytes(&mut b).ok()?;
        Some(b)
    }
}

// ---------------------------------------------------------------- Mac

#[cfg(target_os = "macos")]
pub use os::heard;

#[cfg(target_os = "macos")]
mod os {
    use super::Track;
    use std::sync::Mutex;

    static LAST: Mutex<Option<Track>> = Mutex::new(None);

    /// Spotify o Música avisan de un cambio (llega al hilo del icono, tray.rs).
    pub fn heard(spotify: bool, field: impl Fn(&str) -> String) {
        let state = field("Player State");
        let cover = if spotify { field("Track ID") } else { field("Store URL") };
        let t = if state == "Stopped" { Track::default() } else { Track { title: field("Name"), artist: field("Artist"), playing: state == "Playing", cover } };
        if let Ok(mut l) = LAST.lock() {
            // Con los dos abiertos, el que se para no tapa al que suena.
            if !t.playing && l.as_ref().is_some_and(|b| b.playing && !t.title.is_empty() && !b.same_song(&t)) {
                return;
            }
            *l = Some(t);
        }
        crate::live::poke();
    }

    pub struct Player;

    impl Player {
        pub fn new() -> Self {
            Player
        }
        pub fn now(&mut self) -> Track {
            LAST.lock().ok().and_then(|l| l.clone()).unwrap_or_default()
        }
    }

    /// Ni Spotify ni Música mandan la carátula en el aviso, pero sí el número de la canción: se pide con él a su propia web.
    pub fn cover(song: &Track) -> Option<Vec<u8>> {
        let id = super::song_id(&song.cover)?;
        let (ask, key) = match id {
            super::Song::Spotify(id) => (format!("https://open.spotify.com/oembed?url=spotify:track:{id}"), "thumbnail_url"),
            super::Song::Apple(id) => (format!("https://itunes.apple.com/lookup?id={id}"), "artworkUrl100"),
        };
        let v: serde_json::Value = serde_json::from_slice(&super::get(&ask)?).ok()?;
        let url = v[key].as_str().or_else(|| v["results"][0][key].as_str())?;
        super::download(&url.replace("/100x100bb", "/600x600bb"))
    }
}

/// Número de una canción en Spotify («spotify:track:…») o en Apple («…?p=álbum&i=canción»).
#[cfg(any(target_os = "macos", test))]
#[derive(Debug, PartialEq)]
enum Song {
    Spotify(String),
    Apple(String),
}

#[cfg(any(target_os = "macos", test))]
fn song_id(from: &str) -> Option<Song> {
    if let Some(id) = from.strip_prefix("spotify:track:") {
        return (id.len() == 22 && id.bytes().all(|c| c.is_ascii_alphanumeric())).then(|| Song::Spotify(id.into()));
    }
    let id = from.split(['?', '&']).find_map(|p| p.strip_prefix("i="))?;
    (!id.is_empty() && id.len() < 16 && id.bytes().all(|c| c.is_ascii_digit())).then(|| Song::Apple(id.into()))
}

// ---------------------------------------------------------------- Linux (MPRIS, por D-Bus)

#[cfg(target_os = "linux")]
mod os {
    use super::Track;
    use std::collections::HashMap;
    use std::io::Read;
    use std::time::Duration;
    use zbus::blocking::{connection::Builder, Connection};
    use zbus::zvariant::{Array, OwnedValue, Value};

    const PREFIX: &str = "org.mpris.MediaPlayer2.";

    pub struct Player(Option<Connection>);

    impl Player {
        pub fn new() -> Self {
            Player(None)
        }

        pub fn now(&mut self) -> Track {
            if self.0.is_none() {
                // Un reproductor colgado no puede parar lo demás.
                self.0 = Builder::session().and_then(|b| b.method_timeout(Duration::from_millis(700)).build()).ok();
            }
            let Some(c) = &self.0 else { return Track::default() };
            let names = c.call_method(Some("org.freedesktop.DBus"), "/org/freedesktop/DBus", Some("org.freedesktop.DBus"), "ListNames", &());
            let Some(names) = names.ok().and_then(|m| m.body().deserialize::<Vec<String>>().ok()) else {
                self.0 = None; // se ha cerrado la conexión: otra en la próxima vuelta
                return Track::default();
            };
            let mut paused = None;
            for n in names.iter().filter(|n| n.starts_with(PREFIX)) {
                match read(c, n) {
                    Some(t) if t.playing => return t,
                    Some(t) if paused.is_none() && !t.title.is_empty() => paused = Some(t),
                    _ => {}
                }
            }
            paused.unwrap_or_default()
        }
    }

    fn read(c: &Connection, name: &str) -> Option<Track> {
        let m = c.call_method(Some(name), "/org/mpris/MediaPlayer2", Some("org.freedesktop.DBus.Properties"), "GetAll", &("org.mpris.MediaPlayer2.Player",)).ok()?;
        let all: HashMap<String, OwnedValue> = m.body().deserialize().ok()?;
        let status = all.get("PlaybackStatus").map(|v| text(v)).unwrap_or_default();
        if status == "Stopped" {
            return None;
        }
        let meta: HashMap<String, OwnedValue> = all.get("Metadata")?.try_clone().ok()?.try_into().ok()?;
        let get = |k: &str| meta.get(k).map(|v| text(v)).unwrap_or_default();
        Some(Track { title: get("xesam:title"), artist: get("xesam:artist"), playing: status == "Playing", cover: get("mpris:artUrl") })
    }

    /// Un texto, o varios (los autores van en lista).
    fn text(v: &Value) -> String {
        match v {
            Value::Str(s) => s.to_string(),
            Value::Value(v) => text(v),
            Value::Array(a) => join(a),
            _ => String::new(),
        }
    }

    fn join(a: &Array) -> String {
        a.iter().map(text).filter(|s| !s.is_empty()).collect::<Vec<_>>().join(", ")
    }

    pub fn cover(song: &Track) -> Option<Vec<u8>> {
        let Some(path) = song.cover.strip_prefix("file://") else { return super::download(&song.cover) };
        let path = super::unescape(path)?;
        let is_file = std::fs::metadata(&path).ok()?; // sin abrirla: una tubería se quedaría esperando
        if !is_file.is_file() || is_file.len() as usize > super::MAX_COVER {
            return None;
        }
        let mut b = Vec::new();
        std::fs::File::open(path).ok()?.take(super::MAX_COVER as u64 + 1).read_to_end(&mut b).ok()?;
        Some(b)
    }
}

/// «/tmp/mi%20foto.png» → «/tmp/mi foto.png»
#[cfg(target_os = "linux")]
fn unescape(s: &str) -> Option<String> {
    let mut out = Vec::new();
    let mut b = s.bytes();
    while let Some(c) = b.next() {
        out.push(if c == b'%' {
            let (h, l) = ((b.next()? as char).to_digit(16)?, (b.next()? as char).to_digit(16)?);
            (h * 16 + l) as u8
        } else {
            c
        });
    }
    String::from_utf8(out).ok()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn numeros() {
        assert_eq!(song_id("spotify:track:4uLU6hMCjMI75M1A2tKUQC"), Some(Song::Spotify("4uLU6hMCjMI75M1A2tKUQC".into())));
        assert_eq!(song_id("itmss://itunes.com/album?p=1440857781&i=1440857907"), Some(Song::Apple("1440857907".into())));
        for bad in ["", "spotify:local:a:b", "spotify:track:../../x", "itmss://itunes.com/album?p=1", "x?i=12;rm"] {
            assert_eq!(song_id(bad), None, "{bad}");
        }
    }

    #[cfg(unix)]
    #[test]
    fn solo_sus_webs() {
        for bad in ["http://i.scdn.co/a", "https://malo.com/i.scdn.co", "https://xscdn.co/a", "https://i.scdn.co@malo.com/", "https://127.0.0.1/", "-o/x", "file:///etc/passwd"] {
            assert_eq!(download(bad), None, "{bad}");
        }
    }

    #[test]
    fn imagenes() {
        assert!(is_image(b"\xFF\xD8\xFF\xE0xx") && is_image(b"\x89PNG\r\n") && is_image(b"RIFF1234WEBPVP8"));
        assert!(!is_image(b"<!doctype html>") && !is_image(b"") && !is_image(b"RIFF1234WAVE"));
    }

    #[cfg(target_os = "linux")]
    #[test]
    fn rutas() {
        assert_eq!(unescape("/tmp/mi%20foto%C3%B1.png").unwrap(), "/tmp/mi fotoñ.png");
        assert_eq!(unescape("/a%2"), None);
    }
}
