import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import {after, before, test} from 'node:test';
import {chromium} from 'playwright';
import {chooseHumanLanguage, chooseSection} from './workbook-navigation.mjs';
import {serveFile, siteFile} from './site-files.mjs';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};

// Snap shows a program's functions as tiles in its scripting area (docs/architecture/snap-editor.md#function-tiles). What needs a
// real browser: pointer edits in a tile reaching Snap's own definitions, with the tiles kept out of the saved project.

let browser, page;
const errors = [];
const program = `from turtle import *

def square(side: int):
    for i in range(4):
        forward(side)
        left(90)

def main():
    square(30)

main()
`;

before(async () => {
  browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH || chromium.executablePath(),chromiumSandbox:true});
  page = await browser.newPage();
  page.setDefaultTimeout(60000);
  page.on('pageerror', error => errors.push(error.message));
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin !== origin) return route.abort();
    const file = siteFile(root, decodeURIComponent(url.pathname).slice(1)) ?? path.join(root, 'missing');
    if (!file.startsWith(root + path.sep)) return route.abort();
    try {
      // Only the patched file goes through Playwright's pipe (serveFile).
      if (!url.pathname.endsWith('/turtlestitchsrc/gui.js')) return await serveFile(route, file);
      let body = await fs.readFile(file);
      if (url.pathname.endsWith('/turtlestitchsrc/gui.js')) body = Buffer.from(body.toString() + `
        (() => {
          const open = IDE_Morph.prototype.openIn;
          IDE_Morph.prototype.openIn = function(world,...args) {
            const result = open.call(this,world,...args);
            if (world.worldCanvas.closest('dialog')) { window.tilesEditor = this; window.tilesWorld = world; }
            return result;
          };
        })();`);
      await route.fulfill({body,contentType:mime[path.extname(file)] || 'application/octet-stream'});
    } catch {await route.fulfill({status:404,body:'Not found'});}
  });
  await routeCodeMirrorBundle(page);
  await page.goto(origin + '/homepage/workbook/design/');
  await chooseHumanLanguage(page, 'English');
  // Start local usage explicitly: there is no default user.
  await page.locator('.section-register .login-area').nth(1).locator('button').click();
  await chooseSection(page, sections => sections.first());
});
after(async () => {
  await browser?.close();
});

test('an edit in a function tile reaches its definition, and the tiles are not saved as scripts', async () => {
  await page.getByRole('button',{name:/Editor.*öffnen|Open editor|^Bearbeiten$|^Edit$/i}).first().click();
  const dialog = page.locator('dialog[open]');
  await dialog.getByRole('tab',{name:'Python',exact:true}).click();
  await dialog.locator('.cm-content').first().click();
  for (let i = 0; i < 2; i++) { await page.keyboard.press('ControlOrMeta+A'); await page.keyboard.press('Delete'); }
  await page.keyboard.insertText(program);
  // The editor shows one function; a text with several is committed explicitly.
  await page.keyboard.press('ControlOrMeta+S');
  await dialog.getByRole('tab',{name:'Snap!',exact:true}).click();
  await page.waitForFunction(() => window.tilesEditor?.currentSprite?.scripts.children.some(m => m.definition?.spec.startsWith('square')));

  const point = await page.evaluate(() => {
    const tile = tilesEditor.currentSprite.scripts.children.find(m => m.definition?.spec.startsWith('square'));
    const center = tile.nextBlock().inputs()[0].center();
    const rect = tilesWorld.worldCanvas.getBoundingClientRect();
    return {x:rect.left + center.x * rect.width / tilesWorld.width(), y:rect.top + center.y * rect.height / tilesWorld.height()};
  });
  await page.mouse.click(point.x, point.y);
  await page.keyboard.press('ControlOrMeta+A');
  await page.keyboard.insertText('5');
  await page.keyboard.press('Enter');

  // After the input pause the answer is written: the definition holds the edit, the saved project no tile.
  await page.waitForFunction(() => tilesEditor.serializer.serialize(
    tilesEditor.stage.globalBlocks.find(definition => definition.spec.startsWith('square')).body.expression).includes('<l>5</l>'));
  const saved = await page.evaluate(() => tilesEditor.getProjectXML());
  assert.equal(saved.match(/<script x=/g).length, 1, 'only the green-flag script is saved');
  assert.deepEqual(errors, []);
});
