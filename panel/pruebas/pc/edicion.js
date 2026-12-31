// El editor en el navegador: lo que se edita se guarda bien, no se pierde ninguna tecla y no se queda atascado.
const { N, abre, cortada } = require('./navegador');
const U = 'http://127.0.0.1:7880/'; let bad = 0;
const ck = (ok, w, x = '') => { console.log((ok ? '  ✓ ' : '  ✗ ') + w + (x !== '' ? '  [' + x + ']' : '')); if (!ok) bad++; };
const tecla = (pos, action, mas = {}) => ({ pos, label: 'T' + pos, icon: '⭐', color: '#2A2F3A', ...(action ? { action } : {}), ...mas });
const MUEVE = 'R0lGODlhKAAoAIEAAP8AAAAAAAAAAAAAACH/C05FVFNDQVBFMi4wAwEAAAAh+QQACgAAACwAAAAAKAAoAAAIQwABCBxIsKDBgwgTKlzIsKHDhxAjSpxIsaLFixgzatzIsaPHjyBDihxJsqTJkyhTqlzJsqXLlzBjypxJs6bNmzgJBgQAIfkEAQoAAQAsAAAAACgAKACBAAD/AAAAAAAAAAAACEMAAQgcSLCgwYMIEypcyLChw4cQI0qcSLGixYsYM2rcyLGjx48gQ4ocSbKkyZMoU6pcybKly5cwY8qcSbOmzZs4CQYEADs=', QUIETO = 'R0lGODdhKAAoAIEAAP8AAAAAAAAAAAAAACwAAAAAKAAoAEAIQwABCBxIsKDBgwgTKlzIsKHDhxAjSpxIsaLFixgzatzIsaPHjyBDihxJsqTJkyhTqlzJsqXLlzBjypxJs6bNmzgJBgQAOw=='; // dos GIF: con dos fotogramas y con uno
const media = (mas = {}) => ({ type: 'media', key: 'next', ...mas });
(async () => {
  const b = await abre();
  const c = await b.newContext({ viewport: { width: 1200, height: 950 } }), p = await c.newPage(); let errs = [];
  p.on('pageerror', e => cortada(e.message) || errs.push(e.message)); p.on('dialog', d => d.accept());
  const leer = async () => { await p.waitForTimeout(600); return (await p.request.get(U + 'api/config')).json(); };
  const poner = async (pages, mas = {}) => {
    errs = []; await p.goto('about:blank');
    await p.request.put(U + 'api/config', { headers: { 'X-SDM': '1', Origin: 'http://127.0.0.1:7880' }, data: { version: 1, saved: Date.now(), cols: 4, rows: 2, iconos_lucide: 2, pages, ...mas } });
    await p.goto(U + '?movil=1'); await p.waitForSelector('.slot, .key'); await p.waitForTimeout(150);
  };
  // «edicion.js 1» y «edicion.js 2»: la mitad de los casos cada una, para hacerlas a la vez.
  const mitad = +process.argv[2] || 0; let cual = 0;
  const caso = async (nombre, fn) => { if (mitad && cual++ % 2 !== mitad - 1) return; try { await fn(); } catch (e) { ck(false, nombre, e.message.split('\n')[0].slice(0, 200)); } };
  const abrir = i => p.evaluate(i => { closeSheet(true); openKey(cfg.pages[page].keys[i]); }, i).then(() => p.waitForTimeout(150));
  const pestaña = t => p.locator('#pages button', { hasText: t }).click();
  const opciones = () => p.click('[data-lado="page"]'); // las de la página: al lado, detrás de las funciones

  console.log('— Escribir');
  await caso('escribir en un paso de «Varias»', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0, { type: 'multi', actions: [{ type: 'text', text: '' }] })] }]);
    await abrir(0); await p.locator('.steps button', { hasText: 'Editar' }).click(); await p.waitForTimeout(200);
    await p.locator('#f-text').click(); await p.keyboard.type('hola mundo', { delay: 15 });
    const a = (await leer()).pages[0].keys[0].action.actions[0]; ck(a.text === 'hola mundo', 'escribir en un paso de «Varias»', JSON.stringify(a));
  });
  await caso('escribir en el doble toque', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0, media({ doble: { type: 'hotkey', keys: '' } }))] }]);
    await abrir(0); await p.locator('.gest button', { hasText: 'Doble toque' }).click(); await p.waitForTimeout(200);
    await p.locator('#f-keys').click(); await p.keyboard.type('ctrl+shift+m', { delay: 15 });
    const a = (await leer()).pages[0].keys[0].action.doble; ck(a.keys === 'ctrl+shift+m' && a.mac === 'cmd+shift+m', 'escribir en el doble toque', JSON.stringify(a));
  });
  if (N === 'chromium') await caso('acentos', async () => {  // en Mac y Linux, «´» y «a» llegan como una composición
    await poner([{ name: 'Inicio', keys: [tecla(0, { type: 'text', text: '' }, { label: '' })] }]);
    await abrir(0); const s = await c.newCDPSession(p);
    for (const id of ['#f-label', '#f-text']) {
      await p.locator(id).click(); await p.keyboard.type('Pap');
      await s.send('Input.imeSetComposition', { text: '´', selectionStart: 1, selectionEnd: 1 }); await p.waitForTimeout(60);
      await s.send('Input.imeSetComposition', { text: 'á', selectionStart: 1, selectionEnd: 1 }); await p.waitForTimeout(60);
      await s.send('Input.insertText', { text: 'á' }); await p.waitForTimeout(60); await p.keyboard.type(' ñu');
    }
    const k = (await leer()).pages[0].keys[0]; ck(k.label === 'Papá ñu' && k.action.text === 'Papá ñu', 'los acentos salen bien en Mac y Linux', JSON.stringify([k.label, k.action.text]));
  });
  await caso('atajo sin ⌘', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0, { type: 'hotkey', keys: 'ctrl+a', mac: 'ctrl+a' })] }]);
    await abrir(0); await p.locator('#f-keys').fill('ctrl+b'); const a = (await leer()).pages[0].keys[0].action; ck(a.mac === 'ctrl+b', 'un atajo sin ⌘ cambia también en el Mac', JSON.stringify(a));
  });

  console.log('— Páginas y carpetas');
  const carpeta = n => ({ type: 'folder', page: n });
  await caso('borrar una carpeta', async () => {  // la página de la carpeta está antes que la página que se ve
    await poner([{ name: 'Inicio', keys: [] }, { name: 'C', folder: true, keys: [tecla(0, media())] }, { name: 'Dos', keys: [tecla(0, carpeta(2)), tecla(1, media())] }]);
    await pestaña('Dos'); await abrir(0); await p.click('#delBtn'); const g = await leer();
    ck(g.pages.length === 2 && g.pages[1].name === 'Dos' && g.pages[1].keys.length === 1 && !errs.length, 'borrar una carpeta desde otra página', errs[0] || g.pages.map(x => x.name).join());
    ck(await p.locator('#pages .sel').innerText() === 'Dos', 'y sigue en la misma página');
  });
  await caso('borrar una página', async () => {
    const ir = n => ({ type: 'page', to: n });
    await poner([{ name: 'Inicio', keys: [tecla(0, media({ doble: ir(3), mantener: ir(2) })), tecla(1, ir(3))] }, { name: 'Dos', keys: [tecla(0, media())] }, { name: 'Tres', keys: [] }]);
    await pestaña('Dos'); await opciones(); await p.click('#delPage'); const g = await leer(), [a, d] = g.pages[0].keys.map(k => k.action);
    ck(d.to === 2 && a.doble && a.doble.to === 2 && !a.mantener, 'al borrar una página, las teclas que van a las demás siguen bien', JSON.stringify([a, d]));
  });
  await caso('borrar una página con carpetas', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0, carpeta(2))] }, { name: 'C', folder: true, keys: [tecla(0, carpeta(3))] }, { name: 'C2', folder: true, keys: [] }, { name: 'Dos', keys: [tecla(0, { type: 'page', to: 4 })] }]);
    await opciones(); await p.click('#delPage'); const g = await leer();
    ck(g.pages.length === 1 && g.pages[0].name === 'Dos' && g.pages[0].keys[0].action.to === 1, 'borrar una página borra sus carpetas', g.pages.map(x => x.name).join());
    ck(await p.locator('#pages .add').count() === 1, 'y no se queda dentro de una carpeta');
    await opciones(); ck(await p.locator('#s-name').count() === 1 && await p.locator('#delPage').count() === 0, 'la última página no se puede borrar');
    await p.locator('#toast button', { hasText: 'Deshacer' }).click(); const h = await leer(); ck(h.pages.length === 4 && h.pages[0].keys[0].action.page === 2, 'y se puede deshacer desde el aviso', h.pages.map(x => x.name).join());
  });
  await caso('el panel de al lado', async () => {  // en el ordenador, a la derecha está siempre la página que se ve, aunque el cursor siga en su nombre
    const lado = async () => { await opciones(); return p.evaluate(() => [$('#side [data-lado].sel').textContent, $('#s-name').value, ($('#delPage') || {}).textContent || '-'].join()); };
    await poner([{ name: 'Inicio', keys: [tecla(0, carpeta(2)), tecla(1, media())] }, { name: 'C', folder: true, keys: [tecla(0, media())] }, { name: 'Dos', keys: [] }]);
    await p.evaluate(() => openFolderEditor(cfg.pages[0].keys[0])); await p.waitForTimeout(400); await opciones(); await p.locator('#s-name').fill('Juegos'); await p.keyboard.press('Escape'); await p.waitForFunction(() => !isFolderPage(page), null, { timeout: 4000 }).catch(() => {}); await p.waitForTimeout(50);
    let l = await lado(), g = await leer(); ck(l === 'Página,Inicio,Eliminar la página' && g.pages[1].name === 'Juegos', 'al salir de una carpeta con Escape a medio escribir su nombre, al lado está ya la página', l);
    await pestaña('Dos'); await p.locator('#s-name').fill('Casa'); await p.evaluate(() => $('#delPage').click()); l = await lado(); g = await leer();
    ck(l === 'Página,Inicio,-' && g.pages.map(x => x.name).join() === 'Inicio,Juegos', 'y al eliminar una página con el cursor en su nombre, la que queda', l);
    await p.locator('#s-name').click(); await p.keyboard.press('End'); await p.keyboard.type(' 1'); await p.evaluate(() => { window.antes = $('#s-name'); change(() => { cfg.pages.push({ name: 'Otra', keys: [] }); }); }); await p.keyboard.type('2'); const mismo = await p.evaluate(() => antes === $('#s-name') && !!$('#delPage')); l = await lado(); g = await leer();
    ck(l === 'Página,Inicio 12,Eliminar la página' && g.pages[0].name === 'Inicio 12' && mismo, 'mientras se escribe, el campo es el mismo y lo demás se pone al día', l);
    await p.evaluate(() => { undo(); undo(); undo(); }); l = await lado(); ck(l === 'Página,Inicio,-', 'y si se deshace, vuelve el nombre de antes', l);
    await poner([{ name: 'Uno', keys: [] }, { name: 'Dos', keys: [tecla(0, carpeta(3))] }, { name: 'C', folder: true, keys: [] }]); await pestaña('Dos'); await p.evaluate(() => openFolderEditor(keys()[0])); await p.waitForTimeout(400);
    await p.keyboard.press('Escape'); await p.keyboard.press('Escape'); await p.waitForTimeout(450); l = await lado(); ck(l === 'Página,Dos,Eliminar la página', 'al salir de una carpeta tocando dos veces, se queda en su página', l);
    await poner([{ name: 'Uno', keys: [] }, { name: 'Dos', keys: [] }, { name: 'Tres', keys: [] }]); await p.locator('#delPage').dblclick(); g = await leer(); ck(g.pages.map(x => x.name).join() === 'Dos,Tres', 'dos clics seguidos en «Eliminar» quitan solo una', g.pages.map(x => x.name).join());
  });
  await caso('ordenar las páginas', async () => {
    const ir = n => ({ type: 'page', to: n }), orden = async () => (await leer()).pages.map(x => x.name).join(), centro = async t => { const r = await p.locator('#pages [data-page]', { hasText: t }).boundingBox(); return [r.x + r.width / 2, r.y + r.height / 2]; };
    const lleva = async (de, a, mas = 0) => { const [x, y] = await centro(de), z = await centro(a); await p.mouse.move(x, y); await p.mouse.down(); await p.mouse.move(z[0] + mas, z[1], { steps: 6 }); await p.mouse.up(); await p.waitForTimeout(60); }, vista = () => p.locator('#pages .sel').innerText();
    await poner([{ name: 'Uno', keys: [tecla(0, ir(4)), tecla(1, { type: 'multi', actions: [ir(5), media()] }), tecla(2, media({ mantener: ir(1) })), tecla(3, carpeta(2)), tecla(4, ir('back'))] }, { name: 'C', folder: true, keys: [tecla(0, ir(4))] }, { name: 'Dos', keys: [], perfil: ['obs'] }, { name: 'Tres', keys: [] }, { name: 'Cuatro', keys: [] }]);
    ck(await p.locator('#side').getByText('Orden de las pestañas').count() === 0, 'en los ajustes de la página ya no se ordenan');
    await lleva('Uno', 'Tres'); let g = await leer(); const a = (g.pages.find(x => x.name === 'Uno') || {}).keys.map(k => k.action);
    ck(g.pages.map(x => x.name).join() === 'Dos,C,Tres,Uno,Cuatro' && g.pages[0].perfil[0] === 'obs' && await vista() === 'Uno' && await p.locator('.lifted, #sheet.open').count() === 0, 'arrastrar su pestaña la cambia de sitio, y se sigue en ella', g.pages.map(x => x.name).join() + ' ' + await vista());
    ck(a[0].to === 3 && a[1].actions[0].to === 5 && a[2].mantener.to === 4 && a[3].page === 2 && a[4].to === 'back' && g.pages[1].keys[0].action.to === 3, 'y cada tecla sigue llevando a la suya: también en varias acciones, al mantener y en las carpetas', JSON.stringify([a, g.pages[1].keys[0].action]));
    await p.keyboard.press('Control+z'); ck(await orden() === 'Uno,C,Dos,Tres,Cuatro' && await vista() === 'Uno', 'se puede deshacer', await orden());
    await lleva('Cuatro', 'Uno'); ck(await orden() === 'Cuatro,C,Uno,Dos,Tres' && await vista() === 'Uno', 'una que no se está viendo se mueve sin abrirse', await orden() + ' ' + await vista());
    await lleva('Dos', 'Dos', 9); const v = await vista(); await lleva('Tres', 'Tres', 21); ck(v === 'Dos' && await vista() === 'Dos' && await orden() === 'Cuatro,C,Uno,Dos,Tres', 'si el ratón se mueve un poco al hacer clic, se abre igual; si se arrastra y se deja donde estaba, no', v + ' ' + await vista());
    const [x, y] = await centro('Dos'); await p.mouse.move(x, y); await p.mouse.down(); await p.waitForTimeout(380); const aire = await p.locator('#pages .lifted').count(); await p.mouse.up(); ck(aire === 1 && await p.locator('.lifted').count() === 0, 'al mantenerla pulsada, se levanta', aire);
    await p.locator('#pages [data-page]', { hasText: 'Dos' }).focus(); await p.keyboard.press('Alt+ArrowLeft'); await p.keyboard.press('Alt+ArrowLeft'); await p.keyboard.press('Alt+ArrowLeft'); ck(await orden() === 'Dos,C,Cuatro,Uno,Tres' && await vista() === 'Dos', 'también con el teclado, con Alt y las flechas', await orden());
    ck(!errs.length, 'sin errores al ordenar', errs[0] || '');
  });
  if (N === 'chromium') await caso('ordenar las páginas con el dedo', async () => {
    const c2 = await b.newContext({ viewport: { width: 822, height: 393 }, hasTouch: true }), q = await c2.newPage(), s = await c2.newCDPSession(q), dedo = (t, x, y) => s.send('Input.dispatchTouchEvent', { type: 'touch' + t, touchPoints: t === 'End' ? [] : [{ x, y }] });
    const centro = async t => { const r = await q.locator('#pages [data-page]', { hasText: t }).boundingBox(); return [r.x + r.width / 2, r.y + r.height / 2]; }, barra = () => q.evaluate(() => Math.round($('#pages').scrollLeft)), orden = () => q.evaluate(() => cfg.pages.map(p => p.name.slice(7)).join(' ')), vista = () => q.locator('#pages .sel').innerText();
    let quieta; const desliza = async (x, y, x2, espera, alFinal) => { await dedo('Start', x, y); await q.waitForTimeout(espera); quieta = await barra(); for (let i = 1; i <= 8; i++) { await dedo('Move', x + (x2 - x) * i / 8, y + 2); await q.waitForTimeout(16); } if (alFinal) await q.waitForFunction(() => { const s = $('#pages'); return s.scrollLeft > s.scrollWidth - s.clientWidth - 2; }, null, { timeout: 15000 }).catch(() => {}); await dedo('End'); await q.waitForTimeout(350); };
    const abre = async n => { await poner(Array.from({ length: n }, (_, i) => ({ name: 'Página ' + (i + 1), keys: [] }))); await q.goto(U + '?movil=1'); await q.waitForSelector('.slot'); await q.waitForTimeout(150); };
    await abre(12); let [x, y] = await centro('Página 5'); await desliza(x, y, x - 200, 0); for (let v = -1; v !== (v = await barra());) await q.waitForTimeout(200); /* la inercia, hasta que para */ const corrida = await barra(); ck(corrida > 60 && await orden() === '1 2 3 4 5 6 7 8 9 10 11 12' && await vista() === 'Página 1', 'con muchas páginas, pasar el dedo desliza la barra y no mueve ninguna', corrida + ' · ' + await orden());
    [x, y] = await centro('Página 7'); const [x2] = await centro('Página 5'); await desliza(x, y, x2, 400); ck(await orden() === '1 2 3 4 7 5 6 8 9 10 11 12' && await barra() === corrida && await vista() === 'Página 1', 'al mantenerla pulsada, se arrastra ella y no la barra', await orden() + ' · ' + await barra());
    const antes = await q.evaluate(() => { const s = $('#pages'), r = s.querySelector('[data-page="3"]').getBoundingClientRect(); s.scrollLeft += r.left + r.width / 2 - s.getBoundingClientRect().left - 30; return Math.round(s.scrollLeft); }); // «Página 4», pegada al borde
    [x, y] = await centro('Página 4'); const b0 = await q.locator('#pages').boundingBox(); await desliza(x, y, b0.x + b0.width - 8, 700, true); ck(quieta === antes, 'al levantar una que está junto al borde, la barra no se mueve', antes + ' ' + quieta);
    ck(await orden() === '1 2 3 7 5 6 8 9 10 11 12 4' && await barra() > corrida, 'y llevándola al otro, la barra corre hasta el final', await orden() + ' · ' + await barra());
    [x, y] = await centro('Página 11'); await dedo('Start', x, y); await dedo('End'); await q.waitForTimeout(200); ck(await vista() === 'Página 11', 'un toque la abre', await vista());
    await abre(3); [x, y] = await centro('Página 1'); const [x3] = await centro('Página 3'); await desliza(x, y, x3, 0); ck(await orden() === '2 3 1' && await vista() === 'Página 1' && await q.locator('#sheet.open').count() === 0, 'con pocas, basta con arrastrarla', await orden());
    await c2.close();
  });
  await caso('la última página con carpetas', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0, carpeta(2))] }, { name: 'C', folder: true, keys: [] }]);
    await opciones(); ck(await p.locator('#s-name').count() === 1 && await p.locator('#delPage').count() === 0, 'aunque tenga carpetas');
  });
  await caso('la primera página es una carpeta', async () => {
    await poner([{ name: 'C', folder: true, keys: [] }, { name: 'Inicio', keys: [tecla(0, carpeta(1))] }]);
    ck(await p.locator('#pages .add').count() === 1, 'si la primera página es una carpeta, se abre en la primera de verdad');
  });
  await caso('cuadrícula', async () => {
    await poner([{ name: 'Inicio', keys: [...Array(8).keys()].map(i => tecla(i, media())) }]);
    await p.evaluate(() => resizeGrid(3, 2)); let g = await leer(); ck(g.pages.length === 2 && g.pages[1].keys.length === 2, 'al reducir la cuadrícula, lo que no cabe va a otra página', g.pages.map(x => x.name + ':' + x.keys.length).join());
    await opciones(); await p.locator('#s-name').fill(''); await p.locator('#s-name').pressSequentially('Casa'); await p.evaluate(() => resizeGrid(4, 2)); g = await leer();
    ck(g.pages.length === 1 && g.pages[0].keys.length === 8, 'y vuelve al ampliar, aunque se haya cambiado el nombre', g.pages.map(x => x.name + ':' + x.keys.length).join());
    await poner([{ name: 'Inicio', keys: [tecla(0, media())] }, { name: 'Otra 2', overflow_of: 'Otra', keys: [tecla(0, media())] }]);
    await p.evaluate(() => resizeGrid(5, 2)); g = await leer(); ck(g.pages.length === 2 && g.pages[1].keys.length === 1, 'si la página de origen ya no está, sus teclas tampoco se pierden', g.pages.map(x => x.name + ':' + x.keys.length).join());
    await poner([{ name: 'Inicio', keys: [...Array(8).keys()].map(i => tecla(i, media())) }, { name: 'Dos', keys: [tecla(0, { type: 'page', to: 3 })] }]);
    await p.evaluate(() => { resizeGrid(3, 2); change(() => { cfg.pages[2].name = 'Más'; }); resizeGrid(2, 2); }); g = await leer();
    ck(g.pages.map(x => x.name + ':' + x.keys.length).join() === 'Inicio:4,Dos:1,Más:4' && g.pages[1].keys[0].action.to === 3, 'y las teclas que llevan a la página extra siguen llevando a ella', JSON.stringify(g.pages[1].keys[0]));
  });

  await caso('cuadrícula: cada tecla vuelve a la suya', async () => {
    const T = (...n) => n.map((l, i) => tecla(i, Array.isArray(l) ? carpeta(l[1]) : media(), { label: Array.isArray(l) ? l[0] : l })), hojas = g => g.pages.map(q => `${q.name}${q.folder ? '*' : ''}[${q.keys.map(k => k.label).join(' ')}]`).join(' '), tres = { cols: 3, rows: 1 };
    const igual = async (que, bien) => { const g = await leer(); ck(hojas(g) === bien && await p.evaluate(() => { const a = JSON.stringify(cfg); adopt(JSON.parse(a)); return JSON.stringify(cfg) === a; }), que, hojas(g)); };
    await poner([{ name: 'Casa', keys: T('x', 'y', 'z') }, { name: 'Casa', keys: T('a', 'b', 'c') }], tres);
    await p.evaluate(() => { resizeGrid(2, 1); movePage(1, 0); resizeGrid(3, 1); }); await igual('con dos páginas que se llaman igual, y aunque se cambien de orden', 'Casa[a b c] Casa[x y z]');
    await poner([{ name: 'Casa', folder: true, keys: T('a') }, { name: 'Casa', keys: T('x', 'y', ['Casa', 1]) }], tres);
    await p.evaluate(() => { resizeGrid(2, 1); resizeGrid(3, 1); }); await igual('o una página y una carpeta', 'Casa*[a] Casa[x y Casa]');
    await poner([{ name: 'Casa', keys: T('x', 'y') }, { name: 'Casa 2', overflow_of: 'Casa', keys: [tecla(0, media(), { label: 'z', orig_r: 0, orig_c: 2, orig_w: 1, orig_h: 1 })] }], { cols: 2, rows: 1 });
    await p.evaluate(() => resizeGrid(3, 1)); await igual('también lo que se guardó con las versiones de antes', 'Casa[x y z]');
    await poner([{ name: 'Inicio', keys: T(['C', 2], 'x') }, { name: 'C', folder: true, keys: T('a', 'b', 'c') }], tres);
    await p.evaluate(() => { resizeGrid(2, 1); moveToPage(cfg.pages[0].keys[0], 2); resizeGrid(4, 2); }); await igual('la tecla que abre una carpeta no acaba dentro de ella', 'Inicio[x] C*[a b] C 2[c C]');
    await poner([{ name: 'Inicio', keys: T(['C', 2]) }, { name: 'C', folder: true, keys: T('a', 'b', ['D', 3]) }, { name: 'D', folder: true, keys: T('d', 'e', 'f') }], tres);
    await p.evaluate(() => { resizeGrid(2, 1); moveToPage(cfg.pages[0].keys[0], cfg.pages.findIndex(q => q.name === 'D 2')); resizeGrid(4, 2); }); await igual('ni dentro de otra que está en ella', 'Inicio[] C*[a b] D*[d e f C] C 2[D]');
  });

  await caso('elegir página', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0, media({ doble: { type: 'page', to: 3 } })), tecla(1, carpeta(2))] }, { name: 'C', folder: true, keys: [] }, { name: 'Página 3', keys: [] }]);
    await abrir(0); ck(await p.locator('#sheet').getByText('Ir a «Página 3»').count() === 1, 'el doble toque dice a qué página va');
    await p.click('#f-change'); await p.click('#sheetBody [data-act="page"]'); let g = await leer(); ck(g.pages[0].keys[0].action.to === 3 && await p.locator('#sheetBody .chip').count() === 2, 'una tecla de página no lleva a una carpeta', g.pages[0].keys[0].action.to);
    await p.evaluate(() => { closeSheet(true); addPage(); }); g = await leer(); ck(g.pages[3].name === 'Página 4', 'una página nueva no repite nombre', g.pages[3].name);
  });

  await caso('cuadrícula con varias páginas extra', async () => {
    const ks = [...Array(8).keys()].map(i => tecla(i, media())); ks[7] = tecla(7, carpeta(3), { label: 'CC' }); ks[6] = tecla(6, { type: 'page', to: 2 });
    await poner([{ name: 'Inicio', keys: ks }, { name: 'Dos', keys: [] }, { name: 'CC', folder: true, keys: [tecla(0, media())] }]);
    await p.evaluate(() => { resizeGrid(3, 1); resizeGrid(4, 2); }); const g = await leer(), k = n => g.pages[0].keys.find(x => x.pos === n).action || {};
    ck(g.pages.length === 3 && k(7).type === 'folder' && g.pages[k(7).page - 1].name === 'CC' && g.pages[k(6).to - 1].name === 'Dos', 'al reducir mucho y volver a ampliar, cada tecla sigue abriendo lo suyo', JSON.stringify([k(6), k(7), g.pages.map(x => x.name)]));
  });
  await caso('escribir mientras busca el wifi', async () => {  // al acabar de buscar, los ajustes se vuelven a dibujar
    await poner([{ name: 'Inicio', keys: [...Array(8).keys()].map(i => tecla(i, media())) }]); await p.evaluate(() => resizeGrid(3, 2)); await p.waitForTimeout(300);
    let ya, espera = Promise.resolve(); await p.route('**/api/wifi', async r => { await espera; await r.fulfill({ json: { saved: [], networks: [{ ssid: 'Casa', signal: 4, security: 'wpa2' }] } }); });
    await p.click('#settingsBtn'); await p.click('[data-set="act"]'); await p.locator('#sheetBody .row.pick', { hasText: 'Casa' }).click(); await p.locator('#w-pass').fill('Ca'); espera = new Promise(ok => { ya = ok; }); await p.evaluate(() => { scanWifi(); });
    await p.locator('#w-pass').press('Home'); await p.keyboard.type('Mi '); ya(); await p.waitForTimeout(400); await p.keyboard.type('gran ');
    const n = await p.locator('#w-pass').inputValue(); ck(n === 'Mi gran Ca', 'escribir la contraseña mientras acaba de buscar el wifi', n);
    await p.locator('#w-pass').blur(); await p.waitForTimeout(2600); ck(await p.locator('#sheet').getByText('Buscando redes').count() === 0 && await p.evaluate(() => !stale), 'y al terminar de escribir, sale la lista'); await p.unroute('**/api/wifi');
    await p.click('#sheetDone'); await opciones(); await p.locator('#s-name').fill(''); await p.locator('#s-name').blur(); await leer(); await p.evaluate(() => render()); // como al tocar cualquier otra cosa
    await p.locator('#s-name').fill('Casa'); await p.evaluate(() => resizeGrid(4, 2)); const g = await leer();
    ck(g.pages.length === 1 && g.pages[0].name === 'Casa' && g.pages[0].keys.length === 8, 'aunque el nombre se quede vacío un rato, la página extra sigue siendo suya', g.pages.map(x => x.name + ':' + x.keys.length).join());
  });

  console.log('— Guardar');
  await caso('sin leer la configuración', async () => {
    await poner([{ name: 'Mía', keys: [tecla(0, media())] }]); await p.goto('about:blank');
    let corta = true; await p.route('**/api/config', r => corta ? r.abort() : r.continue());
    await p.goto(U + '?movil=1'); await p.waitForTimeout(700); const s = await p.locator('.slot').first().boundingBox(); await p.mouse.click(s.x + 9, s.y + 9);
    await p.waitForTimeout(300); if (await p.locator('#sheet.open').count()) await p.locator('#f-label').fill('Nueva'); await p.waitForTimeout(400); corta = false; await p.waitForTimeout(3500); const g = await leer(); await p.unroute('**/api/config');
    ck(g.pages[0].name === 'Mía' && g.pages[0].keys.length >= 1, 'si el móvil no contesta al abrir, no se guarda una configuración vacía encima', g.pages.map(x => x.name + ':' + x.keys.length).join());
    ck(await p.locator('.key').count() >= 1, 'y se lee sola en cuanto contesta');
  });
  await caso('guardados seguidos', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0, media())] }]); let n = 0;
    await p.route('**/api/config', async r => { if (r.request().method() === 'PUT' && !n++) await new Promise(ok => setTimeout(ok, 1500)); await r.continue(); });
    await p.evaluate(() => change(() => { cfg.pages[0].name = 'uno'; })); await p.waitForTimeout(400); await p.evaluate(() => change(() => { cfg.pages[0].name = 'dos'; }));
    await p.waitForTimeout(3000); const g = await leer(); await p.unroute('**/api/config'); ck(g.pages[0].name === 'dos', 'dos cambios seguidos con el cable lento: queda el último', g.pages[0].name);
  });
  await caso('cambios desde otro sitio', async () => {  // con el reloj del otro aparato atrasado
    await poner([{ name: 'Inicio', keys: [] }]); await p.evaluate(() => change(() => { cfg.pages[0].name = 'Aquí'; })); const g = await leer();
    g.pages[0].name = 'Móvil'; g.saved = Date.now() - 3600e3; await p.request.put(U + 'api/config', { headers: { 'X-SDM': '1' }, data: g }); await p.waitForTimeout(2600);
    ck(await p.locator('#pages .sel').innerText() === 'Móvil', 'un cambio hecho en el móvil sale en el ordenador aunque sus relojes no coincidan', await p.locator('#pages .sel').innerText());
  });
  await caso('configuración estropeada', async () => {  // un archivo dañado o tocado a mano: el editor se abre y no se pierde ninguna tecla
    await poner([null, { name: 'Inicio', keys: [tecla(0, media()), tecla(0, media(), { label: 'encima' }), { label: 'sin sitio', action: media() }, 7, tecla(3, media(), { label: 'larga', w: 9 }), tecla(5, undefined, { label: 'Juegos' })] },
      { name: 'Suelta', folder: true, keys: [tecla(0, media(), { label: 'dentro' })] }, { name: 'Juegos', folder: true, keys: [tecla(0, carpeta(3), { label: 'mala' })] }]);
    const v = await p.evaluate(() => { const i = cfg.pages.findIndex(q => q.name === 'Inicio'), t = cfg.pages.flatMap(q => q.keys); return { teclas: t.map(k => k.label).sort().join(), sitios: new Set(cfg.pages[i].keys.map(k => k.pos)).size === cfg.pages[i].keys.length, suelta: cfg.pages[2].folder, juegos: (cfg.pages[i].keys.find(k => k.label === 'Juegos').action || {}).page, mala: t.find(k => k.label === 'mala').action }; });
    ck(!errs.length && v.teclas.split(',').length === 7 && v.sitios, 'con la configuración estropeada, el editor se abre y están todas las teclas, cada una en un sitio', errs[0] || JSON.stringify(v));
    ck(v.juegos === 4 && !v.suelta && !v.mala, 'una carpeta que perdió su tecla vuelve a ella; si no la hay, se ve como una página', JSON.stringify(v));
  });
  await caso('copia de seguridad', async () => {
    await poner([{ name: 'Inicio', keys: [] }]); await p.goto(U); await p.waitForSelector('.slot'); await p.click('#settingsBtn'); await p.click('[data-set="copia"]');
    await p.locator('#sheet input[type=file][accept*=json]').setInputFiles({ name: 'copia.json', mimeType: 'application/json', buffer: Buffer.from('{"pages":[{"name":"Vieja"}]}') });
    const g = await leer(); ck(g.pages[0].name === 'Vieja' && Array.isArray(g.pages[0].keys) && !errs.length && await p.locator('.slot').count() > 0, 'restaurar una copia antigua a la que le faltan datos', errs[0] || JSON.stringify(g).slice(0, 90));
  });

  await caso('copias del ordenador', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0)] }]); await p.click('#settingsBtn'); await p.click('[data-set="copia"]'); await p.waitForSelector('#copias .row'); const n = await p.locator('#copias .row').count(); await p.getByText('Ver las 6').click();
    ck(n === 4 && await p.locator('#copias .row').count() === 6 && /2 de enero.*10:20/.test(await p.locator('#copias .row').first().innerText()), 'se ven las copias que guarda el ordenador, con su fecha', await p.locator('#copias .row').first().innerText());
    await p.locator('#copias .mini').nth(1).click(); await p.waitForTimeout(500); let g = await leer(); const mal = g.pages[0].name === 'Inicio' && await p.locator('#copias .mini').nth(1).isEnabled(); await p.locator('#copias .mini').first().click(); await p.waitForTimeout(500); g = await leer();
    ck(mal && g.pages[0].name === 'Recuperada' && g.cols === 4 && g.pages[0].keys[0].label === 'Vuelve', 'también desde el móvil se restaura una; si ya no está, no se toca nada', JSON.stringify(g).slice(0, 120)); await p.click('#undo'); g = await leer(); ck(g.pages[0].name === 'Inicio' && g.pages[0].keys.length === 1 && !errs.length, 'y se puede deshacer', errs[0]);
  });

  console.log('— Twitch');
  const da = async id => { await abrir(0); await p.evaluate(id => { give(editing, ACT.get(id)); drawKeySheet(); }, id); await p.waitForTimeout(150); }, sola = async () => (await leer()).pages[0].keys[0];
  const falta = () => p.locator('.now small').innerText();
  await caso('título y categoría', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0)] }]); await p.request.post(U + 'api/twitch', { headers: { 'X-SDM': '1' }, data: { action: 'login', client: 'a'.repeat(30) } }); await p.waitForFunction(() => twitch.login, null, { timeout: 12000 }); await da('twitch:title');
    const f = await falta(); await p.fill('#f-ttitle', 'Hoy: ñ & 😀'); await p.fill('#f-game', 'mi & juego'); await p.waitForSelector('#f-games .chip'); await p.locator('#f-games .chip', { hasText: 'Juego mi & juego & más' }).click(); let k = await sola();
    ck(/título/.test(f) && k.action.title === 'Hoy: ñ & 😀' && k.action.game === '7' && k.action.name === 'Juego mi & juego & más', 'se escribe el título y se busca la categoría', JSON.stringify(k.action)); await p.fill('#f-game', 'nada'); await p.waitForSelector('text=Ninguna categoría');
    await p.getByText('Copiar los que tiene ahora el canal').click(); await p.waitForTimeout(400); k = await sola(); ck(k.action.title === 'El de ahora' && k.action.game === '9' && await p.locator('#f-ttitle').inputValue() === 'El de ahora', 'o se copian los que tiene el canal'); await p.locator('#sheetBody .mini', { hasText: 'Quitar' }).click(); await p.fill('#f-ttitle', ''); k = await sola(); ck(!k.action.game && !k.action.name && await p.evaluate(() => missing(cfg.pages[0].keys[0].action)) !== '' && !errs.length, 'sin nada, dice lo que falta', errs[0]);
  });
  await caso('encuesta y predicción', async () => {
    for (const [id, max] of [['poll', 5], ['prediction', 10]]) { await poner([{ name: 'Inicio', keys: [tecla(0)] }]); await da('twitch:' + id); await p.fill('#f-ptitle', '¿Qué hacemos?'); await p.fill('#f-op-0', 'Uno'); const f = await p.evaluate(() => missing(editing.action)); await p.fill('#f-op-1', 'Dos');
      for (let i = 2; i < max; i++) { await p.getByText(id === 'poll' ? 'Añadir una respuesta' : 'Añadir un resultado').click(); await p.fill('#f-op-' + i, 'Op ' + i); } const tope = await p.locator('#sheetBody .btn', { hasText: 'Añadir un' }).count(); await p.locator('[aria-label^="Quitar"][aria-label$=" 1"]').first().click(); await p.locator('#sheetBody .chip', { hasText: '5 min' }).click(); const a = (await sola()).action;
      ck(/Faltan/.test(f) && !tope && a.op === id && a.title === '¿Qué hacemos?' && a.choices.length === max - 1 && a.choices[0] === 'Dos' && a.seconds === 300 && await p.locator('#tryBtn').isEnabled() && !errs.length, id === 'poll' ? 'una encuesta, con sus respuestas (hasta cinco) y su tiempo' : 'una predicción, con sus resultados (hasta diez)', errs[0] || JSON.stringify([f, tope, a])); }
  });
  await caso('chat', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0)] }]); await da('twitch:say'); await p.click('#f-say'); await p.keyboard.type('Hola\u00a1 a todos', { delay: 8 }); await p.locator('#sheetBody .toggle').click(); let k = await sola(); ck(k.action.text === 'Hola¡ a todos' && k.action.announce === true, 'un mensaje para el chat, y que destaque', JSON.stringify(k.action));
    await p.evaluate(() => { editing.label = ''; }); await da('twitch:mode'); await p.locator('#sheetBody .chip', { hasText: 'Modo lento' }).click(); await p.locator('#sheetBody .chip', { hasText: 'Solo emotes' }).click(); k = await sola(); ck(k.action.mode === 'emote_mode' && k.label === 'Solo emotes', 'los modos del chat dan nombre a la tecla', k.label);
    await da('twitch:clear'); ck(await p.locator('#tryBtn').isDisabled(), 'borrar el chat no se puede «probar» sin querer'); await da('summary'); ck((await sola()).action.type === 'summary' && await p.locator('#tryBtn').isDisabled() && !errs.length, 'y la tecla del resumen', errs[0]);
    await poner([{ name: 'Inicio', keys: [tecla(0, { type: 'multi', actions: [{ type: 'twitch', op: 'poll', title: '¿?', choices: ['a', 'b'] }] })] }]); await abrir(0); await p.locator('.steps button', { hasText: 'Editar' }).click(); await p.waitForTimeout(150); await p.locator('#f-op-1').click(); await p.keyboard.type('cd', { delay: 15 }); await p.getByText('Añadir una respuesta').click(); await p.fill('#f-op-2', 'z');
    k = await sola(); ck(k.action.actions[0].choices.join() === 'a,bcd,z' && !errs.length, 'también como paso de «Varias»', errs[0] || JSON.stringify(k.action));
  });
  await caso('cuenta y avisos', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0)] }]); await p.request.post(U + 'api/twitch', { headers: { 'X-SDM': '1' }, data: { action: 'vieja' } }); await p.waitForFunction(() => twitch.old); await p.evaluate(() => openSettings('twitch')); const v = await p.locator('#sheetBody').getByText('Volver a conectarla').isVisible();
    await p.getByText('Volver a conectarla').click(); await p.waitForSelector('.qr path'); await p.getByText('Cancelar').click(); await p.waitForTimeout(2600); ck(v && await p.getByText('Conectado como CanalDePrueba').isVisible(), 'si faltan permisos, lo dice; cancelar no desconecta la cuenta'); await p.getByText('Volver a conectarla').click(); await p.waitForSelector('.qr path'); await p.waitForFunction(() => twitch.login && !twitch.old && !twitch.code, null, { timeout: 14000 });
    await p.waitForTimeout(300); ck(!await p.getByText('Volver a conectarla').count() && await p.getByText('Avisar en el panel').isVisible(), 'y al aceptar queda al día'); await p.locator('#sheetBody .row', { hasText: 'Bits' }).locator('input').click(); let g = await leer(); const uno = JSON.stringify(g.avisos_twitch); await p.locator('#sheetBody .row', { hasText: 'Bits' }).locator('input').click(); g = await leer(); ck(uno === '{"bits":false}' && !('avisos_twitch' in g) && !errs.length, 'se elige de qué avisar', errs[0] || uno);
    await p.request.post(U + 'api/twitch', { headers: { 'X-SDM': '1' }, data: { action: 'logout' } });
  });

  console.log('— Pantalla');
  await caso('barra y reposo', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0)] }]); await p.evaluate(() => openSettings('barra')); const b = n => p.locator('#s-barra .chip', { hasText: n }), r = n => p.locator('#s-reposo .chip', { hasText: n }); await b('CPU').click(); await b('Hora').click(); await b('CPU').click(); let g = await leer(); ck(JSON.stringify(g.barra_sin) === '["hora"]', 'se elige qué sale en la barra de arriba', JSON.stringify(g.barra_sin)); await b('Hora').click();
    await p.click('[data-set="pantalla"]'); await r('Una foto').click(); await p.locator('#f-reposo').setInputFiles({ name: 'f.gif', mimeType: 'image/gif', buffer: Buffer.from(QUIETO, 'base64') }); await p.waitForFunction(() => cfg.reposo_foto); g = await leer(); const id = g.reposo_foto; ck(g.reposo === 'foto' && !!g.fotos[id] && !('barra_sin' in g) && !g.aspecto, 'una foto para el salvapantallas, sin tocar el fondo', Object.keys(g.fotos)); await r('carátula').click(); g = await leer(); ck(g.reposo === 'caratula', 'o la carátula');
    await p.evaluate(id => { change(() => dropPhoto(id)); }, id); g = await leer(); ck(!g.fotos && !g.reposo_foto, 'al quitar la foto no queda nada suelto'); await r('Solo la hora').click(); await p.locator('[aria-label="Salvapantallas"]').selectOption('0'); g = await leer(); ck(!('reposo' in g) && g.salvapantallas === 0 && !await p.locator('#s-reposo').count() && !errs.length, 'con «Nunca» no se pregunta más', errs[0]);
  });
  await caso('fondo con movimiento', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0)] }]); await p.evaluate(() => { openLook(); lookTab = 'fondo'; drawLook(); }); const antes = await p.getByText('Con movimiento').count(); await p.locator('.fondos > button[data-fondo]').nth(3).click(); await p.locator('#sheetBody .toggle').last().click(); let g = await leer(); const uno = g.aspecto.fondo; await p.locator('.fondos > button[data-fondo]').nth(4).click(); g = await leer(); const dos = g.aspecto.fondo;
    await p.locator('.fondos > button[data-fondo]').first().click(); g = await leer(); ck(!antes && uno.mueve === true && dos.mueve === true && (dos.id || dos.obra) !== (uno.id || uno.obra) && !g.aspecto && !errs.length, 'se pone en movimiento, sigue al cambiar de fondo y el liso no lo lleva', errs[0] || JSON.stringify([uno.mueve, dos.mueve, g.aspecto]));
  });
  await caso('GIF', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0), tecla(1)] }]); const pon = async (i, b64, mas = 0) => { await abrir(i); await p.evaluate(() => { tab = 'look'; drawKeySheet(); iconTab = 'mine'; drawKeySheet(); }); await p.locator('#sheetBody input[type=file][accept="image/*"]').setInputFiles({ name: 'x.gif', mimeType: 'image/gif', buffer: Buffer.concat([Buffer.from(b64, 'base64'), Buffer.alloc(mas)]) }); await p.waitForTimeout(700); };
    await pon(0, MUEVE); await pon(1, QUIETO); let k = (await leer()).pages[0].keys; ck(k[0].image === 'data:image/gif;base64,' + MUEVE && k[0].lleno === true && /^data:image\/(jpeg|png)/.test(k[1].image), 'un GIF que se mueve se guarda entero; uno quieto, como una imagen', k.map(x => x.image.slice(0, 20)));
    await pon(1, MUEVE, 1.3e6); k = (await leer()).pages[0].keys; ck(!/gif/.test(k[1].image.slice(0, 20)), 'uno que pesa demasiado se queda quieto, y lo dice'); await pon(1, MUEVE, 6e5); await p.evaluate(() => { for (let i = 0; i < 60; i++) change(() => { cfg.pages[0].keys[1].label = 'n' + i; }); }); const past = await p.evaluate(() => [past.length, pastChars]); await p.evaluate(() => { for (let i = 0; i < 61; i++) undo(); }); k = (await leer()).pages[0].keys;
    ck(past[0] > 60 && past[1] < 2e6 && !/gif/.test(k[1].image.slice(0, 20)) && !errs.length, 'deshacer sigue llegando lejos aunque haya GIF que pesan', errs[0] || JSON.stringify(past)); await p.evaluate(() => redo()); k = (await leer()).pages[0].keys; ck(/^data:image\/gif/.test(k[1].image) && k[1].image.length > 8e5, 'y rehacer lo devuelve entero');
  });

  console.log('— Detalles');
  await caso('doble toque', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0, { type: 'obs', request: 'ToggleVirtualCam', doble: media(), mantener: media() }), tecla(1, { type: 'system', op: 'mic', doble: media() })] }]);
    await abrir(0); await p.click('#f-change'); await p.click('#sheetBody [data-act="obs:SaveReplayBuffer"]'); await abrir(1); await p.click('#f-change'); await p.click('#sheetBody [data-act="system:lock"]');
    const [a, d] = (await leer()).pages[0].keys.map(k => k.action); ck(a.request === 'SaveReplayBuffer' && a.doble && a.mantener && d.op === 'lock' && d.doble, 'cambiar la acción principal conserva el doble toque y el mantener', JSON.stringify([a, d]));
  });
  await caso('pasos', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0, { type: 'multi', actions: [{ type: 'hotkey', keys: 'ctrl+a' }, { type: 'app', app: 'x', name: 'Safari' }, { type: 'system', op: 'lock' }] })] }]);
    await abrir(0); const t = await p.locator('.steps').innerText(); ck(/Abrir Safari/.test(t) && /Bloquear/.test(t), 'los pasos se leen bien', t.replace(/\s+/g, ' '));
    await p.locator('.steps button', { hasText: 'Editar' }).first().click(); await p.waitForTimeout(150); const n = await p.locator('#sheet').getByText('Mantener mientras la pulsas').count(); await p.evaluate(() => change(() => { closeSheet(true); keys()[0].action = { type: 'hotkey', keys: 'a' }; })); await abrir(0);
    ck(n === 0 && await p.locator('#sheet').getByText('Mantener mientras la pulsas').count() === 1, 'en un paso no se ofrece «Mantener mientras la pulsas» (en una tecla, sí)', n);
  });
  await caso('atajo de reserva de un paso', async () => {
    const e = n => ({ type: 'obs', request: 'SetCurrentProgramScene', data: { sceneName: n } });
    await poner([{ name: 'Inicio', keys: [tecla(0, { ...e('A'), hotkey: 'ctrl+alt+shift+f1' }), tecla(1, { type: 'multi', actions: [{ ...e('B'), hotkey: 'ctrl+alt+shift+f1' }] })] }]);
    await abrir(1); await p.locator('.steps button', { hasText: 'Editar' }).first().click(); await p.waitForTimeout(300); await p.evaluate(() => save()); const g = await leer();
    ck(g.pages[0].keys[1].action.actions[0].hotkey !== 'ctrl+alt+shift+f1', 'cada acción de OBS tiene su propio atajo de reserva, también en los pasos', g.pages[0].keys[1].action.actions[0].hotkey);
  });
  await caso('ctrl y más', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0, { type: 'hotkey', keys: 'ctrl++' })] }]);
    const t = await p.evaluate(() => caps('ctrl++').map(x => x.textContent).join(' ')); ck(t === 'Ctrl +', 'el atajo «Ctrl y +» se enseña bien', t);
  });
  await caso('solo una imagen', async () => {
    await poner([{ name: 'Inicio', keys: [] }]); await p.locator('.slot').first().click(); await p.waitForTimeout(150); await p.click('[data-tab="look"]');
    await p.locator('#sheet input[type=file][accept^="image"]').setInputFiles({ name: 'x.png', mimeType: 'image/png', buffer: Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAoAAAAKCAYAAACNMs+9AAAAFUlEQVR42mNk+M9Qz0AEYBxVSF+FABJADveWkH6oAAAAAElFTkSuQmCC', 'base64') });
    await p.waitForTimeout(300); await p.locator('#sheetDone').click(); let g = await leer(); ck(g.pages[0].keys.length === 1, 'una tecla con solo una imagen no desaparece al cerrar', g.pages[0].keys.length);
    await abrir(0); await p.click('[data-tab="look"]'); await p.locator('.seg button', { hasText: 'Emoji' }).click(); await p.locator('#sheet .icons button', { hasText: '🔥' }).first().click(); g = await leer(); ck(g.pages[0].keys[0].icon === '🔥' && !g.pages[0].keys[0].image, 'elegir un emoji quita la imagen que lo tapaba', Object.keys(g.pages[0].keys[0]).join());
  });
  await caso('probar', async () => {  // lo que «escribe» el móvil llega a este mismo navegador
    await poner([{ name: 'Inicio', keys: [tecla(0, { type: 'hotkey', keys: 'delete' })] }]); let n = 0; p.on('request', r => { if (/api\/test/.test(r.url())) n++; });
    await abrir(0); await p.click('#tryBtn'); await p.waitForTimeout(120); await p.keyboard.press('Delete'); await p.keyboard.press('Space'); await p.keyboard.press('Enter'); await p.keyboard.press('Control+z');
    const g = await leer(); ck(g.pages[0].keys.length === 1 && n === 1, 'probar un atajo no borra la tecla ni se repite solo', `${g.pages[0].keys.length} teclas, ${n} pruebas`);
  });
  await caso('mis iconos', async () => {
    const im = x => 'data:image/gif;base64,R0lGODlhAQABAAAAACwAAAAAAQABAAA=#' + x; await poner([{ name: 'Inicio', keys: [tecla(0, media())] }], { mis_iconos: ['a', 'b', 'c', 'd'].map(im) }); await abrir(0); await p.click('[data-tab="look"]'); await p.locator('.seg button', { hasText: 'Los míos' }).click();
    for (const x of ['b', 'd']) await p.locator('.icons .mi', { has: p.locator(`img[src$="#${x}"]`) }).locator('.del').dispatchEvent('click');
    const g = await leer(); ck(g.mis_iconos.map(x => x.slice(-1)).join('') === 'ac' && await p.locator('.icons .mi').count() === 2, 'quitar dos iconos propios quita esos dos', g.mis_iconos.map(x => x.slice(-1)).join(''));
  });
  await caso('sonido en un paso', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0, { type: 'multi', actions: [{ type: 'sound', file: '' }] })] }]); await abrir(0); await p.locator('.steps button', { hasText: 'Editar' }).click();
    await p.route('**/api/upload*', async r => { await new Promise(ok => setTimeout(ok, 700)); await r.continue(); });
    await p.locator('#sheet input[type=file]').setInputFiles({ name: 'risa.mp3', mimeType: 'audio/mpeg', buffer: Buffer.alloc(2000, 7) }); await p.locator('#sheetLeft').click(); await p.waitForTimeout(900); await p.unroute('**/api/upload*');
    const g = await leer(); ck(g.pages[0].keys[0].action.actions[0].file === 'sonidos/risa.mp3' && !errs.length, 'volver atrás mientras sube un sonido no lo pierde', JSON.stringify(g.pages[0].keys[0].action) + (errs[0] || ''));
    const subir = (n, m) => p.request.post(U + 'api/upload?name=' + encodeURIComponent(n), { headers: { 'X-SDM': '1' }, data: Buffer.from(m) }).then(r => r.json()).then(r => r.file), baja = f => p.request.get(U + encodeURI(f)).then(r => r.text());
    const f1 = await subir('audio.mp3', 'uno'), f2 = await subir('audio.mp3', 'dos'), f3 = await subir('audio.mp3', 'uno'), f4 = await subir('audio.mp3', 'dos'), f5 = await subir('語'.repeat(200) + '.mp3', 'x'), f6 = await subir('語'.repeat(200) + '.mp3', 'y');
    ck(f1 !== f2 && f3 === f1 && f4 === f2 && await baja(f1) === 'uno' && await baja(f2) === 'dos' && await baja(f5) === 'x' && await baja(f6) === 'y' && Buffer.byteLength(f6) < 190, 'dos sonidos distintos con el mismo nombre no se pisan', [f1, f2, f3].join(', '));
    await abrir(0); await p.locator('.steps button', { hasText: 'Editar' }).click(); await p.route('**/api/upload*', r => r.abort());
    await p.locator('#sheet input[type=file]').setInputFiles({ name: 'otro.mp3', mimeType: 'audio/mpeg', buffer: Buffer.alloc(2000, 7) }); await p.waitForTimeout(200); await p.unroute('**/api/upload*');
    ck(/No se ha podido subir/.test(await p.locator('#toast, .toast').first().innerText()), 'y si no se puede subir, lo dice');
  });
  await caso('cerrar con Escape', async () => {
    await poner([{ name: 'Inicio', keys: [tecla(0, media())] }]); await abrir(0); await p.locator('#f-label').click(); await p.keyboard.press('End'); await p.keyboard.type('X'); await p.waitForTimeout(100);
    await p.keyboard.press('Escape'); await p.keyboard.type('hola'); const a = (await leer()).pages[0].keys[0].label; await p.keyboard.press('Control+z'); const b = (await leer()).pages[0].keys[0].label;
    ck(a === 'T0X' && b === 'T0', 'cerrada la tecla con Escape, lo que se teclea ya no cambia su nombre, y Ctrl+Z deshace', a + ' → ' + b);
  });
  await caso('salir sin perder lo último', async () => {
    const c2 = await b.newContext({ viewport: { width: 1200, height: 950 } }); await c2.addInitScript(() => { window.SDM = { close() { window.cerrado = true; }, page() {} }; }); const q = await c2.newPage();
    await poner([{ name: 'Inicio', keys: [tecla(0, media())] }]); await q.goto(U + '?movil=1'); await q.waitForSelector('.key'); await q.waitForTimeout(150);
    const fin = async hacer => { await q.evaluate(() => { window.cerrado = false; openKey(cfg.pages[0].keys[0]); }); await q.locator('#f-label').fill('N' + Date.now()); const v = await q.locator('#f-label').inputValue(); await q.evaluate(hacer); await q.waitForFunction(() => window.cerrado);
      return (await (await q.request.get(U + 'api/config')).json()).pages[0].keys[0].label === v; };
    ck(await fin(() => { closeSheet(); document.querySelector('#doneBtn').click(); }) && await fin(() => { sdmBack(); if (!sdmBack()) SDM.close(); }), 'en el móvil, «Listo» y «Atrás» guardan antes de salir lo que se acaba de escribir');
    await q.evaluate(() => { window.cerrado = false; setIcon(cfg.pages[0].keys[0], 'flame'); document.querySelector('#doneBtn').click(); }); await q.waitForFunction(() => window.cerrado); const ic = (await (await q.request.get(U + 'api/config')).json()).pages[0].keys[0];
    ck(ic.svg === 'flame' && /^data:image\/png/.test(ic.image), 'y también el icono recién elegido, aunque aún se esté dibujando', ic.svg); await c2.close();
    const c3 = await b.newContext({ viewport: { width: 1200, height: 950 } }), r = await c3.newPage(); let avisos = 0; r.on('dialog', d => { avisos += d.type() === 'beforeunload'; d.dismiss(); }); await r.goto(U + '?movil=1'); await r.waitForSelector('.key'); await r.locator('.key').first().click({ force: true }); // tiembla: si no, espera a que se pare
   
    await r.route('**/api/config', x => x.request().method() === 'PUT' ? x.abort() : x.continue()); await r.locator('#f-label').fill('Sin guardar'); await r.waitForTimeout(500); await r.close({ runBeforeUnload: true }); await p.waitForTimeout(500); const antes = avisos, sigue = !r.isClosed();
    await r.unroute('**/api/config'); await r.waitForTimeout(3500); await r.close({ runBeforeUnload: true }); await p.waitForTimeout(500);
    ck(antes === 1 && sigue && avisos === 1 && r.isClosed(), 'si se cierra el navegador con algo sin guardar (cable suelto), pregunta antes; si ya está guardado, no', antes + ' ' + avisos); await c3.close();
  });
  await caso('cambios en otro sitio', async () => {  // con una tecla abierta en el ordenador, se añade otra desde el móvil
    await poner([{ name: 'Inicio', keys: [tecla(0, media())] }]); await abrir(0);
    const o = await leer(); o.saved = 5; o.pages[0].keys.push(tecla(3, media(), { label: 'Del móvil' })); await p.request.put(U + 'api/config', { headers: { 'X-SDM': '1' }, data: o }); await p.waitForTimeout(3500);
    await abrir(0); await p.locator('#f-label').fill('Del ordenador'); const g = await leer(), n = g.pages[0].keys.map(k => k.label).join(', ');
    ck(n === 'Del ordenador, Del móvil', 'editar en dos sitios con una tecla abierta: no se pierde nada', n);
    await p.evaluate(() => closeSheet(true)); await p.keyboard.press('Control+z'); await leer(); await p.keyboard.press('Control+z'); const h = (await leer()).pages[0].keys.map(k => k.label).join(', ');
    ck(h === 'T0', 'y deshacer va paso a paso', h);
  });
  if (N === 'chromium') await caso('gesto cortado', async () => {
    const c2 = await b.newContext({ viewport: { width: 1200, height: 950 }, hasTouch: true }), q = await c2.newPage(); await poner([{ name: 'Inicio', keys: [tecla(0, media())] }]);
    await q.goto(U + '?movil=1'); await q.waitForSelector('.key'); const r = await q.locator('#grid .key').first().boundingBox(), s = await c2.newCDPSession(q), pt = [{ x: r.x + r.width / 2, y: r.y + r.height / 2 }];
    await s.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: pt }); await s.send('Input.dispatchTouchEvent', { type: 'touchCancel', touchPoints: [] }); await q.waitForTimeout(200);
    const cut = await q.locator('#sheet.open').count(); await s.send('Input.dispatchTouchEvent', { type: 'touchStart', touchPoints: pt }); await s.send('Input.dispatchTouchEvent', { type: 'touchEnd', touchPoints: [] }); await q.waitForTimeout(200);
    ck(cut === 0 && await q.locator('#sheet.open').count() === 1, 'si el sistema corta el gesto, no se abre la tecla (y al tocarla, sí)', cut); await c2.close();
  });
  await caso('listo', async () => {
    await poner([{ name: 'Inicio', keys: [] }]); if (await p.locator('#doneBtn').isVisible()) await p.click('#doneBtn'); await p.waitForTimeout(200); ck(!errs.length, 'el botón «Listo» no falla en el ordenador', errs[0] || '');
  });
  await b.close(); console.log(bad ? 'FALLOS ' + bad : 'TODO CORRECTO'); process.exit(bad ? 1 : 0);
})().catch(e => { console.log('  ✗ excepción', e.message.slice(0, 500)); process.exit(1); });
