// El navegador con el que se prueba el editor. NAVEGADOR: chromium (si no se dice nada), webkit (el motor de Safari) o firefox (el del sistema).
const N = process.env.NAVEGADOR || 'chromium';
const con = { chromium: process.env.CHROME ? { channel: 'chrome' } : {}, webkit: {}, firefox: { channel: 'moz-firefox', executablePath: process.env.FIREFOX || '/usr/bin/firefox' } };
// Números al azar que se pueden repetir: con la misma semilla, los mismos. dado(7)(6) da de 0 a 5. (mulberry32: no se repite hasta
// los 4.000 millones; el que había antes daba la vuelta cada 10.466, y con todas las semillas a la misma.)
const dado = s => n => { s = s + 0x6D2B79F5 | 0; let t = Math.imul(s ^ s >>> 15, 1 | s); t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t; return Math.floor(((t ^ t >>> 14) >>> 0) / 4294967296 * n); };
// WebKit llama así a una petición que se queda a medias porque la página se ha vuelto a cargar: no es un error del editor.
const cortada = t => N === 'webkit' && /^Fetch API cannot load http:\/\/127\.0\.0\.1:7880\/\S* due to access control checks/.test(t);
module.exports = { N, dado, cortada, abre: () => require('playwright')[N].launch(con[N]) };
