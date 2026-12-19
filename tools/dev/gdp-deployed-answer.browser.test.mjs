import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import {readFile} from 'node:fs/promises';
import assert from 'node:assert/strict';
import path from 'node:path';
import test, {after, before} from 'node:test';
import {chromium} from 'playwright';
import {chooseHumanLanguage, chooseSection} from './workbook-navigation.mjs';
import {siteFile} from './site-files.mjs';

// A Monks session file written by the version deployed for the GdP course holds its answers unconverted (pseudo states):
// Eva asks before converting one, and only «Convert» converts it. What the browser adds to EvaStateDialogsSpec (the
// dialogs' choices) and GdpDeployedSessionSpec (reading the file) is the whole flow from uploading the real sample file.
// The tests share one page and run in order.
const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};
const sessionFile = path.join(root, 'modules/core/shared/src/test/resources/gdp-deployed/samples/SessionData-MonksWorkbook.json');

let browser, page;
const errors = [];
const openEditor = () => page.locator('.workbook-body').getByRole('button', {name:/Editor.*öffnen|Open editor|^Bearbeiten$|^Edit$/i}).first().click();
const dialog = () => page.locator('dialog[open] .eva-state-dialog');
/** Waits until the conversion dialog offers Convert, once the conversion is analysed. */
const convertOffered = async () => {
  await dialog().waitFor();
  await page.waitForFunction(() => document.querySelector('dialog[open] .eva-state-dialog__convert')?.disabled === false);
};

before(async () => {
  browser = await chromium.launch({chromiumSandbox:true, executablePath:process.env.CHROMIUM_PATH || chromium.executablePath()});
  page = await browser.newPage({viewport:{width:1440,height:1000}});
  page.setDefaultTimeout(60000);
  page.on('pageerror', error => errors.push(error.message));
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin !== origin) return route.abort();
    const file = siteFile(root, decodeURIComponent(url.pathname).slice(1)) ?? path.join(root, 'missing');
    if (!file.startsWith(root + path.sep)) return route.abort();
    try { await route.fulfill({body:await readFile(file),contentType:mime[path.extname(file)] || 'application/octet-stream'}); }
    catch { await route.fulfill({status:404,body:'Not found'}); }
  });
  await routeCodeMirrorBundle(page);
  await page.goto(origin + '/homepage/workbook/monks/');
  await page.locator('.container-login').waitFor();
});
after(() => browser?.close());

test('an uploaded deployed session opens its editor answer with the conversion dialog', async () => {
  // Its user signed in online; without a backend here, the copy continues as a local account (its answers unchanged).
  const session = JSON.parse(await readFile(sessionFile, 'utf8'));
  session.userConfig = null;
  await page.locator('.container-login input[type=file]').setInputFiles({name:'SessionData-MonksWorkbook.json', mimeType:'application/json',
    buffer:Buffer.from(JSON.stringify(session))});
  await page.locator('.container-login').waitFor({state:'detached'});
  await chooseHumanLanguage(page, 'German');
  // The editor section, whose first task holds a deployed answer.
  await chooseSection(page, sections => sections.nth(3));
  await openEditor();
  await convertOffered();
});

test('closing and reopening the editor does not convert the answer: the dialog asks again', async () => {
  await page.locator('.fullscreen-close-button').click();
  await openEditor();
  await convertOffered();
});

test('Convert converts the block program\'s tree to Java, whose editor opens at its main method', async () => {
  await page.locator('dialog[open] .eva-state-dialog__convert').click();
  await dialog().waitFor({state:'detached'});
  await page.waitForFunction(() => document.querySelector('.eva-editor [role=tab][aria-label="Java"]')?.getAttribute('aria-selected') === 'true');
  await page.waitForFunction(() => document.querySelector('.eva-editor .structure-editor__workspace-heading h3')?.textContent === 'class Main');
  // Focused on main: its lines alone are not faint.
  await page.waitForFunction(() => [...document.querySelectorAll('.eva-editor .cm-line:not(.cm-edusquirrel-unfocused)')]
    .some(line => line.textContent.includes('void main(')));
  assert.deepEqual(errors, []);
});
