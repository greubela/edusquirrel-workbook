import {readCommandRequest} from './command-request.mjs';
import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test, {after, before} from 'node:test';
import {chromium} from 'playwright';
import {chooseHumanLanguage, chooseSection} from './workbook-navigation.mjs';
import {serveFile, siteFile} from './site-files.mjs';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const prefix = '/edusquirrel-workbook/';

// What the LLM-graded text answer needs a real browser for: the whole page flow from the exercise's icons through the
// backend command to the feedback below the exercise. Requests, the classification retry, shared pending requests,
// language changes and feedback of changed answers are tested in sbt: TextInputWithScaffoldingAndGradingSpec,
// FeedbackControlSpec, TextInputFeedbackRendererSpec, InteractionFeedbackViewsSpec. The tests share one page.
let browser, page, exercise, input, feedback;
const errors = [], requests = [];
const headers = {'access-control-allow-origin':origin, 'access-control-allow-credentials':'true',
  'access-control-allow-methods':'POST, OPTIONS', 'access-control-allow-headers':'Content-Type, Authorization, Content-Encoding'};
async function reply(route, command, value) {
  const now = '2026-10-24T12:00:00.000000000Z';
  await route.fulfill({headers,contentType:'application/json',body:JSON.stringify({
    timestamps:{timestampReceived:now,timestampStarted:now,timestampFinished:now},
    result:[1,{json:JSON.stringify(value),classSimpleName:'String'}],
    receivedExecutionCommand:command,additionalOutput:{loggerOut:'',loggerError:''}
  })});
}
const answer = 'Die Rekursion endet, wenn das Tablett leer ist.';

before(async () => {
  browser = await chromium.launch({chromiumSandbox:true, executablePath:process.env.CHROMIUM_PATH || chromium.executablePath()});
  page = await browser.newPage({viewport:{width:1440,height:1000}});
  page.setDefaultTimeout(60000);
  page.on('pageerror', error => errors.push(error.message));
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.pathname === '/executeCommand') {
      if (route.request().method() === 'OPTIONS') return route.fulfill({status:204,headers});
      const command = readCommandRequest(route.request());
      if (command.name !== 'feedback-llm-request') return route.abort();
      // A grading sends its prompt as the one message; a hint sends the task's chat.
      const messages = command.json.history.messages.map(message => message.text);
      if (messages.length > 1) {
        requests.push({chat: messages});
        return reply(route, command, 'Wann werden keine Karten mehr weitergegeben?');
      }
      const prompt = JSON.parse(messages[0]);
      requests.push(prompt);
      // The first grading response lacks its classification marker; the correction request adds it.
      if (prompt.originalRequest) return reply(route, command, 'PARTIALL_CORRECT');
      return reply(route, command, 'Deine Begründung passt.');
    }
    if (url.origin !== origin || !url.pathname.startsWith(prefix)) return route.abort();
    const relative = decodeURIComponent(url.pathname.slice(prefix.length));
    if (relative.split('/').includes('..')) return route.abort();
    const file = siteFile(root, relative) ?? path.join(root, 'missing');
    try {await serveFile(route, file);}
    catch {await route.fulfill({status:404,body:'Not found'});}
  });
  await routeCodeMirrorBundle(page);
  await page.goto(origin + prefix + 'homepage/workbook/design/');
  // Start local usage explicitly: there is no default user.
  await page.locator('.section-register .login-area').nth(1).locator('button').click();
  await chooseHumanLanguage(page, 'German');
  const feedbackTitle = JSON.parse(await readFile(path.join(root, 'resources/languageMaps/eva/testWorkbook/map-de.json'), 'utf8')).sec7;
  await chooseSection(page, sections => sections.filter({hasText:feedbackTitle}));
  exercise = page.locator('.interaction-element').filter({has:page.locator('.text-input-feedback')});
  input = exercise.locator('.text-input-feedback textarea');
  // The row a rail entry opens below the exercise holds results and hints.
  feedback = exercise.locator('.interaction-drawer');
  await input.fill(answer);
});
after(() => browser?.close());

test('asking the AI opens the task chat, whose hint on the answer appears in the chat and below the exercise', async () => {
  await exercise.locator('.interaction-rail__entry[data-row="hint"]').click();
  await feedback.locator('.interaction-drawer__column:nth-child(3) button').click();
  const chat = page.getByRole('dialog');
  await chat.getByRole('button', {name: 'Hinweis zum aktuellen Stand', exact: true}).click();
  await chat.locator('.task-chat__bubble').getByText('Wann werden keine Karten mehr weitergegeben?', {exact: true}).waitFor();
  assert.ok(requests.at(-1).chat.some(text => text.includes(answer)));
  await chat.getByRole('button', {name: 'Schließen', exact: true}).click();
  await feedback.locator('.feedback-hint-text').getByText('Wann werden keine Karten mehr weitergegeben?', {exact: true}).waitFor();
});

test('the Test row asks the backend for an assessment, whose feedback and result appear below the exercise', async () => {
  await exercise.locator('.interaction-rail__entry[data-row="test"]').click();
  await feedback.locator('button.feedback-action--primary').click();
  // The result lists its tests while hovered.
  await feedback.locator('button.feedback-bar-result').first().hover();
  await feedback.getByText('Deine Begründung passt.', {exact: true}).waitFor();
  await feedback.locator('.feedback-entry.feedback-status--partial').waitFor();
  assert.equal(requests.filter(prompt => !prompt.chat).at(0).answer, answer);
  assert.deepEqual(errors, []);
});
