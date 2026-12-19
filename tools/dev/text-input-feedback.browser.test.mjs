import {readCommandRequest} from './command-request.mjs';
import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test, {after, before} from 'node:test';
import {chromium} from 'playwright';
import {chooseHumanLanguage, chooseSection} from './workbook-navigation.mjs';
import {siteFile} from './site-files.mjs';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const prefix = '/edusquirrel-workbook/';
const mime = {'.html':'text/html', '.js':'text/javascript', '.css':'text/css',
  '.json':'application/json', '.svg':'image/svg+xml', '.png':'image/png'};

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
      const prompt = JSON.parse(command.json.prompt);
      requests.push(prompt);
      // The first grading response lacks its classification marker; the correction request adds it.
      if (prompt.originalRequest) return reply(route, command, 'PARTIALL_CORRECT');
      if (prompt.hints) return reply(route, command, 'Wann werden keine Karten mehr weitergegeben?');
      return reply(route, command, 'Deine Begründung passt.');
    }
    if (url.origin !== origin || !url.pathname.startsWith(prefix)) return route.abort();
    const relative = decodeURIComponent(url.pathname.slice(prefix.length));
    if (relative.split('/').includes('..')) return route.abort();
    const file = siteFile(root, relative) ?? path.join(root, 'missing');
    try {await route.fulfill({body:await readFile(file),contentType:mime[path.extname(file)] || 'application/octet-stream'});}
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
  // The shared feedback panel below the exercise holds results and hints.
  feedback = exercise.locator('.feedback-panel');
  await input.fill(answer);
});
after(() => browser?.close());

test('the hint icon asks the backend for a hint on the answer, which appears below the exercise', async () => {
  await exercise.locator('.interaction-element-info .scaffolding-info').click();
  await feedback.locator('.interaction-hint-panel .feedback-text').getByText('Wann werden keine Karten mehr weitergegeben?', {exact: true}).waitFor();
  assert.equal(requests.at(-1).answer, answer);
});

test('the check icon asks the backend for an assessment, whose feedback and result appear below the exercise', async () => {
  await feedback.locator('button.feedback-details-toggle').click();
  await exercise.locator('.interaction-element-info .grading-info').click();
  await feedback.getByText('Deine Begründung passt.', {exact: true}).waitFor();
  await feedback.locator('.feedback-entry.feedback-status--partial').waitFor();
  assert.equal(requests.filter(prompt => !prompt.hints).at(0).answer, answer);
  assert.deepEqual(errors, []);
});
