# Solo para el ensayo: mete estres.rs en SDM.
def patch(p, pairs, extra=""):
    s = open(p, encoding="utf8").read()
    for a, b in pairs: assert s.count(a) == 1, (p, a, s.count(a)); s = s.replace(a, b)
    open(p, "w", encoding="utf8").write(s + extra)
patch("desktop/src/mixer_mac.rs", [
    ("    heard: AtomicBool,\n", "    heard: AtomicBool,\n    loud: AtomicU32,\n"),
    ("    if !g.heard.load(Relaxed) && src", "    if src.iter().any(|s| s.abs() > 1e-6) { g.loud.fetch_add(1, Relaxed); }\n    if !g.heard.load(Relaxed) && src"),
    ("heard: AtomicBool::new(false), live,", "heard: AtomicBool::new(false), loud: AtomicU32::new(0), live,"),
    ("AudioDeviceCreateIOProcID(r.device, play,", "AudioDeviceCreateIOProcID(r.device, spy,"),
], open(".github/ensayo/estres.rs", encoding="utf8").read())
patch("desktop/src/mixer.rs", [('#[path = "mixer_mac.rs"]\nmod os;', '#[path = "mixer_mac.rs"]\nmod os;\n#[cfg(target_os = "macos")]\npub use os::stress;')])
patch("desktop/src/main.rs", [("fn main() {\n", 'fn main() {\n    #[cfg(target_os = "macos")]\n    if let Ok(m) = std::env::var("SDM_STRESS") { mixer::stress(&m); return; }\n')])
patch("desktop/pruebas/sonido_mac.swift", [
    ("channels: 2)!; var t = 0.0\n", "channels: 2)!; var t = 0.0, quiet = false\n"),
    ("let v = Float(sin(t) * 0.2)", "let v = quiet ? 0 : Float(sin(t) * 0.2)"),
    ("s.resume() // pausa, y a seguir\n", "s.resume() // pausa, y a seguir\n    signal(SIGUSR2, SIG_IGN); let q = DispatchSource.makeSignalSource(signal: SIGUSR2, queue: .main); q.setEventHandler { quiet.toggle() }; q.resume() // callado, pero en marcha\n"),
])
