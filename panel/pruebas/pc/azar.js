// El editor usado al azar: configuraciones sin sentido y, después, clics, textos, arrastres, deshacer y cambios de
// cuadrícula, comprobando tras cada paso que no hay errores y que la configuración sigue bien. Encuentra lo que a nadie
// se le ocurre probar. Al fallar dice la semilla y los últimos pasos:  SEMILLA=7 SEG=60 node azar.js
const nav = require('./navegador');
const U = 'http://127.0.0.1:7880/', SEMILLA = +process.env.SEMILLA || 1, SEG = +process.env.SEG || 12; let mal = 0;
const ck = (ok, t, x) => { console.log((ok ? '  ✓ ' : '  ✗ ') + t + (ok ? '' : '  ' + x)); if (!ok) mal++; };
let d; const empieza = parte => { d = nav.dado(SEMILLA * 7919 + parte); }, azar = n => d(n), uno = l => l[azar(l.length)], varios = (n, f) => Array.from({ length: azar(n) }, f);

// ---- Datos sin sentido
const TEXTOS = ['', 'a', 'ñ😀', 'ctrl+c', '+', 'x'.repeat(300), '<img src=x onerror="window.ajeno=1">', 'back', '#zzz', 'red', 'data:image/png;base64,AAAA', '-1', 'null', '__proto__', 'constructor', 'lock', 'ToggleInputMute', 'title', 'poll', 'prediction', 'say', 'mode', 'clear', 'slow_mode', 'foto', 'hora'];
const NUMEROS = [0, 1, -1, 2, 3, 7, 99, 1e9, -5.5, 0.1, true, false, null];
const TIPOS = ['hotkey', 'text', 'media', 'obs', 'counter', 'timer', 'multi', 'wait', 'clock', 'folder', 'page', 'chat', '', 'app', 'volume', 'url', 'command', 'system', 'sound', 'none', 'nada', 'twitch', 'summary'];
const con = (campos, p, d) => Object.fromEntries(campos.filter(() => azar(100) < p).map(c => [c, raro(d + 1)]));
const raro = (d = 0) => { const q = azar(d < 3 ? 9 : 6); return q < 3 ? uno(NUMEROS) : q < 6 ? uno(TEXTOS) : q === 6 ? varios(4, () => raro(d + 1)) : q === 7 ? accion(d + 1) : con(['inputName', 'sceneName', 'app', 'name', 'type', 'mac'], 50, d); };
const accion = d => ({ type: azar(25) ? uno(TIPOS) : raro(d + 1), ...con(['keys', 'mac', 'text', 'key', 'request', 'data', 'hotkey', 'id', 'step', 'app', 'name', 'en', 'url', 'path', 'file', 'volume', 'to', 'page', 'doble', 'mantener', 'mode', 'seconds', 'channel', 'op', 'hold', 'ptt', 'confirm', 'ms', 'actions', 'title', 'choices', 'game', 'announce'], 18, d),
  ...(azar(2) ? { page: 1 + azar(5), to: 1 + azar(5) } : {}), ...(d < 3 && azar(2) ? { actions: varios(4, () => azar(8) ? accion(d + 1) : raro(3)) } : {}) });
const tecla = () => ({ ...(azar(9) ? {} : { lleno: quiza(true, 3) }), pos: azar(6) ? azar(40) : raro(2), ...con(['w', 'h', 'label', 'icon', 'color', 'text_color', 'image', 'svg', 'orig_r', 'orig_c', 'orig_w', 'orig_h'], 30, 1), action: azar(12) ? accion(1) : raro(2) });
const pagina = (_, i) => ({ name: azar(5) ? 'P' + i : raro(2), ...(azar(4) ? {} : { folder: azar(5) ? true : raro(3) }), ...(azar(6) ? {} : { overflow_of: azar(2) ? 'P' + azar(5) : raro(3) }), ...con(['perfil', 'ocultos'], 15, 0), ...(azar(5) ? {} : { volumenes: azar(6) ? true : raro(2), ...(azar(2) ? { keys: [], folder: false } : {}) }), ...(azar(4) ? {} : { fondo: fondo() }), keys: azar(15) ? varios(9, () => azar(15) ? tecla() : raro(2)) : raro(2) });
// Un aspecto casi bueno: cada cosa, a veces, con algo sin sentido.
const quiza = (v, n = 8) => azar(n) ? v : raro(2), color = () => quiza(uno(['#0a0f2c', '#ffd3e6', '#807060', '#112233'])), fondo = () => quiza(azar(3) ? { ...(azar(3) ? {} : { mueve: quiza(true, 3) }), id: 'x', c: quiza(varios(4, color)), a: quiza(azar(360)), luces: quiza(varios(3, () => quiza([.5, .5, .5, .5, color(), .5]))), trama: quiza([uno(['estrellas', 'lunares', 'cuadros', 'petalos', 'x']), color(), .4]), b: color() } : { foto: quiza(uno(['f', 'g'])), velo: quiza(.3), b: color() });
const aspecto = () => quiza({ ...(azar(3) ? { fondo: fondo() } : {}), estilo: quiza(uno(['', 'plana', 'cristal', 'neon', 'sobria'])), colores: quiza(uno(['pastel', 'oscuros', 'uno'])), color: color(), forma: quiza(uno(['recta', 'suave', 'redonda'])), separacion: quiza(uno(['junta', 'amplia'])), letra: quiza(uno(['redonda', 'mano'])), nombres: quiza(uno(['no', 'grandes'])), huecos: quiza(false) });
const FOTO = 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAoAAAAKCAYAAACNMs+9AAAAFUlEQVR42mNk+M9Qz0AEYBxVSF+FABJADveWkH6oAAAAAElFTkSuQmCC';
const configuracion = () => ({ ...(azar(2) ? { aspecto: aspecto(), fotos: quiza({ f: quiza(FOTO) }) } : {}), cols: azar(4) ? 2 + azar(9) : raro(2), rows: azar(4) ? 1 + azar(6) : raro(2), ...con(['brightness', 'ordenador', 'obs', 'twitch', 'barra', 'saved', 'mis_iconos', 'iconos_lucide', 'salvapantallas', 'gesto_paginas', 'barra_sin', 'reposo', 'reposo_foto', 'avisos_twitch', 'resumen'], 25, 0), pages: azar(20) ? varios(6, (_, i) => azar(15) ? pagina(_, i) : raro(2)) : raro(1) });

// ---- Lo que siempre tiene que cumplirse (se ejecuta en la página). Devuelve lo que no.
const revisa = () => {
  const m = [], C = cfg.cols, R = cfg.rows, abren = {}, una = JSON.stringify(cfg), ahora = cfg;
  if (!(C >= 1 && C <= 12 && R >= 1 && R <= 8)) return [`cuadrícula de ${C}x${R}`]; if (!cfg.pages[page]) return ['la página que se ve no existe']; if (!cfg.pages.some(p => !p.folder)) m.push('no queda ninguna página');
  cfg.pages.forEach((p, i) => { const sitios = new Set(); for (const k of p.keys) { const w = k.w || 1, h = k.h || 1;
    if (!(k.pos >= 0) || k.pos % C + w > C || Math.floor(k.pos / C) + h > R) { m.push(`tecla fuera (${i}/${k.pos})`); continue; } for (const n of cellsOf(k.pos, w, h)) { if (sitios.has(n)) m.push(`teclas encima (${i}/${n})`); sitios.add(n); }
    if (k.action && k.action.type === 'folder') { const j = k.action.page - 1; if (!isFolderPage(j)) m.push(`tecla de carpeta que no abre una carpeta (${i}/${k.pos})`); abren[j] = (abren[j] || 0) + 1; } } });
  cfg.pages.forEach((p, i) => { if (p.folder && abren[i] !== 1) m.push(`carpeta «${p.name}» con ${abren[i] || 0} teclas que la abren`); });
  const ve = document.querySelectorAll('#grid .key').length, hay = keys().length, lado = $('#side #s-name'), q = cfg.pages[page]; if (ve !== hay && !(isOpen() && !wide.matches)) m.push(`en pantalla hay ${ve} teclas de ${hay}`);
  // Al lado, las funciones o la página que se ve (en una que se llena sola, solo la página).
  if (wide.matches && !isOpen()) { const f = $('#side .acts'); if (f ? lado || isVols(q) || !f.firstChild || !$('#side [data-lado="acts"].sel') : !lado || lado.value !== (q.name || '') || !!$('#side #delPage') !== (!!q.folder || cfg.pages.filter(p => !p.folder).length > 1)) m.push('al lado no está la página que se ve'); }
  const que = (a, b, d) => { if (JSON.stringify(a) === JSON.stringify(b)) return ''; if (!isObj(a) || !isObj(b)) return `${d}: ${JSON.stringify(a)} → ${JSON.stringify(b)}`.slice(0, 300); return Object.keys({ ...a, ...b }).map(n => que(a[n], b[n], d + '.' + n)).find(x => x) || d + ': otro orden'; };
  adopt(JSON.parse(una)); if (JSON.stringify(cfg) !== una) m.push('volver a leerla la cambia: ' + que(JSON.parse(una), JSON.parse(JSON.stringify(cfg)), 'cfg')); cfg = ahora; if (window.ajeno) m.push('se ejecuta código de un texto'); return m; };

(async () => {
  const b = await nav.abre(), c = await b.newContext({ viewport: { width: 1200, height: 950 } }), p = await c.newPage(), errs = [];
  p.on('pageerror', e => nav.cortada(e.message) || errs.push((e.stack || e.message).split('\n').slice(0, 4).join(' '))); p.on('dialog', d => d.type() === 'beforeunload' || azar(4) ? d.accept() : d.dismiss()); c.on('page', q => { if (q !== p) q.close().catch(() => {}); });
  // Los clics de aquí los hace un dedo inventado, y Firefox no lo reconoce.
  await c.addInitScript(() => { const f = Element.prototype.setPointerCapture; Element.prototype.setPointerCapture = function (id) { try { f.call(this, id); } catch {} }; });
  const abre = async modo => { await p.goto(U + modo); await p.waitForFunction(() => loaded); };

  empieza(0); await p.route('**/api/config', r => r.request().method() === 'PUT' ? r.fulfill({ json: { ok: true } }) : r.continue()); await abre('?movil=1'); let n = 0, fallo = '', t0 = Date.now();
  while (Date.now() - t0 < SEG * 500 && !fallo) { n++; const dato = JSON.stringify(configuracion());
    const m = await p.evaluate(([dato, revisa]) => { try { closeSheet(true); adopt(JSON.parse(dato)); page = firstMain(); past = []; future = []; render(); const m = eval(revisa)(); if (m.length) return m;
      cfg.pages.forEach((q, i) => { page = i; render(); for (const k of [...q.keys].slice(0, 2)) { openKey(k); closeSheet(true); } }); page = firstMain(); openSettings(); closeSheet(true); resizeGrid(3, 2); resizeGrid(6, 3); return eval(revisa)(); } catch (e) { return [(e.stack || e.message).split('\n').slice(0, 4).join(' ')]; } }, [dato, `(${revisa})`]);
    if (m.length || errs.length) fallo = [...m, ...errs].slice(0, 3).join(' | ') + ' con ' + dato.slice(0, 1500); }
  ck(!fallo, `${n} configuraciones sin sentido: el editor se abre, y cada tecla y cada carpeta quedan en su sitio`, fallo); 
  // Antes de seguir se deja la página: si no, lo último sin sentido que quedara por guardar se mezclaría con lo que viene ahora.
  await p.goto('about:blank'); await p.unroute('**/api/config');

  const media = { type: 'media', key: 'next' }, base = { version: 1, saved: 5, cols: 5, rows: 3, iconos_lucide: 2, pages: [
    { name: 'Inicio', keys: [{ pos: 0, label: 'C', icon: '📁', action: { type: 'folder', page: 3 } }, { pos: 1, w: 2, h: 2, label: 'Gran', icon: '⭐', action: { ...media, doble: { type: 'page', to: 2 } } }, { pos: 4, label: 'V', action: { type: 'multi', actions: [media, { type: 'wait', ms: 500 }] } }, { pos: 14, label: 'T', action: { type: 'timer', mode: 'countdown', seconds: 60, id: 't' } }] },
    { name: 'Dos', keys: [{ pos: 7, label: 'P', action: { type: 'page', to: 1 } }] }, { name: 'C', folder: true, keys: [{ pos: 0, label: 'D', action: { type: 'folder', page: 4 } }] }, { name: 'D', folder: true, keys: [{ pos: 3, label: 'n', action: media }] }] };
  const paso = async () => { const r = azar(100);
    if (r < 55) return p.evaluate(n => { // un botón, casilla o tecla cualquiera de los que se ven
      const hoja = $('#sheet').classList.contains('open'), l = [...(hoja ? $('#sheet') : document.body).querySelectorAll('button, .key, .slot, .row.pick, input[type=checkbox]')].filter(e => e.offsetParent && !e.disabled && (hoja || !e.closest('#sheet')) && !/Descargar|Restaurar|Elegir (un sonido|otro)|Añadir una imagen/.test(e.textContent + e.ariaLabel));
      const f = l.filter(e => e.closest('#side .acts')), otros = l.filter(e => !f.includes(e)), e = f.length && n % 8 === 0 ? f[(n >> 3) % f.length] : otros[n % otros.length]; if (!e) return 'nada'; // las funciones son muchas: que no salgan casi siempre ellas
      if (e.matches('.key, .slot')) { const q = e.getBoundingClientRect(), o = { bubbles: true, clientX: q.x + 9, clientY: q.y + 9, pointerId: 1, isPrimary: true, button: 0, pointerType: 'mouse' }; for (const t of ['pointerdown', 'pointerup']) e.dispatchEvent(new PointerEvent(t, o)); }
      e.click(); return `clic «${e.textContent.trim().slice(0, 20)}»`; }, azar(1e6));
    if (r < 76) return p.evaluate(([n, t]) => { const l = [...document.querySelectorAll('#sheet.open input:not([type=file]):not([type=checkbox]), #sheet.open textarea, #sheet.open select, #side input')].filter(e => e.offsetParent), e = l[n % l.length]; if (!e) return 'sin campo';
      if (e.matches('select')) e.selectedIndex = n % e.options.length; else { e.focus(); e.value = t; } for (const v of ['input', 'change']) e.dispatchEvent(new Event(v, { bubbles: true })); return `${e.id || e.type}=${e.value.slice(0, 20)}`; }, [azar(1e6), uno(['', 'Casa', 'ctrl+shift+m', '4455', 'hola «ñ» 😀', 'https://a.es', '<b>x</b>'])]);
    if (r < 79) { const de = await p.evaluate(n => { const l = [...document.querySelectorAll('#side .act')].filter(e => { const q = e.getBoundingClientRect(); return q.top > 230 && q.bottom < innerHeight; }), e = isOpen() || !l.length ? null : l[n % l.length].getBoundingClientRect(); return e && [e.x + 20, e.y + 20]; }, azar(1e6)), a = uno(await p.evaluate(() => [...document.querySelectorAll('#grid > *')].map(e => { const q = e.getBoundingClientRect(); return [q.x + q.width / 2, q.y + q.height / 2]; }))); if (!de) return 'nada';
      await p.mouse.move(...de); await p.mouse.down(); await p.mouse.move(...a, { steps: 4 }); if (!azar(4)) await p.keyboard.press('Escape'); await p.mouse.up(); return 'arrastra una función'; }
    if (r < 84) { const pag = !azar(4), l = await p.evaluate(s => document.querySelector('#sheet.open') ? [] : [...document.querySelectorAll(s)].map(e => { const { x, y, width, height } = e.getBoundingClientRect(); return { x, y, width, height }; }), pag ? '#pages [data-page]' : '#grid > *'); if (!l.length) return 'nada'; const A = uno(l), B = uno(l), z = azar(2) ? .5 : .97;
      await p.mouse.move(A.x + A.width * z, A.y + A.height * z); await p.mouse.down(); await p.mouse.move(B.x + B.width / 2, B.y + B.height / 2, { steps: 4 }); await p.mouse.up(); return pag ? 'arrastra una página' : z > .9 ? 'arrastra la esquina' : 'arrastra'; }
    if (r < 91) { const t = uno(['Control+z', 'Control+y', 'Delete', 'Escape']); await p.keyboard.press(t); return t; }
    if (r < 96) { await p.evaluate(() => closeSheet()); return 'cierra'; }
    return p.evaluate(([a, d]) => { if (sheetMode === 'key') return 'nada'; resizeGrid(a, d); return `cuadrícula de ${a}x${d}`; }, [2 + azar(9), 1 + azar(6)]); };
  for (const [modo, nombre] of [['?movil=1', 'en el móvil'], ['', 'desde el ordenador']]) {
    await p.setViewportSize(modo ? { width: 822, height: 393 } : { width: 1200, height: 950 }); // la pantalla del móvil, tumbado, sin la muesca
    await p.goto('about:blank'); await p.request.put(U + 'api/config', { headers: { 'X-SDM': '1' }, data: base }); await abre(modo); const log = [], v = await p.evaluate(() => cfg.pages.map(q => q.name).join()); empieza(modo ? 1 : 2); // cada parte, siempre igual con la misma semilla
    if (v !== 'Inicio,Dos,C,D') ck(false, 'empieza con la configuración de la prueba', v); n = 0; fallo = ''; t0 = Date.now();
    while (Date.now() - t0 < SEG * 1000 && !fallo) { n++; log.push(await paso()); const m = await p.evaluate(`(${revisa})()`); if (m.length || errs.length) fallo = `${[...m, ...errs].slice(0, 3).join(' | ')} (semilla ${SEMILLA}, paso ${n}: ${log.slice(-8).join(' → ')})`; }
    ck(!fallo, `${n} pasos al azar ${nombre}: sin errores y con todo en su sitio`, fallo); errs.length = 0;
    await p.evaluate(() => closeSheet()); await p.waitForTimeout(1500); const ig = await p.evaluate(async () => JSON.stringify(await (await fetch('/api/config')).json()) === JSON.stringify(cfg)); ck(ig || fallo, 'y lo guardado en el móvil es lo que se ve');
  }
  console.log(mal ? 'HAY FALLOS' : 'TODO CORRECTO'); await b.close(); process.exit(mal ? 1 : 0);
})().catch(e => { console.log('  ✗ excepción', e.message.slice(0, 500)); process.exit(1); });
