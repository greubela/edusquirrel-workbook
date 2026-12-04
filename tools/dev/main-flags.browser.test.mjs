import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const prefix = '/edusquirrel-workbook/';
const pyodideRoot = 'https://cdn.jsdelivr.net/pyodide/v0.29.5/full/';
const mime = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css',
  '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png'};
const program = 'public class Drawing {\n  public static void main(String[] args) {\n    System.out.println("first");\n  }\n}\n\n' +
  'class Other {\n  static void helper() {\n  }\n\n  public static void main(String[] args) {\n    System.out.println("second");\n  }\n}\n';

/** The workbook design page in English with the editor of its `which` ('first' or 'last') program open in Full Mode,
  * in the editor's `language` tab when one is named. */
async function openEditor(browser, {which = 'last', language} = {}) {
  const page = await browser.newPage({viewport: {width: 1440, height: 1000}, colorScheme: 'light'});
  page.setDefaultTimeout(60000);
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  await page.context().route('**/*', async route => {
    const url = new URL(route.request().url());
    // The run's own worker loads Pyodide from its CDN; the installed package stands in for it.
    if (url.href.startsWith(pyodideRoot)) {
      const name = url.pathname.split('/').at(-1);
      return route.fulfill({body: await readFile(path.join(root, 'node_modules/pyodide', name)),
        contentType: name.endsWith('.wasm') ? 'application/wasm' : name.endsWith('.js') ? 'text/javascript' : 'application/octet-stream',
        headers: {'access-control-allow-origin': '*'}});
    }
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
  await page.getByRole('button', {name: /Editor.*öffnen|Open editor/i})[which]().click();
  const editor = page.locator('dialog[open] .eva-editor');
  if (language) {
    // Tabs ignore clicks while the answer is analysed; the tab converts the answer to its language.
    const tab = editor.getByRole('tab', {name: language, exact: true});
    while (await tab.getAttribute('aria-selected') !== 'true') { await tab.click(); await page.waitForTimeout(200); }
  }
  await editor.locator('.cm-content').waitFor();
  await editor.getByRole('tab', {name: 'Full Mode', exact: true}).click();
  await page.waitForFunction(() => !!globalThis.EduSquirrelCodeMirrorLibraries?.EditorView);
  return {page, editor, panel: page.locator('dialog[open] .editor-side-panel'), errors};
}

/** Replaces the open editor's whole text with `program`. */
async function write(page, program) {
  await page.evaluate(program => {
    const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
    view.dispatch({changes: {from: 0, to: view.state.doc.length, insert: program}});
  }, program);
}

test('each main method has a green flag at the far right of its class diagram row and in the gutter of its first line that runs only that main', async () => {
  const browser = await chromium.launch({chromiumSandbox: true,
    executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()});
  try {
    const {page, editor, panel, errors} = await openEditor(browser);
    // The program gets a second class with a main method of its own.
    await write(page, program);
    await panel.getByRole('tab', {name: 'Class diagram', exact: true}).click();
    const flags = panel.locator('.uml-entry__run');
    await page.waitForFunction(() => document.querySelectorAll('dialog[open] .editor-side-panel .uml-entry__run').length === 2);
    assert.deepEqual(await flags.evaluateAll(nodes => nodes.map(node => node.getAttribute('aria-label'))),
      ['Run this main method: Drawing.main(String[])', 'Run this main method: Other.main(String[])']);
    const rows = panel.locator('.uml-class__member--main');
    // An entry's text may end in the warning sign of what converting changes there.
    assert.deepEqual(await rows.evaluateAll(nodes => nodes.map(node => node.firstElementChild.textContent.replace('⚠', ''))),
      ['+main(args: String[]): void', '+main(args: String[]): void'], 'only the main methods have flags');
    // The flag sits after the return type, at the right edge of its class box, and keeps its green.
    const placement = await rows.nth(1).evaluate(row => {
      const flag = row.querySelector('.uml-entry__run').getBoundingClientRect();
      const label = row.querySelector('.uml-entry').getBoundingClientRect();
      const box = row.closest('.uml-class').getBoundingClientRect();
      const icon = getComputedStyle(row.querySelector('.uml-entry__run .ui-icon'));
      return {afterLabel: flag.left >= label.right - 1, atRight: Math.abs(box.right - flag.right) <= 3,
        sameLine: Math.abs((flag.top + flag.bottom) / 2 - (label.top + label.bottom) / 2) <= 3,
        green: icon.backgroundImage.includes('flag.svg') && (icon.maskImage ?? icon.webkitMaskImage ?? 'none') === 'none'};
    });
    assert.deepEqual(placement, {afterLabel: true, atRight: true, sameLine: true, green: true});
    const selectedBefore = await panel.locator('.uml-entry[aria-pressed=true]').allTextContents();
    await flags.nth(1).click();
    assert.equal(await panel.getByRole('tab', {name: 'Program output', exact: true}).getAttribute('aria-selected'), 'true',
      'a flag shows the program output');
    await page.waitForFunction(() => document.querySelector('dialog[open] .program-console')?.textContent.includes('second\n'),
      undefined, {timeout: 120000});
    const log = await panel.locator('.program-console').textContent();
    assert(!log.includes('first\n'), log);
    assert.match(log, /only Other\.main was run/);
    assert.equal(await panel.locator('.programming-execution__main').textContent(), 'Started at Other.main(String[])');
    await panel.getByRole('tab', {name: 'Class diagram', exact: true}).click();
    assert.deepEqual(await panel.locator('.uml-entry[aria-pressed=true]').allTextContents(), selectedBefore,
      'running a main does not choose its row');

    // The editor's run gutter flags the first line of each main method, beside that line, and a click runs that main.
    const gutterFlags = editor.locator('.cm-edusquirrel-run-flag');
    await page.waitForFunction(() => document.querySelectorAll('dialog[open] .eva-editor .cm-edusquirrel-run-flag').length === 2);
    const gutter = await gutterFlags.evaluateAll(nodes => nodes.map(node => {
      const line = Number(node.getAttribute('data-line'));
      const shown = node.closest('.cm-editor').querySelectorAll('.cm-line')[line - 1].getBoundingClientRect();
      const flag = node.getBoundingClientRect();
      const icon = getComputedStyle(node.querySelector('.ui-icon'));
      return {line, label: node.getAttribute('aria-label'), beside: flag.right <= shown.left &&
        Math.abs((flag.top + flag.bottom) / 2 - (shown.top + shown.bottom) / 2) <= 3,
        green: icon.backgroundImage.includes('flag.svg') && flag.width > 0};
    }));
    assert.deepEqual(gutter, [
      {line: 2, label: 'Run this main method: Drawing.main(String[])', beside: true, green: true},
      {line: 11, label: 'Run this main method: Other.main(String[])', beside: true, green: true}]);
    await gutterFlags.first().click();
    assert.equal(await panel.getByRole('tab', {name: 'Program output', exact: true}).getAttribute('aria-selected'), 'true',
      'a gutter flag shows the program output');
    await page.waitForFunction(() => /only Drawing\.main was run/.test(document.querySelector('dialog[open] .program-console')?.textContent),
      undefined, {timeout: 120000});
    const rerun = await panel.locator('.program-console').textContent();
    assert(rerun.includes('first\n') && !rerun.includes('second\n'), rerun);
    assert.equal(await panel.locator('.programming-execution__main').textContent(), 'Started at Drawing.main(String[])');

    // Moving the main methods to global code is no relevant change: Run and the flags do not warn, nothing is noted.
    const run = panel.locator('.programming-execution button').first();
    assert.equal(await run.locator('.programming-execution__warning').count(), 0, 'Run does not warn of moving the mains');
    await panel.getByRole('tab', {name: 'Class diagram', exact: true}).click();
    assert.equal(await panel.locator('.uml-entry__note, .uml-entry__run-warning').count(), 0, 'the diagram notes no change');
    // A relevant change (a compound assignment) is held back from the pause; the flags and Run warn of committing it.
    await page.evaluate(() => {
      const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
      const at = view.state.doc.toString().indexOf('System.out.println("first");');
      view.dispatch({changes: {from: at, insert: 'int x = 1;\n    x += 2;\n    '}});
    });
    await page.waitForFunction(() => document.querySelectorAll('dialog[open] .editor-side-panel .uml-entry__run-warning').length === 2);
    await page.waitForFunction(() => document.querySelectorAll('dialog[open] .eva-editor .cm-edusquirrel-run-flag--warning').length === 2);
    assert.match(await flags.first().getAttribute('aria-description'), /x op= y/);
    await panel.getByRole('tab', {name: 'Program output', exact: true}).click();
    await run.locator('.programming-execution__warning').waitFor();
    const runIcons = await run.evaluate(button => {
      const [own, warning, label] = [...button.children];
      const box = element => element.getBoundingClientRect();
      return {order: [own, warning, label].map(element => element.className || element.tagName),
        beside: box(warning).left >= box(own).right - 6 && box(warning).right <= box(label).left,
        warned: button.title.includes('x op= y') && document.getElementById(button.getAttribute('aria-describedby')).textContent === button.title};
    });
    assert.deepEqual(runIcons, {order: ['ui-icon', 'ui-icon programming-execution__warning', 'SPAN'], beside: true, warned: true});
    assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});

/** Runs the open program from the program output tab and returns the error the console shows in red. */
async function runToError(page, panel, error) {
  await panel.getByRole('tab', {name: 'Program output', exact: true}).click();
  await panel.getByRole('button', {name: 'Run', exact: true}).click();
  await page.waitForFunction(error => [...document.querySelectorAll('dialog[open] .program-console__error')]
    .some(line => line.textContent.includes(error)), error, {timeout: 120000});
  return (await panel.locator('.program-console__error').last().textContent()).replace(/^\n/, '');
}

test('a failing run shows only the program\'s error: Python with its frames at the lines the student sees, Java without', async () => {
  const browser = await chromium.launch({chromiumSandbox: true,
    executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()});
  try {
    const wrappers = /ExecutionClientPool|handler|PythonError|Traceback|_pyodide|<exec>|__edusquirrel_run_program/;
    // Python runs as written: the frames of its code name the lines the editor shows.
    const python = await openEditor(browser, {which: 'first', language: 'Python'});
    await write(python.page, 'def koch(length, depth):\n    forward(length)\n\n\n' +
      'def main():\n    koch(270.0, 3)\n    my_test()\n\n\nmain()\n');
    const pythonError = await runToError(python.page, python.panel, 'NameError');
    const shown = (await python.editor.locator('.cm-line').allTextContents()).map(line => line.trim());
    assert.equal(shown.indexOf('my_test()') + 1, 7, shown.join('\n'));
    assert.equal(pythonError, `  File "<workbook>", line ${shown.indexOf('main()') + 1}, in <module>\n` +
      `  File "<workbook>", line ${shown.indexOf('my_test()') + 1}, in main\nNameError: name 'my_test' is not defined`);
    const pythonLog = await python.panel.locator('.program-console').textContent();
    assert.match(pythonLog, /koch\(270\.0, 3\)\nTurtle -> forward\(270\.0\)\n {2}File "<workbook>"/, pythonLog);
    assert.doesNotMatch(pythonLog, wrappers);
    assert.deepEqual(python.errors, []);

    // Java runs as the Python its BeExpression prints, whose lines the student does not see: the error stands alone.
    const java = await openEditor(browser);
    await write(java.page, 'public class Main {\n  public static void main(String[] args) {\n    System.out.println("start");\n' +
      '    my_test();\n  }\n}\n');
    assert.equal(await runToError(java.page, java.panel, 'NameError'), "NameError: name 'my_test' is not defined");
    const javaLog = await java.panel.locator('.program-console').textContent();
    assert.match(javaLog, /main\(\)\nstart\nNameError/, javaLog);
    assert.doesNotMatch(javaLog, wrappers);
    assert.deepEqual(java.errors, []);
  } finally { await browser.close(); }
});
