//! Icono junto al reloj (Windows: área de notificación · Mac: barra de menús · Linux: StatusNotifier).
//! En color con el móvil conectado y en gris mientras espera. Menú: cómo está, abrir el editor del móvil
//! en el navegador, buscar actualizaciones, ver el registro y salir. Se dibuja con lo que trae cada sistema: sin GTK ni motor web.
//! Si el sistema no tiene dónde ponerlo (p. ej. Linux sin bandeja), la app sigue funcionando sin icono.

use std::time::Duration;

fn connected() -> bool {
    crate::link::is_connected()
}

// Abrir algo puede tardar: siempre en otro hilo, para que el menú nunca se quede parado.

fn open_editor() {
    std::thread::spawn(|| {
        if let Err(e) = crate::system::open_url(crate::editor::url()) {
            crate::log::line(&format!("Icono: no se pudo abrir el editor: {e}"));
        }
    });
}

fn open_log() {
    std::thread::spawn(|| crate::system::open_path(&crate::install::data_dir().join("sdm.log").display().to_string()));
}

/// Ha cambiado algo de lo que enseña el icono (el móvil o una actualización): que se redibuje.
/// Se puede llamar desde cualquier hilo. Sin esto habría que estar mirándolo cada segundo.
pub fn changed() {
    imp::wake();
}

/// Texto al pasar el ratón por el icono.
#[allow(dead_code)]
fn tip(on: bool) -> String {
    let base = if on { "SDM · móvil conectado" } else { "SDM · esperando al móvil" };
    if crate::update::available() > 0 { format!("{base} · hay una actualización") } else { base.into() }
}

/// Un aviso corto: una notificación en Windows y Linux, y un cartel que sale del icono en Mac.
pub fn notify(title: &str, text: &str) {
    crate::log::line(&format!("Aviso: {title}"));
    imp::note(title, text);
}

/// Han abierto la app a mano, y siempre está ya funcionando: enseña el editor o, si no hay móvil, dónde está.
pub fn show_up() {
    if connected() {
        return open_editor();
    }
    #[cfg(target_os = "macos")]
    let place = "arriba a la derecha, en la barra de menús";
    #[cfg(not(target_os = "macos"))]
    let place = "junto al reloj";
    notify("SDM ya está funcionando", &format!("Lo tienes {place}. Enchufa el móvil por el cable y se conectará solo."));
}

/// «SDM Escritorio, versión 64», para el menú.
fn version_text() -> String {
    match crate::update::build() {
        0 => format!("SDM Escritorio {}", crate::VERSION),
        b => format!("SDM Escritorio, versión {b}"),
    }
}

/// La primera línea del menú: cómo está.
fn status_text(on: bool) -> &'static str {
    if on { "Móvil conectado" } else { "Esperando al móvil…" }
}

/// Bloquea para siempre: o atiende el icono, o simplemente espera (la conexión va en su propio hilo).
pub fn run() -> ! {
    imp::run();
    loop {
        std::thread::sleep(Duration::from_secs(3600));
    }
}

/// Estado que se dibuja: 1 = gris, 2 = color; +2 si hay una actualización.
#[allow(dead_code)]
fn state() -> u8 {
    1 + connected() as u8 + if crate::update::available() > 0 { 2 } else { 0 }
}

/// Píxeles del icono con un punto naranja arriba a la derecha si hay una actualización.
#[allow(dead_code)]
fn icon_rgba(on: bool, upd: bool, size: u32) -> Vec<u8> {
    let mut px = pixels(on, size);
    if upd {
        let s = size as f32;
        let (cx, cy, r) = (s * 0.8, s * 0.2, s * 0.16);
        for y in 0..size {
            for x in 0..size {
                let d = ((x as f32 + 0.5 - cx).powi(2) + (y as f32 + 0.5 - cy).powi(2)).sqrt();
                let i = ((y * size + x) * 4) as usize;
                if d <= r {
                    px[i..i + 4].copy_from_slice(&[0xFF, 0x8A, 0x00, 0xFF]); // naranja
                } else if d <= r + s * 0.05 {
                    px[i..i + 4].copy_from_slice(&[0x16, 0x18, 0x1D, 0xFF]); // borde oscuro
                }
            }
        }
    }
    px
}

/// Píxeles RGBA del icono, en color o en gris. Los de 32 y 64 están dibujados; a otra medida, cada uno es la media de los que ocupa en el de 64.
#[allow(dead_code)]
fn pixels(on: bool, size: u32) -> Vec<u8> {
    let big: &[u8; 64 * 64 * 4] = if on { include_bytes!("../../assets/icono/bandeja-color-64.rgba") } else { include_bytes!("../../assets/icono/bandeja-gris-64.rgba") };
    match size {
        64 => return big.to_vec(),
        32 => return if on { include_bytes!("../../assets/icono/bandeja-color-32.rgba") } else { include_bytes!("../../assets/icono/bandeja-gris-32.rgba") }.to_vec(),
        _ => {}
    }
    let k = 64.0 / size as f32;
    let mut out = Vec::with_capacity((size * size * 4) as usize);
    for y in 0..size {
        for x in 0..size {
            let (x0, x1, y0, y1) = (x as f32 * k, (x + 1) as f32 * k, y as f32 * k, (y + 1) as f32 * k);
            let (mut sum, mut all) = ([0f32; 4], 0f32);
            for j in y0 as usize..(y1.ceil() as usize).min(64) {
                for i in x0 as usize..(x1.ceil() as usize).min(64) {
                    let part = (y1.min(j as f32 + 1.0) - y0.max(j as f32)) * (x1.min(i as f32 + 1.0) - x0.max(i as f32));
                    let p = &big[(j * 64 + i) * 4..][..4];
                    let a = p[3] as f32 * part;
                    for c in 0..3 {
                        sum[c] += p[c] as f32 * a;
                    }
                    sum[3] += a;
                    all += part;
                }
            }
            let a = sum[3].max(f32::MIN_POSITIVE);
            out.extend([sum[0] / a, sum[1] / a, sum[2] / a, sum[3] / all].map(|v| v.round() as u8));
        }
    }
    out
}

#[cfg(test)]
mod tests {
    #[test]
    fn icono_a_medida() {
        for on in [true, false] {
            let mean = |v: &[u8]| (0..4).map(|c| v.chunks(4).map(|p| p[c] as f32 * p[3] as f32 / 255.0).sum::<f32>() / (v.len() / 4) as f32).collect::<Vec<_>>();
            let big = mean(&super::pixels(on, 64));
            for size in [16, 20, 24, 28, 32, 40, 48, 96] {
                let v = super::pixels(on, size);
                assert_eq!(v.len() as u32, size * size * 4);
                assert!(mean(&v).iter().zip(&big).all(|(a, b)| (a - b).abs() < 6.0), "{size}: {:?} {big:?}", mean(&v));
                assert_ne!(super::icon_rgba(on, true, size), v, "con actualización lleva su punto");
            }
        }
    }
}

// ---------------------------------------------------------------- Windows

#[cfg(windows)]
mod imp {
    use std::sync::atomic::{AtomicIsize, AtomicU32, AtomicU8, Ordering};
    use windows::core::{w, HSTRING, PCSTR, PCWSTR};
    use windows::Win32::Foundation::{HWND, LPARAM, LRESULT, POINT, WPARAM};
    use windows::Win32::System::LibraryLoader::{GetModuleHandleW, GetProcAddress, LoadLibraryW};
    use windows::Win32::UI::Shell::{Shell_NotifyIconW, NIF_ICON, NIF_MESSAGE, NIF_TIP, NIM_ADD, NIM_DELETE, NIM_MODIFY, NOTIFYICONDATAW};
    use windows::Win32::UI::Accessibility::{SetWinEventHook, HWINEVENTHOOK};
    use windows::Win32::UI::WindowsAndMessaging::*;

    const WM_TRAY: u32 = WM_APP + 1;
    const WM_CHANGED: u32 = WM_APP + 2;
    const ID_EDITOR: usize = 1;
    const ID_LOG: usize = 2;
    const ID_QUIT: usize = 3;

    /// Iconos ya creados por estado (1..=4).
    static ICONS: [AtomicIsize; 5] = [const { AtomicIsize::new(0) }; 5];
    fn icon_for(st: u8) -> isize {
        let i = st as usize;
        let h = ICONS[i].load(Ordering::Relaxed);
        if h != 0 {
            return h;
        }
        // A su medida exacta (16 píxeles, 24 con la pantalla al 150 %…): si lo encoge Windows, sale borroso.
        let side = unsafe { GetSystemMetrics(SM_CXSMICON) };
        let h = make_icon(st.is_multiple_of(2), st > 2, side.clamp(16, 128) as u32);
        ICONS[i].store(h, Ordering::Relaxed);
        h
    }
    static TASKBAR_CREATED: AtomicU32 = AtomicU32::new(0);
    static HWND_TRAY: AtomicIsize = AtomicIsize::new(0);
    const ID_UPDATE: usize = 4;
    const ID_CHECK: usize = 5;

    /// Globo de aviso sobre el icono (Windows lo muestra como notificación), con el dibujo de SDM.
    pub fn note(title: &str, text: &str) {
        use windows::Win32::UI::Shell::{NIF_INFO, NIIF_LARGE_ICON, NIIF_USER};
        static LARGE: AtomicIsize = AtomicIsize::new(0);
        if LARGE.load(Ordering::Relaxed) == 0 {
            LARGE.store(make_icon(true, false, unsafe { GetSystemMetrics(SM_CXICON) }.clamp(32, 256) as u32), Ordering::Relaxed);
        }
        for _ in 0..20 {
            if HWND_TRAY.load(Ordering::Relaxed) != 0 { break; }
            std::thread::sleep(std::time::Duration::from_millis(500));
        }
        let h = HWND_TRAY.load(Ordering::Relaxed);
        if h == 0 { return; }
        let mut nid = NOTIFYICONDATAW {
            cbSize: std::mem::size_of::<NOTIFYICONDATAW>() as u32,
            hWnd: HWND(h as _),
            uID: 1,
            uFlags: NIF_INFO,
            dwInfoFlags: NIIF_USER | NIIF_LARGE_ICON,
            hBalloonIcon: HICON(LARGE.load(Ordering::Relaxed) as _),
            ..Default::default()
        };
        let t: Vec<u16> = title.encode_utf16().take(63).collect();
        let x: Vec<u16> = text.encode_utf16().take(255).collect();
        nid.szInfoTitle[..t.len()].copy_from_slice(&t);
        nid.szInfo[..x.len()].copy_from_slice(&x);
        unsafe { let _ = Shell_NotifyIconW(NIM_MODIFY, &nid); }
    }
    /// 0 = aún no dibujado, 1 = gris, 2 = color.
    static SHOWN: AtomicU8 = AtomicU8::new(0);

    /// Icono a partir de los píxeles RGBA (Windows los quiere en BGRA).
    fn make_icon(on: bool, upd: bool, side: u32) -> isize {
        let mut bgra = super::icon_rgba(on, upd, side);
        for p in bgra.chunks_exact_mut(4) {
            p.swap(0, 2);
        }
        let and_mask = vec![0u8; (side.div_ceil(16) * 2 * side) as usize];
        unsafe { CreateIcon(None, side as i32, side as i32, 1, 32, and_mask.as_ptr(), bgra.as_ptr()).map(|h| h.0 as isize).unwrap_or(0) }
    }

    fn notify(hwnd: HWND, action: windows::Win32::UI::Shell::NOTIFY_ICON_MESSAGE) -> bool {
        let st = super::state();
        let on = st.is_multiple_of(2);
        let mut nid = NOTIFYICONDATAW {
            cbSize: std::mem::size_of::<NOTIFYICONDATAW>() as u32,
            hWnd: hwnd,
            uID: 1,
            uFlags: NIF_ICON | NIF_MESSAGE | NIF_TIP,
            uCallbackMessage: WM_TRAY,
            hIcon: HICON(icon_for(st) as _),
            ..Default::default()
        };
        let tip: Vec<u16> = super::tip(on).encode_utf16().take(127).collect();
        nid.szTip[..tip.len()].copy_from_slice(&tip);
        let ok = unsafe { Shell_NotifyIconW(action, &nid) }.as_bool();
        if ok {
            SHOWN.store(st, Ordering::Relaxed);
        }
        ok
    }

    const RETRY: usize = 1;
    /// Pone el icono o lo cambia. Al encender el ordenador, Windows puede estar demasiado ocupado para
    /// atenderlo: se vuelve a intentar cada 2 segundos hasta que salga.
    fn show(hwnd: HWND) {
        let ok = notify(hwnd, NIM_MODIFY) || notify(hwnd, NIM_ADD);
        unsafe {
            if ok {
                let _ = KillTimer(Some(hwnd), RETRY);
            } else {
                SetTimer(Some(hwnd), RETRY, 2000, None);
            }
        }
    }

    /// El menú, claro u oscuro como la barra de tareas. Windows lo pinta siempre claro si no se le pide otra cosa: se hace con las
    /// funciones 135 (qué modo) y 136 (volver a pintarlos) de «uxtheme», las que usan sus propios programas desde Windows 10 (1903).
    fn follow_theme() {
        use windows::Win32::System::Registry::{RegGetValueW, HKEY_CURRENT_USER, RRF_RT_REG_DWORD};
        use windows::Win32::System::SystemInformation::{GetVersionExW, OSVERSIONINFOW};
        unsafe {
            let mut v = OSVERSIONINFOW { dwOSVersionInfoSize: std::mem::size_of::<OSVERSIONINFOW>() as u32, ..Default::default() };
            if GetVersionExW(&mut v).is_err() || v.dwBuildNumber < 18362 {
                return;
            }
            let (mut light, mut size) = (1u32, 4u32);
            let key = w!("Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize");
            let _ = RegGetValueW(HKEY_CURRENT_USER, key, w!("SystemUsesLightTheme"), RRF_RT_REG_DWORD, None, Some(&mut light as *mut u32 as _), Some(&mut size));
            let Ok(lib) = LoadLibraryW(w!("uxtheme.dll")) else { return };
            let (Some(mode), Some(repaint)) = (GetProcAddress(lib, PCSTR(135 as _)), GetProcAddress(lib, PCSTR(136 as _))) else { return };
            let mode: unsafe extern "system" fn(i32) -> i32 = std::mem::transmute(mode);
            let repaint: unsafe extern "system" fn() = std::mem::transmute(repaint);
            mode(if light == 0 { 2 } else { 3 }); // 2: siempre oscuro; 3: siempre claro
            repaint();
        }
    }

    fn menu(hwnd: HWND) {
        let on = super::connected();
        follow_theme();
        unsafe {
            let Ok(m) = CreatePopupMenu() else { return };
            let _ = AppendMenuW(m, MF_STRING | MF_GRAYED, 0, &HSTRING::from(super::status_text(on)));
            let _ = AppendMenuW(m, if on { MF_STRING } else { MF_STRING | MF_GRAYED }, ID_EDITOR, w!("Abrir el editor"));
            let _ = AppendMenuW(m, MF_SEPARATOR, 0, PCWSTR::null());
            if crate::update::available() > 0 {
                let _ = AppendMenuW(m, MF_STRING, ID_UPDATE, w!("Actualizar ahora"));
            } else {
                let _ = AppendMenuW(m, MF_STRING, ID_CHECK, w!("Buscar actualizaciones"));
            }
            let _ = AppendMenuW(m, MF_STRING, ID_LOG, w!("Ver el registro"));
            let _ = AppendMenuW(m, MF_SEPARATOR, 0, PCWSTR::null());
            let _ = AppendMenuW(m, MF_STRING | MF_GRAYED, 0, &HSTRING::from(super::version_text()));
            let _ = AppendMenuW(m, MF_STRING, ID_QUIT, w!("Salir de SDM"));
            let mut pt = POINT::default();
            let _ = GetCursorPos(&mut pt);
            // Sin esto el menú no se cierra al hacer clic fuera.
            let _ = SetForegroundWindow(hwnd);
            let cmd = TrackPopupMenu(m, TPM_RIGHTBUTTON | TPM_RETURNCMD | TPM_NONOTIFY, pt.x, pt.y, None, hwnd, None);
            let _ = DestroyMenu(m);
            match cmd.0 as usize {
                ID_EDITOR => super::open_editor(),
                ID_LOG => super::open_log(),
                ID_UPDATE => crate::update::apply_now(),
                ID_CHECK => crate::update::check_now(),
                ID_QUIT => {
                    notify(hwnd, NIM_DELETE);
                    crate::log::line("Cerrada desde el icono");
                    crate::quit(0);
                }
                _ => {}
            }
        }
    }

    unsafe extern "system" fn wnd_proc(hwnd: HWND, msg: u32, wp: WPARAM, lp: LPARAM) -> LRESULT {
        if msg == WM_TRAY {
            match (lp.0 as u32) & 0xFFFF {
                WM_LBUTTONUP => {
                    if super::connected() {
                        super::open_editor();
                    } else {
                        menu(hwnd);
                    }
                }
                WM_RBUTTONUP | WM_CONTEXTMENU => menu(hwnd),
                _ => {}
            }
            return LRESULT(0);
        }
        if msg == WM_POWERBROADCAST && wp.0 as u32 == PBT_APMRESUMEAUTOMATIC {
            crate::link::woke_up();
            return LRESULT(1);
        }
        if msg == WM_CHANGED {
            if SHOWN.load(Ordering::Relaxed) != super::state() {
                show(hwnd);
            }
            return LRESULT(0);
        }
        if msg == WM_TIMER && wp.0 == RETRY {
            show(hwnd);
            return LRESULT(0);
        }
        if msg == WM_TIMER && wp.0 == LOOK {
            look(GetForegroundWindow(), LEFT.load(Ordering::Relaxed).saturating_sub(1));
            return LRESULT(0);
        }
        let tc = TASKBAR_CREATED.load(Ordering::Relaxed);
        if tc != 0 && msg == tc {
            show(hwnd); // el Explorador se ha reiniciado: el icono hay que ponerlo de nuevo
            return LRESULT(0);
        }
        DefWindowProcW(hwnd, msg, wp, lp)
    }

    const LOOK: usize = 2;
    /// Veces que quedan por mirar qué app hay delante.
    static LEFT: AtomicU32 = AtomicU32::new(0);

    /// Mira de qué app es la ventana de delante. Las de la Tienda (Calculadora, Configuración…) salen dentro de un marco:
    /// Windows avisa cuando aparece el marco, aún vacío, y no vuelve a avisar cuando la app está dentro (alrededor de un
    /// segundo después). Mientras no se sepa cuál es, se mira otra vez cada cuarto de segundo.
    fn look(front: HWND, tries: u32) {
        let left = if crate::active::front(front) { 0 } else { tries };
        LEFT.store(left, Ordering::Relaxed);
        let tray = Some(HWND(HWND_TRAY.load(Ordering::Relaxed) as _));
        unsafe {
            if left > 0 {
                SetTimer(tray, LOOK, 250, None);
            } else {
                let _ = KillTimer(tray, LOOK);
            }
        }
    }

    unsafe extern "system" fn foreground(_: HWINEVENTHOOK, _: u32, window: HWND, _: i32, _: i32, _: u32, _: u32) {
        look(window, 60);
    }

    pub fn wake() {
        let h = HWND_TRAY.load(Ordering::Relaxed);
        if h != 0 {
            unsafe {
                let _ = PostMessageW(Some(HWND(h as _)), WM_CHANGED, WPARAM(0), LPARAM(0));
            }
        }
    }

    pub fn run() {
        unsafe {
            let Ok(hinst) = GetModuleHandleW(None) else { return };
            let class = w!("SDMBandeja");
            let wc = WNDCLASSW { lpfnWndProc: Some(wnd_proc), hInstance: hinst.into(), lpszClassName: class, ..Default::default() };
            RegisterClassW(&wc);
            let Ok(hwnd) = CreateWindowExW(WINDOW_EX_STYLE::default(), class, w!("SDM"), WS_OVERLAPPED, 0, 0, 0, 0, None, None, Some(hinst.into()), None) else {
                return;
            };
            TASKBAR_CREATED.store(RegisterWindowMessageW(w!("TaskbarCreated")), Ordering::Relaxed);
            HWND_TRAY.store(hwnd.0 as isize, Ordering::Relaxed);
            show(hwnd);
            // Windows avisa cada vez que cambia la ventana de delante (perfiles automáticos).
            let hook = SetWinEventHook(EVENT_SYSTEM_FOREGROUND, EVENT_SYSTEM_FOREGROUND, None, Some(foreground), 0, 0, WINEVENT_OUTOFCONTEXT | WINEVENT_SKIPOWNPROCESS);
            if hook.is_invalid() {
                crate::log::line("App activa: Windows no avisa de los cambios de ventana");
            }
            look(GetForegroundWindow(), 60);
            wake(); // por si el móvil se ha conectado mientras se creaba el icono
            let mut msg = MSG::default();
            while GetMessageW(&mut msg, None, 0, 0).as_bool() {
                let _ = TranslateMessage(&msg);
                DispatchMessageW(&msg);
            }
        }
    }
}

// ---------------------------------------------------------------- Mac

#[cfg(target_os = "macos")]
mod imp {
    use objc2::rc::Retained;
    use objc2::runtime::{AnyObject, NSObject, NSObjectProtocol, ProtocolObject};
    use objc2::{define_class, msg_send, sel, AnyThread, MainThreadMarker, MainThreadOnly};
    use objc2_app_kit::{
        NSApplication, NSApplicationActivationPolicy, NSApplicationDelegate, NSBitmapFormat, NSBitmapImageRep, NSColorSpace, NSDeviceRGBColorSpace,
        NSColor, NSFont, NSImage, NSMenu, NSMenuItem, NSPopover, NSPopoverBehavior, NSRunningApplication, NSStatusBar, NSStatusItem, NSTextField, NSVariableStatusItemLength, NSView, NSViewController,
        NSWorkspace, NSWorkspaceApplicationKey, NSWorkspaceDidActivateApplicationNotification, NSWorkspaceDidWakeNotification,
    };
    use objc2_foundation::{NSDistributedNotificationCenter, NSNotificationSuspensionBehavior, NSActivityOptions, NSNotification, NSPoint, NSProcessInfo, NSRect, NSRectEdge, NSSize, NSString};
    use std::cell::{Cell, RefCell};
    use std::ffi::c_void;
    use std::sync::atomic::{AtomicBool, Ordering};

    thread_local! {
        static ITEM: RefCell<Option<Retained<NSStatusItem>>> = const { RefCell::new(None) };
        static STATUS: RefCell<Option<Retained<NSMenuItem>>> = const { RefCell::new(None) };
        static SHOWN: Cell<Option<(bool, bool, bool)>> = const { Cell::new(None) };
        static UPDATE: RefCell<Option<Retained<NSMenuItem>>> = const { RefCell::new(None) };
        static PERMISSION: RefCell<Option<Retained<NSMenuItem>>> = const { RefCell::new(None) };
        /// El cartel que está puesto, y cuántos van: el reloj de uno no puede quitar el siguiente.
        static NOTE: RefCell<Option<Retained<NSPopover>>> = const { RefCell::new(None) };
        static NOTES: Cell<usize> = const { Cell::new(0) };
    }

    define_class!(
        // Recibe los clics del menú y los avisos de macOS.
        #[unsafe(super(NSObject))]
        #[thread_kind = MainThreadOnly]
        #[name = "SDMBandeja"]
        struct Bandeja;

        impl Bandeja {
            #[unsafe(method(abrirEditor:))]
            fn abrir_editor(&self, _sender: Option<&AnyObject>) {
                super::open_editor();
            }
            #[unsafe(method(verRegistro:))]
            fn ver_registro(&self, _sender: Option<&AnyObject>) {
                super::open_log();
            }
            #[unsafe(method(buscar:))]
            fn buscar(&self, _sender: Option<&AnyObject>) {
                crate::update::check_now();
            }
            #[unsafe(method(actualizar:))]
            fn actualizar(&self, _sender: Option<&AnyObject>) {
                crate::update::apply_now();
            }
            #[unsafe(method(permiso:))]
            fn permiso(&self, _sender: Option<&AnyObject>) {
                crate::link::permission::open_settings();
            }
            #[unsafe(method(salir:))]
            fn salir(&self, _sender: Option<&AnyObject>) {
                crate::log::line("Cerrada desde el icono");
                crate::quit(0);
            }
            #[unsafe(method(despierta:))]
            fn despierta(&self, _aviso: Option<&AnyObject>) {
                crate::link::woke_up();
            }
            #[unsafe(method(appActiva:))]
            fn app_activa(&self, aviso: &NSNotification) {
                let app = aviso.userInfo().and_then(|i| i.objectForKey(unsafe { NSWorkspaceApplicationKey }));
                if let Some(app) = app.and_then(|a| a.downcast::<NSRunningApplication>().ok()) {
                    crate::active::front(&app);
                }
            }
            #[unsafe(method(suena:))]
            fn suena(&self, aviso: &NSNotification) {
                let Some(info) = aviso.userInfo() else { return };
                let field = |k: &str| info.objectForKey(&NSString::from_str(k)).and_then(|v| v.downcast::<NSString>().ok()).map(|s| s.to_string()).unwrap_or_default();
                crate::media::heard(aviso.name().to_string().starts_with("com.spotify"), field);
            }
        }

        unsafe impl NSObjectProtocol for Bandeja {}

        unsafe impl NSApplicationDelegate for Bandeja {
            // Para macOS, el programa que trae la app y la app son lo mismo: el aviso puede llegar a cualquiera.
            #[unsafe(method(applicationShouldHandleReopen:hasVisibleWindows:))]
            fn otra_vez(&self, _app: &NSApplication, _ventanas: bool) -> bool {
                crate::install::opened_again();
                false
            }
        }
    );

    define_class!(
        // Lo de dentro de un cartel: al tocarlo, se quita.
        #[unsafe(super(NSView))]
        #[thread_kind = MainThreadOnly]
        #[name = "SDMCartel"]
        struct Cartel;

        impl Cartel {
            #[unsafe(method(hitTest:))]
            fn hit_test(&self, _donde: NSPoint) -> *const NSView {
                self as *const Self as _
            }
            #[unsafe(method(mouseDown:))]
            fn mouse_down(&self, _toque: Option<&AnyObject>) {
                close_note(NOTES.get() as _);
            }
        }
    );

    #[link(name = "System", kind = "dylib")]
    extern "C" {
        static _dispatch_main_q: c_void;
        fn dispatch_async_f(queue: *const c_void, context: *mut c_void, work: extern "C" fn(*mut c_void));
        fn dispatch_time(from: u64, nanoseconds: i64) -> u64;
        fn dispatch_after_f(when: u64, queue: *const c_void, context: *mut c_void, work: extern "C" fn(*mut c_void));
    }

    /// Un cartel que sale del icono de la barra de menús. Las notificaciones de macOS no sirven: una app sin firmar no las puede enviar, y las de
    /// «osascript» no salen si no se han activado antes para el Editor de Scripts.
    pub fn note(title: &str, text: &str) {
        for _ in 0..20 {
            if READY.load(Ordering::Acquire) { break; }
            std::thread::sleep(std::time::Duration::from_millis(500));
        }
        if READY.load(Ordering::Acquire) {
            let what = Box::into_raw(Box::new((title.to_string(), text.to_string())));
            unsafe { dispatch_async_f(std::ptr::addr_of!(_dispatch_main_q), what as _, show_note) };
        }
    }

    extern "C" fn show_note(what: *mut c_void) {
        let (title, text) = *unsafe { Box::from_raw(what as *mut (String, String)) };
        let (Some(mtm), Some(button)) = (MainThreadMarker::new(), MainThreadMarker::new().and_then(|m| ITEM.with(|i| i.borrow().as_ref().and_then(|i| i.button(m))))) else { return };
        close_note(NOTES.get() as _);
        let (top, body) = (NSTextField::labelWithString(&NSString::from_str(&title), mtm), NSTextField::wrappingLabelWithString(&NSString::from_str(&text), mtm));
        top.setFont(Some(&NSFont::boldSystemFontOfSize(13.0)));
        body.setFont(Some(&NSFont::systemFontOfSize(12.0)));
        body.setTextColor(Some(&NSColor::secondaryLabelColor()));
        let (a, b) = (top.sizeThatFits(NSSize::new(320.0, 1000.0)), body.sizeThatFits(NSSize::new(280.0, 1000.0)));
        let (w, pad) = (a.width.max(b.width).ceil(), 14.0);
        let all = NSRect::new(NSPoint::new(0.0, 0.0), NSSize::new(w + 2.0 * pad, a.height + 4.0 + b.height + 2.0 * pad));
        let view: Retained<Cartel> = unsafe { msg_send![Cartel::alloc(mtm), initWithFrame: all] };
        body.setFrame(NSRect::new(NSPoint::new(pad, pad), NSSize::new(w, b.height)));
        top.setFrame(NSRect::new(NSPoint::new(pad, pad + b.height + 4.0), NSSize::new(w, a.height)));
        view.addSubview(&top);
        view.addSubview(&body);
        let inside = NSViewController::new(mtm);
        inside.setView(&view);
        let pop = NSPopover::new(mtm);
        pop.setBehavior(NSPopoverBehavior::ApplicationDefined);
        pop.setContentViewController(Some(&inside));
        pop.setContentSize(all.size);
        pop.showRelativeToRect_ofView_preferredEdge(button.bounds(), &button, NSRectEdge::MinY);
        NOTE.with(|n| *n.borrow_mut() = Some(pop));
        let turn = NOTES.get() + 1;
        NOTES.set(turn);
        unsafe { dispatch_after_f(dispatch_time(0, 8_000_000_000), std::ptr::addr_of!(_dispatch_main_q), turn as _, close_note) };
    }

    /// Quita el cartel, si sigue siendo el número `turn`.
    extern "C" fn close_note(turn: *mut c_void) {
        if turn as usize == NOTES.get() {
            if let Some(p) = NOTE.with(|n| n.borrow_mut().take()) {
                p.close();
            }
        }
    }
    /// El icono ya existe (antes no hay nada que redibujar).
    static READY: AtomicBool = AtomicBool::new(false);

    extern "C" fn on_main(_: *mut c_void) {
        refresh();
    }

    /// El icono solo se puede tocar desde el hilo principal: se le encarga a él.
    pub fn wake() {
        if READY.load(Ordering::Acquire) {
            unsafe { dispatch_async_f(std::ptr::addr_of!(_dispatch_main_q), std::ptr::null_mut(), on_main) };
        }
    }

    /// El mismo icono que en Windows y Linux, a la medida de la barra de menús (18 puntos; en una pantalla Retina, 36 píxeles).
    fn image(on: bool, upd: bool) -> Option<Retained<NSImage>> {
        const PX: usize = 64;
        let rgba = super::icon_rgba(on, upd, PX as u32);
        let side = PX as isize;
        let rep = unsafe {
            NSBitmapImageRep::initWithBitmapDataPlanes_pixelsWide_pixelsHigh_bitsPerSample_samplesPerPixel_hasAlpha_isPlanar_colorSpaceName_bitmapFormat_bytesPerRow_bitsPerPixel(
                NSBitmapImageRep::alloc(), std::ptr::null_mut(), side, side, 8, 4, true, false, NSDeviceRGBColorSpace,
                NSBitmapFormat::AlphaNonpremultiplied, side * 4, 32,
            )
        }?;
        let to = rep.bitmapData();
        if to.is_null() {
            return None;
        }
        // Son suyos esos 64 × 64 píxeles de 4 bytes: los acaba de reservar.
        unsafe { std::ptr::copy_nonoverlapping(rgba.as_ptr(), to, rgba.len().min(PX * PX * 4)) };
        // Con sus colores exactos: sin decir cuáles son, en la pantalla de un Mac saldrían más chillones.
        let rep = rep.bitmapImageRepByRetaggingWithColorSpace(&NSColorSpace::sRGBColorSpace()).unwrap_or(rep);
        let img = NSImage::initWithSize(NSImage::alloc(), NSSize::new(18.0, 18.0));
        img.addRepresentation(&rep);
        Some(img)
    }

    /// Icono de la barra de menús: en color con el móvil conectado y en gris si no. Si falta el permiso, lo dice con letras.
    fn refresh() {
        let (on, update, blocked) = (super::connected(), crate::update::available() > 0, crate::link::permission::missing());
        if SHOWN.with(|s| s.replace(Some((on, update, blocked)))) == Some((on, update, blocked)) {
            return;
        }
        // Lo que solo hace falta a veces: actualizar y dar el permiso.
        for (item, show) in [(&UPDATE, update), (&PERMISSION, blocked)] {
            item.with(|i| {
                if let Some(it) = i.borrow().as_ref() {
                    it.setHidden(!show);
                }
            });
        }
        let Some(mtm) = MainThreadMarker::new() else { return };
        let tip = super::tip(on);
        ITEM.with(|i| {
            if let Some(item) = i.borrow().as_ref() {
                if let Some(button) = item.button(mtm) {
                    let img = if blocked { None } else { image(on, update) };
                    let tip = NSString::from_str(if blocked { "macOS no deja a SDM hablar con el móvil" } else { &tip });
                    if let Some(i) = &img {
                        i.setAccessibilityDescription(Some(&tip)); // lo que lee VoiceOver
                    }
                    let t = if img.is_some() { "" } else if blocked { "⚠️ SDM" } else { "SDM" };
                    button.setTitle(&NSString::from_str(t));
                    button.setImage(img.as_deref());
                    button.setToolTip(Some(&tip));
                }
            }
        });
        STATUS.with(|s| {
            if let Some(st) = s.borrow().as_ref() {
                let t = if blocked { "macOS no deja a SDM hablar con el móvil" } else { super::status_text(on) };
                st.setTitle(&NSString::from_str(t));
            }
        });
    }

    fn add(menu: &NSMenu, title: &str, action: Option<objc2::runtime::Sel>, target: &Bandeja, mtm: MainThreadMarker) -> Retained<NSMenuItem> {
        let item = unsafe {
            NSMenuItem::initWithTitle_action_keyEquivalent(NSMenuItem::alloc(mtm), &NSString::from_str(title), action, &NSString::from_str(""))
        };
        if action.is_some() {
            unsafe { item.setTarget(Some(target)) };
        }
        menu.addItem(&item);
        item
    }

    pub fn run() {
        let Some(mtm) = MainThreadMarker::new() else { return };
        let app = NSApplication::sharedApplication(mtm);
        app.setActivationPolicy(NSApplicationActivationPolicy::Accessory); // sin icono en el Dock
        let target: Retained<Bandeja> = unsafe { msg_send![Bandeja::alloc(mtm), init] };
        app.setDelegate(Some(ProtocolObject::from_ref(&*target)));
        let menu = NSMenu::new(mtm);
        let status = add(&menu, super::status_text(false), None, &target, mtm);
        let perm = add(&menu, "⚠️ Dar permiso: baja a «Red local» y activa «SDM»…", Some(sel!(permiso:)), &target, mtm);
        perm.setHidden(true);
        PERMISSION.with(|p| *p.borrow_mut() = Some(perm));
        add(&menu, "Abrir el editor", Some(sel!(abrirEditor:)), &target, mtm);
        menu.addItem(&NSMenuItem::separatorItem(mtm));
        let upd = add(&menu, "Actualizar ahora", Some(sel!(actualizar:)), &target, mtm);
        upd.setHidden(true);
        UPDATE.with(|u| *u.borrow_mut() = Some(upd));
        add(&menu, "Buscar actualizaciones", Some(sel!(buscar:)), &target, mtm);
        add(&menu, "Ver el registro", Some(sel!(verRegistro:)), &target, mtm);
        menu.addItem(&NSMenuItem::separatorItem(mtm));
        add(&menu, &super::version_text(), None, &target, mtm);
        add(&menu, "Salir de SDM", Some(sel!(salir:)), &target, mtm);
        let item = NSStatusBar::systemStatusBar().statusItemWithLength(NSVariableStatusItemLength);
        item.setMenu(Some(&menu));
        ITEM.with(|i| *i.borrow_mut() = Some(item));
        STATUS.with(|s| *s.borrow_mut() = Some(status));
        READY.store(true, Ordering::Release);
        refresh();
        // macOS avisa cada vez que cambia la app de delante (perfiles automáticos) y al despertar.
        unsafe {
            let center = NSWorkspace::sharedWorkspace().notificationCenter();
            center.addObserver_selector_name_object(&target, sel!(appActiva:), Some(NSWorkspaceDidActivateApplicationNotification), None);
            center.addObserver_selector_name_object(&target, sel!(despierta:), Some(NSWorkspaceDidWakeNotification), None);
        }
        // Spotify y Música avisan a todos de cada canción. «En el acto»: si no, macOS los guarda hasta tener la app delante.
        for from in ["com.spotify.client.PlaybackStateChanged", "com.apple.Music.playerInfo"] {
            unsafe {
                NSDistributedNotificationCenter::defaultCenter().addObserver_selector_name_object_suspensionBehavior(
                    &target,
                    sel!(suena:),
                    Some(&NSString::from_str(from)),
                    None,
                    NSNotificationSuspensionBehavior::DeliverImmediately,
                );
            }
        }
        if let Some(app) = NSWorkspace::sharedWorkspace().frontmostApplication() {
            crate::active::front(&app);
        }
        // Sin esto, macOS «duerme» las apps sin ventanas (App Nap) y las teclas responderían tarde.
        let _awake = NSProcessInfo::processInfo().beginActivityWithOptions_reason(
            NSActivityOptions::UserInitiatedAllowingIdleSystemSleep,
            &NSString::from_str("Responder al momento a las teclas del móvil"),
        );
        app.run();
    }
}

// ---------------------------------------------------------------- Linux

#[cfg(all(unix, not(target_os = "macos")))]
mod imp {
    use ksni::blocking::TrayMethods;
    use ksni::menu::StandardItem;
    use std::sync::{Condvar, Mutex};
    use std::time::Duration;

    struct Bandeja {
        on: bool,
    }

    static CHANGED: (Mutex<bool>, Condvar) = (Mutex::new(false), Condvar::new());

    pub fn wake() {
        if let Ok(mut c) = CHANGED.0.lock() {
            *c = true;
            CHANGED.1.notify_one();
        }
    }

    /// Una notificación del escritorio. La conexión se queda abierta: si se cierra, GNOME la quita al momento.
    pub fn note(title: &str, text: &str) {
        use zbus::{blocking::Connection, zvariant::Value};
        static BUS: Mutex<Option<Connection>> = Mutex::new(None);
        let Ok(mut bus) = BUS.lock() else { return };
        let mut why = String::new();
        for _ in 0..2 {
            if bus.is_none() {
                *bus = zbus::blocking::connection::Builder::session().and_then(|b| b.method_timeout(Duration::from_secs(5)).build()).ok();
            }
            let Some(c) = bus.as_ref() else { return };
            let about = std::collections::HashMap::from([("desktop-entry", Value::from("sdm-escritorio"))]);
            let what = ("SDM Escritorio", 0u32, "sdm-escritorio", title, text, Vec::<&str>::new(), about, -1i32);
            match c.call_method(Some("org.freedesktop.Notifications"), "/org/freedesktop/Notifications", Some("org.freedesktop.Notifications"), "Notify", &what) {
                Ok(_) => return,
                Err(e) => {
                    // Quizá la sesión es otra: se vuelve a conectar una vez.
                    *bus = None;
                    why = e.to_string();
                }
            }
        }
        crate::log::line(&format!("El escritorio no ha enseñado el aviso: {why}"));
    }

    /// ksni quiere ARGB (orden de red); los píxeles están en RGBA.
    fn argb(on: bool, upd: bool, size: u32) -> ksni::Icon {
        let mut data = super::icon_rgba(on, upd, size);
        for p in data.chunks_exact_mut(4) {
            p.rotate_right(1);
        }
        ksni::Icon { width: size as i32, height: size as i32, data }
    }

    impl ksni::Tray for Bandeja {
        fn id(&self) -> String {
            "sdm-escritorio".into()
        }
        fn title(&self) -> String {
            "SDM".into()
        }
        fn icon_pixmap(&self) -> Vec<ksni::Icon> {
            let upd = crate::update::available() > 0;
            vec![argb(self.on, upd, 32), argb(self.on, upd, 64)]
        }
        fn tool_tip(&self) -> ksni::ToolTip {
            ksni::ToolTip {
                title: super::tip(self.on),
                ..Default::default()
            }
        }
        fn activate(&mut self, _x: i32, _y: i32) {
            if self.on {
                super::open_editor();
            }
        }
        fn menu(&self) -> Vec<ksni::MenuItem<Self>> {
            vec![
                StandardItem { label: super::status_text(self.on).into(), enabled: false, ..Default::default() }.into(),
                StandardItem { label: "Abrir el editor".into(), enabled: self.on, activate: Box::new(|_| super::open_editor()), ..Default::default() }.into(),
                ksni::MenuItem::Separator,
                StandardItem {
                    label: "Buscar actualizaciones".into(),
                    visible: crate::update::available() == 0,
                    activate: Box::new(|_| crate::update::check_now()),
                    ..Default::default()
                }
                .into(),
                StandardItem {
                    label: "Actualizar ahora".into(),
                    visible: crate::update::available() > 0,
                    activate: Box::new(|_| crate::update::apply_now()),
                    ..Default::default()
                }
                .into(),
                StandardItem { label: "Ver el registro".into(), activate: Box::new(|_| super::open_log()), ..Default::default() }.into(),
                ksni::MenuItem::Separator,
                StandardItem { label: super::version_text(), enabled: false, ..Default::default() }.into(),
                StandardItem {
                    label: "Salir de SDM".into(),
                    activate: Box::new(|_| {
                        crate::log::line("Cerrada desde el icono");
                        crate::quit(0)
                    }),
                    ..Default::default()
                }
                .into(),
            ]
        }
    }

    pub fn run() {
        // Al iniciar sesión, la app puede arrancar antes que la bandeja del escritorio: se reintenta
        // cada 10 s durante 5 minutos antes de seguir sin icono.
        let mut tries = 0;
        // Se guarda el estado con el que se dibuja el icono: el móvil puede conectarse mientras se crea.
        let (handle, mut last) = loop {
            let drawn = (super::connected(), crate::update::available());
            match (Bandeja { on: drawn.0 }).spawn() {
                Ok(h) => break (h, drawn),
                Err(e) => {
                    tries += 1;
                    if tries >= 30 {
                        crate::log::line(&format!("Icono: este escritorio no tiene bandeja ({e}); sigo sin icono"));
                        return;
                    }
                    std::thread::sleep(Duration::from_secs(10));
                }
            }
        };
        loop {
            if let Ok(g) = CHANGED.0.lock() {
                if let Ok(mut g) = CHANGED.1.wait_while(g, |c| !*c) {
                    *g = false;
                }
            }
            let now = (super::connected(), crate::update::available());
            if now != last {
                last = now;
                handle.update(|t| t.on = now.0);
            }
        }
    }
}
