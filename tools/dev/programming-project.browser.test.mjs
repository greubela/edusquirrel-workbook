import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';
import {chooseHumanLanguage, chooseProgrammingLanguage, chooseSection} from './workbook-navigation.mjs';
import {siteFile} from './site-files.mjs';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};

test('provided embroidery projects open read-only, calculate their output and retain the original XML download', async () => {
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
      const file = siteFile(root, decodeURIComponent(url.pathname).slice(1)) ?? path.join(root, 'missing');
      if (!file.startsWith(root + path.sep)) return route.abort();
      try { await route.fulfill({body:await readFile(file), contentType:mime[path.extname(file)] || 'application/octet-stream'}); }
      catch { await route.fulfill({status:404, body:'Not found'}); }
    });
    await routeCodeMirrorBundle(page);
    await page.goto(origin + '/homepage/workbook/embroidery-preview/');
    await page.locator('.section-register .login-area').nth(1).locator('button').click();
    await chooseHumanLanguage(page, 'English');
    // Provided TurtleStitch projects are only in the chapter on stitching, the one before the last.
    await chooseSection(page, sections => sections.nth(-2));
    // The viewer shows the project in the workbook's programming language, chosen in its navigation.
    await chooseProgrammingLanguage(page, 'Python');
    const project = page.locator('.workbook-body .interaction-element[data-element-id*="-exploreProject-"]').first();
    await project.getByRole('button', {name:/Editor.*öffnen|Open editor|^Bearbeiten$|^Edit$/i}).click();
    const viewer = page.locator('dialog[open] [data-read-only="true"]');
    await viewer.waitFor();
    const code = viewer.locator('.cm-content');
    await code.getByText('forward', {exact:false}).first().waitFor();
    assert.equal(await code.getAttribute('contenteditable'), 'false');
    assert.equal(await viewer.locator('textarea:not([readonly])').count(), 0);
    await viewer.locator('.static-turtle-drawing svg').waitFor();
    const source = await code.innerText();
    await code.press('End');
    await page.keyboard.type('THIS_MUST_NOT_CHANGE_THE_PROJECT');
    assert.equal(await code.innerText(), source);
    await page.locator('.fullscreen-close-button').click();
    const downloaded = page.waitForEvent('download');
    await project.getByRole('button', {name:'Download Shown Project',exact:true}).click();
    const download = await downloaded;
    assert.deepEqual(await readFile(await download.path()), await readFile(path.join(root,
      'resources/workbookresources/embroidery/existingProjects/simple_forward.xml')));
    assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});
