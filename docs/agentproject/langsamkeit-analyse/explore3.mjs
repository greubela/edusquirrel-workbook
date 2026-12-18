import pw from '/home/user/edusquirrel-workbook/node_modules/playwright/index.js'; const {chromium}=pw;
const b=await chromium.launch({executablePath:'/opt/pw-browsers/chromium'}); const p=await b.newPage({viewport:{width:1400,height:900}});
await p.goto('http://localhost:4173/primmPythonWorkbook/'); await p.waitForTimeout(6000);
await p.getByRole('button',{name:'Lokale Nutzung Starten'}).click(); await p.waitForTimeout(4000);
await p.getByRole('button',{name:'Nächster Abschnitt →'}).first().click(); await p.waitForTimeout(6000);
console.log(await p.evaluate(()=>({
  textareas:document.querySelectorAll('textarea').length,
  inputs:[...document.querySelectorAll('input')].map(i=>i.type).join(','),
  cm:document.querySelectorAll('.cm-content').length,
  editable:document.querySelectorAll('[contenteditable=true]').length,
  buttons:[...new Set([...document.querySelectorAll('button')].map(b=>(b.getAttribute('aria-label')||b.textContent).trim().slice(0,40)))].slice(0,80),
})));
await p.screenshot({path:'/home/user/edusquirrel-workbook/tmp/work/slowdown/explore3.png',fullPage:false});
await b.close();
