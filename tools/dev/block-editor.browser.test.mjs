import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {after, before, test} from 'node:test';
import {chromium} from 'playwright';
import {chooseHumanLanguage, chooseSection} from './workbook-navigation.mjs';
import {siteFile} from './site-files.mjs';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};

// What the block editor needs a real browser for: dragging with real pointer events at the drawn positions. Its logic
// is tested in sbt: BlockProgramEditorSpec (picking, dropping, the value popup, variables, the central answer) and
// BeProgramEditingSpec (typed values, computed operators, repeat counts).
// The tests share one page and run in order.

/** Drags with real pointer events from the centre of one element to the centre of another. */
async function drag(page, from, to) {
  // The library scrolls: its later entries are dragged once scrolled into view, as a learner would.
  await from.scrollIntoViewIfNeeded();
  const start = await from.boundingBox();
  const end = await to.boundingBox();
  await page.mouse.move(start.x + start.width / 2, start.y + start.height / 2);
  await page.mouse.down();
  await page.mouse.move(start.x + start.width / 2 + 10, start.y + start.height / 2 + 10, {steps: 3});
  await page.mouse.move(end.x + end.width / 2, end.y + end.height / 2, {steps: 8});
  await page.mouse.up();
}

let browser, page, dialog, editor, statements, slots, popup, input, initial;
const errors = [];
const statementCount = count => page.waitForFunction(count =>
  document.querySelectorAll('dialog[open] .block-editor__drawing [data-block-role=statement]').length === count, count);
const template = text => editor.locator('.block-editor__template', text ? {hasText:text} : {}).first();

before(async () => {
  browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH || chromium.executablePath(), chromiumSandbox:true});
  page = await browser.newPage({viewport:{width:1440, height:1000}});
  page.setDefaultTimeout(60000);
  page.on('pageerror', error => errors.push(error.message));
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin !== origin) return route.abort();
    const file = siteFile(root, decodeURIComponent(url.pathname).slice(1)) ?? path.join(root, 'missing');
    if (!file.startsWith(root + path.sep)) return route.abort();
    try { await route.fulfill({body:await readFile(file), contentType:mime[path.extname(file)] || 'application/octet-stream'}); }
    catch { await route.fulfill({status:404, body:'Not found'}); }
  });
  await routeCodeMirrorBundle(page);
  await page.goto(origin + '/homepage/workbook/design/');
  await chooseHumanLanguage(page, 'English');
  await page.locator('.section-register .login-area').nth(1).locator('button').click();
  await chooseSection(page, sections => sections.first());
  await page.getByRole('button', {name:/Editor.*öffnen|Open editor|^Bearbeiten$|^Edit$/i}).first().click();
  dialog = page.locator('dialog[open]');
  const blocksTab = dialog.getByRole('tab', {name:'Blocks'});
  await blocksTab.waitFor();
  if (await blocksTab.getAttribute('aria-selected') !== 'true') await blocksTab.click();
  editor = dialog.locator('.block-editor');
  statements = editor.locator('.block-editor__drawing [data-block-role=statement]');
  slots = editor.locator('.block-editor__drawing [data-block-role=slot]');
  popup = editor.locator('.block-editor__popup');
  input = popup.locator('input');
  await editor.locator('.block-editor__drawing').waitFor();
  initial = await statements.count();
});
after(async () => {
  await browser?.close();
});

test('a template dragged onto a slot is inserted', async () => {
  await drag(page, template(), slots.first());
  await statementCount(initial + 1);
});

test('a program block dragged onto the library is removed', async () => {
  await drag(page, statements.first(), editor.locator('.block-editor__library'));
  await statementCount(initial);
});

test('a loop dragged to the end takes a command dragged into its body', async () => {
  await drag(page, template('times'), slots.last());
  await statementCount(initial + 1);
  const loopBody = slots.nth(await slots.count() - 2);
  const start = await template().boundingBox();
  const end = await loopBody.boundingBox();
  await page.mouse.move(start.x + start.width / 2, start.y + start.height / 2);
  await page.mouse.down();
  await page.mouse.move(end.x + end.width / 2, end.y + end.height / 2, {steps:10});
  await page.mouse.up();
  // The body's command is the last one drawn with the template's default distance.
  await editor.locator('.block-editor__drawing [data-block-role=value]', {hasText:/^100$/}).last().click();
  await input.fill('37');
  await popup.locator('.block-editor__popup-apply').click();
  await popup.waitFor({state:'detached'});
});

test('a dropped new variable asks for its name and type', async () => {
  await drag(page, template('new variable'), slots.first());
  await editor.locator('.block-editor__variable-name').fill('steps');
  await editor.locator('.block-editor__variable-type').selectOption('decimal');
  await editor.locator('.block-editor__variable-popup .block-editor__popup-apply').click();
  await editor.locator('.block-editor__drawing [data-block-role=target]', {hasText:'steps'}).waitFor();
  assert.deepEqual(errors, []);
});
