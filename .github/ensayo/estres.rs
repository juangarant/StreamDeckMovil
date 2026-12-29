
// ---- SOLO PARA EL ENSAYO: varios caminos distintos a la vez sobre el mismo programa, con empujones; cuáles se quedan mudos y cuándo.
thread_local! { static OPT: std::cell::Cell<Opt> = const { std::cell::Cell::new(Opt { live: true, drift: 1, auto: 1, two: false }) }; }
#[derive(Clone, Copy)]
struct Opt { live: bool, drift: u32, auto: u32, two: bool }
fn opt() -> Opt { OPT.with(|o| o.get()) }
fn stamp() -> f64 { std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_micros() as f64 / 1e6 }
fn note(s: &str) {
    use std::io::Write;
    if let Ok(mut f) = std::fs::OpenOptions::new().create(true).append(true).open("/tmp/estres.txt") { let _ = f.write_all(format!("{:.3} {s}\n", stamp()).as_bytes()); }
}
fn nap(ms: u64) { std::thread::sleep(Duration::from_millis(ms)); }
struct One { name: &'static str, o: Opt, r: Option<Route>, loud: u32, loud2: u32, at: f64, at2: f64, born: f64, dead: bool, deaths: u32, life: f64 }
fn make(id: &str, o: Opt) -> Option<Route> {
    let s = programs().into_iter().find(|s| s.app.id == id && !s.procs.is_empty())?;
    let out = s.device.or(get::<u32>(SYSTEM, &sys(b"dOut")).filter(|d| *d != 0))?;
    OPT.with(|c| c.set(o));
    match Route::new(&s, out, 0.1) { Ok(r) => Some(r), Err(e) => { note(&format!("ERROR {e}")); None } }
}
pub fn stress(mode: &str) {
    let p: Vec<&str> = mode.split(':').collect(); let (secs, push, id) = (p[0].parse::<u64>().unwrap(), p[1].to_string(), p[2].to_string());
    note(&format!("empieza {mode} permiso {}", permit() == Permit::Yes));
    let of = |live, drift, auto, two| Opt { live, drift, auto, two };
    let mut all: Vec<One> = [("como ahora", of(true, 1, 1, false)), ("sin ajuste de reloj", of(true, 0, 1, false)), ("sin esperar", of(true, 1, 0, false)), ("con dos escuchas", of(true, 1, 1, true)), ("solo escucha", of(false, 1, 1, false)), ("solo escucha, sin ajuste ni espera", of(false, 0, 0, false))]
        .into_iter().map(|(name, o)| One { name, o, r: None, loud: 0, loud2: 0, at: 0.0, at2: 0.0, born: 0.0, dead: false, deaths: 0, life: 0.0 }).collect();
    let (t, mut pushed, mut k, mut last) = (Instant::now(), Instant::now(), 0u64, String::from("nada"));
    while t.elapsed() < Duration::from_secs(secs) {
        let states = |all: &Vec<One>| all.iter().map(|x| format!("{}{}", if x.dead { "MUDO " } else { "" }, x.name)).collect::<Vec<_>>().join(" · ");
        for i in 0..all.len() {
            let now = stamp();
            if all[i].r.is_none() { let (r, x) = (make(&id, all[i].o), &mut all[i]); (x.r, x.loud, x.loud2, x.at, x.at2, x.born, x.dead) = (r, 0, 0, stamp() + 0.4, stamp() + 0.4, stamp(), false); continue; }
            let x = &mut all[i]; let g = x.r.as_ref().unwrap().gain.clone(); let (l, l2) = (g.loud.load(Relaxed), g.loud2.load(Relaxed));
            if l != x.loud { if x.dead { note(&format!("REVIVE {} a los {:.0} ms", x.name, (now - x.at) * 1000.0)); x.dead = false; } (x.loud, x.at) = (l, now.max(x.at)); }
            if l2 != x.loud2 { (x.loud2, x.at2) = (l2, now.max(x.at2)); }
            if x.o.two && !x.dead && now - x.at2 > 0.3 && now - x.at2 < 0.33 { note(&format!("la segunda escucha se queda muda (la primera hace {:.0} ms)", (now - x.at) * 1000.0)); }
            if !x.dead && now - x.at > 0.25 {
                (x.dead, x.deaths) = (true, x.deaths + 1); x.life += x.at - x.born; let c = g.calls.load(Relaxed);
                let (a, b) = (format!("MUERE {} ÚLTIMO {:.3} vivió {:.2} s, llamadas {c} con sonido {l} · la segunda hace {:.0} ms · último empujón {last} hace {} ms", x.name, x.at, x.at - x.born, (now - x.at2) * 1000.0, pushed.elapsed().as_millis()), states(&all)); note(&format!("{a} · {b}"));
            } else if x.dead && now - x.at > 1.6 { let n = make(&id, x.o); drop(std::mem::replace(&mut x.r, n)); (x.loud, x.loud2, x.at, x.at2, x.born, x.dead) = (0, 0, stamp() + 0.4, stamp() + 0.4, stamp(), false); }
        }
        if push != "n" && pushed.elapsed() > Duration::from_millis(2500) && all.iter().all(|x| !x.dead) {
            k += 1; let ms = [15u64, 40, 90, 160, 300, 700][k as usize % 6]; pushed = Instant::now(); last = format!("{push} {ms} ms");
            match push.as_str() {
                "s" => for x in &all { if let Some(r) = &x.r { r.gain.stall.store(ms as u32, Relaxed); } }, // el hilo del sonido de SDM se para
                "m" => if let Some(pid) = all[0].r.as_ref().and_then(|r| get::<i32>(r.procs[0], &sys(b"ppid"))) { unsafe { libc::kill(pid, libc::SIGSTOP); } nap(ms); unsafe { libc::kill(pid, libc::SIGCONT); } for x in &mut all { x.at = x.at.max(stamp()); x.at2 = x.at2.max(stamp()); } }, // el programa se para
                _ => {}
            }
        }
        nap(10);
    }
    for x in &all { note(&format!("RESUMEN {}: {} veces mudo · {:.0} s oyendo", x.name, x.deaths, x.life + if x.dead { 0.0 } else { stamp() - x.born })); }
    note("FIN");
}
