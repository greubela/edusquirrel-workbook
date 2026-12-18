import {chromium,idbStats,openSection1,metrics} from './lib.mjs';
import fs from 'node:fs';
// usage: node inflate.mjs <eventsPerTextRecord> <textRecords>
const PER=+process.argv[2], RECS=+process.argv[3]||4; const out='/home/user/edusquirrel-workbook/tmp/work/slowdown/inflate.jsonl';
const b=await chromium.launch({executablePath:'/opt/pw-browsers/chromium'});
const ctx=await b.newContext({viewport:{width:1400,height:900}}); const p=await ctx.newPage();
await ctx.addInitScript(()=>{window.__cur=0;const o=IDBObjectStore.prototype.openCursor;IDBObjectStore.prototype.openCursor=function(...a){window.__cur++;return o.apply(this,a)};});
const cdp=await ctx.newCDPSession(p); await cdp.send('Performance.enable');
await openSection1(p); await p.waitForTimeout(12000);
// inflate the first RECS TextInteractionFormat records
await p.evaluate(({PER,RECS})=>new Promise((res,rej)=>{
  const r=indexedDB.open('EvaDidInteractionDB'); r.onsuccess=()=>{const db=r.result;
    const tx=db.transaction('variableHistoryStore','readwrite'); const st=tx.objectStore('variableHistoryStore'); const g=st.getAll();
    g.onsuccess=()=>{const recs=g.result.filter(x=>x.value.startsWith('{"format":"TextInteractionFormat"')).slice(0,RECS);
      const base='Das Programm addiert zwei Zahlen und gibt das Ergebnis aus. ';
      for(const rec of recs){const j=JSON.parse(rec.value); const t0=Date.now()-PER*1000; const vals=j.historyJson.events.values;
        for(let i=0;i<PER;i++){const len=Math.min(1500,10+i*3); vals.push({"$type":"AnswerChangedEvent",newState:base.repeat(30).slice(0,len),
          timestamp:new Date(t0+i*1000).toISOString().replace('Z','000000Z'),updateImportance:i%2?"MAJOR":"MINOR",eventId:crypto.randomUUID()});}
        st.put({id:rec.id,value:JSON.stringify(j)});}
    }; tx.oncomplete=()=>{db.close();res()}; tx.onerror=()=>rej(tx.error);}; }),{PER,RECS});
const before=await idbStats(p);
// reload and measure
const m0=await metrics(cdp); const t0=Date.now();
await p.reload(); await p.waitForFunction(()=>[...document.querySelectorAll('button')].some(b=>/Nächster Abschnitt/.test(b.textContent)),null,{timeout:180000});
const loadMs=Date.now()-t0;
await p.getByRole('button',{name:'Nächster Abschnitt →'}).first().click(); await p.waitForSelector('textarea');
const sectionMs=Date.now()-t0;
await p.waitForTimeout(3000);
const m1=await metrics(cdp);
// steady state: 30 s idle
await p.evaluate(()=>{window.__lt=[];new PerformanceObserver(l=>{for(const e of l.getEntries())window.__lt.push(e.duration)}).observe({type:'longtask'});});
const c0=await p.evaluate(()=>window.__cur); await p.waitForTimeout(30000); const c1=await p.evaluate(()=>window.__cur); const m2=await metrics(cdp); const lt=await p.evaluate(()=>window.__lt);
// typing latency
const ta=p.locator('textarea:visible').first(); await ta.click(); await p.keyboard.press('Control+End');
const lat=await p.evaluate(async()=>{const ta=document.activeElement; const ds=[];
  for(let i=0;i<20;i++){const t=performance.now(); ta.value+='x'; ta.dispatchEvent(new Event('input',{bubbles:true}));
    await new Promise(r=>requestAnimationFrame(()=>setTimeout(r,0))); ds.push(performance.now()-t); await new Promise(r=>setTimeout(r,50));}
  ds.sort((a,b)=>a-b); return {median:ds[10],max:ds[19]};});
await p.waitForTimeout(12000); const m3=await metrics(cdp); const after=await idbStats(p);
const o={perRecord:PER,records:RECS,idbMB:+(before.total/1e6).toFixed(2),events:before.events,loadMs,sectionMs,
  loadTaskMs:Math.round((m1.TaskDuration-m0.TaskDuration)*1000),idle30sTaskMs:Math.round((m2.TaskDuration-m1.TaskDuration)*1000),
  idleLongTasks:lt.length,fullStoreReadsPer30s:c1-c0,idleLongSum:Math.round(lt.reduce((a,b)=>a+b,0)),idleLongMax:Math.round(Math.max(0,...lt)),inputMedianMs:Math.round(lat.median),inputMaxMs:Math.round(lat.max),
  afterTypingTaskMs:Math.round((m3.TaskDuration-m2.TaskDuration)*1000),heapMB:+(m3.JSHeapUsedSize/1e6).toFixed(0),eventsAfter:after.events,idbMBAfter:+(after.total/1e6).toFixed(2)};
console.log(JSON.stringify(o)); fs.appendFileSync(out,JSON.stringify(o)+'\n');
await b.close();
