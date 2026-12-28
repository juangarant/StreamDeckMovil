// Saca del editor los temas de «Personalizar», tal como se guardan: [[nombre, aspecto], …]. Con ellos se prueba el panel de verdad.
const t = require('fs').readFileSync(__dirname + '/../../shared/editor.html', 'utf8'), a = t.indexOf('const hexOk ='), b = t.indexOf('const isLight =');
const LUCIDE = {}, BG = '#0b0d11', PANEL = '#1a1f2a', BLANK = '#2b3140'; void [LUCIDE, BG, PANEL, BLANK];
console.log(eval(t.slice(a, b) + '; JSON.stringify(THEMES.map(x => [x.n, x.a]))'));
