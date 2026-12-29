
// ---- SOLO PARA EL ENSAYO: ¿hay algo que distinga «el programa está callado» de «macOS ha dejado de dar su sonido»?
fn stamp() -> f64 { std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_micros() as f64 / 1e6 }
fn note(s: &str) {
    use std::io::Write;
    if let Ok(mut f) = std::fs::OpenOptions::new().create(true).append(true).open("/tmp/estres.txt") { let _ = f.write_all(format!("{:.3} {s}\n", stamp()).as_bytes()); }
}
fn nap(ms: u64) { std::thread::sleep(Duration::from_millis(ms)); }
#[repr(C)]
struct Stamp { sample: f64, host: u64, rate: f64, word: u64, smpte: [u32; 6], flags: u32, zero: u32 }
#[derive(Clone, Copy, Default)]
struct Rec { t: f64, input: f64, host: u64, rate: f64, flags: u32, output: f64, oflags: u32, now: f64, count: u32, bytes: u32, null: bool, bits: u32, loud: bool }
static RING: Mutex<Vec<Rec>> = Mutex::new(Vec::new());
static HEAR: Mutex<Vec<(f64, u32, String)>> = Mutex::new(Vec::new());
unsafe extern "C" fn spy(dev: u32, now: *const c_void, input: *const Buffers, it: *const c_void, output: *mut Buffers, ot: *const c_void, data: *mut c_void) -> i32 {
    let (n, i, o) = (&*(now as *const Stamp), &*(it as *const Stamp), &*(ot as *const Stamp)); let all = Buffers::all(input);
    let mut r = Rec { t: stamp(), input: i.sample, host: i.host, rate: i.rate, flags: i.flags, output: o.sample, oflags: o.flags, now: n.sample, count: all.len() as u32, null: true, ..Default::default() };
    if let Some(b) = all.last() { r.bytes = b.bytes; r.null = b.data.is_null(); if !r.null { for s in std::slice::from_raw_parts(b.data, b.bytes as usize / 4) { r.bits |= s.to_bits(); r.loud |= s.abs() > 1e-6; } } }
    if let Ok(mut g) = RING.try_lock() { if g.len() > 4000 { g.drain(..2000); } g.push(r); }
    play(dev, now, input, it, output, ot, data)
}
fn four(c: u32) -> String { c.to_be_bytes().iter().map(|b| if (32..127).contains(b) { *b as char } else { '?' }).collect() }
unsafe extern "C" fn heard_that(id: u32, n: u32, a: *const Address, _: *mut c_void) -> i32 {
    let s: Vec<String> = std::slice::from_raw_parts(a, n as usize).iter().map(|a| format!("{}/{}/{}", four(a.selector), four(a.scope), a.element)).collect();
    if let Ok(mut g) = HEAR.lock() { g.push((stamp(), id, s.join(" "))); } 0
}
fn span(v: impl Iterator<Item = f64>) -> String { let v: Vec<f64> = v.collect(); if v.is_empty() { return "-".into(); } let (a, b) = v.iter().fold((f64::MAX, f64::MIN), |m, x| (m.0.min(*x), m.1.max(*x))); if a == b { format!("{a}") } else { format!("{a}..{b}") } }
fn set(v: impl Iterator<Item = u32>) -> String { let mut v: Vec<u32> = v.collect(); v.sort(); v.dedup(); format!("{v:x?}") }
fn window(what: &str, ms: u64) {
    if let Ok(mut g) = RING.lock() { g.clear(); } nap(ms); let r = RING.lock().unwrap().clone();
    note(&format!("{what:<14} n {} fuertes {} · entrada: banderas {} paso {} ritmo {} · salida-entrada {} banderas {} · ahora-entrada {} · trozos {} bytes {} nulo {} bits {:x}", r.len(), r.iter().filter(|r| r.loud).count(), set(r.iter().map(|r| r.flags)), span(r.windows(2).map(|w| w[1].input - w[0].input)), span(r.iter().map(|r| r.rate)), span(r.iter().map(|r| r.output - r.input)), set(r.iter().map(|r| r.oflags)), span(r.iter().map(|r| (r.now - r.input).round())), set(r.iter().map(|r| r.count)), set(r.iter().map(|r| r.bytes)), r.iter().any(|r| r.null), r.iter().fold(0, |b, r| b | r.bits)));
}
extern "C" {
    fn AudioObjectGetPropertyDataSize(id: u32, a: *const Address, qsize: u32, q: *const c_void, size: *mut u32) -> i32;
    fn AudioObjectGetPropertyData(id: u32, a: *const Address, qsize: u32, q: *const c_void, size: *mut u32, data: *mut c_void) -> i32;
}
const ALL: &[u32] = &[0x2a2a2a2a,0x61636c6b,0x61636f6d,0x61677270,0x616b696e,0x616d7374,0x61706364,0x6170706d,0x61737274,0x61746170,0x62627664,0x62627673,0x62636c23,0x62636c73,0x6263766c,0x62647623,0x62686175,0x62686d69,0x62687669,0x62696470,0x626f7823,0x6270726f,0x6273697a,0x62737a23,0x62756964,0x62767466,0x62786f66,0x62786f6e,0x63616767,0x63617070,0x63636e6d,0x63646576,0x63656c6d,0x63686e6d,0x636c6173,0x636c6970,0x636c6b23,0x636c6b64,0x636c6b6b,0x636c6f6b,0x636e6e6d,0x63736323,0x6373636b,0x6373636e,0x63736370,0x63737263,0x63737462,0x6374726c,0x63756964,0x63757374,0x63766172,0x64496e20,0x644f7574,0x64616767,0x64623276,0x64636832,0x64646576,0x64657623,0x64666c74,0x64696666,0x64726671,0x64726674,0x64756964,0x656e6423,0x65756964,0x6673697a,0x66737a23,0x6677766e,0x676f696e,0x676f6e65,0x67727570,0x6869646e,0x68697023,0x68697066,0x686f6772,0x69636f6e,0x6964656e,0x696e6f74,0x69737562,0x6a61636b,0x6c63636e,0x6c636472,0x6c636476,0x6c63686e,0x6c636e6c,0x6c636e6e,0x6c637376,0x6c697361,0x6c697372,0x6c69766e,0x6c6d616b,0x6c6d6f64,0x6c6e616d,0x6c73636e,0x6c736e62,0x6c746e63,0x6d61696e,0x6d616b72,0x6d617374,0x6d646423,0x6d646473,0x6d69783f,0x6d737023,0x6d73706e,0x6d756964,0x6d757465,0x6d766423,0x6d766462,0x6d767363,0x6d767466,0x6e616d65,0x6e637963,0x6e6c7623,0x6e6c766c,0x6e737223,0x6e737274,0x6f696e6b,0x6f706c67,0x6f737767,0x6f766572,0x6f776e64,0x70626964,0x70647623,0x70667420,0x70667423,0x7066743f,0x70667461,0x7066746d,0x7068616e,0x70687369,0x70696269,0x70696964,0x7069723f,0x70697269,0x7069726f,0x706c6723,0x706c7567,0x706d696e,0x706d7574,0x706f7768,0x70706964,0x70726976,0x70727323,0x72627566,0x72657363,0x72657366,0x72696e67,0x726e6c70,0x72737263,0x734f7574,0x73616374,0x73616674,0x73636169,0x73636369,0x7363686e,0x7363696e,0x73643276,0x73646972,0x73647272,0x73647276,0x73666d23,0x73666d3f,0x73666d61,0x73666d6d,0x73666d74,0x736c6179,0x736c6570,0x736d7574,0x736e756d,0x736f6c6f,0x7370616e,0x73706363,0x73706376,0x73706e23,0x73726e64,0x73727374,0x73736323,0x7373636b,0x7373636e,0x73737263,0x73746476,0x73746d23,0x73746d6f,0x73747064,0x73757365,0x73763264,0x73766423,0x73766c64,0x73766c6d,0x73767466,0x74616c62,0x74617023,0x74647363,0x7465726d,0x74666d74,0x74687273,0x74687275,0x746d6723,0x74707323,0x7472616e,0x74756964,0x75696420,0x75696462,0x75696463,0x75696464,0x75696474,0x756e6c64,0x76326462,0x76416453,0x76646223,0x766f6c64,0x766f6c6d,0x786c7463];
type Props = HashMap<(String, u32, u32), Vec<u8>>;
fn look(ids: &[(String, u32)]) -> Props {
    let mut m = HashMap::new();
    for (name, id) in ids { for sel in ALL { for scope in [GLOBAL, INPUT, OUTPUT] { unsafe {
        let a = Address { selector: *sel, scope, element: 0 }; let mut n = 0u32; if AudioObjectGetPropertyDataSize(*id, &a, 0, std::ptr::null(), &mut n) != 0 || n == 0 || n > 4096 { continue; }
        let mut v = vec![0u8; n as usize]; if AudioObjectGetPropertyData(*id, &a, 0, std::ptr::null(), &mut n, v.as_mut_ptr() as *mut c_void) == 0 { v.truncate(n as usize); m.insert((name.clone(), *sel, scope), v); }
    } } } }
    m
}
/// Lo que no cambia de una mirada a otra en el mismo estado.
fn props(ids: &[(String, u32)]) -> Props { let (a, b) = (look(ids), look(ids)); a.into_iter().filter(|(k, v)| b.get(k) == Some(v)).collect() }
fn differ(what: &str, a: &Props, b: &Props, volatile: &mut Vec<(String, u32, u32)>, learn: bool) {
    let mut out = Vec::new();
    for (k, v) in a { if let Some(w) = b.get(k) { if v != w { if learn { volatile.push(k.clone()); } else if !volatile.contains(k) { out.push(format!("{} {}/{}: {} → {}", k.0, four(k.1), four(k.2), hex(v), hex(w))); } } } else if !learn && !volatile.contains(k) { out.push(format!("{} {}/{}: ya no (o cambia sola)", k.0, four(k.1), four(k.2))); } }
    if !learn { out.sort(); note(&format!("{what}: {} propiedades miradas, distintas {}: {}", a.len(), out.len(), out.join(" | ").chars().take(1500).collect::<String>())); }
}
fn hex(v: &[u8]) -> String { v.iter().rev().take(16).map(|b| format!("{b:02x}")).collect() }
fn make(id: &str) -> Option<Route> {
    let s = programs().into_iter().find(|s| s.app.id == id && !s.procs.is_empty())?;
    let out = s.device.or(get::<u32>(SYSTEM, &sys(b"dOut")).filter(|d| *d != 0))?; HEARD.store(true, Relaxed);
    match Route::new(&s, out, 0.1) { Ok(r) => Some(r), Err(e) => { note(&format!("ERROR {e}")); None } }
}
fn objects(r: &Route) -> Vec<(String, u32)> {
    let mut v = vec![("sistema".to_string(), SYSTEM), ("salida".into(), r.out), ("escucha".into(), r.tap), ("conjunto".into(), r.device)];
    for p in &r.procs { v.push(("programa".into(), *p)); }
    for (n, d) in [("salida", r.out), ("conjunto", r.device)] { for (w, sel, sc) in [("trozo", b"stm#", INPUT), ("trozo", b"stm#", OUTPUT), ("suyo", b"ownd", GLOBAL), ("escuchas", b"atap", GLOBAL)] { for (i, o) in list(d, &Address { selector: code(sel), scope: sc, element: 0 }).into_iter().enumerate() { if !v.iter().any(|x| x.1 == o) { v.push((format!("{n}.{w}{i}"), o)); } } } }
    v
}
fn push(kind: &str, pid: i32, ms: u64) {
    if kind.starts_with('m') { unsafe { libc::kill(pid, libc::SIGSTOP); } nap(ms); unsafe { libc::kill(pid, libc::SIGCONT); } return; }
    let n = || std::fs::read_to_string("/tmp/empujado.txt").unwrap_or_default(); let was = n(); note(&format!("EMPUJA {ms}")); let t = Instant::now(); while n() == was && t.elapsed() < Duration::from_secs(5) { nap(20); }
}
pub fn stress(mode: &str) {
    let p: Vec<&str> = mode.split(':').collect(); let (secs, kind, id) = (p[0].parse::<u64>().unwrap(), p[1].to_string(), p[2].to_string()); let t = Instant::now();
    note(&format!("empieza {mode} permiso {}", permit() == Permit::Yes));
    while permit() != Permit::Yes { if t.elapsed() > Duration::from_secs(60) { note("FIN sin permiso"); return; } nap(500); }
    note("con permiso"); let any = Address { selector: code(b"****"), scope: code(b"****"), element: u32::MAX }; let mut watched: Vec<u32> = Vec::new();
    let Some(mut r) = make(&id) else { note("FIN sin camino"); return }; let pid = get::<i32>(r.procs[0], &sys(b"ppid")).unwrap_or(0);
    let hearing = |r: &Route, ms: u64| { let a = r.gain.loud.load(Relaxed); nap(ms); r.gain.loud.load(Relaxed) != a };
    let sig = |s: i32| unsafe { libc::kill(pid, s); }; let (mut volatile, mut round, mut tally) = (Vec::new(), 0, HashMap::<String, (u32, u32, f64)>::new());
    while t.elapsed() < Duration::from_secs(secs) {
        round += 1; let ids = objects(&r); if round < 3 { note(&format!("objetos {ids:?}")); }
        for (n, i) in &ids { if !watched.contains(i) { let e = unsafe { AudioObjectAddPropertyListener(*i, &any, heard_that, std::ptr::null_mut()) }; if round == 1 { note(&format!("avisos de {n} {i}: {e}")); } watched.push(*i); } }
        nap(1200); if !hearing(&r, 150) { note("no suena al empezar"); drop(r); nap(300); let Some(n) = make(&id) else { note("FIN sin camino"); return }; r = n; continue; }
        window("SONANDO", 600); let a = props(&ids); if round == 1 { nap(500); let b = props(&ids); differ("", &a, &b, &mut volatile, true); }
        sig(libc::SIGUSR2); nap(250); window("CALLADO", 600); let b = props(&ids); differ("sonando → callado", &a, &b, &mut volatile, false); sig(libc::SIGUSR2); nap(400);
        if round % 4 == 1 { sig(libc::SIGUSR1); nap(1500); window("EN PAUSA", 400); let c = props(&ids); differ("sonando → en pausa", &a, &c, &mut volatile, false); sig(libc::SIGUSR1); nap(1000); }
        if !hearing(&r, 150) { note("se ha quedado mudo sin empujar"); }
        if let Ok(mut g) = HEAR.lock() { g.clear(); } if let Ok(mut g) = RING.lock() { g.clear(); }
        let mut dead = !hearing(&r, 150); let mut k = 0;
        while !dead && k < 25 { k += 1; push(&kind, pid, [60u64, 100, 160, 30][k % 4]); nap(400); dead = !hearing(&r, 150) && { nap(400); !hearing(&r, 150) }; }
        if !dead { note("no se queda mudo con 25 empujones"); continue; }
        let rec = RING.lock().unwrap().clone(); let last = rec.iter().rev().find(|r| r.loud).map_or(0.0, |r| r.t); note(&format!("MUERE con el empujón {k}, último sonido {last:.3}"));
        let odd: Vec<String> = rec.windows(2).filter(|w| w[1].t > last - 0.6 && (w[1].input - w[0].input != w[0].bytes as f64 / 8.0 || w[1].t - w[0].t > 0.03 || w[1].flags != w[0].flags)).map(|w| format!("{:+.3}: paso {} en {:.0} ms, banderas {:x}→{:x}", w[1].t - last, w[1].input - w[0].input, (w[1].t - w[0].t) * 1000.0, w[0].flags, w[1].flags)).take(8).collect(); note(&format!("   saltos: {}", odd.join(" | ")));
        let h = HEAR.lock().unwrap().clone(); let near: Vec<String> = h.iter().filter(|h| (h.0 - last).abs() < 1.5).map(|h| format!("{:+.3} {} {}", h.0 - last, ids.iter().find(|i| i.1 == h.1).map_or("?", |i| &i.0), h.2)).take(20).collect(); note(&format!("   avisos ({} en total, {} cerca): {}", h.len(), near.len(), near.join(" | ")));
        window("MUDO", 600); let d = props(&ids); differ("sonando → mudo", &a, &d, &mut volatile, false); differ("callado → mudo", &b, &d, &mut volatile, false);
        sig(libc::SIGUSR2); nap(250); window("MUDO, CALLADO", 400); sig(libc::SIGUSR2); nap(250);
        // Remedios, por turnos.
        let way = ["otro entero", "otra escucha, mismo conjunto"][round % 2]; let was = r.gain.loud.load(Relaxed); let at = Instant::now();
        let from = if round % 2 == 0 { match make(&id) { Some(n) => { drop(std::mem::replace(&mut r, n)); 0 } None => { note("ERROR al rehacer"); was } } } else { other_tap(&mut r); was };
        let made = at.elapsed(); let mut back = None; while at.elapsed() < Duration::from_secs(3) { if r.gain.loud.load(Relaxed) > from { back = Some(at.elapsed()); break; } nap(3); }
        note(&format!("REMEDIO {way}: hecho en {} ms, {}", made.as_millis(), back.map_or("NO VUELVE".into(), |b| format!("suena a los {} ms", b.as_millis()))));
        let s = tally.entry(way.into()).or_default(); s.0 += 1; if let Some(b) = back { s.1 += 1; s.2 += b.as_secs_f64() * 1000.0; } else { drop(r); nap(300); let Some(n) = make(&id) else { note("FIN sin camino"); return }; r = n; }
    }
    for (w, s) in &tally { note(&format!("RESUMEN {w}: vuelve {} de {} · suena a los {:.0} ms", s.1, s.0, s.2 / s.1.max(1) as f64)); }
    note("FIN");
}
fn other_tap(r: &mut Route) {
    autoreleasepool(|_| unsafe {
        let ids: Vec<_> = r.procs.iter().map(|p| number(*p)).collect(); let ids = array(&ids.iter().map(|n| &**n).collect::<Vec<_>>()); let d: objc2::rc::Allocated<AnyObject> = msg_send![api().unwrap().class, alloc];
        let d: Retained<AnyObject> = msg_send![d, initStereoMixdownOfProcesses: &*ids]; let _: () = msg_send![&*d, setPrivate: Bool::YES]; let _: () = msg_send![&*d, setMuteBehavior: 1isize];
        let u: Retained<AnyObject> = msg_send![&*d, UUID]; let u: Retained<NSString> = msg_send![&*u, UUIDString]; let mut tap = 0; let e = (api().unwrap().create_tap)(&*d, &mut tap); let l = array(&[&u]); let p = &*l as *const AnyObject;
        let e2 = AudioObjectSetPropertyData(r.device, &sys(b"tap#"), 0, std::ptr::null(), 8, &p as *const _ as *const c_void); (api().unwrap().destroy_tap)(std::mem::replace(&mut r.tap, tap)); if (e, e2) != (0, 0) { note(&format!("ERROR {e} {e2}")); }
    })
}
