//! Sistema: abrir webs y carpetas, y el micrófono del ordenador.

use std::process::Command;

pub const OS: &str = if cfg!(windows) {
    "windows"
} else if cfg!(target_os = "macos") {
    "mac"
} else {
    "linux"
};

/// Lanza un programa sin esperar y sin dejar procesos «zombis».
pub fn spawn_detached(mut cmd: Command) -> Result<(), String> {
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        cmd.creation_flags(0x0800_0000); // sin ventana de consola
    }
    // Sin la terminal de SDM: si no, el programa escribe en ella (y falla si se cierra).
    cmd.stdin(std::process::Stdio::null()).stdout(std::process::Stdio::null()).stderr(std::process::Stdio::null());
    #[cfg(unix)]
    {
        use std::os::unix::process::CommandExt;
        cmd.process_group(0); // sigue abierto aunque se cierre SDM o la terminal
    }
    let mut child = cmd.spawn().map_err(|e| e.to_string())?;
    std::thread::spawn(move || {
        let _ = child.wait();
    });
    Ok(())
}

/// Abre una web en el navegador del ordenador (solo http/https).
pub fn open_url(url: &str) -> Result<(), String> {
    let u = url.trim();
    if !(u.starts_with("http://") || u.starts_with("https://")) || u.chars().any(|c| c.is_control()) {
        return Err("solo se pueden abrir direcciones http:// o https://".into());
    }
    open_with_system(u)
}

/// Abre una carpeta del ordenador (tiene que existir).
pub fn open_folder(path: &str) -> Result<(), String> {
    let p = std::path::Path::new(path.trim());
    if !p.is_dir() {
        return Err(format!("no existe la carpeta «{}» en el ordenador", path.trim()));
    }
    open_with_system(&p.display().to_string())
}

/// Abre un archivo o carpeta con su programa (p. ej. el registro).
pub fn open_path(path: &str) -> Result<(), String> {
    open_with_system(path)
}

fn open_with_system(target: &str) -> Result<(), String> {
    #[cfg(windows)]
    {
        use windows::core::{HSTRING, PCWSTR};
        use windows::Win32::UI::Shell::ShellExecuteW;
        use windows::Win32::UI::WindowsAndMessaging::SW_SHOWNORMAL;
        let r = unsafe { ShellExecuteW(None, &HSTRING::from("open"), &HSTRING::from(target), PCWSTR::null(), PCWSTR::null(), SW_SHOWNORMAL) };
        // ShellExecute devuelve un valor > 32 si ha ido bien.
        if r.0 as isize > 32 { Ok(()) } else { Err(format!("Windows no pudo abrir «{target}»")) }
    }
    #[cfg(target_os = "macos")]
    {
        let mut c = Command::new("open");
        c.arg(target);
        spawn_detached(c)
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        let mut c = Command::new("xdg-open");
        c.arg(target);
        spawn_detached(c)
    }
}

/// Silencia o activa el micrófono del ordenador. Devuelve si queda silenciado.
pub fn mic_toggle() -> Result<bool, String> {
    #[cfg(windows)]
    {
        win_mic_toggle().map_err(|e| format!("no se pudo cambiar el micrófono: {e}"))
    }
    #[cfg(target_os = "macos")]
    {
        // macOS no tiene «silenciar micro»: se baja el volumen de entrada a 0 y se recuerda el anterior.
        let out = Command::new("osascript").args(["-e", "input volume of (get volume settings)"]).output().map_err(|e| e.to_string())?;
        let cur: i64 = String::from_utf8_lossy(&out.stdout).trim().parse().unwrap_or(0);
        let store = crate::install::data_dir().join("micro.txt");
        if cur > 0 {
            let _ = std::fs::create_dir_all(crate::install::data_dir());
            let _ = std::fs::write(&store, cur.to_string());
            Command::new("osascript").args(["-e", "set volume input volume 0"]).output().map_err(|e| e.to_string())?;
            Ok(true)
        } else {
            let prev: i64 = std::fs::read_to_string(&store).ok().and_then(|s| s.trim().parse().ok()).filter(|v| *v > 0).unwrap_or(75);
            Command::new("osascript").args(["-e", &format!("set volume input volume {prev}")]).output().map_err(|e| e.to_string())?;
            Ok(false)
        }
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        // PipeWire / PulseAudio (Ubuntu): pactl; si no está, wpctl.
        if Command::new("pactl").args(["set-source-mute", "@DEFAULT_SOURCE@", "toggle"]).status().map(|s| s.success()).unwrap_or(false) {
            let out = Command::new("pactl").args(["get-source-mute", "@DEFAULT_SOURCE@"]).output().map_err(|e| e.to_string())?;
            let s = String::from_utf8_lossy(&out.stdout).to_lowercase();
            return Ok(s.contains("yes") || s.contains("sí") || s.contains("si"));
        }
        let ok = Command::new("wpctl").args(["set-mute", "@DEFAULT_AUDIO_SOURCE@", "toggle"]).status().map(|s| s.success()).unwrap_or(false);
        if !ok {
            return Err("no encuentro pactl ni wpctl para el micrófono".into());
        }
        let out = Command::new("wpctl").args(["get-volume", "@DEFAULT_AUDIO_SOURCE@"]).output().map_err(|e| e.to_string())?;
        Ok(String::from_utf8_lossy(&out.stdout).contains("MUTED"))
    }
}

#[cfg(windows)]
fn win_mic_toggle() -> windows::core::Result<bool> {
    use windows::Win32::Media::Audio::Endpoints::IAudioEndpointVolume;
    use windows::Win32::Media::Audio::{eCapture, eConsole, IMMDeviceEnumerator, MMDeviceEnumerator};
    use windows::Win32::System::Com::{CoCreateInstance, CoInitializeEx, CLSCTX_ALL, COINIT_MULTITHREADED};
    unsafe {
        let _ = CoInitializeEx(None, COINIT_MULTITHREADED);
        let en: IMMDeviceEnumerator = CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)?;
        let dev = en.GetDefaultAudioEndpoint(eCapture, eConsole)?;
        let vol: IAudioEndpointVolume = dev.Activate(CLSCTX_ALL, None)?;
        let muted = !vol.GetMute()?.as_bool();
        vol.SetMute(muted, std::ptr::null())?;
        Ok(muted)
    }
}
