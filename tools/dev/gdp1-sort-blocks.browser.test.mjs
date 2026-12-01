import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};

test('2026GdP1 sorting offers Snap list blocks and an own sortiere block that receives the list', async () => {
  const browser = await chromium.launch({chromiumSandbox:true,
    executablePath:process.env.CHROMIUM_PATH || chromium.executablePath()});
  try {
    const page = await browser.newPage({viewport:{width:1440,height:1000}});
    page.setDefaultTimeout(60000);
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.route('**/*', async route => {
      const url = new URL(route.request().url());
      if (url.origin !== origin) return route.abort();
      const file = path.resolve(root, '.' + decodeURIComponent(url.pathname) + (url.pathname.endsWith('/') ? 'index.html' : ''));
      if (!file.startsWith(root + path.sep)) return route.abort();
      try {
        let body = await readFile(file);
        if (url.pathname.endsWith('/turtlestitchsrc/gui.js')) body = Buffer.from(body.toString() + `
          (() => {
            const open = IDE_Morph.prototype.openIn;
            IDE_Morph.prototype.openIn = function(world,...args) {
              const result = open.call(this,world,...args);
              if (world.worldCanvas.closest('dialog')) window.gdpIde = this;
              return result;
            };
            const make = SpriteMorph.prototype.makeBlockButton;
            SpriteMorph.prototype.makeBlockButton = function(...args) {
              const button = make.apply(this,args);
              if (button) button.gdpMakeBlock = true;
              return button;
            };
          })();`);
        await route.fulfill({body,contentType:mime[path.extname(file)] || 'application/octet-stream'});
      } catch {await route.fulfill({status:404,body:'Not found'});}
    });
    await routeCodeMirrorBundle(page);
    await page.goto(origin + '/homepage/workbooks/');
    const link = page.locator('a[href="../2026GdP1/"]');
    await link.waitFor();
    await page.waitForFunction(() => document.querySelector('a[href="../2026GdP1/"]')?.textContent.includes('2026GdP1'));
    await link.click();
    assert.equal(new URL(page.url()).pathname, '/homepage/2026GdP1/');
    await page.locator('.section-register .login-area').nth(1).locator('button').click();
    await page.locator('.select-language-line > div:has(.flag-fill-german-red)').click();
    await page.locator('.section-block').nth(3).click();
    await page.getByRole('heading', {name:/^Aufgabe 11\b/}).waitFor();
    await page.locator('.workbook-body').getByRole('button', {name:/Editor.*öffnen|Open editor/i}).nth(3).click();
    await page.locator('dialog[open]').getByRole('tab', {name:'Snap!',exact:true}).click();
    await page.waitForFunction(() => (window.gdpIde?.currentSprite?.blockTemplates('Blocks') ?? []).length > 0);
    // The palette Snap shows: the tab's primitives, then the custom blocks Snap appends for the tab.
    const palette = await page.evaluate(() => gdpIde.currentSprite.freshPalette('Blocks').contents.children
      .map(item => item?.isCustomBlock ? 'custom:' + item.definition.spec : item?.selector).filter(Boolean));
    for (const selector of ['reportNewList', 'reportListItem', 'doReplaceInList', 'reportListAttribute', 'doForEach'])
      assert(palette.includes(selector), `${selector} in ${palette}`);
    assert.deepEqual(palette.filter(item => item.startsWith('custom:')), ['custom:sortiere %liste'],
      'the own sortiere block with its list input, once');
    // The green flag calls sortiere with the example list; the block's input is a list in every language.
    await page.locator('dialog[open]').getByRole('tab', {name:'Python',exact:true}).click();
    await page.waitForFunction(() => {
      const text = document.querySelector('dialog[open] .cm-content')?.innerText ?? '';
      return text.includes('def sortiere(liste') && text.includes('sortiere([5, 1, 4, 2, 8])');
    });
    assert(!/number list|NumberList/.test(await page.locator('dialog[open] .cm-content').first().innerText()));
    assert.deepEqual(errors, []);
  } finally {await browser.close();}
});
