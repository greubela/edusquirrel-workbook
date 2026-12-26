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


async function openPage() {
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
}
before(async () => {
  browser = await chromium.launch({chromiumSandbox:true, executablePath:process.env.CHROMIUM_PATH || chromium.executablePath()});
});
after(async () => { await browser?.close(); });

const rects = () => previews().evaluateAll(vs => vs.map(v => { const r = v.getBoundingClientRect();
  return `${Math.round(r.top + scrollY)}:${Math.round(r.height)}:${v.querySelector('canvas') ? 'c' : v.querySelector('.cm-editor') ? 'm' : '-'}`; }).join(' '));

test('diagnose the scroll position on switching to blocks', async () => {
  const results = [];
  for (let run = 0; run < Number(process.env.DIAG_RUNS ?? 10); run++) {
    await openPage();
    const settled = async () => {
      for (let previous = -1, height; (height = await page.evaluate(() => document.documentElement.scrollHeight)) !== previous;
        previous = height) await page.waitForTimeout(400);
    };
    await (await humanLanguageFlag(page, 'English')).evaluate(flag => flag.click());
    await chooseSection(page, sections => sections.first());
    await chooseProgrammingLanguage(page, 'Snap!');
    await previews().first().locator('.be-program-snap-renderer__canvas').waitFor();
    await settled();
    const snap1 = await rects();
    const last = await previews().evaluateAll(views => views.map(view => !!view.querySelector('.be-program-snap-renderer__canvas')).lastIndexOf(true));
    const later = () => previews().nth(last);
    await chooseProgrammingLanguage(page, 'Python');
    await later().locator('.code-mirror-display').waitFor();
    await settled();
    await later().evaluate(view => view.scrollIntoView({block:'end'}));
    const scrolled = await page.evaluate(() => window.scrollY);
    const py = await rects();
    const laterTop = await later().evaluate(v => Math.round(v.getBoundingClientRect().top));
    await page.evaluate(() => { window.__log = []; const t0 = performance.now(); const views = [...document.querySelectorAll('.workbook-body .code-view')];
      const at = () => Math.round(performance.now() - t0);
      addEventListener('scroll', () => window.__log.push(`${at()} scroll ${Math.round(scrollY)} active=${document.activeElement?.id || document.activeElement?.tagName}`));
      const ro = new ResizeObserver(es => es.forEach(e => window.__log.push(`${at()} resize ${views.indexOf(e.target)} ${Math.round(e.contentRect.height)} y=${Math.round(scrollY)}`)));
      views.forEach(v => ro.observe(v));
      new MutationObserver(ms => ms.forEach(m => [...m.addedNodes, ...m.removedNodes].forEach(n => n.nodeType === 1 && n.matches?.('.code-view, .element-card, section, .workbook-element')
        && window.__log.push(`${at()} ${m.addedNodes.length ? 'add' : 'remove'} ${n.className}`)))).observe(document.body, {childList:true, subtree:true});
      document.addEventListener('focusin', e => window.__log.push(`${at()} focus ${e.target.id || e.target.tagName}.${e.target.className}`));
    });
    await chooseProgrammingLanguage(page, 'Snap!');
    await later().locator('.be-program-snap-renderer__canvas').waitFor();
    await settled();
    const after = await page.evaluate(() => window.scrollY);
    const laterTopAfter = await later().evaluate(v => Math.round(v.getBoundingClientRect().top));
    const snap2 = await rects();
    const log = await page.evaluate(() => window.__log);
    results.push({run, ok: after === scrolled, last, scrolled, after, laterTop, laterTopAfter, snap1, py, snap2, log: log.slice(0, 80)});
    await page.close();
  }
  for (const result of results) console.log('DIAG ' + JSON.stringify(result));
  assert.ok(results.every(result => result.ok), `${results.filter(r => !r.ok).length} of ${results.length} runs moved the page`);
});
