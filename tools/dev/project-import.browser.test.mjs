import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

// The import over the whole page: Eva's program output tab, the dialog's file input and the native editor. Detection,
// pasting, Cancel, file formats and .jsh loose statements are tested in sbt: ProjectImportDialogSpec, ProgramImportSpec,
// MultiModuleEditorSpec.
const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const prefix = '/edusquirrel-workbook/';
const mime = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css',
  '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png'};

test('an uploaded .java file replaces the answer the editor shows', async () => {
  const browser = await chromium.launch({chromiumSandbox: true,
    executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()});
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
    await editor.locator('.cm-content').waitFor();
    await page.waitForFunction(() => !!globalThis.EduSquirrelCodeMirrorLibraries?.EditorView);
    await editor.getByRole('tab', {name: 'Class', exact: true}).click();
    const shown = () => page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .eva-editor .cm-editor'))?.state.doc.toString());
    await page.waitForFunction(() => {
      const node = document.querySelector('dialog[open] .eva-editor .cm-editor');
      return node && EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node);
    });
    assert(!(await shown()).includes('Turtle.forward(30);'), 'the exercise starts with another program');
    const panel = page.locator('dialog[open] .editor-side-panel');
    await panel.getByRole('tab', {name: 'Output', exact: true}).click();
    await panel.getByRole('button', {name: 'Upload project', exact: true}).click();
    const dialog = page.getByRole('dialog', {name: 'Import a program', exact: true});
    const program = 'public class Main {\n    public static void main(String[] args) {\n        Turtle.forward(30);\n    }\n}\n';
    await dialog.locator('input[type=file]').setInputFiles({name: 'Main.java', mimeType: 'text/x-java', buffer: Buffer.from(program)});
    await dialog.locator('.project-import__confirm:not([disabled])').click();
    await dialog.waitFor({state: 'detached'});
    // The native editor shows the imported program (a mode switch mounts a new one).
    await page.waitForFunction(() => {
      const node = document.querySelector('dialog[open] .eva-editor .cm-editor');
      return node && EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node)?.state.doc.toString().includes('Turtle.forward(30);');
    });
    assert.equal(errors.length, 0, errors.join('\n'));
  } finally {
    await browser.close();
  }
});
