# Solo para el ensayo: mete estres.rs en SDM y cuenta si llega el sonido.
import sys; p = "desktop/src/mixer_mac.rs"; s = open(p, encoding="utf8").read()
def c(a, b, n=1):
    global s; assert s.count(a) == n, (a, s.count(a)); s = s.replace(a, b)
c("    heard: AtomicBool,\n", "    heard: AtomicBool,\n    calls: AtomicU32,\n    loud: AtomicU32,\n")
c("    let g = &*(data as *const Gain);\n", "    let g = &*(data as *const Gain);\n    g.calls.fetch_add(1, Relaxed);\n")
c("    if !g.heard.load(Relaxed) && src", "    if src.iter().any(|s| s.abs() > 1e-6) { g.loud.fetch_add(1, Relaxed); }\n    if !g.heard.load(Relaxed) && src")
c("heard: AtomicBool::new(false), live,", "heard: AtomicBool::new(false), calls: AtomicU32::new(0), loud: AtomicU32::new(0), live,")
c("let live = HEARD.load(Relaxed);", "let live = LIVE.with(|l| l.get()).unwrap_or(HEARD.load(Relaxed));")
c('("drift", &yes)', '("drift", &number(DRIFT.with(|d| d.get())))')
open(p, "w", encoding="utf8").write(s + open(".github/ensayo/estres.rs", encoding="utf8").read())
p = "desktop/src/mixer.rs"; s = open(p, encoding="utf8").read(); c('#[path = "mixer_mac.rs"]\nmod os;', '#[path = "mixer_mac.rs"]\nmod os;\n#[cfg(target_os = "macos")]\npub use os::stress;'); open(p, "w", encoding="utf8").write(s)
p = "desktop/src/main.rs"; s = open(p, encoding="utf8").read(); c("fn main() {\n", 'fn main() {\n    #[cfg(target_os = "macos")]\n    if let Ok(m) = std::env::var("SDM_STRESS") { mixer::stress(&m); return; }\n'); open(p, "w", encoding="utf8").write(s)
