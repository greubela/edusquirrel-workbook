import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {after, before, test} from 'node:test';
import {chromium} from 'playwright';

// What the Java structure editors need a real browser for: Ctrl/Cmd+click at a screen position, which only a laid-out
// CodeMirror view maps to a name. Everything else is tested in sbt: which definition a name leads to and the mode it
// opens (CodeComponentNavigationSpec), line numbers (FragmentCodeEditorSpec, CodeMirrorEditorMountSpec,
// CodeMirrorRuntimeSpec), theme changes (CodeMirrorRuntimeSpec) and the editing logic (JavaCodeComponentEditorSpec).

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const prefix = '/edusquirrel-workbook/';
const mime = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css',
  '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png'};
const modifier = process.platform === 'darwin' ? 'Meta' : 'Control';

let browser, page, editor;
const errors = [];

const waitForDocumentPrefix = (prefix, timeout) => page.waitForFunction(prefix => {
  const node = document.querySelector('dialog[open] .cm-editor');
  const view = node && EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node);
  return view && view.state.doc.toString().startsWith(prefix);
}, prefix, {timeout});
const mode = name => editor.getByRole('tab', {name, exact: true}).click();
const diagram = () => editor.locator('.java-function-editor__uml');
const openEntry = async label => {
  await mode('UML');
  await diagram().locator('.uml-entry').filter({hasText: label}).click();
};
// The screen position of a character of the shown text, scrolled into view.
const pointAt = async (text, offset) => {
  const at = await page.evaluate(([text, offset]) => {
    const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
    const at = view.state.doc.toString().indexOf(text) + offset;
    view.dispatch({effects: EduSquirrelCodeMirrorLibraries.EditorView.scrollIntoView(at, {y: 'center'})});
    return at;
  }, [text, offset]);
  // The scrolled view is measured after its next frame.
  await page.evaluate(() => new Promise(done => requestAnimationFrame(() => requestAnimationFrame(done))));
  return page.evaluate(at => {
    const box = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor')).coordsAtPos(at);
    return {x: box.left + 1, y: (box.top + box.bottom) / 2};
  }, at);
};
// Ctrl/Cmd+clicks the character `offset` of `text` once the editor underlines the name there as leading to a
// definition, as it does under the pointer, until the editor shows the document starting with `target`. The editor's
// gutters fill in after it shows a function (run flags, then the flowchart, which a loaded runner computes seconds
// later), each moving the text to the right, so a click aimed before one arrives can land beside the name. The pointer
// aims again until the underline shows where it points, and clicks again until the click leads to the definition.
const followLink = async (text, offset, name, target) => {
  const underlinedAt = point => page.evaluate(([point, name]) => document.elementFromPoint(point.x, point.y)
    ?.closest('dialog[open] .cm-edusquirrel-link')?.textContent === name, [point, name]);
  await page.keyboard.down(modifier);
  for (const deadline = Date.now() + 30000; ;) {
    assert(Date.now() < deadline, `${modifier}+click on ${name} leads to its definition`);
    const point = await pointAt(text, offset);
    await page.mouse.move(point.x, point.y);
    if (!await underlinedAt(point)) continue;
    await page.mouse.click(point.x, point.y);
    if (await waitForDocumentPrefix(target, 5000).then(() => true, () => false)) break;
  }
  await page.keyboard.up(modifier);
};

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
  editor = page.locator('dialog[open] .eva-editor');
  await editor.locator('.cm-content').waitFor();
  await page.waitForFunction(() => !!globalThis.EduSquirrelCodeMirrorLibraries?.EditorView);
});
after(async () => {
  await browser?.close();
});

test('Ctrl/Cmd+click on a called name opens its function; no page errors', async () => {
  await openEntry('main(args: String[])');
  await waitForDocumentPrefix('public static void main(String[] args)');
  await followLink('square(', 2, 'square', 'static void square(int side)');
  assert.deepEqual(errors, []);
});
