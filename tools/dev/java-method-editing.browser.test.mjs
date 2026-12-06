import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {after, before, test} from 'node:test';
import {chromium} from 'playwright';

// What the Java structure editors need a real browser for: the native CodeMirror view (theme, undo, gutter, Ctrl/Cmd+
// click at screen positions) and the diagram's layout. Their editing logic (fragments, commits, modes, adding
// functions) is tested in sbt: JavaCodeComponentEditorSpec, FragmentCodeEditorSpec, CodeMirrorEditorMountSpec.
// The tests share one page and run in order; each starts and ends in Class Mode with the program unchanged.

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const prefix = '/edusquirrel-workbook/';
const mime = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css',
  '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png'};
const modifier = process.platform === 'darwin' ? 'Meta' : 'Control';

let browser, page, editor, original;
const errors = [];

const shownText = () => page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
  .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString());
const waitForDocumentPrefix = prefix => page.waitForFunction(prefix => {
  const node = document.querySelector('dialog[open] .cm-editor');
  const view = node && EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node);
  return view && view.state.doc.toString().startsWith(prefix);
}, prefix);
const checkFirstLine = expected => page.waitForFunction(expected => {
  const gutter = document.querySelector('dialog[open] .cm-lineNumbers');
  const first = gutter && [...gutter.children].find(node => getComputedStyle(node).visibility !== 'hidden');
  return first?.textContent.trim() === String(expected);
}, expected);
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
  await page.waitForTimeout(200);
  return page.evaluate(at => {
    const box = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor')).coordsAtPos(at);
    return {x: box.left + 1, y: (box.top + box.bottom) / 2};
  }, at);
};
// Where a method's shown fragment (without its class indentation) starts in the program.
const firstLineOf = fragment => {
  const start = original.indexOf(fragment.split('\n')[0]);
  return original.slice(0, start).split(/\r\n|\r|\n/).length;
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
  await mode('Class');
  await page.waitForFunction(() => !!globalThis.EduSquirrelCodeMirrorLibraries?.EditorView);
  await waitForDocumentPrefix('public class Drawing {');
  original = await shownText();
});
after(async () => {
  await browser?.close();
});

test('theme changes keep the CodeMirror view, its text, selection and undo history', async () => {
  await page.evaluate(() => {
    const node = document.querySelector('dialog[open] .cm-editor');
    const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node);
    globalThis.appearanceProbe = {node, view};
    view.dispatch({changes: {from: view.state.doc.length, insert: '\n// appearance check'}, selection: {anchor: 5}});
  });
  for (const theme of ['dark', 'light']) {
    await page.evaluate(theme => document.documentElement.setAttribute('data-theme', theme), theme);
    await page.waitForFunction(theme => appearanceProbe.view.state.facet(EduSquirrelCodeMirrorLibraries.EditorView.darkTheme) ===
      (theme === 'dark'), theme);
    const preserved = await page.evaluate(() => ({
      sameNode: appearanceProbe.node === document.querySelector('dialog[open] .cm-editor'),
      sameView: appearanceProbe.view === EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(appearanceProbe.node),
      source: appearanceProbe.view.state.doc.toString(), selection: appearanceProbe.view.state.selection.main.anchor
    }));
    assert(preserved.sameNode && preserved.sameView, 'a theme change does not remount CodeMirror');
    assert.equal(preserved.source, original + '\n// appearance check');
    assert.equal(preserved.selection, 5);
  }
  await editor.locator('.cm-content').click();
  await page.keyboard.press(`${modifier}+z`);
  assert.equal(await page.evaluate(() => appearanceProbe.view.state.doc.toString()), original, 'undo survives theme changes');
});

test('Function Mode numbers lines as in the program; Ctrl/Cmd+click on a call switches functions in the mounted editor', async () => {
  await checkFirstLine(1);
  await openEntry('main(args: String[])');
  await waitForDocumentPrefix('public static void main(String[] args)');
  const mainLine = firstLineOf(await shownText());
  await checkFirstLine(mainLine);
  const point = await pointAt('square(', 2);
  await page.evaluate(() => { globalThis.functionView = EduSquirrelCodeMirrorLibraries.EditorView
    .findFromDOM(document.querySelector('dialog[open] .cm-editor')); });
  await page.keyboard.down(modifier);
  await page.mouse.click(point.x, point.y);
  await page.keyboard.up(modifier);
  await waitForDocumentPrefix('static void square(int side)');
  await checkFirstLine(firstLineOf(await shownText()));
  assert(await page.evaluate(() => functionView === EduSquirrelCodeMirrorLibraries.EditorView
    .findFromDOM(document.querySelector('dialog[open] .cm-editor'))), 'switching functions reuses the mounted function editor');
  await mode('Class');
  await waitForDocumentPrefix(original);
  assert.equal(await shownText(), original, 'navigating changes nothing');
});

test('Ctrl/Cmd+click on a method name in Class Mode opens it in Function Mode, underlined while the key is held', async () => {
  const point = await pointAt('void square(', 'void sq'.length);
  await page.keyboard.down(modifier);
  await page.mouse.move(point.x, point.y);
  await page.waitForFunction(() => document.querySelector('dialog[open] .cm-edusquirrel-link')?.textContent === 'square');
  await page.mouse.click(point.x, point.y);
  await page.keyboard.up(modifier);
  await waitForDocumentPrefix('static void square(int side)');
  await mode('Class');
  await waitForDocumentPrefix(original);
});

test('UML Mode: hovering keeps every geometry; the classes do not overlap', async () => {
  await mode('UML');
  const entry = diagram().locator('.uml-class').first().locator('.uml-class__header .uml-entry');
  await entry.waitFor();
  // The diagram grows when the worker's analysis arrives; compare only while it stays as it was before and after.
  const away = {x: 1, y: 1};
  const settled = async () => {
    for (let attempt = 0; attempt < 10; attempt++) {
      await page.mouse.move(away.x, away.y);
      const before = await entry.boundingBox();
      await entry.hover();
      const hovered = await entry.boundingBox();
      await page.mouse.move(away.x, away.y);
      if (JSON.stringify(await entry.boundingBox()) === JSON.stringify(before)) return {before, hovered};
      await page.waitForTimeout(500);
    }
    assert.fail('the diagram never settled');
  };
  const {before, hovered} = await settled();
  assert.deepEqual(hovered, before, 'hovering preserves the element geometry');
  const boxes = await diagram().locator('.uml-class').evaluateAll(nodes => nodes.map(node => node.getBoundingClientRect().toJSON()));
  for (const [index, box] of boxes.entries()) for (const other of boxes.slice(index + 1))
    assert(box.right <= other.left + 1 || other.right <= box.left + 1 || box.bottom <= other.top + 1 || other.bottom <= box.top + 1,
      'the classes do not overlap');
  await mode('Class');
  await waitForDocumentPrefix(original);
});

test('closing and reopening the editor keeps the program; no page errors', async () => {
  await page.locator('.fullscreen-close-button').click();
  await page.getByRole('button', {name: /Editor.*öffnen|Open editor/i}).last().click();
  await mode('Class');
  await waitForDocumentPrefix(original);
  assert.equal(await shownText(), original);
  assert.deepEqual(errors, []);
});
