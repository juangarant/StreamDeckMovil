//! ¿Es la misma aplicación? Una tecla creada en Ubuntu guarda «…/firefox.desktop», pero en Windows Firefox es
//! «308046B0AF4A39CB» y en Mac «/Applications/Firefox.app». Aquí se reconoce cuál es la que corresponde:
//!  1. por una lista de aplicaciones conocidas que se llaman distinto según el sistema o el idioma;
//!  2. por tener el mismo nombre, sin mirar mayúsculas, acentos ni espacios;
//!  3. por tener el mismo nombre quitando la versión («Blender 4.5» es «Blender»).
//!
//! Ante la duda, ninguna: es mejor decir «no está instalada» que abrir otra cosa.

use std::sync::OnceLock;

/// Aplicaciones conocidas: cada línea, una, con todos sus nombres (los que se ven, los técnicos y los de sus
/// procesos). Si en un ordenador hay varias de la misma línea, vale la que salga antes.
const FAMILIES: &[&[&str]] = &[
    // Navegadores
    &["firefox", "mozilla firefox", "firefox web browser", "navegador web firefox", "org.mozilla.firefox", "308046B0AF4A39CB", "firefox esr"],
    &["google chrome", "chrome", "google-chrome-stable", "com.google.chrome"],
    &["chromium", "chromium web browser", "navegador web chromium", "chromium-browser", "org.chromium.chromium"],
    &["microsoft edge", "msedge", "microsoft-edge-stable", "com.microsoft.edge"],
    &["brave", "brave browser", "brave web browser", "navegador web brave", "com.brave.browser"],
    &["opera", "opera browser", "navegador opera", "opera stable", "com.opera.opera"],
    &["vivaldi", "vivaldi-stable", "com.vivaldi.vivaldi"],
    &["zen", "zen browser", "app.zen_browser.zen"],
    // Directos, vídeo, música y sonido
    &["obs studio", "obs", "obs64", "obs32", "com.obsproject.studio"],
    &["streamlabs desktop", "streamlabs", "streamlabs obs"],
    &["spotify", "com.spotify.client", "spotifyab.spotifymusic", "spotifymusic"],
    &["vlc", "vlc media player", "reproductor multimedia vlc", "reproductor de medios vlc", "org.videolan.vlc"],
    &["audacity", "org.audacityteam.audacity"],
    &["davinci resolve", "davinci resolve studio", "resolve", "com.blackmagicdesign.resolve"],
    &["handbrake", "ghb", "fr.handbrake.ghb"],
    &["stream deck", "elgato stream deck"],
    &["wave link", "elgato wave link"],
    &["camera hub", "elgato camera hub"],
    &["steelseries gg", "steelseriesggclient", "steelseriesgg"],
    &["logitech g hub", "lghub", "g hub"],
    // Hablar
    &["discord", "com.discordapp.discord", "com.squirrel.discord.discord"],
    &["telegram", "telegram desktop", "org.telegram.desktop", "telegramdesktop"],
    &["whatsapp", "whatsapp desktop", "whatsappdesktop", "whatsapp.root", "whatsapp for linux", "zapzap", "com.rtosta.zapzap", "whatsdesk"],
    &["signal", "signal desktop", "org.signal.signal"],
    &["slack", "com.slack.slack"],
    &["zoom", "zoom workplace", "zoom.us", "us.zoom.zoom", "zoom meetings"],
    &["microsoft teams", "teams", "ms-teams", "msteams", "teams for linux", "com.github.ismaelmartinez.teams_for_linux"],
    // Juegos
    &["steam", "com.valvesoftware.steam", "valve.steam.client", "steamwebhelper", "steam helper"],
    &["epic games launcher", "epicgameslauncher", "epic games"],
    &["minecraft launcher", "minecraft", "com.mojang.minecraft", "minecraftlauncher"],
    // Trabajo y creación
    &["visual studio code", "code", "vscode", "vs code", "com.visualstudio.code", "microsoft.visualstudiocode"],
    &["vscodium", "codium", "com.vscodium.codium"],
    &["sublime text", "sublime_text", "com.sublimetext.three"],
    &["intellij idea", "idea64", "idea", "jetbrains-idea", "intellij idea community edition", "intellij idea ultimate", "jetbrains-idea-ce"],
    &["pycharm", "pycharm64", "jetbrains-pycharm", "pycharm community edition", "pycharm professional edition", "jetbrains-pycharm-ce"],
    &["android studio", "studio64", "jetbrains-studio", "com.google.androidstudio"],
    &["figma", "figma linux"],
    &["gimp", "gnu image manipulation program", "programa de manipulación de imágenes de gnu", "org.gimp.gimp", "gimp 3", "gimp 2"],
    &["photoshop", "adobe photoshop"],
    &["illustrator", "adobe illustrator"],
    &["adobe premiere pro", "premiere pro", "adobe premiere", "premiere"],
    &["adobe after effects", "after effects", "afterfx"],
    &["adobe lightroom classic", "lightroom classic"],
    &["adobe lightroom", "lightroom"],
    &["adobe audition", "audition"],
    &["adobe acrobat", "acrobat", "adobe acrobat reader", "acrobat reader", "adobe reader", "adobe acrobat dc"],
    &["oracle virtualbox", "virtualbox", "oracle vm virtualbox", "oracle virtualbox manager", "org.virtualbox.virtualbox"],
    // Oficina. En Mac, LibreOffice es una sola aplicación: vale para todas sus partes.
    &["libreoffice", "libreoffice startcenter", "org.libreoffice.libreoffice", "soffice", "soffice.bin"],
    &["libreoffice writer", "org.libreoffice.libreoffice.writer", "libreoffice"],
    &["libreoffice calc", "org.libreoffice.libreoffice.calc", "libreoffice"],
    &["libreoffice impress", "org.libreoffice.libreoffice.impress", "libreoffice"],
    &["libreoffice draw", "org.libreoffice.libreoffice.draw", "libreoffice"],
    &["microsoft word", "word", "winword", "microsoft.office.winword.exe.15"],
    &["microsoft excel", "excel", "microsoft.office.excel.exe.15"],
    &["microsoft powerpoint", "powerpoint", "powerpnt", "microsoft.office.powerpnt.exe.15"],
    &["microsoft outlook", "outlook", "outlook new", "outlook classic", "olk", "outlookforwindows"],
    &["microsoft onenote", "onenote"],
    &["thunderbird", "mozilla thunderbird", "thunderbird mail", "thunderbird email", "correo thunderbird", "correo electrónico thunderbird", "org.mozilla.thunderbird"],
    // Las de cada sistema que hacen lo mismo
    &[
        "explorador de archivos", "file explorer", "windows explorer", "microsoft.windows.explorer", "explorer", "finder", "archivos", "files",
        "org.gnome.nautilus", "nautilus", "org.kde.dolphin", "nemo", "thunar", "caja", "pcmanfm", "pcmanfm-qt", "com.system76.cosmicfiles",
    ],
    &[
        "windows terminal", "windowsterminal", "microsoft.windowsterminal", "terminal", "org.gnome.ptyxis", "ptyxis", "org.gnome.terminal", "gnome-terminal",
        "gnome-terminal-server", "org.gnome.console", "kgx", "org.kde.konsole", "konsole", "xfce4-terminal", "símbolo del sistema", "command prompt", "cmd",
    ],
    &["calculadora", "calculator", "org.gnome.calculator", "gnome-calculator", "org.kde.kcalc", "kcalc", "windowscalculator", "calculatorapp", "win32calc"],
    &[
        "configuración", "ajustes", "settings", "ajustes del sistema", "preferencias del sistema", "system settings", "system preferences", "org.gnome.settings",
        "gnome-control-center", "org.kde.systemsettings", "systemsettings", "windows.immersivecontrolpanel",
    ],
    &[
        "bloc de notas", "notepad", "microsoft.windowsnotepad", "windowsnotepad", "textedit", "editor de texto", "editor de textos", "text editor", "org.gnome.texteditor",
        "gnome-text-editor", "org.gnome.gedit", "gedit", "org.kde.kwrite", "org.xfce.mousepad", "mousepad", "xed",
    ],
    &[
        "administrador de tareas", "task manager", "taskmgr", "monitor de actividad", "activity monitor", "monitor del sistema", "system monitor",
        "org.gnome.systemmonitor", "gnome-system-monitor", "net.nokyan.resources", "org.kde.plasma-systemmonitor",
    ],
    &[
        "microsoft store", "windowsstore", "microsoft.windowsstore", "app store", "centro de aplicaciones", "app center", "snap-store", "software de ubuntu", "ubuntu software",
        "org.gnome.software", "org.kde.discover",
    ],
    &[
        "recortes", "herramienta recortes", "snipping tool", "snippingtool", "screensketch", "microsoft.screensketch", "captura de pantalla", "screenshot",
        "org.gnome.screenshot", "org.kde.spectacle",
    ],
    &["fotos", "photos", "windows.photos", "microsoft.windows.photos", "org.gnome.photos", "shotwell", "org.gnome.shotwell"],
    &["cámara", "camera", "windowscamera", "microsoft.windowscamera", "photo booth", "org.gnome.snapshot", "org.gnome.cheese", "cheese"],
    &["calendario", "calendar", "microsoft.windowslive.calendar", "org.gnome.calendar"],
    &["reloj", "clock", "relojes", "clocks", "windowsalarms", "microsoft.windowsalarms", "alarmas y reloj", "org.gnome.clocks"],
    &["el tiempo", "tiempo", "weather", "msn el tiempo", "msn weather", "bingweather", "microsoft.bingweather", "meteorología", "org.gnome.weather"],
    &["mapas", "maps", "windowsmaps", "microsoft.windowsmaps", "org.gnome.maps"],
];

/// Un nombre sin mayúsculas, acentos, espacios ni signos: «Cámara» → «camara», «Notepad++» → «notepadplusplus».
fn squash(s: &str) -> String {
    let mut out = String::with_capacity(s.len());
    for c in s.chars().flat_map(char::to_lowercase) {
        match c {
            'á' | 'à' | 'â' | 'ä' | 'ã' | 'å' => out.push('a'),
            'é' | 'è' | 'ê' | 'ë' => out.push('e'),
            'í' | 'ì' | 'î' | 'ï' => out.push('i'),
            'ó' | 'ò' | 'ô' | 'ö' | 'õ' => out.push('o'),
            'ú' | 'ù' | 'û' | 'ü' => out.push('u'),
            'ñ' => out.push('n'),
            'ç' => out.push('c'),
            '+' => out.push_str("plus"),
            '\u{300}'..='\u{36f}' => {} // macOS escribe los acentos por separado
            c if c.is_alphanumeric() => out.push(c),
            _ => {}
        }
    }
    out
}

/// El nombre sin lo que cambia de una versión a otra: «Blender 4.5», «Adobe Photoshop 2026», «OBS Studio (64bit)».
/// Un número suelto se queda: «Left 4 Dead 2» no es «Left 4 Dead».
fn plain(name: &str) -> String {
    let words: Vec<String> = name.to_lowercase().split(|c: char| c.is_whitespace() || "()[]_-,:".contains(c)).filter(|w| !w.is_empty()).map(str::to_string).collect();
    let version = |w: &str| {
        let n = w.strip_prefix('v').unwrap_or(w);
        let digits = n.chars().all(|c| c.is_ascii_digit() || c == '.');
        (digits && n.contains('.') && n.len() > 1) || (digits && n.len() == 4 && n.starts_with("20"))
    };
    let mut out = String::new();
    for (i, w) in words.iter().enumerate() {
        let bits = |x: Option<&String>| x.is_some_and(|x| x == "bit" || x == "bits");
        let arch = ["x64", "x86", "arm64", "64bit", "32bit", "bit", "bits"].contains(&w.as_str()) || ((w == "64" || w == "32") && bits(words.get(i + 1)));
        let extra = ["desktop", "app", "launcher", "browser"].contains(&w.as_str()) && i > 0;
        if !version(w) && !arch && !extra {
            out.push_str(&squash(w));
        }
    }
    out
}

/// Palabras de los identificadores que no dicen de qué aplicación son.
const JUNK: &[&str] = &[
    "app", "desktop", "client", "studio", "main", "launcher", "default", "application", "browser", "player", "editor", "viewer", "stable", "exe", "com", "org", "net", "io",
    "github", "gitlab", "microsoft", "windows", "gnome", "kde",
];

/// Lo que identifica a una aplicación, sacado de su identificador y de su nombre.
#[derive(Clone, Debug, Default)]
pub struct Who {
    keys: Vec<String>,
    plain: Vec<String>,
    family: Option<usize>,
}

pub fn who(id: &str, name: &str) -> Who {
    let mut w = Who::default();
    let id = id.trim();
    let mut texts: Vec<&str> = Vec::new(); // identificadores enteros
    if let Some(p) = id.strip_suffix(".desktop") {
        let stem = p.rsplit('/').next().unwrap_or(p);
        texts.push(stem);
        // Snap: «paquete_aplicación».
        if let Some((pack, app)) = stem.split_once('_') {
            texts.push(app);
            texts.push(pack);
        }
    } else if let Some(p) = id.strip_suffix(".app") {
        texts.push(p.rsplit('/').next().unwrap_or(p));
    } else if id.contains('\\') || id.to_ascii_lowercase().ends_with(".exe") {
        let file = id.rsplit('\\').next().unwrap_or(id);
        texts.push(if file.to_ascii_lowercase().ends_with(".exe") { &file[..file.len() - 4] } else { file });
    } else if let Some((pack, app)) = id.split_once('!') {
        // Microsoft Store: «Fabricante.Nombre_firma!Aplicación».
        if !JUNK.contains(&app.to_lowercase().as_str()) {
            texts.push(app);
        }
        texts.push(pack.split('_').next().unwrap_or(pack));
    } else if !id.contains('/') {
        texts.push(id);
    }
    let add = |v: &mut Vec<String>, s: String| {
        if s.len() > 1 && !v.contains(&s) {
            v.push(s);
        }
    };
    for t in &texts {
        add(&mut w.keys, squash(t));
    }
    add(&mut w.keys, squash(name));
    for t in &texts {
        // «org.mozilla.firefox» → «firefox»; «org.telegram.desktop» → «telegram».
        if t.contains('.') && !t.contains(' ') {
            if let Some(p) = t.rsplit('.').find(|p| p.len() > 1 && !p.chars().all(|c| c.is_ascii_digit()) && !JUNK.contains(&p.to_lowercase().as_str())) {
                add(&mut w.keys, squash(p));
            }
        }
    }
    add(&mut w.plain, plain(name));
    for t in &texts {
        add(&mut w.plain, plain(t));
    }
    w.family = w.keys.iter().chain(&w.plain).find_map(|k| families().iter().position(|f| f.contains(k)));
    w
}

fn families() -> &'static Vec<Vec<String>> {
    static F: OnceLock<Vec<Vec<String>>> = OnceLock::new();
    F.get_or_init(|| FAMILIES.iter().map(|f| f.iter().map(|a| squash(a)).collect()).collect())
}

fn share(a: &[String], b: &[String]) -> bool {
    a.iter().any(|x| b.contains(x))
}

/// Posición, entre las de este ordenador, de la aplicación que corresponde a `want`.
pub fn find<'a>(want: &Who, apps: impl Iterator<Item = &'a Who> + Clone) -> Option<usize> {
    if let Some(f) = want.family {
        let names = &families()[f];
        let rank = |a: &Who| names.iter().position(|n| a.keys.contains(n) || a.plain.contains(n));
        return apps.enumerate().filter_map(|(i, a)| rank(a).map(|r| (r, i))).min().map(|(_, i)| i);
    }
    // Una aplicación conocida nunca es «la misma» que otra desconocida que se llame igual.
    apps.clone().position(|a| a.family.is_none() && share(&want.keys, &a.keys)).or_else(|| apps.clone().position(|a| a.family.is_none() && share(&want.plain, &a.plain)))
}

/// Para los perfiles automáticos: ¿la app que está delante es la que se apuntó, quizá en otro ordenador?
pub fn same(a: &Who, b: &Who) -> bool {
    match (a.family, b.family) {
        (Some(x), Some(y)) => x == y,
        (None, None) => share(&a.keys, &b.keys) || share(&a.plain, &b.plain),
        _ => false,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const LINUX: &[(&str, &str)] = &[
        ("/var/lib/snapd/desktop/applications/firefox_firefox.desktop", "Navegador web Firefox"),
        ("/usr/share/applications/google-chrome.desktop", "Google Chrome"),
        ("/var/lib/snapd/desktop/applications/code_code.desktop", "Visual Studio Code"),
        ("/var/lib/snapd/desktop/applications/mqtt-explorer_mqtt-explorer.desktop", "MQTT Explorer"),
        ("/var/lib/flatpak/exports/share/applications/com.obsproject.Studio.desktop", "OBS Studio"),
        ("/var/lib/snapd/desktop/applications/spotify_spotify.desktop", "Spotify"),
        ("/var/lib/flatpak/exports/share/applications/com.discordapp.Discord.desktop", "Discord"),
        ("/usr/share/applications/org.telegram.desktop.desktop", "Telegram"),
        ("/usr/share/applications/steam.desktop", "Steam"),
        ("/usr/share/applications/org.gnome.Nautilus.desktop", "Archivos"),
        ("/usr/share/applications/org.gnome.Ptyxis.desktop", "Terminal"),
        ("/usr/share/applications/org.gnome.Console.desktop", "Consola"),
        ("/usr/share/applications/org.gnome.Calculator.desktop", "Calculadora"),
        ("/usr/share/applications/org.gnome.Settings.desktop", "Configuración"),
        ("/usr/share/applications/org.gnome.TextEditor.desktop", "Editor de texto"),
        ("/usr/share/applications/org.gnome.SystemMonitor.desktop", "Monitor del sistema"),
        ("/var/lib/snapd/desktop/applications/snap-store_snap-store.desktop", "Centro de aplicaciones"),
        ("/usr/share/applications/libreoffice-writer.desktop", "LibreOffice Writer"),
        ("/usr/share/applications/vlc.desktop", "Reproductor multimedia VLC"),
        ("/usr/share/applications/org.gnome.Characters.desktop", "Caracteres"),
        ("/usr/share/applications/gimp.desktop", "Editor de imágenes GIMP"),
        ("/usr/share/applications/org.kde.dolphin.desktop", "Dolphin"),
        ("/home/yo/.local/share/applications/blender.desktop", "Blender"),
        ("/home/yo/.local/share/applications/Left 4 Dead 2.desktop", "Left 4 Dead 2"),
        ("/usr/share/applications/org.gnome.Evolution.desktop", "Evolution"),
    ];
    const WINDOWS: &[(&str, &str)] = &[
        ("308046B0AF4A39CB;PrivateBrowsingAUMID", "Navegación privada de Firefox"),
        ("308046B0AF4A39CB", "Firefox"),
        ("Chrome", "Google Chrome"),
        ("MSEdge", "Microsoft Edge"),
        ("Microsoft.VisualStudioCode", "Visual Studio Code"),
        ("VisualStudio.f04b1a2c", "Visual Studio 2022"),
        ("com.squirrel.Discord.Discord", "Discord"),
        ("SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify", "Spotify"),
        (r"{6D809377-6AF0-444B-8957-A3773F02200E}\obs-studio\bin\64bit\obs64.exe", "OBS Studio"),
        ("org.electron.mqtt-explorer", "MQTT Explorer"),
        ("Telegram.TelegramDesktop", "Telegram Desktop"),
        (r"{7C5A40EF-A0FB-4BFC-874A-C0F2E0B9FA8E}\Steam\steam.exe", "Steam"),
        ("Microsoft.Windows.Explorer", "Explorador de archivos"),
        (r"{1AC14E77-02E7-4E5D-B744-2EB1AE5198B7}\cmd.exe", "Símbolo del sistema"),
        ("Microsoft.WindowsTerminal_8wekyb3d8bbwe!App", "Terminal"),
        (r"{1AC14E77-02E7-4E5D-B744-2EB1AE5198B7}\WindowsPowerShell\v1.0\powershell.exe", "Windows PowerShell"),
        ("Microsoft.WindowsCalculator_8wekyb3d8bbwe!App", "Calculadora"),
        ("windows.immersivecontrolpanel_cw5n1h2txyewy!microsoft.windows.immersivecontrolpanel", "Configuración"),
        ("Microsoft.WindowsNotepad_8wekyb3d8bbwe!App", "Bloc de notas"),
        (r"{6D809377-6AF0-444B-8957-A3773F02200E}\Notepad++\notepad++.exe", "Notepad++"),
        ("Microsoft.AutoGenerated.{BD3F924E-55FB-A1BA-9DE6-B50F9F2460AC}", "Administrador de tareas"),
        ("Microsoft.WindowsStore_8wekyb3d8bbwe!App", "Microsoft Store"),
        (r"{6D809377-6AF0-444B-8957-A3773F02200E}\VideoLAN\VLC\vlc.exe", "VLC media player"),
        ("{6D809377-6AF0-444B-8957-A3773F02200E}\\LibreOffice\\program\\swriter.exe", "LibreOffice Writer"),
        ("gimp.GimpApplication", "GIMP 3.0.4"),
        (r"{6D809377-6AF0-444B-8957-A3773F02200E}\Dolphin\Dolphin.exe", "Dolphin"),
        ("BlenderFoundation.Blender", "Blender 4.5"),
        ("Valve.Left4Dead", "Left 4 Dead"),
    ];
    const MAC: &[(&str, &str)] = &[
        ("/Applications/Firefox.app", "Firefox"),
        ("/Applications/Google Chrome.app", "Google Chrome"),
        ("/Applications/Visual Studio Code.app", "Visual Studio Code"),
        ("/Applications/OBS.app", "OBS"),
        ("/Applications/Spotify.app", "Spotify"),
        ("/Applications/Discord.app", "Discord"),
        ("/Applications/Telegram.app", "Telegram"),
        ("/Applications/Steam.app", "Steam"),
        ("/Applications/MQTT Explorer.app", "MQTT Explorer"),
        ("/System/Library/CoreServices/Finder.app", "Finder"),
        ("/System/Applications/Utilities/Console.app", "Consola"),
        ("/System/Applications/Utilities/Terminal.app", "Terminal"),
        ("/System/Applications/Calculator.app", "Calculadora"),
        ("/System/Applications/System Settings.app", "Ajustes del Sistema"),
        ("/System/Applications/TextEdit.app", "Editor de Texto"),
        ("/System/Applications/Utilities/Script Editor.app", "Editor de Scripts"),
        ("/System/Applications/Utilities/Activity Monitor.app", "Monitor de Actividad"),
        ("/System/Applications/App Store.app", "App Store"),
        ("/Applications/VLC.app", "VLC"),
        ("/Applications/LibreOffice.app", "LibreOffice"),
        ("/Applications/GIMP.app", "GIMP"),
        ("/Applications/Blender.app", "Blender"),
        ("/Applications/Adobe Photoshop 2026/Adobe Photoshop 2026.app", "Adobe Photoshop 2026"),
        ("/Applications/\u{200e}WhatsApp.app", "\u{200e}WhatsApp"),
    ];

    fn go(name: &str, from: &[(&str, &str)], to: &[(&str, &str)]) -> Option<String> {
        let (id, name) = from.iter().find(|a| a.1 == name).unwrap_or_else(|| panic!("no está «{name}» en la prueba"));
        let list: Vec<Who> = to.iter().map(|a| who(a.0, a.1)).collect();
        let by_name = find(&who(id, name), list.iter()).map(|i| to[i].1.to_string());
        // Un móvil sin actualizar no manda el nombre: con el identificador suele bastar, y nunca sale otra distinta.
        let by_id = find(&who(id, ""), list.iter()).map(|i| to[i].1.to_string());
        assert!(by_id.is_none() || by_id == by_name, "«{name}»: con el nombre sale {by_name:?} y sin él {by_id:?}");
        by_name
    }

    #[test]
    fn de_linux_a_los_demas() {
        for (name, win, mac) in [
            ("Navegador web Firefox", "Firefox", "Firefox"),
            ("Google Chrome", "Google Chrome", "Google Chrome"),
            ("Visual Studio Code", "Visual Studio Code", "Visual Studio Code"),
            ("MQTT Explorer", "MQTT Explorer", "MQTT Explorer"),
            ("OBS Studio", "OBS Studio", "OBS"),
            ("Spotify", "Spotify", "Spotify"),
            ("Discord", "Discord", "Discord"),
            ("Telegram", "Telegram Desktop", "Telegram"),
            ("Steam", "Steam", "Steam"),
            ("Archivos", "Explorador de archivos", "Finder"),
            ("Dolphin", "Explorador de archivos", "Finder"),
            ("Terminal", "Terminal", "Terminal"),
            ("Consola", "Terminal", "Terminal"),
            ("Calculadora", "Calculadora", "Calculadora"),
            ("Configuración", "Configuración", "Ajustes del Sistema"),
            ("Editor de texto", "Bloc de notas", "Editor de Texto"),
            ("Monitor del sistema", "Administrador de tareas", "Monitor de Actividad"),
            ("Centro de aplicaciones", "Microsoft Store", "App Store"),
            ("LibreOffice Writer", "LibreOffice Writer", "LibreOffice"),
            ("Reproductor multimedia VLC", "VLC media player", "VLC"),
            ("Editor de imágenes GIMP", "GIMP 3.0.4", "GIMP"),
            ("Blender", "Blender 4.5", "Blender"),
        ] {
            assert_eq!(go(name, LINUX, WINDOWS).as_deref(), Some(win), "{name} en Windows");
            assert_eq!(go(name, LINUX, MAC).as_deref(), Some(mac), "{name} en Mac");
        }
    }

    #[test]
    fn de_los_demas_a_linux() {
        for (name, linux) in [
            ("Firefox", "Navegador web Firefox"),
            ("OBS Studio", "OBS Studio"),
            ("Explorador de archivos", "Archivos"),
            ("Símbolo del sistema", "Terminal"),
            ("Bloc de notas", "Editor de texto"),
            ("Telegram Desktop", "Telegram"),
            ("GIMP 3.0.4", "Editor de imágenes GIMP"),
            ("Blender 4.5", "Blender"),
        ] {
            assert_eq!(go(name, WINDOWS, LINUX).as_deref(), Some(linux), "{name}");
        }
        for (name, linux) in [("OBS", "OBS Studio"), ("Finder", "Archivos"), ("Terminal", "Terminal"), ("Ajustes del Sistema", "Configuración"), ("App Store", "Centro de aplicaciones")] {
            assert_eq!(go(name, MAC, LINUX).as_deref(), Some(linux), "{name}");
        }
        assert_eq!(go("Finder", MAC, WINDOWS).as_deref(), Some("Explorador de archivos"));
    }

    #[test]
    fn ante_la_duda_ninguna() {
        assert_eq!(go("Caracteres", LINUX, WINDOWS), None);
        assert_eq!(go("Evolution", LINUX, MAC), None);
        assert_eq!(go("Left 4 Dead 2", LINUX, WINDOWS), None, "un número suelto importa");
        assert_eq!(go("Visual Studio 2022", WINDOWS, LINUX), None, "no es Visual Studio Code");
        assert_eq!(go("Dolphin", WINDOWS, LINUX), None, "el emulador no es el explorador de KDE");
        assert_eq!(go("Consola", MAC, LINUX), None, "la «Consola» de Mac enseña registros, no es un terminal");
        assert_eq!(go("Editor de Scripts", MAC, LINUX), None);
        assert_eq!(go("Notepad++", WINDOWS, LINUX), None, "no es el bloc de notas");
        assert_eq!(go("Navegación privada de Firefox", WINDOWS, LINUX), None);
        let all: Vec<Who> = WINDOWS.iter().map(|a| who(a.0, a.1)).collect();
        for bad in ["", "/bin/sh", "..", "x", "/", ".app", ".desktop", "!", "_", r"\", ".exe", "...", "App"] {
            assert_eq!(find(&who(bad, ""), all.iter()), None, "{bad}");
        }
    }

    #[test]
    fn perfiles_de_otro_ordenador() {
        let is = |a: &str, id: &str, name: &str| same(&who(a, ""), &who(id, name));
        // Apuntado en Linux → lo que dicen Windows y Mac al usarla.
        for (saved, win, mac) in [
            ("firefox", "firefox", "Firefox"),
            ("com.obsproject.studio", "obs64", "OBS"),
            ("google-chrome", "chrome", "Google Chrome"),
            ("code", "code", "Code"),
            ("org.gnome.nautilus", "explorer", "Finder"),
            ("steam", "steamwebhelper", "Steam"),
            ("gimp-3.0", "gimp-3", "GIMP"),
            ("discord", "discord", "Discord"),
        ] {
            assert!(is(saved, win, win), "{saved} en Windows");
            assert!(is(saved, &mac.to_lowercase(), mac), "{saved} en Mac");
        }
        assert!(is("adobe premiere pro", "adobe premiere pro 2026", "Adobe Premiere Pro 2026"));
        assert!(!is("firefox", "chrome", "chrome"));
        assert!(!is("obs", "explorer", "explorer"));
        assert!(!is("juego", "juego 2", "Juego 2"));
        assert!(!is("", "", ""));
    }

    #[test]
    fn cada_nombre_en_un_solo_sitio() {
        let mut seen = std::collections::HashMap::new();
        for (i, f) in families().iter().enumerate() {
            for a in f.iter().filter(|a| *a != "libreoffice") {
                assert!(!a.is_empty());
                if let Some(o) = seen.insert(a.clone(), i) {
                    assert_eq!(o, i, "«{a}» está en dos líneas");
                }
            }
        }
    }
}
