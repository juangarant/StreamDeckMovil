# Solo para el ensayo: que SDM apunte cada camino de repuesto que hace, y cada cuánto se pueda cambiar.
p = "desktop/src/mixer_mac.rs"; s = open(p, encoding="utf8").read()
for a, b in [("Some(r) => r.spare = Some(Box::new(new)),", 'Some(r) => { crate::log::line(&format!("ensayo: repuesto en {} ms, a las {:.3}", now.elapsed().as_millis(), std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).unwrap().as_secs_f64())); r.spare = Some(Box::new(new)) }'),
             (".clamp(0.5, 10.0)", '.clamp(0.5, std::env::var("SDM_CADA").ok().and_then(|v| v.parse().ok()).unwrap_or(10.0))')]:
    assert s.count(a) == 1, a; s = s.replace(a, b)
open(p, "w", encoding="utf8").write(s)
