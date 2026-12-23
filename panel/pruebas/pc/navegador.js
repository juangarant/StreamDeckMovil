// El navegador con el que se prueba el editor. NAVEGADOR: chromium (si no se dice nada), webkit (el motor de Safari) o firefox (el del sistema).
const N = process.env.NAVEGADOR || 'chromium';
const con = { chromium: process.env.CHROME ? { channel: 'chrome' } : {}, webkit: {}, firefox: { channel: 'moz-firefox', executablePath: process.env.FIREFOX || '/usr/bin/firefox' } };
module.exports = { N, abre: () => require('playwright')[N].launch(con[N]) };
