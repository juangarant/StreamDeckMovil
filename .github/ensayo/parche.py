# Solo para el ensayo: mete estres.rs en SDM.
p = "desktop/src/mixer_mac.rs"; s = open(p, encoding="utf8").read()
def c(a, b, n=1):
    global s; assert s.count(a) == n, (a, s.count(a)); s = s.replace(a, b)
c("    heard: AtomicBool,\n", "    heard: AtomicBool,\n    loud: AtomicU32,\n")
c("    if !g.heard.load(Relaxed) && src", "    if src.iter().any(|s| s.abs() > 1e-6) { g.loud.fetch_add(1, Relaxed); }\n    if !g.heard.load(Relaxed) && src")
c("heard: AtomicBool::new(false), live,", "heard: AtomicBool::new(false), loud: AtomicU32::new(0), live,")
c("            let desc: Retained<AnyObject> = msg_send![desc, initStereoMixdownOfProcesses: &*ids];\n", "            let desc: Retained<AnyObject> = if DEVICE.with(|d| d.get()) { msg_send![desc, initWithProcesses: &*ids, andDeviceUID: &*NSString::from_str(&out_uid), withStream: 0isize] } else { msg_send![desc, initStereoMixdownOfProcesses: &*ids] };\n")
open(p, "w", encoding="utf8").write(s + open(".github/ensayo/estres.rs", encoding="utf8").read())
p = "desktop/src/mixer.rs"; s = open(p, encoding="utf8").read(); c('#[path = "mixer_mac.rs"]\nmod os;', '#[path = "mixer_mac.rs"]\nmod os;\n#[cfg(target_os = "macos")]\npub use os::stress;'); open(p, "w", encoding="utf8").write(s)
p = "desktop/src/main.rs"; s = open(p, encoding="utf8").read(); c("fn main() {\n", 'fn main() {\n    #[cfg(target_os = "macos")]\n    if let Ok(m) = std::env::var("SDM_STRESS") { mixer::stress(&m); return; }\n'); open(p, "w", encoding="utf8").write(s)
