import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {after, before, describe, test} from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const prefix = '/edusquirrel-workbook/';
const pyodideRoot = 'https://cdn.jsdelivr.net/pyodide/v0.29.5/full/';
const mime = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css',
  '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png'};
const program = 'public class Drawing {\n  public static void main(String[] args) {\n    System.out.println("first");\n  }\n}\n\n' +
  'class Other {\n  static void helper() {\n  }\n\n  public static void main(String[] args) {\n    System.out.println("second");\n  }\n}\n';

// What the green flags and Run need a real browser for: the worker running the program, its console output and native
// CodeMirror's run gutter. Which mains get flags, their states, warnings and the output tab's links are tested in sbt:
// JavaCodeComponentEditorSpec, ProgrammingExecutionPanelSpec, CodeMirrorRuntimeSpec. The Java and Python suites run
// concurrently, each on a page of its own; a suite's tests share its page and run in order.
let browser;
before(async () => { browser = await chromium.launch({chromiumSandbox: true, executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()}); });
after(() => browser?.close());

/** The workbook design page in English with the editor of its `which` ('first' or 'last') program open in Class Mode,
  * in the editor's `language` tab when one is named. */
async function openEditor({which = 'last', language} = {}) {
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
  await editor.getByRole('tab', {name: 'Class', exact: true}).click();
  await page.waitForFunction(() => !!globalThis.EduSquirrelCodeMirrorLibraries?.EditorView);
  await nativeEditor(page);
  return {page, editor, panel: page.locator('dialog[open] .editor-side-panel'), uml: editor.locator('.java-function-editor__uml'), errors};
}

/** Waits until the shown editor is native CodeMirror (a mode switch mounts a new one). */
async function nativeEditor(page) {
  await page.waitForFunction(() => {
    const node = document.querySelector('dialog[open] .eva-editor .cm-editor');
    return !!(node && EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node));
  });
}

/** Replaces the open editor's whole text with `program`: in Java's Class Mode, the classes typed beside the shown one
  * get modules of their own when committed. */
async function write(page, program) {
  await page.evaluate(program => {
    const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
    view.dispatch({changes: {from: 0, to: view.state.doc.length, insert: program}});
  }, program);
}

/** Replaces the open editor's whole text with `program` and waits until that draft is committed and the gutter's
  * `count` flags can run it. */
async function written(page, program, count) {
  await write(page, program);
  await page.waitForFunction(() => !document.querySelector('dialog[open] .eva-editor__commit').textContent.includes('Saved'));
  await committed(page, count);
}

/** Waits until the editor's drafts are committed and the gutter's `count` flags can run what the answer then is. */
async function committed(page, count) {
  await page.locator('dialog[open] .eva-editor__commit', {hasText: 'Saved'}).waitFor();
  await flagsUntil(page, count, false);
}

/** Waits until the editor shows `count` gutter flags, all `disabled` or all enabled. */
async function flagsUntil(page, count, disabled) {
  await page.waitForFunction(([count, disabled]) => {
    const flags = [...document.querySelectorAll('dialog[open] .eva-editor .cm-edusquirrel-run-flag')];
    return flags.length === count && flags.every(flag => flag.disabled === disabled);
  }, [count, disabled], {timeout: 120000});
}


/** Runs the open program from the program output tab and returns the error the console shows in red. */
async function runToError(page, panel, error) {
  await panel.getByRole('tab', {name: 'Output', exact: true}).click();
  await panel.getByRole('button', {name: 'Run', exact: true}).click();
  await page.waitForFunction(error => [...document.querySelectorAll('dialog[open] .program-console__error')]
    .some(line => line.textContent.includes(error)), error, {timeout: 120000});
  return (await panel.locator('.program-console__error').last().textContent()).replace(/^\n/, '');
}

/** Waits until the console shows `shown` and returns its text. */
async function consoleShowing(page, panel, shown) {
  await page.waitForFunction(shown => document.querySelector('dialog[open] .program-console')?.textContent.includes(shown),
    shown, {timeout: 120000});
  return panel.locator('.program-console').textContent();
}

// The run's own wrappers, which a failing run's error never shows.
const wrappers = /ExecutionClientPool|handler|PythonError|Traceback|_pyodide|<exec>|__edusquirrel_run_program/;

describe('main flags', {concurrency: true}, () => {
  describe('Java', {concurrency: false}, () => {
    let java;
    before(async () => { java = await openEditor(); });
    after(() => java?.page.context().close());

    test('a class diagram flag runs only its main', async () => {
      const {page, editor, panel, uml} = java;
      // The program gets a second class with a main method of its own, in a module of its own.
      await written(page, program, 1);
      await editor.getByRole('tab', {name: 'UML', exact: true}).click();
      const flags = uml.locator('.uml-entry__run');
      // While what running executes is analysed, the flags are disabled.
      await page.waitForFunction(() => {
        const flags = [...document.querySelectorAll('dialog[open] .java-function-editor__uml .uml-entry__run')];
        return flags.length === 2 && flags.every(flag => !flag.disabled);
      }, undefined, {timeout: 120000});
      await flags.nth(1).click();
      const log = await consoleShowing(page, panel, 'second\n');
      assert(!log.includes('first\n'), log);
    });

    test('a gutter flag beside the first line of a main runs only that main', async () => {
      const {page, editor, panel, uml} = java;
      await editor.getByRole('tab', {name: 'UML', exact: true}).click();
      await uml.locator('.uml-class[data-uml-class="Drawing"] .uml-class__header .uml-entry').click();
      await nativeEditor(page);
      await flagsUntil(page, 1, false);
      await page.waitForFunction(() => document.querySelector('dialog[open] .eva-editor .cm-edusquirrel-run-flag')
        ?.getAttribute('data-line') === '2');
      await editor.locator('.cm-edusquirrel-run-flag').click();
      const log = await consoleShowing(page, panel, 'first\n');
      assert(!log.includes('second\n'), log);
    });

    test('a failing Java run shows only the error: the Python it runs as has lines the student does not see', async () => {
      const {page, panel} = java;
      await written(page, 'public class Main {\n  public static void main(String[] args) {\n    System.out.println("start");\n' +
        '    my_test();\n  }\n}\n', 1);
      assert.equal(await runToError(page, panel, 'NameError'), "NameError: name 'my_test' is not defined");
      const log = await panel.locator('.program-console').textContent();
      // (The other class's main adds a note that only Main.main was run.)
      assert.match(log, /main\(\)\n(.*\n)?start\nNameError/, log);
      assert.doesNotMatch(log, wrappers);
      assert.deepEqual(java.errors, []);
    });
  });

  describe('Python', {concurrency: false}, () => {
    let python;
    before(async () => { python = await openEditor({which: 'first', language: 'Python'}); });
    after(() => python?.page.context().close());

    test('a failing Python run shows only the program\'s error, its frames at the lines the student sees', async () => {
      const {page, editor, panel, errors} = python;
      await written(page, 'def koch(length, depth):\n    forward(length)\n\n\n' +
        'def main():\n    koch(270.0, 3)\n    my_test()\n\n\nmain()\n', 1);
      const error = await runToError(page, panel, 'NameError');
      const shown = (await editor.locator('.cm-line').allTextContents()).map(line => line.trim());
      assert.equal(shown.indexOf('my_test()') + 1, 7, shown.join('\n'));
      assert.equal(error, `  File "<workbook>", line ${shown.indexOf('main()') + 1}, in <module>\n` +
        `  File "<workbook>", line ${shown.indexOf('my_test()') + 1}, in main\nNameError: name 'my_test' is not defined`);
      const log = await panel.locator('.program-console').textContent();
      assert.match(log, /koch\(270\.0, 3\)\nTurtle -> forward\(270\.0\)\n {2}File "<workbook>"/, log);
      assert.doesNotMatch(log, wrappers);
      assert.deepEqual(errors, []);
    });
  });
});
