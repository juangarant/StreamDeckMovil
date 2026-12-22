//! Instalación sin instalador: al abrirla por primera vez, la app se copia a su carpeta, se pone a
//! arrancar con el ordenador y se abre desde ahí. Con `--desinstalar` se quita todo.

use std::fs;
use std::path::PathBuf;
use std::process::Command;

pub enum Next {
    /// Ya está en su sitio: seguir.
    Continue,
    /// Se ha copiado a su sitio: abrir esa copia y cerrar esta.
    Relaunch(PathBuf),
    /// No se puede seguir (p. ej. en Mac, abierta desde una carpeta temporal).
    #[cfg_attr(not(target_os = "macos"), allow(dead_code))]
    Stop,
}

fn home() -> PathBuf {
    std::env::var_os("HOME").or_else(|| std::env::var_os("USERPROFILE")).map(PathBuf::from).unwrap_or_else(|| PathBuf::from("."))
}

/// Carpeta de datos: registro y caché de sonidos.
pub fn data_dir() -> PathBuf {
    #[cfg(windows)]
    {
        std::env::var_os("LOCALAPPDATA").map(PathBuf::from).unwrap_or_else(home).join("SDM")
    }
    #[cfg(target_os = "macos")]
    {
        home().join("Library/Application Support/SDM")
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        std::env::var_os("XDG_DATA_HOME").map(PathBuf::from).unwrap_or_else(|| home().join(".local/share")).join("sdm")
    }
}

/// Dónde queda la app instalada (en Mac se usa donde esté: dentro de su .app).
fn installed_exe() -> Option<PathBuf> {
    #[cfg(windows)]
    {
        Some(data_dir().join("sdm-escritorio.exe"))
    }
    #[cfg(target_os = "macos")]
    {
        None
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        Some(home().join(".local/bin/sdm-escritorio"))
    }
}

pub fn ensure() -> Next {
    let cur = match std::env::current_exe().and_then(|p| p.canonicalize()) {
        Ok(p) => p,
        Err(_) => return Next::Continue,
    };
    #[cfg(target_os = "macos")]
    {
        // Abierta directamente desde Descargas, macOS la ejecuta desde una carpeta temporal
        // («AppTranslocation») y no se puede poner a arrancar con el ordenador desde ahí.
        if cur.to_string_lossy().contains("/AppTranslocation/") {
            dialog("Mueve «SDM» a la carpeta Aplicaciones y ábrelo desde ahí.\n\n(Así se puede abrir solo al encender el Mac.)");
            return Next::Stop;
        }
        autostart(&cur);
        return Next::Continue;
    }
    #[allow(unreachable_code)]
    {
        let target = match installed_exe() {
            Some(t) => t,
            None => return Next::Continue,
        };
        let same = target.canonicalize().map(|t| t == cur).unwrap_or(false);
        if same {
            autostart(&target); // por si se borró el arranque automático
            return Next::Continue;
        }
        if let Some(dir) = target.parent() {
            let _ = fs::create_dir_all(dir);
        }
        if let Err(e) = fs::copy(&cur, &target) {
            crate::log::line(&format!("No se pudo instalar en {}: {e}", target.display()));
            return Next::Continue;
        }
        #[cfg(unix)]
        {
            use std::os::unix::fs::PermissionsExt;
            let _ = fs::set_permissions(&target, fs::Permissions::from_mode(0o755));
        }
        autostart(&target);
        crate::log::line(&format!("Instalada en {}", target.display()));
        Next::Relaunch(target)
    }
}

/// Que se abra sola al encender el ordenador.
fn autostart(exe: &std::path::Path) {
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        let _ = Command::new("reg")
            .args(["add", r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run", "/v", "SDM", "/t", "REG_SZ", "/f", "/d"])
            .arg(format!("\"{}\"", exe.display()))
            .creation_flags(0x0800_0000)
            .output();
        // Acceso directo en el menú Inicio (con su icono), para abrirla de nuevo si se cierra con «Salir».
        if let Some(appdata) = std::env::var_os("APPDATA") {
            let lnk = PathBuf::from(appdata).join(r"Microsoft\Windows\Start Menu\Programs\SDM Escritorio.lnk");
            if !lnk.exists() {
                let ps = format!(
                    "$s=(New-Object -ComObject WScript.Shell).CreateShortcut('{}'); $s.TargetPath='{}'; $s.Description='SDM Escritorio'; $s.Save()",
                    lnk.display().to_string().replace('\'', "''"),
                    exe.display().to_string().replace('\'', "''")
                );
                let _ = Command::new("powershell").args(["-NoProfile", "-NonInteractive", "-Command", &ps]).creation_flags(0x0800_0000).output();
            }
        }
    }
    #[cfg(target_os = "macos")]
    {
        let dir = home().join("Library/LaunchAgents");
        let _ = fs::create_dir_all(&dir);
        let plist = format!(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n\
<plist version=\"1.0\"><dict>\n<key>Label</key><string>org.sdm.escritorio</string>\n\
<key>ProgramArguments</key><array><string>{}</string></array>\n<key>RunAtLoad</key><true/>\n\
<key>ProcessType</key><string>Background</string>\n</dict></plist>\n",
            xml(&exe.display().to_string())
        );
        let _ = fs::write(dir.join("org.sdm.escritorio.plist"), plist);
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        let dir = std::env::var_os("XDG_CONFIG_HOME").map(PathBuf::from).unwrap_or_else(|| home().join(".config")).join("autostart");
        let _ = fs::create_dir_all(&dir);
        // Icono en el tema del usuario y la app en el menú de aplicaciones (para abrirla si se cierra).
        let data = std::env::var_os("XDG_DATA_HOME").map(PathBuf::from).unwrap_or_else(|| home().join(".local/share"));
        let icons = data.join("icons/hicolor/256x256/apps");
        let _ = fs::create_dir_all(&icons);
        let _ = fs::write(icons.join("sdm-escritorio.png"), include_bytes!("../../assets/icono/sdm-256.png"));
        let entry = format!(
            "[Desktop Entry]\nType=Application\nName=SDM Escritorio\nComment=Complemento del panel SDM del móvil\nExec=\"{}\"\nIcon=sdm-escritorio\nTerminal=false\nCategories=Utility;\n",
            exe.display()
        );
        let _ = fs::write(dir.join("sdm-escritorio.desktop"), format!("{entry}NoDisplay=true\nX-GNOME-Autostart-enabled=true\n"));
        let apps = data.join("applications");
        let _ = fs::create_dir_all(&apps);
        let _ = fs::write(apps.join("sdm-escritorio.desktop"), entry);
    }
}

#[cfg(all(unix, not(target_os = "macos")))]
const GNOME_UUID: &str = "sdm-ventana@streamdeckmovil";

/// GNOME con Wayland no deja saber qué ventana tienes delante: se instala (y activa) una
/// extensión mínima que se lo dice a SDM (perfiles automáticos). Solo la primera vez hace falta
/// cerrar sesión y volver a entrar para que GNOME la cargue.
#[cfg(all(unix, not(target_os = "macos")))]
pub fn gnome_extension() {
    let gnome = std::env::var("XDG_CURRENT_DESKTOP").is_ok_and(|v| v.to_uppercase().contains("GNOME"));
    if !gnome {
        return;
    }
    let data = std::env::var_os("XDG_DATA_HOME").map(PathBuf::from).unwrap_or_else(|| home().join(".local/share"));
    let dir = data.join("gnome-shell/extensions").join(GNOME_UUID);
    let files: [(&str, &str); 2] = [("metadata.json", include_str!("../gnome/metadata.json")), ("extension.js", include_str!("../gnome/extension.js"))];
    let mut new = false;
    for (name, body) in files {
        let p = dir.join(name);
        if fs::read_to_string(&p).ok().as_deref() != Some(body) {
            let _ = fs::create_dir_all(&dir);
            if fs::write(&p, body).is_ok() {
                new = true;
            }
        }
    }
    // Activada en la configuración de GNOME (para este inicio de sesión y los siguientes).
    let _ = Command::new("gnome-extensions").args(["enable", GNOME_UUID]).output();
    if let Ok(out) = Command::new("gsettings").args(["get", "org.gnome.shell", "enabled-extensions"]).output() {
        let cur = String::from_utf8_lossy(&out.stdout).trim().to_string();
        if out.status.success() && !cur.contains(GNOME_UUID) {
            let list = if cur.ends_with("[]") || cur.is_empty() {
                format!("['{GNOME_UUID}']")
            } else {
                format!("{}, '{GNOME_UUID}']", cur.trim_end_matches(']'))
            };
            let _ = Command::new("gsettings").args(["set", "org.gnome.shell", "enabled-extensions", &list]).output();
        }
    }
    if new {
        crate::log::line("Instalada la extensión de GNOME «SDM: app activa»");
        if std::env::var("XDG_SESSION_TYPE").is_ok_and(|v| v == "wayland") {
            crate::tray::notify(
                "SDM: falta un paso para los perfiles automáticos",
                "Cierra sesión y vuelve a entrar una vez: así Ubuntu deja a SDM saber qué app tienes delante.",
            );
        }
    }
}

#[cfg(target_os = "macos")]
fn xml(s: &str) -> String {
    s.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;")
}

pub fn uninstall() {
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        let _ = Command::new("reg")
            .args(["delete", r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run", "/v", "SDM", "/f"])
            .creation_flags(0x0800_0000)
            .output();
        if let Some(appdata) = std::env::var_os("APPDATA") {
            let _ = fs::remove_file(PathBuf::from(appdata).join(r"Microsoft\Windows\Start Menu\Programs\SDM Escritorio.lnk"));
        }
        // El propio .exe no se puede borrar mientras se ejecuta: se borra al reiniciar con un truco
        // sencillo (cmd espera un poco y lo borra).
        if let Some(t) = installed_exe() {
            let _ = Command::new("cmd")
                .args(["/C", "ping", "127.0.0.1", "-n", "3", ">", "nul", "&", "del", "/f", "/q"])
                .arg(&t)
                .creation_flags(0x0800_0000)
                .spawn();
        }
        message("SDM se ha desinstalado.");
    }
    #[cfg(target_os = "macos")]
    {
        let _ = fs::remove_file(home().join("Library/LaunchAgents/org.sdm.escritorio.plist"));
        dialog("SDM ya no se abrirá al encender el Mac. Puedes borrar la app de Aplicaciones.");
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        let dir = std::env::var_os("XDG_CONFIG_HOME").map(PathBuf::from).unwrap_or_else(|| home().join(".config"));
        let _ = fs::remove_file(dir.join("autostart/sdm-escritorio.desktop"));
        let data = std::env::var_os("XDG_DATA_HOME").map(PathBuf::from).unwrap_or_else(|| home().join(".local/share"));
        let _ = fs::remove_file(data.join("applications/sdm-escritorio.desktop"));
        let _ = fs::remove_file(data.join("icons/hicolor/256x256/apps/sdm-escritorio.png"));
        let _ = Command::new("gnome-extensions").args(["disable", GNOME_UUID]).output();
        let _ = fs::remove_dir_all(data.join("gnome-shell/extensions").join(GNOME_UUID));
        if let Some(t) = installed_exe() {
            let _ = fs::remove_file(t);
        }
        let _ = Command::new("notify-send").args(["SDM", "SDM se ha desinstalado."]).spawn();
    }
}

/// Aviso de bienvenida la primera vez (sin bloquear: la app sigue arrancando).
pub fn welcome() {
    let text = "SDM está funcionando en segundo plano y se abrirá solo al encender el ordenador.\n\n\
Enchufa el móvil por el cable: en el editor del móvil verás «Ordenador: SDM conectado».";
    #[cfg(windows)]
    {
        std::thread::spawn(move || message(text));
    }
    #[cfg(target_os = "macos")]
    {
        dialog(text);
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        let _ = Command::new("notify-send").args(["SDM", text]).spawn();
    }
}

#[cfg(windows)]
fn message(text: &str) {
    use windows::core::HSTRING;
    use windows::Win32::UI::WindowsAndMessaging::{MessageBoxW, MB_ICONINFORMATION, MB_OK};
    unsafe {
        MessageBoxW(None, &HSTRING::from(text), &HSTRING::from("SDM"), MB_OK | MB_ICONINFORMATION);
    }
}

#[cfg(target_os = "macos")]
fn dialog(text: &str) {
    let script = format!(
        "display dialog \"{}\" with title \"SDM\" buttons {{\"OK\"}} default button \"OK\"",
        text.replace('\\', "\\\\").replace('"', "\\\"")
    );
    let _ = Command::new("osascript").args(["-e", &script]).spawn();
}
