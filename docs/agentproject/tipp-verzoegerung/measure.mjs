import {chromium,openSection1,inflate,formats,metrics,installEventTiming} from './lib.mjs';
import fs from 'node:fs';
// usage: node measure.mjs <eventsPerRecord> <label> [profile]
const PER=+process.argv[2]||0, LABEL=process.argv[3]||'run', PROFILE=process.argv[4]==='profile';
const out='/home/user/edusquirrel-workbook/tmp/work/typing-delay/measure.jsonl';
const b=await chromium.launch({executablePath:'/opt/pw-browsers/chromium'});
const ctx=await b.newContext({viewport:{width:1400,height:900}}); const p=await ctx.newPage();
const cdp=await ctx.newCDPSession(p); await cdp.send('Performance.enable');
await openSection1(p); await p.waitForTimeout(12000);
let touched=[]; if(PER>0){ touched=await inflate(p,PER,/./,new RegExp(process.env.KEYS||'.')); }
await p.reload(); await p.waitForFunction(()=>[...document.querySelectorAll('button')].some(b=>/Nächster Abschnitt/.test(b.textContent)),null,{timeout:180000});
await p.getByRole('button',{name:'Nächster Abschnitt →'}).first().click(); await p.waitForSelector('.cm-content'); await p.waitForTimeout(8000);
const fm=await formats(p); const events=fm.reduce((a,x)=>a+x[3],0);
await installEventTiming(p);
const res={label:LABEL,perRecord:PER,records:touched.length,events,idbKB:Math.round(fm.reduce((a,x)=>a+x[2],0)/1024)};
async function typeInto(name, focus, text){
  await focus(); await p.waitForTimeout(500); await p.evaluate(()=>{window.__ev=[];window.__lt=[]});
  if(PROFILE){await cdp.send('Profiler.enable'); await cdp.send('Profiler.setSamplingInterval',{interval:200}); await cdp.send('Profiler.start');}
  const m0=await metrics(cdp); const t=Date.now(); await p.keyboard.type(text,{delay:+(process.env.DELAY||0)}); const ms=Date.now()-t;
  await p.evaluate(()=>new Promise(r=>requestAnimationFrame(()=>setTimeout(r,0)))); const settled=Date.now()-t;
  if(PROFILE){const {profile}=await cdp.send('Profiler.stop'); fs.writeFileSync(`/home/user/edusquirrel-workbook/tmp/work/typing-delay/${LABEL}-${name}-${PER}.cpuprofile`,JSON.stringify(profile));}
  const m1=await metrics(cdp); const ev=await p.evaluate(()=>window.__ev); const lt=await p.evaluate(()=>window.__lt);
  const durs=ev.filter(e=>e.n==='keydown').map(e=>e.d).sort((a,b)=>a-b);
  res[name]={chars:text.length,msPerChar:+(settled/text.length).toFixed(1),scriptMsPerChar:+((m1.ScriptDuration-m0.ScriptDuration)*1000/text.length).toFixed(1),
    slowEvents:durs.length,evMedian:Math.round(durs[durs.length>>1]||0),p90:Math.round([...Array(Math.max(0,text.length-durs.length)).fill(0),...durs][Math.floor(text.length*0.9)]||0),evMax:Math.round(durs.at(-1)||0),longTasks:lt.length,longMax:Math.round(Math.max(0,...lt))};
  await p.waitForTimeout(3000);
}
const text='Das Programm addiert zwei Zahlen';
await typeInto('textarea', async()=>{const ta=p.locator('textarea:visible').first(); await ta.click(); await p.keyboard.press('Control+End');}, text);
await typeInto('code', async()=>{await p.getByRole('button',{name:'Editor öffnen'}).first().click(); await p.waitForTimeout(6000); const cm=p.locator('.cm-content[contenteditable=true]:visible').first(); await cm.click(); await p.keyboard.press('Control+End'); await p.keyboard.press('Enter');}, '# '+text);
res.heapMB=+((await metrics(cdp)).JSHeapUsedSize/1e6).toFixed(0);
console.log(JSON.stringify(res)); fs.appendFileSync(out,JSON.stringify(res)+'\n');
if(process.env.SHOW) console.log(JSON.stringify(fm));
await b.close();
