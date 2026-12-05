import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {mkdir, readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const prefix = '/edusquirrel-workbook/';
const mime = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css',
  '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png'};

// IMPORT_DIALOG_SCREENSHOT=<file> also saves the dialog showing a detected Python import.
test('pasted Python and uploaded .java and .jsh files are imported into a Java exercise', async () => {
  const browser = await chromium.launch({chromiumSandbox: true,
    executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()});
  try {
    const page = await browser.newPage({viewport: {width: 1440, height: 1000}, colorScheme: 'light', deviceScaleFactor: 2});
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
    await editor.locator('.cm-content').waitFor();
    await page.waitForFunction(() => !!globalThis.EduSquirrelCodeMirrorLibraries?.EditorView);
    // The shown text, once the native editor is mounted (a mode switch mounts a new one).
    const source = async () => (await page.waitForFunction(() => {
      const node = document.querySelector('dialog[open] .eva-editor .cm-editor');
      const view = node && EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node);
      return view && {text: view.state.doc.toString()};
    })).jsonValue().then(found => found.text);
    /** Waits until the shown text holds `part`. */
    const shows = part => page.waitForFunction(part => {
      const node = document.querySelector('dialog[open] .eva-editor .cm-editor');
      return node && EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node)?.state.doc.toString().includes(part);
    }, part);
    await editor.getByRole('tab', {name: 'Class', exact: true}).click();
    const original = await source();
    const panel = page.locator('dialog[open] .editor-side-panel');
    await panel.getByRole('tab', {name: 'Program output', exact: true}).click();
    // Choosing an editing mode shows the class diagram, so each import starts from the program output tab.
    const openImport = async () => {
      await panel.getByRole('tab', {name: 'Program output', exact: true}).click();
      await panel.getByRole('button', {name: 'Import', exact: true}).click();
    };

    await openImport();
    const dialog = page.getByRole('dialog', {name: 'Import a program', exact: true});
    await dialog.waitFor();
    await dialog.getByRole('button', {name: 'Cancel', exact: true}).click();
    await dialog.waitFor({state: 'detached'});
    assert.equal(await source(), original, 'Cancel leaves the answer unchanged');

    await openImport();
    await dialog.getByRole('textbox', {name: 'Paste code', exact: true}).fill('def corner(size):\n    forward(size)\n    right(90)\n\ncorner(40)\n');
    await dialog.getByText('Detected: Python').waitFor();
    await dialog.getByText('Importing replaces your current answer.').waitFor();
    if (process.env.IMPORT_DIALOG_SCREENSHOT) {
      await mkdir(path.dirname(process.env.IMPORT_DIALOG_SCREENSHOT), {recursive: true});
      await dialog.screenshot({path: process.env.IMPORT_DIALOG_SCREENSHOT});
    }
    await dialog.locator('.project-import__confirm').click();
    await dialog.waitFor({state: 'detached'});
    await editor.getByRole('tab', {name: 'Class', exact: true}).click();
    await shows('corner(');
    const imported = await source();
    assert.match(imported, /void corner\(/, 'the Python function is shown as a Java method');
    assert.match(imported, /class /, 'the editor stays a Java editor');

    await openImport();
    await dialog.locator('input[type=file]').setInputFiles({name: 'Main.java', mimeType: 'text/x-java',
      buffer: Buffer.from('public class Main {\n    public static void main(String[] args) {\n        Turtle.forward(30);\n    }\n}\n')});
    await dialog.getByText('Main.java: a Java program').waitFor();
    await dialog.locator('.project-import__confirm').click();
    await dialog.waitFor({state: 'detached'});
    await shows('forward(30)');

    // A .jsh file stays loose statements: the box Main, its functions methods, edited in Class Mode without a class.
    await openImport();
    const script = 'int twice(int x) {\n    return 2 * x;\n}\n\nTurtle.forward(twice(15));\n';
    await dialog.locator('input[type=file]').setInputFiles({name: 'draw.jsh', mimeType: 'text/x-java', buffer: Buffer.from(script)});
    await dialog.getByText(/draw\.jsh: a Java program/i).waitFor();
    await dialog.locator('.project-import__confirm').click();
    await dialog.waitFor({state: 'detached'});
    await editor.getByRole('tab', {name: 'UML', exact: true}).click();
    const uml = editor.locator('.java-function-editor__uml');
    const heading = editor.locator('.java-function-editor__workspace-heading h3');
    await uml.locator('.uml-class[data-uml-class="Main"] .uml-class__header .uml-entry').click();
    assert.equal(await heading.textContent(), 'Main');
    await shows('forward(twice(15))');
    assert.equal((await source()).trim(), script.trim(), 'the loose statements as written, without a class');
    await editor.getByRole('tab', {name: 'UML', exact: true}).click();
    await uml.locator('.uml-class[data-uml-class="Main"] .uml-entry').filter({hasText: 'twice'}).click();
    assert.equal(await heading.textContent(), 'Main.twice');
    assert.equal(errors.length, 0, errors.join('\n'));
  } finally {
    await browser.close();
  }
});
