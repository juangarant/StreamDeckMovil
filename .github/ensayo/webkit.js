// Repite muchas veces lo que a veces se queda parado en WebKit, y dice qué estaba pasando.
const { webkit } = require('playwright'), { spawn, execSync } = require('child_process');
const media = { type: 'obs', request: 'SetCurrentProgramScene', data: { sceneName: 'A' } };
(async () => {
  const fin = Date.now() + 1000 * (+process.argv[2] || 240); let bien = 0, mal = 0;
  await Promise.all([0, 1, 2, 3, 4, 5].map(async n => {
    const port = 7900 + n, U = `http://127.0.0.1:${port}/`; spawn(process.execPath, [__dirname + '/movil.js', port, __dirname + '/../../shared/editor.html'], { stdio: 'inherit' }); await new Promise(r => setTimeout(r, 800));
    const b = await webkit.launch();
    while (Date.now() < fin) {
      const c = await b.newContext({ viewport: { width: 822, height: 393 } }); await c.addInitScript(() => { window.SDM = { close() {}, page() {} }; window.apunta = []; const t0 = performance.now(); for (const t of ['pointerdown', 'pointerup', 'pointercancel', 'lostpointercapture', 'click', 'dragstart', 'contextmenu', 'mousedown', 'mouseup']) addEventListener(t, e => apunta.push(`${Math.round(performance.now() - t0)} ${t} ${e.target.id || e.target.className || e.target.tagName}`), true); addEventListener('DOMContentLoaded', () => document.head.append(Object.assign(document.createElement('style'), { textContent: '#grid .key { animation: none !important }' }))); });
      const p = await c.newPage(); p.setDefaultTimeout(8000); const toca = s => (typeof s === 'string' ? p.locator(s) : s).click(), elige = async id => { await toca(`[data-act="${id}"]`); await p.waitForTimeout(250); }, leer = async () => { await p.waitForTimeout(60); await p.waitForFunction(() => !painting); await p.evaluate(() => flush()); }; let paso = '';
      try {
        await p.request.put(U + 'api/config', { data: { version: 1, saved: Date.now(), cols: 4, rows: 2, iconos_lucide: 2, pages: [{ name: 'Inicio', keys: [{ pos: 0, label: 'Escena A', color: '#0091FF', action: media }] }] } }); await p.goto(U + '?movil=1&esquina=32'); await p.waitForSelector('#grid .key'); await p.waitForTimeout(400);
        paso = 'abrir'; await toca('#grid .key'); await p.waitForTimeout(400); paso = 'cambiar'; await toca('#f-change'); await elige('sound:stop'); await leer(); await p.locator('#f-label').fill('Mi nombre'); paso = 'aspecto'; await toca('[data-tab="look"]'); await toca('.colors button >> nth=0'); await toca(p.locator('.icons button[title*="fuego"]').first()); await leer();
        await toca('[data-tab="what"]'); await toca('#f-change'); await elige('media:play_pause'); await leer(); paso = 'cerrar'; await toca('#sheetDone'); await p.waitForTimeout(380); paso = 'deshacer'; await toca('#undo'); await leer(); paso = 'volver a abrir'; await toca('#grid .key'); await p.waitForTimeout(400); paso = 'y cambiar'; await toca('#f-change'); bien++;
      } catch (e) {
        mal++; const vive = await Promise.race([p.evaluate(() => ({ abierta: document.querySelector('#sheet').className, apunta: apunta.slice(-14), t: Math.round(performance.now()), visible: document.visibilityState })).catch(x => 'error ' + x.message), new Promise(r => setTimeout(() => r('LA PÁGINA NO CONTESTA'), 3000))]);
        console.log(`✗ [${n}] en «${paso}»: ${e.message.split('\n').slice(0, 1)}\n   ${JSON.stringify(vive)}\n   ` + execSync('ps -eo pcpu,etimes,comm --sort=-pcpu | head -12').toString().replace(/\n/g, ' | '));
      }
      await c.close().catch(() => {});
    }
    await b.close();
  }));
  console.log(`bien ${bien}, mal ${mal}`); process.exit(0);
})();
