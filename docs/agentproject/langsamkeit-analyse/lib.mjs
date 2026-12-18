import pw from '/home/user/edusquirrel-workbook/node_modules/playwright/index.js'; export const {chromium}=pw;
export const URL0='http://localhost:4173/primmPythonWorkbook/';
export async function idbStats(p){
  return p.evaluate(()=>new Promise((res,rej)=>{
    const r=indexedDB.open('EvaDidInteractionDB');
    r.onsuccess=()=>{const db=r.result; if(!db.objectStoreNames.contains('variableHistoryStore')){db.close();return res({keys:0,total:0,events:0,max:0});}
      const tx=db.transaction('variableHistoryStore','readonly'); const all=tx.objectStore('variableHistoryStore').getAll();
      all.onsuccess=()=>{const recs=all.result; let total=0,max=0,events=0,top=[];
        for(const x of recs){const l=x.value.length; total+=l; max=Math.max(max,l);
          let n=0; try{const j=JSON.parse(x.value); n=(j.historyJson.events&&j.historyJson.events.values||[]).length;}catch(e){}
          events+=n; top.push([x.id.slice(-50),l,n]);}
        top.sort((a,b)=>b[1]-a[1]); db.close(); res({keys:recs.length,total,max,events,top:top.slice(0,5)});};
    }; r.onerror=()=>rej(r.error);}));
}
export async function metrics(cdp){const m=(await cdp.send('Performance.getMetrics')).metrics; const o={}; for(const x of m)o[x.name]=x.value; return o;}
export async function openSection1(p){
  await p.goto(URL0); await p.waitForFunction(()=>[...document.querySelectorAll('button')].some(b=>/Lokale Nutzung Starten|Nächster Abschnitt/.test(b.textContent)),null,{timeout:60000});
  const local=p.getByRole('button',{name:'Lokale Nutzung Starten'});
  if(await local.count() && await local.isVisible()) {await local.click(); await p.waitForTimeout(2000);}
  await p.getByRole('button',{name:'Nächster Abschnitt →'}).first().click();
  await p.waitForSelector('textarea'); await p.waitForTimeout(3000);
}
