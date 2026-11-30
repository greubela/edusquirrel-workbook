import {readCommandRequest} from './command-request.mjs';
import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const germanEditorLabels = JSON.parse(await readFile(path.join(root, 'resources/languageMaps/eva/interactionEditor/map-de.json'), 'utf8'));
const origin = 'http://localhost:9000';
const prefix = '/edusquirrel-workbook/';
const mime = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css',
  '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png'};

test('Java hints retain in-flight feedback across editor close and display-language changes', async () => {
  const browser = await chromium.launch({chromiumSandbox: true,
    executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()});
  try {
    const page = await browser.newPage({viewport: {width: 1440, height: 1000}, reducedMotion: 'no-preference'});
    page.setDefaultTimeout(60000);
    const errors = [], requests = [], arrivals = [];
    const policy = {hold: false};
    const headers = {'access-control-allow-origin': origin, 'access-control-allow-credentials': 'true',
      'access-control-allow-methods': 'POST, OPTIONS', 'access-control-allow-headers': 'Content-Type, Authorization, Content-Encoding'};
    page.on('pageerror', error => errors.push(error.message));
    async function answer(pending, question = 'Wo beginnt dein Programm?', ids = ['source-1']) {
      const now = '2026-10-22T12:00:00.000000000Z';
      const value = JSON.stringify({hints: [{text: question, evidenceIds: ids}]});
      await pending.route.fulfill({headers, contentType: 'application/json', body: JSON.stringify({
        timestamps: {timestampReceived: now, timestampStarted: now, timestampFinished: now},
        result: [1, {json: JSON.stringify(value), classSimpleName: 'String'}],
        receivedExecutionCommand: pending.command, additionalOutput: {loggerOut: '', loggerError: ''}
      })});
    }
    async function requestAfter(click) {
      const received = new Promise(resolve => arrivals.push(resolve));
      await click();
      let timer;
      try {
        return await Promise.race([received, new Promise((_, reject) => {
          timer = setTimeout(() => reject(new Error('Expected a hint request.')), 30000);
        })]);
      } finally { clearTimeout(timer); }
    }
    await page.route('**/*', async route => {
      const url = new URL(route.request().url());
      if (url.pathname === '/executeCommand') {
        if (route.request().method() === 'OPTIONS') return route.fulfill({status: 204, headers});
        const command = readCommandRequest(route.request());
        if (command.name !== 'feedback-llm-request') return route.abort();
        const pending = {route, command};
        requests.push(JSON.parse(command.json.prompt));
        arrivals.shift()?.(pending);
        if (!policy.hold) await answer(pending);
        return;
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
    await page.locator('.select-language-line > div:has(.flag-fill-german-red)').click();
    await page.getByRole('heading', {name: 'Ein Quadrat in Java', exact: true}).waitFor();
    const inlineHint = page.locator('.scaffolding-info').first();
    assert.equal(requests.length, 0);
    await inlineHint.click();
    await page.waitForFunction(() => [...document.querySelectorAll('.scaffolding-info')].some(
      icon => icon.dataset.tooltip === '1. Wo beginnt dein Programm?'));
    assert.equal(requests.length, 1);
    await inlineHint.click();
    assert.equal(requests.length, 1, 'completed feedback is cached');
    await page.getByRole('button', {name: /Editor.*öffnen|Open editor/i}).last().click();
    const editor = page.locator('dialog[open] .eva-editor');
    // A Java-only exercise offers no language choice.
    await editor.getByRole('tab', {name: germanEditorLabels['CodeComponentEditor-ModeFull'], exact: true}).waitFor();
    assert.equal(await editor.getByRole('tab', {name:'Java',exact:true}).count(), 0);
    await editor.getByRole('tab', {name: germanEditorLabels['CodeComponentEditor-ModeFull'], exact: true}).click();
    const code = editor.locator('.cm-content');
    const draft = 'class Drawing {\n  static void square(int side) {';
    await code.click();
    await page.keyboard.press('ControlOrMeta+A');
    await page.keyboard.insertText(draft);
    policy.hold = true;
    // Feedback is owned by the workbook renderer, independently of the editor.
    await page.locator('.fullscreen-close-button').click();
    const pending = await requestAfter(() => inlineHint.click());
    assert.equal(requests.length, 2);
    assert.equal(requests.at(-1).source.code, draft);
    assert.equal(requests.at(-1).feedbackLanguage, 'German');
    const waiting = page.locator('button.scaffolding-info[aria-busy="true"]').first();
    assert(await waiting.isDisabled());
    assert.equal(await waiting.innerText(), 'Hinweis wird erstellt …');
    const spinner = waiting.locator('.feedback-icon-spin');
    assert.equal(await spinner.evaluate(node => getComputedStyle(node).animationName), 'feedback-spin');
    await page.emulateMedia({reducedMotion:'reduce'});
    assert.equal(await spinner.evaluate(node => getComputedStyle(node).animationName), 'none');
    await page.getByRole('button', {name: /Editor.*öffnen|Open editor/i}).last().click();
    const sidebarHint = page.locator('dialog[open] .side-panel-hints');
    await sidebarHint.locator('.feedback-icon-spin').waitFor();
    assert(await page.locator('dialog[open] button.scaffolding-info').isDisabled());
    assert.equal(await sidebarHint.locator('.ai-badge').count(), 0);
    for (const width of [390, 1440]) {
      await page.setViewportSize({width, height: 1000});
      const close = await page.locator('.fullscreen-close-button').boundingBox();
      const action = await page.locator('dialog[open] button.scaffolding-info').boundingBox();
      assert(close.y + close.height <= action.y || close.x >= action.x + action.width,
        'the fullscreen close button clears the hint action at width ' + width);
      if (width === 390) {
        const source = await page.locator('dialog[open] .fullscreen-editor').boundingBox();
        const hints = await page.locator('dialog[open] .editor-side-panel').boundingBox();
        assert(hints.y >= source.y + source.height - 1 && hints.width >= source.width - 1);
        assert(await sidebarHint.locator('.feedback-hint-text').evaluate(node =>
          node.clientWidth > 300 && node.scrollWidth <= node.clientWidth + 1));
      }
    }
    await page.locator('.fullscreen-close-button').click();
    await page.locator('.select-language-line > div:has(.flag-fill-british-blue)').click();
    await inlineHint.click();
    assert.equal(requests.length, 2, 'a new display language joins the pending hint');
    await answer(pending, 'Private diagnostic?', ['unknown-evidence']);
    const failed = page.locator('button.scaffolding-info.feedback-status--error').first();
    await failed.waitFor();
    assert(await failed.isEnabled());
    assert.equal(await failed.innerText(), 'Try hint again');
    assert(!await page.getByText('Private diagnostic?', {exact:true}).isVisible());
    await page.locator('.select-language-line > div:has(.flag-fill-german-red)').click();
    const retried = await requestAfter(() => failed.click());
    assert.equal(requests.at(-1).feedbackLanguage, 'German');
    await page.locator('button.scaffolding-info[aria-busy="true"]').first().waitFor();
    await inlineHint.click();
    assert.equal(requests.length, 3, 'the button retries; the status strip joins the pending request');
    await page.locator('.select-language-line > div:has(.flag-fill-british-blue)').click();
    const hintText = 'Dein Entwurf endet direkt nach der öffnenden Klammer von square. Was fehlt im Methodenrumpf?';
    await answer(retried, hintText);
    await page.waitForFunction(text => [...document.querySelectorAll('.scaffolding-info')].some(
      icon => icon.dataset.tooltip === '1. ' + text), hintText);
    const badge = page.locator('.feedback-panel--overview .interaction-hint-panel:visible .ai-badge').first();
    assert.equal(await badge.innerText(), 'AI');
    await inlineHint.click();
    await page.locator('.select-language-line > div:has(.flag-fill-german-red)').click();
    assert.equal(await badge.innerText(), 'KI');
    await inlineHint.click();
    assert.equal(requests.length, 3, 'switching back reuses the completed hint');
    // The overview's program card shows the unfinished draft as written.
    await page.waitForFunction(() => [...document.querySelectorAll('.editor-card .code-view')]
      .some(view => view.innerText.includes('static void square(int side) {')));
    await page.setViewportSize({width:390, height:844});
    await page.getByRole('button', {name: /Editor.*öffnen|Open editor/i}).last().click();
    const mobileHint = page.locator('dialog[open] .feedback-hint-text');
    await mobileHint.scrollIntoViewIfNeeded();
    assert.equal(await mobileHint.innerText(), '1. ' + hintText);
    assert(await mobileHint.evaluate(node => node.clientWidth > 300 && node.scrollWidth <= node.clientWidth + 1));
    await page.locator('.fullscreen-close-button').click();
    assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});

test('Java method editing and theme changes preserve source and undo history', async () => {
  const browser = await chromium.launch({chromiumSandbox: true,
    executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()});
  try {
    const page = await browser.newPage({viewport: {width: 1440, height: 1000}, colorScheme: 'light'});
    page.setDefaultTimeout(60000);
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    // Run now executes converted Python in a worker. Route that worker's runtime too.
    await page.context().route('**/*', async route => {
      const url = new URL(route.request().url());
      if (url.href.startsWith('https://cdn.jsdelivr.net/pyodide/v0.29.5/full/')) {
        const name = url.pathname.split('/').at(-1);
        return route.fulfill({body: await readFile(path.join(root, 'node_modules/pyodide', name)),
          contentType: name.endsWith('.wasm') ? 'application/wasm' : name.endsWith('.js') ? 'text/javascript' : 'application/octet-stream',
          headers: {'access-control-allow-origin': '*'}});
      }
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
    await editor.getByRole('tab', {name: 'Full Mode', exact: true}).click();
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
    await editor.getByRole('tab', {name: 'Function Mode', exact: true}).click();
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
    await editor.getByRole('tab', {name: 'Full Mode', exact: true}).click();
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
    // The class diagram is a side tab, its classes on top of each other.
    const diagramPanel = page.locator('dialog[open] .editor-side-panel');
    const openDiagram = () => diagramPanel.getByRole('tab', {name: 'Class diagram', exact: true}).click();
    await diagramPanel.getByRole('tab', {name: 'Settings', exact: true}).click();
    await editor.getByRole('tab', {name: 'Class Mode', exact: true}).click();
    assert.equal(await diagramPanel.getByRole('tab', {name: 'Class diagram', exact: true}).getAttribute('aria-selected'), 'true',
      'choosing an editing mode shows the class diagram');
    await editor.getByRole('tab', {name: 'Full Mode', exact: true}).click();
    await openDiagram();
    assert.equal(await editor.locator('.uml-class').count(), 0, 'the editor itself shows no diagram');
    const diagramEntry = label => diagramPanel.locator('.uml-entry').filter({hasText: label});
    const box = diagramPanel.locator('.uml-class').first();
    const classEntry = box.locator('.uml-class__header .uml-entry');
    const collapseClass = box.locator('.uml-class__toggle');
    if (await collapseClass.getAttribute('aria-expanded') !== 'true') await collapseClass.click();
    const expandedBox = await box.boundingBox();
    await collapseClass.click();
    assert.equal(await collapseClass.getAttribute('aria-expanded'), 'false');
    assert(await classEntry.isVisible(), 'collapsed UML retains its class title');
    assert.equal(await box.locator('.uml-class__compartment').first().isVisible(), false);
    assert((await box.boundingBox()).height < expandedBox.height, 'collapsing a class saves diagram space');
    await collapseClass.click();
    assert.equal(await collapseClass.getAttribute('aria-expanded'), 'true');
    assert(await box.locator('.uml-class__compartment').first().isVisible());
    const beforeHover = await classEntry.boundingBox();
    await classEntry.hover();
    assert.deepEqual(await classEntry.boundingBox(), beforeHover, 'UML hover preserves element geometry');
    assert.equal(await editor.locator('[role=tablist]').filter({has: editor.getByRole('tab', {name:'Java',exact:true})}).count(), 0,
      'a Java-only editor shows no language tabs');
    await diagramEntry('square(side: int)').click();
    await waitForDocumentPrefix('static void square(int side)');
    const square = await page.evaluate(() => {
      globalThis.methodNumberingView = EduSquirrelCodeMirrorLibraries.EditorView
        .findFromDOM(document.querySelector('dialog[open] .cm-editor'));
      return methodNumberingView.state.doc.toString();
    });
    assert(original.includes(stored(square)));
    await checkFirstLine(original.slice(0, original.indexOf(stored(square))).split(/\r\n|\r|\n/).length);
    await diagramEntry('+main()').click();
    await waitForDocumentPrefix(main);
    await checkFirstLine(mainFirstLine);
    assert(await page.evaluate(() => methodNumberingView === EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor'))), 'switching functions reuses the mounted function editor');
    await editor.getByRole('tab', {name: 'Full Mode', exact: true}).click();
    await waitForDocumentPrefix(original);
    assert.equal(await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString()), original,
    'diagram navigation preserves the full program');
    const boxes = await diagramPanel.locator('.uml-class').evaluateAll(nodes => nodes.map(node => node.getBoundingClientRect()));
    for (let index = 1; index < boxes.length; index++)
      assert(boxes[index].top >= boxes[index - 1].bottom - 1, 'the classes stand on top of each other');
    await page.locator('.fullscreen-close-button').click();
    await open.last().click();
    await editor.getByRole('tab', {name: 'Full Mode', exact: true}).click();
    await waitForDocumentPrefix(original);
    assert.equal(await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString()), original, 'source survives reopening');
    async function addMethod(name, withParameter, visibility) {
      const sidePanel = page.locator('dialog[open] .editor-side-panel');
      await sidePanel.getByRole('tab', {name: 'Settings', exact: true}).click();
      // The adding buttons are hidden by default.
      await sidePanel.locator('.eva-side-tab fieldset').filter({hasText: 'Buttons for adding'})
        .getByRole('radio', {name: 'Shown', exact: true}).check();
      await openDiagram();
      await diagramPanel.locator('.uml-class').filter({has: page.getByRole('button', {name:'Drawing',exact:true})}).getByRole('button', {name: 'Add method', exact: true}).click();
      // The expression's structure dialog: name, typed parameters, result and visibility.
      const dialog = page.locator('dialog[open]').filter({has: page.locator('.block-editor__structure-name')});
      await dialog.locator('.block-editor__structure-name').fill(name);
      if (withParameter) await dialog.getByRole('button', {name: 'Add parameter', exact: true}).click();
      await dialog.locator('.block-editor__visibility-select').selectOption(visibility);
      await dialog.getByRole('button', {name: 'Create', exact: true}).click();
      const modifier = visibility === 'Package' ? '' : visibility.toLowerCase() + ' ';
      await waitForDocumentPrefix(`${modifier}void ${name}(${withParameter ? 'int p1' : ''})`);
      return page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
        .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString());
    }
    assert.match(await addMethod('drawLine', true, 'Public'), /^public void drawLine\(int p1\)/);
    assert.match(await addMethod('instanceMethod', false, 'Public'), /^public void instanceMethod\(\)/);
    assert.match(await addMethod('hiddenHelper', false, 'Private'), /^private void hiddenHelper\(\)/);
    await editor.getByRole('tab', {name: 'Full Mode', exact: true}).click();
    // Structure edits write the class through BeExpression, which keeps no class modifiers.
    await waitForDocumentPrefix('class Drawing {');
    const withMethods = await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString());
    assert.match(withMethods, /static void square\(int side\)/, 'adding methods keeps the other methods of the class');
    assert.match(withMethods, /public void drawLine\(int p1\)/);
    assert.match(withMethods, /public void instanceMethod\(\)/);
    await diagramEntry('instanceMethod()').click();
    await waitForDocumentPrefix('public void instanceMethod()');
    await page.evaluate(() => {
      const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
      view.dispatch({changes: {from: view.state.doc.toString().indexOf('{') + 1, insert: '\n    Turtle.forward(7);'}});
    });
    await editor.getByRole('tab', {name: 'Full Mode', exact: true}).click();
    await waitForDocumentPrefix('class Drawing {');
    await page.waitForFunction(() => {
      const node = document.querySelector('dialog[open] .cm-editor');
      return node && EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node).state.doc.toString().includes('Turtle.forward(7);');
    });
    const edited = await page.evaluate(() => EduSquirrelCodeMirrorLibraries.EditorView
      .findFromDOM(document.querySelector('dialog[open] .cm-editor')).state.doc.toString());
    assert.match(edited, /public void drawLine\(int p1\)/);
    assert.match(edited, /private void hiddenHelper\(\)/);
    assert.match(edited, /public void instanceMethod\(\)\s*\{\s*Turtle\.forward\(7\);/,
      'method edits update the central full program and preserve other methods');
    await editor.locator('.cm-content').click();
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.insertText('class Main { static void main(String[] args) { System.out.println("first\\nsecond"); System.out.println(); Turtle.forward(20); } }');
    const sidePanel = page.locator('dialog[open] .editor-side-panel');
    await sidePanel.getByRole('tab', {name: 'Program output', exact: true}).click();
    await sidePanel.locator('.programming-execution').getByRole('button', {name:'Run',exact:true}).click();
    // Printed lines and the traced turtle call share the log in their order; the call has its own colour.
    await page.waitForFunction(() => document.querySelector('dialog[open] [role=log]')?.textContent === 'main()\nfirst\nsecond\n\nTurtle -> forward(20)\n');
    // The program's own functions (main, converted from Java) and turtle calls are traced in light grey.
    assert.deepEqual(await sidePanel.locator('[role=log] .program-console__call').allTextContents(), ['main()\n', 'Turtle -> forward(20)\n']);
    // The log streams while the program runs: an endless loop shows what it logged before Stop, which keeps it.
    await editor.locator('.cm-content').click();
    await page.keyboard.press('ControlOrMeta+a');
    await page.keyboard.insertText('class Main { static void main(String[] args) { System.out.println("tick"); Turtle.forward(5); while (true) { } } }');
    const execution = sidePanel.locator('.programming-execution');
    // Leaving the editor commits the edit, which runs the program without a click (traces run on MINOR changes).
    await sidePanel.locator('[role=log]').click();
    await page.waitForFunction(() => document.querySelector('dialog[open] [role=log]')?.textContent === 'main()\ntick\nTurtle -> forward(5)\n');
    assert(await execution.getByRole('button', {name:'Run',exact:true}).isDisabled(), 'Run waits while the program runs');
    assert(!await execution.getByRole('button', {name:'Stop',exact:true}).isDisabled(), 'the program is still running');
    await execution.getByRole('button', {name:'Stop',exact:true}).click();
    await page.waitForFunction(() => document.querySelector('dialog[open] .programming-execution button:disabled')?.textContent.includes('Stop'));
    assert.equal(await sidePanel.locator('[role=log]').textContent(), 'main()\ntick\nTurtle -> forward(5)\n', 'Stop keeps the streamed log');
    // The run is an annotation of the answer, not of the tab: leaving the tab and returning shows it again.
    await sidePanel.getByRole('tab').first().click();
    await sidePanel.getByRole('tab', {name: 'Program output', exact: true}).click();
    assert.equal(await sidePanel.locator('[role=log]').textContent(), 'main()\ntick\nTurtle -> forward(5)\n', 'the recorded trace returns with the tab');
    assert(!await editor.innerText().then(text => text.includes('This drawing uses commands that cannot be compared yet.')));
    assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});

test('language tabs follow the current draft and commit converted representations', async () => {
  const browser = await chromium.launch({chromiumSandbox: true,
    executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()});
  try {
    const page = await browser.newPage({viewport: {width: 1440, height: 1000}});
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
    await page.locator('.select-language-line > div:has(.flag-fill-british-blue)').click();
    await page.locator('.section-register .login-area').nth(1).locator('button').click();
    await page.locator('.section-block').first().click();
    const open = page.getByRole('button', {name: /Editor.*öffnen|Open editor/i}).first();
    await open.click();
    const editor = page.locator('dialog[open] .eva-editor');
    const java = editor.getByRole('tab', {name: 'Java', exact: true});
    const python = editor.getByRole('tab', {name: 'Python', exact: true});
    const snap = editor.getByRole('tab', {name: 'Snap!', exact: true});
    await java.click();
    await editor.getByRole('tab', {name: 'Full Mode', exact: true}).click();
    await editor.locator('.cm-content').waitFor();
    const readSource = () => page.evaluate(() => {
      const current = document.querySelector('dialog[open] .cm-editor');
      if (current) return EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(current).state.doc.toString();
      const fallback = document.querySelector('dialog[open] .code-mirror-editor__fallback:not([hidden])');
      return fallback?.value;
    });
    async function writeSource(code) {
      await page.evaluate(code => {
        const current = document.querySelector('dialog[open] .cm-editor');
        if (current) {
          const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(current);
          view.focus();
          view.dispatch({changes: {from: 0, to: view.state.doc.length, insert: code}});
        } else {
          const fallback = document.querySelector('dialog[open] .code-mirror-editor__fallback:not([hidden])');
          if (!fallback) throw new Error('The current draft must remain editable.');
          fallback.focus();
          fallback.value = code;
          fallback.dispatchEvent(new Event('input', {bubbles: true}));
        }
      }, code);
      await java.focus(); // Leaving the input commits its buffered text before preparing other languages.
      assert.equal(await readSource(), code);
    }
    async function checkTabs(convertible, snapConvertible = convertible) {
      await python.focus();
      await snap.focus();
      await page.waitForFunction(({convertible, snapConvertible}) => {
        const tabs = [...document.querySelectorAll('dialog[open] .eva-editor .html-tabs__list button')];
        return ['Python', 'Snap!'].every(label => {
          const tab = tabs.find(tab => tab.getAttribute('aria-label') === label);
          return tab?.getAttribute('aria-disabled') === String(!(label === 'Snap!' ? snapConvertible : convertible));
        });
      }, {convertible, snapConvertible});
      assert.equal(await java.isDisabled(), false);
      assert.equal(await python.isDisabled(), !convertible);
      assert.equal(await snap.isDisabled(), !snapConvertible);
      assert.equal(await java.getAttribute('aria-selected'), 'true');
    }
    const valid = 'public class Drawing {\n  public static void main(String[] args) {\n    Turtle.forward(12);\n  }\n}\n';
    await writeSource(valid);
    await checkTabs(true);
    const spaced = valid + '\n\t  ';
    await writeSource(spaced);
    await checkTabs(true);
    const unfinished = spaced.slice(0, spaced.lastIndexOf('}')) + '\n\t  ';
    await writeSource(unfinished);
    await checkTabs(false);
    await page.locator('.fullscreen-close-button').click();
    await open.click();
    assert.equal(await readSource(), unfinished, 'an unfinished class survives closing and reopening');
    await checkTabs(false);
    await writeSource(spaced);
    await checkTabs(true);
    const instanceMain = spaced.replace('public static void main', 'public void main');
    await writeSource(instanceMain);
    // Instance main is an ordinary method: its array parameter becomes a typed list in Python.
    await checkTabs(true, false);
    const instanceOnly = instanceMain.replace('void main(String[] args)', 'void draw()');
    await writeSource(instanceOnly);
    // A parameter-free instance method is representable in Python; Snap has no class blocks.
    await checkTabs(true, false);
    await writeSource(spaced);
    await checkTabs(true);
    await page.evaluate(({valid, unfinished}) => {
      const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
      for (const source of [unfinished, valid, unfinished, valid])
        view.dispatch({changes: {from: 0, to: view.state.doc.length, insert: source}});
    }, {valid: spaced, unfinished});
    await checkTabs(true);
    assert.equal(await readSource(), spaced, 'rapid invalid and valid drafts retain the latest exact source');
    await java.focus();
    await page.keyboard.press('ArrowLeft');
    assert.equal(await page.evaluate(() => document.activeElement?.getAttribute('aria-label')), 'Python');
    assert.equal(await java.getAttribute('aria-selected'), 'true');
    await python.click();
    await page.waitForFunction(() => document.querySelector('dialog[open] [role="tab"][aria-label="Python"]')?.getAttribute('aria-selected') === 'true');
    assert.equal(await python.getAttribute('role'), 'tab');
    assert.equal(await python.getAttribute('aria-pressed'), null);
    assert.equal(await editor.locator('.html-tabs__list').first().getAttribute('role'), 'tablist');
    assert.equal(await python.getAttribute('aria-selected'), 'true');
    await java.click();
    await page.waitForFunction(() => document.querySelector('dialog[open] button[aria-label="Java"]')?.getAttribute('aria-selected') === 'true');
    await editor.getByRole('tab', {name: 'Full Mode', exact: true}).click();
    assert.match(await readSource(), /Turtle\.forward\(12\);/, 'returning to Java uses the converted program in the central answer');
    assert.match(await readSource(), /void main\s*\(/, "the entry point survives without replaying the original Java wrapper");
    await checkTabs(true);
    await page.locator('.fullscreen-close-button').click();
    assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});
