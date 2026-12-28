// Saca del editor los temas de «Personalizar», tal como se guardan: [[nombre, aspecto], …]. Con ellos se prueba el panel de verdad.
const t = require('fs').readFileSync(__dirname + '/../../shared/editor.html', 'utf8'), a = t.indexOf('const hexOk ='), b = t.indexOf('const isLight =');
const LUCIDE = {}, BG = '#0b0d11', PANEL = '#1a1f2a', BLANK = '#2b3140', BLACK = '#000000', WHITE = '#ffffff'; void [LUCIDE, BG, PANEL, BLANK, BLACK, WHITE];
// Al final va un tema con escena, de los que había antes: quien lo tenga puesto lo tiene que seguir viendo.
console.log(JSON.stringify([...eval(t.slice(a, b) + '; THEMES.map(x => [x.n, x.a])'), ...require('./escena-antes.json')]));
