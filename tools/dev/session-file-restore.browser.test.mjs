import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {mkdtemp, readFile, rm} from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png','.jpg':'image/jpeg'};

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

test('monk answers saved to a session file are restored by uploading it after logout', async () => {
  const browser = await chromium.launch({chromiumSandbox:true, executablePath:process.env.CHROMIUM_PATH || chromium.executablePath()});
  const downloads = await mkdtemp(path.join(os.tmpdir(), 'session-file-'));
  try {
    const page = await browser.newPage({viewport:{width:1440,height:1000}, acceptDownloads:true});
    page.setDefaultTimeout(60000);
    const errors = [];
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
    const labels = JSON.parse(await readFile(path.join(root, 'resources/languageMaps/eva/monksWorkbook/map-de.json'), 'utf8'));
    const basic = JSON.parse(await readFile(path.join(root, 'resources/languageMaps/eva/basic/map-de.json'), 'utf8'));
    const login = JSON.parse(await readFile(path.join(root, 'resources/languageMaps/eva/login/map-de.json'), 'utf8'));
    const openStories = () => page.locator('.section-block').filter({hasText: labels.sec1Title}).click();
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
  } finally {
    await browser.close();
    await rm(downloads, {recursive:true, force:true});
  }
});
