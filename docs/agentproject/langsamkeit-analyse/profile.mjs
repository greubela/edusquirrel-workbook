import {chromium,openSection1} from './lib.mjs';
import fs from 'node:fs';
const PER=+process.argv[2];
const b=await chromium.launch({executablePath:'/opt/pw-browsers/chromium'});
const ctx=await b.newContext({viewport:{width:1400,height:900}}); const p=await ctx.newPage();
const cdp=await ctx.newCDPSession(p);
await openSection1(p); await p.waitForTimeout(12000);
await p.evaluate(({PER})=>new Promise((res,rej)=>{
  const r=indexedDB.open('EvaDidInteractionDB'); r.onsuccess=()=>{const db=r.result;
    const tx=db.transaction('variableHistoryStore','readwrite'); const st=tx.objectStore('variableHistoryStore'); const g=st.getAll();
    g.onsuccess=()=>{const recs=g.result.filter(x=>x.value.startsWith('{"format":"TextInteractionFormat"')).slice(0,4);
      const base='Das Programm addiert zwei Zahlen und gibt das Ergebnis aus. ';
      for(const rec of recs){const j=JSON.parse(rec.value); const t0=Date.now()-PER*1000; const vals=j.historyJson.events.values;
        for(let i=0;i<PER;i++){const len=Math.min(1500,10+i*3); vals.push({"$type":"AnswerChangedEvent",newState:base.repeat(30).slice(0,len),
          timestamp:new Date(t0+i*1000).toISOString().replace('Z','000000Z'),updateImportance:i%2?"MAJOR":"MINOR",eventId:crypto.randomUUID()});}
        st.put({id:rec.id,value:JSON.stringify(j)});}
    }; tx.oncomplete=()=>{db.close();res()}; tx.onerror=()=>rej(tx.error);}; }),{PER});
await p.reload(); await p.waitForFunction(()=>[...document.querySelectorAll('button')].some(b=>/Nächster Abschnitt/.test(b.textContent)),null,{timeout:180000});
await p.getByRole('button',{name:'Nächster Abschnitt →'}).first().click(); await p.waitForSelector('textarea'); await p.waitForTimeout(5000);
await cdp.send('Profiler.enable'); await cdp.send('Profiler.setSamplingInterval',{interval:1000}); await cdp.send('Profiler.start');
await p.waitForTimeout(20000);
const {profile}=await cdp.send('Profiler.stop');
fs.writeFileSync(`/home/user/edusquirrel-workbook/tmp/work/slowdown/idle-${PER}.cpuprofile`,JSON.stringify(profile));
// heap snapshot summary via sampling
await b.close();
