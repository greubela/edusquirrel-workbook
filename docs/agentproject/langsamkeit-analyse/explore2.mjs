import pw from '/home/user/edusquirrel-workbook/node_modules/playwright/index.js'; const {chromium}=pw;
const url=process.argv[2];
const b=await chromium.launch({executablePath:'/opt/pw-browsers/chromium'}); const p=await b.newPage({viewport:{width:1400,height:900}});
p.on('pageerror',e=>console.log('PAGEERR',e.message.slice(0,200)));
await p.goto(url); await p.waitForTimeout(8000);
await p.getByRole('button',{name:'Lokale Nutzung Starten'}).click();
await p.waitForTimeout(8000);
console.log(await p.evaluate(()=>({
  textareas:document.querySelectorAll('textarea').length,
  inputs:[...document.querySelectorAll('input')].map(i=>i.type).join(','),
  cm:document.querySelectorAll('.cm-content').length,
  editable:document.querySelectorAll('[contenteditable=true]').length,
  buttons:[...new Set([...document.querySelectorAll('button')].map(b=>(b.getAttribute('aria-label')||b.textContent).trim().slice(0,30)))].slice(0,60),
  ls:Object.keys(localStorage).map(k=>[k.slice(0,80),localStorage.getItem(k).length]),
})));
console.log(await p.evaluate(async()=>(await indexedDB.databases()).map(d=>d.name)));
await p.screenshot({path:'/home/user/edusquirrel-workbook/tmp/work/slowdown/explore2.png'});
await b.close();
