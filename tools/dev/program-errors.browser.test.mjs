import {openEditor, unfolded, written} from './program-run-fixture.mjs';
import assert from 'node:assert/strict';
import {after, before, describe, test} from 'node:test';
import {chromium} from 'playwright';

// What a failing run's console needs a real browser for: the worker running the program on the pinned Pyodide runtime
// and the error it raises there. Which lines and links the console shows is tested in sbt:
// ProgrammingExecutionPanelSpec. The Java and Python tests run concurrently, each on a page of its own.
let browser;
before(async () => { browser = await chromium.launch({chromiumSandbox: true, executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()}); });
after(() => browser?.close());

/** Runs the open program in Pyodide (chosen in the settings where the exercise offers several ways) from the program
  * output tab and returns the error the console shows in red. */
async function runToError(page, panel, error) {
  await panel.getByRole('tab', {name: 'Settings', exact: true}).click();
  const pyodide = panel.getByRole('radio', {name: 'In Pyodide', exact: true});
  if (await pyodide.count()) await pyodide.check();
  await panel.getByRole('tab', {name: 'Output', exact: true}).click();
  await panel.getByRole('button', {name: 'Run', exact: true}).click();
  await page.waitForFunction(error => [...document.querySelectorAll('dialog[open] .program-console__error')]
    .some(line => line.textContent.includes(error)), error, {timeout: 120000});
  return (await panel.locator('.program-console__error').last().textContent()).replace(/^\n/, '');
}

// The run's own wrappers, which a failing run's error never shows.
const wrappers = /ExecutionClientPool|handler|PythonError|Traceback|_pyodide|<exec>|__edusquirrel_run_program/;

describe('a failing run', {concurrency: true}, () => {
  test('in Java shows only the error: the Python it runs as has lines the student does not see', async () => {
    const {page, panel, errors} = await openEditor(browser);
    await written(page, 'public class Main {\n  public static void main(String[] args) {\n    System.out.println("start");\n' +
      '    my_test();\n  }\n}\n', 1);
    assert.equal(await runToError(page, panel, 'NameError'), "NameError: name 'my_test' is not defined");
    const log = await panel.locator('.program-console').textContent();
    // (A note that only Main.main was run may precede the output.)
    assert.match(log, /main\(\)\n(.*\n)?start\nNameError/, log);
    assert.doesNotMatch(log, wrappers);
    assert.deepEqual(errors, []);
  });

  test('in Python shows only the program\'s error, its frames at the lines the student sees', async () => {
    const {page, editor, panel, errors} = await openEditor(browser, {which: 'first', language: 'Python'});
    await written(page, 'def koch(length, depth):\n    forward(length)\n\n\n' +
      'def main():\n    koch(270.0, 3)\n    my_test()\n\n\nmain()\n', 1);
    const error = await runToError(page, panel, 'NameError');
    await unfolded(page);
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
