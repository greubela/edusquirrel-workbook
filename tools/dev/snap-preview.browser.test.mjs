import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};

test('Java edits appear as blocks when Snap! is chosen, including changed, unfinished and restored drafts', async () => {
  const browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH || chromium.executablePath(),chromiumSandbox:true});
  try {
    const page = await browser.newPage();
    page.setDefaultTimeout(60000);
    const errors = [];
    const prefix = '/edusquirrel-workbook/';
    page.on('pageerror', error => errors.push(error.message));
    await page.route('**/*', async route => {
      const url = new URL(route.request().url());
      if (url.origin !== origin || !url.pathname.startsWith(prefix)) return route.abort();
      const relative = decodeURIComponent(url.pathname.slice(prefix.length));
      if (relative.split('/').includes('..')) return route.abort();
      let file = path.resolve(root, relative + (relative.endsWith('/') ? 'index.html' : ''));
      try {
        let body = await fs.readFile(file);
        const probe = relative.endsWith('/adjusted/adjustedMorphic.js') ? ['WorldMorph', 'init', 'snapPreviewWorlds'] :
          relative.endsWith('/turtlestitchsrc/blocks.js') ? ['ScriptsMorph', 'scriptsPicture', 'snapPreviewPictures'] : null;
        if (probe) {
          const [type, method, counter] = probe;
          body = Buffer.from(body.toString() + `
            (() => {
              window.${counter} = 0;
              const original = ${type}.prototype.${method};
              ${type}.prototype.${method} = function(...args) {
                window.${counter}++;
                return original.apply(this,args);
              };
            })();`);
        }
        if (relative.endsWith('/turtlestitchsrc/gui.js')) body = Buffer.from(body.toString() + `
          (() => {
            const open = IDE_Morph.prototype.rawOpenProjectString;
            IDE_Morph.prototype.rawOpenProjectString = function(xml,...args) {
              window.snapPreviewLoadedXml = xml;
              (window.snapPreviewLoadedXmls ??= []).push(xml);
              return open.call(this,xml,...args);
            };
          })();`);
        await route.fulfill({body,contentType:mime[path.extname(file)] || 'application/octet-stream'});
      } catch {await route.fulfill({status:404,body:'Not found'});}
    });
    await routeCodeMirrorBundle(page);
    await page.goto(origin + prefix + 'homepage/workbookDesign/');
    await page.locator('.select-language-line > div:has(.flag-fill-british-blue)').click();
    await page.locator('.section-register .login-area').nth(1).locator('button').click();
    await page.locator('.section-block').first().click();
    // The editor and the previews share one programming language: Java is edited with the shared choice on Java,
    // and the preview's Snap! tab then converts the answer to blocks.
    const preview = page.locator('.workbook-body .code-view').first();
    const openEditor = page.getByRole('button',{name:/Editor.*öffnen|Open editor/i}).first();
    const editor = page.locator('dialog[open] .eva-editor');
    const source = 'public class Drawing {\n  public static void main(String[] args) {\n    Turtle.forward(20);\n  }\n}\n';
    async function editJava(code, committed) {
      await preview.getByRole('tab',{name:'Java',exact:true}).click();
      await openEditor.click();
      await page.waitForFunction(() => document.querySelector('dialog[open] [role=tab][aria-selected=true]')?.textContent === 'Java');
      await editor.getByRole('tab', {name: 'Full Mode',exact:true}).click();
      await editor.locator('.cm-content').waitFor();
      await page.evaluate(code => {
        const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
        view.focus();
        view.dispatch({changes:{from:0,to:view.state.doc.length,insert:code}});
      }, code);
      await editor.getByRole('tab', {name:'Full Mode',exact:true}).focus();
      assert.equal(await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
        .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString()), code);
      // The preview behind the editor shows the committed answer in Java: an edit that reads completely commits after a
      // pause in typing, an unfinished draft when the editor is left.
      const published = () => page.waitForFunction(({marker, raw}) => {
        const text = document.querySelector('.workbook-body .code-view .code-mirror-display__fallback')?.textContent ?? '';
        const balanced = text.split('{').length === text.split('}').length;
        return raw ? text.includes(marker) : text.includes(marker) && balanced;
      }, committed);
      if (!committed.raw) await published();
      await page.locator('.fullscreen-close-button').click();
      if (committed.raw) await published();
      await preview.getByRole('tab',{name:'Snap!',exact:true}).click();
    }
    // Every preview of the section turns into blocks; the first exercise's program is one of those loaded since `mark`.
    const loadedCount = () => page.evaluate(() => (window.snapPreviewLoadedXmls ?? []).length);
    const forwardValues = mark => page.evaluate(mark => (window.snapPreviewLoadedXmls ?? []).slice(mark).map(xml =>
      new DOMParser().parseFromString(xml,'application/xml').querySelector('script > block[s="receiveGo"] + block[s="forward"] > l')?.textContent), mark);
    async function drawnWith(mark, value) {
      await page.waitForFunction(({mark, value}) => (window.snapPreviewLoadedXmls ?? []).slice(mark).some(xml =>
        new DOMParser().parseFromString(xml,'application/xml').querySelector('script > block[s="receiveGo"] + block[s="forward"] > l')?.textContent === value),
        {mark, value});
      await page.waitForFunction(() => {
        const canvas = document.querySelector('.be-program-snap-renderer__canvas:not(dialog *)');
        return canvas && canvas.width > 1 && canvas.height > 1;
      });
    }
    let mark = await loadedCount();
    await editJava(source, {marker:'forward(20)', raw:false});
    await drawnWith(mark, '20');
    const changed = source.replace('forward(20)', 'forward(30)');
    mark = await loadedCount();
    await editJava(changed, {marker:'forward(30)', raw:false});
    await drawnWith(mark, '30');
    const unfinished = changed.slice(0, changed.lastIndexOf('}'));
    await editJava(unfinished, {marker:unfinished.trim(), raw:true});
    await preview.getByText(/Preview unavailable for this draft/).waitFor();
    assert.equal(await preview.locator('canvas').count(), 0);
    mark = await loadedCount();
    await editJava(changed, {marker:'forward(30)', raw:false});
    await drawnWith(mark, '30');
    assert(!(await forwardValues(mark)).includes('20'), 'the restored program is the changed one');
    assert.equal(await preview.locator('[role=alert]').count(), 0);
    assert.deepEqual(errors, []);
  } finally {await browser.close();}
});
