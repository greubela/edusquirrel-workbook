import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {after, before, test} from 'node:test';
import {chromium} from 'playwright';
import {chooseProgrammingLanguage, chooseSection, humanLanguageFlag} from './workbook-navigation.mjs';
import {siteFile} from './site-files.mjs';

// What code views need a real browser for: the page's scroll position while Snap! previews are drawn, and enlarging
// framed content (a popover in the top layer). Which code a view shows is tested in sbt: CodeViewSpec (offered and chosen languages, authored code), LanguageMapSpec (code per
// human and programming language) and WorkbookContentViewSpec.

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};

let browser, page;
const errors = [];
// The program previews: an exercise's program, not the program of a find-line exercise, whose statements are chosen by
// clicking, nor code written into a text.
const editorLabels = JSON.parse(await readFile(path.join(root, 'resources/languageMaps/eva/interactionEditor/map-en.json'), 'utf8'));
const previews = () => page.locator('.workbook-body .code-view:not(.find-line-program .code-view):not(.language-map-content .code-view)');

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
    try {await route.fulfill({body:await readFile(file), contentType:mime[path.extname(file)] || 'application/octet-stream'});}
    catch {await route.fulfill({status:404, body:'Not found'});}
  });
  await routeCodeMirrorBundle(page);
  await page.goto(origin + '/homepage/workbook/design/');
  await page.locator('.section-register .login-area').nth(1).locator('button').click();
});
after(async () => {
  await browser?.close();
});

test("switching a preview further down to blocks, and focusing Morphic's keyboard, keep the page in place", async () => {
  // Safari and Firefox autofocus Morphic's keyboard textarea when a clicked button keeps no focus; Morphic parked it
  // where the first block preview was drawn.
  // Settled: no code view still shows its plain-text fallback, and the views' places and the page's height stay the same
  // across an idle period. Previews far from the viewport draw in idle time, which a busy machine reaches late; a place
  // taken before they are drawn moves once they are, as the browser's scroll anchoring keeps the visible part in place.
  const layout = () => page.evaluate(() => JSON.stringify([document.documentElement.scrollHeight,
    document.querySelectorAll('.workbook-body .code-mirror-display__fallback:not([hidden])').length,
    [...document.querySelectorAll('.workbook-body .code-view')].map(view => {
      const box = view.getBoundingClientRect();
      return [Math.round(box.top + window.scrollY), Math.round(box.height)];
    })]));
  // An idle period, or 5 s of a page that never idles; then the 400 ms the layout must hold.
  const idle = () => page.evaluate(() => new Promise(resolve => requestIdleCallback(() => setTimeout(resolve, 400), {timeout:5000})));
  // Bounded, so that a page that never settles fails here with its last two layouts instead of hanging the suite
  // until its process is killed.
  const settled = async () => {
    const deadline = Date.now() + 40000;
    for (let previous = '', current; (current = await layout()) !== previous || JSON.parse(current)[1] > 0;
      previous = current) {
      assert(Date.now() < deadline, `the code views settle within 40 s; last layouts (height, fallbacks shown, views):\n${previous}\n${current}`);
      await idle();
    }
  };
  await (await humanLanguageFlag(page, 'English')).evaluate(flag => flag.click());
  await chooseSection(page, sections => sections.first());
  // The last preview of the first block that offers blocks, further down the page.
  await chooseProgrammingLanguage(page, 'Snap!');
  await previews().first().locator('.be-program-snap-renderer__canvas').waitFor();
  await settled();
  const last = await previews().evaluateAll(views => views.map(view => !!view.querySelector('.be-program-snap-renderer__canvas'))
    .lastIndexOf(true));
  const later = () => previews().nth(last);
  await chooseProgrammingLanguage(page, 'Python');
  await later().locator('.code-mirror-display').waitFor();
  await settled();
  await later().evaluate(view => view.scrollIntoView({block:'end'}));
  const scrolled = await page.evaluate(() => window.scrollY);
  assert.ok(scrolled > 200, 'the last preview lies further down the page');
  await chooseProgrammingLanguage(page, 'Snap!');
  await later().locator('.be-program-snap-renderer__canvas').waitFor();
  await settled();
  assert.equal(await page.evaluate(() => window.scrollY), scrolled, 'switching to blocks keeps the page in place');
  await page.evaluate(() => { document.activeElement?.blur(); document.getElementById('morphic_keyboard').focus(); });
  assert.equal(await page.evaluate(() => window.scrollY), scrolled, "focusing Morphic's keyboard keeps the page in place");
  assert.deepEqual(errors, []);
});

test('enlarging framed content shows the same node above the page, without a further enlarge, until Escape returns it', async () => {
  // Shown content lies in a frame (ContentFrame) whose enlarge button sits in its corner; take the first one offering it.
  const enlargeName = editorLabels['Editor-Enlarge'];
  const frames = page.locator('.workbook-body .element-card-content .content-frame');
  const index = await frames.evaluateAll((nodes, name) => nodes.findIndex(node => [...node.querySelectorAll('button')]
    .some(button => button.getAttribute('aria-label') === name && getComputedStyle(button).display !== 'none')), enlargeName);
  assert.ok(index >= 0, 'some shown content can be enlarged');
  const frame = frames.nth(index);
  const enlarge = frame.getByRole('button', {name:enlargeName, exact:true}).first();
  await frame.scrollIntoViewIfNeeded();
  const content = await frame.locator(':scope > *').last().elementHandle();
  const enlarged = () => frame.evaluate(node => node.matches(':popover-open'));
  await frame.hover();
  await enlarge.click();
  assert.ok(await enlarged(), 'the content is shown enlarged');
  assert.ok(await content.evaluate(node => node.isConnected), 'enlarging keeps the content, nothing is created anew');
  assert.equal(await frame.getByRole('button', {name:enlargeName, exact:true}).count(), 0,
    'an enlarged frame offers no further enlarging');
  await page.keyboard.press('Escape');
  assert.ok(!(await enlarged()), 'Escape returns the content to its place');
  await frame.hover();
  await enlarge.click();
  await frame.getByRole('button', {name:editorLabels['Editor-CloseEnlarged'], exact:true}).click();
  assert.ok(!(await enlarged()), 'the close button returns it as well');
  assert.deepEqual(errors, []);
});
