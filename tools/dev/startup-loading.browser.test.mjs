import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import test, {after, before, describe} from 'node:test';
import {chromium} from 'playwright';
import {chooseHumanLanguage, chooseProgrammingLanguage, chooseSection, editorOpeners} from './workbook-navigation.mjs';
import {routeSite} from './site-files.mjs';

const root=path.resolve(import.meta.dirname,'../..');
const origin='http://localhost:9000';

// What loading needs a real browser for: requests, workers, script execution and drawing. Ordered and shared script
// loading, low priorities, retries and resource locations are tested in sbt: FetchFromRemoteSpec, ExternalDependencySpec.
// A failed dependency and its retry are tested in sbt: ExternalDependenciesSpec. The stalled startup runs under the
// Pages prefix; its tests share one page and run in order.
describe('startup loading', {concurrency:true}, () => {
  describe('stalled startup (/edusquirrel-workbook/)', {concurrency:false}, () => {
    const prefix='/edusquirrel-workbook/';
    let browser,page,releaseLibraries,releaseLanguages,releaseConfig,workerRequest;
    const errors=[],requests=[];
    const libraries=new Promise(resolve=>releaseLibraries=resolve);
    const languages=new Promise(resolve=>releaseLanguages=resolve);
    const config=new Promise(resolve=>releaseConfig=resolve);
    const open=()=>editorOpeners(page).first();
    const preview=()=>page.locator('.be-program-snap-renderer__image:not(dialog *)').first();
    // Pixel coverage, rather than DOM presence, proves that scripts were actually drawn.
    const hasBlocks=canvas=>canvas && canvas.width>1 && canvas.height>1 &&
      new Set(canvas.getContext('2d').getImageData(0,0,canvas.width,canvas.height).data).size>8;
    const showsBlocks=image=>{
      if(!image.complete || image.naturalWidth<=1) return false;
      const canvas=Object.assign(document.createElement('canvas'),{width:image.naturalWidth,height:image.naturalHeight});
      const context=canvas.getContext('2d');
      context.drawImage(image,0,0);
      return new Set(context.getImageData(0,0,canvas.width,canvas.height).data).size>8;
    };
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
      const algebrite=async route=>{
        await libraries;
        return route.fulfill({contentType:'text/javascript',body:'window.Algebrite = {run: expression => expression};'});
      };
      const missingConfig=async route=>{await config;return route.fulfill({status:404,body:'Not found'});};
      await routeSite(page,root,{prefix,
        handle:(route,url)=>{
          requests.push(url.pathname);
          if(url.hostname==='unpkg.com' && url.pathname.includes('/algebrite@'))return algebrite(route);
          if(url.pathname===prefix+'deployment/client/.env')return missingConfig(route);
        },
        wait:url=>{
          const relative=url.pathname.slice(prefix.length);
          if(relative.startsWith('resources/languageMaps/') || relative.includes('/20260212TurtleStitch/locale/lang-'))return languages;
          if(relative.endsWith('/turtlestitchsrc/morphic.js') || relative.endsWith('/jsxgraphcore.js'))return libraries;
        }});
      workerRequest=page.waitForRequest(request=>request.url()===origin+prefix+'artifacts/newest/worker.js');
      workerRequest.catch(()=>{}); // An earlier failure closes the page; report that failure instead.
      await routeCodeMirrorBundle(page, {gate:libraries});
      await page.goto(origin+prefix+'homepage/workbook/design/',{waitUntil:'domcontentloaded'});
    });
    after(async()=>{releaseLibraries();releaseLanguages();releaseConfig();await browser?.close();});

    test('the shell renders and preheats the worker and optional scripts while configuration, translations and scripts are stalled',async()=>{
      await page.locator('.workbook-header').waitFor();
      await page.locator('.section-register').waitFor();
      await page.waitForFunction(()=>document.querySelector('script[src$="/turtlestitchsrc/morphic.js"]') && document.querySelector('script[src$="jsxgraphcore.js"]'));
      assert(requests.some(url=>url.includes('/languageMaps/')),'language loading has started independently');
      await page.waitForFunction(()=>performance.getEntriesByType('resource').some(entry=>entry.name.endsWith('/turtlestitchsrc/embroider.js')));
      assert.equal(await page.locator('dialog[open]').count(),0,'preheating does not construct an editor');
      assert.equal(requests.filter(url=>url.includes('/algebrite@')).length,1,'Algebrite preheats without opening an editor');
      assert.equal(await page.evaluate(()=>typeof window.Algebrite),'undefined','Algebrite loading cannot block initial rendering');
      await page.waitForFunction(()=>window.startedWorkers.some(url=>url.endsWith('/artifacts/newest/worker.js')));
      // The request that the browser read from serveFile's server reports that server's address; its predicate checks ours.
      assert(await workerRequest.then(()=>true,()=>false),'configuration timeout cannot stall worker preheating');
      assert(!requests.some(url=>url.includes('/homepage/deployment/')),'configuration uses one known location');
    });

    test('while the Snap! runtime is pending, a block preview and the block editor mount without errors',async()=>{
      releaseLanguages();
      await chooseHumanLanguage(page, 'English');
      await page.getByRole('button',{name:'Start Using Locally',exact:true}).click();
      await chooseSection(page, sections => sections.first());
      // Previews follow the shared programming language; Snap! shows them as blocks once the runtime has loaded.
      await chooseProgrammingLanguage(page, 'Snap!');
      await preview().waitFor();
      await open().click();
      await page.locator('dialog[open]').getByRole('tab',{name:'Snap!',exact:true}).click();
      await page.locator('dialog[open] .be-program-snap-renderer__canvas').waitFor();
      await page.locator('.fullscreen-close-button').click();
      assert.deepEqual(errors,[],'a pending runtime must not throw from preview or editor mounts');
    });

    test('once the runtime has loaded, the preview draws its blocks and the closed editor stays closed',async()=>{
      releaseLibraries();releaseConfig();
      await page.waitForFunction(()=>typeof window.SnapSerializer?.prototype.__eduOriginal_appName_loadProjectModel === 'function' && !!window.EduSquirrelCodeMirror && !!window.JXG && !!window.Algebrite);
      await page.waitForFunction(showsBlocks,await preview().elementHandle());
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
      assert.equal(requests.filter(url=>url.endsWith('/turtlestitchsrc/morphic.js')).length,1,'preload is reused by the script and editor');
      assert(!requests.some(url=>url.endsWith('/fullturtle.js')),'the compatibility code is part of the Scala.js bundle');
      assert.deepEqual(errors,[]);
    });
  });
});
