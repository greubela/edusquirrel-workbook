import {installCodeMirrorModules} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};

test('code follows the workbook programming language, per human language, read-only and highlighted', async () => {
  const browser = await chromium.launch({chromiumSandbox:true, executablePath:process.env.CHROMIUM_PATH || chromium.executablePath()});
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
      try {await route.fulfill({body:await readFile(file), contentType:mime[path.extname(file)] || 'application/octet-stream'});}
      catch {await route.fulfill({status:404, body:'Not found'});}
    });
    await installCodeMirrorModules(page);
    await page.goto(origin + '/homepage/workbookDesign/');
    await page.locator('.section-register .login-area').nth(1).locator('button').click();

    const programming = name => page.locator('.select-programming-language-line').getByRole('button', {name, exact:true});
    const human = flag => page.locator(`.select-language-line > div:has(.flag-fill-${flag})`);
    assert.deepEqual(await page.locator('.select-programming-language-line button').allTextContents(), ['Snap', 'Python', 'Java', 'JavaScript']);
    assert.equal(await programming('Snap').getAttribute('aria-pressed'), 'true', 'the test workbook opens with its default');

    await human('british-blue').evaluate(flag => flag.click());
    await page.locator('.section-block', {hasText:'Code in several programming languages'}).click();
    const display = page.locator('.code-display');
    const code = display.locator('.cm-content');
    const shown = () => display.locator('.code-view__language').textContent();
    await code.getByText('def shift_character(char, shift):').waitFor();
    assert.equal(await shown(), 'Python', 'code without a Snap! version falls back to Python');
    assert.equal(await code.getAttribute('contenteditable'), 'false', 'authored code cannot be edited');

    await programming('JavaScript').click();
    await code.getByText('function shiftCharacter(char, shift) {').waitFor();
    assert.equal(await shown(), 'JavaScript');
    assert.ok(await code.locator('span[class]').count() > 0, 'JavaScript is highlighted');

    await human('german-red').click();
    await programming('Python').click();
    await code.getByText('# Verschiebt einen Großbuchstaben um shift Stellen im Alphabet.').waitFor();
    await programming('Java').click();
    await code.getByText('public class Caesar {').waitFor();
    await programming('Snap').click();

    await page.locator('.section-block').first().click();
    const preview = page.locator('.workbook-body .code-view').first();
    await preview.locator('.be-program-snap-renderer').waitFor();
    await programming('Java').click();
    await preview.locator('.code-mirror-display').waitFor();
    assert.equal(await preview.locator('.code-view__language').textContent(), 'Java');
    assert.deepEqual(errors, []);
  } finally {await browser.close();}
});
