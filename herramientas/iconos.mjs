import { spawn } from 'node:child_process'; import { writeFileSync } from 'node:fs';
const S=process.argv[2],c=spawn('/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',['--headless=new','--remote-debugging-port=9334','--user-data-dir='+S+'/chrome2','http://localhost:4191/iconos_tmp.html'],{stdio:'ignore'}),d=ms=>new Promise(r=>setTimeout(r,ms));
let t;for(let i=0;i<20&&!t;i++){await d(500);try{t=(await(await fetch('http://127.0.0.1:9334/json')).json()).find(x=>x.type==='page')}catch{}}
const w=new WebSocket(t.webSocketDebuggerUrl);await new Promise(r=>w.onopen=r);let n=0;const P=new Map();w.onmessage=e=>{const m=JSON.parse(e.data);P.get(m.id)?.(m.result)};
const ev=x=>new Promise(r=>{P.set(++n,r);w.send(JSON.stringify({id:n,method:'Runtime.evaluate',params:{expression:x,returnByValue:true}}))}).then(r=>r.result.value);
for(let i=0;i<40&&!await ev('window.listo');i++)await d(500);
const o=await ev('window.o');for(const[k,v]of Object.entries(o??{}))writeFileSync(`${S}/ico_${k}.png`,Buffer.from(v.split(',')[1],'base64'));console.log(Object.keys(o??{}));c.kill();process.exit();
