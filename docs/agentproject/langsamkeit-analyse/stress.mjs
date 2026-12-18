import {chromium,idbStats,openSection1,metrics} from './lib.mjs';
import fs from 'node:fs';
const ROUNDS=+process.argv[2]||20; const out=process.argv[3]||'/home/user/edusquirrel-workbook/tmp/work/slowdown/stress.jsonl';
const b=await chromium.launch({executablePath:'/opt/pw-browsers/chromium',args:['--enable-precise-memory-info','--js-flags=--expose-gc']});
const ctx=await b.newContext({viewport:{width:1400,height:900}}); const p=await ctx.newPage();
const cdp=await ctx.newCDPSession(p); await cdp.send('Performance.enable');
await openSection1(p);
await p.evaluate(()=>{window.__lt=[];new PerformanceObserver(l=>{for(const e of l.getEntries())window.__lt.push(e.duration)}).observe({type:'longtask',buffered:true});});
const words='Das Programm addiert zwei Zahlen und gibt das Ergebnis aus weil die Variable a den Wert hat '.split(' ');
const log=o=>{console.log(JSON.stringify(o)); fs.appendFileSync(out,JSON.stringify(o)+'\n');};
for(let r=0;r<ROUNDS;r++){
  const tas=p.locator('textarea:visible'); const n=await tas.count();
  const ta=tas.nth(r%Math.min(n,4)); await ta.click(); await p.keyboard.press('Control+End');
  const m0=await metrics(cdp); const t0=Date.now();
  await p.evaluate(()=>window.__lt=[]);
  // ~20 words, keystroke latency measured as time per pressSequentially
  const text=Array.from({length:20},(_,i)=>words[(r*7+i)%words.length]).join(' ')+'. ';
  const tt=Date.now(); await ta.pressSequentially(text,{delay:20}); const typeMs=Date.now()-tt;
  await p.waitForTimeout(11000); // one periodic ensureSynced cycle
  const m1=await metrics(cdp); const lt=await p.evaluate(()=>window.__lt);
  const st=await idbStats(p);
  log({round:r,chars:text.length,typeMsPerChar:+(typeMs/text.length).toFixed(1),
    taskMs:Math.round((m1.TaskDuration-m0.TaskDuration)*1000),scriptMs:Math.round((m1.ScriptDuration-m0.ScriptDuration)*1000),wallMs:Date.now()-t0,
    longTasks:lt.length,longMax:Math.round(Math.max(0,...lt)),heapMB:+(m1.JSHeapUsedSize/1e6).toFixed(1),
    idbKB:+(st.total/1024).toFixed(1),maxRecKB:+(st.max/1024).toFixed(1),events:st.events});
}
await b.close();
