import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const prefix = '/edusquirrel-workbook/';
const mime = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css',
  '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png'};

test('a class added in the diagram is a module of its own; the full source asks before merging the modules', async () => {
  const browser = await chromium.launch({chromiumSandbox: true, executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()});
  try {
    const page = await browser.newPage({viewport: {width: 1440, height: 1000}, colorScheme: 'light'});
    page.setDefaultTimeout(60000);
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.route('**/*', async route => {
      const url = new URL(route.request().url());
      if (url.origin !== origin || !url.pathname.startsWith(prefix)) return route.abort();
      const relative = decodeURIComponent(url.pathname.slice(prefix.length));
      if (relative.split('/').includes('..')) return route.abort();
      const file = path.resolve(root, relative + (relative.endsWith('/') ? 'index.html' : ''));
      try { await route.fulfill({body: await readFile(file), contentType: mime[path.extname(file)] || 'application/octet-stream'}); }
      catch { await route.fulfill({status: 404, body: 'Not found'}); }
    });
    await routeCodeMirrorBundle(page);
    await page.goto(origin + prefix + 'homepage/workbookDesign/');
    await page.locator('.section-register .login-area').nth(1).locator('button').click();
    await page.locator('.section-block').first().click();
    await page.locator('.select-language-line > div:has(.flag-fill-british-blue)').click();
    await page.getByRole('button', {name: /Editor.*öffnen|Open editor/i}).last().click();
    const editor = page.locator('dialog[open] .eva-editor');
    const panel = page.locator('dialog[open] .editor-side-panel');
    await editor.locator('.cm-content').waitFor();
    await page.waitForFunction(() => !!globalThis.EduSquirrelCodeMirrorLibraries?.EditorView);
    const text = () => page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .eva-editor .cm-editor')).state.doc.toString());

    // The diagram's adding buttons are a setting.
    await panel.getByRole('tab', {name: 'Settings', exact: true}).click();
    await panel.locator('input[name="structure-buttons"]').first().check();
    await panel.getByRole('tab', {name: 'Class diagram', exact: true}).click();
    await panel.getByRole('button', {name: 'Add class', exact: true}).click();
    const dialog = page.locator('dialog.java-function-editor__dialog[open]');
    await dialog.getByLabel('Class name').fill('Helper');
    await dialog.getByRole('button', {name: 'Add class', exact: true}).click();
    await dialog.waitFor({state: 'detached'});
    // The new class is shown in its own module, the diagram showing both modules' classes.
    await page.locator('dialog[open] .java-function-editor__workspace-heading h3', {hasText: 'class Helper'}).waitFor();
    assert.equal((await text()).trim(), 'class Helper {\n}');
    await page.waitForFunction(() => [...document.querySelectorAll('dialog[open] .editor-side-panel .uml-class')]
      .map(node => node.getAttribute('data-uml-class')).includes('Helper'));

    await editor.getByRole('tab', {name: 'Program', exact: true}).click();
    const question = editor.locator('.eva-state-dialog');
    await question.locator('.eva-state-dialog__title', {hasText: 'Several modules'}).waitFor();
    const merge = question.getByRole('button', {name: 'Merge and display', exact: true});
    await page.waitForFunction(() => [...document.querySelectorAll('dialog[open] .eva-state-dialog button')]
      .some(button => button.textContent === 'Merge and display' && !button.disabled));
    await merge.click();
    await question.waitFor({state: 'detached'});
    await editor.locator('.cm-content').waitFor();
    const merged = await text();
    assert(merged.includes('class Helper') && merged.includes('public static void main'), merged);
    assert.deepEqual(errors, []);
  } finally {
    await browser.close();
  }
});
