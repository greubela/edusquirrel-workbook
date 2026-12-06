import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};
const labels = JSON.parse(await readFile(path.join(root, 'resources/languageMaps/eva/embroideryWorkbook/map-de.json'), 'utf8'));
const editor = JSON.parse(await readFile(path.join(root, 'resources/languageMaps/eva/interactionEditor/map-de.json'), 'utf8'));
const java = body => `public class Main { public static void main(String[] args) { ${body} } }`;
const square = java('Turtle.forward(100); Turtle.turnLeft(90); '.repeat(4));
const repeated = java('for (int i = 0; i < 4; i++) { Turtle.forward(100); Turtle.turnLeft(90); }');

test('embroidery introduction supports Snap palettes, recreate tasks, loop benefits and both matching tasks', async () => {
  const browser = await chromium.launch({chromiumSandbox:true,
    executablePath:process.env.CHROMIUM_PATH || chromium.executablePath()});
  try {
    const page = await browser.newPage({viewport:{width:1440,height:1000}});
    page.setDefaultTimeout(60000);
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.context().route('**/*', async route => {
      const url = new URL(route.request().url());
      if (url.origin !== origin) return route.abort();
      const file = path.resolve(root, '.' + decodeURIComponent(url.pathname) + (url.pathname.endsWith('/') ? 'index.html' : ''));
      if (!file.startsWith(root + path.sep)) return route.abort();
      try {
        let body = await readFile(file);
        if (url.pathname.endsWith('/turtlestitchsrc/gui.js')) body = Buffer.from(body.toString() + `
          (() => {
            const open = IDE_Morph.prototype.openIn;
            IDE_Morph.prototype.openIn = function(world, ...args) {
              const result = open.call(this, world, ...args);
              if (world.worldCanvas.closest('dialog')) window.embroideryIde = this;
              return result;
            };
          })();`);
        await route.fulfill({body, contentType:mime[path.extname(file)] || 'application/octet-stream'});
      } catch { await route.fulfill({status:404, body:'Not found'}); }
    });
    await routeCodeMirrorBundle(page);
    await page.goto(origin + '/homepage/embroideryWorkbook/');
    await page.locator('.section-register .login-area').nth(1).locator('button').click();
    await page.locator('.select-language-line > div:has(.flag-fill-german-red)').click();
    await page.locator('.section-block').nth(1).click();
    const body = page.locator('.workbook-body');
    await body.getByText(labels.introSquareInstruction, {exact:true}).waitFor();
    await body.getByText(labels.introRepeatInstruction, {exact:true}).waitFor();
    const interaction = id => body.locator(`.interaction-element[data-element-id="${id}"]`);

    const initialPreview = interaction('embroidery-square-commands').locator('.code-view');
    // No preview tab was clicked: startup selects Snap for the editor and matching previews.
    await initialPreview.getByRole('tab', {name:'Snap!', exact:true, selected:true}).waitFor();
    for (const language of ['Python', 'Java']) await initialPreview.getByRole('tab', {name:language, exact:true}).waitFor();
    await page.waitForFunction(() => document.querySelectorAll(
      '[data-element-id^="embroidery-tower-"] .be-program-snap-renderer__canvas').length === 6);

    for (const [index, id] of ['embroidery-square-commands', 'embroidery-square-repeat'].entries()) {
      await page.evaluate(() => { window.embroideryIde = null; });
      await interaction(id).getByRole('button', {name:editor['Editor-OpenEditor'], exact:true}).click();
      const dialog = page.locator('dialog[open]');
      await dialog.getByRole('tab', {name:'Snap!', exact:true}).click();
      await page.waitForFunction(() => window.embroideryIde?.currentSprite?.blockTemplates('Blocks')?.some(block => block?.selector === 'forward'));
      const palette = await page.evaluate(() => embroideryIde.currentSprite.blockTemplates('Blocks')
        .filter(block => block?.selector).map(block => block.selector).sort());
      assert.deepEqual(palette, ['receiveGo', 'forward', 'turnLeft', ...(index === 1 ? ['doRepeat'] : [])].sort());
      await dialog.getByRole('tab', {name:'Java', exact:true}).click();
      await dialog.getByRole('tab', {name:editor['CodeComponentEditor-ModeClass'], exact:true}).click();
      await dialog.locator('.editor-side-panel [role=tab]').first().click();
      const code = dialog.locator('.java-function-editor__class .cm-content:visible');
      async function submit(source, status) {
        await code.fill(source);
        await page.waitForFunction(expected => {
          const node = document.querySelector('dialog[open] .java-function-editor__class .cm-editor');
          return node && EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node)?.state.doc.toString() === expected;
        }, source);
        await code.blur();
        await dialog.locator('button.feedback-action--primary').first().click();
        if (status === 'correct') await dialog.locator('.feedback-score-chip.feedback-status--correct').waitFor();
        else await dialog.locator('.feedback-entry.feedback-status--incorrect').first().waitFor();
      }
      await submit(index === 0 ? repeated : square, 'incorrect');
      await submit(index === 0 ? square : repeated, 'correct');
      await page.locator('.fullscreen-close-button').click();
      await interaction(id).locator('.interaction-element-info.status-correct').waitFor();
    }
    const benefits = interaction('embroidery-repeat-benefits');
    const options = benefits.locator('.choice-interaction input');
    assert.equal(await options.count(), 4);
    for (const index of [0, 1, 3]) await options.nth(index).check();
    await benefits.locator('button.feedback-action--primary').click();
    await benefits.locator('.interaction-element-info.status-correct').waitFor();
    const recreateSolutions = [
      ['embroidery-diagonal-tower', java(
        'for (int i = 0; i < 5; i++) { for (int j = 0; j < 4; j++) { Turtle.forward(25); Turtle.turnLeft(90); } ' +
        'Turtle.penUp(); Turtle.forward(12.5); Turtle.turnLeft(90); Turtle.forward(12.5); Turtle.turnRight(90); Turtle.penDown(); }')],
      ['embroidery-square-flower', java(
        'Turtle.setheading(-45); for (int i = 0; i < 6; i++) { for (int j = 0; j < 4; j++) { ' +
        'Turtle.forward(100); Turtle.turnRight(90); } Turtle.turnRight(60); } Turtle.setheading(-90); Turtle.forward(250);')],
      ['embroidery-hexagon-tower', java(
        'Turtle.setheading(30); for (int i = 0; i < 3; i++) { for (int j = 0; j < 6; j++) { ' +
        'Turtle.forward(50); Turtle.turnLeft(60); } Turtle.penUp(); Turtle.turnLeft(60); Turtle.forward(100); ' +
        'Turtle.turnRight(60); Turtle.penDown(); }')]
    ];
    for (const [id, solution] of recreateSolutions) {
      const task = interaction(id);
      await task.getByRole('button', {name:editor['Editor-OpenEditor'], exact:true}).click();
      const dialog = page.locator('dialog[open]');
      await dialog.getByRole('tab', {name:'Java', exact:true}).click();
      await dialog.getByRole('tab', {name:editor['CodeComponentEditor-ModeClass'], exact:true}).click();
      await dialog.locator('.editor-side-panel [role=tab]').first().click();
      await dialog.locator('.java-function-editor__class .cm-content:visible').fill(solution);
      await dialog.locator('.java-function-editor__class .cm-content:visible').blur();
      await dialog.locator('button.feedback-action--primary').first().click();
      await dialog.locator('.feedback-score-chip.feedback-status--correct').waitFor();
      await page.locator('.fullscreen-close-button').click();
      await task.locator('.interaction-element-info.status-correct').waitFor();
    }

    for (const [id, expected] of [
      ['embroidery-tower-spacing', [0, 0, 1]], ['embroidery-tower-rotation', [2, 0, 1]]
    ]) {
      const matching = interaction(id);
      const left = matching.locator('.matching-item--left');
      const right = matching.locator('.matching-item--right');
      assert.equal(await left.count(), 3);
      assert.equal(await right.count(), 3);
      assert.equal(await matching.locator('.matching-drawing .turtle-gradig-panel').count(), 3);
      for (const drawing of await matching.locator('.matching-drawing').all()) {
        await drawing.locator('svg').waitFor();
        await drawing.locator('.turtle-gradig-panel[aria-busy="false"]').waitFor();
      }
      for (const [index, target] of expected.entries()) {
        await left.nth(index).click();
        await right.nth(target).click();
      }
      assert.equal(await matching.locator('.matching-line').count(), 3, `${id}: clicking each graph connects its item`);
      await matching.locator('button.feedback-action--primary').click();
      await matching.locator('.interaction-element-info.status-correct').waitFor();
      // The half-spacing distractor is not a valid match for program 5.
      if (id === 'embroidery-tower-spacing') {
        await left.nth(2).click();
        await right.nth(2).click();
        await matching.locator('button.feedback-action--primary').click();
        await left.nth(2).locator('xpath=self::*[contains(@class,"answer-part--wrong")]').waitFor();
        await left.nth(2).click();
        await right.nth(1).click();
        await matching.locator('button.feedback-action--primary').click();
        await matching.locator('.interaction-element-info.status-correct').waitFor();
      }
    }
    assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});
