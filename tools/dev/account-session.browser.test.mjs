import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import {readCommandRequest} from './command-request.mjs';
import {syncSuccess} from './sync-success-fixture.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {after, before, describe, test} from 'node:test';
import {chromium} from 'playwright';

// Login, cached-account startup and automatic sync share one Chromium and run concurrently, each in its own context (fresh storage).
const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const mime = {'.html':'text/html','.js':'text/javascript','.css':'text/css','.json':'application/json','.svg':'image/svg+xml','.png':'image/png'};
const corsHeaders = {'access-control-allow-origin':origin,'access-control-allow-credentials':'true',
  'access-control-allow-methods':'POST, OPTIONS','access-control-allow-headers':'Content-Type, Authorization, Content-Encoding'};

let browser;
before(async () => { browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH || chromium.executablePath(),chromiumSandbox:true}); });
after(() => browser?.close());

function envelope(command, value) {
  const now = '2026-10-13T01:40:00.000000000Z';
  return JSON.stringify({timestamps:{timestampReceived:now,timestampStarted:now,timestampFinished:now},
    result:[1,{json:JSON.stringify(value),classSimpleName:'FixtureResponse'}],receivedExecutionCommand:command,
    additionalOutput:{loggerOut:'',loggerError:''}});
}

// Opens a page in a fresh context that serves the repository, an empty `/seed` page and, through `execute`, backend commands.
async function openPage({execute, onMissing = () => {}} = {}) {
  const context = await browser.newContext();
  const page = await context.newPage();
  const errors = [];
  page.on('pageerror', error => errors.push(error.message));
  await page.route('**/*', async route => {
    const url = new URL(route.request().url());
    if (url.pathname === '/executeCommand' && execute) {
      if (route.request().method() === 'OPTIONS') return route.fulfill({status:204,headers:corsHeaders});
      const command = readCommandRequest(route.request());
      const value = await execute(command, route.request());
      if (value === undefined) return route.fulfill({status:503,headers:corsHeaders,body:'Unavailable'});
      return route.fulfill({headers:corsHeaders,contentType:'application/json',body:envelope(command,value)});
    }
    if (url.origin !== origin) return route.abort();
    if (url.pathname === '/seed') return route.fulfill({contentType:'text/html',body:'<html></html>'});
    const file = path.resolve(root, '.' + decodeURIComponent(url.pathname) + (url.pathname.endsWith('/') ? 'index.html' : ''));
    if (!file.startsWith(root + path.sep)) return route.abort();
    try { await route.fulfill({body:await readFile(file),contentType:mime[path.extname(file)] || 'application/octet-stream'}); }
    catch { onMissing(url.pathname); await route.fulfill({status:404,body:'Not found'}); }
  });
  await routeCodeMirrorBundle(page);
  return {page, errors, close: () => context.close()};
}

function putRecords(page, dbName, storeName, records) {
  return page.evaluate(({dbName, storeName, records}) => new Promise((resolve, reject) => {
    const open = indexedDB.open(dbName, 1);
    open.onupgradeneeded = () => open.result.createObjectStore(storeName, {keyPath:'id'});
    open.onerror = () => reject(open.error);
    open.onsuccess = () => {
      const db = open.result, transaction = db.transaction(storeName, 'readwrite'), store = transaction.objectStore(storeName);
      for (const record of records) store.put(record);
      transaction.oncomplete = () => { db.close(); resolve(); };
      transaction.onabort = () => reject(transaction.error);
    };
  }), {dbName, storeName, records});
}

// Resolves the stored record's value (undefined when absent) or, with `keys`, all keys of the store.
function readStore(page, dbName, storeName, id, {keys = false} = {}) {
  return page.evaluate(({dbName, storeName, id, keys}) => new Promise((resolve, reject) => {
    const open = indexedDB.open(dbName, 1);
    open.onerror = () => reject(open.error);
    open.onsuccess = () => {
      const db = open.result, store = db.transaction(storeName, 'readonly').objectStore(storeName);
      const request = keys ? store.getAllKeys() : store.get(id);
      request.onsuccess = () => { db.close(); resolve(keys ? request.result : request.result?.value); };
      request.onerror = () => reject(request.error);
    };
  }), {dbName, storeName, id, keys});
}

const cachedValue = (page, id) => readStore(page, 'EvaDidCacheDb', 'cache', id);
const cachedSession = async page => { const value = await cachedValue(page, 'edusquirrel-session'); return value ? JSON.parse(value) : null; };

describe('account session', {concurrency:true}, () => {
  test('login sends auth mails, restores cached credentials after reload and clears them on logout', async () => {
    const requests = [], requestHeaders = [], missingTranslations = [];
    const destinations = ['BlobFormat', 'RelationalFormat'].map(format => ({
      syncDestination: {$type:'SyncDestinationBasedOnHistoryDatabase', format, buffered:false,
        databaseConfig: {$type:'DatabaseConfig', dbFormat:'mysql', host:'herrgreubel.lima-db.de', port:'3306', database:'db_332371_12'}},
      syncStrategy: {$type:'KeepImportance', importance:['MAJOR']}
    }));
    let transportFailure = false, unknownAccount = false;
    const {page, errors, close} = await openPage({
      onMissing: pathname => { if (pathname.includes('/languageMaps/eva/')) missingTranslations.push(pathname); },
      execute: (command, request) => {
        requests.push(command);
        requestHeaders.push(request.headers());
        if (transportFailure) return undefined;
        switch (command.name) {
          case 'create-account': return {accountCreated:false,token:null};
          case 'login-command': {
            const user = {name:'Different Name',id:'test-user',mail:'first.last@example.org'};
            const token = {info:{user,createdAt:'2026-10-13T01:40:00.000000000Z',expiresAt:'2099-01-01T00:00:00.000000000Z'},tokenStringWithSignature:'mock-token'};
            return {userKnown:true,tokenValid:true,allUserInfo:{
              user,credentials:{signedBackendToken:token,singleAccessToken:null,llmApiConfig:null,databaseConfig:null},config:{syncDestinations:destinations,isOnlineAccount:true}}};
          }
          case 'fetch-events-from-db-request': return {fetchedElements:[]};
          case 'sync-histories-to-db-request': return syncSuccess({
            elementsAdded: [...new Set(command.json.histories.flatMap(history => history.historyJson.events.values.map(event => event.eventId)))]});
          case 'clear-values-in-db-request': return syncSuccess();
          case 'auth-mail-request': return {associatedUser:null,sent:!unknownAccount};
          default: throw new Error('Unexpected command ' + command.name);
        }
      }
    });
    try {
      page.on('console', msg => { if (process.env.LOGIN_TEST_DEBUG) console.error(msg.text()); });
      await page.goto(origin + '/homepage/workbookDesign/index.html');
      // Registration and token validation are covered by UserSessionControlSpec and LoginIdentityStateSpec.
      const login = page.locator('.section-continue .login-area').first();
      const status = pattern => page.waitForFunction(source => new RegExp(source, 'i').test(document.querySelector('.section-continue [role="status"]').textContent), pattern.source);
      await page.waitForFunction(() => [...document.querySelectorAll('.container-login input[placeholder]')].every(input => input.placeholder && !input.placeholder.startsWith('[')));
      await login.locator('.login-email-input').fill('first.last@example.org');
      await login.locator('.login-name-input').fill('  emailed-token  ');
      await login.locator('button').first().click();
      await status(/gesendet|sent/);
      assert.equal(requests.filter(command => command.name === 'auth-mail-request').length, 1, 'mail requests only follow the explicit button');
      transportFailure = true;
      await login.locator('button').first().click();
      await status(/server.*(could not send|konnte keinen)/);
      assert.equal(await login.locator('button').first().isDisabled(), false, 'mail-service failures allow retry');
      transportFailure = false;
      unknownAccount = true;
      await login.locator('button').first().click();
      await status(/No account|kein Konto/);
      unknownAccount = false;
      const defaultFetches = ['BlobFormat', 'RelationalFormat'].map(format => page.waitForRequest(request => {
        if (request.method() !== 'POST' || !request.url().endsWith('/executeCommand')) return false;
        const payload = readCommandRequest(request);
        return payload?.name === 'fetch-events-from-db-request' && payload.json.databaseFormat === format;
      }));
      await login.locator('button').last().click();
      await page.waitForFunction(() => !document.querySelector('.container-login'));
      assert.equal(requests.find(command => command.name === 'login-command').json.accessToken[1].token, 'emailed-token');
      for (const request of await Promise.all(defaultFetches)) {
        const config = readCommandRequest(request).json.databaseConfig;
        assert.deepEqual(Object.keys(config).sort(), ['$type','database','dbFormat','host','port'].sort());
        assert.equal(config.$type, 'DatabaseConfig');
        assert.equal(config.database, 'db_332371_12');
      }
      const storedUser = await page.evaluate(() => JSON.parse(localStorage.getItem('edusquirrel-alluserinfo')));
      assert.equal(storedUser.user.mail, 'first.last@example.org', 'successful login persists the backend user');
      assert.equal(storedUser.credentials, undefined, 'credentials stay out of localStorage preferences');
      assert(!JSON.stringify(storedUser).includes('mock-token'));
      await page.locator('.workbook-user-menu-button').click({modifiers:['Shift']});
      await page.getByRole('menuitem', {name:'Session connections', exact:true}).click();
      const connections = page.getByRole('dialog', {name:'Session connections'});
      await connections.getByLabel('Use my MySQL database').check();
      await connections.getByLabel('Host', {exact:true}).fill('db.fixture.invalid');
      await connections.getByLabel('Database', {exact:true}).fill('user_history');
      await connections.getByLabel('User', {exact:true}).fill('session-owner');
      await connections.getByLabel('Password', {exact:true}).fill('ephemeral-database-password');
      await connections.getByLabel('Use my LLM configuration').check();
      await connections.getByLabel('Chat completion URL').fill('https://fixture.invalid/chat');
      await connections.getByLabel('API key').fill('ephemeral-browser-key');
      const customFetch = page.waitForRequest(request => {
        if (new URL(request.url()).pathname !== '/executeCommand' || request.method() !== 'POST') return false;
        const command = readCommandRequest(request);
        return command.name === 'fetch-events-from-db-request' && command.json.databaseConfig.$type === 'DatabaseConfigWithCredentials';
      });
      await connections.getByRole('button', {name:'Apply', exact:true}).click();
      await customFetch;
      await connections.waitFor({state:'detached'});
      assert(!await page.evaluate(() => /ephemeral-browser-key|ephemeral-database-password/.test(JSON.stringify(localStorage))));
      const cached = await cachedSession(page);
      assert.equal(cached.credentials.signedBackendToken.tokenStringWithSignature, 'mock-token');
      assert.equal(cached.credentials.singleAccessToken.token, 'emailed-token');
      assert.equal(cached.credentials.llmApiConfig.apiKey, 'ephemeral-browser-key');
      assert.equal(cached.credentials.databaseConfig.password, 'ephemeral-database-password');
      const loginsBeforeReload = requests.filter(command => command.name === 'login-command').length;
      await page.reload();
      await page.waitForFunction(() => document.querySelector('.workbook-user-menu-button') && !document.querySelector('.container-login'));
      assert.equal(requests.filter(command => command.name === 'login-command').length, loginsBeforeReload + 1, 'reload validates the cached signed token');
      assert.deepEqual(requests.filter(command => command.name === 'login-command').at(-1).json.accessToken[0], 1);
      await page.locator('.workbook-user-menu-button').click({modifiers:['Shift']});
      await page.getByRole('menuitem', {name:'Session connections', exact:true}).click();
      assert.equal(await connections.getByLabel('API key').inputValue(), 'ephemeral-browser-key', 'LLM credentials survive a reload');
      assert.equal(await connections.getByLabel('Password', {exact:true}).inputValue(), 'ephemeral-database-password');
      await connections.getByRole('button', {name:'Cancel', exact:true}).click();
      // Storage restrictions must not keep a signed-in session alive after logout.
      await page.evaluate(() => {
        const removeItem = Storage.prototype.removeItem;
        Storage.prototype.removeItem = function(key) {
          if (key === 'edusquirrel-alluserinfo') throw new DOMException('Fixture storage denied', 'SecurityError');
          return removeItem.call(this, key);
        };
      });
      await page.locator('.workbook-user-menu-button').click();
      const exportedSession = page.waitForEvent('download');
      await page.getByRole('menuitem', {name:/^(Abmelden|Log out)$/}).click();
      const exported = await readFile(await (await exportedSession).path(), 'utf8');
      assert(!/ephemeral-browser-key|ephemeral-database-password|mock-token|emailed-token/.test(exported), 'session exports exclude credentials');
      await page.locator('.container-login').waitFor();
      assert.equal(await cachedSession(page), null, 'logout removes only the cached login');
      await login.locator('.login-email-input').fill('first.last@example.org');
      await login.locator('button').first().click();
      await status(/gesendet|sent/);
      assert(!requestHeaders.at(-1).authorization, 'logout clears the backend token even when browser storage is unavailable');
      await page.reload();
      await page.locator('.container-login').waitFor();
      assert(!await page.evaluate(() => /ephemeral-browser-key|ephemeral-database-password/.test(JSON.stringify(localStorage))));
      assert.deepEqual(errors, []);
      assert.deepEqual(missingTranslations, [], 'startup requests only bundled translation files');
    } finally { await close(); }
  });

  // SavedLoginSpec covers malformed and unsupported saved logins in localStorage; this checks the browser's stores.
  test('a broken cached login is discarded without clearing other caches or answers, and Danish login entries render', async () => {
    const {page, errors, close} = await openPage();
    try {
      await page.goto(origin + '/seed');
      await page.evaluate(() => localStorage.setItem('saved-answer-fixture', 'keep this answer'));
      await putRecords(page, 'EvaDidCacheDb', 'cache', [{id:'edusquirrel-session', value:'{broken JSON'}, {id:'unrelated-cache-record', value:'keep this cache'}]);
      await page.goto(origin + '/homepage/embroideryWorkbook/');
      await page.locator('.container-login').waitFor();
      for (const deadline = Date.now() + 10000; await cachedValue(page, 'edusquirrel-session') !== undefined;) {
        assert(Date.now() < deadline, 'the broken cached login is discarded');
        await page.waitForTimeout(50);
      }
      assert.equal(await cachedValue(page, 'unrelated-cache-record'), 'keep this cache');
      await page.locator('.select-language-line svg[viewBox="0 0 37 28"]').click();
      await page.waitForFunction(() => document.querySelector('.section-register .login-name-input')?.placeholder === 'Dit navn');
      assert.equal(await page.locator('.section-register .login-email-input').first().getAttribute('placeholder'), 'E-mailadresse',
        'Danish login entries are discovered and rendered by the current client');
      assert.equal(await page.evaluate(() => localStorage.getItem('saved-answer-fixture')), 'keep this answer');
      assert.deepEqual(errors, []);
    } finally { await close(); }
  });

  test('automatic login restores and syncs answers; resetting all answers asks first and keeps local stores', async () => {
    const formats = ['BlobFormat', 'RelationalFormat'];
    const user = {name:'Sync student', id:'sync-reset-student', mail:'sync-reset@example.test'};
    const destinations = [
      {syncDestination:{$type:'LocalIndexedDbSyncDefinition',dbName:'EvaDidInteractionDB',storeName:'variableHistoryStore',dbVersion:1},syncStrategy:'SYNC_EVERYTHING'},
      {syncDestination:{$type:'LocalStorageSyncDefinition',maxValueCharakterSize:50000},syncStrategy:'SYNC_EVERYTHING'},
      ...formats.map(format => ({syncDestination:{$type:'SyncDestinationBasedOnHistoryDatabase',format,buffered:true,
        databaseConfig:{$type:'DatabaseConfig',dbFormat:'mysql',host:'example.test',port:'3306',database:'fixture'}},
        syncStrategy:'SYNC_EVERYTHING'}))
    ];
    const token = {info:{user,createdAt:'2026-01-01T00:00:00.000000000Z',expiresAt:'2099-01-01T00:00:00.000000000Z'},tokenStringWithSignature:'fixture-token'};
    const profile = {user,credentials:{signedBackendToken:token,singleAccessToken:null,llmApiConfig:null,databaseConfig:null},
      config:{syncDestinations:destinations,isOnlineAccount:true}};
    const historyContext = {programId:'edusquirrel',scenarioId:'workbookTest',userId:user.id,keyForSerialisation:'demo-feedback-1_history'};
    const answer = 'This answer was restored during the first automatic login.';
    const edited = 'This updated answer should survive reload.';
    const savedHistory = {format:'TextInputWithLlmGradingAndScaffoldingFormat', historyJson:{events:{values:[
      {$type:'AnswerChangedEvent',eventId:'a86a2e47-40ed-4c65-9fd7-01bf45460b73',newState:answer,updateImportance:'MAJOR',timestamp:'2026-01-01T12:00:00.000000000Z'}]}}};
    const histories = new Map(formats.map(format => [format, savedHistory]));
    function mergeHistory(previous, incoming) {
      assert.equal(previous.format, incoming.format);
      const byId = new Map();
      for (const event of [...previous.historyJson.events.values, ...incoming.historyJson.events.values]) {
        if (byId.has(event.eventId)) assert.deepEqual(event, byId.get(event.eventId), 'an event ID names immutable content');
        else byId.set(event.eventId, event);
      }
      return {...incoming, historyJson:{events:{values:[...byId.values()]}}};
    }
    let navigations = 0, confirmReset = false;
    const {page, errors, close} = await openPage({execute: command => {
      if (command.name === 'login-command') return {userKnown:true,tokenValid:true,allUserInfo:profile};
      if (command.name === 'fetch-events-from-db-request') {
        const json = histories.get(command.json.databaseFormat);
        return {fetchedElements:json ? [[historyContext, json]] : []};
      }
      if (command.name === 'sync-histories-to-db-request') {
        const previous = histories.get(command.json.databaseFormat);
        const previousIds = new Set(previous ? previous.historyJson.events.values.map(event => event.eventId) : []);
        const storedIds = new Set();
        for (const history of command.json.histories) {
          const events = history.historyJson.events.values;
          // After the confirmed reset, the default (empty) answer is stored as well.
          if (events.some(event => event.newState === answer || event.newState === edited || (confirmReset && event.newState === ''))) {
            histories.set(command.json.databaseFormat, mergeHistory(histories.get(command.json.databaseFormat), history));
            events.forEach(event => storedIds.add(event.eventId));
          }
        }
        return syncSuccess({elementsAdded:[...storedIds].filter(id => !previousIds.has(id)),
          elementsUnchanged:[...storedIds].filter(id => previousIds.has(id))});
      }
      throw new Error('Unexpected command ' + command.name);
    }});
    try {
      page.on('dialog', dialog => confirmReset ? dialog.accept() : dialog.dismiss());
      page.on('framenavigated', frame => { if (frame === page.mainFrame() && frame.url().includes('/homepage/')) navigations++; });
      await page.goto(origin + '/seed');
      await page.evaluate(() => localStorage.setItem('obsolete-local-answer-fixture', 'obsolete data'));
      await putRecords(page, 'EvaDidCacheDb', 'cache', [{id:'edusquirrel-session', value:JSON.stringify(profile)}, {id:'unrelated-cache-fixture', value:'keep this cache'}]);
      await putRecords(page, 'EvaDidInteractionDB', 'variableHistoryStore', [{id:'unreadable-record-fixture', value:'obsolete data'}]);
      const historyKeys = () => readStore(page, 'EvaDidInteractionDB', 'variableHistoryStore', null, {keys:true});
      const textarea = expected => page.waitForFunction(value => document.querySelector('.text-input-feedback textarea')?.value === value, expected);
      await page.goto(origin + '/homepage/workbookDesign/');
      await page.locator('.select-language-line > div:has(.flag-fill-british-blue)').click();
      const feedbackTitle = JSON.parse(await readFile(path.join(root, 'resources/languageMaps/eva/testWorkbook/map-en.json'), 'utf8')).sec7;
      await page.locator('.section-block').filter({hasText:feedbackTitle}).click();
      const input = page.locator('.text-input-feedback textarea');
      await input.waitFor();
      await textarea(answer);
      assert.equal(navigations, 1, 'the restored answer appears without reloading');
      await page.locator('.select-language-line > div:has(.flag-fill-german-red)').click();
      assert.equal(await input.inputValue(), answer);
      const writes = formats.map(format => page.waitForResponse(response => {
        if (!response.url().endsWith('/executeCommand') || response.request().method() !== 'POST') return false;
        const command = readCommandRequest(response.request());
        return command.name === 'sync-histories-to-db-request' && command.json.databaseFormat === format &&
          command.json.histories.some(history => JSON.stringify(history.historyJson).includes(edited));
      }));
      await input.fill(edited);
      await Promise.all(writes);
      assert(formats.every(format => histories.get(format).historyJson.events.values.some(event => event.newState === edited)));
      await page.reload();
      await page.locator('.select-language-line > div:has(.flag-fill-british-blue)').click();
      await page.locator('.section-block').filter({hasText:feedbackTitle}).click();
      await textarea(edited);
      assert.equal(navigations, 2);
      assert.equal(await page.locator('.container-login').count(), 0, 'reload preserves cached authentication');
      assert((await historyKeys()).includes('unreadable-record-fixture'), 'one unreadable record must not erase the store');
      await page.locator('.select-language-line > div:has(.flag-fill-german-red)').click();
      await page.locator('.workbook-user-menu-button').click({modifiers:['Shift']});
      // Resetting all answers asks first and keeps the local stores and login; HomepageStateSpec covers what it syncs.
      const reset = page.getByRole('menuitem', {name:'Alle Antworten zurücksetzen', exact:true});
      await reset.click();
      assert.equal(await input.inputValue(), edited, 'dismissing confirmation changes nothing');
      confirmReset = true;
      await reset.click();
      await textarea('');
      assert.equal(navigations, 2, 'resetting does not reload');
      assert((await historyKeys()).includes('unreadable-record-fixture'), 'local answer stores are not cleared');
      assert.equal(await cachedValue(page, 'unrelated-cache-fixture'), 'keep this cache');
      assert.equal(await page.locator('.container-login').count(), 0, 'reset preserves cached authentication');
      assert.deepEqual(errors, []);
    } finally { await close(); }
  });
});
