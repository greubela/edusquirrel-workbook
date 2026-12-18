import {flagsEnabled, nativeEditor, openEditor, written} from './program-run-fixture.mjs';
import assert from 'node:assert/strict';
import {after, before, test} from 'node:test';
import {chromium} from 'playwright';

// What the green flags need a real browser for: the worker running the main a flag names, its console output and
// native CodeMirror's run gutter. Which mains get flags, their states, warnings and the output tab's links are tested in
// sbt: JavaCodeComponentEditorSpec, ProgrammingExecutionPanelSpec, CodeMirrorRuntimeSpec. A failing run's console is
// checked by program-errors.browser.test.mjs. The tests share one page and run in order.
const program = 'public class Drawing {\n  public static void main(String[] args) {\n    System.out.println("first");\n  }\n}\n\n' +
  'class Other {\n  static void helper() {\n  }\n\n  public static void main(String[] args) {\n    System.out.println("second");\n  }\n}\n';

let browser, java;
before(async () => {
  browser = await chromium.launch({chromiumSandbox: true, executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()});
  java = await openEditor(browser);
});
after(() => browser?.close());

/** Waits until the console shows `shown` and returns its text. */
async function consoleShowing(page, panel, shown) {
  await page.waitForFunction(shown => document.querySelector('dialog[open] .program-console')?.textContent.includes(shown),
    shown, {timeout: 120000});
  return panel.locator('.program-console').textContent();
}

test('a class diagram flag runs only its main', async () => {
  const {page, editor, panel, uml} = java;
  // The program gets a second class with a main method of its own, in a module of its own.
  await written(page, program, 1);
  await editor.getByRole('tab', {name: 'Diagram', exact: true}).click();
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
  const {page, editor, panel, uml, errors} = java;
  await editor.getByRole('tab', {name: 'Diagram', exact: true}).click();
  await uml.locator('.uml-class[data-uml-class="Drawing"] .uml-class__header .uml-entry').click();
  await nativeEditor(page);
  await flagsEnabled(page, 1);
  await page.waitForFunction(() => document.querySelector('dialog[open] .eva-editor .cm-edusquirrel-run-flag')
    ?.getAttribute('data-line') === '2');
  await editor.locator('.cm-edusquirrel-run-flag').click();
  const log = await consoleShowing(page, panel, 'first\n');
  assert(!log.includes('second\n'), log);
  assert.deepEqual(errors, []);
});
