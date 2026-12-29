# Solo para el ensayo: mete estres.rs en SDM.
p = "desktop/src/mixer_mac.rs"; s = open(p, encoding="utf8").read()
def c(a, b, n=1):
    global s; assert s.count(a) == n, (a, s.count(a)); s = s.replace(a, b)
c("    heard: AtomicBool,\n", "    heard: AtomicBool,\n    calls: AtomicU32,\n    loud: AtomicU32,\n    loud2: AtomicU32,\n    stall: AtomicU32,\n    two: bool,\n")
c("    let g = &*(data as *const Gain);\n", "    let g = &*(data as *const Gain);\n    g.calls.fetch_add(1, Relaxed);\n    let ms = g.stall.swap(0, Relaxed); if ms > 0 { libc::usleep(ms * 1000); }\n    if g.two { let a = Buffers::all(input); if a.len() > 1 { let b = &a[a.len() - 2]; if !b.data.is_null() && std::slice::from_raw_parts(b.data, b.bytes as usize / 4).iter().any(|s| s.abs() > 1e-6) { g.loud2.fetch_add(1, Relaxed); } } }\n")
c("    if !g.heard.load(Relaxed) && src", "    if src.iter().any(|s| s.abs() > 1e-6) { g.loud.fetch_add(1, Relaxed); }\n    if !g.heard.load(Relaxed) && src")
c("heard: AtomicBool::new(false), live,", "heard: AtomicBool::new(false), calls: AtomicU32::new(0), loud: AtomicU32::new(0), loud2: AtomicU32::new(0), stall: AtomicU32::new(0), two, live,")
c("let live = HEARD.load(Relaxed);", "let Opt { live, drift, auto, two } = opt();")
c("    resting: bool,\n", "    resting: bool,\n    tap2: u32,\n"); c("quiet: None, resting: false };", "quiet: None, resting: false, tap2: 0 };")
c("            let yes = number(1);\n", """            let yes = number(1);
            let desc2: objc2::rc::Allocated<AnyObject> = msg_send![api.class, alloc];
            let desc2: Retained<AnyObject> = msg_send![desc2, initStereoMixdownOfProcesses: &*ids];
            let _: () = msg_send![&*desc2, setPrivate: Bool::YES];
            let _: () = msg_send![&*desc2, setMuteBehavior: 1isize];
            let uuid2: Retained<AnyObject> = msg_send![&*desc2, UUID];
            let uuid2: Retained<NSString> = msg_send![&*uuid2, UUIDString];
            if two { let e = (api.create_tap)(&*desc2, &mut r.tap2); if e != 0 { note(&format!("segunda escucha: {e}")); } }
""")
c('("drift", &yes)', '("drift", &number(drift))'); c('("tapautostart", &yes)', '("tapautostart", &number(auto))')
c('("taps", &array(&[&tap])),', '("taps", &*if two { array(&[&dict(&[("uid", &uuid2), ("drift", &yes)]), &tap]) } else { array(&[&tap]) }),')
c("                (api.destroy_tap)(self.tap);\n", "                (api.destroy_tap)(self.tap);\n                if self.tap2 != 0 { (api.destroy_tap)(self.tap2); }\n")
c("(i == n - 1) as u32", "(i + 1 + self.gain.two as usize >= n) as u32")
open(p, "w", encoding="utf8").write(s + open(".github/ensayo/estres.rs", encoding="utf8").read())
p = "desktop/src/mixer.rs"; s = open(p, encoding="utf8").read(); c('#[path = "mixer_mac.rs"]\nmod os;', '#[path = "mixer_mac.rs"]\nmod os;\n#[cfg(target_os = "macos")]\npub use os::stress;'); open(p, "w", encoding="utf8").write(s)
p = "desktop/src/main.rs"; s = open(p, encoding="utf8").read(); c("fn main() {\n", 'fn main() {\n    #[cfg(target_os = "macos")]\n    if let Ok(m) = std::env::var("SDM_STRESS") { mixer::stress(&m); return; }\n'); open(p, "w", encoding="utf8").write(s)
