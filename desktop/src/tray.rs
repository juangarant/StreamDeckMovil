//! Icono junto al reloj (Windows: área de notificación · Mac: barra de menús · Linux: StatusNotifier).
//! En color con el móvil conectado y en gris mientras espera. Menú: estado, abrir el editor del móvil
//! en el navegador, ver el registro y salir. Se dibuja con lo que trae cada sistema: sin GTK ni motor web.
//! Si el sistema no tiene dónde ponerlo (p. ej. Linux sin bandeja), la app sigue funcionando sin icono.

use std::time::Duration;

const EDITOR: &str = "http://192.168.77.1";

fn connected() -> bool {
    crate::link::is_connected()
}

fn open_editor() {
    if let Err(e) = crate::system::open_url(EDITOR) {
        crate::log::line(&format!("Icono: no se pudo abrir el editor: {e}"));
    }
}

fn open_log() {
    let _ = crate::system::open_path(&crate::install::data_dir().join("sdm.log").display().to_string());
}

fn open_update_page() {
    let _ = crate::system::open_url(crate::update::PAGE);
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
        let _ = std::process::Command::new("osascript").args(["-e", &script]).spawn();
    }
    #[cfg(all(unix, not(target_os = "macos")))]
    {
        let _ = std::process::Command::new("notify-send").args(["-i", "sdm-escritorio", title, text]).spawn();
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
    use windows::Win32::UI::WindowsAndMessaging::*;

    const WM_TRAY: u32 = WM_APP + 1;
    const ID_EDITOR: usize = 1;
    const ID_LOG: usize = 2;
    const ID_QUIT: usize = 3;

    static ICON_ON: AtomicIsize = AtomicIsize::new(0);
    static ICON_OFF: AtomicIsize = AtomicIsize::new(0);
    static TASKBAR_CREATED: AtomicU32 = AtomicU32::new(0);
    static HWND_TRAY: AtomicIsize = AtomicIsize::new(0);
    const ID_UPDATE: usize = 4;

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
    fn make_icon(on: bool) -> isize {
        let rgba = super::pixels(on, 32);
        let mut bgra = rgba.to_vec();
        for p in bgra.chunks_exact_mut(4) {
            p.swap(0, 2);
        }
        let and_mask = [0u8; 32 * 32 / 8];
        unsafe { CreateIcon(None, 32, 32, 1, 32, and_mask.as_ptr(), bgra.as_ptr()).map(|h| h.0 as isize).unwrap_or(0) }
    }

    fn notify(hwnd: HWND, action: windows::Win32::UI::Shell::NOTIFY_ICON_MESSAGE) {
        let on = super::connected();
        let mut nid = NOTIFYICONDATAW {
            cbSize: std::mem::size_of::<NOTIFYICONDATAW>() as u32,
            hWnd: hwnd,
            uID: 1,
            uFlags: NIF_ICON | NIF_MESSAGE | NIF_TIP,
            uCallbackMessage: WM_TRAY,
            hIcon: HICON((if on { ICON_ON.load(Ordering::Relaxed) } else { ICON_OFF.load(Ordering::Relaxed) }) as _),
            ..Default::default()
        };
        let tip: Vec<u16> = (if on { "SDM · móvil conectado" } else { "SDM · esperando al móvil" }).encode_utf16().collect();
        nid.szTip[..tip.len()].copy_from_slice(&tip);
        unsafe {
            let _ = Shell_NotifyIconW(action, &nid);
        }
        SHOWN.store(if on { 2 } else { 1 }, Ordering::Relaxed);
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
                let _ = AppendMenuW(m, MF_STRING, ID_UPDATE, w!("⬆ Hay una versión nueva: descargar"));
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
                ID_UPDATE => super::open_update_page(),
                ID_QUIT => {
                    notify(hwnd, NIM_DELETE);
                    crate::log::line("Cerrada desde el icono");
                    std::process::exit(0);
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
        if msg == WM_TIMER {
            // Cada segundo: si ha cambiado el estado del móvil, se cambia el icono.
            let want = if super::connected() { 2 } else { 1 };
            if SHOWN.load(Ordering::Relaxed) != want {
                notify(hwnd, NIM_MODIFY);
            }
            return LRESULT(0);
        }
        let tc = TASKBAR_CREATED.load(Ordering::Relaxed);
        if tc != 0 && msg == tc {
            notify(hwnd, NIM_ADD); // el Explorador se ha reiniciado: el icono hay que ponerlo de nuevo
            return LRESULT(0);
        }
        DefWindowProcW(hwnd, msg, wp, lp)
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
            ICON_ON.store(make_icon(true), Ordering::Relaxed);
            ICON_OFF.store(make_icon(false), Ordering::Relaxed);
            notify(hwnd, NIM_ADD);
            SetTimer(Some(hwnd), 1, 1000, None);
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
    use objc2::runtime::{AnyObject, NSObject};
    use objc2::{define_class, msg_send, sel, MainThreadMarker, MainThreadOnly};
    use objc2_app_kit::{NSApplication, NSApplicationActivationPolicy, NSMenu, NSMenuItem, NSStatusBar, NSStatusItem, NSVariableStatusItemLength};
    use objc2_foundation::{NSString, NSTimer};
    use std::cell::{Cell, RefCell};

    thread_local! {
        static ITEM: RefCell<Option<Retained<NSStatusItem>>> = const { RefCell::new(None) };
        static STATUS: RefCell<Option<Retained<NSMenuItem>>> = const { RefCell::new(None) };
        static SHOWN: Cell<u8> = const { Cell::new(0) };
        static UPDATE: RefCell<Option<Retained<NSMenuItem>>> = const { RefCell::new(None) };
    }

    define_class!(
        // Recibe los clics del menú y el aviso de cada segundo.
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
            #[unsafe(method(actualizar:))]
            fn actualizar(&self, _sender: Option<&AnyObject>) {
                super::open_update_page();
            }
            #[unsafe(method(salir:))]
            fn salir(&self, _sender: Option<&AnyObject>) {
                crate::log::line("Cerrada desde el icono");
                std::process::exit(0);
            }
            #[unsafe(method(tick:))]
            fn tick(&self, _timer: Option<&AnyObject>) {
                refresh();
            }
        }
    );

    /// Título del icono de la barra de menús: punto lleno con el móvil conectado, vacío si no.
    fn refresh() {
        // «Hay una versión nueva» aparece en el menú en cuanto se detecta.
        UPDATE.with(|u| {
            if let Some(it) = u.borrow().as_ref() {
                it.setHidden(crate::update::available() == 0);
            }
        });
        let on = super::connected();
        let want = if on { 2 } else { 1 };
        if SHOWN.with(|s| s.get()) == want {
            return;
        }
        SHOWN.with(|s| s.set(want));
        let Some(mtm) = MainThreadMarker::new() else { return };
        ITEM.with(|i| {
            if let Some(item) = i.borrow().as_ref() {
                if let Some(button) = item.button(mtm) {
                    button.setTitle(&NSString::from_str(if on { "◉ SDM" } else { "○ SDM" }));
                }
            }
        });
        STATUS.with(|s| {
            if let Some(st) = s.borrow().as_ref() {
                st.setTitle(&NSString::from_str(if on { "✓ Móvil conectado" } else { "Esperando al móvil…" }));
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
        let menu = NSMenu::new(mtm);
        add(&menu, &super::version_text(), None, &target, mtm);
        let status = add(&menu, "Esperando al móvil…", None, &target, mtm);
        menu.addItem(&NSMenuItem::separatorItem(mtm));
        add(&menu, "Abrir el editor", Some(sel!(abrirEditor:)), &target, mtm);
        add(&menu, "Ver el registro", Some(sel!(verRegistro:)), &target, mtm);
        let upd = add(&menu, "⬆ Hay una versión nueva: descargar", Some(sel!(actualizar:)), &target, mtm);
        upd.setHidden(true);
        UPDATE.with(|u| *u.borrow_mut() = Some(upd));
        menu.addItem(&NSMenuItem::separatorItem(mtm));
        add(&menu, "Salir de SDM", Some(sel!(salir:)), &target, mtm);
        let item = NSStatusBar::systemStatusBar().statusItemWithLength(NSVariableStatusItemLength);
        item.setMenu(Some(&menu));
        ITEM.with(|i| *i.borrow_mut() = Some(item));
        STATUS.with(|s| *s.borrow_mut() = Some(status));
        refresh();
        let _timer = unsafe { NSTimer::scheduledTimerWithTimeInterval_target_selector_userInfo_repeats(1.0, &target, sel!(tick:), None, true) };
        app.run();
    }
}

// ---------------------------------------------------------------- Linux

#[cfg(all(unix, not(target_os = "macos")))]
mod imp {
    use ksni::blocking::TrayMethods;
    use ksni::menu::StandardItem;
    use std::time::Duration;

    struct Bandeja {
        on: bool,
    }

    /// ksni quiere ARGB (orden de red); los píxeles están en RGBA.
    fn argb(on: bool, size: u32) -> ksni::Icon {
        let mut data = super::pixels(on, size).to_vec();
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
            vec![argb(self.on, 32), argb(self.on, 64)]
        }
        fn tool_tip(&self) -> ksni::ToolTip {
            ksni::ToolTip {
                title: if self.on { "SDM · móvil conectado".into() } else { "SDM · esperando al móvil".into() },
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
                    label: "⬆ Hay una versión nueva: descargar".into(),
                    visible: crate::update::available() > 0,
                    activate: Box::new(|_| super::open_update_page()),
                    ..Default::default()
                }
                .into(),
                ksni::MenuItem::Separator,
                StandardItem {
                    label: "Salir de SDM".into(),
                    activate: Box::new(|_| {
                        crate::log::line("Cerrada desde el icono");
                        std::process::exit(0)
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
        let handle = loop {
            match (Bandeja { on: super::connected() }).spawn() {
                Ok(h) => break h,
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
        let mut last = (super::connected(), crate::update::available());
        loop {
            std::thread::sleep(Duration::from_secs(1));
            let now = (super::connected(), crate::update::available());
            if now != last {
                last = now;
                handle.update(|t| t.on = now.0);
            }
        }
    }
}
