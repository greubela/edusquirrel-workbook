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
const prefix = '/edusquirrel-workbook/';
const mime = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css',
  '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png'};

// What multi-module editing needs a real browser for: the native CodeMirror view of a module and one real click on
// the diagram, which also takes focus from that view. What a click opens, where an added class goes and that nothing
// asks to merge the modules is tested in sbt: MultiModuleEditorSpec. The tests share one page and run in order.

let browser, page, editor, uml, dialog, main;
const errors = [];
// The shown text, once the native editor is mounted.
const text = async () => (await page.waitForFunction(() => {
  const node = document.querySelector('dialog[open] .eva-editor .cm-editor');
  return node && EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node)?.state.doc.toString();
})).jsonValue();
const openUml = () => editor.getByRole('tab', {name: 'Diagram', exact: true}).click();
const member = (box, label) => uml.locator(`.uml-class[data-uml-class="${box}"] .uml-entry`).filter({hasText: label}).first();
const header = box => uml.locator(`.uml-class[data-uml-class="${box}"] .uml-class__header .uml-entry`);
// After one click, without another: the editor's heading names what it shows.
const opens = title => page.waitForFunction(title => document.querySelector('dialog[open] .structure-editor__workspace-heading h3')
  ?.textContent === title, title, {timeout: 10000});

before(async () => {
  browser = await chromium.launch({chromiumSandbox: true, executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()});
  page = await browser.newPage({viewport: {width: 1440, height: 1000}, colorScheme: 'light'});
  page.setDefaultTimeout(60000);
  page.on('pageerror', error => errors.push(error.message));
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin !== origin || !url.pathname.startsWith(prefix)) return route.abort();
    const relative = decodeURIComponent(url.pathname.slice(prefix.length));
    if (relative.split('/').includes('..')) return route.abort();
    const file = siteFile(root, relative) ?? path.join(root, 'missing');
    try { await route.fulfill({body: await readFile(file), contentType: mime[path.extname(file)] || 'application/octet-stream'}); }
    catch { await route.fulfill({status: 404, body: 'Not found'}); }
  });
  await routeCodeMirrorBundle(page);
  await page.goto(origin + prefix + 'homepage/workbook/design/');
  await page.locator('.section-register .login-area').nth(1).locator('button').click();
  await chooseSection(page, sections => sections.first());
  await chooseHumanLanguage(page, 'English');
  await page.getByRole('button', {name: /Editor.*öffnen|Open editor|^Bearbeiten$|^Edit$/i}).last().click();
  editor = page.locator('dialog[open] .eva-editor');
  uml = editor.locator('.structure-editor__uml');
  dialog = page.locator('dialog.structure-editor__dialog[open]');
  await editor.locator('.cm-content').waitFor();
  await page.waitForFunction(() => !!globalThis.EduSquirrelCodeMirrorLibraries?.EditorView);
  // The diagram's adding buttons are a setting.
  const panel = page.locator('dialog[open] .editor-side-panel');
  await panel.getByRole('tab', {name: 'Settings', exact: true}).click();
  await panel.locator('input[name="structure-buttons"]').first().check();
});
after(async () => {
  await browser?.close();
});

test('a class added in UML Mode is shown alone in the native editor and takes edits', async () => {
  await openUml();
  await uml.getByRole('button', {name: 'Add class', exact: true}).click();
  await dialog.getByLabel('Class name').fill('Helper');
  await dialog.getByRole('button', {name: 'Add class', exact: true}).click();
  await dialog.waitFor({state: 'detached'});
  await opens('class Helper');
  assert.equal((await text()).trim(), 'class Helper {\n}');
  await page.evaluate(() => {
    const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .eva-editor .cm-editor'));
    view.dispatch({changes: {from: 0, to: view.state.doc.length,
      insert: 'class Helper {\n    int size = 3;\n\n    static int twice(int x) {\n        return 2 * x;\n    }\n}'}});
  });
  // The diagram shows the edited class once it is committed.
  await openUml();
  await member('Helper', 'twice').waitFor();
  main = await uml.locator('.uml-class').evaluateAll(nodes => nodes.map(node => node.getAttribute('data-uml-class'))
    .find(name => name !== 'Helper' && name !== 'Turtle'));
});

test("one click on another module's class or function opens it", async () => {
  await header(main).click();
  await opens(`class ${main}`);
  assert(!(await text()).includes('class Helper'), 'the class editor shows its own module');
  await openUml();
  await member('Helper', 'twice').click();
  await opens('class Helper');
  // Focused on twice: its lines alone are not faint.
  await page.waitForFunction(() => [...document.querySelectorAll('dialog[open] .eva-editor .cm-line:not(.cm-edusquirrel-unfocused)')]
    .some(line => line.textContent.includes('twice(')), null, {timeout: 10000});
  assert.match(await text(), /return 2 \* x;/);
  await openUml();
  await header(main).click();
  await opens(`class ${main}`);
});

test("one click on another module's attribute opens its dialog", async () => {
  await openUml();
  await member('Helper', 'size').click();
  await dialog.waitFor({timeout: 10000});
  assert.equal(await dialog.getByLabel('Attribute name').inputValue(), 'size');
  await dialog.getByRole('button', {name: 'Cancel', exact: true}).click();
  await dialog.waitFor({state: 'detached'});
  assert.deepEqual(errors, []);
});
