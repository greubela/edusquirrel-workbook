import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png','.jpg':'image/jpeg'};

test('the jump rail lists the section\'s exercises and finds the next unfinished interaction in any section', async () => {
  const browser = await chromium.launch({chromiumSandbox:true,
    executablePath:process.env.CHROMIUM_PATH || chromium.executablePath()});
  try {
    const page = await browser.newPage({viewport:{width:1440,height:900}});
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
    await page.locator('.section-register .login-area').nth(1).locator('button').click();
    await page.locator('.select-language-line > div:has(.flag-fill-german-red)').click();
    const basic = JSON.parse(await readFile(path.join(root, 'resources/languageMaps/eva/basic/map-de.json'), 'utf8'));
    const labels = JSON.parse(await readFile(path.join(root, 'resources/languageMaps/eva/monksWorkbook/map-de.json'), 'utf8'));
    const rail = page.getByRole('navigation', {name: basic['JumpRail-Navigation']});
    const activeSection = () => page.locator('.section-block.active .section-block-description').textContent();
    // The revealed element lies in the viewport, below the sticky header.
    const revealed = async elementId => {
      const target = page.locator(`[data-element-id="${elementId}"]`).first();
      await target.waitFor();
      await page.waitForFunction(id => {
        const element = document.querySelector(`[data-element-id="${id}"]`);
        const top = element.getBoundingClientRect().top;
        return top >= document.querySelector('.workbook-header').getBoundingClientRect().bottom - 1 && top < innerHeight / 2;
      }, elementId);
    };

    // From the last section, the next unfinished interaction is the first one of the workbook.
    await page.locator('.section-block').filter({hasText: labels.finishTitle}).click();
    const next = rail.getByRole('button', {name: basic['JumpRail-ToNextOpen']});
    await next.click();
    const firstSection = await activeSection();
    assert.notEqual(firstSection, labels.finishTitle);
    const firstOpen = await page.locator('.workbook-jump-target').getAttribute('data-element-id');
    assert.ok(firstOpen, 'the revealed interaction is highlighted');
    await revealed(firstOpen);

    // The list holds the current section's exercise containers; choosing one reveals it and closes the list.
    const toggle = rail.getByRole('button', {name: basic['JumpRail-ToExercise']});
    await toggle.click();
    const menu = rail.getByRole('menu');
    const items = menu.getByRole('menuitem');
    const containerIds = await page.locator('.workbook-body .container-exercise').evaluateAll(nodes => nodes.map(node => node.dataset.elementId));
    assert.equal(await items.count(), containerIds.length);
    assert.ok(containerIds.length > 1, 'the section has several exercises');
    await items.last().click();
    assert.equal(await toggle.getAttribute('aria-expanded'), 'false');
    await revealed(containerIds.at(-1));

    // Escape and outside clicks close the list.
    await toggle.click();
    await menu.waitFor();
    await page.keyboard.press('Escape');
    await menu.waitFor({state: 'hidden'});
    await toggle.click();
    await page.locator('.workbook-title-line').click();
    await menu.waitFor({state: 'hidden'});
    assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});
