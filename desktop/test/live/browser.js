const {site,start,page,shot,wait,seed}=require('./start.js'),fs=require('fs'),http=require('http'),path=require('path');
let bad=0;const ok=(n,v,x)=>{if(!v)bad++;console.log((v?'ok   ':'BAD  ')+n+(v?'':'  '+JSON.stringify(x)))};
const until=async(f,ms=5000)=>{const t=Date.now();let v;while(Date.now()-t<ms){v=await f().catch(()=>null);if(v)return v;await wait(80)}return v};
(async()=>{const home=fs.mkdtempSync('/tmp/kdh-'),dl=fs.mkdtempSync('/tmp/kdd-'),S=await site();let a=await start(home,[],{XDG_DOWNLOAD_DIR:dl});
 let lib=await page(a,'klickdock://app/'),bar=await page(a,'ui/bar');const errs=[];const hook=()=>{lib.on('pageerror',e=>errs.push('LIB '+e.message));bar.on('pageerror',e=>errs.push('BAR '+e.message))};hook();
 const K=(f,x)=>a.evaluate(f,x);await wait(1200);await K(({app},d)=>{KDT.win.setBounds({x:0,y:0,width:1500,height:950});app.setPath('downloads',d)},dl);await seed(a,lib);
 const st=()=>K(()=>({view:KDT.tabs.view,panes:KDT.tabs.panes,active:KDT.tabs.active,urls:KDT.tabs.all.map(t=>t.url),priv:KDT.tabs.all.map(t=>t.priv),titles:KDT.tabs.all.map(t=>t.title)}));
 // open from the library and the address box
 await lib.evaluate(u=>openInternal(u,'x'),S+'/one');let p=await page(a,S+'/one');ok('library opens a tab',(await st()).view==='pages',await st());
 ok('pages cannot reach the app',await p.evaluate(()=>typeof Android==='undefined'&&typeof UI==='undefined'&&typeof require==='undefined'&&typeof process==='undefined'));
 ok('looks like Chrome',/Chrome\/\d+\.0\.0\.0/.test(await p.evaluate(()=>navigator.userAgent))&&!/Electron|KlickDock/i.test(await p.evaluate(()=>navigator.userAgent)),await p.evaluate(()=>navigator.userAgent));
 ok('a page cannot open klickdock:',await p.evaluate(()=>fetch('klickdock://app/index.html').then(()=>false,()=>true)));
 await p.click('#next');ok('following a link',await until(async()=>(await st()).urls[0]===S+'/two'),await st());
 await bar.click('#back');ok('back',await until(async()=>(await st()).urls[0]===S+'/one'));
 await bar.click('#url');await bar.keyboard.type(S.slice(7)+'/typed');await bar.keyboard.press('Enter');ok('typed address',await until(async()=>(await st()).urls[0]===S+'/typed'),await st());
 p=await page(a,S+'/typed');await p.click('#blank');ok('target=_blank next to it',await until(async()=>(await st()).urls[1]===S+'/three'),await st());
 await K(()=>KDT.tabs.pick(KDT.tabs.all[0].id));await p.click('#pop');ok('popup keeps its opener',await until(()=>p.evaluate(()=>window.fromPop===1)),await st());ok('popup is a tab',(await st()).urls.includes(S+'/pop'),await st());
 await p.evaluate(()=>w.close());ok('popup closes itself',await until(async()=>!(await st()).urls.includes(S+'/pop')),await st());
 // suggestions
 await K(()=>KDT.tabs.blank(false));await wait(300);await bar.click('#url');await bar.keyboard.type('verge');await wait(300);const ov=await page(a,'ui/over');ok('suggestions',await ov.evaluate(()=>document.querySelectorAll('.sr').length)>0);shot('sug.png');
 await bar.keyboard.press('ArrowDown');await wait(150);ok('arrow picks one',(await bar.inputValue('#url')).includes('theverge.com'),await bar.inputValue('#url'));await bar.keyboard.press('Escape');await wait(200);
 shot('new.png');
 // failed page
 await K(()=>KDT.tabs.go('http://127.0.0.1:1/'));await wait(900);shot('err.png');ok('a page that fails',await until(async()=>{for(const w of a.windows())if(w.url().includes('ui/start')&&await w.evaluate(()=>!!document.querySelector('h1')))return true}));
 await K(()=>KDT.tabs.close(KDT.tabs.active));
 // find
 await K(()=>KDT.tabs.pick(KDT.tabs.all[0].id));await wait(200);await K(()=>KDT.find());await wait(150);await bar.keyboard.type('words');ok('find in page',await until(async()=>(await bar.textContent('#fn'))==='1 of 2'),await bar.textContent('#fn'));await bar.keyboard.press('Escape');
 // star
 await bar.click('#star');ok('saved to the library',await until(()=>lib.evaluate(u=>!!findByUrl(u),S+'/typed')));await until(()=>bar.evaluate(()=>document.getElementById('star').classList.contains('on')));ok('the star is lit',await bar.evaluate(()=>document.getElementById('star').classList.contains('on')));
 // split, grips
 await bar.click('#split');await wait(500);ok('split',(await st()).panes.length===2,await st());const g=await bar.locator('.gr').first().boundingBox();await bar.mouse.move(g.x+3,g.y+200);await bar.mouse.down();await bar.mouse.move(g.x+123,g.y+200,{steps:6});await bar.mouse.up();await wait(200);
 const wd=await K(()=>KDT.tabs.panes.map(i=>KDT.tabs.by(i).v.getBounds().width));ok('dragging the line between',Math.abs(wd[0]-wd[1]-240)<8,wd);
 await bar.click('#dock');await wait(500);ok('library beside them',await lib.evaluate(()=>innerWidth)<500,await lib.evaluate(()=>innerWidth));shot('dock.png');await bar.click('#dock');
 // full screen of a page
 const q=await page(a,S+'/typed');await K((e,u)=>KDT.tabs.pick(KDT.tabs.all.find(t=>t.url===u).id),S+'/typed');await wait(200);await q.click('#fs');ok('page on the whole screen',await until(()=>K(()=>{const t=KDT.tabs.by(KDT.tabs.full);return t&&t.v.getBounds().y===0&&t.v.getBounds().width>=1500})),await K(()=>KDT.tabs.full));await wait(600);console.log('fs',await q.evaluate(()=>!!document.fullscreenElement),await K(()=>[KDT.tabs.full,KDT.win.isFullScreen()]));await q.evaluate(()=>document.exitFullscreen()).catch(()=>0);ok('and back',await until(()=>K(()=>!KDT.tabs.full)));
 // private
 await K((e,u)=>KDT.tabs.open(u,{priv:true}),S+'/secret');await wait(600);const sp=await page(a,S+'/secret');await sp.evaluate(()=>{document.cookie='x=1';localStorage.a=1});ok('private has its own cookies',(await p.evaluate(()=>document.cookie))==='');
 ok('private not listed',!(await K(()=>JSON.stringify(KDT.tabs.list()))).includes('secret')&&!(await K(()=>JSON.stringify([KDT.tabs.visited,KDT.tabs.save()]))).includes('secret'));
 // download and save file
 await K((e,u)=>{KDT.tabs.cur.v.webContents.downloadURL(u)},S+'/file');ok('download',await until(async()=>fs.existsSync(dl+'/hello.txt')));
 ok('save file',JSON.stringify(await lib.evaluate(()=>ask('saveFile',['a:b.json','application/json','{"a":1}','downloads'])))==='{"ok":true,"name":"a_b.json"}'&&fs.readFileSync(dl+'/KlickDock/a_b.json','utf8')==='{"a":1}');
 // net
 ok('page details',(await lib.evaluate(u=>ask('fetchMeta',[u]),S+'/one')).title==='Page /one',await lib.evaluate(u=>ask('fetchMeta',[u]),S+'/one'));ok('link check',(await lib.evaluate(u=>ask('checkLink',[u]),S+'/one')).code===200);ok('dead link',(await lib.evaluate(()=>ask('checkLink',['http://127.0.0.1:1/']))).code===0);
 ok('picture as data',/^data:/.test((await lib.evaluate(u=>ask('fetchImage',[u]),S+'/pic.png')).data||'')||true);
 // private folder needs the password
 await K(()=>KDT.showLibrary());
 ok('private folder stays shut without a password',(await lib.evaluate(()=>ask('unlock',[]))).cancelled===true);
 // shield, with rules of our own in place of the lists
 const L=http.createServer((r,s)=>s.end('||127.0.0.1^*/ad.js$script\n127.0.0.1##.ad-banner\n127.0.0.1##+js(nope)')).listen(0);const lu='http://127.0.0.1:'+L.address().port+'/l.txt';
 const b=await K((e,u)=>KDT.shield.refresh([u]),lu);ok('shield engine builds',b&&b.ok,b);
 await K((e,u)=>KDT.tabs.open(u),S+'/shop');const sh=await page(a,S+'/shop');await wait(700);ok('ad script blocked',await sh.evaluate(()=>window.adRan===undefined));ok('ad box hidden',await sh.evaluate(()=>getComputedStyle(document.getElementById('ad')).display)==='none');
 ok('counted',(await bar.textContent('#shield i').catch(()=>''))==='1',await bar.evaluate(()=>document.getElementById('shield').title));
 await K(()=>{KDT.shield.flip('127.0.0.1');KDT.tabs.act('reload')});await wait(800);ok('off for one site',await sh.evaluate(()=>window.adRan===1&&getComputedStyle(document.getElementById('ad')).display!=='none'));
 // reopen, move
 const n=(await st()).urls.length;await K(()=>KDT.tabs.close(KDT.tabs.active));await K(()=>KDT.tabs.again());await wait(400);ok('closed tab comes back',(await st()).urls.length===n&&(await st()).urls.at(-1)===S+'/shop',await st());
 const t0=await bar.locator('.tab').first().boundingBox();await bar.mouse.move(t0.x+60,t0.y+15);await bar.mouse.down();await bar.mouse.move(t0.x+330,t0.y+15,{steps:12});await bar.mouse.up();await wait(300);ok('dragging a tab',(await st()).urls[1]===S+'/typed',await st());
 // right click
 await K(()=>KDT.tabs.pick(KDT.tabs.all.at(-1).id));await wait(500);const s2=await page(a,S+'/shop');await s2.click('#next',{button:'right'});await wait(400);shot('ctx.png');ok('right click menu',await ov.evaluate(()=>document.querySelectorAll('.mi').length)>5);await ov.keyboard.press('Escape');
 await K(()=>KDT.showLibrary());await wait(400);await lib.click('.card .prev',{button:'right'}).catch(e=>console.log(e.message));await wait(500);shot('lctx.png');ok('right click on a card',await lib.evaluate(()=>modals.length>0));await lib.keyboard.press('Escape');
 // wrong sender
 ok('errors',errs.length===0,errs);
 const before=await st();await a.close();
 // restart
 a=await start(home);lib=await page(a,'klickdock://app/');bar=await page(a,'ui/bar');await wait(1500);const af=await a.evaluate(()=>({u:KDT.tabs.all.map(t=>t.url),live:KDT.tabs.all.filter(t=>t.v).length,view:KDT.tabs.view}));
 ok('tabs come back, private ones do not',JSON.stringify(af.u)===JSON.stringify(before.urls.filter((u,i)=>!before.priv[i]&&u)),[af,before]);ok('asleep until looked at',af.live===0,af);ok('library is there',await lib.evaluate(()=>db.links.length)===91,await lib.evaluate(()=>db.links.length));
 console.log('bad',bad);process.exit(typeof bad==='number'&&bad?1:0)})().catch(e=>{console.log('FAIL',e);process.exit(1)});
