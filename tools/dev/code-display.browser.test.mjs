import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {after, before, test} from 'node:test';
import {chromium} from 'playwright';

// What code views need a real browser for: the page's scroll position while Snap! previews are drawn. Which code a
// view shows is tested in sbt: CodeViewSpec (offered and chosen languages, authored code), LanguageMapSpec (code per
// human and programming language) and LanguageMapContentViewSpec.

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};

let browser, page;
const errors = [];
const human = flag => page.locator(`.select-language-line > div:has(.flag-fill-${flag})`);
const tab = (scope, name) => scope.getByRole('tab', {name, exact:true});
// The last turtle preview of the first block, further down the page: an exercise's program, not the program of a
// find-line exercise, whose statements are chosen by clicking.
const later = () => page.locator('.workbook-body .code-view:not(.find-line-program .code-view)').filter({has:tab(page, 'Snap!')}).last();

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

test("switching a preview further down to blocks, and focusing Morphic's keyboard, keep the page in place", async () => {
  // Safari and Firefox autofocus Morphic's keyboard textarea when a clicked tab keeps no focus; Morphic parked it
  // where the first block preview was drawn.
  const settled = async () => {
    for (let previous = -1, height; (height = await page.evaluate(() => document.documentElement.scrollHeight)) !== previous;
      previous = height) await page.waitForTimeout(400);
  };
  await human('british-blue').evaluate(flag => flag.click());
  await page.locator('.section-block').first().click();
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
  assert.deepEqual(errors, []);
});
