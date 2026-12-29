# Solo para el ensayo: que SDM apunte cada camino de repuesto que hace.
p = "desktop/src/mixer_mac.rs"; s = open(p, encoding="utf8").read(); a = "Some(r) => r.spare = Some(Box::new(new)),"; assert s.count(a) == 1
open(p, "w", encoding="utf8").write(s.replace(a, 'Some(r) => { crate::log::line(&format!("ensayo: repuesto en {} ms", now.elapsed().as_millis())); r.spare = Some(Box::new(new)) }'))
