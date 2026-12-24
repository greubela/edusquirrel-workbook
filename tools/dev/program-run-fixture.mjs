import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import {fulfillPyodide, pyodideRoot} from './pyodide-test-runtime.mjs';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {changeSettings, chooseHumanLanguage, chooseSection} from './workbook-navigation.mjs';
import {siteFile} from './site-files.mjs';

// Running a program of the workbook design page's editor in a real browser: the worker runs it on the pinned Pyodide
// runtime, the console shows its output and native CodeMirror's gutter its green flags. Used by main-flags and
// program-errors.
const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const prefix = '/edusquirrel-workbook/';
const mime = {'.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css',
  '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png'};

/** The workbook design page in English, on a page of its own in `browser`, with the editor of its `which` ('first' or
  * 'last') program open in Class Mode, in the editor's `language` tab when one is named. */
export async function openEditor(browser, {which = 'last', language, settings} = {}) {
  const page = await browser.newPage({viewport: {width: 1440, height: 1000}, colorScheme: 'light'});
  page.setDefaultTimeout(60000);
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  await page.context().route('**/*', async route => {
    const url = new URL(route.request().url());
    // The run's own worker loads Pyodide from its CDN; the installed package stands in for it.
    if (url.href.startsWith(pyodideRoot)) return fulfillPyodide(route);
    if (url.origin !== origin || !url.pathname.startsWith(prefix)) return route.abort();
    const relative = decodeURIComponent(url.pathname.slice(prefix.length));
    if (relative.split('/').includes('..')) return route.abort();
    const file = siteFile(root, relative) ?? path.join(root, 'missing');
    try { await route.fulfill({body: await readFile(file), contentType: mime[path.extname(file)] || 'application/octet-stream'}); }
    catch { await route.fulfill({status: 404, body: 'Not found'}); }
  });
  await routeCodeMirrorBundle(page);
  await page.goto(origin + prefix + 'homepage/workbook/design/');
  await page.locator('.section-register .login-area').nth(1).locator('button').click();
  await chooseSection(page, sections => sections.first());
  await chooseHumanLanguage(page, 'English');
  if (settings) await changeSettings(page, settings);
  await page.getByRole('button', {name: /Editor.*öffnen|Open editor|^Bearbeiten$|^Edit$/i})[which]().click();
  const editor = page.locator('dialog[open] .eva-editor');
  if (language) {
    // Tabs ignore clicks while the answer is analysed; the tab converts the answer to its language.
    const tab = editor.getByRole('tab', {name: language, exact: true});
    while (await tab.getAttribute('aria-selected') !== 'true') { await tab.click(); await page.waitForTimeout(200); }
  }
  await editor.locator('.cm-content').waitFor();
  await editor.getByRole('tab', {name: 'Code', exact: true}).click();
  await page.waitForFunction(() => !!globalThis.EduSquirrelCodeMirrorLibraries?.EditorView);
  await nativeEditor(page);
  return {page, editor, panel: page.locator('dialog[open] .editor-side-panel'), uml: editor.locator('.structure-editor__uml'), errors};
}

/** Waits until the shown editor is native CodeMirror (a mode switch mounts a new one). */
export async function nativeEditor(page) {
  await page.waitForFunction(() => {
    const node = document.querySelector('dialog[open] .eva-editor .cm-editor');
    return !!(node && EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(node));
  });
}

/** Replaces the open editor's whole text with `program` and waits until that draft is committed and the gutter's
  * `count` flags can run it. In Java's Class Mode, the classes typed beside the shown one get modules of their own
  * when committed. */
export async function written(page, program, count) {
  await page.evaluate(program => {
    // Written after the typing pause, a readable draft commits at once: the button may show it only briefly.
    const button = document.querySelector('dialog[open] .eva-editor__commit');
    globalThis.edusquirrelDraftShown = false;
    new MutationObserver((_, observer) => { globalThis.edusquirrelDraftShown = true; observer.disconnect(); })
      .observe(button, {subtree: true, childList: true, characterData: true, attributes: true});
    const view = EduSquirrelCodeMirrorLibraries.EditorView.findFromDOM(document.querySelector('dialog[open] .cm-editor'));
    view.dispatch({changes: {from: 0, to: view.state.doc.length, insert: program}});
  }, program);
  await page.waitForFunction(() => globalThis.edusquirrelDraftShown);
  // Committed, the button says so, or offers to normalize what reading and writing it back would change.
  await page.locator('dialog[open] .eva-editor__commit', {hasText: /Saved|Normalize/}).waitFor();
  await flagsEnabled(page, count);
}

/** Unfolds every function of the shown code, so that each of its lines is shown. */
export async function unfolded(page) {
  const button = page.locator('dialog[open] .structure-editor__folding');
  if (/Unfold all|Alles aufklappen/.test(await button.textContent())) await button.click();
  await page.waitForFunction(() => !document.querySelector('dialog[open] .cm-foldPlaceholder'));
}

/** Waits until the editor shows `count` gutter flags, all enabled. */
export async function flagsEnabled(page, count) {
  await page.waitForFunction(count => {
    const flags = [...document.querySelectorAll('dialog[open] .eva-editor .cm-edusquirrel-run-flag')];
    return flags.length === count && flags.every(flag => !flag.disabled);
  }, count, {timeout: 120000});
}
