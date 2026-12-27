import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test, {after, before} from 'node:test';
import {chromium} from 'playwright';
import {chooseHumanLanguage, chooseSection, currentSectionTitle, openRailMenu} from './workbook-navigation.mjs';
import {siteFile} from './site-files.mjs';

// monks-workbook-solution.browser.test.mjs solves every task; these tests cover what solving does not and needs a real
// browser for: navigation and scrolling, mouse connections, image decoding, native editors and Snap!. Session files are tested in sbt
// (SessionFileJourneySpec) and their download in account-session.browser.test.mjs.
// Grading and the marks of wrong answers are tested in sbt (MonksWorkbookSpec, CheckReportSpec, AssignmentInteractionSpec,
// AnswerTableInteractionSpec).
const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png','.jpg':'image/jpeg'};
const readMap = file => readFile(path.join(root, 'resources/languageMaps/eva', file), 'utf8').then(JSON.parse);
const [labels, basic, editorLabels] = await Promise.all(
  ['monksWorkbook/map-de.json', 'basic/map-de.json', 'interactionEditor/map-de.json'].map(readMap));

// The tests share one local session in the German monk workbook and run in order.
let browser, page;
const errors = [];
const showSection = key => chooseSection(page, sections => sections.filter({hasText: labels[key]}));
before(async () => {
  browser = await chromium.launch({chromiumSandbox:true, executablePath:process.env.CHROMIUM_PATH || chromium.executablePath()});
  page = await browser.newPage({viewport:{width:1440,height:1000}});
  page.setDefaultTimeout(60000);
  page.on('pageerror', error => errors.push(error.message));
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin !== origin) return route.abort();
    const file = siteFile(root, decodeURIComponent(url.pathname).slice(1)) ?? path.join(root, 'missing');
    if (!file.startsWith(root + path.sep)) return route.abort();
    try { await route.fulfill({body:await readFile(file),contentType:mime[path.extname(file)] || 'application/octet-stream'}); }
    catch { await route.fulfill({status:404,body:'Not found'}); }
  });
  await routeCodeMirrorBundle(page);
  await page.goto(origin + '/homepage/workbook/monks/');
  await page.locator('.section-register .login-area').nth(1).locator('button').click();
  await chooseHumanLanguage(page, 'German');
});
after(async () => {
  await browser?.close();
});

const rail = () => page.getByRole('navigation', {name: basic['JumpRail-Navigation']});
/** Waits until the element lies in the viewport, below the header. */
const revealed = async elementId => {
  await page.locator(`[data-element-id="${elementId}"]`).first().waitFor();
  await page.waitForFunction(id => {
    const element = document.querySelector(`[data-element-id="${id}"]`);
    const top = element.getBoundingClientRect().top;
    return top >= document.querySelector('.workbook-header').getBoundingClientRect().bottom - 1 && top < innerHeight / 2;
  }, elementId);
};

test('from the last section, the jump rail reveals the workbook\'s first unfinished interaction', async () => {
  await showSection('finishTitle');
  await rail().getByRole('button', {name: basic['JumpRail-ToNextOpen']}).click();
  assert.notEqual(await currentSectionTitle(page), labels.finishTitle);
  const firstOpen = await page.locator('.workbook-jump-target').getAttribute('data-element-id');
  assert.ok(firstOpen, 'the revealed interaction is marked');
  await revealed(firstOpen);
});

test('a task\'s point in the section menu reveals that task', async () => {
  const tasks = page.locator('.workbook-body .container-exercise:has(.interaction-element)');
  assert.ok(await tasks.count() > 1, 'the section has several tasks');
  const last = tasks.last();
  const title = (await last.getByRole('heading').first().textContent()).trim();
  await (await openRailMenu(page, 'sections')).getByRole('navigation', {name: basic['WorkbookNavigation-Sections']})
    .getByRole('button', {name: title}).last().click();
  await revealed(await last.getAttribute('data-element-id'));
  assert.deepEqual(errors, []);
});

test('matching items connect by clicks in either order and by dragging; a connection can be removed', async () => {
  await showSection('sec1Title');
  const matching = page.locator('.interaction-element:has(.matching-interaction)').first();
  const left = matching.locator('.matching-item--left');
  const right = matching.locator('.matching-item--right');
  for (const [row, category] of [1, 2, 0, 3].entries()) {
    const [first, second] = row === 3 ? [right.nth(category), left.nth(row)] : [left.nth(row), right.nth(category)];
    await first.click();
    await second.click();
  }
  await right.nth(4).dragTo(left.nth(4));
  assert.equal(await matching.locator('.matching-line').count(), 5);
  await matching.locator('.matching-remove').first().click();
  assert.equal(await matching.locator('.matching-line').count(), 4);
});

test('the call stack figure, an SVG data URL, is decoded by the browser', async () => {
  await showSection('sec1Title');
  const figure = page.locator('[data-element-id="monks-image-callstack"] img');
  await figure.waitFor();
  await page.waitForFunction(img => img.complete && img.naturalWidth > 0, await figure.elementHandle());
});

test('clicking the code of a Java variant selects its option', async () => {
  await showSection('sec2Title');
  const program = page.locator('.choice-interaction .code-view').first();
  await program.locator('.cm-line').nth(3).waitFor();
  await program.click();
  assert(await program.locator('xpath=ancestor::label').locator('input').isChecked());
});

const openEditor = () => page.locator('.workbook-body').getByRole('button', {name:/Editor.*öffnen|Open editor|^Bearbeiten$|^Edit$/i}).first().click();
const dialog = () => page.locator('dialog[open]');
const code = () => dialog().locator('.cm-content:visible');
const codeText = () => code().evaluate(node => EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node).state.doc.toString());

test('an edit of the selected Java main method survives a Snap! round trip and reopening the editor', async () => {
  await showSection('sec3Title');
  await openEditor();
  await dialog().getByRole('tab', {name:'Java',exact:true}).click();
  await code().waitFor();
  assert.match(await codeText(), /Turtle\.turnLeft\(90\)/);
  await code().fill('public static void main(String[] args) {\nTurtle.forward(60);\nTurtle.turnLeft(90);\nTurtle.forward(20);\n' +
    'Turtle.turnLeft(90);\nTurtle.forward(60);\nTurtle.turnLeft(90);\nTurtle.forward(20);\n}');
  await dialog().getByRole('tab', {name:'Snap!',exact:true}).click();
  await dialog().getByRole('tab', {name:'Java',exact:true}).click();
  await code().waitFor();
  assert.match(await codeText(), /Turtle\.(left|turnLeft)\(90/);
  await page.locator('.fullscreen-close-button').click();
  await openEditor();
  await dialog().getByRole('tab', {name:'Java',exact:true}).click();
  await code().waitFor();
  assert.match(await codeText(), /Turtle\.forward\(60/);
  await page.locator('.fullscreen-close-button').click();
});

test('a Python block being typed stays as typed, without pass, and reaches the overview and the Java answer', async () => {
  await showSection('sec3Title');
  await openEditor();
  // Switching from Java generates the Python tab from the Java answer, which shows valid Python with pass.
  await dialog().getByRole('tab', {name:'Python',exact:true}).click();
  await dialog().getByRole('tab', {name:editorLabels['CodeComponentEditor-ModeClass'],exact:true}).click();
  await code().waitFor();
  const typed = 'import turtle\n\ndef main():\n    turtle.forward(60)\n    if 1 > 0:\n        ';
  await code().fill(typed);
  // Once the editor has written the draft into the answer, the overview's program card behind the editor shows it.
  await page.waitForFunction(() => [...document.querySelectorAll('.element-card-content .code-view')]
    .some(view => !view.closest('dialog') && view.innerText.includes('if 1 > 0:')));
  assert.equal(await codeText(), typed, 'the typed text stays, without pass');
  await dialog().getByRole('tab', {name:'Java',exact:true}).click();
  await code().waitFor();
  await page.waitForFunction(() => {
    const node = document.querySelector('dialog[open] .cm-content');
    return node && /if \(1 > 0\)/.test(EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node).state.doc.toString());
  });
  await page.locator('.fullscreen-close-button').click();
  assert.deepEqual(errors, []);
});
