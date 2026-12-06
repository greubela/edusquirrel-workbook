import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {mkdtemp, readFile, rm} from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import test, {after, before} from 'node:test';
import {chromium} from 'playwright';

// monks-workbook-solution.browser.test.mjs solves every task; these tests cover what solving does not:
// navigation, wrong and partial answers, layout, editor drafts and session files.
const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png','.jpg':'image/jpeg'};
const readMap = file => readFile(path.join(root, 'resources/languageMaps/eva', file), 'utf8').then(JSON.parse);
const [labels, basic, login, editorLabels] = await Promise.all(
  ['monksWorkbook/map-de.json', 'basic/map-de.json', 'login/map-de.json', 'interactionEditor/map-de.json'].map(readMap));

/** Empties the browser's interaction history store, so that only the uploaded file can restore answers. */
function clearStoredHistories(page) {
  return page.evaluate(() => new Promise((resolve, reject) => {
    const open = indexedDB.open('EvaDidInteractionDB', 1);
    open.onerror = () => reject(open.error);
    open.onsuccess = () => {
      const db = open.result, transaction = db.transaction('variableHistoryStore', 'readwrite');
      transaction.objectStore('variableHistoryStore').clear();
      transaction.oncomplete = () => { db.close(); resolve(); };
      transaction.onabort = () => reject(transaction.error);
    };
  }));
}

// The tests share one local session in the German monk workbook and run in order; the last one logs out.
let browser, page, downloads;
const errors = [];
const section = key => page.locator('.section-block').filter({hasText: labels[key]});
before(async () => {
  browser = await chromium.launch({chromiumSandbox:true, executablePath:process.env.CHROMIUM_PATH || chromium.executablePath()});
  downloads = await mkdtemp(path.join(os.tmpdir(), 'session-file-'));
  page = await browser.newPage({viewport:{width:1440,height:1000}, acceptDownloads:true});
  page.setDefaultTimeout(60000);
  page.on('pageerror', error => errors.push(error.message));
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin !== origin) return route.abort();
    const file = path.resolve(root, '.' + decodeURIComponent(url.pathname) + (url.pathname.endsWith('/') ? 'index.html' : ''));
    if (!file.startsWith(root + path.sep)) return route.abort();
    try { await route.fulfill({body:await readFile(file),contentType:mime[path.extname(file)] || 'application/octet-stream'}); }
    catch { await route.fulfill({status:404,body:'Not found'}); }
  });
  await routeCodeMirrorBundle(page);
  await page.goto(origin + '/homepage/monksWorkbook/');
  await page.locator('.section-register .login-area').nth(1).locator('button').click();
  await page.locator('.select-language-line > div:has(.flag-fill-german-red)').click();
  assert.equal(await page.locator('.section-block').count(), 6);
});
after(async () => {
  await browser?.close();
  if (downloads) await rm(downloads, {recursive:true, force:true});
});

test('the jump rail lists the section\'s exercises and finds the next unfinished interaction in any section', async () => {
  const rail = page.getByRole('navigation', {name: basic['JumpRail-Navigation']});
  const activeSection = () => page.locator('.section-block.active .section-block-description').textContent();
  // The revealed element lies in the viewport, below the sticky header.
  const revealed = async elementId => {
    const target = page.locator(`[data-element-id="${elementId}"]`).first();
    await target.waitFor();
    await page.waitForFunction(id => {
      const element = document.querySelector(`[data-element-id="${id}"]`);
      const top = element.getBoundingClientRect().top;
      return top >= document.querySelector('.workbook-header').getBoundingClientRect().bottom - 1 && top < innerHeight / 2;
    }, elementId);
  };

  // From the last section, the next unfinished interaction is the first one of the workbook.
  await section('finishTitle').click();
  const next = rail.getByRole('button', {name: basic['JumpRail-ToNextOpen']});
  await next.click();
  const firstSection = await activeSection();
  assert.notEqual(firstSection, labels.finishTitle);
  const firstOpen = await page.locator('.workbook-jump-target').getAttribute('data-element-id');
  assert.ok(firstOpen, 'the revealed interaction is highlighted');
  await revealed(firstOpen);

  // The list holds the current section's exercise containers; choosing one reveals it and closes the list.
  const toggle = rail.getByRole('button', {name: basic['JumpRail-ToExercise']});
  await toggle.click();
  const menu = rail.getByRole('menu');
  const items = menu.getByRole('menuitem');
  const containerIds = await page.locator('.workbook-body .container-exercise').evaluateAll(nodes => nodes.map(node => node.dataset.elementId));
  assert.equal(await items.count(), containerIds.length);
  assert.ok(containerIds.length > 1, 'the section has several exercises');
  await items.last().click();
  assert.equal(await toggle.getAttribute('aria-expanded'), 'false');
  await revealed(containerIds.at(-1));

  // Escape and outside clicks close the list.
  await toggle.click();
  await menu.waitFor();
  await page.keyboard.press('Escape');
  await menu.waitFor({state: 'hidden'});
  await toggle.click();
  await page.locator('.workbook-title-line').click();
  await menu.waitFor({state: 'hidden'});
  assert.deepEqual(errors, []);
});

test('the reset button of an exercise\'s info strip writes its default answer', async () => {
  await section('sec1Title').click();
  const table = page.locator('.interaction-element:has(.answer-table)').first();
  const cell = table.locator('input[type=text]').first();
  await cell.fill('7');
  await cell.blur();
  const reset = table.locator('.interaction-element-info .reset-info');
  assert.equal(await reset.getAttribute('data-tooltip'), basic['InteractionInfo-ResetTooltip']);
  await reset.click();
  await page.waitForFunction(element => element.value === '', await cell.elementHandle());
});

test('monk tasks mark partial answers, connect matchings and keep editor drafts across languages', async () => {
  await section('sec1Title').click();
  // Overview results stay collapsed until expanded manually.
  const expand = async exercise => {
    assert(await exercise.locator('.feedback-details').isHidden());
    await exercise.locator('button.feedback-details-toggle').click();
  };
  const check = exercise => exercise.locator('button.feedback-action--primary').click();
  const multiple = page.locator('.interaction-element:has(.choice-interaction input[type=checkbox])').first();
  await expand(multiple);
  // What the head monk needs to know: options 2, 4 and 6 are correct; two of them are a partial answer.
  for (const index of [1, 3]) await multiple.locator('input[type=checkbox]').nth(index).check();
  await check(multiple);
  await multiple.locator('.feedback-entry.feedback-status--partial').waitFor();
  const table = page.locator('.interaction-element:has(.answer-table)').first();
  await expand(table);
  await table.locator('input[type=text]').first().fill('3');
  await table.locator('input[type=text]').nth(1).fill('4');
  await check(table);
  await table.locator('.feedback-score-chip').getByText('1/4', {exact:true}).waitFor();
  assert.equal(await table.locator('td.answer-part--wrong').count(), 1, 'only the filled wrong cell is marked');
  // The monks' actions as a matching: connections by clicking both items in either order, one by dragging from the right.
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
  await expand(matching);
  await check(matching);
  await matching.locator('.feedback-score-chip').getByText('1/1', {exact:true}).waitFor();
  await matching.locator('.matching-remove').first().click();
  assert.equal(await matching.locator('.matching-line').count(), 4);
  // The call stack figure is an SVG data URL that the browser can decode; it spans the text width of its exercise.
  const figure = page.locator('[data-element-id="monks-image-callstack"] img');
  await figure.waitFor();
  assert(await figure.evaluate(img => img.complete && img.naturalWidth > 0), 'call stack figure renders');
  const figureWidth = await figure.evaluate(img => img.getBoundingClientRect().width);
  assert(figureWidth > 720, `figure grows beyond its natural width: ${figureWidth}`);
  await section('sec2Title').click();
  await page.locator('.answer-table thead th').getByText('Zeitpunkt', {exact:true}).waitFor();
  // The Java variants are Java-only code: shown line by line; clicking the code selects its option.
  const program = page.locator('.choice-interaction .code-view').first();
  await program.locator('.cm-line').nth(3).waitFor();
  await program.click();
  assert(await program.locator('xpath=ancestor::label').locator('input').isChecked(), 'clicking the code selects its option');
  await section('sec3Title').click();
  const open = () => page.locator('.workbook-body').getByRole('button', {name:/Editor.*öffnen|Open editor/i}).first();
  await open().click();
  const dialog = page.locator('dialog[open]');
  await dialog.getByRole('tab', {name:'Java',exact:true}).click();
  // Edit the selected main method; the edit survives a Snap! round trip and reopening the editor.
  const code = dialog.locator('.cm-content:visible');
  const codeText = () => code.evaluate(node => EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node).state.doc.toString());
  await code.waitFor();
  assert.match(await codeText(), /Turtle\.turnLeft\(90\)/);
  await code.fill('public static void main(String[] args) {\nTurtle.forward(60);\nTurtle.turnLeft(90);\nTurtle.forward(20);\n' +
    'Turtle.turnLeft(90);\nTurtle.forward(60);\nTurtle.turnLeft(90);\nTurtle.forward(20);\n}');
  await dialog.getByRole('tab', {name:'Snap!',exact:true}).click();
  await dialog.getByRole('tab', {name:'Java',exact:true}).click();
  await code.waitFor();
  assert.match(await codeText(), /Turtle\.(left|turnLeft)\(90/);
  await page.locator('.fullscreen-close-button').click();
  await open().click();
  await dialog.getByRole('tab', {name:'Java',exact:true}).click();
  await code.waitFor();
  assert.match(await codeText(), /Turtle\.forward\(60/);
  // Python: a block being typed gets no automatic pass and stays as typed.
  // (Switching from Java generates the Python tab from the Java answer, which shows valid Python with pass.)
  await dialog.getByRole('tab', {name:'Python',exact:true}).click();
  await dialog.getByRole('tab', {name:editorLabels['CodeComponentEditor-ModeClass'],exact:true}).click();
  await code.waitFor();
  const typed = 'import turtle\n\ndef main():\n    turtle.forward(60)\n    if 1 > 0:\n        ';
  await code.fill(typed);
  // Once the editor has written the draft into the answer, the overview's program card behind the editor shows it.
  await page.waitForFunction(() => [...document.querySelectorAll('.editor-card .code-view')]
    .some(view => !view.closest('dialog') && view.innerText.includes('if 1 > 0:')));
  assert.equal(await codeText(), typed, 'the typed text stays, without pass');
  await dialog.getByRole('tab', {name:'Java',exact:true}).click();
  await code.waitFor();
  await page.waitForFunction(() => {
    const node = document.querySelector('dialog[open] .cm-content');
    return node && /if \(1 > 0\)/.test(EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node).state.doc.toString());
  });
  assert.match(await codeText(), /if \(1 > 0\)/, 'the Python block reached the Java answer');
  await page.locator('.fullscreen-close-button').click();
  assert.deepEqual(errors, []);
});

test('monk answers saved to a session file are restored by uploading it after logout', async () => {
  const openStories = () => section('sec1Title').click();
  const options = () => page.locator('.interaction-element:has(.choice-interaction input[type=radio])').first().locator('input[type=radio]');
  const menuButton = page.locator('.workbook-user-menu-button');
  const menuItem = name => page.getByRole('menuitem', {name, exact:true});

  // Session connections and the full reset are hidden unless the menu is opened with Shift.
  await menuButton.click();
  await menuItem(basic['UserMenu-Logout']).waitFor();
  for (const hidden of ['Session connections', basic['UserMenu-ResetAllData']])
    assert.equal(await page.locator('.dropdown-menu-item').filter({hasText: hidden}).isHidden(), true, `${hidden} is hidden`);
  await menuButton.click();
  await menuButton.click({modifiers:['Shift']});
  await menuItem('Session connections').waitFor();
  await menuItem(basic['UserMenu-ResetAllData']).waitFor();
  await menuButton.click();

  await openStories();
  await options().nth(1).check();
  assert(await options().nth(1).isChecked());

  await menuButton.click();
  const saving = page.waitForEvent('download');
  await menuItem(basic['UserMenu-DownloadEverything']).click();
  const sessionFile = path.join(downloads, (await saving).suggestedFilename());
  await (await saving).saveAs(sessionFile);
  const session = JSON.parse(await readFile(sessionFile, 'utf8'));
  assert(session.knownUsageData.length > 0, 'the session file holds the workbook histories');

  if (!await menuItem(basic['UserMenu-Logout']).isVisible()) await menuButton.click();
  const loggingOut = page.waitForEvent('download');
  await menuItem(basic['UserMenu-Logout']).click();
  await loggingOut;
  await page.locator('.container-login').waitFor();
  await clearStoredHistories(page);

  const choosing = page.waitForEvent('filechooser');
  await page.locator('.container-login').getByRole('button', {name:login.buttonLocalUpload, exact:true}).first().click();
  await (await choosing).setFiles(sessionFile);
  await page.locator('.container-login').waitFor({state:'detached'});
  await page.locator('.select-language-line > div:has(.flag-fill-german-red)').click();
  await openStories();
  await page.waitForFunction(() => document.querySelectorAll('.choice-interaction input[type=radio]')[1]?.checked);
  assert.equal(await options().nth(0).isChecked(), false);
  assert.equal(await options().nth(1).isChecked(), true, 'the uploaded session restores the answer');
  assert.deepEqual(errors, []);
});
