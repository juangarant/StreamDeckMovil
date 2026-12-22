// El editor en Chrome: funciona entero con sus protecciones y otra web no puede tocarlo.
const { chromium } = require('playwright'); const fs=require('fs');
const U='http://127.0.0.1:7880/'; let bad=0; const ck=(ok,w,x='')=>{console.log((ok?'  ✓ ':'  ✗ ')+w+(x!==''?'  ['+x+']':'')); if(!ok) bad++;};
(async()=>{
 const b=await chromium.launch(process.env.CHROME ? { channel: 'chrome' } : {}); const c=await b.newContext({viewport:{width:1200,height:950},acceptDownloads:true}); const p=await c.newPage(); const errs=[];
 p.on('pageerror',e=>errs.push(e.message)); p.on('console',m=>{ if(m.type()==='error') errs.push(m.text()); });
 const t0=Date.now(); const r=await p.goto(U+'?movil=1'); await p.waitForSelector('.slot'); ck(r.status()===200,'carga el editor (ms)',Date.now()-t0);
 ck(/sha256-/.test(r.headers()['content-security-policy']||'')&&r.headers()['x-frame-options']==='DENY','manda las protecciones');
 await p.waitForTimeout(500);
 // tecla con icono propio (imagen) y sonido subido
 const png=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAoAAAAKCAYAAACNMs+9AAAAFUlEQVR42mNk+M9Qz0AEYBxVSF+FABJADveWkH6oAAAAAElFTkSuQmCC','base64');
 await p.locator('.slot').first().click(); await p.waitForTimeout(300);
 await p.locator('#sheet .cat',{hasText:'Sonido'}).first().click(); await p.waitForTimeout(300);
 await p.locator('#sheet input[type=file][accept="audio/*"]').setInputFiles({name:'risa ñ.mp3',mimeType:'audio/mpeg',buffer:Buffer.alloc(300000,7)}); await p.waitForTimeout(700);
 let cfg=await (await p.request.get(U+'api/config')).json(); ck((cfg.pages[0].keys[0]||{action:{}}).action.file==='sonidos/risa ñ.mp3','sube un sonido con ñ',JSON.stringify(cfg.pages[0].keys[0].action));
 const s=await p.request.get(U+'sonidos/'+encodeURIComponent('risa ñ.mp3')); ck(s.status()===200&&(await s.body()).length===300000,'y se descarga entero');
 const img=p.locator('#sheet input[type=file][accept^="image"]'); if(await img.count()){ await img.first().setInputFiles({name:'x.png',mimeType:'image/png',buffer:png}); await p.waitForTimeout(700); cfg=await (await p.request.get(U+'api/config')).json(); ck(/^data:image/.test(cfg.pages[0].keys[0].image||''),'pone un icono propio'); }
 // iconos de la biblioteca
 await p.evaluate(()=>closeSheet(true)); await p.waitForTimeout(300); await p.locator('.slot').nth(1).click(); await p.waitForTimeout(300); await p.locator('#sheet .cat',{hasText:'Aplicación'}).first().click(); await p.waitForTimeout(600); await p.locator('.applist .row',{hasText:'Safari'}).click(); await p.waitForTimeout(700);
 cfg=await (await p.request.get(U+'api/config')).json(); ck(cfg.pages[0].keys[1].action.app==='/Applications/Safari.app'&&!!cfg.pages[0].keys[1].image,'elige una aplicación del Mac, con icono');
 const broken=await p.evaluate(()=>[...document.images].filter(i=>i.complete&&!i.naturalWidth).length); ck(broken===0,'todas las imágenes se ven',broken+' rotas');
 // ajustes
 await p.evaluate(()=>closeSheet(true)); await p.waitForTimeout(400); await p.click('#settingsBtn'); await p.waitForTimeout(600);
 ck(await p.getByText('Asistente de teclado del Mac').count()===1,'ayuda del teclado en Mac'); await p.getByText('Tecla a la derecha de la mayúscula izquierda').click(); await p.waitForTimeout(300);
 ck(await p.getByText('Deslizar con dos dedos en el móvil').count()===1,'interruptor del gesto'); 
 const [d]=await Promise.all([p.waitForEvent('download'),p.getByText('Descargar una copia').click()]); ck(JSON.parse(fs.readFileSync(await d.path())).pages.length===2,'copia de seguridad');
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
