import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import test, {after, before, describe} from 'node:test';
import {chromium} from 'playwright';

const root=path.resolve(import.meta.dirname,'../..');
const origin='http://localhost:9000';
const mime={'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};

// What loading needs a real browser for: requests, workers, script execution and drawing. Ordered and shared script
// loading, low priorities, retries and resource locations are tested in sbt: BrowserLoadingSpec, AlgebriteLoadingSpec.
// The stalled startup runs under the Pages prefix; its tests share one page and run in order, beside the
// dependency-failure test below, which covers the root prefix.
describe('startup loading', {concurrency:true}, () => {
  describe('stalled startup (/edusquirrel-workbook/)', {concurrency:false}, () => {
    const prefix='/edusquirrel-workbook/';
    let browser,page,releaseLibraries,releaseLanguages,releaseConfig,workerRequest;
    const errors=[],requests=[];
    const libraries=new Promise(resolve=>releaseLibraries=resolve);
    const languages=new Promise(resolve=>releaseLanguages=resolve);
    const config=new Promise(resolve=>releaseConfig=resolve);
    const open=()=>page.getByRole('button',{name:/Editor.*öffnen|Open editor/i}).first();
    const preview=()=>page.locator('.be-program-snap-renderer__canvas:not(dialog *)').first();
    // Pixel coverage, rather than DOM presence, proves that scripts were actually drawn.
    const hasBlocks=canvas=>canvas && canvas.width>1 && canvas.height>1 &&
      new Set(canvas.getContext('2d').getImageData(0,0,canvas.width,canvas.height).data).size>8;
    const editorDrawn=()=>page.waitForFunction(`(${hasBlocks})(document.querySelector('dialog[open] canvas[aria-label="Block program editor"]'))`);
    const runtimeScripts=()=>page.locator('script[src*="20260212TurtleStitch/"]').evaluateAll(scripts=>scripts.map(script=>script.src));

    before(async()=>{
      browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH || chromium.executablePath(),chromiumSandbox:true});
      page=await browser.newPage();
      await page.addInitScript(()=>{
        window.startedWorkers=[];
        const NativeWorker=window.Worker;
        window.Worker=class extends NativeWorker {
          constructor(url,options){super(url,options);window.startedWorkers.push(new URL(url,document.baseURI).href);}
        };
      });
      page.on('pageerror',error=>errors.push(error.message));
      page.on('console',message=>{if(message.type()==='error' && message.text().includes('ObserverError'))errors.push(message.text());});
      await page.route('**/*',async route=>{
        const url=new URL(route.request().url());
        requests.push(url.pathname);
        if(url.hostname==='unpkg.com' && url.pathname.includes('/algebrite@')) {
          await libraries;
          return route.fulfill({contentType:'text/javascript',body:'window.Algebrite = {run: expression => expression};'});
        }
        if(url.origin!==origin || !url.pathname.startsWith(prefix))return route.abort();
        const relative=decodeURIComponent(url.pathname.slice(prefix.length));
        if(relative.split('/').includes('..'))return route.abort();
        if(relative==='deployment/client/.env') {await config;return route.fulfill({status:404,body:'Not found'});}
        if(relative.startsWith('resources/languageMaps/') || relative.includes('/20260212TurtleStitch/adjusted/lang-'))await languages;
        if(relative.endsWith('/adjusted/adjustedMorphic.js') || relative.endsWith('/jsxgraphcore.js'))await libraries;
        let file=path.join(root,relative+(relative.endsWith('/')?'index.html':''));
        try {await route.fulfill({body:await fs.readFile(file),contentType:mime[path.extname(file)]||'application/octet-stream'});}
        catch {await route.fulfill({status:404,body:'Not found'});}
      });
      workerRequest=page.waitForRequest(request=>request.url()===origin+prefix+'artifacts/newest/worker.js');
      workerRequest.catch(()=>{}); // An earlier failure closes the page; report that failure instead.
      await routeCodeMirrorBundle(page, {gate:libraries});
      await page.goto(origin+prefix+'homepage/workbookDesign/',{waitUntil:'domcontentloaded'});
    });
    after(async()=>{releaseLibraries();releaseLanguages();releaseConfig();await browser?.close();});

    test('the shell renders and preheats the worker and optional scripts while configuration, translations and scripts are stalled',async()=>{
      await page.locator('.workbook-header').waitFor();
      await page.locator('.section-register').waitFor();
      await page.waitForFunction(()=>document.querySelector('script[src$="adjusted/adjustedMorphic.js"]') && document.querySelector('script[src$="jsxgraphcore.js"]'));
      assert(requests.some(url=>url.includes('/languageMaps/')),'language loading has started independently');
      await page.waitForFunction(()=>performance.getEntriesByType('resource').some(entry=>entry.name.endsWith('/turtlestitchsrc/embroider.js')));
      assert.equal(await page.locator('dialog[open]').count(),0,'preheating does not construct an editor');
      assert.equal(requests.filter(url=>url.includes('/algebrite@')).length,1,'Algebrite preheats without opening an editor');
      assert.equal(await page.evaluate(()=>typeof window.Algebrite),'undefined','Algebrite loading cannot block initial rendering');
      await page.waitForFunction(()=>window.startedWorkers.some(url=>url.endsWith('/artifacts/newest/worker.js')));
      assert.equal((await workerRequest).url(),origin+prefix+'artifacts/newest/worker.js','configuration timeout cannot stall worker preheating');
      assert(!requests.some(url=>url.includes('/homepage/deployment/')),'configuration uses one known location');
    });

    test('while the Snap! runtime is pending, a block preview and the block editor mount without errors',async()=>{
      releaseLanguages();
      await page.locator('.select-language-line > div:has(.flag-fill-british-blue)').click();
      await page.getByRole('button',{name:'Start Using Locally',exact:true}).click();
      await page.locator('.section-block').first().click();
      // Previews follow the shared programming language; Snap! shows them as blocks once the runtime has loaded.
      await page.locator('.workbook-body .code-view').first().getByRole('tab',{name:'Snap!',exact:true}).click();
      await preview().waitFor();
      await open().click();
      await page.locator('dialog[open]').getByRole('tab',{name:'Snap!',exact:true}).click();
      await page.locator('dialog[open] .be-program-snap-renderer__canvas').waitFor();
      await page.locator('.fullscreen-close-button').click();
      assert.deepEqual(errors,[],'a pending runtime must not throw from preview or editor mounts');
    });

    test('once the runtime has loaded, the preview draws its blocks and the closed editor stays closed',async()=>{
      releaseLibraries();releaseConfig();
      await page.waitForFunction(()=>typeof window.SnapSerializer?.prototype.eduSquirrelOriginalLoadProjectModel === 'function' && !!window.EduSquirrelCodeMirror && !!window.JXG && !!window.Algebrite);
      await page.waitForFunction(hasBlocks,await preview().elementHandle());
      assert.equal(await page.locator('dialog[open]').count(),0,'late readiness cannot resurrect an unmounted editor');
    });

    test('opening the block editor again reuses the loaded runtime: each script loads once',async()=>{
      await open().click();
      await editorDrawn();
      const initialScripts=await runtimeScripts();
      await page.locator('.fullscreen-close-button').click();
      await open().click();
      await editorDrawn();
      const scripts=await runtimeScripts();
      assert.deepEqual(scripts,initialScripts,'reopening reuses the loaded runtime');
      assert.equal(new Set(scripts).size,scripts.length,'the runtime is loaded once');
      assert.equal(requests.filter(url=>url.endsWith('/adjusted/adjustedMorphic.js')).length,1,'preload is reused by the script and editor');
      assert(!requests.some(url=>url.endsWith('/fullturtle.js')),'the compatibility code is part of the Scala.js bundle');
      assert.deepEqual(errors,[]);
    });
  });

  test('a failed Snap dependency leaves the shell usable and a later editor open retries the load',async()=>{
    const browser=await chromium.launch({executablePath:process.env.CHROMIUM_PATH || chromium.executablePath(),chromiumSandbox:true});
    try {
      const page=await browser.newPage();
      const errors=[];
      let unavailable=true;
      page.on('pageerror',error=>errors.push(error.message));
      await page.route('**/*',async route=>{
        const url=new URL(route.request().url());
        if(url.origin!==origin)return route.abort();
        if(unavailable && url.pathname.endsWith('/adjusted/adjustedMorphic.js'))return route.fulfill({status:503,body:'Unavailable'});
        let file=path.resolve(root,'.'+url.pathname+(url.pathname.endsWith('/')?'index.html':''));
        if(!file.startsWith(root+path.sep))return route.abort();
        try {await route.fulfill({body:await fs.readFile(file),contentType:mime[path.extname(file)]||'application/octet-stream'});}
        catch {await route.fulfill({status:404,body:'Not found'});}
      });
      const workerRequest=page.waitForRequest(request=>request.url()===origin+'/artifacts/newest/worker.js');
      await routeCodeMirrorBundle(page);
      await page.goto(origin+'/homepage/workbookDesign/',{waitUntil:'domcontentloaded'});
      await workerRequest;
      await page.locator('.select-language-line > div:has(.flag-fill-british-blue)').click();
      await page.getByRole('button',{name:'Start Using Locally',exact:true}).click();
      await page.locator('.section-block').first().click();
      const open=page.getByRole('button',{name:/Editor.*öffnen|Open editor/i}).first();
      await open.click();
      await page.locator('dialog[open]').getByRole('tab',{name:'Snap!',exact:true}).click();
      // The block editor says why it is unavailable.
      await page.locator('dialog[open] p[role=alert]:not(.block-editor__popup-error)').waitFor();
      await page.locator('.fullscreen-close-button').click();
      unavailable=false;
      await open.click();
      await page.waitForFunction(()=>typeof window.SnapSerializer?.prototype.eduSquirrelOriginalLoadProjectModel === 'function');
      await page.waitForFunction(()=>{
        const canvas=document.querySelector('dialog[open] canvas[aria-label="Block program editor"]');
        return canvas && canvas.width>1 && canvas.height>1 && new Set(canvas.getContext('2d')
          .getImageData(0,0,canvas.width,canvas.height).data).size>8;
      });
      assert.deepEqual(errors,[]);
    } finally {await browser.close();}
  });
});
