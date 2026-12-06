import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {after, before, test} from 'node:test';
import {chromium} from 'playwright';

// What code views need a real browser for: the page-wide flow of the shared programming language between views and
// the editor, the native read-only CodeMirror display, and the page's scroll position while Snap! previews are drawn.
// Which code a view shows is tested in sbt: CodeViewSpec (offered and chosen languages, authored code),
// LanguageMapSpec (code per human and programming language) and LanguageMapContentViewSpec.
// The tests share one page and run in order.

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};

let browser, page;
const errors = [];
const human = flag => page.locator(`.select-language-line > div:has(.flag-fill-${flag})`);
const tab = (scope, name) => scope.getByRole('tab', {name, exact:true});
const selectedTab = scope => scope.locator('[role=tab][aria-selected=true]').textContent();
// The last turtle preview of the first block, further down the page.
const later = () => page.locator('.workbook-body .code-view').filter({has:tab(page, 'Snap!')}).last();

before(async () => {
  browser = await chromium.launch({chromiumSandbox:true, executablePath:process.env.CHROMIUM_PATH || chromium.executablePath()});
  page = await browser.newPage({viewport:{width:1440,height:1000}});
  page.setDefaultTimeout(60000);
  page.on('pageerror', error => errors.push(error.message));
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin !== origin) return route.abort();
    const file = path.resolve(root, '.' + decodeURIComponent(url.pathname) + (url.pathname.endsWith('/') ? 'index.html' : ''));
    if (!file.startsWith(root + path.sep)) return route.abort();
    try {await route.fulfill({body:await readFile(file), contentType:mime[path.extname(file)] || 'application/octet-stream'});}
    catch {await route.fulfill({status:404, body:'Not found'});}
  });
  await routeCodeMirrorBundle(page);
  await page.goto(origin + '/homepage/workbookDesign/');
  await page.locator('.section-register .login-area').nth(1).locator('button').click();
});
after(async () => {
  await browser?.close();
});

test('authored code is shown read-only, in the chosen programming and the display language', async () => {
  await human('british-blue').evaluate(flag => flag.click());
  await page.locator('.section-block', {hasText:'Code in several programming languages'}).click();
  const display = page.locator('.workbook-body .code-view');
  const code = display.locator('.cm-content');
  await tab(display, 'Python').click();
  await code.getByText('def shift_character(char, shift):').waitFor();
  assert.equal(await code.getAttribute('contenteditable'), 'false', 'authored code cannot be edited');
  await tab(display, 'JavaScript').click();
  await code.getByText('function shiftCharacter(char, shift) {').waitFor();
  await human('german-red').click();
  await tab(display, 'Python').click();
  await code.getByText('# Verschiebt einen Großbuchstaben um shift Stellen im Alphabet.').waitFor();
  await tab(display, 'Java').click();
  await code.getByText('public class Caesar {').waitFor();
});

test('the programming language chosen in one view is shared with the views of other blocks', async () => {
  await page.locator('.section-block').first().click();
  const preview = page.locator('.workbook-body .code-view').first();
  await preview.locator('.code-mirror-display').waitFor();
  assert.equal(await selectedTab(preview), 'Java');
  await tab(preview, 'Snap!').click();
  await preview.locator('.be-program-snap-renderer').waitFor();
  await later().locator('.be-program-snap-renderer__canvas').waitFor();
});

test("switching a preview further down to blocks, and focusing Morphic's keyboard, keep the page in place", async () => {
  // Safari and Firefox autofocus Morphic's keyboard textarea when a clicked tab keeps no focus; Morphic parked it
  // where the first block preview was drawn.
  const settled = async () => {
    for (let previous = -1, height; (height = await page.evaluate(() => document.documentElement.scrollHeight)) !== previous;
      previous = height) await page.waitForTimeout(400);
  };
  await tab(later(), 'Python').click();
  await later().locator('.code-mirror-display').waitFor();
  await settled();
  await later().evaluate(view => view.scrollIntoView({block:'end'}));
  const scrolled = await page.evaluate(() => window.scrollY);
  assert.ok(scrolled > 200, 'the last preview lies further down the page');
  await tab(later(), 'Snap!').click();
  await later().locator('.be-program-snap-renderer__canvas').waitFor();
  await settled();
  assert.equal(await page.evaluate(() => window.scrollY), scrolled, 'switching to blocks keeps the page in place');
  await page.evaluate(() => { document.activeElement?.blur(); document.getElementById('morphic_keyboard').focus(); });
  assert.equal(await page.evaluate(() => window.scrollY), scrolled, "focusing Morphic's keyboard keeps the page in place");
});

test("the editor opens in the shared language, and its tabs change the page's views", async () => {
  await page.locator('.workbook-body').getByRole('button', {name:/Editor.*öffnen|Open editor/i}).first().click();
  const editor = page.locator('dialog[open]');
  await page.waitForFunction(() => document.querySelector('dialog[open] [role=tab][aria-selected=true]')?.textContent === 'Snap!');
  await tab(editor, 'Python').click();
  await page.waitForFunction(() => document.querySelector('dialog[open] [role=tab][aria-selected=true]')?.textContent === 'Python');
  await page.waitForFunction(() => document.querySelector('.workbook-body .code-view [role=tab][aria-selected=true]')?.textContent === 'Python');
  assert.deepEqual(errors, []);
});
