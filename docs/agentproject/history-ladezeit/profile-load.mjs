import {chromium,openSection1,formats} from './lib.mjs';
import fs from 'node:fs';
// usage: node editor.mjs <N> <label>   (URL0 env selects the build)
const N=+process.argv[2]||0, LABEL=process.argv[3]||'run';
const out='/home/user/edusquirrel-workbook/tmp/work/history-load/editor.jsonl';
const b=await chromium.launch({executablePath:'/opt/pw-browsers/chromium'});
const ctx=await b.newContext({viewport:{width:1400,height:900}}); const p=await ctx.newPage();
const cdp=await ctx.newCDPSession(p); await cdp.send('Performance.enable');
const metrics=async()=>{const o={};for(const x of (await cdp.send('Performance.getMetrics')).metrics)o[x.name]=x.value;return o;};
const openEditor=async()=>{await p.getByRole('button',{name:'Editor öffnen'}).first().click();
  await p.waitForSelector('.cm-content[contenteditable=true]',{state:'visible'}); await p.evaluate(()=>new Promise(r=>requestAnimationFrame(()=>setTimeout(r,0))));};
// seed: one real committed answer for the Turtle task
await openSection1(p); await p.waitForTimeout(4000); await openEditor(); await p.waitForTimeout(3000);
await p.locator('.cm-content[contenteditable=true]:visible').first().click(); await p.keyboard.press('Control+End');
await p.keyboard.type('\n# seed\n',{delay:20}); await p.waitForTimeout(10000);
// inflate: N further answer states, distinct programs with 10-50 lines
if(N>0) await p.evaluate(({N})=>new Promise((res,rej)=>{const r=indexedDB.open('EvaDidInteractionDB'); r.onsuccess=()=>{const db=r.result;
  const tx=db.transaction('variableHistoryStore','readwrite'); const st=tx.objectStore('variableHistoryStore'); const g=st.getAll();
  g.onsuccess=()=>{for(const rec of g.result){if(!/einstieg-t1-s0/.test(rec.id))continue; const j=JSON.parse(rec.value); const vals=j.historyJson.events.values;
    const proto=vals.filter(v=>v['$type']==='AnswerChangedEvent').at(-1); const t0=Date.parse(proto.timestamp.slice(0,23)+'Z')-(N+60)*1000;
    for(let i=0;i<N;i++){const e=structuredClone(proto); const lines=10+(i%41); const src=[];
      for(let k=0;k<lines;k++) src.push(k%3===0?`x${k} = ${i} + ${k} * 2  # Schritt ${k}`:k%3===1?`forward(${(i+k)%90+10})  # Kommentar zur Zeile ${k}`:`left(${(i*7+k)%180})  # Kommentar zur Zeile ${k}`);
      e.newState.value.modules[0].text=src.join('\n'); e.timestamp=new Date(t0+i*1000).toISOString().replace('Z','000000Z');
      e.updateImportance=i%2?'MAJOR':'MINOR'; e.eventId=crypto.randomUUID(); vals.push(e);}
    st.put({id:rec.id,value:JSON.stringify(j)});}}; tx.oncomplete=()=>{db.close();res()}; tx.onerror=()=>rej(tx.error);};}),{N});
const fm=await formats(p); const rec=fm.filter(x=>/einstieg-t1-s0/.test(x[1]));
await ctx.addInitScript(()=>{window.__lt=[];new PerformanceObserver(l=>{for(const e of l.getEntries())window.__lt.push(e.duration)}).observe({type:'longtask',buffered:true});});
await cdp.send('Profiler.enable'); await cdp.send('Profiler.setSamplingInterval',{interval:500}); await cdp.send('Profiler.start');
const t0=Date.now(); await p.reload();
await p.waitForFunction(()=>[...document.querySelectorAll('button')].some(b=>/Nächster Abschnitt/.test(b.textContent)),null,{timeout:180000});
const loadMs=Date.now()-t0;
await p.getByRole('button',{name:'Nächster Abschnitt →'}).first().click(); await p.waitForSelector('.cm-content');
const sectionMs=Date.now()-t0;
await p.waitForTimeout(4000); {const {profile}=await cdp.send('Profiler.stop'); fs.writeFileSync(`/home/user/edusquirrel-workbook/tmp/work/history-load/load-${LABEL}-${N}.cpuprofile`,JSON.stringify(profile)); console.log('profiled'); await b.close(); process.exit(0);}
await p.waitForTimeout(8000); const m1=await metrics();
const loadLT=await p.evaluate(()=>window.__lt.slice());
const te=Date.now(); await openEditor(); const openMs=Date.now()-te; await p.waitForTimeout(5000);
await p.locator('.cm-content[contenteditable=true]:visible').first().click(); await p.keyboard.press('Control+End'); await p.keyboard.press('Enter'); await p.waitForTimeout(3000);
await p.evaluate(()=>{window.__k=[];window.__lt=[];document.addEventListener('keydown',e=>{const t=performance.now();requestAnimationFrame(()=>setTimeout(()=>window.__k.push(performance.now()-t),0))},true);});
await p.keyboard.type('# hallo welt test 1',{delay:150});
const typing=await p.evaluate(()=>window.__k.slice().sort((a,b)=>a-b));
await p.evaluate(()=>{window.__lt=[]}); const m2=await metrics();
await p.waitForTimeout(8000); // Tipp-Pause -> Commit
const commitLT=await p.evaluate(()=>window.__lt.slice()); const m3=await metrics();
const rec2=(await formats(p)).filter(x=>/einstieg-t1-s0/.test(x[1]));
const o={label:LABEL,N,recordKB:Math.round(rec.reduce((a,x)=>a+x[2],0)/1024),events:rec.map(x=>x[3]).join('/'),
  loadMs,sectionMs,loadScriptMs:Math.round(m1.ScriptDuration*1000),loadLongMax:Math.round(Math.max(0,...loadLT)),loadLongSum:Math.round(loadLT.reduce((a,x)=>a+x,0)),
  openMs,typeMedian:Math.round(typing[typing.length>>1]),typeMax:Math.round(typing.at(-1)),
  commitLongMax:Math.round(Math.max(0,...commitLT)),commitLongSum:Math.round(commitLT.reduce((a,x)=>a+x,0)),commitScriptMs:Math.round((m3.ScriptDuration-m2.ScriptDuration)*1000),
  eventsAfter:rec2.map(x=>x[3]).join('/'),heapMB:Math.round(m3.JSHeapUsedSize/1e6)};
console.log(JSON.stringify(o)); fs.appendFileSync(out,JSON.stringify(o)+'\n');
await b.close();
