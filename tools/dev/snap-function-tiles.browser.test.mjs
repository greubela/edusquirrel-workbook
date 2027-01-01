import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import path from 'node:path';
import {after, before, test} from 'node:test';
import {chromium} from 'playwright';
import {chooseHumanLanguage, chooseSection, editorOpeners} from './workbook-navigation.mjs';
import {routeSite} from './site-files.mjs';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';

// Snap shows a program's functions as tiles in its scripting area (docs/architecture/snap-editor.md#function-tiles). What needs a
// real browser: pointer edits in a tile reaching Snap's own definitions, with the tiles kept out of the saved project, and
// previews, which all open their projects in one shared editor, showing only their own functions.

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
  // The patch hands the test the editor's IDE and world.
  await routeSite(page, root, {patches: {'/turtlestitchsrc/gui.js': `
        (() => {
          const open = IDE_Morph.prototype.openIn;
          IDE_Morph.prototype.openIn = function(world,...args) {
            const result = open.call(this,world,...args);
            if (world.worldCanvas.closest('dialog')) { window.tilesEditor = this; window.tilesWorld = world; }
            return result;
          };
        })();`}});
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
  await editorOpeners(page).first().click();
  const dialog = page.locator('dialog[open]');
  await dialog.getByRole('tab',{name:'Python',exact:true}).click();
  await dialog.locator('.cm-content').first().click();
  for (let i = 0; i < 2; i++) { await page.keyboard.press('ControlOrMeta+A'); await page.keyboard.press('Delete'); }
  await page.keyboard.insertText(program);
  // The editor shows one function; a text with several is committed explicitly.
  await page.keyboard.press('ControlOrMeta+S');
  await dialog.getByRole('tab',{name:'Snap!',exact:true}).click();
  await page.waitForFunction(() => window.tilesEditor?.currentSprite?.scripts.children.some(m => m.definition?.spec.startsWith('square')));

  // Opening a project leaves the exercise's choice of panes as it is.
  assert.equal(await page.evaluate(() => tilesEditor.stage.isVisible), false, 'the exercise shows no stage');

  // Neither Snap's zoom gestures nor its emptied zoom bar reach the editor; its own "math" dial keeps its directions.
  assert.deepEqual(await page.evaluate(() => {
    const canvas = tilesWorld.worldCanvas, size = () => [canvas.width, canvas.height, canvas.style.position, ZOOM].join();
    const before = size();
    tilesWorld.currentKey = 16;
    tilesEditor.mouseDoubleClick();
    tilesEditor.mouseScroll(2);
    tilesWorld.currentKey = null;
    const value = (bearings, x, y) => {
      const dial = new DialMorph(0, 360, 0, 15, 50, bearings);
      return dial.getValueOf(dial.center().add(new Point(x, y))) % 360;
    };
    return {sameSize: size() === before, zoomBar: tilesEditor.zoomBar.extent().toString(),
      math: [value('math', 40, 0), value('math', 0, -40)], direction: [value('compass', 40, 0), value('compass', 0, -40)]};
  }), {sameSize: true, zoomBar: '0@0', math: [0, 90], direction: [0, 90]});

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

test('previews opened one after another in the shared editor each show only their own functions', async () => {
  const previewPage = await browser.newPage();
  previewPage.setDefaultTimeout(60000);
  previewPage.on('pageerror', error => errors.push(error.message));
  // The patch records, for each project a preview opens (in a world outside the page), the functions its XML defines
  // and those the editor then holds.
  await routeSite(previewPage, root, {patches: {'/turtlestitchsrc/gui.js': `
        (() => {
          window.previewOpens = [];
          const open = IDE_Morph.prototype.rawOpenProjectString;
          IDE_Morph.prototype.rawOpenProjectString = function(xml,...args) {
            const result = open.call(this,xml,...args);
            if (!this.world().worldCanvas.isConnected) window.previewOpens.push({
              own: [...xml.matchAll(/<block-definition s="([^"]*)"/g)].map(match => match[1]).sort(),
              shown: [...this.stage.globalBlocks, ...this.currentSprite.customBlocks].map(definition => definition.spec).sort()});
            return result;
          };
        })();`}});
  await routeCodeMirrorBundle(previewPage);
  await previewPage.goto(origin + '/homepage/workbook/embroidery/');
  await chooseHumanLanguage(previewPage, 'English');
  await previewPage.locator('.section-register .login-area').nth(1).locator('button').click();
  // Its previews draw squares, crosses and polygons, each with functions of its own.
  await chooseSection(previewPage, sections => sections.filter({hasText:'Functions'}));
  await previewPage.waitForFunction(() => new Set(window.previewOpens.map(opened => opened.own.join())).size >= 2);
  const opens = await previewPage.evaluate(() => window.previewOpens);
  for (const {own, shown} of opens) assert.deepEqual(shown, own, 'a preview shows its own functions and no earlier preview\'s');
  await previewPage.close();
  assert.deepEqual(errors, []);
});
