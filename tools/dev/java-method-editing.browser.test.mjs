import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const prefix = '/edusquirrel-workbook/';
const mime = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css',
  '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png'};

test('Java method editing, diagram navigation and theme changes preserve source and undo history', async () => {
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
      let file = path.resolve(root, relative + (relative.endsWith('/') ? 'index.html' : ''));
      try { await route.fulfill({body: await readFile(file), contentType: mime[path.extname(file)] || 'application/octet-stream'}); }
      catch { await route.fulfill({status: 404, body: 'Not found'}); }
    });
    await routeCodeMirrorBundle(page);
    await page.goto(origin + prefix + 'homepage/workbookDesign/');
    await page.locator('.section-register .login-area').nth(1).locator('button').click();
    await page.locator('.section-block').first().click();
    await page.locator('.select-language-line > div:has(.flag-fill-british-blue)').click();
    const open = page.getByRole('button', {name: /Editor.*öffnen|Open editor/i});
    await open.last().click();
    const editor = page.locator('dialog[open] .eva-editor');
    await editor.locator('.cm-content').waitFor();
    await editor.getByRole('tab', {name: 'Class', exact: true}).click();
    await page.waitForFunction(() => !!globalThis.EduSquirrelCodeMirrorLibraries?.EditorView);
    async function waitForDocumentPrefix(prefix) {
      await page.waitForFunction(prefix => {
        const node = document.querySelector('dialog[open] .cm-editor');
        const view = node && EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node);
        return view && view.state.doc.toString().startsWith(prefix);
      }, prefix);
    }
    async function checkFirstLine(expected) {
      await page.waitForFunction(expected => {
        const gutter = document.querySelector('dialog[open] .cm-lineNumbers');
        const first = gutter && [...gutter.children].find(node => getComputedStyle(node).visibility !== 'hidden');
        return first?.textContent.trim() === String(expected);
      }, expected);
    }
    await waitForDocumentPrefix('public class Drawing {');
    const original = await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString());
    await checkFirstLine(1);
    await editor.getByRole('tab', {name: 'Function', exact: true}).click();
    await waitForDocumentPrefix('public static void main(String[] args)');
    const main = await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString());
    // Function Mode shows a method without its class indentation; with it, the method is a fragment of the source.
    const stored = fragment => {
      const start = original.indexOf(fragment.split('\n')[0]);
      const indent = original.slice(original.lastIndexOf('\n', start) + 1, start);
      return fragment.split('\n').map((line, index) => index === 0 || !line ? line : indent + line).join('\n');
    };
    assert(original.includes(stored(main)), 'the method document is a source fragment without its class indentation');
    const mainFirstLine = original.slice(0, original.indexOf(stored(main))).split(/\r\n|\r|\n/).length;
    await checkFirstLine(mainFirstLine);
    await editor.getByRole('tab', {name: 'Class', exact: true}).click();
    await waitForDocumentPrefix(original);
    await checkFirstLine(1);
    await page.evaluate(() => {
      const node = document.querySelector('dialog[open] .cm-editor');
      const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node);
      globalThis.appearanceProbe = {node, view, source: view.state.doc.toString()};
      view.dispatch({changes: {from: view.state.doc.length, insert: '\n// appearance check'},
        selection: {anchor: 5}});
    });
    for (const theme of ['dark', 'light']) {
      await page.evaluate(theme => document.documentElement.setAttribute('data-theme', theme), theme);
      await page.waitForFunction(theme => document.querySelector('dialog[open] .eva-editor')?.getAttribute('data-editor-theme') === theme, theme);
      await page.waitForFunction(theme => {
        const {view} = appearanceProbe;
        return view.state.facet(EduSquirrelCodeMirrorLibraries.EditorView.darkTheme) === (theme === 'dark');
      }, theme);
      const preserved = await page.evaluate(() => ({
        sameNode: appearanceProbe.node === document.querySelector('dialog[open] .cm-editor'),
        sameView: appearanceProbe.view === EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(appearanceProbe.node),
        source: appearanceProbe.view.state.doc.toString(), selection: appearanceProbe.view.state.selection.main.anchor
      }));
      assert(preserved.sameNode && preserved.sameView, 'theme does not remount CodeMirror');
      assert.equal(preserved.source, original + '\n// appearance check');
      assert.equal(preserved.selection, 5);

    }
    await editor.locator('.cm-content').click();
    await page.keyboard.press(process.platform === 'darwin' ? 'Meta+z' : 'Control+z');
    assert.equal(await page.evaluate(() => appearanceProbe.view.state.doc.toString()), original, 'undo survives theme changes');
    // The class diagram is UML Mode's, its classes not overlapping; the side panel has none.
    const sidePanel = page.locator('dialog[open] .editor-side-panel');
    assert.equal(await sidePanel.getByRole('tab', {name: 'Class diagram', exact: true}).count(), 0, 'no class diagram side tab');
    assert.equal(await editor.locator('.uml-class').count(), 0, 'the class editor shows no diagram');
    const diagramPanel = editor.locator('.java-function-editor__uml');
    const openDiagram = () => editor.getByRole('tab', {name: 'UML', exact: true}).click();
    await openDiagram();
    // An entry of the diagram, chosen in UML Mode.
    const diagramEntry = label => ({click: async () => {
      await openDiagram();
      await diagramPanel.locator('.uml-entry').filter({hasText: label}).click();
    }});
    const classEntry = diagramPanel.locator('.uml-class').first().locator('.uml-class__header .uml-entry');
    const beforeHover = await classEntry.boundingBox();
    await classEntry.hover();
    assert.deepEqual(await classEntry.boundingBox(), beforeHover, 'UML hover preserves element geometry');
    assert.equal(await editor.locator('[role=tablist]').filter({has: editor.getByRole('tab', {name:'Java',exact:true})}).count(), 0,
      'a Java-only editor shows no language tabs');
    await diagramEntry('square(side: int)').click();
    await waitForDocumentPrefix('static void square(int side)');
    const square = await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString());
    assert(original.includes(stored(square)));
    const squareFirstLine = original.slice(0, original.indexOf(stored(square))).split(/\r\n|\r|\n/).length;
    await checkFirstLine(squareFirstLine);
    await diagramEntry('main(args: String[])').click();
    await waitForDocumentPrefix(main);
    await checkFirstLine(mainFirstLine);
    // Ctrl/Cmd+click on a call switches functions without leaving Function Mode, in the mounted function editor.
    const call = await page.evaluate(() => {
      globalThis.methodNumberingView = EduSquirrelCodeMirrorLibraries.EditorView
        .findFromDOM(document.querySelector('dialog[open] .cm-editor'));
      const at = methodNumberingView.state.doc.toString().indexOf('square(') + 2;
      const box = methodNumberingView.coordsAtPos(at);
      return {x: box.left + 1, y: (box.top + box.bottom) / 2};
    });
    const linkKey = process.platform === 'darwin' ? 'Meta' : 'Control';
    await page.keyboard.down(linkKey);
    await page.mouse.click(call.x, call.y);
    await page.keyboard.up(linkKey);
    await waitForDocumentPrefix('static void square(int side)');
    await checkFirstLine(squareFirstLine);
    assert(await page.evaluate(() => methodNumberingView === EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor'))), 'switching functions reuses the mounted function editor');
    await editor.getByRole('tab', {name: 'Class', exact: true}).click();
    await waitForDocumentPrefix(original);
    assert.equal(await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString()), original,
    'diagram navigation preserves the full program');
    await openDiagram();
    const boxes = await diagramPanel.locator('.uml-class').evaluateAll(nodes => nodes.map(node => node.getBoundingClientRect()));
    for (const [index, box] of boxes.entries()) for (const other of boxes.slice(index + 1))
      assert(box.right <= other.left + 1 || other.right <= box.left + 1 || box.bottom <= other.top + 1 || other.bottom <= box.top + 1,
        'the classes do not overlap');
    await page.locator('.fullscreen-close-button').click();
    await open.last().click();
    await editor.getByRole('tab', {name: 'Class', exact: true}).click();
    await waitForDocumentPrefix(original);
    assert.equal(await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString()), original, 'source survives reopening');
    async function addMethod(name, parameters, isStatic) {
      await sidePanel.getByRole('tab', {name: 'Settings', exact: true}).click();
      // The adding buttons are hidden by default.
      await sidePanel.locator('.eva-side-tab fieldset').filter({hasText: 'Buttons for adding'})
        .getByRole('radio', {name: 'Shown', exact: true}).check();
      await openDiagram();
      await diagramPanel.locator('.uml-class').filter({has: page.getByRole('button', {name:'Drawing',exact:true})}).getByRole('button', {name: 'Add function', exact: true}).click();
      const dialog = page.getByRole('dialog', {name: 'Add function', exact: true});
      const staticOption = dialog.getByRole('checkbox', {name: 'Static method', exact: true});
      await staticOption.setChecked(isStatic);
      await dialog.getByLabel('Function name', {exact: true}).fill(name);
      await dialog.getByLabel('Parameters (for example: int count, String label)', {exact: true}).fill(parameters);
      await dialog.getByRole('button', {name: 'Add function', exact: true}).click();
      await waitForDocumentPrefix(`public ${isStatic ? 'static ' : ''}void ${name}(${parameters})`);
      return page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
        .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString());
    }
    assert.match(await addMethod('drawLine', 'int distance', true), /^public static void drawLine\(int distance\)/);
    assert.match(await addMethod('instanceMethod', '', false), /^public void instanceMethod\(\)/);
    assert.match(await addMethod('staticAgain', '', true), /^public static void staticAgain\(\)/);
    await editor.getByRole('tab', {name: 'Class', exact: true}).click();
    await waitForDocumentPrefix('public class Drawing {');
    const withMethods = await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString());
    assert(withMethods.startsWith(original.slice(0, original.lastIndexOf('}'))), 'adding methods preserves the original class contents');
    assert.match(withMethods, /public static void drawLine\(int distance\)/);
    assert.match(withMethods, /public void instanceMethod\(\)/);
    await diagramEntry('instanceMethod()').click();
    await waitForDocumentPrefix('public void instanceMethod()');
    await page.evaluate(() => {
      const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
      view.dispatch({changes: {from: view.state.doc.toString().indexOf('{') + 1, insert: '\n    Turtle.forward(7);'}});
    });
    await editor.getByRole('tab', {name: 'Class', exact: true}).click();
    await waitForDocumentPrefix('public class Drawing {');
    await page.waitForFunction(() => {
      const node = document.querySelector('dialog[open] .cm-editor');
      return node && EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node).state.doc.toString().includes('Turtle.forward(7);');
    });
    const edited = await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString());
    assert.match(edited, /public static void drawLine\(int distance\)/);
    assert.match(edited, /public static void staticAgain\(\)/);
    assert.match(edited, /public void instanceMethod\(\)\s*\{\s*Turtle\.forward\(7\);/,
      'method edits update the central full program and preserve other methods');
    // A method edited in the Function mode, then left: choosing another method later (below, after Class Mode moved
    // this one) shows and edits that method only.
    await diagramEntry('square(side: int)').click();
    await waitForDocumentPrefix('static void square(int side)');
    await page.evaluate(() => {
      const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
      view.dispatch({changes: {from: view.state.doc.toString().indexOf('{') + 1, insert: '\n    Turtle.forward(3);'}});
    });
    await page.waitForFunction(() => document.querySelector('dialog[open] button.eva-editor__commit')?.textContent !== 'No unsaved changes');
    await page.waitForFunction(() => document.querySelector('dialog[open] button.eva-editor__commit')?.textContent === 'No unsaved changes');
    await editor.getByRole('tab', {name: 'Class', exact: true}).click();
    await page.waitForFunction(() => {
      const node = document.querySelector('dialog[open] .cm-editor');
      return node && /static void square\(int side\)\s*\{\s*Turtle\.forward\(3\);/
        .test(EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node).state.doc.toString());
    });
    // Members typed right before a method in Class Mode are an addition to the class: they commit after the pause, or,
    // when committing rewrites them (a compound assignment), stay marked as added on their lines until Ctrl+S.
    await openDiagram();
    await diagramPanel.getByRole('button', {name: 'Drawing', exact: true}).click();
    await page.waitForFunction(() => [...document.querySelectorAll('dialog[open] .eva-editor button[role=tab]')]
      .some(tab => tab.textContent.trim() === 'Class' && tab.getAttribute('aria-selected') === 'true'));
    const commitShows = label => page.waitForFunction(label =>
      document.querySelector('dialog[open] button.eva-editor__commit')?.textContent === label, label);
    async function insertBeforeSquare(members) {
      // Class Mode mounts its editor after the tab is selected; it is read-only until bound to the answer.
      await page.waitForFunction(() => {
        const editor = document.querySelector('dialog[open] .cm-editor');
        return editor?.querySelector('.cm-content')?.getAttribute('contenteditable') === 'true' &&
          EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(editor)?.state.doc.toString().includes('static void square(int side)');
      });
      await page.evaluate(members => {
        const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
        view.dispatch({changes: {from: view.state.doc.toString().indexOf('static void square(int side)'), insert: members}});
      }, members);
      await page.waitForFunction(() => document.querySelector('dialog[open] button.eva-editor__commit')?.textContent !== 'No unsaved changes');
    }
    const members = 'static int count = 0;\n\n  static void triangle(int side) {\n  }\n\n  ';
    await insertBeforeSquare(members);
    await commitShows('No unsaved changes');
    const rewritten = 'static void step(int side) {\n    side += 2;\n  }\n\n  ';
    await insertBeforeSquare(rewritten);
    await page.waitForFunction(() => [...document.querySelectorAll('dialog[open] .cm-line')]
      .filter(line => line.querySelector('.cm-edusquirrel-uncommitted-added')).map(line => line.textContent.trim()).join('\n')
      === 'static void step(int side) {\nside += 2;\n}');
    await commitShows('Commit with changes');
    await editor.locator('.cm-content').click();
    await page.keyboard.press(process.platform === 'darwin' ? 'Meta+s' : 'Control+s');
    await commitShows('No unsaved changes');
    // Marks follow the drafts at most once a second (UncommittedMarks), so they leave shortly after the commit.
    await page.waitForFunction(() => !document.querySelector('dialog[open] .cm-edusquirrel-uncommitted'));
    await editor.getByRole('tab', {name: 'Class', exact: true}).click();
    await waitForDocumentPrefix('public class Drawing {\n  ' + members + rewritten + 'static void square(int side)');
    // Code that does not compile, typed in a method and after it, keeps the Function mode on that method: the mode
    // follows commits only. Ctrl+S commits it, and the method with the field after it opens in the Class mode.
    const selectedMode = () => page.evaluate(() => [...document.querySelectorAll('dialog[open] .eva-editor button[role=tab]')]
      .filter(tab => tab.getAttribute('aria-selected') === 'true').map(tab => tab.textContent.trim()).join());
    const program = await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString());
    await diagramEntry('instanceMethod()').click();
    await waitForDocumentPrefix('public void instanceMethod()');
    assert.equal(await selectedMode(), 'Function');
    assert.equal(await editor.locator('.java-function-editor__workspace-heading h3').textContent(), 'Drawing.instanceMethod');
    await page.waitForTimeout(1500);
    const chosen = await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString());
    assert.match(chosen, /^public void instanceMethod\(\)\s*\{\s*Turtle\.forward\(7\);\s*\}$/, 'the chosen method is shown');
    assert.equal(await editor.locator('.java-function-editor__workspace-heading h3').textContent(), 'Drawing.instanceMethod');
    await editor.getByRole('tab', {name: 'Class', exact: true}).click();
    await waitForDocumentPrefix(program);
    assert.equal(await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString()), program,
    'choosing the method leaves the committed program as it was');
    assert.match(program, /static void square\(int side\)\s*\{\s*Turtle\.forward\(3\);/);
    await diagramEntry('instanceMethod()').click();
    await waitForDocumentPrefix('public void instanceMethod()');
    await page.evaluate(() => {
      const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
      const text = view.state.doc.toString();
      view.dispatch({changes: [{from: text.indexOf('{') + 1, insert: '\n    int broken = ;'},
        {from: text.length, insert: '\n\nstatic int extra = ;'}]});
    });
    await page.waitForFunction(() => document.querySelector('dialog[open] button.eva-editor__commit')?.textContent !== 'No unsaved changes');
    await page.waitForTimeout(2500);
    assert.equal(await selectedMode(), 'Function', 'drafts that do not compile keep the mode');
    assert.equal(await editor.locator('.java-function-editor__workspace-heading h3').textContent(), 'Drawing.instanceMethod');
    const drafted = await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString());
    assert(drafted.startsWith('public void instanceMethod() {\n    int broken = ;') && drafted.endsWith('static int extra = ;'), drafted);
    await editor.locator('.cm-content').click();
    await page.keyboard.press(process.platform === 'darwin' ? 'Meta+s' : 'Control+s');
    await page.waitForFunction(() => [...document.querySelectorAll('dialog[open] .eva-editor button[role=tab]')]
      .some(tab => tab.textContent.trim() === 'Class' && tab.getAttribute('aria-selected') === 'true'));
    await waitForDocumentPrefix('public class Drawing {');
    // Ctrl/Cmd+click on a method's name opens it in the Function mode; the name is underlined while the key is held.
    const modifier = process.platform === 'darwin' ? 'Meta' : 'Control';
    const squareName = await page.evaluate(() => {
      const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
      const at = view.state.doc.toString().indexOf('void square(') + 'void sq'.length;
      view.dispatch({effects: EduSquirrelCodeMirrorLibraries.EditorView.scrollIntoView(at, {y: 'center'})});
      return at;
    });
    await page.waitForTimeout(200);
    const point = await page.evaluate(at => {
      const box = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor')).coordsAtPos(at);
      return {x: box.left + 1, y: (box.top + box.bottom) / 2};
    }, squareName);
    await page.keyboard.down(modifier);
    await page.mouse.move(point.x, point.y);
    await page.waitForFunction(() => document.querySelector('dialog[open] .cm-edusquirrel-link')?.textContent === 'square');
    await page.mouse.click(point.x, point.y);
    await page.keyboard.up(modifier);
    await waitForDocumentPrefix('static void square(int side)');
    assert.equal(await selectedMode(), 'Function');
    assert.equal(await editor.locator('.java-function-editor__workspace-heading h3').textContent(), 'Drawing.square');
    assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});
