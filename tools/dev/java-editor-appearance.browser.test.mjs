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
    const page = await browser.newPage({viewport: {width: 1440, height: 1000}});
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
    await editor.getByRole('tab', {name: germanEditorLabels['CodeComponentEditor-ModeClass'], exact: true}).waitFor();
    assert.equal(await editor.getByRole('tab', {name:'Java',exact:true}).count(), 0);
    await editor.getByRole('tab', {name: germanEditorLabels['CodeComponentEditor-ModeClass'], exact: true}).click();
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
    await page.getByRole('button', {name: /Editor.*öffnen|Open editor/i}).last().click();
    const sidebarHint = page.locator('dialog[open] .side-panel-hints');
    await sidebarHint.locator('.feedback-icon-spin').waitFor();
    assert(await page.locator('dialog[open] button.scaffolding-info').isDisabled());
    assert.equal(await sidebarHint.locator('.ai-badge').count(), 0);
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
    await page.getByRole('button', {name: /Editor.*öffnen|Open editor/i}).last().click();
    assert.equal(await page.locator('dialog[open] .feedback-hint-text').innerText(), '1. ' + hintText, 'the editor shows the completed hint');
    await page.locator('.fullscreen-close-button').click();
    assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});
