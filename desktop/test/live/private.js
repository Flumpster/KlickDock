const {site,start,page,shot,wait,seed}=require('./start.js');const fs=require('fs');
let bad=0;const ok=(n,v,x)=>{if(!v)bad++;console.log((v?'ok   ':'BAD  ')+n+(v?'':'  '+JSON.stringify(x)))};
(async()=>{const home=fs.mkdtempSync('/tmp/kdh-'),S=await site();let a=await start(home);let lib=await page(a,'klickdock://app/');const K=(f,x)=>a.evaluate(f,x);const errs=[];lib.on('pageerror',e=>errs.push(e.message));await wait(1500);
await K(()=>{KDT.win.setBounds({x:0,y:0,width:1440,height:900});
 // a pretend key store, this computer has none
 KDT.box.safe={isEncryptionAvailable:()=>true,encryptString:t=>Buffer.from('!'+t),decryptString:b=>b.toString().slice(1),getSelectedStorageBackend:()=>'kwallet'}});
await seed(a,lib,'light');
await lib.evaluate(()=>{window._m=vaultMake()});await wait(700);const fields=await lib.$$('input[type=password]');for(const f of fields)await f.fill('Corr3ct-horse-battery');await lib.click('.btn.pri:visible');await wait(2500);shot('p1.png');
ok('password made',await lib.evaluate(()=>vaultExists()));ok('kept as a file',fs.existsSync(home+'/library/vault.json'));
await lib.evaluate(()=>{vaultLock()});await K(()=>{KDT.lock.at=0});
await lib.evaluate(()=>{while(modals.length)closeTopModal();openPrivate()});await wait(900);ok('asks for it',await lib.evaluate(()=>modals.length)===1);shot('p2.png');
await lib.fill('input[type=password]:visible','wrong');await lib.click('.btn.pri:visible');await wait(1500);ok('wrong one stays shut',!(await lib.evaluate(()=>privOpen)));
await lib.fill('input[type=password]:visible','Corr3ct-horse-battery');await lib.click('.btn.pri:visible');await wait(2000);ok('opens',await lib.evaluate(()=>privOpen));
await lib.evaluate(u=>{db.links.unshift(newLink(u,{title:'My secret',folder:PRIV}));persist(0);render()},S+'/hidden');await wait(900);
const all=fs.readdirSync(home+'/library').filter(f=>/json|txt/.test(f)).map(f=>fs.readFileSync(home+'/library/'+f,'utf8')).join('');ok('private link is not written in the open',!all.includes('/hidden')&&/k1\./.test(all));
ok('not in the side panel or suggestions',!(await K(()=>JSON.stringify(KDT.library))).includes('/hidden'));
await K(()=>KDT.lockNow());await wait(500);ok('locks with the computer',!(await lib.evaluate(()=>privOpen)));
// reminders
await K(({Notification})=>{global.RANG=[]; KDT.ring=1});
await lib.evaluate(()=>nat('noteAlarms','pub',JSON.stringify([{id:'n0',at:Date.now()+900,rep:'',title:'Gate',text:''}])));await wait(500);ok('reminder kept for a restart',fs.readFileSync(home+'/alarms.json','utf8').includes('Gate'));
// settings screens
await lib.evaluate(()=>{while(modals.length)closeTopModal()});await wait(300);
for(const [i,f] of [['s1','settingsDialog()'],['s2','settingsDialog("browser")'],['s3','settingsDialog("private")']]){await lib.evaluate(f).catch(e=>console.log(f,e.message.slice(0,80)));await wait(700);shot(''+i+'.png');await lib.evaluate(()=>{while(modals.length)closeTopModal()});await wait(400)}
ok('errors',!errs.length,errs);
// delete everything
await K(({app})=>{app.relaunch=()=>{global.R=1}});await lib.evaluate(()=>Android.factoryReset());await wait(2500);ok('delete everything',!fs.existsSync(home+'/library')&&!fs.existsSync(home+'/box.key'),fs.readdirSync(home));
console.log('bad',bad);process.exit(typeof bad==='number'&&bad?1:0)})().catch(e=>{console.log('FAIL',e);process.exit(1)});
