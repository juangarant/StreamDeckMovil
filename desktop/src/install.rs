//! Instalación sin instalador: al abrirla por primera vez, la app se copia a su carpeta, se pone a
//! arrancar con el ordenador y se abre desde ahí. Con `--desinstalar` se quita todo (en Mac queda la app, en Aplicaciones).

use std::fs;
use std::path::PathBuf;

#[cfg(unix)]
use crate::system::tool;

pub enum Next {
    /// Ya está en su sitio: seguir.
    Continue,
    /// Se ha copiado a su sitio: abrir esa copia y cerrar esta.
    #[cfg_attr(relevo, allow(dead_code))]
    Relaunch(PathBuf),
}

pub fn home() -> PathBuf {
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
#[cfg(not(target_os = "macos"))]
fn installed_exe() -> Option<PathBuf> {
    #[cfg(windows)]
    {
        Some(data_dir().join("sdm-escritorio.exe"))
    }
    #[cfg(unix)]
    {
        Some(home().join(".local/bin/sdm-escritorio"))
    }
}

/// Abierta directamente desde Descargas, macOS la ejecuta desde una carpeta temporal («AppTranslocation») y no
/// se puede poner a arrancar con el ordenador desde ahí. Se mira antes de nada: la que ya funcione, sigue.
#[cfg(target_os = "macos")]
pub fn must_move() -> bool {
    let temporary = std::env::current_exe().is_ok_and(|p| p.to_string_lossy().contains("/AppTranslocation/"));
    if temporary {
        dialog("Mueve «SDM» a la carpeta Aplicaciones y ábrelo desde ahí.\n\n(Así se puede abrir solo al encender el Mac.)");
    }
    temporary
}

pub fn ensure() -> Next {
    // En Mac no hay nada que copiar: lo que arranca con el ordenador es siempre la app de Aplicaciones.
    #[cfg(relevo)]
    {
        if let Ok(app) = crate::launcher::app_exe().and_then(|p| p.canonicalize()) {
            autostart(&app);
        }
        Next::Continue
    }
    #[cfg(not(relevo))]
    {
        let cur = match std::env::current_exe().and_then(|p| p.canonicalize()) {
            Ok(p) => p,
            Err(_) => return Next::Continue,
        };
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
        if let Err(e) = copy_app(&cur, &target) {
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

/// Copia la app a su sitio. Se escribe aparte y se cambia de golpe: nunca queda a medias. La copia anterior
/// puede tardar un momento en soltar su archivo al cerrarse (o tenerlo cogido el antivirus): se reintenta.
#[cfg(not(relevo))]
fn copy_app(from: &std::path::Path, to: &std::path::Path) -> std::io::Result<()> {
    let data = fs::read(from)?;
    let tmp = to.with_extension("instalar");
    let mut last = Ok(());
    for i in 0..20 {
        if i > 0 {
            std::thread::sleep(std::time::Duration::from_millis(250));
        }
        last = fs::write(&tmp, &data).and_then(|_| fs::rename(&tmp, to));
        if last.is_ok() {
            break;
        }
    }
    if last.is_err() {
        let _ = fs::remove_file(&tmp);
    }
    last
}

/// Que se abra sola al encender el ordenador.
fn autostart(exe: &std::path::Path) {
    #[cfg(windows)]
    {
        if let Err(e) = win::autostart(exe) {
            crate::log::line(&format!("No se pudo poner a arrancar con Windows: {}", e.message()));
        }
        // Acceso directo en el menú Inicio (con su icono), para abrirla de nuevo si se cierra con «Salir».
        if let Some(lnk) = win::start_menu_link().filter(|l| !l.exists()) {
            if let Err(e) = win::shortcut(exe, &lnk) {
                crate::log::line(&format!("No se pudo crear el acceso directo: {}", e.message()));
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
<key>ProcessType</key><string>Interactive</string>\n</dict></plist>\n",
            xml(&exe.display().to_string())
        );
        // Solo si cambia: macOS avisa de «elementos en segundo plano» cada vez que se toca.
        let file = dir.join("org.sdm.escritorio.plist");
        if fs::read_to_string(&file).ok().as_deref() != Some(plist.as_str()) {
            let _ = fs::write(file, plist);
        }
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

/// GNOME con Wayland no deja saber qué ventana tienes delante, ni poner una delante: se instala (y activa)
/// una extensión mínima que lo hace para SDM (perfiles automáticos y abrir cosas desde el móvil). GNOME solo
/// carga una extensión al entrar en la sesión: hace falta salir y volver a entrar al instalarla o cambiarla.
#[cfg(all(unix, not(target_os = "macos")))]
pub fn gnome_extension() {
    if !crate::system::is_gnome() {
        return;
    }
    let data = std::env::var_os("XDG_DATA_HOME").map(PathBuf::from).unwrap_or_else(|| home().join(".local/share"));
    let dir = data.join("gnome-shell/extensions").join(GNOME_UUID);
    let files: [(&str, &str); 2] = [("metadata.json", include_str!("../gnome/metadata.json")), ("extension.js", include_str!("../gnome/extension.js"))];
    let (first, mut new) = (!dir.exists(), false);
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
    let _ = tool("gnome-extensions").args(["enable", GNOME_UUID]).output();
    if let Ok(out) = tool("gsettings").args(["get", "org.gnome.shell", "enabled-extensions"]).output() {
        let cur = String::from_utf8_lossy(&out.stdout).trim().to_string();
        if out.status.success() && !cur.contains(GNOME_UUID) {
            let list = if cur.ends_with("[]") || cur.is_empty() {
                format!("['{GNOME_UUID}']")
            } else {
                format!("{}, '{GNOME_UUID}']", cur.trim_end_matches(']'))
            };
            let _ = tool("gsettings").args(["set", "org.gnome.shell", "enabled-extensions", &list]).output();
        }
    }
    if new {
        crate::log::line("Instalada la extensión de GNOME «SDM: app activa»");
        if std::env::var("XDG_SESSION_TYPE").is_ok_and(|v| v == "wayland") {
            let (title, text) = if first {
                ("SDM: falta un paso para los perfiles automáticos", "Cierra sesión y vuelve a entrar una vez: así Ubuntu deja a SDM saber qué app tienes delante.")
            } else {
                ("SDM: cierra sesión cuando te venga bien", "Al volver a entrar, lo que abras desde el móvil saldrá siempre delante de las demás ventanas.")
            };
            crate::tray::notify(title, text);
        }
    }
}

#[cfg(target_os = "macos")]
fn xml(s: &str) -> String {
    s.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;")
}

/// Quita la app y todo lo suyo. `quiet`: sin aviso al final.
pub fn uninstall(quiet: bool) {
    // Los sonidos copiados del móvil, el registro y las marcas. La carpeta, solo si no queda nada más dentro.
    let dir = data_dir();
    let clean = || {
        let _ = fs::remove_dir_all(dir.join("sonidos"));
        for f in ["sdm.log", "sdm.log.1", "bienvenida", "volumenes.json"] {
            let _ = fs::remove_file(dir.join(f));
        }
        let _ = fs::remove_dir(&dir);
    };
    #[cfg(windows)]
    {
        win::remove_autostart();
        if let Some(lnk) = win::start_menu_link() {
            let _ = fs::remove_file(lnk);
        }
        clean();
        if !quiet {
            message("SDM se ha desinstalado.");
        }
        // El propio .exe no se puede borrar mientras se ejecuta: cmd espera un poco y lo borra.
        use std::os::windows::process::CommandExt;
        let d = dir.display();
        let _ = crate::system::tool("cmd").current_dir(std::env::temp_dir()).raw_arg(format!("/D /C ping 127.0.0.1 -n 3 > nul & del /f /q \"{d}\\sdm-escritorio.*\" & rd \"{d}\"")).spawn();
    }
    #[cfg(target_os = "macos")]
    {
        let _ = fs::remove_file(home().join("Library/LaunchAgents/org.sdm.escritorio.plist"));
        let _ = fs::remove_dir_all(crate::launcher::versions());
        clean();
        if !quiet {
            dialog("SDM ya no se abrirá al encender el Mac. Puedes borrar la app de Aplicaciones.");
        }
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        let dir = std::env::var_os("XDG_CONFIG_HOME").map(PathBuf::from).unwrap_or_else(|| home().join(".config"));
        let _ = fs::remove_file(dir.join("autostart/sdm-escritorio.desktop"));
        let data = std::env::var_os("XDG_DATA_HOME").map(PathBuf::from).unwrap_or_else(|| home().join(".local/share"));
        let _ = fs::remove_file(data.join("applications/sdm-escritorio.desktop"));
        let _ = fs::remove_file(data.join("icons/hicolor/256x256/apps/sdm-escritorio.png"));
        let _ = tool("gnome-extensions").args(["disable", GNOME_UUID]).output();
        let _ = fs::remove_dir_all(data.join("gnome-shell/extensions").join(GNOME_UUID));
        if let Some(t) = installed_exe() {
            for x in ["old", "new", "instalar"] {
                let _ = fs::remove_file(t.with_extension(x));
            }
            let _ = fs::remove_file(t);
        }
        clean();
        if !quiet {
            let _ = tool("notify-send").args(["SDM", "SDM se ha desinstalado."]).spawn();
        }
    }
}

/// En Mac no hay «instalación»: la primera vez es cuando aún no existe esta marca.
#[cfg(target_os = "macos")]
pub fn first_time() -> bool {
    let mark = data_dir().join("bienvenida");
    let first = !mark.exists();
    if first {
        let _ = fs::create_dir_all(data_dir());
        let _ = fs::write(mark, "");
    }
    first
}

/// Aviso de bienvenida la primera vez (sin bloquear: la app sigue arrancando).
pub fn welcome() {
    #[cfg(target_os = "macos")]
    let text = "SDM ya está funcionando y se abrirá solo al encender el Mac. Lo tienes arriba a la derecha, en la barra de menús.\n\n\
Enchufa el móvil por el cable. Si el Mac pregunta si SDM puede buscar dispositivos en la red local, pulsa «Permitir»: es para hablar con el móvil.";
    #[cfg(not(target_os = "macos"))]
    let text = "SDM está funcionando en segundo plano y se abrirá solo al encender el ordenador. Lo tienes junto al reloj.\n\n\
Enchufa el móvil por el cable y el icono se pondrá en color.";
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
        let _ = tool("notify-send").args(["SDM", text]).spawn();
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

/// Han abierto la app otra vez, estando ya abierta: se recuerda dónde está.
#[cfg(relevo)]
pub fn opened_again() {
    crate::log::line("La han abierto otra vez: ya estaba funcionando");
    // Al encender el Mac, macOS vuelve a abrir lo que había abierto al apagarlo: eso no lo ha pedido nadie.
    // (Lo que arranca con el Mac lleva aquí el nombre de su LaunchAgent.)
    if std::env::var("XPC_SERVICE_NAME").is_ok_and(|v| v == "org.sdm.escritorio") && crate::launcher::up_time().as_secs() < 180 {
        return;
    }
    #[cfg(target_os = "macos")]
    dialog(if crate::link::is_connected() {
        "SDM ya está funcionando y conectado con el móvil. Lo tienes arriba a la derecha, en la barra de menús."
    } else if crate::link::permission::missing() {
        "SDM ya está funcionando, pero macOS no le deja hablar con el móvil. Arriba a la derecha, en «⚠️ SDM», pulsa «Dar permiso»."
    } else {
        "SDM ya está funcionando, esperando a que enchufes el móvil. Lo tienes arriba a la derecha, en la barra de menús."
    });
}

/// Aviso con un botón. No espera a que se pulse; si ya hay uno delante, no se pone otro encima.
#[cfg(target_os = "macos")]
fn dialog(text: &str) {
    static OPEN: std::sync::Mutex<Option<std::process::Child>> = std::sync::Mutex::new(None);
    let Ok(mut open) = OPEN.lock() else { return };
    if open.as_mut().is_some_and(|c| matches!(c.try_wait(), Ok(None))) {
        return;
    }
    let script = format!(
        "activate\ndisplay dialog \"{}\" with title \"SDM\" buttons {{\"OK\"}} default button \"OK\"",
        text.replace('\\', "\\\\").replace('"', "\\\"")
    );
    *open = tool("osascript").args(["-e", &script]).stdin(std::process::Stdio::null()).spawn().ok();
}

/// Arranque automático y acceso directo con las funciones de Windows (sin lanzar «reg» ni PowerShell).
#[cfg(windows)]
mod win {
    use std::path::{Path, PathBuf};
    use windows::core::{w, Interface, HSTRING, PCWSTR};
    use windows::Win32::System::Registry::{RegDeleteKeyValueW, RegSetKeyValueW, HKEY_CURRENT_USER, REG_SZ};

    const RUN: PCWSTR = w!("Software\\Microsoft\\Windows\\CurrentVersion\\Run");
    const NAME: PCWSTR = w!("SDM");

    pub fn autostart(exe: &Path) -> windows::core::Result<()> {
        let v: Vec<u16> = format!("\"{}\"", exe.display()).encode_utf16().chain([0]).collect();
        unsafe { RegSetKeyValueW(HKEY_CURRENT_USER, RUN, NAME, REG_SZ.0, Some(v.as_ptr() as *const _), (v.len() * 2) as u32).ok() }
    }

    pub fn remove_autostart() {
        let _ = unsafe { RegDeleteKeyValueW(HKEY_CURRENT_USER, RUN, NAME) };
    }

    pub fn start_menu_link() -> Option<PathBuf> {
        std::env::var_os("APPDATA").map(|a| PathBuf::from(a).join(r"Microsoft\Windows\Start Menu\Programs\SDM Escritorio.lnk"))
    }

    pub fn shortcut(exe: &Path, lnk: &Path) -> windows::core::Result<()> {
        use windows::Win32::System::Com::{CoCreateInstance, IPersistFile, CLSCTX_INPROC_SERVER};
        use windows::Win32::UI::Shell::{IShellLinkW, ShellLink};
        let _com = crate::system::Com::new();
        unsafe {
            let l: IShellLinkW = CoCreateInstance(&ShellLink, None, CLSCTX_INPROC_SERVER)?;
            l.SetPath(&HSTRING::from(exe))?;
            l.SetDescription(w!("SDM Escritorio"))?;
            l.cast::<IPersistFile>()?.Save(&HSTRING::from(lnk), true)
        }
    }
}
