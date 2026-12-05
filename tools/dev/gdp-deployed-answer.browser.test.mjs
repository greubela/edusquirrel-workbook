import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

// A Monks session file written by the version deployed for the GdP course holds its answers unconverted (pseudo states):
// Eva asks before converting one, and only «Convert» converts it (EvaStateDialogsSpec covers the dialogs' choices).
const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};
const sessionFile = path.join(root, 'modules/core/shared/src/test/resources/gdp-deployed/samples/SessionData-MonksWorkbook.json');

test('a deployed Monks answer opens with the conversion dialog and converts only on Convert', async () => {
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
      try { await route.fulfill({body:await readFile(file),contentType:mime[path.extname(file)] || 'application/octet-stream'}); }
      catch { await route.fulfill({status:404,body:'Not found'}); }
    });
    await routeCodeMirrorBundle(page);
    await page.goto(origin + '/homepage/monksWorkbook/');
    await page.locator('.container-login').waitFor();
    // Its user signed in online; without a backend here, the copy continues as a local account (its answers unchanged).
    const session = JSON.parse(await readFile(sessionFile, 'utf8'));
    session.userConfig = null;
    await page.locator('.container-login input[type=file]').setInputFiles({name:'SessionData-MonksWorkbook.json', mimeType:'application/json',
      buffer:Buffer.from(JSON.stringify(session))});
    await page.locator('.container-login').waitFor({state:'detached'});
    await page.locator('.select-language-line > div:has(.flag-fill-german-red)').click();
    // The editor section, whose first task holds a deployed answer.
    await page.locator('.section-block').nth(3).click();
    await page.locator('.workbook-body').getByRole('button', {name:/Editor.*öffnen|Open editor/i}).first().click();

    const dialog = page.locator('dialog[open] .eva-state-dialog');
    await dialog.waitFor();
    assert.equal(await dialog.getAttribute('role'), 'alertdialog');
    const convert = dialog.locator('.eva-state-dialog__convert');
    await page.waitForFunction(() => document.querySelector('dialog[open] .eva-state-dialog__convert')?.disabled === false);
    // Closing and reopening the editor does not convert it: the dialog asks again.
    await page.locator('.fullscreen-close-button').click();
    await page.locator('.workbook-body').getByRole('button', {name:/Editor.*öffnen|Open editor/i}).first().click();
    await dialog.waitFor();
    await page.waitForFunction(() => document.querySelector('dialog[open] .eva-state-dialog__convert')?.disabled === false);
    await convert.click();
    await dialog.waitFor({state:'detached'});
    // The converted answer keeps its own language although the workbook's is Java: the Java tab stays disabled until
    // the converted answer is analysed, then a click converts it (setting the unchanged workbook language converted nothing).
    const java = page.locator('.eva-editor [role=tab][aria-label="Java"]');
    assert.equal(await java.getAttribute('aria-selected'), 'false');
    await page.waitForFunction(() => document.querySelector('.eva-editor [role=tab][aria-label="Java"]')?.getAttribute('aria-disabled') === 'false');
    await java.click();
    await page.waitForFunction(() => document.querySelector('.eva-editor [role=tab][aria-label="Java"]')?.getAttribute('aria-selected') === 'true');
    assert.deepEqual(errors, []);
  } finally {
    await browser.close();
  }
});
