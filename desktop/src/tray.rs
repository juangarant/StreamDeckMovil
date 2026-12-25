//! Icono junto al reloj (Windows: área de notificación · Mac: barra de menús · Linux: StatusNotifier).
//! En color con el móvil conectado y en gris mientras espera. Menú: estado, abrir el editor del móvil
//! en el navegador, ver el registro y salir. Se dibuja con lo que trae cada sistema: sin GTK ni motor web.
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

/// Notificación del sistema (sin ventanas propias): globo en Windows, centro de notificaciones en Mac
/// y notify-send en Linux.
pub fn notify(title: &str, text: &str) {
    crate::log::line(&format!("Aviso: {title}"));
    #[cfg(windows)]
    imp::balloon(title, text);
    #[cfg(target_os = "macos")]
    {
        let esc = |s: &str| s.replace('\\', "\\\\").replace('"', "\\\"");
        let script = format!("display notification \"{}\" with title \"{}\"", esc(text), esc(title));
        let mut c = crate::system::tool("osascript");
        c.args(["-e", &script]);
        std::thread::spawn(move || crate::system::spawn_detached(c));
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        let mut c = crate::system::tool("notify-send");
        c.args(["-i", "sdm-escritorio", title, text]);
        std::thread::spawn(move || crate::system::spawn_detached(c));
    }
}

/// «SDM Escritorio 0.1.0 · compilación 4», para el menú.
fn version_text() -> String {
    let b = crate::update::build();
    if b > 0 { format!("SDM Escritorio {} · compilación {b}", crate::VERSION) } else { format!("SDM Escritorio {}", crate::VERSION) }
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
    let mut px = pixels(on, size).to_vec();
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

/// Píxeles RGBA del icono (32 o 64 px), en color o en gris.
#[allow(dead_code)]
fn pixels(on: bool, size: u32) -> &'static [u8] {
    match (on, size) {
        (true, 64) => include_bytes!("../../assets/icono/bandeja-color-64.rgba"),
        (false, 64) => include_bytes!("../../assets/icono/bandeja-gris-64.rgba"),
        (true, _) => include_bytes!("../../assets/icono/bandeja-color-32.rgba"),
        (false, _) => include_bytes!("../../assets/icono/bandeja-gris-32.rgba"),
    }
}

// ---------------------------------------------------------------- Windows

#[cfg(windows)]
mod imp {
    use std::sync::atomic::{AtomicIsize, AtomicU32, AtomicU8, Ordering};
    use windows::core::{w, HSTRING, PCWSTR};
    use windows::Win32::Foundation::{HWND, LPARAM, LRESULT, POINT, WPARAM};
    use windows::Win32::System::LibraryLoader::GetModuleHandleW;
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
        let h = make_icon(st.is_multiple_of(2), st > 2);
        ICONS[i].store(h, Ordering::Relaxed);
        h
    }
    static TASKBAR_CREATED: AtomicU32 = AtomicU32::new(0);
    static HWND_TRAY: AtomicIsize = AtomicIsize::new(0);
    const ID_UPDATE: usize = 4;
    const ID_CHECK: usize = 5;

    /// Globo de aviso sobre el icono (Windows lo muestra como notificación).
    pub fn balloon(title: &str, text: &str) {
        use windows::Win32::UI::Shell::{NIF_INFO, NIIF_INFO};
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
            dwInfoFlags: NIIF_INFO,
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
    fn make_icon(on: bool, upd: bool) -> isize {
        let mut bgra = super::icon_rgba(on, upd, 32);
        for p in bgra.chunks_exact_mut(4) {
            p.swap(0, 2);
        }
        let and_mask = [0u8; 32 * 32 / 8];
        unsafe { CreateIcon(None, 32, 32, 1, 32, and_mask.as_ptr(), bgra.as_ptr()).map(|h| h.0 as isize).unwrap_or(0) }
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

    fn menu(hwnd: HWND) {
        let on = super::connected();
        unsafe {
            let Ok(m) = CreatePopupMenu() else { return };
            let status = HSTRING::from(if on { "✓ Móvil conectado" } else { "Esperando al móvil…" });
            let _ = AppendMenuW(m, MF_STRING | MF_GRAYED, 0, &HSTRING::from(super::version_text()));
            let _ = AppendMenuW(m, MF_STRING | MF_GRAYED, 0, &status);
            let _ = AppendMenuW(m, MF_SEPARATOR, 0, PCWSTR::null());
            let _ = AppendMenuW(m, if on { MF_STRING } else { MF_STRING | MF_GRAYED }, ID_EDITOR, w!("Abrir el editor"));
            let _ = AppendMenuW(m, MF_STRING, ID_LOG, w!("Ver el registro"));
            if crate::update::available() > 0 {
                let _ = AppendMenuW(m, MF_STRING, ID_UPDATE, w!("⬆ Actualizar ahora"));
            } else {
                let _ = AppendMenuW(m, MF_STRING, ID_CHECK, w!("Buscar actualizaciones"));
            }
            let _ = AppendMenuW(m, MF_SEPARATOR, 0, PCWSTR::null());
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
        NSImage, NSMenu, NSMenuItem, NSRunningApplication, NSStatusBar, NSStatusItem, NSVariableStatusItemLength, NSWorkspace, NSWorkspaceApplicationKey, NSWorkspaceDidActivateApplicationNotification, NSWorkspaceDidWakeNotification,
    };
    use objc2_foundation::{NSDistributedNotificationCenter, NSNotificationSuspensionBehavior, NSActivityOptions, NSNotification, NSProcessInfo, NSSize, NSString};
    use std::cell::{Cell, RefCell};
    use std::ffi::c_void;
    use std::sync::atomic::{AtomicBool, Ordering};

    thread_local! {
        static ITEM: RefCell<Option<Retained<NSStatusItem>>> = const { RefCell::new(None) };
        static STATUS: RefCell<Option<Retained<NSMenuItem>>> = const { RefCell::new(None) };
        static SHOWN: Cell<Option<(bool, bool, bool)>> = const { Cell::new(None) };
        static UPDATE: RefCell<Option<Retained<NSMenuItem>>> = const { RefCell::new(None) };
        static PERMISSION: RefCell<Option<Retained<NSMenuItem>>> = const { RefCell::new(None) };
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

    #[link(name = "System", kind = "dylib")]
    extern "C" {
        static _dispatch_main_q: c_void;
        fn dispatch_async_f(queue: *const c_void, context: *mut c_void, work: extern "C" fn(*mut c_void));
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
                let t = if blocked { "macOS no deja a SDM hablar con el móvil" } else if on { "✓ Móvil conectado" } else { "Esperando al móvil…" };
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
        add(&menu, &super::version_text(), None, &target, mtm);
        let status = add(&menu, "Esperando al móvil…", None, &target, mtm);
        let perm = add(&menu, "⚠️ Dar permiso: baja a «Red local» y activa «SDM»…", Some(sel!(permiso:)), &target, mtm);
        perm.setHidden(true);
        PERMISSION.with(|p| *p.borrow_mut() = Some(perm));
        menu.addItem(&NSMenuItem::separatorItem(mtm));
        add(&menu, "Abrir el editor", Some(sel!(abrirEditor:)), &target, mtm);
        add(&menu, "Ver el registro", Some(sel!(verRegistro:)), &target, mtm);
        add(&menu, "Buscar actualizaciones", Some(sel!(buscar:)), &target, mtm);
        let upd = add(&menu, "⬆ Actualizar ahora", Some(sel!(actualizar:)), &target, mtm);
        upd.setHidden(true);
        UPDATE.with(|u| *u.borrow_mut() = Some(upd));
        menu.addItem(&NSMenuItem::separatorItem(mtm));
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
                StandardItem { label: super::version_text(), enabled: false, ..Default::default() }.into(),
                StandardItem { label: if self.on { "✓ Móvil conectado".into() } else { "Esperando al móvil…".into() }, enabled: false, ..Default::default() }.into(),
                ksni::MenuItem::Separator,
                StandardItem { label: "Abrir el editor".into(), enabled: self.on, activate: Box::new(|_| super::open_editor()), ..Default::default() }.into(),
                StandardItem { label: "Ver el registro".into(), activate: Box::new(|_| super::open_log()), ..Default::default() }.into(),
                StandardItem {
                    label: "Buscar actualizaciones".into(),
                    visible: crate::update::available() == 0,
                    activate: Box::new(|_| crate::update::check_now()),
                    ..Default::default()
                }
                .into(),
                StandardItem {
                    label: "⬆ Actualizar ahora".into(),
                    visible: crate::update::available() > 0,
                    activate: Box::new(|_| crate::update::apply_now()),
                    ..Default::default()
                }
                .into(),
                ksni::MenuItem::Separator,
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
