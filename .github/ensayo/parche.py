# Solo para el ensayo: que SDM apunte cada camino de repuesto que hace, y que se pueda estropear uno a propósito (/tmp/roto: 1 a trozos sueltos, 2 le falta el 70 %, 3 le falta el 15 %, 4 mudo).
p = "desktop/src/mixer_mac.rs"; s = open(p, encoding="utf8").read()
for a, b in [("                    Some(r) => (r.from, r.spare) =", '                    Some(r) => { crate::log::line(&format!("ensayo: repuesto en {} ms", now.elapsed().as_millis())); (r.from, r.spare) ='),
             ("Some(Box::new(new))),\n                    None", "Some(Box::new(new))) }\n                    None"),
             ("    heard: AtomicU32,\n", "    broken: AtomicU32,\n    calls: AtomicU32,\n    heard: AtomicU32,\n"),
             ("heard: AtomicU32::new(0), silence", "broken: AtomicU32::new(0), calls: AtomicU32::new(0), heard: AtomicU32::new(0), silence"),
             ("    let heard = src.chunks_exact(n)", """    let (mut copy, mode, k) = ([0f32; 32768], g.broken.load(Relaxed), g.calls.fetch_add(1, Relaxed));
    let src = if mode == 0 { src } else { let keep = match mode { 1 => if k % 14 == 0 { 100 } else { 0 }, 2 => 30, 3 => 85, _ => 0 } * frames / 100 * n; copy[..keep].copy_from_slice(&src[..keep]); &copy[..frames * n] };
    let heard = src.chunks_exact(n)"""),
             ("            doubt |= r.listen(id, now);\n", """            if let Ok(t) = std::fs::read_to_string("/tmp/roto") { let _ = std::fs::remove_file("/tmp/roto"); r.gain.broken.store(t.trim().parse().unwrap_or(0), Relaxed); crate::log::line(&format!("ensayo: roto {}", t.trim())); }
            doubt |= r.listen(id, now);\n""")]:
    assert s.count(a) == 1, (s.count(a), a); s = s.replace(a, b)
open(p, "w", encoding="utf8").write(s)
