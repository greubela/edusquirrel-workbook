import pw from '/home/user/edusquirrel-workbook/node_modules/playwright/index.js'; export const {chromium}=pw;
export const URL0=process.env.URL0||'http://localhost:4173/primmPythonWorkbook/';
export async function metrics(cdp){const m=(await cdp.send('Performance.getMetrics')).metrics; const o={}; for(const x of m)o[x.name]=x.value; return o;}
export async function openSection1(p){
  await p.goto(URL0); await p.waitForFunction(()=>[...document.querySelectorAll('button')].some(b=>/Lokale Nutzung Starten|Nächster Abschnitt/.test(b.textContent)),null,{timeout:90000});
  const local=p.getByRole('button',{name:'Lokale Nutzung Starten'});
  if(await local.count() && await local.isVisible()) {await local.click(); await p.waitForTimeout(2000);}
  await p.getByRole('button',{name:'Nächster Abschnitt →'}).first().click();
  await p.waitForSelector('textarea'); await p.waitForSelector('.cm-content'); await p.waitForTimeout(3000);
}
// adds `per` answer events to every record whose format matches `formatRe` (cloning its latest answers, alternating)
export async function inflate(p, per, formatRe, keyRe=/./){
  return p.evaluate(({per,src,ksrc})=>new Promise((res,rej)=>{const re=new RegExp(src); const kre=new RegExp(ksrc);
    const r=indexedDB.open('EvaDidInteractionDB'); r.onsuccess=()=>{const db=r.result;
      const tx=db.transaction('variableHistoryStore','readwrite'); const st=tx.objectStore('variableHistoryStore'); const g=st.getAll(); const touched=[];
      g.onsuccess=()=>{for(const rec of g.result){const j=JSON.parse(rec.value); if(!re.test(j.format)||!kre.test(rec.id)) continue;
          const vals=j.historyJson.events.values; const answers=vals.filter(v=>v['$type']==='AnswerChangedEvent');
          if(!answers.length) continue; const t0=Date.now()-(per+60)*1000; const proto=answers[answers.length-1];
          for(let i=0;i<per;i++){const e=structuredClone(proto); 
            if(typeof e.newState==='string') e.newState=('Das Programm addiert zwei Zahlen und gibt das Ergebnis aus. '.repeat(30)).slice(0,Math.min(1500,10+i*3));
            else e.newState=JSON.parse(JSON.stringify(e.newState).replace(/(print|#)/, m=>m)); // same program
            e.timestamp=new Date(t0+i*1000).toISOString().replace('Z','000000Z'); e.updateImportance=i%2?'MAJOR':'MINOR'; e.eventId=crypto.randomUUID(); vals.push(e);}
          st.put({id:rec.id,value:JSON.stringify(j)}); touched.push([j.format,rec.id.slice(-40),vals.length]);}
      }; tx.oncomplete=()=>{db.close();res(touched)}; tx.onerror=()=>rej(tx.error);}; }),{per,src:formatRe.source,ksrc:keyRe.source});
}
export async function formats(p){return p.evaluate(()=>new Promise(res=>{const r=indexedDB.open('EvaDidInteractionDB');r.onsuccess=()=>{const a=r.result.transaction('variableHistoryStore').objectStore('variableHistoryStore').getAll();a.onsuccess=()=>res(a.result.map(x=>{const j=JSON.parse(x.value);return [j.format,x.id.slice(-50),x.value.length,(j.historyJson.events.values||[]).length]}))}}))}
export async function installEventTiming(p){await p.evaluate(()=>{window.__ev=[];window.__lt=[];
  new PerformanceObserver(l=>{for(const e of l.getEntries()) if(/key|input|beforeinput/.test(e.name)) window.__ev.push({n:e.name,d:e.duration,proc:e.processingEnd-e.processingStart,delay:e.processingStart-e.startTime})}).observe({type:'event',durationThreshold:16,buffered:false});
  new PerformanceObserver(l=>{for(const e of l.getEntries())window.__lt.push(e.duration)}).observe({type:'longtask'});});}
