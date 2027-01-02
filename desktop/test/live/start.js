"use strict";
// Starts the real app on a pretend screen, with a made-up library and a small website of its own. Never touches the real library (KD_HOME).
// Run one with:  xvfb-run -a -s "-screen 0 1600x1000x24" node test/live/browser.js      (openbox and python3 with Pillow are needed too)
// PLAYWRIGHT is where the playwright package is, when it isn't installed here.
const PW=process.env.PLAYWRIGHT||'playwright-core';
const {_electron}=require(PW), fs=require('fs'), http=require('http'), cp=require('child_process');
let wm=0;const D=require('path').join(__dirname,'../..'),OUT=require('fs').mkdtempSync(require('os').tmpdir()+'/kd-shots-');console.log('pictures in '+OUT);
exports.site=()=>new Promise(ok=>{const s=http.createServer((q,r)=>{const u=new URL(q.url,'http://x');const p=u.pathname;
 if(p==='/ad.js'){r.setHeader('content-type','text/javascript');return r.end('window.adRan=1')}
 if(p==='/file'){r.setHeader('content-disposition','attachment; filename="hello.txt"');return r.end('hello')}
 if(p==='/pic.png'){return r.end(Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==','base64'))}
 r.setHeader('content-type','text/html');
 r.end('<!doctype html><title>Page '+p+'</title><link rel=icon href=/pic.png><body style="font:18px sans-serif;margin:40px;background:#f4f6fa"><h1>Page '+p+'</h1><p>Some words to find, some more words.</p><a id=next href=/two>Go on</a> <a id=blank target=_blank href=/three>New tab link</a> <button id=pop onclick="window.w=window.open(\'/pop\',\'x\',\'width=400,height=300\')">pop</button><button id=fs onclick="document.body.requestFullscreen()">fs</button><div class="ad-banner" id=ad style="width:300px;height:90px;background:red">AD</div><script>document.write(\'<script src="/ad.js"><\\/script>\')</script><script>if(window.opener)opener.fromPop=1</script>')});s.listen(0,'127.0.0.1',()=>ok('http://127.0.0.1:'+s.address().port))});
exports.start=async(home,args=[],env={})=>{if(!wm){wm=1;cp.spawn('openbox',{stdio:'ignore'});await new Promise(r=>setTimeout(r,500))}const a=await _electron.launch({executablePath:D+'/node_modules/electron/dist/electron',args:['--no-sandbox',D,...args],env:{...process.env,KD_HOME:home,KD_TEST:'1',...env}});
 a.process().stderr.on('data',d=>{const s=String(d);if(!/dbus|gpu|GPU|vaapi|Gtk|ALSA|libva|viz|Fontconfig|portal|DevTools|Debugger|sandbox/i.test(s))process.stdout.write('[err] '+s)});
 a.process().stdout.on('data',d=>process.stdout.write('[out] '+d));return a};
exports.page=async(a,part)=>{for(let i=0;i<60;i++){const w=a.windows().find(p=>p.url().includes(part));if(w)return w;await new Promise(r=>setTimeout(r,150))}throw new Error('no page '+part+' '+a.windows().map(w=>w.url()))};
exports.shot=(f)=>cp.execSync('python3 -c "from PIL import ImageGrab;ImageGrab.grab(xdisplay=\''+process.env.DISPLAY+'\').save(\''+OUT+'/'+f+'\')"');
exports.wait=ms=>new Promise(r=>setTimeout(r,ms));
exports.seed=async(a,lib,theme='dark')=>{
 await lib.evaluate(fs.readFileSync(__dirname+'/library.js','utf8').replace('window.__DEMO=1;','localStorage.clear();').replace('__THEME__',theme).replace('/*SET*/',''));
 await lib.evaluate(()=>{const r=localStorage.getItem('kd1');Storage.prototype.setItem=function(){};Android.saveMirror(r,false)});await a.evaluate(()=>{KDT.quick=true});await lib.reload();await exports.wait(1800)};
