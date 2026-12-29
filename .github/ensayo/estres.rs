
// ---- SOLO PARA EL ENSAYO: provocar que un camino se quede mudo, muchas veces, y ver qué lo causa y qué lo arregla.
thread_local! { static LIVE: std::cell::Cell<Option<bool>> = const { std::cell::Cell::new(None) }; static DRIFT: std::cell::Cell<u32> = const { std::cell::Cell::new(1) }; }
fn note(s: &str) {
    use std::io::Write;
    let t = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_millis();
    if let Ok(mut f) = std::fs::OpenOptions::new().create(true).append(true).open("/tmp/estres.txt") { let _ = f.write_all(format!("{}.{:03} {s}\n", t / 1000, t % 1000).as_bytes()); }
}
fn nap(ms: u64) { std::thread::sleep(Duration::from_millis(ms)); }
fn make(id: &str, live: bool) -> Option<Route> {
    for _ in 0..40 {
        let s = programs().into_iter().find(|s| s.app.id == id && !s.procs.is_empty());
        let main = get::<u32>(SYSTEM, &sys(b"dOut")).filter(|d| *d != 0);
        if let Some((s, out)) = s.and_then(|s| { let o = s.device.or(main)?; Some((s, o)) }) {
            LIVE.with(|l| l.set(Some(live)));
            match Route::new(&s, out, 0.25) { Ok(r) => return Some(r), Err(e) => note(&format!("{id} ERROR {e}")) }
        }
        nap(100);
    }
    note(&format!("{id} no está")); None
}
/// ¿Sigue llegando sonido al cabo de `ms`? Y lo que se ha visto.
fn alive(r: &Route, ms: u64) -> (bool, String) {
    let (t, look) = (Instant::now(), || (r.gain.calls.load(Relaxed), r.gain.loud.load(Relaxed))); let (first, mut was, mut last, mut start) = (look(), look(), 0, None);
    while t.elapsed() < Duration::from_millis(ms) { nap(10); let l = look(); if l.1 != was.1 { last = t.elapsed().as_millis() as u64; start.get_or_insert(last); } was = l; }
    let on: Vec<_> = r.procs.iter().map(|p| get::<u32>(*p, &sys(b"piro")).unwrap_or(9)).collect();
    (start.is_some() && ms - last < 150, format!("en {ms} ms: llamadas {} con sonido {} (del {:?} al {last}) suena {on:?}", was.0 - first.0, was.1 - first.1, start))
}
fn one(id: &str, v: char, k: usize) -> Option<bool> {
    let t = Instant::now();
    if v == 'K' { // otro SDM que se cae con un camino puesto
        let _ = std::process::Command::new(std::env::current_exe().ok()?).env("SDM_STRESS", format!("hijo:{id}")).status(); nap([0, 100, 300, 600, 900][k % 5]);
    }
    DRIFT.with(|d| d.set((v != 'F') as u32));
    let r = if v == 'D' { make(id, true)? } else {
        let p = make(id, false)?; let w = Instant::now();
        while !p.gain.heard.load(Relaxed) && w.elapsed() < Duration::from_millis(1500) { nap(10); }
        if !p.gain.heard.load(Relaxed) { note(&format!("{id} {v} DE PRUEBA SIN SONIDO {}", alive(&p, 500).1)); }
        nap((k as u64 * 7) % 50);
        if v == 'B' { let r = make(id, true)?; drop(p); r } else { drop(p); if v == 'C' { nap(300); } make(id, true)? }
    };
    let made = t.elapsed().as_millis(); let (ok, seen) = alive(&r, 700);
    if ok { drop(r); nap(40 + (k as u64 * 13) % 90); return Some(true); }
    note(&format!("{id} {v} MUDO (vez {k}, hecho en {made} ms) {seen}")); let mut r = r;
    for (i, w) in [["parar y arrancar", "otro y soltar este", "soltar este y otro", "otra vez"], ["otro y soltar este", "parar y arrancar", "soltar este y otro", "otra vez"], ["esperar", "otro y soltar este", "soltar este y otro", "otra vez"]][k % 3].iter().enumerate() {
        match *w {
            "esperar" => {}
            "parar y arrancar" => unsafe { AudioDeviceStop(r.device, r.run); AudioDeviceStart(r.device, r.run); },
            "otro y soltar este" => { let n = make(id, true)?; drop(std::mem::replace(&mut r, n)); }
            _ => { drop(r); nap(300); r = make(id, true)?; }
        }
        let (ok, seen) = alive(&r, 700); note(&format!("{id} {v} arreglo {i} «{w}»: {} {seen}", if ok { "SÍ" } else { "no" }));
        if ok { break; }
    }
    Some(false)
}
pub fn stress(mode: &str) {
    if let Some(id) = mode.strip_prefix("hijo:") { let r = make(id, true); nap(300); if r.is_some() { unsafe { libc::raise(libc::SIGKILL); } } return; }
    // segundos:variantes:programa,programa
    let p: Vec<&str> = mode.split(':').collect(); let (secs, vars) = (p[0].parse::<u64>().unwrap(), p[1].to_string());
    note(&format!("empieza {mode} permiso {}", permit() == Permit::Yes));
    let all: Vec<_> = p[2].split(',').map(|id| { let (id, vars) = (id.to_string(), vars.clone()); std::thread::spawn(move || {
        let (t, mut n, v) = (Instant::now(), std::collections::BTreeMap::<char, (u32, u32)>::new(), vars.chars().collect::<Vec<_>>());
        for k in 0.. { if t.elapsed() > Duration::from_secs(secs) { break; } let c = v[k % v.len()]; match one(&id, c, k / v.len()) { Some(ok) => { let e = n.entry(c).or_default(); e.0 += 1; e.1 += !ok as u32; } None => nap(500) } }
        note(&format!("RESUMEN {id} {n:?}"));
    }) }).collect();
    for t in all { let _ = t.join(); }
    note("FIN");
}
