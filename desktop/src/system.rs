//! Sistema: abrir webs y carpetas, lanzar programas del sistema y el micrófono del ordenador.

#[cfg(unix)]
use std::path::Path;
use std::path::{Component, PathBuf, Prefix};
use std::process::Command;
use std::time::{Duration, Instant};

pub const OS: &str = if cfg!(windows) {
    "windows"
} else if cfg!(target_os = "macos") {
    "mac"
} else {
    "linux"
};

/// Programa del propio sistema, siempre por su ruta completa. Buscarlo solo por el nombre haría que
/// Windows ejecutase antes uno que estuviera en la misma carpeta que la app (p. ej. en Descargas).
pub fn tool(name: &str) -> Command {
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        let root = std::env::var_os("SystemRoot").map(PathBuf::from).unwrap_or_else(|| PathBuf::from(r"C:\Windows"));
        let mut c = Command::new(root.join("System32").join(name).with_extension("exe"));
        c.creation_flags(0x0800_0000); // sin ventana de consola
        c
    }
    #[cfg(not(windows))]
    {
        let p = Path::new("/usr/bin").join(name);
        if p.exists() { Command::new(p) } else { Command::new(name) }
    }
}

/// Lanza un programa y comprueba durante un momento que no falle. Si tarda más, sigue por su cuenta.
#[cfg(unix)]
pub fn spawn_detached(mut cmd: Command) -> Result<(), String> {
    use std::os::unix::process::CommandExt;
    use std::process::Stdio;
    // Sin la terminal de SDM: si no, el programa escribe en ella (y falla si se cierra).
    cmd.stdin(Stdio::null()).stdout(Stdio::null()).stderr(Stdio::null());
    cmd.process_group(0); // sigue abierto aunque se cierre SDM o la terminal
    let mut child = cmd.spawn().map_err(|e| e.to_string())?;
    let until = Instant::now() + Duration::from_millis(1500);
    while Instant::now() < until {
        match child.try_wait() {
            Ok(Some(st)) if st.success() => return Ok(()),
            Ok(Some(_)) => return Err("el ordenador no ha podido abrirlo".into()),
            _ => std::thread::sleep(Duration::from_millis(5)),
        }
    }
    std::thread::spawn(move || {
        let _ = child.wait(); // para no dejar procesos «zombis»
    });
    Ok(())
}

/// Abre una web en el navegador del ordenador (solo http/https).
pub fn open_url(url: &str) -> Result<(), String> {
    open_with_system(checked_url(url)?)
}

fn checked_url(url: &str) -> Result<&str, String> {
    let u = url.trim();
    let low = u.to_ascii_lowercase();
    let rest = low.strip_prefix("https://").or_else(|| low.strip_prefix("http://")).unwrap_or("");
    if rest.is_empty() || rest.starts_with('/') || u.len() > 4000 || u.chars().any(|c| c.is_control() || c.is_whitespace() || "\"<>\\^`{|}".contains(c)) {
        return Err("solo se pueden abrir direcciones http:// o https://".into());
    }
    Ok(u)
}

/// Abre una carpeta de este ordenador (tiene que existir). Vale «~» para la carpeta personal.
pub fn open_folder(path: &str) -> Result<(), String> {
    let p = local_folder(path)?;
    if !p.is_dir() {
        return Err(format!("no existe la carpeta «{}» en el ordenador", path.trim()));
    }
    let mut s = p.display().to_string();
    // Con la barra final, Windows abre la carpeta «juego» y no un «juego.exe» que haya al lado.
    if cfg!(windows) && !s.ends_with('\\') {
        s.push('\\');
    }
    open_with_system(&s)
}

/// Solo rutas completas de un disco de este ordenador. Una ruta de red (\\servidor\…) haría que Windows
/// se identificase ante ese servidor con el usuario y la clave cifrada de la sesión.
fn local_folder(path: &str) -> Result<PathBuf, String> {
    let t = path.trim();
    let home = crate::install::home();
    let p = match t.strip_prefix('~') {
        Some("") => home,
        Some(r) if r.starts_with(['/', '\\']) => home.join(r.trim_start_matches(['/', '\\'])),
        _ => PathBuf::from(t),
    };
    let ok = match p.components().next() {
        Some(Component::Prefix(x)) => matches!(x.kind(), Prefix::Disk(_)) && p.is_absolute(),
        Some(Component::RootDir) => cfg!(unix),
        _ => false,
    };
    if ok && !t.contains('\0') { Ok(p) } else { Err("escribe la ruta completa de una carpeta de este ordenador".into()) }
}

/// Abre un archivo propio con su programa (el registro).
pub fn open_path(path: &str) -> Result<(), String> {
    open_with_system(path)
}

fn open_with_system(target: &str) -> Result<(), String> {
    #[cfg(windows)]
    {
        shell_open(target)
    }
    #[cfg(target_os = "macos")]
    {
        let mut c = tool("open");
        c.arg(target);
        spawn_detached(c)
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        if gnome_open(target) {
            return Ok(());
        }
        let mut c = tool("xdg-open");
        c.arg(target);
        spawn_detached(c)
    }
}

#[cfg(all(unix, not(target_os = "macos")))]
pub fn is_gnome() -> bool {
    std::env::var("XDG_CURRENT_DESKTOP").is_ok_and(|v| v.to_uppercase().contains("GNOME"))
}

/// En GNOME, solo el propio escritorio puede poner delante algo que ya estaba abierto: si lo pide un programa en segundo
/// plano se queda detrás, con un aviso de «… está lista» (medido). Por eso lo abre la extensión de SDM, igual que al
/// pulsar su icono en la barra. `what`: «app.desktop», una dirección o una ruta. Devuelve si lo ha abierto.
#[cfg(all(unix, not(target_os = "macos")))]
pub fn gnome_open(what: &str) -> bool {
    let ask = || {
        let c = zbus::blocking::connection::Builder::session()?.method_timeout(Duration::from_secs(8)).build()?;
        c.call_method(Some("org.gnome.Shell"), "/org/sdm/Ventana", Some("org.sdm.Ventana"), "Abrir", &(what,))?.body().deserialize::<bool>()
    };
    is_gnome() && ask().unwrap_or(false)
}

/// Abre una app de las que se abren con un mensaje (D-Bus). Hay que quedarse hasta que conteste: si quien lo manda se va
/// antes, el sistema lo tira y la app no se abre. Eso hace el «gio launch» de Ubuntu 26.04 cuando la app no estaba ya
/// abierta (medido con Relojes y Archivos: 6 de 6 sin abrir). `app`: el nombre de su .desktop, sin la extensión.
#[cfg(all(unix, not(target_os = "macos")))]
pub fn dbus_open(app: &str) -> bool {
    let app = app.to_string();
    let (tx, rx) = std::sync::mpsc::channel();
    std::thread::spawn(move || {
        let path = format!("/{}", app.replace('.', "/").replace('-', "_"));
        let nothing = std::collections::HashMap::<&str, zbus::zvariant::Value>::new();
        let ask = || {
            let c = zbus::blocking::connection::Builder::session()?.method_timeout(Duration::from_secs(60)).build()?;
            c.call_method(Some(app.as_str()), path.as_str(), Some("org.freedesktop.Application"), "Activate", &(nothing,))
        };
        let _ = tx.send(ask().is_ok());
    });
    // Como al abrir cualquier otra cosa: si en 1,5 s no ha fallado, es que se está abriendo.
    rx.recv_timeout(Duration::from_millis(1500)).unwrap_or(true)
}

/// COM iniciado en este hilo mientras exista (lo necesitan las funciones de escritorio de Windows).
#[cfg(windows)]
pub struct Com(bool);

#[cfg(windows)]
impl Com {
    pub fn new() -> Self {
        use windows::Win32::System::Com::{CoInitializeEx, COINIT_APARTMENTTHREADED, COINIT_DISABLE_OLE1DDE};
        Com(unsafe { CoInitializeEx(None, COINIT_APARTMENTTHREADED | COINIT_DISABLE_OLE1DDE) }.is_ok())
    }
}

#[cfg(windows)]
impl Drop for Com {
    fn drop(&mut self) {
        if self.0 {
            unsafe { windows::Win32::System::Com::CoUninitialize() }
        }
    }
}

#[cfg(windows)]
pub fn shell_open(target: &str) -> Result<(), String> {
    use windows::core::{w, HSTRING, PCWSTR};
    use windows::Win32::UI::Input::KeyboardAndMouse::{SendInput, INPUT};
    use windows::Win32::UI::Shell::ShellExecuteW;
    use windows::Win32::UI::WindowsAndMessaging::{AllowSetForegroundWindow, ASFW_ANY, SW_SHOWNORMAL};
    let _com = Com::new();
    let go = || unsafe {
        // Si acabas de escribir en otra ventana, Windows no deja que un programa en segundo plano ponga nada delante: lo que
        // se abría desde el móvil salía detrás (medido: 10 de 10). Solo puede el último que haya usado el teclado o el ratón;
        // por eso se mueve antes el ratón cero píxeles. Y se cede el permiso, para las apps que ya estaban abiertas.
        SendInput(&[INPUT::default()], std::mem::size_of::<INPUT>() as i32);
        let _ = AllowSetForegroundWindow(ASFW_ANY);
        ShellExecuteW(None, w!("open"), &HSTRING::from(target), PCWSTR::null(), PCWSTR::null(), SW_SHOWNORMAL).0 as isize
    };
    // ShellExecute devuelve un valor > 32 si ha ido bien. Recién encendido el ordenador, a veces falla en el acto y a la
    // siguiente va. Si ha tardado en fallar no se insiste: es que alguien ha dicho que no (el permiso de administrador).
    for left in (0..3).rev() {
        let t = Instant::now();
        let r = go();
        if r > 32 {
            return Ok(());
        }
        crate::log::line(&format!("Windows no ha podido abrirlo: código {r}, a los {} ms", t.elapsed().as_millis()));
        if left == 0 || t.elapsed() > Duration::from_millis(400) {
            break;
        }
        std::thread::sleep(Duration::from_millis(250));
    }
    Err("Windows no ha podido abrirlo".into())
}

/// Silencia o activa el micrófono del ordenador. Devuelve si queda silenciado.
pub fn mic_toggle() -> Result<bool, String> {
    #[cfg(windows)]
    {
        win_mic_toggle().map_err(|e| format!("no se pudo cambiar el micrófono: {}", e.message()))
    }
    #[cfg(target_os = "macos")]
    {
        mac_mic::toggle()
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        // PipeWire / PulseAudio (Ubuntu): pactl; si no está, wpctl.
        if tool("pactl").args(["set-source-mute", "@DEFAULT_SOURCE@", "toggle"]).status().map(|s| s.success()).unwrap_or(false) {
            let out = tool("pactl").env("LC_ALL", "C").args(["get-source-mute", "@DEFAULT_SOURCE@"]).output().map_err(|e| e.to_string())?;
            return Ok(String::from_utf8_lossy(&out.stdout).to_lowercase().contains("yes"));
        }
        let ok = tool("wpctl").args(["set-mute", "@DEFAULT_AUDIO_SOURCE@", "toggle"]).status().map(|s| s.success()).unwrap_or(false);
        if !ok {
            return Err("no encuentro pactl ni wpctl para el micrófono".into());
        }
        let out = tool("wpctl").args(["get-volume", "@DEFAULT_AUDIO_SOURCE@"]).output().map_err(|e| e.to_string())?;
        Ok(String::from_utf8_lossy(&out.stdout).contains("MUTED"))
    }
}

#[cfg(windows)]
fn win_mic_toggle() -> windows::core::Result<bool> {
    use windows::Win32::Media::Audio::Endpoints::IAudioEndpointVolume;
    use windows::Win32::Media::Audio::{eCapture, eConsole, IMMDeviceEnumerator, MMDeviceEnumerator};
    use windows::Win32::System::Com::{CoCreateInstance, CLSCTX_ALL};
    let _com = Com::new();
    unsafe {
        let en: IMMDeviceEnumerator = CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)?;
        let dev = en.GetDefaultAudioEndpoint(eCapture, eConsole)?;
        let vol: IAudioEndpointVolume = dev.Activate(CLSCTX_ALL, None)?;
        let muted = !vol.GetMute()?.as_bool();
        vol.SetMute(muted, std::ptr::null())?;
        Ok(muted)
    }
}

/// CoreAudio, el sonido del Mac: lo justo para el micrófono (aquí) y la salida (output.rs).
#[cfg(target_os = "macos")]
pub mod core_audio {
    use objc2::rc::Retained;
    use objc2_foundation::NSString;
    use std::ffi::c_void;
    use std::ptr::null;

    #[repr(C)]
    pub struct Address {
        pub selector: u32,
        pub scope: u32,
        pub element: u32,
    }

    #[link(name = "CoreAudio", kind = "framework")]
    extern "C" {
        fn AudioObjectHasProperty(id: u32, a: *const Address) -> u8;
        fn AudioObjectIsPropertySettable(id: u32, a: *const Address, out: *mut u8) -> i32;
        fn AudioObjectGetPropertyDataSize(id: u32, a: *const Address, qsize: u32, q: *const c_void, size: *mut u32) -> i32;
        fn AudioObjectGetPropertyData(id: u32, a: *const Address, qsize: u32, q: *const c_void, size: *mut u32, data: *mut c_void) -> i32;
        fn AudioObjectSetPropertyData(id: u32, a: *const Address, qsize: u32, q: *const c_void, size: u32, data: *const c_void) -> i32;
    }

    pub const fn code(s: &[u8; 4]) -> u32 {
        u32::from_be_bytes(*s)
    }
    pub const SYSTEM: u32 = 1;
    pub const GLOBAL: u32 = code(b"glob");

    pub fn get<T: Default>(id: u32, a: &Address) -> Option<T> {
        let mut v = T::default();
        let mut size = std::mem::size_of::<T>() as u32;
        let r = unsafe { AudioObjectGetPropertyData(id, a, 0, null(), &mut size, &mut v as *mut T as *mut c_void) };
        (r == 0).then_some(v)
    }

    pub fn set<T>(id: u32, a: &Address, v: T) -> bool {
        unsafe { AudioObjectSetPropertyData(id, a, 0, null(), std::mem::size_of::<T>() as u32, &v as *const T as *const c_void) == 0 }
    }

    /// Lista de números (aparatos, canales).
    pub fn list(id: u32, a: &Address) -> Vec<u32> {
        let mut size = 0u32;
        if unsafe { AudioObjectGetPropertyDataSize(id, a, 0, null(), &mut size) } != 0 {
            return Vec::new();
        }
        let mut v = vec![0u32; size as usize / 4];
        size = v.len() as u32 * 4;
        if v.is_empty() || unsafe { AudioObjectGetPropertyData(id, a, 0, null(), &mut size, v.as_mut_ptr() as *mut c_void) } != 0 {
            return Vec::new();
        }
        v.truncate(size as usize / 4);
        v
    }

    /// Un texto (nombre o código del aparato). El sistema lo da ya «prestado» y hay que soltarlo: lo hace Retained.
    pub fn text(id: u32, a: &Address) -> Option<String> {
        let p = get::<usize>(id, a).filter(|p| *p != 0)?;
        Some(unsafe { Retained::from_raw(p as *mut NSString) }?.to_string())
    }

    pub fn settable(id: u32, a: &Address) -> bool {
        let mut can = 0u8;
        unsafe { AudioObjectHasProperty(id, a) != 0 && AudioObjectIsPropertySettable(id, a, &mut can) == 0 && can != 0 }
    }
}

/// Micrófono en Mac, directamente con CoreAudio (con AppleScript tardaba 0,2 s). Se usa el silencio del
/// propio micrófono; los que no lo tienen se silencian bajando su volumen a 0 y recordando el que había.
#[cfg(target_os = "macos")]
mod mac_mic {
    use super::core_audio::{code, get, set, settable, Address, GLOBAL, SYSTEM};
    use std::sync::Mutex;

    const INPUT: u32 = code(b"inpt");
    const DEFAULT_INPUT: u32 = code(b"dIn ");
    const MUTE: u32 = code(b"mute");
    const VOLUME: u32 = code(b"volm");

    /// Mandos que se pueden cambiar: el general (0) o, si no hay, el de cada canal.
    fn controls(id: u32, selector: u32) -> Vec<Address> {
        let usable = |element: u32| {
            let a = Address { selector, scope: INPUT, element };
            settable(id, &a).then_some(a)
        };
        match usable(0) {
            Some(a) => vec![a],
            None => (1..=8).filter_map(usable).collect(),
        }
    }

    /// Volumen que tenía el micrófono (aparato, volumen) antes de silenciarlo bajándolo a 0.
    static BEFORE: Mutex<Option<(u32, f32)>> = Mutex::new(None);

    pub fn toggle() -> Result<bool, String> {
        let id: u32 = get(SYSTEM, &Address { selector: DEFAULT_INPUT, scope: GLOBAL, element: 0 }).filter(|d| *d != 0).ok_or("este Mac no tiene micrófono")?;
        let mutes = controls(id, MUTE);
        if !mutes.is_empty() {
            let muted = !mutes.iter().all(|a| get::<u32>(id, a).unwrap_or(0) != 0);
            if mutes.iter().map(|a| set(id, a, muted as u32)).fold(true, |all, one| all & one) {
                return Ok(muted);
            }
        }
        let vols = controls(id, VOLUME);
        if vols.is_empty() {
            return Err("este micrófono no deja silenciarse desde el Mac".into());
        }
        let cur = vols.iter().filter_map(|a| get::<f32>(id, a)).fold(0.0, f32::max);
        let mut before = BEFORE.lock().map_err(|_| "micrófono ocupado")?;
        let to = if cur > 0.0 {
            *before = Some((id, cur));
            0.0
        } else {
            before.filter(|b| b.0 == id).map(|b| b.1).unwrap_or(0.75)
        };
        for a in &vols {
            set(id, a, to);
        }
        Ok(to == 0.0)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn webs() {
        for ok in ["https://www.twitch.tv", " http://a.b/c?d=e&f=%20#g ", "HTTPS://X.com/~yo"] {
            assert!(checked_url(ok).is_ok(), "{ok}");
        }
        for bad in ["", "file:///etc/passwd", "javascript:alert(1)", "https://", "https:///x", "http://a b", "http://a\" --x", "http://a\r\nb", "-a", "steam://run/1"] {
            assert!(checked_url(bad).is_err(), "{bad}");
        }
    }

    #[test]
    fn carpetas() {
        assert_eq!(local_folder("~").unwrap(), crate::install::home());
        assert_eq!(local_folder("~/x").unwrap(), crate::install::home().join("x"));
        for bad in ["", "x/y", "-a", ".", "~otro", r"\\servidor\carpeta", "//servidor/carpeta", r"\\?\UNC\s\c", r"\\.\pipe\x"] {
            // En Mac y Linux «//servidor» es una carpeta local normal; en Windows es de red.
            if cfg!(windows) || !bad.starts_with("//") {
                assert!(local_folder(bad).is_err(), "{bad}");
            }
        }
        if cfg!(windows) {
            assert!(local_folder(r"C:\Windows").is_ok());
            assert!(local_folder("C:relativa").is_err());
            assert!(local_folder(r"\Windows").is_err());
        }
    }
}
