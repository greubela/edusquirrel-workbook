import pw from '/home/user/edusquirrel-workbook/node_modules/playwright/index.js'; const {chromium}=pw;
const url=process.argv[2];
const b=await chromium.launch({executablePath:'/opt/pw-browsers/chromium'}); const p=await b.newPage();
p.on('pageerror',e=>console.log('PAGEERR',e.message.slice(0,200)));
const t0=Date.now(); await p.goto(url); await p.waitForTimeout(15000);
console.log('loaded',Date.now()-t0);
console.log(await p.evaluate(()=>({
  title:document.title,
  textareas:document.querySelectorAll('textarea').length,
  inputs:document.querySelectorAll('input').length,
  cm:document.querySelectorAll('.cm-content').length,
  buttons:[...document.querySelectorAll('button')].slice(0,40).map(b=>b.textContent.trim().slice(0,30)),
  ls:Object.keys(localStorage).map(k=>[k.slice(0,60),localStorage.getItem(k).length]),
})));
console.log(await p.evaluate(async()=>(await indexedDB.databases()).map(d=>d.name)));
await p.screenshot({path:'/home/user/edusquirrel-workbook/tmp/work/slowdown/explore.png'});
await b.close();
