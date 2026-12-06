import {readCommandRequest} from './command-request.mjs';
import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {after, before, test} from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const germanEditorLabels = JSON.parse(await readFile(path.join(root, 'resources/languageMaps/eva/interactionEditor/map-de.json'), 'utf8'));
const origin = 'http://localhost:9000';
const prefix = '/edusquirrel-workbook/';
const mime = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css',
  '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png'};

// What Java hints need a real browser for: the page flow from a draft typed in the native editor to a hint requested
// after closing it, and a pending hint outliving the editor. Their logic is tested in sbt: ProgrammingHintScaffolderSpec
// (the prompt, reuse of a stored hint, rejected replies) and FeedbackControlSpec (pending hints across display-language
// changes, explicit retries). The tests share one page and run in order.

let browser, page, inlineHint, pending;
const errors = [], requests = [], arrivals = [];
const policy = {hold: false};
const headers = {'access-control-allow-origin': origin, 'access-control-allow-credentials': 'true',
  'access-control-allow-methods': 'POST, OPTIONS', 'access-control-allow-headers': 'Content-Type, Authorization, Content-Encoding'};
const draft = 'class Drawing {\n  static void square(int side) {';
const openEditor = () => page.getByRole('button', {name: /Editor.*öffnen|Open editor/i}).last().click();
const closeEditor = () => page.locator('.fullscreen-close-button').click();
const shownHint = text => page.waitForFunction(text => [...document.querySelectorAll('.scaffolding-info')]
  .some(icon => icon.dataset.tooltip?.includes(text)), text);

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

before(async () => {
  browser = await chromium.launch({chromiumSandbox: true, executablePath: process.env.CHROMIUM_PATH || chromium.executablePath()});
  page = await browser.newPage({viewport: {width: 1440, height: 1000}});
  page.setDefaultTimeout(60000);
  page.on('pageerror', error => errors.push(error.message));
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
  inlineHint = page.locator('.scaffolding-info').first();
});
after(async () => {
  await browser?.close();
});

test('a hint requested on the page is shown there', async () => {
  assert.equal(requests.length, 0);
  await inlineHint.click();
  await shownHint('Wo beginnt dein Programm?');
  assert.equal(requests.length, 1);
});

test('a hint requested after closing the editor holds the draft typed in it', async () => {
  await openEditor();
  const editor = page.locator('dialog[open] .eva-editor');
  const classMode = editor.getByRole('tab', {name: germanEditorLabels['CodeComponentEditor-ModeClass'], exact: true});
  await classMode.click();
  await editor.locator('.cm-content').click();
  await page.keyboard.press('ControlOrMeta+A');
  await page.keyboard.insertText(draft);
  policy.hold = true;
  // Feedback is owned by the workbook renderer, independently of the editor.
  await closeEditor();
  pending = await requestAfter(() => inlineHint.click());
  assert.equal(requests.length, 2);
  assert.equal(requests.at(-1).source.code, draft);
  assert.equal(requests.at(-1).feedbackLanguage, 'German');
});

test('a pending hint cannot be requested again, also from the reopened editor', async () => {
  assert(await page.locator('button.scaffolding-info[aria-busy="true"]').first().isDisabled());
  await openEditor();
  await page.locator('dialog[open] button.scaffolding-info').waitFor();
  assert(await page.locator('dialog[open] button.scaffolding-info').isDisabled());
  await closeEditor();
});

test('a rejected hint can be retried from the page', async () => {
  // The reply cites evidence the prompt does not have, so it is rejected.
  await answer(pending, 'Private diagnostic?', ['unknown-evidence']);
  const failed = page.locator('button.scaffolding-info.feedback-status--error').first();
  await failed.waitFor();
  assert(await failed.isEnabled());
  pending = await requestAfter(() => failed.click());
  assert.equal(requests.length, 3);
  await page.locator('button.scaffolding-info[aria-busy="true"]').first().waitFor();
});

test('the editor shows the hint completed while it was closed', async () => {
  const hintText = 'Dein Entwurf endet direkt nach der öffnenden Klammer von square. Was fehlt im Methodenrumpf?';
  await answer(pending, hintText);
  await shownHint(hintText);
  await openEditor();
  await page.waitForFunction(text => document.querySelector('dialog[open] .feedback-hint-text')?.textContent.includes(text), hintText);
  await closeEditor();
  assert.deepEqual(errors, []);
});
