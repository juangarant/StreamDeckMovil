
// ---- SOLO PARA EL ENSAYO: se deja mudos a varios caminos iguales y a cada uno se le aplica un remedio distinto.
thread_local! { static DEVICE: std::cell::Cell<bool> = const { std::cell::Cell::new(false) }; }
fn stamp() -> f64 { std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_micros() as f64 / 1e6 }
fn note(s: &str) {
    use std::io::Write;
    if let Ok(mut f) = std::fs::OpenOptions::new().create(true).append(true).open("/tmp/estres.txt") { let _ = f.write_all(format!("{:.3} {s}\n", stamp()).as_bytes()); }
}
fn nap(ms: u64) { std::thread::sleep(Duration::from_millis(ms)); }
fn make(id: &str, by_device: bool) -> Option<Route> {
    let s = programs().into_iter().find(|s| s.app.id == id && !s.procs.is_empty())?;
    let out = s.device.or(get::<u32>(SYSTEM, &sys(b"dOut")).filter(|d| *d != 0))?;
    DEVICE.with(|c| c.set(by_device)); HEARD.store(true, Relaxed);
    match Route::new(&s, out, 0.1) { Ok(r) => Some(r), Err(e) => { note(&format!("ERROR {e}")); None } }
}
unsafe fn put(id: u32, what: &[u8; 4], obj: &AnyObject) -> i32 { let p = obj as *const AnyObject; AudioObjectSetPropertyData(id, &sys(what), 0, std::ptr::null(), 8, &p as *const _ as *const c_void) }
unsafe fn desc_of(tap: u32) -> Option<Retained<AnyObject>> { get::<usize>(tap, &sys(b"tdsc")).filter(|p| *p != 0).and_then(|p| Retained::from_raw(p as *mut AnyObject)) }
unsafe fn aggregate(out: u32, tap: &AnyObject, gain: &Arc<Gain>) -> Option<(u32, Option<IoProc>)> {
    let yes = number(1); let uid = text(out, &sys(b"uid "))?; let (subs, main, stacked) = parts(out, &uid); let tap = dict(&[("uid", tap), ("drift", &yes)]);
    static N: AtomicU32 = AtomicU32::new(0); let mine = NSString::from_str(&format!("org.sdm.ensayo.{}.{}", std::process::id(), N.fetch_add(1, Relaxed)));
    let d = dict(&[("uid", &mine), ("name", &NSString::from_str("SDM")), ("master", &main), ("private", &yes), ("stacked", &stacked), ("tapautostart", &yes), ("subdevices", &subs), ("taps", &array(&[&tap]))]);
    let (mut dev, mut run) = (0, None); let e = AudioHardwareCreateAggregateDevice(&*d, &mut dev); if e != 0 { note(&format!("conjunto: {e}")); return None; }
    let e = (AudioDeviceCreateIOProcID(dev, play, Arc::as_ptr(gain) as *mut c_void, &mut run), AudioDeviceStart(dev, run)); if e != (0, 0) { note(&format!("conjunto: {e:?}")); }
    Some((dev, run))
}
const WAYS: [&str; 9] = ["nada", "misma descripción", "otro nombre", "un proceso más o menos", "fuera y dentro de la lista", "otro conjunto, misma escucha", "otra escucha, mismo conjunto", "otro entero", "por aparato, sin remedio"];
fn cure(id: &str, i: usize, k: usize, r: &mut Route) -> String {
    autoreleasepool(|_| unsafe {
        let uid = text(r.tap, &sys(b"tuid")).map(|t| NSString::from_str(&t));
        match i {
            1 => match desc_of(r.tap) { Some(d) => put(r.tap, b"tdsc", &d).to_string(), None => "sin descripción".into() },
            2 => match desc_of(r.tap) { Some(d) => { let _: () = msg_send![&*d, setName: &*NSString::from_str(&format!("SDM {k}"))]; put(r.tap, b"tdsc", &d).to_string() } None => "sin descripción".into() },
            3 => match desc_of(r.tap) { Some(d) => {
                let me = list(SYSTEM, &sys(b"prs#")).into_iter().find(|p| get::<i32>(*p, &sys(b"ppid")) == Some(std::process::id() as i32));
                let mut p = r.procs.clone(); if k % 2 == 0 { p.extend(me); } let n: Vec<_> = p.iter().map(|p| number(*p)).collect(); let a = array(&n.iter().map(|n| &**n).collect::<Vec<_>>());
                let _: () = msg_send![&*d, setProcesses: &*a]; format!("{} {p:?}", put(r.tap, b"tdsc", &d)) } None => "sin descripción".into() },
            4 => { let e = put(r.device, b"tap#", &array(&[])); let e2 = uid.map_or(-1, |u| put(r.device, b"tap#", &array(&[&u]))); format!("{e} {e2}") }
            5 => match uid.and_then(|u| aggregate(r.out, &u, &r.gain)) { Some((dev, run)) => { let (d0, r0) = (std::mem::replace(&mut r.device, dev), std::mem::replace(&mut r.run, run)); AudioDeviceStop(d0, r0); AudioDeviceDestroyIOProcID(d0, r0); AudioHardwareDestroyAggregateDevice(d0).to_string() } None => "no".into() },
            6 => {
                let ids: Vec<_> = r.procs.iter().map(|p| number(*p)).collect(); let ids = array(&ids.iter().map(|n| &**n).collect::<Vec<_>>()); let d: objc2::rc::Allocated<AnyObject> = msg_send![api().unwrap().class, alloc];
                let d: Retained<AnyObject> = msg_send![d, initStereoMixdownOfProcesses: &*ids]; let _: () = msg_send![&*d, setPrivate: Bool::YES]; let _: () = msg_send![&*d, setMuteBehavior: 1isize];
                let u: Retained<AnyObject> = msg_send![&*d, UUID]; let u: Retained<NSString> = msg_send![&*u, UUIDString]; let mut tap = 0;
                let e = (api().unwrap().create_tap)(&*d, &mut tap); let e2 = put(r.device, b"tap#", &array(&[&u])); (api().unwrap().destroy_tap)(std::mem::replace(&mut r.tap, tap)); format!("{e} {e2}")
            }
            7 => match make(id, false) { Some(n) => { drop(std::mem::replace(r, n)); "0".into() } None => "no".into() },
            _ => String::new(),
        }
    })
}
pub fn stress(mode: &str) {
    let p: Vec<&str> = mode.split(':').collect(); let (secs, push, id) = (p[0].parse::<u64>().unwrap(), p[1].to_string(), p[2].to_string()); let t = Instant::now();
    note(&format!("empieza {mode} permiso {}", permit() == Permit::Yes));
    let mut all: Vec<Route> = (0..WAYS.len()).filter_map(|i| make(&id, i == 8)).collect(); if all.len() != WAYS.len() { note("FIN faltan caminos"); return; }
    let mut sum = vec![(0u32, 0u32, 0.0f64, 0.0f64); WAYS.len()]; nap(1500);
    let loud = |all: &Vec<Route>| all.iter().map(|r| r.gain.loud.load(Relaxed)).collect::<Vec<_>>();
    let hear = |all: &Vec<Route>, ms: u64| { let a = loud(all); nap(ms); loud(all).iter().zip(&a).map(|(b, a)| b != a).collect::<Vec<_>>() };
    let mut k = 0;
    while t.elapsed() < Duration::from_secs(secs) {
        k += 1; let ms = [25u64, 60, 100, 160][k % 4]; let pid = get::<i32>(all[0].procs[0], &sys(b"ppid")).unwrap_or(0);
        if push == "m" { unsafe { libc::kill(pid, libc::SIGSTOP); } nap(ms); unsafe { libc::kill(pid, libc::SIGCONT); } nap(300); } else { nap(3000); }
        let ok = hear(&all, 150); if ok.iter().all(|x| *x) { if push == "m" { note(&format!("empujón {k} de {ms} ms: todos siguen")); nap(700); } continue; }
        note(&format!("empujón {k} de {ms} ms: mudos {:?}", ok.iter().enumerate().filter(|x| !x.1).map(|x| WAYS[x.0]).collect::<Vec<_>>()));
        let mut at = vec![0.0; WAYS.len()]; let mut said = vec![String::new(); WAYS.len()]; let mut back = vec![0.0; WAYS.len()]; let mut was = loud(&all);
        for i in 0..WAYS.len() { if !ok[i] { let a = stamp(); said[i] = cure(&id, i, k, &mut all[i]); at[i] = a; sum[i].2 += stamp() - a; was[i] = all[i].gain.loud.load(Relaxed); } }
        let end = stamp() + 0.9; while stamp() < end { nap(5); for i in 0..WAYS.len() { if !ok[i] && back[i] == 0.0 && all[i].gain.loud.load(Relaxed) > was[i] { back[i] = stamp(); } } }
        let now = hear(&all, 150);
        for i in 0..WAYS.len() { if !ok[i] { sum[i].0 += 1; if now[i] { sum[i].1 += 1; sum[i].3 += (back[i] - at[i]).max(0.0); } note(&format!("   {} → {} ({:.0} ms) {}", WAYS[i], if now[i] { "SUENA" } else { "mudo" }, (back[i] - at[i]).max(0.0) * 1000.0, said[i])); } }
        for i in 0..WAYS.len() { if !now[i] { if let Some(n) = make(&id, i == 8) { all[i] = n; } } } nap(900);
        if hear(&all, 150).iter().any(|x| !x) { note("alguno no ha vuelto ni haciéndolo de nuevo"); }
    }
    for i in 0..WAYS.len() { let s = sum[i]; note(&format!("RESUMEN {}: vuelve {} de {} · hacerlo cuesta {:.0} ms · suena a los {:.0} ms", WAYS[i], s.1, s.0, s.2 * 1000.0 / s.0.max(1) as f64, s.3 * 1000.0 / s.1.max(1) as f64)); }
    note("FIN");
}
