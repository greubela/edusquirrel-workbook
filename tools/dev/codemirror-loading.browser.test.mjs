import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import {after, before, describe, test} from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};

// Loading the CodeMirror module in a real page: startup preheating, one shared load, the fallback while it is pending
// or after it failed, and a late load not mounting an editor that was left. Theme changes of a mounted view are
// covered by java-method-editing.browser.test.mjs, the flowchart gutter's rows by codemirror-flowchart.test.mjs.
// The slow-loading tests share one page and run in order, beside the failed load on a page of its own.

// `forceTimer` removes requestIdleCallback, so startup warms CodeMirror on its timer fallback;
// `snapWorlds` counts Morphic worlds and checks that Snap preheating, finished before the editor opens, creates none.
async function fixture(browser, {fail = false, forceTimer = false, snapWorlds = false} = {}) {
  const page = await browser.newPage({colorScheme: 'light'});
  // The module stays gated while the test opens and edits an editor, which can outlast the client's 15 s import timeout
  // (facades/CodeMirror.scala) on a loaded runner; stretch only that timer so the gate, not the wall clock, decides.
  await page.addInitScript(() => {
    const setTimeout = window.setTimeout;
    window.setTimeout = (handler, delay, ...args) => setTimeout(handler, delay === 15000 ? 600000 : delay, ...args);
  });
  if (forceTimer) await page.addInitScript(() => {
    Object.defineProperty(window, 'requestIdleCallback', {value:undefined, configurable:true});
  });
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  let release;
  const gate = new Promise(resolve => { release = resolve; });
  let requests = 0;
  let markStarted;
  const started = new Promise(resolve => { markStarted = resolve; });
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin !== origin) return route.abort();
    let file = path.resolve(root, '.' + decodeURIComponent(url.pathname) + (url.pathname.endsWith('/') ? 'index.html' : ''));
    if (!file.startsWith(root + path.sep)) return route.abort();
    try {
      let body = await fs.readFile(file);
      if (snapWorlds && url.pathname.endsWith('/adjusted/adjustedMorphic.js')) body = Buffer.from(body.toString() + `
        (() => {
          window.snapWorldCreations = 0;
          const init = WorldMorph.prototype.init;
          WorldMorph.prototype.init = function(...args) {
            window.snapWorldCreations++;
            return init.apply(this, args);
          };
        })();`);
      await route.fulfill({body, contentType: mime[path.extname(file)] || 'application/octet-stream'});
    } catch { await route.fulfill({status:404,body:'Not found'}); }
  });
  await routeCodeMirrorBundle(page, {gate, fail, onRequest: () => { requests++; markStarted(); }});
  await page.goto(origin + '/homepage/workbookDesign/index.html', {waitUntil:'domcontentloaded'});
  await page.locator('.section-register .login-area').nth(1).locator('button').click();
  await page.locator('.section-block').first().click();
  await started;
  assert.equal(requests, 1, 'startup preheats without opening an editor');
  assert.equal(await page.locator('dialog[open]').count(), 0);
  if (snapWorlds) {
    await page.waitForFunction(() => typeof window.SnapSerializer?.prototype.eduSquirrelOriginalLoadProjectModel === 'function');
    assert.equal(await page.evaluate(() => window.snapWorldCreations), 0, 'Snap warmup loads code without allocating GUI sessions');
    assert.equal(await page.locator('dialog[open], .be-program-snap-renderer__canvas').count(), 0);
  }
  await page.getByRole('button', {name:/Editor.*öffnen|Open editor/i}).first().click();
  return {page, release, requests: () => requests, errors};
}

let browser, slow;
const dialog = () => slow.page.locator('dialog[open]');
const pythonClassMode = async () => {
  await dialog().getByRole('tab', {name:'Python',exact:true}).click();
  // The whole module is replaced, so the Python tab shows its module code in Class Mode rather than its main function.
  await dialog().getByRole('tab', {name:/^(Class|Klasse)$/}).click();
};

before(async () => {
  browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH || chromium.executablePath(),chromiumSandbox:true});
});
after(async () => {
  await browser?.close();
});

describe('CodeMirror loading', {concurrency:true}, () => {
  describe('a slow load', {concurrency:false}, () => {
    before(async () => { slow = await fixture(browser, {forceTimer: true, snapWorlds: true}); });

    test('without idle callbacks, an editor opened while the startup load is pending shares it', async () => {
      assert.equal(slow.requests(), 1, 'the pending background load is shared with editors');
      await pythonClassMode();
      assert.equal(slow.requests(), 1, 'opening shares the pending startup load');
      assert.equal(await slow.page.evaluate(() => !!window.EduSquirrelCodeMirror), false,
        'the native editor stays pending until the module gate is released');
    });

    test('until the native editor is loaded, a read-only fallback shows the answer', async () => {
      const fallback = dialog().locator('.code-mirror-editor__fallback');
      await fallback.waitFor();
      assert.notEqual(await fallback.inputValue(), '', 'the fallback shows the answer while loading');
      assert.equal(await fallback.isEditable(), false, 'nothing typed while loading can be replaced by the native editor');
    });

    test('a load finishing after its tab was left mounts no editor there', async () => {
      await dialog().getByRole('tab', {name:'Snap!',exact:true}).click();
      slow.release();
      await slow.page.waitForFunction(() => !!window.EduSquirrelCodeMirror);
      await slow.page.waitForTimeout(300);
      // The overview's read-only program card may show Python with CodeMirror; the editor must not.
      assert.equal(await dialog().locator('.cm-editor').count(), 0, 'resolved load cannot mount a stale Python tab');
    });

    test('once loaded, every tab reuses the module, and the class diagram leaves the editor usable space', async () => {
      await pythonClassMode();
      await dialog().locator('.cm-content[contenteditable=true]').waitFor();
      await dialog().getByRole('tab', {name:'Java',exact:true}).click();
      await dialog().locator('.cm-editor').waitFor();
      const bounds = await dialog().locator('.cm-editor').boundingBox();
      assert(bounds.height >= 80, 'the class diagram leaves usable space for the editor at the default viewport');
      assert.equal(slow.requests(), 1, 'all tabs reuse the same module load');
      // Read-only code previews may use CodeMirror; the only editor is the open one.
      assert.equal(await slow.page.locator('.code-mirror-editor-host .cm-editor').count(), 1);
      assert.deepEqual(slow.errors, []);
    });

  });

  test('a failed CodeMirror request leaves the fallback editable and other tabs usable', async () => {
    const {page, release, errors} = await fixture(browser, {fail: true});
    const dialog = page.locator('dialog[open]');
    await dialog.getByRole('tab', {name:'Python',exact:true}).click();
    await dialog.getByRole('tab', {name:/^(Class|Klasse)$/}).click();
    release();
    const fallback = dialog.locator('.code-mirror-editor__fallback');
    await fallback.fill('forward(88)\n');
    await dialog.getByRole('tab', {name:'Snap!',exact:true}).click();
    await dialog.getByRole('tab', {name:'Python',exact:true}).click();
    assert.match(await fallback.inputValue(), /forward\(88\)/);
    assert.equal(await dialog.locator('.cm-editor').count(), 0);
    assert.deepEqual(errors, []);
    await page.close();
  });
});
