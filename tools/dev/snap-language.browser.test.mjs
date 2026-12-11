import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import {after, before, test} from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};

// What switching languages needs a real browser for: native Snap! relabelling its blocks in place, its exports, the
// IndexedDB writes of its answers and pending inputs of its Morphic world. The tests share one page and run in order.

let browser, page, editor;
const errors = [], localeRequests = [];
const englishFlag = () => page.locator('.select-language-line > div:has(.flag-fill-british-blue)');
const germanFlag = () => page.locator('.select-language-line > div:has(.flag-fill-german-red)');
// The modal makes header controls inert to pointer input: the real language control's click is dispatched instead,
// to exercise its signal while the editor stays open.
const switchWhileOpen = flag => flag.evaluate(element => element.click());
const editorShows = (spec, value) => page.waitForFunction(([spec, value]) => snapLanguageEditor?.currentSprite?.scripts.allChildren()
  .some(m => m.selector === 'forward' && m.blockSpec === spec && (value === null || Number(m.inputs()[0].evaluate()) === value)),
  [spec, value]);
async function editForward(value, commit = true) {
  const point = await page.evaluate(() => {
    const slot = snapLanguageEditor.currentSprite.scripts.allChildren().find(m => m.selector === 'forward').inputs()[0];
    const center = slot.contents().center();
    const canvas = snapLanguageWorld.worldCanvas;
    const rect = canvas.getBoundingClientRect();
    return {x:rect.left + center.x * rect.width / canvas.width, y:rect.top + center.y * rect.height / canvas.height};
  });
  await page.mouse.click(point.x, point.y);
  await page.keyboard.press('ControlOrMeta+A');
  await page.keyboard.insertText(String(value));
  if (commit) await page.keyboard.press('Enter');
  await page.waitForFunction(value => snapLanguageEditor.currentSprite.scripts.allChildren()
    .some(m => m.selector === 'forward' && Number(m.inputs()[0].evaluate()) === value), value);
}

before(async () => {
  browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH || chromium.executablePath(),chromiumSandbox:true});
  page = await browser.newPage();
  page.setDefaultTimeout(60000);
  await page.addInitScript(() => {
    window.snapHistoryWrites = [];
    const put = IDBObjectStore.prototype.put;
    IDBObjectStore.prototype.put = function(value,...args) {
      const request = put.call(this,value,...args);
      if (this.name === 'variableHistoryStore' &&
          JSON.parse(value.id).keyForSerialisation === 'turtle-recreate-1_history') {
        const saved = value.value;
        this.transaction.addEventListener('complete', () => snapHistoryWrites.push(saved));
      }
      return request;
    };
    window.snapAnswerEvents = () => {
      const saved = snapHistoryWrites.at(-1);
      return saved ? JSON.parse(saved).historyJson.events.values
        .filter(event => event.$type === 'AnswerChangedEvent') : [];
    };
    window.snapHasForward = (event, value) => {
      function containsForward(node) {
        if (!node || typeof node !== 'object') return false;
        if (node.tag === 'block' && node.attributes?.some(a => a.name === 's' && a.rawValue === 'forward') &&
            node.children?.some(child => child.element?.tag === 'l' &&
              child.element.children?.some(text => text.raw === String(value)))) return true;
        return Object.values(node).some(containsForward);
      }
      return event.newState?.$type === 'SnapStructured' && containsForward(event.newState);
    };
    window.snapSavedForward = value => snapAnswerEvents().some(event => snapHasForward(event, value));
  });
  page.on('pageerror', error => errors.push(error.message));
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.origin !== origin) return route.abort();
    const file = path.resolve(root, '.' + decodeURIComponent(url.pathname));
    if (!file.startsWith(root + path.sep)) return route.abort();
    // Snap's dictionary scripts; the language maps read the same files as data.
    if (/\/adjusted\/lang-.*\.js$/.test(url.pathname) && route.request().resourceType() === 'script') localeRequests.push(url.pathname);
    try {
      let body = await fs.readFile(file);
      if (url.pathname.endsWith('/turtlestitchsrc/blocks.js')) body = Buffer.from(body.toString() + `
        (() => {
          window.snapLanguagePreviews = [];
          const picture = ScriptsMorph.prototype.scriptsPicture;
          ScriptsMorph.prototype.scriptsPicture = function(...args) {
            snapLanguagePreviews.push({language:SnapTranslator.language,
              specs:this.allChildren().filter(m => m instanceof BlockMorph && m.selector === 'forward').map(m => m.blockSpec)});
            return picture.apply(this,args);
          };
        })();`);
      if (url.pathname.endsWith('/turtlestitchsrc/gui.js')) body = Buffer.from(body.toString() + `
        (() => {
          const open = IDE_Morph.prototype.openIn;
          IDE_Morph.prototype.openIn = function(world,...args) {
            const result = open.call(this,world,...args);
            if (world.worldCanvas.closest('dialog')) { window.snapLanguageEditor = this; window.snapLanguageWorld = world; }
            return result;
          };
        })();`);
      if (url.pathname.endsWith('/turtlestitchsrc/store.js')) body = Buffer.from(body.toString() + `
        (() => {
          window.snapExportLanguages = [];
          const serialize = SnapSerializer.prototype.serialize;
          SnapSerializer.prototype.serialize = function(object,...args) {
            if (object instanceof Project) {
              snapExportLanguages.push(SnapTranslator.language);
              if (SnapTranslator.language !== 'en') throw new Error('Project export requires English');
            }
            return serialize.call(this,object,...args);
          };
        })();`);
      await route.fulfill({body,contentType:mime[path.extname(file)] || 'application/octet-stream'});
    } catch {await route.fulfill({status:404,body:'Not found'});}
  });
  await routeCodeMirrorBundle(page);
  await page.goto(origin + '/homepage/workbookDesign/index.html');
  await page.locator('.select-language-line > div:has(.flag-fill-british-blue)').click();
  // Start local usage explicitly: there is no default user.
  await page.locator('.section-register .login-area').nth(1).locator('button').click();
  await page.locator('.section-block').first().click();
  editor = page.locator('dialog[open] .eva-editor');
});
after(async () => {
  await browser?.close();
});

test('Snap! previews follow the shared programming language and show their blocks in the display language', async () => {
  await page.locator('.workbook-body .code-view').first().getByRole('tab', {name:'Snap!',exact:true}).click();
  await page.waitForFunction(() => window.snapLanguagePreviews?.some(p => p.language === 'en' && p.specs.includes('move %n steps')));
  await germanFlag().click();
  await page.waitForFunction(() => snapLanguagePreviews.some(p => p.language === 'de' && p.specs.includes('gehe %n Schritte')));
});

test('the Snap! editor opens with its blocks in the display language', async () => {
  await page.getByRole('button',{name:/Editor.*öffnen|Open editor/i}).first().click();
  await page.locator('dialog[open]').getByRole('tab',{name:'Snap!',exact:true}).click();
  await editorShows('gehe %n Schritte', null).catch(async error => {
    console.error({errors, state:await page.evaluate(() => ({language:SnapTranslator.language,
      alerts:[...document.querySelectorAll('[role=alert]')].map(e => e.textContent),
      blocks:window.snapLanguageEditor?.currentSprite?.scripts.allChildren().filter(m => m.selector).map(m => [m.selector,m.blockSpec])}))});
    throw error;
  });
});

test('exercise permissions also govern search and imported custom-block templates', async () => {
  const palette = await page.evaluate(() => {
    const ide = snapLanguageEditor;
    const sprite = ide.currentSprite;
    const items = sprite.blockTemplates('Blocks');
    const definition = new CustomBlockDefinition('forbiddenPaletteHelper');
    definition.category = ide.currentCategory;
    definition.isGlobal = true;
    ide.stage.globalBlocks.push(definition);
    try {
      return {
        selectors: items.filter(item => item?.selector).map(item => item.selector),
        makeBlock: items.some(item => item?.gdpMakeBlock),
        search: sprite.blocksMatching('', false, undefined, ['forbiddenPaletteVariable'])
          .map(block => block.selector).filter(Boolean),
        custom: sprite.freshPalette(ide.currentCategory).contents.children
          .some(block => block.isCustomBlock && block.definition === definition)
      };
    } finally { ide.stage.globalBlocks.splice(ide.stage.globalBlocks.indexOf(definition), 1); }
  });
  assert(palette.selectors.includes('forward') && palette.selectors.includes('doRepeat'));
  assert.equal(palette.makeBlock, false);
  assert(palette.search.every(selector => palette.selectors.includes(selector)), JSON.stringify(palette.search));
  assert.equal(palette.custom, false, 'a forbidden helper stays in the project but is not offered as a template');
});

// A point on the forward block's own left edge, beside its label and input slot.
const forwardBlockEdge = () => page.evaluate(() => {
  const block = snapLanguageEditor.currentSprite.scripts.allChildren().find(m => m.selector === 'forward');
  const canvas = snapLanguageWorld.worldCanvas;
  const rect = canvas.getBoundingClientRect();
  return {x:rect.left + (block.left() + 3) * rect.width / canvas.width,
    y:rect.top + block.center().y * rect.height / canvas.height};
});

test("a block's right-click menu offers building the program, not Snap's other tools", async () => {
  const edge = await forwardBlockEdge();
  await page.mouse.click(edge.x, edge.y, {button:'right'});
  const shown = await (await page.waitForFunction(() => snapLanguageWorld.activeMenu?.items
    .map(item => Array.isArray(item[0]) ? item[0][1] : item[0]).filter(label => typeof label === 'string'))).jsonValue();
  const labels = await page.evaluate(() => Object.fromEntries(['duplicate', 'delete', 'help...', 'script pic...', 'export script']
    .map(key => [key, localize(key)])));
  await page.evaluate(() => snapLanguageWorld.activeMenu.destroy());
  assert(shown.includes(labels.duplicate) && shown.includes(labels.delete), JSON.stringify(shown));
  for (const closed of ['help...', 'script pic...', 'export script']) assert(!shown.includes(labels[closed]), JSON.stringify(shown));
});

test('clicking a script in the editor does not run it', async () => {
  const edge = await forwardBlockEdge();
  await page.mouse.click(edge.x, edge.y);
  assert.equal(await page.evaluate(() => snapLanguageEditor.stage.threads.processes.length), 0);
});

test('checking the answer in the editor shows feedback, keeps the editor and saves the Snap! answer', async () => {
  await page.evaluate(() => { window.germanIde = snapLanguageEditor; window.germanWorld = snapLanguageWorld; });
  await page.locator('dialog[open] .grading-info-line').getByRole('button', {name: 'Prüfen', exact: true}).click();
  await page.waitForFunction(() => [...document.querySelectorAll('dialog[open] .feedback-date')]
    .some(time => /\d{4}-\d{2}-\d{2}/.test(time.getAttribute('title') ?? '')));
  await page.waitForFunction(() => snapAnswerEvents().some(event => event.newState?.$type === 'SnapStructured'));
  assert(await page.evaluate(() => snapLanguageEditor === germanIde && snapLanguageWorld === germanWorld), 'checking keeps the editor');
  // The saved answers before the language changes below: only committed edits may follow them.
  await page.evaluate(() => {
    window.historyBeforeLanguage = snapHistoryWrites.length;
    window.answersBeforeLanguage = snapAnswerEvents().map(event => event.eventId);
  });
});

test("changing the display language relabels the open editor's blocks in place, exporting in English", async () => {
  const scripts = () => page.evaluate(() => [...new DOMParser().parseFromString(snapLanguageEditor.getProjectXML(),'application/xml')
    .querySelectorAll('scripts')].map(scripts => scripts.outerHTML));
  const source = await scripts();
  await switchWhileOpen(englishFlag());
  await page.waitForFunction(() => snapLanguageEditor === germanIde);
  await editorShows('move %n steps', null);
  assert.deepEqual(await scripts(), source);
  assert.equal(await page.locator('dialog[open]').count(), 1);
  assert(await page.evaluate(() => snapLanguageWorld === germanWorld), 'language changes retain the Morphic world');
  await switchWhileOpen(germanFlag());
  await editorShows('gehe %n Schritte', null);
  assert.equal(localeRequests.filter(url => url.endsWith('/lang-de.js')).length, 1, 'dictionary loads are shared across previews and reopenings');
  assert(await page.evaluate(() => snapLanguageEditor === germanIde && snapLanguageWorld === germanWorld), 'both native handles survive switching back');
  assert(await page.evaluate(() => snapExportLanguages.length > 0 && snapExportLanguages.every(language => language === 'en')), 'all project exports use English, including native language refresh');
  assert.equal(await page.evaluate(() => SnapTranslator.language), 'de', 'exports restore the display language');
});

test('a pending Snap! input is saved once committed, and the language changes before saved no answer', async () => {
  await editForward(42, false);
  assert.equal(await page.evaluate(() => snapSavedForward(42)), false, 'a pending input is not saved yet');
  await page.keyboard.press('Enter');
  await page.waitForFunction(() => snapSavedForward(42)).catch(async error => {
    const written = await page.evaluate(() => snapHistoryWrites.slice(historyBeforeLanguage)
      .map(value => String(value).replace(/data:image[^"]*/g, 'data:image…').slice(0, 400)));
    throw new Error(`the Snap edit was not persisted; target writes: ${JSON.stringify(written)}`, {cause: error});
  });
  // Writes are ordered, so a language-only refresh would have saved its answer before this edit.
  assert.deepEqual(await page.evaluate(() => snapAnswerEvents().filter(event => !answersBeforeLanguage.includes(event.eventId))
    .filter(event => !snapHasForward(event, 42)).length), 0,
  'language-only refresh creates no answer history');
  const persisted = await page.evaluate(() => snapHistoryWrites.at(-1));
  assert(persisted.includes('SnapStructured'), 'native edits persist a typed model');
  assert(!persisted.includes('data:image/png;base64,'), 'generated previews are absent from database history');
});

test('a language switch keeps a numeric input still being edited, also after closing and reopening the editor', async () => {
  await editForward(91, false);
  await switchWhileOpen(englishFlag());
  await page.waitForFunction(() => snapLanguageEditor === germanIde);
  await editorShows('move %n steps', 91);
  await page.locator('.fullscreen-close-button').click();
  await germanFlag().click();
  await page.getByRole('button',{name:/Editor.*öffnen|Open editor/i}).first().click();
  await editorShows('gehe %n Schritte', 91);
});

test('converting to Python includes a Snap! input still being edited', async () => {
  await editForward(92, false);
  const python = editor.getByRole('tab',{name:'Python',exact:true});
  // Pressing the tab writes the pending Snap input; tabs ignore clicks while that answer is analysed, so the
  // conversion follows a click once the tab is enabled again (a click on the selected tab changes nothing).
  await python.click();
  await page.waitForFunction(tab => tab.getAttribute('aria-disabled') === 'false', await python.elementHandle());
  await python.click();
  const code = editor.locator('.cm-content');
  await code.waitFor();
  assert.match(await code.innerText(), /forward\(92\)/, 'tab conversion includes the pending Snap input');
  await page.locator('.fullscreen-close-button').click();
  assert.deepEqual(errors, []);
});
