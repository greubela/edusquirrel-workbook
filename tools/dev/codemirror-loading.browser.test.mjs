import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};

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

test('slow CodeMirror loading without idle callbacks leaves the app usable, shares one load and ignores unmounted editors', async () => {
  const browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH || chromium.executablePath(),chromiumSandbox:true});
  try {
    const {page, release, requests, errors} = await fixture(browser, {forceTimer: true, snapWorlds: true});
    assert.equal(requests(), 1, 'the pending background load is shared with editors');
    const dialog = page.locator('dialog[open]');
    await dialog.getByRole('tab', {name:'Python',exact:true}).click();
    // The whole program is replaced, so the Python tab shows it in full rather than its main function.
    await dialog.getByRole('tab', {name:/^(Full Mode|Gesamtmodus)$/}).click();
    // Until the native editor is bound to the answer, the fallback shows it read-only.
    const fallback = dialog.locator('.code-mirror-editor__fallback');
    await fallback.waitFor();
    assert.notEqual(await fallback.inputValue(), '', 'the fallback shows the answer while loading');
    assert.equal(await fallback.isEditable(), false, 'nothing typed while loading can be replaced by the native editor');
    assert.equal(requests(), 1, 'opening shares the pending startup load');
    assert.equal(await page.evaluate(() => !!window.EduSquirrelCodeMirror), false,
      'the native editor stays pending until the module gate is released');
    await dialog.getByRole('tab', {name:'Snap!',exact:true}).click();
    release();
    await page.waitForFunction(() => !!window.EduSquirrelCodeMirror);
    await page.waitForTimeout(300);
    // The overview's read-only program card may show Python with CodeMirror; the editor must not.
    assert.equal(await dialog.locator('.cm-editor').count(), 0, 'resolved load cannot mount a stale Python tab');
    await dialog.getByRole('tab', {name:'Python',exact:true}).click();
    await dialog.getByRole('tab', {name:/^(Full Mode|Gesamtmodus)$/}).click();
    await dialog.locator('.cm-content[contenteditable=true]').waitFor();
    // Eva shows the flowchart gutter by default (codemirror-flowchart.test.mjs covers its layout).
    assert.equal(await dialog.locator('.cm-flowchart-gutter').count(), 1, 'Python shows the flowchart gutter by default');
    const source = 'while True:\n    if True:\n        print(1)\n    else:\n        print(2)\nprint(3)';
    await dialog.locator('.cm-content').click();
    await page.keyboard.press('Control+Home');
    await page.keyboard.press('Control+a');
    await page.keyboard.insertText(source);
    assert.equal(await dialog.locator('.cm-line').count(), source.split('\n').length,
      'synthetic branch and closing rows do not add content lines');
    assert.equal(await dialog.locator('.cm-content').innerText(), source);
    await page.evaluate(() => {
      const node = document.querySelector('dialog[open] .cm-editor');
      window.loadingAppearanceProbe = {node, view: EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node)};
    });
    for (const theme of ['dark', 'light']) {
      await page.evaluate(theme => document.documentElement.setAttribute('data-theme', theme), theme);
      await page.waitForFunction(theme => {
        const editor = document.querySelector('dialog[open] .eva-editor');
        return editor?.getAttribute('data-editor-theme') === theme &&
          loadingAppearanceProbe.view.state.facet(EduSquirrelCodeMirrorLibraries.EditorView.darkTheme) === (theme === 'dark');
      }, theme);
      assert(await page.evaluate(() => {
        const node = document.querySelector('dialog[open] .cm-editor');
        return node === loadingAppearanceProbe.node &&
          EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node) === loadingAppearanceProbe.view;
      }), 'page theme changes preserve the live editor');
      assert.equal(await dialog.locator('.cm-content').innerText(), source, 'appearance preserves the edited source');
    }
    await dialog.getByRole('tab', {name:'Java',exact:true}).click();
    await dialog.locator('.cm-editor').waitFor();
    assert.equal(await dialog.locator('.cm-flowchart-gutter').count(), 1, 'Java shows the flowchart gutter by default');
    const bounds = await dialog.locator('.cm-editor').boundingBox();
    assert(bounds.height >= 80, 'the class diagram leaves usable space for the editor at the default viewport');
    assert.equal(requests(), 1, 'all tabs reuse the same module load');
    // Read-only code previews may use CodeMirror; the only editor is the open one.
    assert.equal(await page.locator('.code-mirror-editor-host .cm-editor').count(), 1);
    assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});

test('a failed CodeMirror request leaves the fallback editable and other tabs usable', async () => {
  const browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH || chromium.executablePath(),chromiumSandbox:true});
  try {
    const {page, release, errors} = await fixture(browser, {fail: true});
    const dialog = page.locator('dialog[open]');
    await dialog.getByRole('tab', {name:'Python',exact:true}).click();
    await dialog.getByRole('tab', {name:/^(Full Mode|Gesamtmodus)$/}).click();
    release();
    const fallback = dialog.locator('.code-mirror-editor__fallback');
    await fallback.fill('forward(88)\n');
    await dialog.getByRole('tab', {name:'Snap!',exact:true}).click();
    await dialog.getByRole('tab', {name:'Python',exact:true}).click();
    assert.match(await fallback.inputValue(), /forward\(88\)/);
    assert.equal(await dialog.locator('.cm-editor').count(), 0);
    assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});

