// El navegador con el que se prueba el editor. NAVEGADOR: chromium (si no se dice nada), webkit (el motor de Safari) o firefox.
const N = process.env.NAVEGADOR || 'chromium';
module.exports = { N, abre: () => require('playwright')[N].launch(N === 'chromium' && process.env.CHROME ? { channel: 'chrome' } : {}) };
