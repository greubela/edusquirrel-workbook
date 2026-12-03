import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import test from 'node:test';
import {chromium} from 'playwright';

const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};

// SavedLoginSpec covers malformed and unsupported saved logins in localStorage; this checks the browser's stores.
test('a broken cached login is discarded without clearing other caches or answers, and Danish login entries render', async () => {
  const browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH || chromium.executablePath(),chromiumSandbox:true});
  try {
    const page = await browser.newPage();
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.route('**/*', async route => {
      const url = new URL(route.request().url());
      if (url.origin !== origin) return route.abort();
      if (url.pathname === '/seed') return route.fulfill({contentType:'text/html', body:'<html></html>'});
      const file = path.resolve(root, '.' + decodeURIComponent(url.pathname) + (url.pathname.endsWith('/') ? 'index.html' : ''));
      if (!file.startsWith(root + path.sep)) return route.abort();
      try { await route.fulfill({body:await readFile(file),contentType:mime[path.extname(file)] || 'application/octet-stream'}); }
      catch { await route.fulfill({status:404,body:'Not found'}); }
    });
    await routeCodeMirrorBundle(page);
    await page.goto(origin + '/seed');
    await page.evaluate(() => new Promise((resolve, reject) => {
      localStorage.setItem('saved-answer-fixture', 'keep this answer');
      const request = indexedDB.open('EvaDidCacheDb', 1);
      request.onupgradeneeded = () => request.result.createObjectStore('cache', {keyPath:'id'});
      request.onerror = () => reject(request.error);
      request.onsuccess = () => {
        const db = request.result;
        const transaction = db.transaction('cache', 'readwrite');
        const store = transaction.objectStore('cache');
        store.put({id:'edusquirrel-session', value:'{broken JSON'});
        store.put({id:'unrelated-cache-record', value:'keep this cache'});
        transaction.oncomplete = () => { db.close(); resolve(); };
        transaction.onabort = () => reject(transaction.error);
      };
    }));
    await page.goto(origin + '/homepage/embroideryWorkbook/');
    await page.locator('.container-login').waitFor();
    await page.waitForFunction(() => new Promise(resolve => {
      const request = indexedDB.open('EvaDidCacheDb', 1);
      request.onsuccess = () => {
        const db = request.result;
        const transaction = db.transaction('cache', 'readonly');
        const store = transaction.objectStore('cache');
        const login = store.get('edusquirrel-session');
        const unrelated = store.get('unrelated-cache-record');
        transaction.oncomplete = () => {
          db.close();
          resolve(!login.result && unrelated.result?.value === 'keep this cache');
        };
      };
    }));
    await page.locator('.select-language-line svg[viewBox="0 0 37 28"]').click();
    await page.waitForFunction(() => document.querySelector('.section-register .login-name-input')?.placeholder === 'Dit navn');
    assert.equal(await page.locator('.section-register .login-email-input').first().getAttribute('placeholder'), 'E-mailadresse',
      'Danish login entries are discovered and rendered by the current client');
    assert.equal(await page.evaluate(() => localStorage.getItem('saved-answer-fixture')), 'keep this answer');
    assert.deepEqual(errors, []);
  } finally { await browser.close(); }
});
