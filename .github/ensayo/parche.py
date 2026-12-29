# Mide cada toque del recorrido y, si uno tarda más de dos segundos y medio, mira qué hace el navegador.
p = 'panel/pruebas/pc/recorrido.js'; s = open(p).read()
a = "    const toca = s => ("; assert s.count(a) == 1
s = s.replace(a, """    const toca = async s => { const t = Date.now(); let r = null; if (movil) r = setTimeout(() => { try { console.log('    PILA\\n' + require('child_process').execSync(`bash ../../../.github/ensayo/pila.sh ${process.pid}`, { encoding: 'utf8', maxBuffer: 1e8 })); } catch (e) { console.log('sin pila ' + e.message); } }, 2500);
      try { return await toca0(s); } finally { clearTimeout(r); if (movil) console.log('    TOQUE ' + (Date.now() - t) + ' ms: ' + s); } }, toca0 = s => (""")
open(p, 'w').write(s)
