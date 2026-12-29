# Solo para el ensayo: cuenta si llega el sonido por cada camino, lo apunta, y prueba qué lo arregla si no llega. SDM_AUTO=0: arranca ya, sin esperar al programa.
p = "desktop/src/mixer_mac.rs"; s = open(p, encoding="utf8").read()
def c(a, b, n=1):
    global s; assert s.count(a) == n, (a, s.count(a)); s = s.replace(a, b)
c("    heard: AtomicBool,\n", "    heard: AtomicBool,\n    calls: AtomicU32,\n    loud: AtomicU32,\n    empty: AtomicU32,\n")
c("    let g = &*(data as *const Gain);\n", "    let g = &*(data as *const Gain);\n    g.calls.fetch_add(1, Relaxed);\n")
c("else { return 0 };\n    let (n, frames)", "else { g.empty.fetch_add(1, Relaxed); return 0 };\n    let (n, frames)")
c("    if !g.heard.load(Relaxed) && src", "    if src.iter().any(|s| s.abs() > 1e-6) { g.loud.fetch_add(1, Relaxed); }\n    if !g.heard.load(Relaxed) && src")
c("heard: AtomicBool::new(false), live,", "heard: AtomicBool::new(false), calls: AtomicU32::new(0), loud: AtomicU32::new(0), empty: AtomicU32::new(0), live,")
c("""            let yes = number(1);""", """            let yes = number(1); let auto = std::env::var("SDM_AUTO").map_or(1, |v| v.parse().unwrap_or(1));""")
c("""("tapautostart", &yes)""", """("tapautostart", &number(auto))""")
c("""                return Err(fail("ponerlo en marcha", e));
            }
            Ok(r)""", """                return Err(fail("ponerlo en marcha", e));
            }
            { static N: AtomicU32 = AtomicU32::new(0); let k = N.fetch_add(1, Relaxed);
              let (g, d, f, p, t0) = (r.gain.clone(), r.device, r.run.map_or(0usize, |f| f as usize), r.procs.clone(), Instant::now());
              let on = move || p.iter().map(|p| get::<u32>(*p, &sys(b"piro")).unwrap_or(9)).collect::<Vec<_>>();
              let see = move |g: &Gain, w: &str| crate::log::line(&format!("camino {k} ({}, auto {auto}) {w} {} ms: llamadas {} con sonido {} sin nada {} · en marcha {} · el programa suena {:?} · vol {}", if g.live { "de verdad" } else { "de prueba" }, t0.elapsed().as_millis(), g.calls.load(Relaxed), g.loud.load(Relaxed), g.empty.load(Relaxed), get::<u32>(d, &sys(b"goin")).unwrap_or(9), on(), f32::from_bits(g.want.load(Relaxed))));
              see(&g, "creado a los");
              std::thread::spawn(move || { let mut was = 0; for ms in [150u64, 350, 500, 1000, 1000] { std::thread::sleep(Duration::from_millis(ms)); if Arc::strong_count(&g) < 2 { return; } see(&g, "a los"); let c = g.calls.load(Relaxed); if c > 0 && c != was && ms < 1000 { was = c; } }
                if g.calls.load(Relaxed) == 0 && f != 0 { let f: IoProc = std::mem::transmute(f); let (a, b) = (AudioDeviceStop(d, Some(f)), AudioDeviceStart(d, Some(f))); crate::log::line(&format!("camino {k}: PARADO. Se para y se arranca ({a}, {b})")); std::thread::sleep(Duration::from_millis(500)); see(&g, "arreglado a los"); } }); }
            Ok(r)""")
c("            return unsafe { AudioDeviceStop(self.device, self.run) == 0", """            crate::log::line("camino: el programa está en pausa, a descansar");
            return unsafe { AudioDeviceStop(self.device, self.run) == 0""")
c("            allowed && !done && same && proven && !gone && r.rest(s.is_some(), now)\n", """            if !(allowed && !done && same && proven && !gone) { crate::log::line(&format!("camino de {id}: fuera. permiso {allowed} al máximo {done} igual {same} ({:?} {:?} {} {}) probado {proven} cerrado {gone}", s.map(|s| (s.procs.clone(), s.device)), main, r.out, rate(r.out))); }
            allowed && !done && same && proven && !gone && r.rest(s.is_some(), now)
""")
open(p, "w", encoding="utf8").write(s)
