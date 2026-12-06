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

// The scenarios share one Chromium and run concurrently; every editor opens in a context of its own.
let browser;
before(async () => { browser = await chromium.launch({chromiumSandbox: true, executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()}); });
after(() => browser?.close());

/** Opens editors for one scenario and closes their contexts afterwards. */
async function scenario(run) {
  const pages = [];
  try { await run(options => openEditor(pages, options)); }
  finally { await Promise.all(pages.map(page => page.context().close())); }
}

/** The workbook design page in English with the editor of its `which` ('first' or 'last') program open in Class Mode,
  * in the editor's `language` tab when one is named. */
async function openEditor(pages, {which = 'last', language, deviceScaleFactor = 1} = {}) {
  const page = await browser.newPage({viewport: {width: 1440, height: 1000}, colorScheme: 'light', deviceScaleFactor});
  pages.push(page);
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

/** Replaces the first `old` in the open editor's text with `text`, at once, as typing does. */
async function replace(page, old, text) {
  await page.evaluate(([old, text]) => {
    const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
    const at = view.state.doc.toString().indexOf(old);
    view.dispatch({changes: {from: at, to: at + old.length, insert: text}});
  }, [old, text]);
}

/** Waits until the editor shows `count` gutter flags, all `disabled` or all enabled. */
async function flagsUntil(page, count, disabled) {
  await page.waitForFunction(([count, disabled]) => {
    const flags = [...document.querySelectorAll('dialog[open] .eva-editor .cm-edusquirrel-run-flag')];
    return flags.length === count && flags.every(flag => flag.disabled === disabled);
  }, [count, disabled], {timeout: 120000});
}

/** The program output tab's Run (disabled, tooltip, greyed out) and console status, once that status starts with
  * `status`, and the gutter flags' disabled states, tooltips and greying. */
async function runEntries(page, panel, editor, status) {
  await panel.getByRole('tab', {name: 'Output', exact: true}).click();
  // The status's own text, without the main the last run started at.
  const shown = () => page.evaluate(() => {
    const copy = document.querySelector('dialog[open] .programming-execution__status')?.cloneNode(true);
    copy?.querySelector('.programming-execution__main')?.remove();
    return copy?.textContent ?? '';
  });
  // A run of the committed answer may still show its state.
  for (const deadline = Date.now() + 60000; !(await shown()).startsWith(status); await page.waitForTimeout(200))
    assert(Date.now() < deadline, `the status ${JSON.stringify(await shown())} does not start with ${JSON.stringify(status)}`);
  // Disabled controls fade out.
  await page.waitForTimeout(300);
  const run = panel.getByRole('button', {name: 'Run', exact: true});
  return {run: {disabled: await run.isDisabled(), title: await run.getAttribute('title'),
    greyed: await run.evaluate(button => getComputedStyle(button).opacity === '0.4' && getComputedStyle(button).filter.includes('grayscale')),
    status: await shown()},
    flags: await editor.locator('.cm-edusquirrel-run-flag').evaluateAll(nodes => nodes.map(node =>
      ({disabled: node.disabled, title: node.title, greyed: getComputedStyle(node).opacity === '0.4'})))};
}

describe('main flags', {concurrency: true}, () => {
  test('each main method has a green flag at the far right of its class diagram row and in the gutter of its first line that runs only that main', () => scenario(async openEditor => {
    const {page, editor, panel, uml, errors} = await openEditor();
    const mode = name => editor.getByRole('tab', {name, exact: true}).click();
    // The program gets a second class with a main method of its own, in a module of its own.
    await written(page, program, 1);
    await mode('UML');
    const flags = uml.locator('.uml-entry__run');
    await page.waitForFunction(() => document.querySelectorAll('dialog[open] .java-function-editor__uml .uml-entry__run').length === 2);
    assert.deepEqual(await flags.evaluateAll(nodes => nodes.map(node => node.getAttribute('aria-label'))),
      ['Run this main method: Drawing.main(String[])', 'Run this main method: Other.main(String[])']);
    const rows = uml.locator('.uml-class__member--main');
    // An entry's text may end in the warning sign of what converting changes there.
    assert.deepEqual(await rows.evaluateAll(nodes => nodes.map(node => node.firstElementChild.textContent.replace('⚠', ''))),
      ['+main(args: String[])', '+main(args: String[])'], 'only the main methods have flags');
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
    const selectedBefore = await uml.locator('.uml-entry[aria-pressed=true]').allTextContents();
    // While what running executes is analysed, the flags are disabled.
    await page.waitForFunction(() => [...document.querySelectorAll('dialog[open] .java-function-editor__uml .uml-entry__run')]
      .every(flag => !flag.disabled), undefined, {timeout: 120000});
    await flags.nth(1).click();
    assert.equal(await panel.getByRole('tab', {name: 'Output', exact: true}).getAttribute('aria-selected'), 'true',
      'a flag shows the program output');
    await page.waitForFunction(() => document.querySelector('dialog[open] .program-console')?.textContent.includes('second\n'),
      undefined, {timeout: 120000});
    const log = await panel.locator('.program-console').textContent();
    assert(!log.includes('first\n'), log);
    assert.match(log, /only Other\.main was run/);
    assert.equal(await panel.locator('.programming-execution__main').textContent(), 'Executed method: Other.main()');
    assert.deepEqual(await uml.locator('.uml-entry[aria-pressed=true]').allTextContents(), selectedBefore,
      'running a main does not choose its row');

    // The editor's run gutter flags the first line of each main method of the shown class, beside that line, and a
    // click runs that main.
    const gutterFlags = editor.locator('.cm-edusquirrel-run-flag');
    const header = name => uml.locator(`.uml-class[data-uml-class="${name}"] .uml-class__header .uml-entry`);
    // The flags once the one of the shown class's main is on `line` (it follows the shown text).
    const gutter = async line => { await flagsUntil(page, 1, false);
      await page.waitForFunction(line => document.querySelector('dialog[open] .eva-editor .cm-edusquirrel-run-flag')
        ?.getAttribute('data-line') === String(line), line);
      return gutterFlags.evaluateAll(nodes => nodes.map(node => {
      const line = Number(node.getAttribute('data-line'));
      const shown = node.closest('.cm-editor').querySelectorAll('.cm-line')[line - 1].getBoundingClientRect();
      const flag = node.getBoundingClientRect();
      const icon = getComputedStyle(node.querySelector('.ui-icon'));
      return {line, label: node.getAttribute('aria-label'), beside: flag.right <= shown.left &&
        Math.abs((flag.top + flag.bottom) / 2 - (shown.top + shown.bottom) / 2) <= 3,
        green: icon.backgroundImage.includes('flag.svg') && flag.width > 0};
    })); };
    // The line of the shown text that holds `code`.
    const lineOf = code => page.evaluate(code => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .eva-editor .cm-editor')).state.doc.toString().split('\n')
      .findIndex(line => line.includes(code)) + 1, code);
    // The executed method's class and method are links selecting them in the editor.
    const selectedMode = () => editor.locator('[role=tab][aria-selected=true]').allTextContents();
    await panel.locator('.programming-execution__main').getByRole('button', {name: 'main()', exact: true}).click();
    await page.waitForFunction(() => document.querySelector('dialog[open] .java-function-editor__sync')?.textContent === 'Function view');
    assert((await selectedMode()).includes('Function'), String(await selectedMode()));
    await panel.locator('.programming-execution__main').getByRole('button', {name: 'Other', exact: true}).click();
    await page.waitForFunction(() => document.querySelector('dialog[open] .java-function-editor__sync')?.textContent === 'Class view');
    await mode('UML');
    await header('Other').click();
    await nativeEditor(page);
    assert(await lineOf('static void helper()') > 0, 'the class keeps its other methods');
    const otherMain = await lineOf('public static void main');
    assert.deepEqual(await gutter(otherMain), [{line: otherMain, label: 'Run this main method: Other.main(String[])', beside: true, green: true}]);
    await mode('UML');
    await header('Drawing').click();
    assert.deepEqual(await gutter(2), [{line: 2, label: 'Run this main method: Drawing.main(String[])', beside: true, green: true}]);
    await gutterFlags.first().click();
    assert.equal(await panel.getByRole('tab', {name: 'Output', exact: true}).getAttribute('aria-selected'), 'true',
      'a gutter flag shows the program output');
    await page.waitForFunction(() => /only Drawing\.main was run/.test(document.querySelector('dialog[open] .program-console')?.textContent),
      undefined, {timeout: 120000});
    const rerun = await panel.locator('.program-console').textContent();
    assert(rerun.includes('first\n') && !rerun.includes('second\n'), rerun);
    assert.equal(await panel.locator('.programming-execution__main').textContent(), 'Executed method: Drawing.main()');

    // Moving the main methods to global code is no relevant change: Run and the flags do not warn, nothing is noted.
    const run = panel.locator('.programming-execution button.run-entry');
    assert.equal(await run.locator('.programming-execution__warning').count(), 0, 'Run does not warn of moving the mains');
    await mode('UML');
    assert.equal(await uml.locator('.uml-entry__note, .uml-entry__run-warning').count(), 0, 'the diagram notes no change');
    // A relevant change (a compound assignment) is held back from the pause; the flags and Run warn of committing it.
    await mode('Class');
    await nativeEditor(page);
    await page.evaluate(() => {
      const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
      const at = view.state.doc.toString().indexOf('System.out.println("first");');
      view.dispatch({changes: {from: at, insert: 'int x = 1;\n    x += 2;\n    '}});
    });
    // (Switching to UML Mode would commit it.)
    await page.waitForFunction(() => document.querySelectorAll('dialog[open] .eva-editor .cm-edusquirrel-run-flag--warning').length === 1);
    assert.match(await gutterFlags.first().evaluate(flag => flag.title ||
      document.getElementById(flag.getAttribute('aria-describedby'))?.textContent), /x op= y/);
    await panel.getByRole('tab', {name: 'Output', exact: true}).click();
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
  }));

  test('Run and the green flags are greyed out with the reason while what a draft commits cannot run', () => scenario(async openEditor => {
    const unavailable = 'Your changes cannot be committed and run like this';
    // PythonCodeComponentEditorSpec and JavaCodeComponentEditorSpec cover unreadable and left drafts in jsdom; here a
    // Java draft leaving a bracket open in a method (its class is a module of its own) is a draft a commit leaves; as it
    // changes how the code after it reads, the program cannot run with it: Run and the flag say which draft.
    const java = await openEditor();
    await written(java.page, program, 1);
    await replace(java.page, 'System.out.println("first");', 'if (true) {\n    System.out.println("first");');
    await flagsUntil(java.page, 1, true);
    const left = `${unavailable}, as they change how the code after them reads (e.g. an unclosed bracket, string or comment):\n` +
      '• Drawing.main(String[])';
    assert.deepEqual(await runEntries(java.page, java.panel, java.editor, unavailable),
      {run: {disabled: true, title: left, greyed: true, status: left},
        flags: [{disabled: true, title: left, greyed: true}]});
    assert.deepEqual(java.errors, []);
  }));

  /** Runs the open program from the program output tab and returns the error the console shows in red. */
  async function runToError(page, panel, error) {
    await panel.getByRole('tab', {name: 'Output', exact: true}).click();
    await panel.getByRole('button', {name: 'Run', exact: true}).click();
    await page.waitForFunction(error => [...document.querySelectorAll('dialog[open] .program-console__error')]
    .some(line => line.textContent.includes(error)), error, {timeout: 120000});
    return (await panel.locator('.program-console__error').last().textContent()).replace(/^\n/, '');
  }

  test('a failing run shows only the program\'s error: Python with its frames at the lines the student sees, Java without', () => scenario(async openEditor => {
    const wrappers = /ExecutionClientPool|handler|PythonError|Traceback|_pyodide|<exec>|__edusquirrel_run_program/;
    // Python runs as written: the frames of its code name the lines the editor shows.
    const python = await openEditor({which: 'first', language: 'Python'});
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
    const java = await openEditor();
    await write(java.page, 'public class Main {\n  public static void main(String[] args) {\n    System.out.println("start");\n' +
      '    my_test();\n  }\n}\n');
    assert.equal(await runToError(java.page, java.panel, 'NameError'), "NameError: name 'my_test' is not defined");
    const javaLog = await java.panel.locator('.program-console').textContent();
    assert.match(javaLog, /main\(\)\nstart\nNameError/, javaLog);
    assert.doesNotMatch(javaLog, wrappers);
    assert.deepEqual(java.errors, []);
  }));
});

test('lines whose code means shared built-ins (a list, a turtle command) carry a neutral information sign in the gutter, not a warning', () => scenario(async openEditor => {
    const {page, editor, errors} = await openEditor({which: 'first', language: 'Python', deviceScaleFactor: 2});
    await written(page, 'def main():\n    xs = [0] * 3\n    xs[0] = 1\n    forward(10)\n\n\nmain()\n', 1);
    await page.waitForFunction(() => document.querySelectorAll('dialog[open] .eva-editor .cm-edusquirrel-line-info').length >= 3,
      undefined, {timeout: 120000});
    // Each sign with its line (by its vertical position), tooltip and colour.
    const signs = await editor.locator('.cm-edusquirrel-line-marker').evaluateAll(markers => markers.map(marker => {
      const box = marker.getBoundingClientRect();
      const lines = [...marker.closest('.cm-editor').querySelectorAll('.cm-line')];
      const line = lines.findIndex(shown => { const at = shown.getBoundingClientRect(); return at.top <= (box.top + box.bottom) / 2 && (box.top + box.bottom) / 2 <= at.bottom; }) + 1;
      const info = marker.querySelector('.cm-edusquirrel-line-info');
      return {line, info: info?.getAttribute('title') ?? null, warning: !!marker.querySelector('.cm-edusquirrel-line-note'),
        masked: info ? (getComputedStyle(info).maskImage ?? getComputedStyle(info).webkitMaskImage).includes('info.svg') : null};
    }).filter(sign => sign.info));
    const prefix = 'Intrinsic: ';
    assert.deepEqual(signs.filter(sign => sign.line >= 2 && sign.line <= 4), [
      {line: 2, info: prefix + 'New list of 3 items', warning: false, masked: true},
      {line: 3, info: prefix + 'List item (set)', warning: false, masked: true},
      {line: 4, info: prefix + 'Turtle command forward', warning: false, masked: true}]);
    if (process.env.SCREENSHOT_DIR) await editor.locator('.cm-editor').screenshot({path: path.join(process.env.SCREENSHOT_DIR, 'gutter-info.png')});
    assert.deepEqual(errors, []);
}));
