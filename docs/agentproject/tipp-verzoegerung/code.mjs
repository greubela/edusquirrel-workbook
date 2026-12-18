import {chromium,openSection1,metrics,inflate} from './lib.mjs';
const PER=+process.argv[2]||0;
import fs from 'node:fs';
const b=await chromium.launch({executablePath:'/opt/pw-browsers/chromium'});
const ctx=await b.newContext({viewport:{width:1400,height:900}}); const p=await ctx.newPage();
const cdp=await ctx.newCDPSession(p); await cdp.send('Performance.enable');
await openSection1(p); await p.waitForTimeout(8000);
if(PER){await inflate(p,PER,/./,/einstieg-t1-s0/); await p.reload(); await p.waitForTimeout(4000); await p.getByRole('button',{name:'Nächster Abschnitt →'}).first().click(); await p.waitForSelector('.cm-content'); await p.waitForTimeout(6000);}
await p.getByRole('button',{name:'Editor öffnen'}).first().click(); await p.waitForTimeout(6000);
const cm=p.locator('.cm-content[contenteditable=true]:visible').first(); await cm.click(); await p.keyboard.press('Control+End'); await p.keyboard.press('Enter');
await p.waitForTimeout(2000);
// per-key: time from keydown to next frame after rAF, measured in page
await p.evaluate(()=>{window.__k=[];document.addEventListener('keydown',e=>{const t=performance.now();requestAnimationFrame(()=>{const r=performance.now();setTimeout(()=>window.__k.push([r-t,performance.now()-t]),0)})},true);});
const m0=await metrics(cdp);
await cdp.send('Tracing.start',{categories:'devtools.timeline,v8.execute,disabled-by-default-devtools.timeline',transferMode:'ReturnAsStream'});
await p.keyboard.type('# hallo welt test',{delay:150});
await p.waitForTimeout(4000);
const done=new Promise(r=>cdp.once('Tracing.tracingComplete',r)); await cdp.send('Tracing.end'); const {stream}=await done;
let data=''; for(;;){const c=await cdp.send('IO.read',{handle:stream}); data+=c.data; if(c.eof)break;}
fs.writeFileSync('/home/user/edusquirrel-workbook/tmp/work/typing-delay/code-trace.json',data);
const m1=await metrics(cdp); const n=17;
const d=k=>((m1[k]-m0[k])*1000/n).toFixed(1);
console.log({script:d('ScriptDuration'),layout:d('LayoutDuration'),style:d('RecalcStyleDuration'),task:d('TaskDuration'),k:JSON.stringify(await p.evaluate(()=>window.__k.map(x=>x.map(Math.round))))});
await b.close();
