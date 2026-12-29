//! El icono de un programa, tal como lo enseña su sistema: para las teclas del móvil y las listas del editor.

use serde_json::{json, Value};

/// Lado del icono que se manda: el más grande del panel se ve a unos 180 píxeles.
const SIDE: usize = 192;

/// `sound`: es un programa que está sonando (mixer.rs); si no, una aplicación instalada (apps.rs).
pub fn find(id: &str, name: &str, sound: bool) -> Value {
    let png = if sound { crate::mixer::icon(id, name) } else { crate::apps::icon(id, name) };
    match png {
        Some(b) => json!({ "ok": true, "png": crate::live::base64(&b) }),
        None => json!({ "error": "sin icono" }),
    }
}

/// De los píxeles que da el sistema (con el color ya multiplicado por la transparencia; `bgr`: con el azul delante) a un PNG.
fn pack(mut px: Vec<u8>, w: usize, h: usize, bgr: bool) -> Option<Vec<u8>> {
    if w == 0 || h == 0 || px.len() != w * h * 4 {
        return None;
    }
    // Los iconos muy antiguos de Windows no dicen nada de la transparencia.
    let solid = px.chunks_exact(4).all(|p| p[3] == 0);
    if solid && px.iter().all(|b| *b == 0) {
        return None; // no hay nada dibujado
    }
    for p in px.chunks_exact_mut(4) {
        if bgr {
            p.swap(0, 2);
        }
        match p[3] {
            _ if solid => p[3] = 255,
            0 => p.fill(0),
            a => p[..3].iter_mut().for_each(|c| *c = (*c as u32 * 255 / a as u32).min(255) as u8),
        }
    }
    Some(png(&px, w, h))
}

fn png(px: &[u8], w: usize, h: usize) -> Vec<u8> {
    fn crc(b: &[u8]) -> u32 {
        !b.iter().fold(!0u32, |mut c, x| {
            c ^= *x as u32;
            for _ in 0..8 {
                c = if c & 1 == 1 { c >> 1 ^ 0xEDB8_8320 } else { c >> 1 };
            }
            c
        })
    }
    // Cada píxel, por su diferencia con el de la izquierda: así ocupa mucho menos.
    let mut raw = Vec::with_capacity((w * 4 + 1) * h);
    for row in px.chunks_exact(w * 4) {
        raw.push(1);
        raw.extend(row.iter().enumerate().map(|(i, b)| b.wrapping_sub(if i < 4 { 0 } else { row[i - 4] })));
    }
    let mut out = b"\x89PNG\r\n\x1a\n".to_vec();
    let mut part = |kind: &[u8; 4], data: &[u8]| {
        out.extend((data.len() as u32).to_be_bytes());
        let body = [kind, data].concat();
        out.extend(&body);
        out.extend(crc(&body).to_be_bytes());
    };
    part(b"IHDR", &[&(w as u32).to_be_bytes()[..], &(h as u32).to_be_bytes(), &[8, 6, 0, 0, 0]].concat());
    part(b"IDAT", &miniz_oxide::deflate::compress_to_vec_zlib(&raw, 6));
    part(b"IEND", &[]);
    out
}

// ---------------------------------------------------------------- Windows

/// `what`: la ruta de un programa, o «shell:AppsFolder\…» para lo que hay en el menú Inicio.
#[cfg(windows)]
pub fn shell(what: &str) -> Option<Vec<u8>> {
    use windows::core::HSTRING;
    use windows::Win32::Foundation::SIZE;
    use windows::Win32::Graphics::Gdi::{DeleteObject, GetDC, GetDIBits, GetObjectW, ReleaseDC, BITMAP, BITMAPINFO, BITMAPINFOHEADER, DIB_RGB_COLORS};
    use windows::Win32::UI::Shell::{IShellItemImageFactory, SHCreateItemFromParsingName, SIIGBF_ICONONLY};
    let _com = crate::system::Com::new();
    let item: IShellItemImageFactory = unsafe { SHCreateItemFromParsingName(&HSTRING::from(what), None).ok()? };
    let take = |side: usize| unsafe {
        let bmp = item.GetImage(SIZE { cx: side as i32, cy: side as i32 }, SIIGBF_ICONONLY).ok()?;
        let mut b = BITMAP::default();
        GetObjectW(bmp.into(), std::mem::size_of::<BITMAP>() as i32, Some(&mut b as *mut _ as *mut _));
        let (w, h) = (b.bmWidth.clamp(0, 1024) as usize, b.bmHeight.unsigned_abs().min(1024) as usize);
        let mut px = vec![0u8; w * h * 4];
        // Con la altura en negativo, la primera fila es la de arriba.
        let mut info = BITMAPINFO {
            bmiHeader: BITMAPINFOHEADER { biSize: std::mem::size_of::<BITMAPINFOHEADER>() as u32, biWidth: w as i32, biHeight: -(h as i32), biPlanes: 1, biBitCount: 32, ..Default::default() },
            ..Default::default()
        };
        let dc = GetDC(None);
        let rows = GetDIBits(dc, bmp, 0, h as u32, Some(px.as_mut_ptr() as *mut _), &mut info, DIB_RGB_COLORS);
        ReleaseDC(None, dc);
        let _ = DeleteObject(bmp.into());
        (rows as usize == h).then_some((px, w, h))
    };
    let (px, w, h) = take(SIDE)?;
    let (px, w, h) = framed(&px, w, h).and_then(take).unwrap_or((px, w, h));
    pack(px, w, h, true)
}

/// Un icono que solo existe en pequeño, Windows lo da en medio de un marco casi transparente. Entonces, a qué tamaño pedirlo.
#[cfg(any(windows, test))]
fn framed(px: &[u8], w: usize, h: usize) -> Option<usize> {
    const EDGE: usize = 6;
    if w < 96 || h < 96 || px.len() != w * h * 4 {
        return None;
    }
    let seen = |x: usize, y: usize| px[(y * w + x) * 4 + 3];
    let edge = |at: &dyn Fn(usize) -> u8| (0..EDGE).any(|i| at(i) > 0);
    if !(edge(&|i| seen(w / 2, i)) && edge(&|i| seen(w / 2, h - 1 - i)) && edge(&|i| seen(i, h / 2)) && edge(&|i| seen(w - 1 - i, h / 2))) {
        return None;
    }
    let (mut l, mut t, mut r, mut b) = (w, h, 0, 0);
    for y in EDGE..h - EDGE {
        for x in EDGE..w - EDGE {
            if seen(x, y) > 24 {
                (l, t, r, b) = (l.min(x), t.min(y), r.max(x + 1), b.max(y + 1));
            }
        }
    }
    match r.saturating_sub(l).max(b.saturating_sub(t)) {
        1..=34 => Some(32),
        35..=52 => Some(48),
        53..=68 => Some(64),
        _ => None,
    }
}

// ---------------------------------------------------------------- Mac

/// El de una app, por su ruta.
#[cfg(target_os = "macos")]
pub fn file(path: &str) -> Option<Vec<u8>> {
    objc2::rc::autoreleasepool(|_| draw(&objc2_app_kit::NSWorkspace::sharedWorkspace().iconForFile(&objc2_foundation::NSString::from_str(path))))
}

/// El de una app abierta, por su proceso.
#[cfg(target_os = "macos")]
pub fn running(pid: i32) -> Option<Vec<u8>> {
    objc2::rc::autoreleasepool(|_| draw(&*objc2_app_kit::NSRunningApplication::runningApplicationWithProcessIdentifier(pid)?.icon()?))
}

#[cfg(target_os = "macos")]
fn draw(img: &objc2_app_kit::NSImage) -> Option<Vec<u8>> {
    use objc2::AnyThread;
    use objc2_app_kit::{NSBitmapFormat, NSBitmapImageRep, NSColorSpace, NSDeviceRGBColorSpace, NSGraphicsContext};
    use objc2_foundation::{NSPoint, NSRect, NSSize};
    let n = SIDE as isize;
    let rep = unsafe {
        NSBitmapImageRep::initWithBitmapDataPlanes_pixelsWide_pixelsHigh_bitsPerSample_samplesPerPixel_hasAlpha_isPlanar_colorSpaceName_bitmapFormat_bytesPerRow_bitsPerPixel(
            NSBitmapImageRep::alloc(), std::ptr::null_mut(), n, n, 8, 4, true, false, NSDeviceRGBColorSpace, NSBitmapFormat::empty(), n * 4, 32,
        )
    }?;
    let rep = rep.bitmapImageRepByRetaggingWithColorSpace(&NSColorSpace::sRGBColorSpace()).unwrap_or(rep);
    let to = NSGraphicsContext::graphicsContextWithBitmapImageRep(&rep)?;
    NSGraphicsContext::saveGraphicsState_class();
    NSGraphicsContext::setCurrentContext(Some(&to));
    img.drawInRect(NSRect::new(NSPoint::new(0.0, 0.0), NSSize::new(SIDE as f64, SIDE as f64)));
    to.flushGraphics();
    NSGraphicsContext::restoreGraphicsState_class();
    let from = rep.bitmapData();
    if from.is_null() || rep.bytesPerRow() != n * 4 {
        return None;
    }
    pack(unsafe { std::slice::from_raw_parts(from, SIDE * SIDE * 4) }.to_vec(), SIDE, SIDE, false)
}

// ---------------------------------------------------------------- Linux

/// El de un lanzador: su «Icon=» es una ruta o un nombre, que está en alguno de los temas de iconos.
#[cfg(all(unix, not(target_os = "macos")))]
pub fn launcher(path: &str) -> Option<Vec<u8>> {
    let text = std::fs::read_to_string(path).ok()?;
    let main = text.split("[Desktop Entry]").nth(1)?;
    let icon = main.lines().take_while(|l| !l.starts_with('[')).filter_map(|l| l.split_once('=')).find(|(k, _)| k.trim() == "Icon")?.1.trim();
    if icon.starts_with('/') { read(std::path::Path::new(icon)) } else { named(icon) }
}

#[cfg(all(unix, not(target_os = "macos")))]
pub fn named(name: &str) -> Option<Vec<u8>> {
    use std::path::PathBuf;
    let home = PathBuf::from(std::env::var_os("HOME").unwrap_or_default());
    let mut data = vec![std::env::var_os("XDG_DATA_HOME").map(PathBuf::from).unwrap_or_else(|| home.join(".local/share"))];
    data.extend(std::env::var("XDG_DATA_DIRS").unwrap_or_default().split(':').filter(|d| !d.is_empty()).map(PathBuf::from));
    data.extend([home.join(".local/share/flatpak/exports/share"), "/var/lib/flatpak/exports/share".into(), "/usr/local/share".into(), "/usr/share".into()]);
    themed(&data, name)
}

/// Primero los que se ven bien en grande, en el tema de Ubuntu o en el de cada programa; después, lo que haya.
#[cfg(all(unix, not(target_os = "macos")))]
fn themed(data: &[std::path::PathBuf], name: &str) -> Option<Vec<u8>> {
    const BIG: [&str; 8] = ["256x256", "192x192", "128x128", "scalable", "512x512", "256x256@2x", "128x128@2x", "1024x1024"];
    const SMALL: [&str; 6] = ["96x96", "64x64@2x", "72x72", "64x64", "48x48@2x", "48x48"];
    let name = [".png", ".svg"].iter().find_map(|e| name.strip_suffix(e)).unwrap_or(name);
    if name.is_empty() || name.contains('/') || name.len() > 200 {
        return None;
    }
    for sizes in [&BIG[..], &SMALL[..]] {
        for theme in ["Yaru", "hicolor", "Adwaita", "breeze", "Papirus"] {
            for size in sizes {
                for ext in ["png", "svg"] {
                    for d in data {
                        let icons = d.join("icons").join(theme);
                        for p in [icons.join(size).join("apps"), icons.join("apps").join(size.split('x').next().unwrap_or(size))] {
                            if let Some(b) = read(&p.join(format!("{name}.{ext}"))) {
                                return Some(b);
                            }
                        }
                    }
                }
            }
        }
    }
    data.iter().flat_map(|d| ["png", "svg"].map(|e| d.join("pixmaps").join(format!("{name}.{e}")))).find_map(|p| read(&p))
}

/// Un PNG, tal cual. Un SVG se dibuja en otro proceso: así ni uno estropeado cierra SDM, ni se queda cargado lo que hace falta para dibujarlo.
#[cfg(all(unix, not(target_os = "macos")))]
fn read(p: &std::path::Path) -> Option<Vec<u8>> {
    std::fs::metadata(p).ok().filter(|m| m.is_file() && m.len() < 2 * 1024 * 1024)?;
    if p.extension().is_some_and(|e| e == "svg") {
        let out = std::process::Command::new("/proc/self/exe").arg("--icono").arg(p).stderr(std::process::Stdio::null()).output().ok()?;
        return Some(out.stdout).filter(|b| b.starts_with(b"\x89PNG"));
    }
    std::fs::read(p).ok().filter(|b| b.starts_with(b"\x89PNG"))
}

/// Dibuja un SVG con librsvg y cairo, que vienen con cualquier escritorio. Si no están, el móvil pone la letra del programa.
#[cfg(all(unix, not(target_os = "macos")))]
pub fn svg(path: &std::path::Path) -> Option<Vec<u8>> {
    use std::ffi::{c_char, c_int, c_void, CStr, CString};
    use std::os::unix::ffi::OsStrExt;
    type Any = *mut c_void;
    unsafe fn lib(name: &CStr) -> Option<Any> {
        let l = libc::dlopen(name.as_ptr(), libc::RTLD_NOW);
        if l.is_null() { None } else { Some(l) }
    }
    unsafe fn get<T>(lib: Any, name: &CStr) -> Option<T> {
        let p = libc::dlsym(lib, name.as_ptr());
        if p.is_null() { None } else { Some(std::mem::transmute_copy(&p)) }
    }
    let file = CString::new(path.as_os_str().as_bytes()).ok()?;
    unsafe {
        let (rsvg, cairo) = (lib(c"librsvg-2.so.2")?, lib(c"libcairo.so.2")?);
        let open: unsafe extern "C" fn(*const c_char, Any) -> Any = get(rsvg, c"rsvg_handle_new_from_file")?;
        let render: unsafe extern "C" fn(Any, Any, *const [f64; 4], Any) -> c_int = get(rsvg, c"rsvg_handle_render_document")?;
        let surface: unsafe extern "C" fn(c_int, c_int, c_int) -> Any = get(cairo, c"cairo_image_surface_create")?;
        let create: unsafe extern "C" fn(Any) -> Any = get(cairo, c"cairo_create")?;
        let flush: unsafe extern "C" fn(Any) = get(cairo, c"cairo_surface_flush")?;
        let data: unsafe extern "C" fn(Any) -> *const u8 = get(cairo, c"cairo_image_surface_get_data")?;
        let stride: unsafe extern "C" fn(Any) -> c_int = get(cairo, c"cairo_image_surface_get_stride")?;
        let h = open(file.as_ptr(), std::ptr::null_mut());
        if h.is_null() {
            return None;
        }
        let s = surface(0, SIDE as c_int, SIDE as c_int); // 0: ARGB de 32 bits
        if render(h, create(s), &[0.0, 0.0, SIDE as f64, SIDE as f64], std::ptr::null_mut()) == 0 {
            return None;
        }
        flush(s);
        let from = data(s);
        if from.is_null() || stride(s) as usize != SIDE * 4 {
            return None;
        }
        pack(std::slice::from_raw_parts(from, SIDE * SIDE * 4).to_vec(), SIDE, SIDE, cfg!(target_endian = "little"))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Los píxeles de un PNG de los nuestros.
    fn unpack(b: &[u8]) -> Vec<u8> {
        assert!(b.starts_with(b"\x89PNG\r\n\x1a\n"));
        let word = |i: usize| u32::from_be_bytes(b[i..i + 4].try_into().unwrap()) as usize;
        let (w, n) = (word(16), word(33));
        assert_eq!(&b[37..41], b"IDAT");
        let raw = miniz_oxide::inflate::decompress_to_vec_zlib(&b[41..41 + n]).unwrap();
        let mut out = Vec::new();
        for row in raw.chunks_exact(w * 4 + 1) {
            let at = out.len();
            for (i, x) in row[1..].iter().enumerate() {
                out.push(x.wrapping_add(if i < 4 { 0 } else { out[at + i - 4] }));
            }
        }
        out
    }

    /// El color vuelve a ser el suyo donde el icono es medio transparente, y los antiguos, que no dicen nada, son opacos.
    #[test]
    fn pixeles() {
        let p = |v: &[[u8; 4]]| pack(v.concat(), v.len(), 1, true);
        assert_eq!(unpack(&p(&[[0, 64, 128, 128], [9, 9, 9, 0], [1, 2, 3, 255]]).unwrap()), [255, 127, 0, 128, 0, 0, 0, 0, 3, 2, 1, 255]);
        assert_eq!(unpack(&p(&[[1, 2, 3, 0], [0, 0, 0, 0]]).unwrap()), [3, 2, 1, 255, 0, 0, 0, 255]);
        assert!(p(&[[0; 4], [0; 4]]).is_none() && pack(vec![1; 7], 1, 2, true).is_none() && pack(vec![], 0, 0, true).is_none());
        let big: Vec<u8> = (0..SIDE * SIDE).flat_map(|i| [(i % 251) as u8, (i / 200) as u8, 7, 255]).collect();
        assert_eq!(unpack(&pack(big.clone(), SIDE, SIDE, false).unwrap()), big);
    }

    /// Los de Windows que solo existen en pequeño, metidos en un marco: se piden a su tamaño. Los demás, y los que llenan su sitio, no.
    #[test]
    fn enmarcados() {
        let draw = |ring: bool, side: usize| -> Vec<u8> {
            (0..SIDE * SIDE)
                .flat_map(|i| {
                    let (x, y) = (i % SIDE, i / SIDE);
                    let at = (SIDE - side) / 2;
                    let inside = (at..at + side).contains(&x) && (at..at + side).contains(&y);
                    let border = [x, y, SIDE - 1 - x, SIDE - 1 - y].iter().any(|d| (1..4).contains(d));
                    [90, 90, 90, if inside { 255 } else if ring && border { 40 } else { 0 }]
                })
                .collect()
        };
        for (ring, side, want) in [(true, 32, Some(32)), (true, 44, Some(48)), (true, 64, Some(64)), (true, 170, None), (false, 32, None), (true, 0, None)] {
            assert_eq!(framed(&draw(ring, side), SIDE, SIDE), want, "{ring} {side}");
        }
        assert!(framed(&[0; 32 * 32 * 4], 32, 32).is_none());
    }

    /// El del tema de Ubuntu antes que el del programa, los grandes antes que los pequeños, y nada que no sea una imagen.
    #[test]
    #[cfg(all(unix, not(target_os = "macos")))]
    fn temas() {
        use std::fs;
        let d = std::env::temp_dir().join(format!("sdm-iconos-{}", std::process::id()));
        let put = |p: &str, b: Vec<u8>| {
            let p = d.join(p);
            fs::create_dir_all(p.parent().unwrap()).unwrap();
            fs::write(p, b).unwrap();
        };
        let image = |p: &str, t: &str| put(p, [b"\x89PNG", t.as_bytes()].concat());
        image("icons/Yaru/48x48/apps/a.png", "yaru pequeño");
        image("icons/hicolor/128x128/apps/a.png", "grande");
        image("icons/hicolor/48x48/apps/b.png", "pequeño");
        image("icons/breeze/apps/64/c.png", "breeze");
        image("pixmaps/d.png", "suelto");
        put("icons/hicolor/256x256/apps/e.png", b"no es una imagen".to_vec());
        let get = |n: &str| themed(&[d.clone()], n).map(|b| String::from_utf8(b[4..].to_vec()).unwrap());
        let all = [get("a"), get("a.png"), get("b"), get("c"), get("d")].map(Option::unwrap);
        let none = [get("e"), get("no"), get(""), get("../hicolor/x")];
        image("suelta/f.png", "suya");
        fs::write(d.join("f.desktop"), format!("[Desktop Action x]\nIcon=no\n[Desktop Entry]\nName=F\nIcon = {}\n[Desktop Action y]\nIcon=tampoco\n", d.join("suelta/f.png").display())).unwrap();
        let own = launcher(d.join("f.desktop").to_str().unwrap());
        fs::remove_dir_all(&d).unwrap();
        assert_eq!(all, ["grande", "grande", "pequeño", "breeze", "suelto"]);
        assert!(none.iter().all(Option::is_none));
        assert!(own.unwrap().ends_with("suya".as_bytes()));
    }
}
