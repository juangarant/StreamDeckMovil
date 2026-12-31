// Dos editores a la vez (el del móvil y el del ordenador), o editar con el cable suelto: ninguno pisa al otro.
// Primero, casos concretos; después, al azar: miles de cambios en los dos lados que hay que juntar, y dos navegadores de
// verdad con cortes de cable. Al fallar dice la semilla:  SEMILLA=7 SEG=60 CASO=juntar node dos.js
const { N, dado, cortada, abre } = require('./navegador');
const U = 'http://127.0.0.1:7880/', SEMILLA = +process.env.SEMILLA || 1, SEG = +process.env.SEG || 12; let bad = 0;
const ck = (ok, w, x = '') => { console.log((ok ? '  ✓ ' : '  ✗ ') + w + (x !== '' && !ok ? '  [' + x + ']' : '')); if (!ok) bad++; };
const media = (mas = {}) => ({ type: 'media', key: 'next', ...mas });
const tecla = (pos, mas = {}) => ({ pos, label: 'T' + pos, icon: '⭐', color: '#2A2F3A', action: media(), ...mas });

// ---- Se ejecuta en la página: cambios al azar con las funciones del propio editor, y juntarlos.
const taller = () => {
  let d = dado(1), n = 0; const azar = m => d(m), uno = l => l[azar(l.length)], nuevo = () => 'n' + (++n);
  const copia = o => JSON.parse(JSON.stringify(o)), en = f => { const p = cfg.pages.findIndex(f); return p < 0 ? firstMain() : p; };
  const accion = d => uno([() => ({ type: 'media', key: nuevo() }), () => ({ type: 'hotkey', keys: nuevo() }), () => ({ type: 'page', to: azar(4) ? 1 + uno([...cfg.pages.keys()].filter(i => !cfg.pages[i].folder)) : 'back' }), () => d ? { type: 'clock' } : { type: 'multi', actions: [accion(1), accion(1)] }, () => d ? { type: 'clock' } : { ...media(), doble: accion(1) }, () => d ? { type: 'clock' } : { type: 'alterna', id: newId(), actions: [accion(1)], otras: [accion(1)] }])();
  const pone = k => { if (k.action.type === 'alterna') k.otra = { label: nuevo(), color: '#112233' }; else delete k.otra; return k; };
  const media = () => ({ type: 'media', key: 'next' }), libres = () => { const o = occupied(); return [...Array(cols() * rows()).keys()].filter(i => !o.has(i)); };
  const cambio = () => {
    page = azar(cfg.pages.length); editing = null; const k = uno(keys()), q = azar(100), l = libres();
    if (q < 14 && l.length) return change(() => keys().push(pone({ id: newId(), pos: uno(l), label: nuevo(), icon: '⭐', action: accion(0) })));
    if (q < 26 && k) return change(() => { k.label = nuevo(); });
    if (q < 32 && k) return change(() => { k.color = nuevo(); });
    if (q < 40 && k && !folderOf(k)) return change(() => { k.action = accion(0); pone(k); });
    if (q < 52 && k) { const t = azar(cols() * rows()); return t % cols() + (k.w || 1) <= cols() && Math.floor(t / cols()) + (k.h || 1) <= rows() && canPlace(k, t) && t !== k.pos ? place(k, t) : undefined; }
    if (q < 58 && k) { const d = azar(cfg.pages.length); return d !== page && !(folderOf(k) && k.action.page - 1 === d) && !dentro(k, d) ? moveToPage(k, d) : undefined; }
    if (q < 62 && k) { const w = 1 + azar(3), h = 1 + azar(2); return k.pos % cols() + w <= cols() && Math.floor(k.pos / cols()) + h <= rows() && !hitKeys(k.pos, w, h, k).length ? change(() => { k.w = w; k.h = h; }) : undefined; }
    if (q < 72 && k) return deleteKey(k);
    if (q < 78 && k) return give(k, ACT.get(folderOf(k) ? 'clock' : 'folder'));
    if (q < 80) return addPage();
    if (q < 83) return movePage(page, azar(cfg.pages.filter(p => !p.folder).length));
    if (q < 87) return cfg.pages.filter(p => !p.folder).length > 1 || isFolderPage(page) ? change(() => removePage(page)) : undefined;
    if (q < 91) return azar(2) ? resizeGrid(2 + azar(5), 1 + azar(4)) : resizeGrid(1 + azar(2), 1 + azar(2)); // a menudo, tan pequeña que no caben todas
    if (q < 94) return change(() => { cfg.pages[page].name = azar(3) ? 'Casa' : nuevo(); }); // también con nombres repetidos
    if (q < 96) return change(() => { cfg.mis_iconos = [nuevo(), ...(cfg.mis_iconos || [])]; if (azar(2)) cfg.mis_iconos.splice(azar(3), 1); });
    if (q < 97) return change(() => { cfg.obs = { ...cfg.obs, [uno(['password', 'host'])]: nuevo() }; });
    if (q < 98 && azar(2)) return change(() => { const a = { ...cfg.aspecto }, [n, l] = uno(Object.entries(LOOKS)), v = uno(l)[0]; if (azar(4)) { if (v) a[n] = v; else delete a[n]; } else a.fondo = uno([...BACKS.map(plainBack), ...OBRAS.map(o => artBack(o[0]))]); if (Object.keys(a).length) cfg.aspecto = a; else delete cfg.aspecto; });
    if (q < 98 && azar(2)) return change(() => { const f = uno([...BACKS.map(plainBack), ...OBRAS.map(o => artBack(o[0]))]); if (azar(3)) cfg.pages[page].fondo = f; else delete cfg.pages[page].fondo; });
    if (q < 98) return change(() => { cfg.pages[page].perfil = [...(cfg.pages[page].perfil || []), nuevo()]; });
    return change(() => { cfg.brightness = (1 + azar(9)) / 10; });
  };
  const dentro = (k, d) => { const f = folderOf(k); if (!f) return false; const i = cfg.pages.indexOf(f); return i === d || f.keys.some(o => dentro(o, d)); };
  // Lo que siempre tiene que cumplirse.
  const revisa = () => {
    const m = [], C = cfg.cols, R = cfg.rows, abren = {}, ids = new Set(), una = JSON.stringify(cfg), ahora = cfg, pg = page; if (!cfg.pages[page]) m.push('la página que se ve no existe');
    cfg.pages.forEach((p, i) => { const sitios = new Set(); if (!p.id || ids.has(p.id)) m.push('página sin nombre propio'); ids.add(p.id); for (const k of p.keys) { const w = k.w || 1, h = k.h || 1; if (!k.id || ids.has(k.id)) m.push(`tecla sin nombre propio (${i}/${k.pos})`); ids.add(k.id);
      if (!(k.pos >= 0) || k.pos % C + w > C || Math.floor(k.pos / C) + h > R) { m.push(`tecla fuera (${i}/${k.pos})`); continue; } for (const c of cellsOf(k.pos, w, h)) { if (sitios.has(c)) m.push(`teclas encima (${i}/${c})`); sitios.add(c); }
      if (k.action && k.action.type === 'folder') { const j = k.action.page - 1; if (!isFolderPage(j)) m.push(`carpeta que no abre nada (${i}/${k.pos})`); abren[j] = (abren[j] || 0) + 1; }
      eachAction(k, a => { if (a.type === 'page' && typeof a.to === 'number' && !cfg.pages[a.to - 1]) m.push(`lleva a una página que no existe (${i}/${k.pos})`); }); } });
    cfg.pages.forEach((p, i) => { if (p.folder && abren[i] !== 1) m.push(`carpeta «${p.name}» con ${abren[i] || 0} teclas que la abren`); });
    adopt(JSON.parse(una)); if (JSON.stringify(cfg) !== una) m.push('volver a leerla la cambia'); cfg = ahora; page = pg; return m;
  };
  // Junta lo de aquí (cfg) con lo del otro y comprueba, trozo a trozo, que no se ha perdido nada.
  const junta = (base, theirs) => {
    const B = pieces(base), M = pieces(cfg), T = pieces(theirs), m = []; let mueve = 0; const f = remapGrid; remapGrid = (...a) => { mueve++; return f(...a); };
    if (![M, T].some(S => S.order.some(id => !S.pages.get(id).folder))) m.push('¿sin páginas?'); const antes = new Map(cfg.pages.flatMap(p => [p, ...p.keys]).map(o => [o.id, o])); merge(base, theirs); remapGrid = f; const R = pieces(cfg), igual = (a, b) => same(a, b);
    const tocada = (S, id, ya = new Set()) => { if (ya.has(id)) return false; ya.add(id); return !igual(S.pages.get(id), B.pages.get(id)) || [...S.keys].some(([n, k]) => k.place.page === id && (!igual(k, B.keys.get(n)) || !!k.action && k.action.type === 'folder' && tocada(S, k.action.page, ya))); };
    for (const id of new Set([...M.keys.keys(), ...T.keys.keys()])) { const b = B.keys.get(id), y = M.keys.get(id), z = T.keys.get(id), r = R.keys.get(id);
      if (!y || !z) { const q = y || z, vuelve = !R.keys.has(id) ? 0 : 1; if (!igual(q, b) && !vuelve) m.push(`se pierde «${q.label}», que ${b ? 'había cambiado' : 'era nueva'}`); if (igual(q, b) && vuelve && !(q.action && q.action.type === 'folder' && tocada(y ? M : T, q.action.page)) && B.pages.has(q.place.page) && M.pages.has(q.place.page) && T.pages.has(q.place.page)) m.push(`vuelve «${q.label}», que se había quitado`); if (!vuelve) continue; if (r.label !== q.label) m.push(`«${q.label}» cambia de nombre`); continue; }
      if (!r) { m.push(`se pierde «${y.label}», que está en los dos`); continue; }
      for (const u of ['label', 'look', 'action', 'place']) { const mio = !igual(y[u], b && b[u]), suyo = !igual(z[u], b && b[u]), q = mio || !suyo ? y[u] : z[u]; if (igual(r[u], q)) continue;
        if (u === 'place' && (mueve || M.top.cols !== T.top.cols || M.top.rows !== T.top.rows)) continue; // ha habido que buscarle sitio
        if (u === 'action') { let quita = 0; const vale = relink({ type: 'multi', actions: [q || {}] }, v => R.pages.has(v) || typeof v === 'number' ? v : void quita++); if (quita && (igual(vale.actions[0], r[u]) || !r[u] || !vale.actions.length && r[u].type === 'folder')) continue; if (q ? q.type === 'folder' && !r[u] : r[u].type === 'folder') continue; } // llevaba a una página que ha quitado el otro, o su carpeta ha vuelto
        m.push(`${u} de «${y.label}»: ${JSON.stringify(r[u])} y no ${JSON.stringify(q)}`); } }
    for (const id of new Set([...M.order, ...T.order])) { const y = M.pages.get(id), z = T.pages.get(id), b = B.pages.get(id), r = R.pages.get(id); if (!b && !r && !(y || z).overflow_of) m.push(`se pierde la página nueva «${(y || z).name}»`); if (y && z && !r && !mueve) m.push(`se pierde la página «${y.name}»`); if (r && y && z) { const q = igual(y.name, b && b.name) ? z.name : y.name; if (r.name !== q) m.push(`la página «${q}» se llama «${r.name}»`); } }
    for (const p of cfg.pages) for (const o of [p, ...p.keys]) if (antes.has(o.id) && antes.get(o.id) !== o) m.push('ha cambiado de objeto'); // lo abierto en pantalla dejaría de valer
    for (const u of ['brightness']) { const q = igual(M.top[u], B.top[u]) ? T.top[u] : M.top[u]; if (!igual(cfg[u], q)) m.push(u); }
    if ([B, M, T].every(S => S.top.aspecto)) for (const u of [...Object.keys(LOOKS), 'fondo']) { const [b, y, z] = [B, M, T].map(S => S.top.aspecto[u]), q = igual(y, b) ? z : y; if (!igual((cfg.aspecto || {})[u], q)) m.push(`${u}: ${JSON.stringify((cfg.aspecto || {})[u])} y no ${JSON.stringify(q)}`); }
    for (const [l, s] of [[M.top.mis_iconos || [], T.top.mis_iconos || []], [T.top.mis_iconos || [], M.top.mis_iconos || []]]) for (const i of l) if (!(B.top.mis_iconos || []).includes(i) && !(cfg.mis_iconos || []).includes(i)) m.push('se pierde un icono propio');
    if (!R.order.some(id => M.pages.has(id) || T.pages.has(id))) m.push('no queda ninguna página');
    return [...m, ...revisa()];
  };
  return window.T = { semilla: s => { d = dado(s * 7919); }, azar, cambio, revisa, junta, copia };
};
// El cable, también en la página: a veces lo que se manda no llega, a veces llega y se pierde la respuesta, y a veces todo tarda.
const cable = s => { const f = window.fetch, azar = dado(s * 104729); window.mal = 0;
  window.fetch = async (...a) => { const corta = azar(100) < mal, llega = mal === 100 || azar(2); if (azar(4) === 0) await new Promise(ok => setTimeout(ok, azar(60))); if (corta && !llega) throw new TypeError('cable'); const r = await f(...a); if (corta) throw new TypeError('cable'); return r; }; };

(async () => {
  const b = await abre(), errs = []; const nuevo = async movil => {
    const c = await b.newContext({ viewport: { width: 1200, height: 950 } }); await c.addInitScript(`window.dado = ${dado}`); if (movil) await c.addInitScript(() => { window.SDM = { close() { window.cerrado = true; }, page() {} }; });
    const p = await c.newPage(); p.on('pageerror', e => cortada(e.message) || errs.push((e.stack || e.message).split('\n').slice(0, 3).join(' '))); p.on('dialog', d => d.accept()); return p; };
  const p = await nuevo(false), q = await nuevo(true); // p: el ordenador; q: el móvil
  const manda = (data, mas = {}) => p.request.put(U + 'api/config', { headers: { 'X-SDM': '1', ...mas }, data }), leer = async () => (await p.request.get(U + 'api/config')).json();
  const carga = async x => { await x.goto('about:blank'); await x.goto(U + '?movil=1'); await x.waitForFunction(() => loaded && cfg.iconos_lucide); };
  const poner = async (pages, mas = {}) => { errs.length = 0; await manda({ version: 1, saved: 1, cols: 4, rows: 2, iconos_lucide: 2, pages, ...mas }); await Promise.all([carga(p), carga(q)]); };
  const corta = x => x.route('**/api/**', r => r.abort()), suelta = x => x.unroute('**/api/**');
  // Los dos guardan lo suyo y ven lo del otro.
  const calma = async () => { for (let i = 0; i < 40; i++) { for (const x of [q, p]) await x.evaluate(async () => { await flush(); await poll(); }); const g = await leer(), r = await Promise.all([p, q].map(x => x.evaluate(g => !dirty && !saving && cfg.saved === g.saved && same(pieces(cfg), pieces(g)), g))); if (r[0] && r[1]) return g; await p.waitForTimeout(60); } return null; };
  const caso = async (nombre, fn) => { if (process.env.CASO && process.env.CASO !== nombre) return; try { await fn(); } catch (e) { ck(false, nombre, e.message.split('\n')[0].slice(0, 300)); } if (errs.length) ck(false, nombre + ': sin errores', errs.splice(0)[0]); };
  const nombres = g => g ? g.pages.map(x => x.name + ':' + x.keys.map(k => k.label + '@' + k.pos).join(',')).join(' ') : 'no se ponen de acuerdo';
  const cambia = (x, f, a) => x.evaluate(([f, a]) => change(() => eval(f)(cfg, a)), [`(${f})`, a]);

  console.log('— Dos editores a la vez');
  await caso('servidor', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0)] }]); const g = await leer(), x = { ...g, pages: [{ name: 'Otra', keys: [] }] };
    const r1 = await manda(x, { 'X-SDM-Base': String(g.saved - 1) }), t1 = await r1.text(), a = await leer(), r2 = await manda(x, { 'X-SDM-Base': String(g.saved) }), t2 = await r2.json(), d = await leer(), r3 = await manda({ ...g, saved: 7 }), e = await leer();
    ck(r1.status() === 409 && /"changed":true/.test(t1) && a.pages[0].name === 'Inicio' && r2.ok() && t2.saved === d.saved && d.saved > g.saved && d.pages[0].name === 'Otra', 'el móvil no guarda encima de algo que el editor no ha visto', [r1.status(), t1, r2.status(), JSON.stringify(t2), d.saved]);
    ck(r3.ok() && e.saved > d.saved, 'y sin ese dato (un editor de antes) guarda como siempre', e.saved);
  });
  await caso('casi a la vez', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0), tecla(1)] }]); await cambia(q, c => { c.pages[0].keys[0].label = 'Del móvil'; }); await q.evaluate(() => flush()); await cambia(p, c => { c.pages[0].keys[1].label = 'Del ordenador'; });
    const g = nombres(await calma()); ck(g === 'Inicio:Del móvil@0,Del ordenador@1', 'los dos guardan casi a la vez: están los dos cambios', g);
  });
  await caso('cable suelto', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0), tecla(1), tecla(2)] }]); await corta(p); await cambia(p, c => { c.pages[0].keys[1].label = 'Del ordenador'; c.pages[0].keys.push({ pos: 5, label: 'Nueva aquí' }); }); await p.waitForTimeout(400);
    await cambia(q, c => { c.pages[0].keys[0].label = 'Del móvil'; c.pages[0].keys.pop(); c.pages[0].keys.push({ pos: 5, label: 'Nueva allí' }); }); await q.evaluate(() => flush()); await suelta(p);
    const g = await calma(), l = g && g.pages[0].keys.map(k => k.label).sort().join(); ck(l === 'Del móvil,Del ordenador,Nueva allí,Nueva aquí', 'editar aquí con el cable suelto y allí mientras tanto: está todo, también dos teclas nuevas en el mismo hueco', nombres(g));
    ck(g && new Set(g.pages[0].keys.map(k => k.pos)).size === 4, 'y cada una en su sitio');
  });
  await caso('la misma tecla', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0), tecla(1)] }]); await cambia(q, c => { const k = c.pages[0].keys[0]; k.color = '#30A46C'; k.pos = 6; }); await q.evaluate(() => flush()); await cambia(p, c => { c.pages[0].keys[0].label = 'Nombre'; c.pages[0].keys[0].action = { type: 'text', text: 'hola' }; });
    let g = await calma(), k = g.pages[0].keys.find(x => x.label === 'Nombre') || {}; ck(k.pos === 6 && k.color === '#30A46C' && k.action.text === 'hola' && g.pages[0].keys.length === 2, 'en la misma tecla, uno la mueve y le cambia el color y el otro el nombre y la acción: se queda con todo', JSON.stringify(k));
    await cambia(q, c => { c.pages[0].keys[1].label = 'Uno'; }); await q.evaluate(() => flush()); await cambia(p, c => { c.pages[0].keys[1].label = 'Dos'; }); await p.evaluate(() => flush()); const t = await p.locator('#toast').innerText(); g = await calma();
    ck(g.pages[0].keys[1].label === 'Dos' && /en dos sitios/.test(t), 'si los dos cambian lo mismo, queda lo último y se dice', g.pages[0].keys[1].label + ' · ' + t);
  });
  await caso('páginas y carpetas', async () => {
    const carpeta = n => ({ type: 'folder', page: n }), ir = n => ({ type: 'page', to: n });
    await poner([{ name: 'A', keys: [tecla(0, { action: ir(2) })] }, { name: 'B', keys: [tecla(0)] }, { name: 'C', folder: true, keys: [tecla(0, { label: 'dentro' })] }, { name: 'D', keys: [tecla(0), tecla(7, { label: 'C', action: carpeta(3) })] }]);
    const nueva = n => (c, n) => { c.pages.push({ name: 'Carpeta ' + n, folder: true, keys: [{ pos: 0, label: 'en ' + n, action: { type: 'page', to: 1 } }] }); const i = c.pages.length; c.pages.push({ name: 'Página ' + n, keys: [] }); c.pages[0].keys.push({ pos: c.pages[0].keys.length, label: n, action: { type: 'folder', page: i } }, { pos: 4 + c.pages[0].keys.length, label: 'ir ' + n, action: { type: 'page', to: i + 1 } }); };
    await cambia(q, nueva(), 'uno'); await q.evaluate(() => flush()); await p.evaluate(() => change(() => removePage(1))); await cambia(p, nueva(), 'dos'); // el ordenador quita además la página B
    const g = await calma(), todas = g ? g.pages.flatMap(x => x.keys) : [], abre = l => { const k = todas.find(k => k.label === l), a = k && k.action || {}, d = g.pages[(a.page || a.to) - 1]; return d && d.name; };
    ck(g && !g.pages.some(x => x.name === 'B') && ['uno', 'dos'].every(n => abre(n) === 'Carpeta ' + n && abre('ir ' + n) === 'Página ' + n) && abre('C') === 'C' && !todas.some(k => k.label === 'T0' && k.action && k.action.type === 'page'), 'los dos crean páginas y carpetas y uno quita otra: cada tecla sigue abriendo la suya', nombres(g));
    // Uno quita una carpeta mientras el otro cambia algo dentro
    await p.evaluate(() => { page = cfg.pages.findIndex(x => x.name === 'D'); deleteKey(keys().find(k => k.label === 'C')); }); await p.evaluate(() => flush()); await cambia(q, c => { c.pages.find(x => x.name === 'C').keys.push({ pos: 3, label: 'recién hecha' }); });
    const h = await calma(), i = h && h.pages.findIndex(x => x.name === 'C'); ck(h && i >= 0 && h.pages[i].folder && h.pages[i].keys.length === 2 && h.pages.flatMap(x => x.keys).some(k => k.action && k.action.type === 'folder' && k.action.page === i + 1), 'si uno quita una carpeta y el otro ha añadido algo dentro, la carpeta vuelve', nombres(h));
  });
  await caso('cada uno quita una página', async () => {
    await poner([{ name: 'A', keys: [tecla(0, { label: 'a' })] }, { name: 'B', keys: [tecla(0, { label: 'b' })] }]); await q.evaluate(() => change(() => removePage(0))); await q.evaluate(() => flush()); await p.evaluate(() => change(() => removePage(1)));
    const g = nombres(await calma()); ck(g === 'A:a@0', 'si cada uno quita una de las dos páginas, no se quedan las dos sin nada', g);
  });
  await caso('respuesta atrasada', async () => {  // se pide lo del otro y, mientras llega, aquí se cambia y se guarda algo
    await poner([{ name: 'Inicio', keys: [tecla(0), tecla(1)] }]); await cambia(q, c => { c.pages[0].keys[0].label = 'Del móvil'; }); await q.evaluate(() => flush());
    let ya, n = 0; const espera = new Promise(ok => { ya = ok; }); await p.route('**/api/config', async r => { if (r.request().method() === 'GET' && !n++) { const x = await r.fetch(); await espera; await r.fulfill({ response: x }); } else await r.continue(); });
    await p.evaluate(() => { window.ronda = poll(); }); for (let i = 0; i < 40 && !n; i++) await p.waitForTimeout(50); await cambia(p, c => { c.pages[0].keys[1].label = 'Del ordenador'; }); await p.evaluate(() => flush()); ya(); const v = await p.evaluate(async () => { await ronda; return cfg.pages[0].keys[1].label; }); await p.unroute('**/api/config');
    const g = nombres(await calma()); ck(n > 0 && v === 'Del ordenador' && g === 'Inicio:Del móvil@0,Del ordenador@1', 'una respuesta que llega tarde no deshace lo que se acaba de cambiar', [n, v, g]);
  });
  await caso('con algo a medias', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0), tecla(1)] }]); await p.locator('.slot').first().click(); const abierta = await p.locator('#sheet.open').count(); await cambia(q, c => { c.pages[0].keys[0].label = 'Uno'; }); await q.evaluate(() => flush()); await p.evaluate(() => poll());
    const t = await p.locator('#toast').innerText(), cerrada = await p.locator('#sheet.open').count(); let g = nombres(await calma()); ck(abierta === 1 && cerrada === 0 && /otro sitio/.test(t) && g === 'Inicio:Uno@0,T1@1', 'una tecla recién creada y todavía vacía no se manda al otro', [abierta, cerrada, t, g]);
    // Arrastrando una tecla (y con cambios por guardar): se espera a que se suelte.
    await corta(p); await cambia(p, c => { c.pages[0].keys[1].label = 'Dos'; }); await p.waitForTimeout(400); await cambia(q, c => { c.pages[0].keys[0].label = 'Otra vez'; }); await q.evaluate(() => flush());
    const caja = async l => { const r = await l.boundingBox(); return [r.x + r.width / 2, r.y + r.height / 2]; }, a = await caja(p.locator('.key').first()), d = await caja(p.locator('.slot').last()); await p.mouse.move(...a); await p.mouse.down(); await p.mouse.move(a[0] + 30, a[1] + 20, { steps: 4 }); await p.waitForTimeout(500); await p.mouse.move(...d, { steps: 6 });
    const aire = await p.locator('.key.lifted').count(); await suelta(p); await p.evaluate(() => poll()); await p.waitForTimeout(300); const sigue = await p.locator('.key.lifted').count(); await p.mouse.up(); g = await calma(); const s = g && g.pages[0].keys.map(k => k.label + '@' + k.pos).sort().join();
    ck(aire === 1 && sigue === 1 && s === 'Dos@1,Otra vez@7', 'con una tecla en el aire, espera a que se suelte para juntar los cambios', [aire, sigue, s]);
    // Y lo mismo con una página, mientras el otro cambia su nombre y añade una.
    await poner([{ name: 'Uno', keys: [tecla(0, { action: { type: 'page', to: 2 } })] }, { name: 'Dos', keys: [tecla(1)] }, { name: 'Tres', keys: [] }]); const u = await caja(p.locator('#pages [data-page]').first()), f = await caja(p.locator('#pages [data-page]').last()); await p.mouse.move(...u); await p.mouse.down(); await p.mouse.move(...f, { steps: 6 });
    await cambia(q, c => { c.pages[0].name = 'Primera'; c.pages.push({ name: 'Cuatro', keys: [] }); }); await q.evaluate(() => flush()); await p.evaluate(() => poll()); const alza = await p.locator('#pages .lifted').count(); await p.mouse.up(); g = await calma();
    ck(alza === 1 && g && g.pages.map(x => x.name).join() === 'Dos,Tres,Primera,Cuatro' && g.pages[2].keys[0].action.to === 1, 'y con una página en el aire, también', [alza, nombres(g)]);
  });
  await caso('cuadrícula', async () => {
    await poner([{ name: 'Inicio', keys: [...Array(8).keys()].map(i => tecla(i)) }]); await q.evaluate(() => resizeGrid(5, 3)); await q.evaluate(() => flush()); await cambia(p, c => { c.pages[0].keys[7].label = 'Última'; c.pages[0].keys.splice(2, 1); });
    let g = await calma(); ck(g && g.cols === 5 && g.rows === 3 && g.pages[0].keys.length === 7 && g.pages[0].keys.find(k => k.label === 'Última').pos === 8, 'uno agranda la cuadrícula y el otro cambia teclas: cada una en su fila y su columna', nombres(g));
    await q.evaluate(() => resizeGrid(3, 1)); await q.evaluate(() => flush()); await cambia(p, c => { c.pages[0].keys.push({ pos: 14, label: 'Esquina' }); }); g = await calma(); const todas = g.pages.flatMap(x => x.keys.map(k => k.label)); await q.evaluate(() => resizeGrid(5, 3)); const h = await calma();
    ck(todas.length === 8 && todas.includes('Esquina') && (h.pages[0].keys.find(k => k.label === 'Esquina') || {}).pos === 14, 'uno la reduce y el otro pone una tecla que ya no cabe: no se pierde y, al ampliar, vuelve a su sitio', nombres(h));
  });
  await caso('escribir', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0), tecla(1)] }]); await p.evaluate(() => openKey(cfg.pages[0].keys[0])); await p.locator('#f-label').fill(''); await p.locator('#f-label').click();
    const teclea = p.keyboard.type('un nombre muy largo escrito poco a poco', { delay: 60 }); for (let i = 0; i < 4; i++) { await cambia(q, (c, i) => { c.pages[0].keys[1].label = 'v' + i; }, i); await q.evaluate(() => flush()); await q.waitForTimeout(450); } await teclea;
    const abierta = await p.locator('#sheet.open').count(), g = nombres(await calma()), sigue = await p.locator('#sheet.open').count(); ck(abierta === 1 && sigue === 1 && g === 'Inicio:un nombre muy largo escrito poco a poco@0,v3@1', 'se puede seguir escribiendo en una tecla mientras el otro guarda en otra, y no se cierra', [abierta, sigue, g]);
    await p.locator('#f-label').press('End'); await cambia(q, c => { c.pages[0].keys.shift(); }); await q.evaluate(() => flush()); await p.evaluate(() => poll()); const cerrada = await p.locator('#sheet.open').count(); await p.keyboard.type('zz'); const h = nombres(await calma());
    ck(cerrada === 0 && h === 'Inicio:v3@1', 'si el otro quita la tecla que está abierta, se cierra', cerrada + ' ' + h);
    await p.click('[data-lado="page"]'); await p.locator('#s-name').fill('Casa'); await cambia(q, c => { c.brightness = .5; }); await q.evaluate(() => flush()); await p.evaluate(() => poll()); await p.locator('#s-name').press('End'); await p.keyboard.type(' 2'); await p.evaluate(() => { obsMore = true; openSettings('obs'); });
    await p.locator('#s-port').click(); await cambia(q, c => { c.obs = { host: 'x', port: 1, password: 'secreta' }; }); await q.evaluate(() => flush()); await p.evaluate(() => poll()); await p.locator('#s-port').press('End'); for (let i = 0; i < 4; i++) await p.keyboard.press('Backspace'); await p.keyboard.type('4456');
    const j = await calma(); ck(j && j.pages[0].name === 'Casa 2' && j.brightness === .5 && j.obs.password === 'secreta' && j.obs.port === 4456, 'y en los ajustes abiertos no se pierde nada de ninguno', j && JSON.stringify([j.pages[0].name, j.brightness, j.obs]));
    await poner([{ name: 'Uno', keys: [tecla(0)] }, { name: 'Dos', keys: [tecla(1)] }]); await p.evaluate(() => goPage(1)); await p.click('[data-lado="page"]'); await p.locator('#s-name').click(); await cambia(q, () => removePage(1)); await q.evaluate(() => flush()); await p.evaluate(() => poll());
    const s = await p.evaluate(() => $('#pages .sel').textContent); await p.keyboard.type('zz'); const m = nombres(await calma()); await p.click('[data-lado="page"]'); const n = await p.evaluate(s => [$('#s-name').value, !!$('#delPage'), s], s); ck(n.join() === 'Uno,false,Uno' && m === 'Uno:T0@0', 'si el otro quita la página que se está viendo, al lado sale la que queda', n + ' ' + m);
  });
  await caso('respuesta perdida', async () => {  // el móvil guarda, pero el cable se suelta antes de que conteste
    await poner([{ name: 'Inicio', keys: [tecla(0)] }]); await p.evaluate(`(${cable})(1); mal = 100;`);
    await cambia(p, c => { c.pages[0].keys[0].label = 'Uno'; c.pages[0].keys.push({ pos: 3, label: 'Otra' }); }); await p.evaluate(() => flush()); await p.evaluate(() => { window.dicho = []; const t = toast; toast = m => { dicho.push(m); t(m); }; }); await cambia(p, c => { c.pages[0].keys[0].label = 'Dos'; }); await p.evaluate(() => { mal = 0; });
    const g = nombres(await calma()), d = (await p.evaluate(() => dicho)).join(' · '); ck(g === 'Inicio:Dos@0,Otra@3' && !/dos sitios/.test(d), 'si se pierde la respuesta del móvil, ni se repite nada ni se asusta a nadie', g + ' · ' + d);
  });
  await caso('mis iconos', async () => {
    await poner([{ name: 'Inicio', keys: [], perfil: ['a'] }], { mis_iconos: ['x', 'y', 'z'] }); await cambia(q, c => { c.mis_iconos = ['q', 'x', 'z']; c.pages[0].perfil.push('q'); }); await q.evaluate(() => flush()); await cambia(p, c => { c.mis_iconos.unshift('p'); c.pages[0].perfil.push('p'); });
    const g = await calma(); ck(g && [...g.mis_iconos].sort().join('') === 'pqxz' && g.pages[0].perfil.sort().join('') === 'apq', 'los iconos propios que añade cada uno están todos, y los que quita uno, no', g && JSON.stringify([g.mis_iconos, g.pages[0].perfil]));
  });
  await caso('deshacer', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0)] }]); await cambia(q, c => { c.pages[0].keys.push({ pos: 1, label: 'Allí' }); }); await q.evaluate(() => flush()); await cambia(p, c => { c.pages[0].keys[0].label = 'Aquí'; }); await calma();
    await p.evaluate(() => undo()); const a = nombres(await calma()); await p.evaluate(() => redo()); const d = nombres(await calma()); ck(a === 'Inicio:Aquí@0' && d === 'Inicio:Aquí@0,Allí@1', 'deshacer y rehacer también valen con lo que ha venido del otro', a + ' → ' + d);
  });

  console.log('— Salir del editor en el móvil');
  await caso('salir', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0)] }]); let falla = true; const listo = () => q.locator('#doneBtn').click(), nombre = async () => (await leer()).pages[0].keys[0].label;
    await q.route('**/api/config', r => falla && r.request().method() === 'PUT' ? r.abort() : r.continue()); await cambia(q, c => { c.pages[0].keys[0].label = 'Uno'; }); await q.waitForTimeout(400); falla = false; await listo(); await q.waitForFunction(() => window.cerrado); ck(await nombre() === 'Uno', 'si un guardado ha fallado antes, «Salir» lo guarda antes de salir', await nombre());
    falla = true; await q.evaluate(() => { cerrado = false; }); await cambia(q, c => { c.pages[0].keys[0].label = 'Dos'; }); await listo(); await q.waitForTimeout(700); const c1 = await q.evaluate(() => cerrado), t = await q.locator('#toast').innerText(); await q.waitForTimeout(500); await listo(); await q.waitForTimeout(100);
    ck(!c1 && /No se ha podido guardar/.test(t) && await q.evaluate(() => cerrado), 'si no se puede guardar, lo dice y no sale; tocando otra vez, sí', c1 + ' ' + t); await q.unroute('**/api/config');
    await q.evaluate(() => { cerrado = false; leaving = 0; }); await q.route('**/api/config', async r => { if (r.request().method() === 'PUT') await new Promise(ok => setTimeout(ok, 2500)); await r.continue(); }); await cambia(q, c => { c.pages[0].keys[0].label = 'Tres'; }); await listo(); await q.waitForFunction(() => window.cerrado); const n = await nombre(); await q.unroute('**/api/config');
    ck(n === 'Tres', 'si el móvil tarda en guardar, espera', n);
  });

  console.log('— Al azar');
  await caso('juntar', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0), tecla(1), tecla(5, { w: 2 })] }]);
    const r = await p.evaluate(async ([taller, semilla, ms]) => {
      eval(taller)(); save = () => naming(cfg, true); render = () => {}; toast = () => {}; autoIcon = () => {}; T.semilla(semilla); const t0 = Date.now(); let n = 0, base = T.copia(cfg);
      while (Date.now() - t0 < ms) { n++; const lado = () => { cfg = T.copia(base); page = 0; for (let i = T.azar(7); i > 0; i--) T.cambio(); return cfg; }; const allí = T.copia(lado()); lado(); const aquí = JSON.stringify(cfg);
        for (const [d, c] of [['allí', allí], ['aquí', cfg]]) { const v = cfg, pg = page; cfg = c; page = 0; const m = T.revisa(); cfg = v; page = pg; if (m.length) return { n, m: ['antes de juntar, ' + d + ': ' + m[0]] }; }
        const dato = () => JSON.stringify({ base, allí, aquí: JSON.parse(aquí) }); let m; try { m = T.junta(base, allí); } catch (e) { m = [(e.stack || e.message).split('\n').slice(0, 4).join(' ')]; } if (m.length) return { n, m, dato: dato() };
        // El otro recibe lo juntado: se queda igual, sin nada que devolver (si no, se lo estarían pasando sin parar).
        const junto = T.copia(cfg); cfg = T.copia(allí); page = 0; merge(allí, junto); if (!same(pieces(cfg), pieces(junto))) return { n, m: ['el otro no se queda igual'], dato: dato() };
        base = cfg.pages.length > 9 || cfg.pages.reduce((s, x) => s + x.keys.length, 0) > 60 ? T.copia(JSON.parse(JSON.stringify(base))) : junto; if (!T.azar(12)) { cfg = { cols: 5, rows: 3, pages: [{ name: 'I', keys: [] }] }; adopt(cfg); base = T.copia(cfg); }
        if (n % 200 === 0) await new Promise(ok => setTimeout(ok)); }
      return { n, m: [] }; }, [`(${taller})`, SEMILLA, SEG * 1000]);
    ck(!r.m.length, `${r.n} veces, cambios al azar en los dos sitios: al juntarlos no se pierde nada y todo queda en su sitio`, `semilla ${SEMILLA}, vez ${r.n}: ${r.m.slice(0, 3).join(' | ')} con ${(r.dato || '').slice(0, +process.env.LARGO || 1500)}`);
  });
  await caso('dos navegadores', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0), tecla(1), tecla(5, { w: 2 })] }]); const azar = dado(SEMILLA * 15485863);
    for (const e of [p, q]) await e.evaluate(([t, c, s]) => { eval(t)(); T.semilla(s); eval(c)(s); }, [`(${taller})`, `(${cable})`, SEMILLA + (e === p ? 0 : 5000)]);
    await p.evaluate(() => { save(); return flush(); }); // si en la primera tanda no cambia nada, en el móvil ya está como la dejan los editores
    const cortes = m => Promise.all([p, q].map(e => e.evaluate(m => { mal = m; }, m)));
    const t0 = Date.now(); let n = 0, fallo = ''; while (Date.now() - t0 < SEG * 1000 && !fallo) { n++; await cortes(azar(3) ? 0 : 60);
      const nombres = await Promise.all([p, q].map(async e => { const mios = []; for (let i = azar(4); i >= 0; i--) { mios.push(...await e.evaluate(() => { const v = window.vistos = window.vistos || new Map(), l = () => { const m = new Map(cfg.pages.flatMap(p => p.keys).map(k => [k.id, k.label])); for (const [id, x] of m) v.set(id, (v.get(id) || new Set()).add(x)); return m; }, a = l(); T.cambio(); const d = l();
        return [...d].filter(([id, x]) => a.get(id) !== x).concat([...a.keys()].filter(id => !d.has(id)).map(id => ['-' + id, [...v.get(id)]])); })); if (azar(2)) await e.evaluate(() => { flush(); }); if (azar(3) === 0) await e.evaluate(() => { poll(); }); } return mios; }));
      await cortes(0); const g = await calma(); if (!g) { fallo = 'no se ponen de acuerdo'; break; } const hay = new Set(g.pages.flatMap(x => x.keys.map(k => k.id)));
      // Una tecla nueva o cambiada tiene que seguir (con el último nombre que le haya puesto), salvo que la quite después quien la cambió, o el otro cuando ya le había llegado así.
      for (const [mios, suyos] of [nombres, [...nombres].reverse()]) for (const [id, x] of new Map(mios)) if (!id.startsWith('-') && !hay.has(id) && !mios.some(([i]) => i === '-' + id) && !suyos.some(([i, y]) => i === '-' + id && y.includes(x))) fallo = `se ha perdido «${x}», una tecla nueva o cambiada (${id}): ${JSON.stringify(nombres)}`;
      for (const e of [p, q]) { const m = await e.evaluate(() => T.revisa()); if (m.length) fallo = m[0]; } if (errs.length) fallo = errs.splice(0)[0];
      if (g.pages.length > 9 || hay.size > 60) { const c = await p.evaluate(() => { cfg = { ...cfg, pages: [{ name: 'I', keys: [] }] }; adopt(cfg); page = 0; save(); return flush(); }); if (!c || !await calma()) fallo = 'no se vacía'; } }
    ck(!fallo, `${n} tandas de cambios en dos navegadores, con cortes de cable: siempre acaban iguales y sin perder nada`, `semilla ${SEMILLA}, tanda ${n}: ${fallo}`);
  });
  await b.close(); console.log(bad ? 'FALLOS ' + bad : 'TODO CORRECTO'); process.exit(bad ? 1 : 0);
})().catch(e => { console.log('  ✗ excepción', e.message.slice(0, 500)); process.exit(1); });
