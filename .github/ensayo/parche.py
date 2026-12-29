# Solo para el ensayo: mete estres.rs en SDM.
p = "desktop/src/mixer_mac.rs"; s = open(p, encoding="utf8").read()
def c(a, b, n=1):
    global s; assert s.count(a) == n, (a, s.count(a)); s = s.replace(a, b)
c("    heard: AtomicBool,\n", "    heard: AtomicBool,\n    calls: AtomicU32,\n    loud: AtomicU32,\n    loud2: AtomicU32,\n")
c("    let g = &*(data as *const Gain);\n", "    let g = &*(data as *const Gain);\n    g.calls.fetch_add(1, Relaxed);\n    if two() { let a = Buffers::all(input); if a.len() > 1 { let b = &a[a.len() - 2]; if !b.data.is_null() && std::slice::from_raw_parts(b.data, b.bytes as usize / 4).iter().any(|s| s.abs() > 1e-6) { g.loud2.fetch_add(1, Relaxed); } } }\n")
c("    if !g.heard.load(Relaxed) && src", "    if src.iter().any(|s| s.abs() > 1e-6) { g.loud.fetch_add(1, Relaxed); }\n    if !g.heard.load(Relaxed) && src")
c("heard: AtomicBool::new(false), live,", "heard: AtomicBool::new(false), calls: AtomicU32::new(0), loud: AtomicU32::new(0), loud2: AtomicU32::new(0), live,")
c("let live = HEARD.load(Relaxed);", "let live = LIVE.with(|l| l.get()).unwrap_or(HEARD.load(Relaxed));")
c("    resting: bool,\n", "    resting: bool,\n    seen: (u32, Instant),\n    examined: bool,\n    tap2: u32,\n")
c("quiet: None, resting: false };", "quiet: None, resting: false, seen: (0, Instant::now()), examined: false, tap2: 0 };")
c("            let yes = number(1);\n", """            let yes = number(1);
            let desc2: objc2::rc::Allocated<AnyObject> = msg_send![api.class, alloc];
            let desc2: Retained<AnyObject> = msg_send![desc2, initStereoMixdownOfProcesses: &*ids];
            let _: () = msg_send![&*desc2, setPrivate: Bool::YES];
            let _: () = msg_send![&*desc2, setMuteBehavior: 0isize];
            let uuid2: Retained<AnyObject> = msg_send![&*desc2, UUID];
            let uuid2: Retained<NSString> = msg_send![&*uuid2, UUIDString];
            if two() { let e = (api.create_tap)(&*desc2, &mut r.tap2); if e != 0 { note(&format!("segunda escucha: {e}")); } }
""")
c('("taps", &array(&[&tap])),', '("taps", &*if two() { array(&[&dict(&[("uid", &uuid2), ("drift", &yes)]), &tap]) } else { array(&[&tap]) }),')
c("                (api.destroy_tap)(self.tap);\n", "                (api.destroy_tap)(self.tap);\n                if self.tap2 != 0 { (api.destroy_tap)(self.tap2); }\n")
c("(i == n - 1) as u32", "(i + 1 + two() as usize >= n) as u32")
c("let wait = if proving { 50 }", "let wait = if proving || routes.values().any(|r| r.born.elapsed() < Duration::from_secs(5)) { 50 }")
c("        let now = Instant::now();\n        // Mientras se arrastra", "        for (id, r) in routes.iter_mut().filter(|(_, r)| r.gain.live) { examine(id, r); }\n        let now = Instant::now();\n        // Mientras se arrastra")
c("                    routes.insert(s.app.id.clone(), r);\n", "                    note(&format!(\"camino {} {}\", s.app.id, if r.gain.live { \"de verdad\" } else { \"de prueba\" }));\n                    routes.insert(s.app.id.clone(), r);\n")
open(p, "w", encoding="utf8").write(s + open(".github/ensayo/estres.rs", encoding="utf8").read())
