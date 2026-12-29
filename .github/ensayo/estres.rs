
// ---- SOLO PARA EL ENSAYO: si un camino se queda mudo, qué se oye por otros sitios y qué lo arregla.
thread_local! { static LIVE: std::cell::Cell<Option<bool>> = const { std::cell::Cell::new(None) }; }
fn two() -> bool { static T: OnceLock<bool> = OnceLock::new(); *T.get_or_init(|| std::env::var("SDM_DOS").is_ok_and(|v| v == "1")) }
fn note(s: &str) {
    use std::io::Write;
    let t = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_millis();
    if let Ok(mut f) = std::fs::OpenOptions::new().create(true).append(true).open("/tmp/estres.txt") { let _ = f.write_all(format!("{}.{:03} {s}\n", t / 1000, t % 1000).as_bytes()); }
}
/// ¿Llega sonido al final de esos `ms`? (por el camino, y por la segunda escucha)
fn alive(g: &Gain, ms: u64) -> (bool, String) {
    let (t, a, mut b, mut last) = (Instant::now(), (g.calls.load(Relaxed), g.loud.load(Relaxed), g.loud2.load(Relaxed)), g.loud.load(Relaxed), 0);
    while t.elapsed() < Duration::from_millis(ms) { std::thread::sleep(Duration::from_millis(10)); let l = g.loud.load(Relaxed); if l != b { (b, last) = (l, t.elapsed().as_millis() as u64); } }
    (last + 150 > ms, format!("[en {ms} ms: llamadas {} con sonido {} (el último a los {last}) por la segunda {}]", g.calls.load(Relaxed) - a.0, b - a.1, g.loud2.load(Relaxed) - a.2))
}
fn examine(id: &str, r: &mut Route) {
    let (l, now) = (r.gain.loud.load(Relaxed), Instant::now());
    if l != r.seen.0 { r.seen = (l, now); }
    let on: Vec<_> = r.procs.iter().map(|p| get::<u32>(*p, &sys(b"piro")).unwrap_or(9)).collect();
    if !on.contains(&1) { r.seen.1 = now; }
    if r.examined || now - r.seen.1 < Duration::from_millis(500) { return; }
    r.examined = true;
    let (ok, a) = alive(&r.gain, 150);
    note(&format!("MUDO {id}: hecho hace {} ms, callado hace {} ms. En total llamadas {} con sonido {} por la segunda {} · {a} {}", r.born.elapsed().as_millis(), r.seen.1.elapsed().as_millis(), r.gain.calls.load(Relaxed), l, r.gain.loud2.load(Relaxed), if ok { "YA SUENA" } else { "" }));
    let s = Sound { app: App { id: id.into(), name: id.into(), vol: 1.0, muted: false }, procs: r.procs.clone(), device: Some(r.out) };
    let out = r.out; let new = |live: bool| { LIVE.with(|l| l.set(Some(live))); let n = Route::new(&s, out, 0.25); LIVE.with(|l| l.set(None)); n };
    match new(false) { Ok(o) => note(&format!("  otro que solo escucha, con el mudo puesto: {:?} · el mudo: {:?}", alive(&o.gain, 500), alive(&r.gain, 100))), Err(e) => note(&e) }
    let way = std::process::id() % 2;
    for w in [["parar y arrancar", "otro en su sitio", "soltar, esperar y otro"], ["otro en su sitio", "parar y arrancar", "soltar, esperar y otro"]][way as usize] {
        match w {
            "parar y arrancar" => unsafe { let e = (AudioDeviceStop(r.device, r.run), AudioDeviceStart(r.device, r.run)); if e != (0, 0) { note(&format!("{e:?}")); } },
            "otro en su sitio" => match new(true) { Ok(mut n) => { n.examined = true; drop(std::mem::replace(r, n)) } Err(e) => note(&e) },
            _ => {
                let gain = Gain { want: AtomicU32::new(0), now: AtomicU32::new(0), heard: AtomicBool::new(false), calls: AtomicU32::new(0), loud: AtomicU32::new(0), loud2: AtomicU32::new(0), live: true, left: 0, right: 1 };
                let none = Route { tap: 0, device: 0, run: None, gain: Arc::new(gain), procs: s.procs.clone(), out, rate: 0.0, born: Instant::now(), quiet: None, resting: false, seen: (0, Instant::now()), examined: true, tap2: 0 };
                drop(std::mem::replace(r, none)); std::thread::sleep(Duration::from_millis(300)); match new(true) { Ok(mut n) => { n.examined = true; *r = n; } Err(e) => note(&e) }
            }
        }
        let (ok, a) = alive(&r.gain, 500); note(&format!("  arreglo «{w}»: {} {a}", if ok { "SÍ" } else { "no" })); if ok { break; }
    }
    note("FIN DEL EXAMEN");
}
