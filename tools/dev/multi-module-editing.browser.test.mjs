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

test('a class added in UML Mode is a module of its own; one click opens a class, function or attribute of another module', async () => {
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
    // The shown text, once the native editor is mounted.
    const text = async () => (await page.waitForFunction(() => {
      const node = document.querySelector('dialog[open] .eva-editor .cm-editor');
      return node && EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node)?.state.doc.toString();
    })).jsonValue();

    const uml = editor.locator('.java-function-editor__uml');
    const openUml = () => editor.getByRole('tab', {name: 'UML', exact: true}).click();
    const heading = editor.locator('.java-function-editor__workspace-heading h3');
    const tabs = await editor.locator('[role=tab]').evaluateAll(found => found.map(tab => tab.textContent.trim()));
    assert(['Function', 'Class', 'UML'].every(mode => tabs.includes(mode)) && !tabs.includes('Program'), tabs.join());

    // The diagram's adding buttons are a setting.
    await panel.getByRole('tab', {name: 'Settings', exact: true}).click();
    await panel.locator('input[name="structure-buttons"]').first().check();
    await openUml();
    await uml.getByRole('button', {name: 'Add class', exact: true}).click();
    const dialog = page.locator('dialog.java-function-editor__dialog[open]');
    await dialog.getByLabel('Class name').fill('Helper');
    await dialog.getByRole('button', {name: 'Add class', exact: true}).click();
    await dialog.waitFor({state: 'detached'});
    // The new class is shown in its own module.
    await heading.filter({hasText: 'class Helper'}).waitFor();
    assert.equal((await text()).trim(), 'class Helper {\n}');
    await page.evaluate(() => {
      const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .eva-editor .cm-editor'));
      view.dispatch({changes: {from: 0, to: view.state.doc.length,
        insert: 'class Helper {\n    int size = 3;\n\n    static int twice(int x) {\n        return 2 * x;\n    }\n}'}});
    });
    await page.waitForFunction(() => document.querySelector('dialog[open] button.eva-editor__commit')?.textContent === 'No unsaved changes');

    // The diagram shows both modules' classes; one click on an entry of the other module opens it.
    const member = (box, label) => uml.locator(`.uml-class[data-uml-class="${box}"] .uml-entry`).filter({hasText: label}).first();
    const header = box => uml.locator(`.uml-class[data-uml-class="${box}"] .uml-class__header .uml-entry`);
    // After one click, without another: the editor shows `title`.
    const opens = title => page.waitForFunction(title => document.querySelector('dialog[open] .java-function-editor__workspace-heading h3')
      ?.textContent === title, title, {timeout: 10000});
    await openUml();
    await member('Helper', 'twice').waitFor();
    const main = await uml.locator('.uml-class').evaluateAll(nodes => nodes.map(node => node.getAttribute('data-uml-class'))
      .find(name => name !== 'Helper' && name !== 'Turtle'));
    await header(main).click();
    await opens(`class ${main}`);
    assert(!(await text()).includes('class Helper'), 'the class editor shows its own module');
    await openUml();
    await member('Helper', 'twice').click();
    await opens('Helper.twice');
    assert.match(await text(), /return 2 \* x;/);
    await openUml();
    await header(main).click();
    await opens(`class ${main}`);
    await openUml();
    await member('Helper', 'size').click();
    await dialog.waitFor({timeout: 10000});
    assert.equal(await dialog.locator('.java-function-editor__dialog-title').textContent(), 'Edit attribute',
      'one click opens the attribute dialog of another module');
    assert.equal(await dialog.getByLabel('Attribute name').inputValue(), 'size');
    await dialog.getByRole('button', {name: 'Cancel', exact: true}).click();
    await dialog.waitFor({state: 'detached'});
    assert.equal(await editor.locator('.eva-state-dialog').count(), 0, 'no dialog asks to merge the modules');
    assert.deepEqual(errors, []);
  } finally {
    await browser.close();
  }
});
