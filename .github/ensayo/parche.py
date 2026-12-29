# Mide cada toque del recorrido.
p = 'panel/pruebas/pc/recorrido.js'; s = open(p).read()
a = "    const toca = s => ("; assert s.count(a) == 1
s = s.replace(a, """    const toca = async s => { const t = Date.now(); try { return await toca0(s); } finally { console.log('    TOQUE ' + (Date.now() - t) + ' ms: ' + s); } }, toca0 = s => (""")
open(p, 'w').write(s)
