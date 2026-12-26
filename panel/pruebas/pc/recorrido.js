// El editor, como lo usa una persona: crear una tecla, elegir qué hace, cambiarle el aspecto, ordenar las páginas… en la
// pantalla del móvil (tumbado, con el dedo) y en la del ordenador (con el ratón).
const { N, abre } = require('./navegador');
const U = 'http://127.0.0.1:7880/'; let bad = 0;
const ck = (ok, w, x = '') => { console.log((ok ? '  ✓ ' : '  ✗ ') + w + (x !== '' ? '  [' + x + ']' : '')); if (!ok) bad++; };
const media = { type: 'media', key: 'next' }, tecla = (pos, mas = {}) => ({ pos, label: 'T' + pos, icon: '⭐', color: '#2A2F3A', action: media, ...mas });
// Lo que se sale de la pantalla o queda debajo de una esquina redondeada (de 32 dp, como la del móvil). Se ejecuta en la página.
const cortado = () => {
  const m = [], W = innerWidth, H = innerHeight, R = 32;
  for (const e of document.querySelectorAll('header button, .rail button, .rail input, .bar button, #grid > *')) {
    if (!e.checkVisibility({ visibilityProperty: true }) || (isOpen() && !wide.matches && !e.closest('#sheet'))) continue;
    const q = e.getBoundingClientRect(), n = e.textContent.trim() || e.id || e.placeholder || e.className, r = Math.min(parseFloat(getComputedStyle(e).borderRadius) || 0, q.width / 2, q.height / 2) * .29; // lo que se mete su propia esquina
    if (q.left < -1 || q.right > W + 1 || (q.top < -1 && !e.closest('.rail')) || (q.bottom > H + 1 && !e.closest('.rail'))) m.push(`«${n}» se sale`);
    if (document.documentElement.classList.contains('app')) for (const [x, y, dx, dy] of [[q.left + r, q.top + r, R, R], [q.right - r, q.top + r, W - R, R], [q.left + r, q.bottom - r, R, H - R], [q.right - r, q.bottom - r, W - R, H - R]])
      if ((dx === R ? x < R : x > W - R) && (dy === R ? y < R : y > H - R) && Math.hypot(x - dx, y - dy) > R) m.push(`«${n}», cortado por la esquina`);
  }
  if (document.documentElement.scrollWidth > W || $('#sheetBody').scrollWidth > $('#sheetBody').clientWidth) m.push('algo es más ancho que su sitio');
  return [...new Set(m)];
};
(async () => {
  const b = await abre();
  for (const [movil, sitio, modo, opc] of [[true, 'En el móvil', '?movil=1&esquina=32', { viewport: { width: 822, height: 393 }, ...(N === 'chromium' ? { hasTouch: true } : {}) }], [false, 'En el ordenador', '', { viewport: { width: 1440, height: 820 } }]]) {
    if (process.argv[2] && (process.argv[2] === 'movil') !== movil) continue; // «movil» u «ordenador»; si no se dice nada, los dos
    console.log('— ' + sitio);
    const c = await b.newContext(opc); if (movil) await c.addInitScript(() => { window.SDM = { close() {}, page() {} }; });
    const p = await c.newPage(); p.setDefaultTimeout(8000); let errs = []; p.on('pageerror', e => errs.push((e.stack || e.message).split('\n').slice(0, 3).join(' '))); p.on('console', m => { if (m.type() === 'error') errs.push(m.text()); });
    const toca = s => (typeof s === 'string' ? p.locator(s) : s)[opc.hasTouch ? 'tap' : 'click'](), leer = async () => { await p.waitForTimeout(60); await p.waitForFunction(() => !painting); await p.evaluate(() => flush()); return (await p.request.get(U + 'api/config')).json(); };
    const poner = async (pages, mas = {}) => { await p.goto('about:blank'); await p.request.put(U + 'api/config', { headers: { 'X-SDM': '1' }, data: { version: 1, saved: Date.now(), cols: 4, rows: 2, iconos_lucide: 1, pages, ...mas } }); await p.goto(U + modo); await p.waitForSelector('.slot, .key'); await p.waitForTimeout(400); };
    const caso = async (nombre, fn) => { try { await fn(); } catch (e) { ck(false, nombre, e.message.split('\n')[0].slice(0, 300)); } if (errs.length) ck(false, nombre + ': sin errores', errs.splice(0)[0]); };
    const entero = async donde => { await p.waitForTimeout(350); const m = await p.evaluate(`(${cortado})()`); if (m.length) ck(false, 'todo cabe: ' + donde, m.slice(0, 4).join(' | ')); return !m.length; };
    const elige = async id => { await toca(`[data-act="${id}"]`); await p.waitForTimeout(250); }, primera = g => g.pages[0].keys[0];
    const cierra = async () => { await toca('#sheetDone'); await p.waitForTimeout(380); };
    const lleva = async (de, a) => { const c = async t => { const r = await p.locator('#pages [data-page]', { hasText: t }).boundingBox(); return [r.x + r.width / 2, r.y + r.height / 2]; }, x = await c(de), y = await c(a); await p.mouse.move(...x); await p.mouse.down(); await p.mouse.move(...y, { steps: 6 }); await p.mouse.up(); await p.waitForTimeout(200); };

    await caso('crear una tecla', async () => {
      await poner([{ name: 'Inicio', keys: [] }]); await toca(p.locator('.slot').first()); await p.waitForTimeout(400);
      ck(await p.locator('.act').count() > 30 && await p.locator('#f-find').isVisible(), 'al crear una tecla, lo primero es elegir qué hace', await p.locator('.act').count());
      await p.locator('#f-find').fill('MICROFONO'); await p.waitForTimeout(100); const n = await p.locator('.act').allInnerTexts(); ck(n.length === 2 && /Silenciar un audio/.test(n[0]), 'el buscador encuentra por otras palabras, sin tildes y en mayúsculas', n.join(' | ').replace(/\n/g, ' '));
      await p.locator('#f-find').fill('xyz'); ck(/No hay nada/.test(await p.locator('.acts').innerText()), 'y si no hay nada, lo dice'); await toca(p.locator('.jump button', { hasText: 'Ordenador' })); await p.waitForTimeout(500);
      ck(await p.locator('#f-find').inputValue() === '' && await p.locator('[data-act="hotkey"]').isVisible(), 'los grupos llevan a su sitio');
      await elige('obs:SetCurrentProgramScene'); let k = primera(await leer()); ck(k.label === 'Escena' && k.color === '#3E63DD' && k.svg === 'clapperboard' && /^data:image\/png/.test(k.image), 'recibe nombre, icono y color', JSON.stringify([k.label, k.color, k.svg]));
      ck(/Falta elegir la escena/.test(await p.locator('.now').innerText()) && await p.locator('#tryBtn').isDisabled(), 'y dice lo que falta');
      await toca(p.locator('#sheetBody .chip', { hasText: 'A' })); k = primera(await leer()); ck(k.action.data.sceneName === 'A' && k.label === 'A' && !await p.locator('#tryBtn').isDisabled(), 'al elegir la escena, se queda con su nombre', JSON.stringify([k.label, k.action.data]));
    });
    await caso('cambiar lo que hace', async () => {
      await toca('#f-change'); ck(await p.locator('.act.sel').count() === 1 && /escena/.test(await p.locator('.act.sel').innerText()), 'al cambiarlo, se ve lo que hace ahora'); await toca('#sheetLeft'); ck(await p.locator('.now').isVisible(), 'y se puede volver sin tocar nada');
      await toca('#f-change'); await elige('sound:stop'); let k = primera(await leer()); ck(k.label === 'Parar sonidos' && k.svg === 'square' && k.color === '#4A5160' && k.action.stop, 'lo que puso el editor cambia solo', JSON.stringify([k.label, k.svg, k.color]));
      await p.locator('#f-label').fill('Mi nombre'); await toca('[data-tab="look"]'); await toca('.colors button >> nth=0'); await toca(p.locator('.icons button[title="fuego llama"], .icons button[title*="fuego"]').first()); k = primera(await leer()); const mio = [k.label, k.color, k.svg].join();
      await toca('[data-tab="what"]'); await toca('#f-change'); await elige('media:play_pause'); k = primera(await leer()); ck(mio === 'Mi nombre,#E5484D,flame' && [k.label, k.color, k.svg].join() === mio && k.action.key === 'play_pause', 'lo que has puesto tú, se queda', [mio, k.label, k.color, k.svg].join(' '));
      if (movil) { await cierra(); await toca('#undo'); } else await toca('#undo'); k = primera(await leer()); ck(k.action.stop && k.label === 'Mi nombre', 'se deshace de un paso', JSON.stringify(k.action));
      ck(await p.locator('#sheet.open').count() === (movil ? 0 : 1), movil ? 'y se ve el panel' : 'y la tecla sigue abierta'); if (movil) { await toca('#grid .key'); await p.waitForTimeout(400); }
      await toca('#f-change'); await toca(p.getByText('Que no haga nada')); k = primera(await leer()); ck(!k.action && await p.locator('.act').count() > 30, 'y puede quedarse sin hacer nada'); await cierra(); ck(await p.locator('#grid .todo').count() === 1, 'la tecla sin terminar lleva una marca');
    });
    await caso('en directo', async () => {
      await poner([{ name: 'Inicio', keys: [tecla(1), tecla(5)] }]); const chip = t => p.locator('#sheetBody .chip', { hasText: t }), nueva = async id => { await toca(p.locator('.slot').first()); await p.waitForTimeout(400); await elige(id); }, ultima = async () => (await leer()).pages[0].keys.at(-1);
      await nueva('obs:VolumeSlider'); await toca(chip('Mic')); let k = await ultima(); ck(k.h === 2 && k.pos === 0 && k.action.data.inputName === 'Mic' && !k.action.hotkey, 'el mezclador ocupa dos huecos si caben', JSON.stringify([k.pos, k.h, k.action]));
      ck(await p.locator('#stage .vol').count() === 1 && await p.locator('.gest').count() === 0 && await p.locator('#sheetBody .toggle').count() === 0, 'se ve como un mezclador y no ofrece lo que no vale para él'); await entero('el mezclador'); await cierra();
      await nueva('obs:Panic'); await p.waitForTimeout(200); await toca(chip(/^A$/)); k = await ultima(); ck(k.action.data.sceneName === 'A' && !(await p.locator('#tryBtn').isDisabled()), 'emergencia: con su escena', JSON.stringify(k.action)); await toca(chip('Ninguna')); k = await ultima(); ck(!(k.action.data || {}).sceneName, 'o sin ella', JSON.stringify(k.action)); await cierra();
      await nueva('counter'); await p.waitForTimeout(200); await toca(chip('Rotulo')); await p.locator('#f-antes').fill('Muertes: '); k = await ultima(); ck(k.action.obs_text === 'Rotulo' && k.action.obs_antes === 'Muertes: ', 'el contador, también en un texto de OBS', JSON.stringify(k.action)); await entero('el contador');
      await toca(chip(/^No$/)); k = await ultima(); ck(!('obs_text' in k.action) && !('obs_antes' in k.action), 'que se puede quitar', JSON.stringify(k.action)); await cierra();
      await nueva('timer:countdown'); await p.waitForTimeout(200); await p.route('**/api/obs', async r => { await new Promise(f => setTimeout(f, 400)); await r.continue(); }); await toca(chip(/^No$/)); await p.evaluate(() => drawKeySheet(true)); await chip(/^A$/).evaluate(e => { window.miro = e; });
      await p.waitForTimeout(900); ck(await p.evaluate(() => miro.isConnected), 'al llegar la misma lista de OBS, los botones no se cambian debajo del dedo'); await p.unroute('**/api/obs'); await toca(chip(/^A$/)); await toca(chip('Rotulo')); k = await ultima(); ck(k.action.fin.data.sceneName === 'A' && k.action.obs_text === 'Rotulo', 'la cuenta atrás cambia de escena al acabar', JSON.stringify(k.action)); await entero('la cuenta atrás'); await cierra();
      await p.reload(); await p.waitForSelector('.key'); ck((await leer()).pages[0].keys.at(-1).action.fin.request === 'SetCurrentProgramScene', 'y al volver a abrir el editor, sigue ahí');
    });
    await caso('el ordenador en una tecla', async () => {
      await poner([{ name: 'Inicio', keys: [tecla(1)] }]); const chip = t => p.locator('#sheetBody .chip', { hasText: t }), nueva = async id => { await toca(p.locator('.slot').first()); await p.waitForTimeout(400); await elige(id); await p.waitForTimeout(300); }, ultima = async () => (await leer()).pages[0].keys.at(-1);
      await nueva('system:output'); await toca(chip('Cascos')); await toca(chip('Altavoces')); let k = await ultima(); ck(JSON.stringify(k.action.outs) === JSON.stringify([{ id: 's1', name: 'Cascos' }, { id: 's0', name: 'Altavoces del MacBook Pro' }]), 'se eligen las salidas entre las que cambia', JSON.stringify(k.action)); await entero('las salidas');
      await toca(chip('Cascos')); await toca(chip('Altavoces')); k = await ultima(); ck(!('outs' in k.action) && !(await p.locator('#tryBtn').isDisabled()), 'o ninguna, y pasa por todas', JSON.stringify(k.action)); await cierra();
      await nueva('system:cpu'); k = await ultima(); ck(k.label === 'Procesador' && /^data:image/.test(k.image) && await p.locator('#tryBtn').isDisabled() && (await p.locator('#stage .num').innerText()) === '25 %', 'el procesador se ve con su número', JSON.stringify([k.label, k.action])); await entero('el procesador'); await cierra();
      for (const id of ['system:mem', 'system:temp', 'system:song']) { await nueva(id); k = await ultima(); ck(k.action.op === id.slice(7) && await p.locator('#grid .todo').count() === 0, id + ' no necesita nada más', JSON.stringify(k.action)); await entero(id); await cierra(); }
    });
    await caso('modo edición', async () => {
      const f = () => p.evaluate(() => page), orden = async () => (await leer()).pages.map(q => q.name).join(), centro = async s => { const r = await p.locator(s).first().boundingBox(); return [r.x + r.width / 2, r.y + r.height / 2]; };
      await poner([{ name: 'Uno', keys: [tecla(0), tecla(1)] }, { name: 'Dos', keys: [] }, { name: 'Tres', keys: [] }]);
      if (movil) {
        const m = await p.evaluate(() => { const $1 = s => document.querySelector(s), d = $1('#deck').getBoundingClientRect(), c = s => getComputedStyle($1(s)).backgroundColor; return { margen: [d.left, innerWidth - d.right, innerHeight - d.bottom].map(Math.round), ancho: +(d.width / innerWidth).toFixed(2), panel: c('#deck'), mesa: c('body'), hoja: c('#rail'), dice: $1('.mode').checkVisibility() ? $1('.mode').textContent : '' }; });
        ck(m.margen.every(x => x >= 8) && m.ancho >= .94 && m.panel === 'rgb(11, 13, 17)' && m.mesa !== m.panel && m.hoja === m.mesa && m.dice === 'Editando', 'se nota que se está editando: el panel, negro, sobre la mesa de color', JSON.stringify(m)); await entero('el editor');
      } else ck(!await p.locator('.mode').isVisible(), 'en el ordenador no hace falta el letrero');
      // Si el móvil va cargado, puede no llegar ningún movimiento entre pulsar y soltar: cuenta dónde se suelta.
      const suelta = async (s, a) => { await p.mouse.move(...await centro(s)); await p.mouse.down(); await p.waitForTimeout(350); await p.evaluate(([s, x, y]) => document.querySelector(s).dispatchEvent(new PointerEvent('pointerup', { clientX: x, clientY: y, pointerId: 1, isPrimary: true, bubbles: true })), [s, ...a]); await p.mouse.up(); await p.waitForTimeout(250); };
      const tres = await centro('#pages [data-page="2"]'); await suelta('#pages [data-page="0"]', [tres[0] + 12, tres[1]]); ck(await orden() === 'Dos,Tres,Uno' && await f() === 2 && await p.locator('.lifted').count() === 0, 'una página soltada de golpe queda donde se suelta', await orden());
      await suelta('#grid .key[data-pos="0"]', await centro('#grid .slot >> nth=2')); let k = (await leer()).pages[2].keys.map(k => k.label + k.pos).join(); ck(k === 'T04,T11' && await p.locator('.lifted, .drop').count() === 0 && (movil ? await p.locator('#sheet.open').count() === 0 : true), 'y una tecla también', k);
      await toca('#undo'); await toca('#undo'); k = (await leer()).pages[0].keys.map(k => k.label + k.pos).join(); ck(await orden() === 'Uno,Dos,Tres' && k === 'T00,T11', 'y se deshace', await orden() + ' ' + k);
    });
    await caso('dos dedos', async () => {
      const f = await (async () => { const pg = [0, 1, 2].map(n => ({ name: 'P' + n, keys: [0, 1, 2, 5].map(i => tecla(i)) })); pg[0].keys[3].action = { type: 'folder', page: 4 }; pg.push({ name: 'Carpeta', folder: true, id: 'c1', keys: [tecla(0)] }); await poner(pg); return () => p.evaluate(() => page); })();
      const antes = JSON.stringify((await leer()).pages.map(q => q.keys.map(k => k.pos))), sin = async w => ck(await p.locator('#sheet.open').count() === 0 && await p.locator('.lifted, .drop').count() === 0 && JSON.stringify((await leer()).pages.map(q => q.keys.map(k => k.pos))) === antes, w);
      if (process.env.FOTO) { await p.waitForTimeout(700); await p.screenshot({ path: process.env.FOTO + '3' + (movil ? '-m' : '-o') + '.png' }); }
      if (movil && opc.hasTouch) {
        const s = await c.newCDPSession(p), pon = (type, ...l) => s.send('Input.dispatchTouchEvent', { type, touchPoints: l.map(([x, y], id) => ({ x, y, id })) });
        const gesto = async (dx, dy = 0, tarde = 0, x = 400) => { await pon('touchStart', [x, 130]); if (tarde) await pon('touchMove', [x + Math.sign(dx) * 12, 130]); await pon('touchStart', [x + Math.sign(dx) * tarde, 130], [x + 90, 250]); for (let i = 1; i <= 8; i++) await pon('touchMove', [x + dx * i / 8, 130 + dy * i / 8], [x + 90 + dx * i / 8, 250 + dy * i / 8]); await pon('touchEnd', [x + dx, 130 + dy]); await pon('touchEnd'); await p.waitForTimeout(330); };
        await gesto(-120); ck(await f() === 1, 'dos dedos a la izquierda: la página siguiente', await f()); await sin('sin mover ni abrir ninguna tecla');
        await gesto(-120, 0, 12); ck(await f() === 2, 'aunque el segundo dedo llegue tarde', await f()); await gesto(-120); ck(await f() === 2, 'en la última no pasa nada'); await gesto(120); await gesto(120); ck(await f() === 0, 'a la derecha, la anterior', await f());
        await gesto(0, 110); await gesto(-20); ck(await f() === 0, 'ni de arriba abajo ni por un movimiento pequeño'); await sin('y siguen todas en su sitio');
        await p.locator('#grid .key').nth(3).evaluate(() => { const k = cfg.pages[0].keys.find(x => x.pos === 5); openFolderEditor(k); }); await p.waitForTimeout(500); const dentro = await f(); await gesto(120); await p.waitForTimeout(300); ck(dentro === 3 && await f() === 0, 'dentro de una carpeta, sale de ella', dentro + ' → ' + await f());
        await toca('#grid .key >> nth=0'); await p.waitForTimeout(400); ck(await p.locator('#sheet.open').count() === 1, 'y un toque normal sigue abriendo la tecla'); await gesto(-120); ck(await f() === 0, 'con la hoja abierta no cambia de página'); await cierra();
      } else if (!movil) {
        const r = await p.locator('#grid').boundingBox(), rueda = async d => { await p.mouse.move(r.x + r.width / 2, r.y + r.height / 2); for (let i = 0; i < 9; i++) await p.mouse.wheel(d, 0); await p.waitForTimeout(450); };
        await rueda(40); ck(await f() === 1, 'con dos dedos en el panel táctil, pasa una sola página', await f()); await rueda(-40); ck(await f() === 0, 'y vuelve', await f()); await sin('sin mover nada');
      }
    });
    await caso('Twitch', async () => {
      await poner([{ name: 'Inicio', keys: [tecla(1)] }]); await toca(p.locator('.slot').first()); await p.waitForTimeout(400); await elige('twitch:ad'); await p.waitForTimeout(300); await toca(p.locator('#sheetBody .chip', { hasText: '3 min' })); let k = (await leer()).pages[0].keys.at(-1);
      ck(k.action.seconds === 180 && k.action.confirm === true, 'el anuncio, con su duración y pidiendo mantenerla', JSON.stringify(k.action)); await entero('el anuncio'); await toca(p.getByText('Conectarla')); await p.waitForTimeout(400); await entero('la cuenta de Twitch');
      await p.locator('#s-twitch').fill('abcdefghijklmnopqrstuvwxyz1234'); await toca(p.getByText('Guardar y conectar')); await p.waitForSelector('.qr path', { timeout: 9000 }); ck(await p.locator('#s-twitch').count() === 0 && !await p.getByText('ABCDEFGH').isVisible(), 'enseña solo el QR'); if (process.env.FOTO) await p.screenshot({ path: process.env.FOTO + (movil ? '-m' : '-o') + '.png' });
      const qr = await p.evaluate(() => { const s = document.querySelector('.qr path').getAttribute('d'); let n = 0; for (const c of s) n = (n * 31 + c.charCodeAt(0)) >>> 0; return n; }); ck(qr === 1176125906, 'y el QR es el mismo que se comprobó con un lector', qr); await entero('el código'); ck(await p.evaluate(() => { const b = document.querySelector('#sheetBody').getBoundingClientRect(), q = document.querySelector('.qr').getBoundingClientRect(); return getComputedStyle(document.querySelector('.qr').parentNode).position === 'static' && q.left >= b.left && q.right <= b.right && q.bottom <= innerHeight; }), 'el QR se ve entero en su apartado');
      const si = await p.waitForSelector('text=Conectado como CanalDePrueba', { timeout: 14000 }).catch(() => null); ck(!!si, 'y dice con qué cuenta ha entrado'); await toca(p.getByText('Desconectar la cuenta')); await p.waitForTimeout(500); ck(await p.getByText('Conectado como').isVisible(), 'un toque sin querer no la desconecta'); await toca(p.getByText('Toca otra vez')); await p.waitForTimeout(500); ck(await p.locator('#s-twitch').count() === 0 && await p.getByText('Conectar la cuenta de Twitch').isVisible(), 'con dos sí; el ID sigue guardado y no se ve'); if (process.env.FOTO) await p.screenshot({ path: process.env.FOTO + '2' + (movil ? '-m' : '-o') + '.png' }); await cierra();
    });
    await caso('páginas hechas', async () => {
      await poner([{ name: 'Inicio', keys: [tecla(0)] }], { cols: 6, rows: 3 }); await toca('#pages .add'); await p.waitForTimeout(200); if (movil) { await toca('#pages .sel'); await p.waitForTimeout(400); await entero('la página vacía'); }
      await toca(p.locator((movil ? '#sheetBody' : '#side') + ' .chip', { hasText: 'Photoshop' })); await p.waitForTimeout(900); let c = await leer(), q = c.pages[1];
      ck(q.keys.length === 18 && q.name === 'Photoshop' && q.keys.every(k => /^data:image/.test(k.image) && k.action.keys) && q.keys[0].action.mac === 'cmd+z' && q.keys[0].action.keys === 'ctrl+z', 'llenan la página, con ⌘ en el Mac', JSON.stringify([q.name, q.keys.length, q.keys[0] && q.keys[0].action]));
      ck(await p.locator('#grid .key').count() === 18 && await p.locator('#grid .todo').count() === 0, 'y todas están completas'); await toca('#undo'); c = await leer(); ck(c.pages[1].keys.length === 0, 'se deshace de un toque');
      const mal = await p.evaluate(() => READY.flatMap(t => t.keys.filter(k => !ICONS[k[1]]).map(k => t.n + ': ' + k[1]))); ck(!mal.length, 'todos sus iconos existen', mal.join());
    });
    await caso('doble toque', async () => {
      await poner([{ name: 'Inicio', keys: [tecla(0)] }, { name: 'Dos', keys: [] }]); await toca('#grid .key'); await p.waitForTimeout(400); await toca(p.locator('.gest button', { hasText: 'Doble toque' })); await p.waitForTimeout(150); ck(await p.locator('[data-act="folder"]').count() === 0 && await p.locator('[data-act="page"]').count() === 1, 'en el doble toque se ofrece lo que vale para él');
      await elige('text'); await p.locator('#f-text').fill('hola'); let k = primera(await leer()); ck(k.action.key === 'next' && k.action.doble.text === 'hola' && k.label === 'T0' && k.icon === '⭐', 'se elige su acción sin cambiar el aspecto de la tecla', JSON.stringify(k.action));
      await toca(p.locator('.gest button', { hasText: 'Mantener' })); await elige('page'); k = primera(await leer()); ck(k.action.mantener.to === 2, 'y la de mantener', JSON.stringify(k.action.mantener)); await toca(p.locator('.now button', { hasText: 'Quitar' })); k = primera(await leer()); ck(!k.action.mantener && k.action.doble, 'que se puede quitar');
      await toca(p.locator('.gest button', { hasText: 'Un toque' })); await toca('#f-change'); await elige('timer:countdown'); await toca(p.locator('#sheetBody .chip', { hasText: '10' })); k = primera(await leer()); ck(k.action.seconds === 600 && k.action.doble.text === 'hola' && await p.locator('.gest button').count() === 2, 'un temporizador guarda el doble toque; mantenerlo ya lo reinicia', JSON.stringify(k.action));
      ck(await p.locator('#stage .num').innerText() === '10:00', 'y la tecla enseña el tiempo', await p.locator('#stage .num').innerText()); await cierra();
    });
    await caso('varias acciones', async () => {
      await poner([{ name: 'Inicio', keys: [] }]); await toca(p.locator('.slot').first()); await p.waitForTimeout(400); await elige('multi'); await toca(p.getByText('Añadir un paso', { exact: true })); ck(await p.locator('[data-act="multi"], [data-act="page"], [data-act="clock"]').count() === 0, 'en los pasos se ofrece lo que vale para ellos');
      await elige('text'); ck(await p.locator('#f-text').isVisible(), 'un paso al que le falta algo se abre para decirlo'); await p.locator('#f-text').fill('uno'); await toca('#sheetLeft'); await toca(p.getByText('Añadir una espera')); await toca(p.locator('.steps .stepper button').last()); await toca(p.getByText('Añadir un paso', { exact: true })); await elige('media:mute');
      let a = primera(await leer()).action.actions; ck(JSON.stringify(a.map(x => x.text || x.ms || x.key)) === '["uno",750,"mute"]', 'pasos y esperas, en orden', JSON.stringify(a)); await toca(p.locator('.steps button[title="Subir"]').last()); await toca(p.locator('.steps button[title="Quitar"]').first()); a = primera(await leer()).action.actions; ck(JSON.stringify(a.map(x => x.text || x.ms || x.key)) === '["mute",750]', 'se ordenan y se quitan', JSON.stringify(a));
      await toca(p.locator('.steps button', { hasText: 'Editar' })); await toca('#f-change'); await elige('media:next'); a = primera(await leer()).action.actions; ck(a[0].key === 'next' && await p.locator('#sheetTitle').innerText() === 'Paso 1', 'y se cambian', JSON.stringify(a)); await entero('un paso'); await cierra();
    });
    await caso('carpetas', async () => {
      await poner([{ name: 'Inicio', keys: [] }]); await toca(p.locator('.slot').first()); await p.waitForTimeout(400); await elige('folder'); await p.locator('#f-label').fill('Risas'); await toca(p.getByText('Abrirla y llenarla')); await p.waitForTimeout(500);
      ck(/Risas/.test(await p.locator('#pages').innerText()) && await p.locator('#tip').isVisible(), 'una carpeta nueva se abre vacía y dice qué hacer', (await p.locator('#pages').innerText()).replace(/\s+/g, ' ')); await toca(p.getByText('Carpeta vacía')); await p.waitForTimeout(400); ck(await p.locator('#f-label').isVisible(), 'y tocar el cartel crea la primera tecla'); await elige('media:next'); await cierra();
      await toca('#pages .add'); await p.waitForTimeout(400); await p.locator('#s-name').fill('Chistes'); let g = await leer(); ck(g.pages[1].name === 'Chistes' && primera(g).label === 'Chistes', 'cambiar el nombre de la carpeta cambia el de su tecla', primera(g).label); if (movil) await cierra();
      await toca('#pages .back'); await p.waitForTimeout(600); ck(await p.locator('#grid .minis i').count() === 1, 'y su tecla enseña lo que tiene dentro'); await toca('#grid .key'); await p.waitForTimeout(400); await toca('#f-change'); await elige('media:next'); g = await leer(); const sin = g.pages.length;
      await toca(p.locator('#toast button', { hasText: 'Deshacer' })); g = await leer(); ck(sin === 1 && g.pages.length === 2 && g.pages[1].keys.length === 1 && primera(g).action.page === 2, 'si deja de ser una carpeta, se avisa y se puede deshacer', sin + ' ' + JSON.stringify(primera(g).action)); if (await p.locator('#sheet.open').count()) await cierra();
    });
    await caso('aspecto', async () => {
      await poner([{ name: 'Inicio', keys: [tecla(0), tecla(2)] }]); await toca('#grid .key >> nth=0'); await p.waitForTimeout(400); await toca('[data-tab="look"]'); await entero('el aspecto'); await toca('.sizemap button >> nth=5'); let k = primera(await leer()); ck(k.w === 2 && k.h === 2, 'el tamaño se elige tocando hasta dónde llega', k.w + '×' + k.h);
      ck(await p.locator('.sizemap button >> nth=2').isDisabled(), 'sin pisar a otra tecla'); await toca('.sizemap button >> nth=0'); k = primera(await leer()); ck(k.w === 1 && k.h === 1, 'y se vuelve a encoger'); await toca(p.locator('.seg button', { hasText: 'Iconos' })); await p.locator('#f-isearch').fill('cafe'); await toca('.icons button >> nth=0'); k = primera(await leer()); ck(k.svg === 'coffee' && !k.icon, 'los iconos se buscan sin tildes', k.svg);
      await toca('.colors button >> nth=2'); await p.waitForTimeout(300); const t = primera(await leer()); ck(t.color === '#E2A400' && t.text_color === '#111111' && t.image !== k.image, 'con un color claro, el nombre y el icono pasan a ser negros', t.text_color); await cierra();
    });
    await caso('páginas', async () => {
      await poner([{ name: 'Inicio', keys: [tecla(0, { action: { type: 'page', to: 2 } }), tecla(1, { action: { type: 'folder', page: 3 } })] }, { name: 'Dos', keys: [tecla(3)] }, { name: 'C', folder: true, keys: [] }]);
      await toca('#pages .add'); let g = await leer(); ck(g.pages.length === 4 && await p.locator('#pages .sel').innerText() === 'Página 3' && await p.locator('#tip').isVisible(), 'una página nueva se abre, y dice qué hacer', g.pages.map(x => x.name).join());
      if (movil) await toca('#pages .sel'); await p.waitForTimeout(400); await p.locator('#s-name').fill('Juegos'); await entero('la página'); if (movil) await cierra(); await lleva('Juegos', 'Dos'); g = await leer(); ck(g.pages.map(x => x.name).join() === 'Inicio,Juegos,C,Dos' && primera(g).action.to === 4 && await p.locator('#pages .sel').innerText() === 'Juegos', 'se le pone nombre y se arrastra a otro sitio, y las teclas siguen llevando a la suya', g.pages.map(x => x.name).join() + ' ' + JSON.stringify(primera(g).action));
      if (movil) { await toca('#pages .sel'); await p.waitForTimeout(400); }
      await toca(p.getByText('Añadir un programa')); await p.waitForTimeout(400); const l = p.locator((movil ? '#sheet' : '#side') + ' .row.pick'); if (await l.count()) { const n = (await l.first().innerText()).trim(); await toca(l.first()); g = await leer(); ck(g.pages[1].perfil.length === 1 && (await p.locator((movil ? '#sheet' : '#side') + ' .row', { hasText: 'Quitar' }).innerText()).includes(n), 'se abre sola con el programa que se elija, por su nombre', n + ' ' + g.pages[1].perfil); } else ck(/Usa unos segundos/.test(await p.locator(movil ? '#sheet' : '#side').innerText()), 'dice cómo elegir con qué programa se abre sola');
      await toca('#delPage'); g = await leer(); ck(g.pages.length === 3 && await p.locator('#sheet.open').count() === 0, 'se elimina'); await toca(p.locator('#toast button')); g = await leer(); ck(g.pages.length === 4 && g.pages[1].name === 'Juegos', 'y se recupera desde el aviso', g.pages.map(x => x.name).join());
    });
    await caso('con mi OBS', async () => {
      await poner([{ name: 'Inicio', keys: [] }]); await p.waitForTimeout(2300); await toca(p.getByText('Llenarla con mi OBS')); await p.waitForTimeout(900); const g = await leer(), ks = g.pages[0].keys.map(k => k.label).join(); ck(g.pages.length === 1 && ks === 'Directo,Grabar,Micro,A,Captura,Parar sonidos' && g.pages[0].keys.every(k => k.image), 'una página vacía se llena con lo que hay en OBS', ks);
    });
    await caso('nombres largos', async () => {
      await poner([{ name: 'Inicio', keys: [tecla(0, { label: 'Transmisión en directo' }), tecla(1, { label: 'Una línea\ny otra bastante más larga' }), tecla(2, { label: 'Una palabra', action: { type: 'counter', id: 'c' } }), tecla(3, { label: 'x'.repeat(40) })] }], { cols: 8, rows: 3 });
      const m = await p.evaluate(() => [...document.querySelectorAll('#grid .lb, #grid .num')].map(e => ({ t: e.textContent, s: parseFloat(getComputedStyle(e).fontSize) / geo.u, no: e.scrollWidth > e.clientWidth + 1 || e.offsetTop < 0 })));
      ck(m.length === 5 && m.filter(x => x.no).map(x => x.t).join() === 'x'.repeat(40) && m[0].t === 'Transmisión\nen directo' && m[0].s > 10, 'los nombres largos caben enteros en su tecla, en dos líneas si hace falta', JSON.stringify(m.map(x => [x.t, +x.s.toFixed(1), x.no]))); await entero('con teclas pequeñas');
    });
    await caso('todo cabe', async () => {
      await poner([{ name: 'Inicio', keys: [...Array(18).keys()].map(i => tecla(i)) }, { name: 'Una página con nombre largo', keys: [] }, { name: 'Tres', keys: [] }, { name: 'Cuatro', keys: [] }], { cols: 6, rows: 3 }); let ok = await entero('el panel'); await toca('#grid .key >> nth=17'); ok = await entero('una tecla') && ok; await cierra(); await toca('#settingsBtn');
      for (const s of ['pantalla', 'obs', 'pc', 'act', 'copia', 'movil']) { await toca(`[data-set="${s}"]`); ok = await entero('los ajustes: ' + s) && ok; } ck(ok, movil ? 'nada se sale de la pantalla ni queda bajo sus esquinas redondeadas' : 'nada se sale de la pantalla'); await cierra();
    });
    if (movil) await caso('atrás', async () => {
      await poner([{ name: 'Inicio', keys: [tecla(0, { action: { type: 'multi', actions: [media] } })] }]); const atras = () => p.evaluate(() => sdmBack()), ve = () => p.evaluate(() => [isOpen(), trail.length].join()); await toca('#grid .key'); await p.waitForTimeout(400); await toca(p.locator('.steps button', { hasText: 'Editar' })); await toca('#f-change'); const v = [await ve()]; for (let i = 0; i < 3; i++) { await atras(); v.push(await ve()); } ck(v.join(' ') === 'true,2 true,1 true,0 false,0' && !await atras(), '«Atrás» vuelve de pantalla en pantalla y, al final, sale', v.join(' '));
      await toca('#settingsBtn'); await p.waitForTimeout(100); ck(await p.locator('#sheet.open').count() === 1, 'el toque que abre los ajustes no los cierra');
    });
    else await caso('con el panel a la vista', async () => {
      await poner([{ name: 'Inicio', keys: [tecla(0), tecla(1)] }]); await toca('.slot >> nth=0'); await toca('#grid .key >> nth=1'); ck(await p.locator('#f-label').inputValue() === 'T1' && await p.locator('#grid .key').count() === 2, 'al tocar otra tecla se pasa a ella, y la que se dejó vacía se quita', await p.locator('#f-label').inputValue());
      const caja = async l => { const r = await p.locator(l).boundingBox(); return [r.x + r.width / 2, r.y + r.height / 2]; }, a = await caja('#grid .key >> nth=1'), d = await caja('.slot >> nth=-1'); await p.mouse.move(...a); await p.mouse.down(); await p.mouse.move(...d, { steps: 5 }); await p.mouse.up(); const g = await leer(); ck(g.pages[0].keys[1].pos === 7 && await p.locator('#sheet.open').count() === 1, 'se puede mover con la tecla abierta', g.pages[0].keys[1].pos);
      await p.mouse.click(300, 790); ck(await p.locator('#sheet.open').count() === 0, 'y al tocar fuera, se cierra'); await p.locator('#grid .key').first().focus(); await p.keyboard.press('Enter'); ck(await p.locator('#f-label').inputValue() === 'T0', 'también se abre con el teclado'); await p.keyboard.press('Escape');
      await toca('#grid .key >> nth=0'); await toca('#f-change'); await elige('hotkey'); await p.locator('#f-capture').click(); await p.keyboard.press('Control+Shift+KeyM'); const k = primera(await leer()); ck(k.action.keys === 'ctrl+shift+m' && k.action.mac === 'cmd+shift+m', 'un atajo se graba pulsándolo', JSON.stringify(k.action));
      await toca(p.locator('#sheetBody .chip', { hasText: 'Mayús' })); await toca(p.locator('#sheetBody .toggle').first()); const z = primera(await leer()); ck(z.action.keys === 'ctrl+m' && z.action.mac === 'ctrl+m', 'o se monta tocando, con o sin ⌘ en el Mac', JSON.stringify(z.action));
    });
    await c.close();
  }
  await b.close(); console.log(bad ? 'FALLOS ' + bad : 'TODO CORRECTO'); process.exit(bad ? 1 : 0);
})().catch(e => { console.log('  ✗ excepción', e.message.slice(0, 500)); process.exit(1); });
