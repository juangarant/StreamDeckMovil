// El editor en el navegador: funciona entero con sus protecciones y otra web no puede tocarlo.
const { cortada, abre } = require('./navegador'); const fs=require('fs');
const U='http://127.0.0.1:7880/'; let bad=0; const ck=(ok,w,x='')=>{console.log((ok?'  ✓ ':'  ✗ ')+w+(x!==''?'  ['+x+']':'')); if(!ok) bad++;};
(async()=>{
 const b=await abre(); const c=await b.newContext({viewport:{width:1200,height:950},acceptDownloads:true}); const p=await c.newPage(); const errs=[];
 p.on('pageerror',e=>cortada(e.message)||errs.push(e.message)); p.on('console',m=>{ if(m.type()==='error'&&!cortada(m.text())) errs.push(m.text()); });
 const t0=Date.now(); const r=await p.goto(U+'?movil=1'); await p.waitForSelector('.slot'); ck(r.status()===200,'carga el editor (ms)',Date.now()-t0);
 ck(/sha256-/.test(r.headers()['content-security-policy']||'')&&r.headers()['x-frame-options']==='DENY','manda las protecciones');
 await p.waitForTimeout(500);
 // tecla con icono propio (imagen) y sonido subido
 const png=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAoAAAAKCAYAAACNMs+9AAAAFUlEQVR42mNk+M9Qz0AEYBxVSF+FABJADveWkH6oAAAAAElFTkSuQmCC','base64');
 await p.locator('.slot').first().click(); await p.waitForTimeout(300);
 await p.locator('#sheetBody [data-act="sound"]').click(); await p.waitForTimeout(300);
 await p.locator('#sheet input[type=file][accept="audio/*"]').setInputFiles({name:'risa ñ.mp3',mimeType:'audio/mpeg',buffer:Buffer.alloc(300000,7)}); await p.waitForTimeout(700);
 let cfg=await (await p.request.get(U+'api/config')).json(); ck((cfg.pages[0].keys[0]||{action:{}}).action.file==='sonidos/risa ñ.mp3','sube un sonido con ñ',JSON.stringify(cfg.pages[0].keys[0].action));
 const s=await p.request.get(U+'sonidos/'+encodeURIComponent('risa ñ.mp3')); ck(s.status()===200&&(await s.body()).length===300000,'y se descarga entero');
 await p.click('[data-tab="look"]'); await p.locator('#sheet input[type=file][accept^="image"]').setInputFiles({name:'x.png',mimeType:'image/png',buffer:png}); await p.waitForTimeout(700); cfg=await (await p.request.get(U+'api/config')).json(); ck(/^data:image/.test(cfg.pages[0].keys[0].image||'')&&!cfg.pages[0].keys[0].svg&&cfg.mis_iconos.length===1,'pone un icono propio');
 ck(await p.evaluate(()=>document.fonts.ready.then(()=>document.fonts.check('650 16px SDM')&&[...document.fonts].some(f=>f.status==='loaded'))),'con su letra, servida por el móvil');
 const letras=await p.evaluate(()=>Promise.all(LOOKS.letra.filter(l=>l[0]).map(async([l])=>{ const f=await document.fonts.load(`650 16px SDM-${l}`,'Añ¿€'); return f.length&&f[0].status==='loaded'?'':l; }))); ck(!letras.filter(Boolean).length&&(await p.request.get(U+'letra-otra.ttf')).status()===404,'y las otras de «Personalizar»',letras.join(' ').trim());
 // Los colores: las cuentas del editor, comparadas una a una con las del panel (Skin.kt).
 const casos=await p.evaluate(()=>{ const out=[]; for(const [estilo] of LOOKS.estilo) for(const [colores] of LOOKS.colores) for(const base of [BG,PANEL,...BACKS.map(b=>b.b)]) for(const color of [...COLORS,'#ffffff','#000000','#7f8081','#ff0000']) out.push({aspecto:{estilo,colores,color:'#E2A400'},color,text:textColorFor(color),base});
  for(const n of ['forma','separacion','letra','nombres']) for(const [v] of LOOKS[n]) out.push({aspecto:{[n]:v},color:'#E5484D',text:'#ffffff',base:BG}); for(const b of BACKS) out.push({aspecto:{fondo:plainBack(b),huecos:false},color:'#E5484D',text:'#ffffff',base:b.b});
  for(const t of THEMES) for(const color of [...COLORS,'#ffffff','#000000','#7f8081','#ff0000','#00ff00','#0000ff','#fe01c3','#123456','#c08040']) out.push({aspecto:t.a,color,text:textColorFor(color),base:t.a.fondo?t.a.fondo.b:BG});
  return out.map(q=>{ const s=skinOf(q.aspecto), t=s.tint(q.color,q.text,q.base), antes=cfg.aspecto; cfg.aspecto=q.aspecto; const f=folderTone(); cfg.aspecto=antes; return [q,[t.fill,t.ink,t.icon,t.glow,f,plainCap(q.base),s.r,s.gap,s.side,s.foot,s.names,s.font.slice(4),q.aspecto.huecos===false?0:1,isLight(q.aspecto.fondo)?1:0,(q.aspecto.adorno||[]).length,((q.aspecto.fondo||{}).pon||[]).length]]; }); });
 const panel=await (await p.request.post('http://127.0.0.1:7881/',{data:casos.map(c=>c[0])})).json(), igual=(a,b)=>typeof a==='string'&&a[0]==='#'?[1,3,5].every(i=>Math.abs(parseInt(a.substr(i,2),16)-parseInt(b.substr(i,2),16))<=1):typeof a==='number'?Math.abs(a-b)<.01:a===b, difieren=casos.filter(([,v],i)=>!v.every((x,n)=>igual(x,panel[i][n])));
 ck(casos.length>1500&&!difieren.length,'cada tecla se ve en el editor con los mismos colores que en el panel',casos.length+' casos'+(difieren.length?', distintos '+difieren.length+': '+JSON.stringify(difieren[0])+' panel '+JSON.stringify(panel[casos.indexOf(difieren[0])]):''));
 // iconos de la biblioteca
 await p.evaluate(()=>closeSheet(true)); await p.waitForTimeout(300); await p.locator('.slot').nth(1).click(); await p.waitForTimeout(300); await p.locator('#sheetBody [data-act="app"]').click(); await p.waitForTimeout(600); await p.locator('.applist .row',{hasText:'Safari'}).click(); await p.waitForTimeout(700);
 cfg=await (await p.request.get(U+'api/config')).json(); ck(cfg.pages[0].keys[1].action.app==='/Applications/Safari.app'&&!!cfg.pages[0].keys[1].image,'elige una aplicación del Mac, con icono');
 // teclas creadas en Ubuntu, con un Mac conectado
 const act=async(i,pg=1)=>{ await p.waitForTimeout(700); return (await (await p.request.get(U+'api/config')).json()).pages[pg].keys[i].action; }; const key=async i=>{ await p.evaluate(i=>{ closeSheet(true); page=1; openKey(cfg.pages[1].keys[i]); },i); await p.waitForTimeout(400); };
 const pick=t=>p.locator('.applist .row',{hasText:t}).click(), here=()=>p.locator('#app-here').innerText().catch(()=>''), ff='/var/lib/snapd/desktop/applications/firefox_firefox.desktop', ch='/usr/share/applications/org.gnome.Characters.desktop';
 await p.evaluate(([ff,ch])=>{ closeSheet(true); change(()=>{ cfg.pages[1].keys=[{pos:0,label:'Firefox',icon:'🌐',action:{type:'app',app:ff,name:'Navegador web Firefox'}},{pos:1,label:'Caracteres',icon:'🔤',action:{type:'app',app:ch,name:'Caracteres'}},{pos:2,label:'Volumen',icon:'🔊',action:{type:'media',key:'volume_up',doble:{type:'app',app:ch,name:'Caracteres'}}}]; }); },[ff,ch]); await p.waitForTimeout(700);
 await key(0); ck(/En tu Mac abre «Firefox»/.test(await here()),'una tecla de Ubuntu dice qué abre en el Mac',(await here()).trim()); if(process.env.FOTOS) await p.screenshot({path:process.env.FOTOS+'/app1.png'});
 await pick('Safari'); let a=await act(0); ck(a.app==='/Applications/Safari.app'&&!a.en,'si ya funcionaba, al elegir otra cambia en todos',JSON.stringify(a));
 await key(1); ck(/No está instalada en tu Mac/.test(await here()),'avisa si no está',(await here()).trim()); if(process.env.FOTOS) await p.screenshot({path:process.env.FOTOS+'/app2.png'});
 await pick('Calculadora'); a=await act(1); ck(a.app===ch&&a.en.mac.app==='/Applications/Calculadora.app','y al elegir otra, la cambia solo en el Mac',JSON.stringify(a)); ck(/En tu Mac abre «Calculadora»/.test(await here()),'y lo enseña',(await here()).trim()); if(process.env.FOTOS) await p.screenshot({path:process.env.FOTOS+'/app3.png'});
 await p.locator('.row:has(#app-here) button').click(); a=await act(1); ck(a.app===ch&&!a.en,'se puede quitar',JSON.stringify(a)); await p.locator('#app-scope button',{hasText:'En todos'}).click(); await pick('Firefox'); a=await act(1); ck(a.app==='/Applications/Firefox.app'&&!a.en,'o cambiarla en todos',JSON.stringify(a));
 // cambiar un paso ya creado no lo borra
 await p.evaluate(()=>{ closeSheet(true); const k=cfg.pages[1].keys[2]; editStep(k,k.action.doble,true); }); await p.waitForTimeout(400); await pick('Safari'); a=await act(2); ck(a.doble.app===ch&&a.doble.en.mac.name==='Safari','también en el doble toque',JSON.stringify(a.doble));
 await p.evaluate(()=>{ closeSheet(true); const k=cfg.pages[1].keys[2]; k.action.doble={type:'media',key:'next'}; editStep(k,k.action.doble,true); }); await p.waitForTimeout(300); await p.click('#f-change'); await p.click('#sheetBody [data-act="media:volume_down"]'); a=await act(2); ck(a.doble&&a.doble.key==='volume_down','cambiar un paso ya creado no lo borra',JSON.stringify(a.doble));
 const broken=await p.evaluate(()=>[...document.images].filter(i=>i.complete&&!i.naturalWidth).length); ck(broken===0,'todas las imágenes se ven',broken+' rotas');
 // ajustes
 await p.evaluate(()=>closeSheet(true)); await p.waitForTimeout(400); await p.click('#settingsBtn'); await p.waitForTimeout(600);
 ck(await p.getByText('Cambiar de página con dos dedos').count()===1,'interruptor del gesto'); await p.click('[data-set="pc"]');
 ck(await p.getByText('Asistente de teclado del Mac').count()===1,'ayuda del teclado en Mac'); await p.getByText('La de la derecha de la mayúscula izquierda').click(); await p.waitForTimeout(300);
 await p.click('[data-set="copia"]'); ck(await p.getByText('Descargar una copia').count()===0&&await p.getByText('Abrirlo en el ordenador').count()===1,'en el móvil, para guardarla en un archivo, abre el editor en el ordenador'); { await p.evaluate(()=>{ const f=window.fetch; window._pide=''; window.fetch=(u,o)=>{ if(String(u).includes('/api/test')) window._pide=o.body; return f(u,o); }; }); await p.route('**/api/test',r=>r.fulfill({json:{ok:true}})); await p.getByText('Abrirlo en el ordenador').click(); await p.waitForTimeout(300); const q=await p.evaluate(()=>window._pide); ck(JSON.parse(q||'{}').url==='http://localhost:7880/','y lo abre allí',q); await p.unroute('**/api/test'); }
 await p.goto(U); await p.waitForSelector('.key'); await p.click('#settingsBtn'); await p.click('[data-set="copia"]'); const [d]=await Promise.all([p.waitForEvent('download'),p.getByText('Descargar una copia').click()]); ck(JSON.parse(fs.readFileSync(await d.path())).pages.length===2,'copia de seguridad');
 ck(await p.evaluate(async()=>{ await loadJsQr(); return typeof jsQR; })==='function','lector de QR'); 
 ck(errs.length===0,'sin errores en la consola',errs.join(' | ').slice(0,400));
 // ataques
 await p.evaluate(()=>{ const d=document.createElement('div'); d.innerHTML='<img src=x onerror="window.pwn=1">'; document.body.append(d); const s=document.createElement('script'); s.textContent='window.pwn=2'; document.body.append(s); }); await p.waitForTimeout(400); ck(await p.evaluate(()=>window.pwn)===undefined,'el código inyectado no se ejecuta');
 ck(await p.evaluate(()=>fetch('https://example.com/?robo').then(()=>1,()=>0))===0,'y no puede mandar datos fuera');
 const ev=await c.newPage(); await ev.route('http://malo.test/**',r=>r.fulfill({contentType:'text/html',body:'<iframe id=f src="'+U+'"></iframe>'})); await ev.goto('http://malo.test/');
 const res=await ev.evaluate(async U=>{ const o={}; const t=(n,f)=>f().then(r=>o[n]=r.type==='opaque'?'opaca':r.status,()=>o[n]='bloqueada'); await t('leer',()=>fetch(U+'api/config')); await t('leer sin cors',()=>fetch(U+'api/config',{mode:'no-cors'})); await t('wifi',()=>fetch(U+'api/wifi',{mode:'no-cors'})); await t('escribir',()=>fetch(U+'api/config',{method:'PUT',headers:{'X-SDM':'1'},body:'{}'})); await t('subir',()=>fetch(U+'api/upload?name=a',{method:'POST',mode:'no-cors',body:'x'})); return o; },U);
 ck(res['leer']==='bloqueada'&&res['escribir']==='bloqueada','otra web no puede leer ni cambiar nada',JSON.stringify(res)); await ev.waitForTimeout(500); ck(!(ev.frames()[1]&&/Editar|SDM/.test(await ev.frames()[1].content().catch(()=>''))),'ni meterlo en un marco');
 cfg=await (await p.request.get(U+'api/config')).json(); ck(cfg.pages.length===2,'la configuración sigue intacta'); await b.close();
 const h=await fetch(U+'api/status',{headers:{'Sec-Fetch-Site':'cross-site'}}).then(r=>r.status).catch(e=>e.message); console.log('  · petición marcada como de otra web:',h);
 console.log(bad?'FALLOS '+bad:'TODO CORRECTO'); process.exit(bad?1:0);
})().catch(e=>{console.log('  ✗ excepción',e.message.slice(0,500)); process.exit(1)});
