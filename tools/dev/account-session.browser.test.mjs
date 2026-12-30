import {routeCodeMirrorBundle} from './codemirror-test-modules.mjs';
import {commandResponse, readCommandRequest} from './command-request.mjs';
import {syncSuccess} from './sync-success-fixture.mjs';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import path from 'node:path';
import {after, before, describe, test} from 'node:test';
import {chromium} from 'playwright';
import {chooseHumanLanguage, chooseSection, editorOpeners} from './workbook-navigation.mjs';
import {routeSite} from './site-files.mjs';

// What logging in needs a real browser for: the backend transport, IndexedDB and localStorage across reloads, the
// session download on logout. Login states, saved and malformed cached logins, the credentials form and the commands
// syncing sends are tested in sbt against a fake backend:
// LoginActionStateSpec, UserSessionControlSpec, SavedLoginSpec, SessionCredentialsEditorSpec, HomepageStateSpec.
// The suites share one Chromium and run concurrently, each in its own context (fresh storage); a suite's tests share
// its page and run in order.
const root = path.resolve(import.meta.dirname, '../..');
const origin = 'http://localhost:9000';
const corsHeaders = {'access-control-allow-origin':origin,'access-control-allow-credentials':'true',
  'access-control-allow-methods':'POST, OPTIONS','access-control-allow-headers':'Content-Type, Authorization, Content-Encoding'};

let browser;
before(async () => { browser = await chromium.launch({executablePath:process.env.CHROMIUM_PATH || chromium.executablePath(),chromiumSandbox:true}); });
after(() => browser?.close());

// Opens a page in a fresh context, whose pages are served the repository, an empty `/seed` page and, through `execute`, backend commands.
async function openPage({execute, onMissing = () => {}} = {}) {
  const context = await browser.newContext();
  // As in the other workbook suites: in CI, three suites of this file and two other files load the client at once,
  // and a page load (more so with a cached login) can take nearly 30 s, Playwright's default.
  context.setDefaultTimeout(60000);
  const errors = [];
  context.on('page', next => next.on('pageerror', error => errors.push(error.message)));
  const page = await context.newPage();
  const backend = async route => {
    if (route.request().method() === 'OPTIONS') return route.fulfill({status:204,headers:corsHeaders});
    const command = readCommandRequest(route.request());
    const value = await execute(command, route.request());
    if (value === undefined) return route.fulfill({status:503,headers:corsHeaders,body:'Unavailable'});
    return route.fulfill({headers:corsHeaders,contentType:'application/json',body:commandResponse(command,value,'FixtureResponse')});
  };
  await routeSite(context, root, {onMissing, handle: (route, url) => {
    if (url.pathname === '/executeCommand' && execute) return backend(route);
    if (url.origin === origin && url.pathname === '/seed') return route.fulfill({contentType:'text/html',body:'<html></html>'});
  }});
  await routeCodeMirrorBundle(context);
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

// Resolves the stored record's value (undefined when absent) or, without an `id`, the values of all records.
/** The `field` of the records of a store (of the one with `id`), at the database's current version. */
function readStore(page, dbName, storeName, id, field = 'value') {
  return page.evaluate(({dbName, storeName, id, field}) => new Promise((resolve, reject) => {
    const open = indexedDB.open(dbName);
    open.onerror = () => reject(open.error);
    open.onsuccess = () => {
      const db = open.result;
      if (!db.objectStoreNames.contains(storeName)) { db.close(); resolve(id === undefined ? [] : undefined); return; }
      const store = db.transaction(storeName, 'readonly').objectStore(storeName);
      const request = id === undefined ? store.getAll() : store.get(id);
      request.onsuccess = () => { db.close(); resolve(id === undefined ? request.result.map(record => record[field]) : request.result?.[field]); };
      request.onerror = () => reject(request.error);
    };
  }), {dbName, storeName, id, field});
}

const cachedValue = (page, id) => readStore(page, 'EvaDidCacheDb', 'cache', id);
const cachedSession = async page => { const value = await cachedValue(page, 'edusquirrel-session'); return value ? JSON.parse(value) : null; };

const english = file => readFile(path.join(root, 'resources/languageMaps/eva', file, 'map-en.json'), 'utf8').then(JSON.parse);
const [basic, testWorkbook] = await Promise.all([english('basic'), english('testWorkbook')]);

describe('account session', {concurrency:true}, () => {
  describe('signing in by mail', {concurrency:false}, () => {
    const requests = [], requestHeaders = [], missingTranslations = [];
    const destinations = ['BlobFormat', 'RelationalFormat'].map(format => ({
      syncDestination: {$type:'SyncDestinationBasedOnHistoryDatabase', format, buffered:false,
        databaseConfig: {$type:'DatabaseConfig', dbFormat:'mysql', host:'history.example.invalid', port:'3306', database:'history_db'}}
    }));
    const backend = {transportFailure:false, unknownAccount:false};
    let page, errors, close, login, connections;
    const status = pattern => page.waitForFunction(source => new RegExp(source, 'i').test(document.querySelector('.section-continue [role="status"]').textContent), pattern.source);
    const logins = () => requests.filter(command => command.name === 'login-command');
    const openConnections = async () => {
      await page.locator('.workbook-user-menu-button').click({modifiers:['Shift']});
      await page.getByRole('menuitem', {name:'Session connections', exact:true}).click();
    };
    const storedSecrets = () => page.evaluate(() => /ephemeral-browser-key|ephemeral-database-password|mock-token|emailed-token/.test(JSON.stringify(localStorage)));
    before(async () => {
      ({page, errors, close} = await openPage({
        onMissing: pathname => { if (pathname.includes('/languageMaps/eva/')) missingTranslations.push(pathname); },
        execute: (command, request) => {
          requests.push(command);
          requestHeaders.push(request.headers());
          if (backend.transportFailure) return undefined;
          switch (command.name) {
            case 'create-account': return {accountCreated:false,token:null};
            case 'login-command': {
              const user = {name:'Different Name',id:'test-user',mail:'first.last@example.org'};
              const token = {info:{user,createdAt:'2026-10-13T01:40:00.000000000Z',expiresAt:'2099-01-01T00:00:00.000000000Z'},tokenStringWithSignature:'mock-token'};
              return {userKnown:true,tokenValid:true,allUserInfo:{
                user,credentials:{signedBackendToken:token,singleAccessToken:null,llmApiConfig:null,databaseConfig:null},config:{syncDestinations:destinations,isOnlineAccount:true}}};
            }
            case 'fetch-history-information-request': return {historyOnlyLatest:[],full:[],metadataOnly:[],cursors:[]};
            case 'sync-histories-to-db-request': return syncSuccess({
              elementsAdded: [...new Set(command.json.histories.flatMap(history => history.historyJson.events.values.map(event => event.eventId)))]});
            case 'clear-values-in-db-request': return syncSuccess();
            case 'auth-mail-request': return {associatedUser:null,sent:!backend.unknownAccount};
            default: throw new Error('Unexpected command ' + command.name);
          }
        }
      }));
      page.on('console', msg => { if (process.env.LOGIN_TEST_DEBUG) console.error(msg.text()); });
      await page.goto(origin + '/homepage/workbook/design/');
      login = page.locator('.section-continue .login-area').first();
      connections = page.getByRole('dialog', {name:'Session connections'});
      await page.waitForFunction(() => [...document.querySelectorAll('.container-login input[placeholder]')].every(input => input.placeholder && !input.placeholder.startsWith('[')));
    });
    after(() => close?.());

    test('only the button requests a login mail; a failed send can be retried; an unknown account is reported', async () => {
      await login.locator('.login-email-input').fill('first.last@example.org');
      await login.locator('.login-name-input').fill('  emailed-token  ');
      await login.locator('button').first().click();
      await status(/gesendet|sent/);
      assert.equal(requests.filter(command => command.name === 'auth-mail-request').length, 1, 'mail requests only follow the explicit button');
      backend.transportFailure = true;
      await login.locator('button').first().click();
      await status(/server.*(could not send|konnte keinen)/);
      assert.equal(await login.locator('button').first().isDisabled(), false, 'mail-service failures allow retry');
      backend.transportFailure = false;
      backend.unknownAccount = true;
      await login.locator('button').first().click();
      await status(/No account|kein Konto/);
      backend.unknownAccount = false;
    });

    test('the emailed token signs in, keeping credentials out of localStorage', async () => {
      await login.locator('button').last().click();
      await page.waitForFunction(() => !document.querySelector('.container-login'));
      assert.equal(logins().at(-1).json.accessToken[1].token, 'emailed-token');
      assert(!await storedSecrets(), 'credentials stay out of localStorage');
    });

    test('session connections are cached in IndexedDB, never localStorage, and survive a reload that validates the cached token', async () => {
      await openConnections();
      await connections.getByLabel('Use my MySQL database').check();
      await connections.getByLabel('Host', {exact:true}).fill('db.fixture.invalid');
      await connections.getByLabel('Database', {exact:true}).fill('user_history');
      await connections.getByLabel('User', {exact:true}).fill('session-owner');
      await connections.getByLabel('Password', {exact:true}).fill('ephemeral-database-password');
      await connections.getByLabel('Use my LLM configuration').check();
      await connections.getByLabel('Chat completion URL').fill('https://fixture.invalid/chat');
      await connections.getByLabel('API key').fill('ephemeral-browser-key');
      await connections.getByRole('button', {name:'Apply', exact:true}).click();
      await connections.waitFor({state:'detached'});
      // Which commands use the connections is tested in sbt (HomepageStateSpec); here, where the browser keeps them.
      for (const deadline = Date.now() + 10000; !(await cachedSession(page))?.credentials.databaseConfig;) {
        assert(Date.now() < deadline, 'the connections are cached');
        await page.waitForTimeout(50);
      }
      assert(!await storedSecrets());
      const cached = await cachedSession(page);
      assert.equal(cached.credentials.signedBackendToken.tokenStringWithSignature, 'mock-token');
      assert.equal(cached.credentials.singleAccessToken.token, 'emailed-token');
      assert.equal(cached.credentials.llmApiConfig.apiKey, 'ephemeral-browser-key');
      assert.equal(cached.credentials.databaseConfig.password, 'ephemeral-database-password');
      const loginsBeforeReload = logins().length;
      await page.reload();
      await page.waitForFunction(() => document.querySelector('.workbook-user-menu-button') && !document.querySelector('.container-login'));
      assert.equal(logins().length, loginsBeforeReload + 1, 'reload validates the cached signed token');
      assert.deepEqual(logins().at(-1).json.accessToken[0], 1);
      await openConnections();
      assert.equal(await connections.getByLabel('API key').inputValue(), 'ephemeral-browser-key', 'LLM credentials survive a reload');
      assert.equal(await connections.getByLabel('Password', {exact:true}).inputValue(), 'ephemeral-database-password');
      await connections.getByRole('button', {name:'Cancel', exact:true}).click();
    });

    test('logging out downloads the session without credentials and forgets the login, also where storage denies removal', async () => {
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
      assert.equal(await cachedSession(page), null, 'logout removes the cached login');
      await login.locator('.login-email-input').fill('first.last@example.org');
      await login.locator('button').first().click();
      await status(/gesendet|sent/);
      assert(!requestHeaders.at(-1).authorization, 'logout clears the backend token even when browser storage is unavailable');
      await page.reload();
      await page.locator('.container-login').waitFor();
      assert(!await storedSecrets());
      assert.deepEqual(errors, []);
      assert.deepEqual(missingTranslations, [], 'startup requests only bundled translation files');
    });
  });

  // What the cached login needs a real browser for: IndexedDB and localStorage across reloads. A malformed cached login
  // is tested in UserSessionControlSpec; which store and read commands answers send, also after a reset, in
  // HomepageStateSpec, against a fake backend. Here, the backend only signs in and stores nothing, so that only the
  // browser's own stores can restore an answer.
  describe('automatic login', {concurrency:false}, () => {
    const user = {name:'Sync student', id:'sync-reset-student', mail:'sync-reset@example.test'};
    const destinations = [
      {syncDestination:{$type:'LocalIndexedDbSyncDefinition'}},
      {syncDestination:{$type:'LocalStorageSyncDefinition',maxValueCharakterSize:50000}}
    ];
    const token = {info:{user,createdAt:'2026-01-01T00:00:00.000000000Z',expiresAt:'2099-01-01T00:00:00.000000000Z'},tokenStringWithSignature:'fixture-token'};
    const profile = {user,credentials:{signedBackendToken:token,singleAccessToken:null,llmApiConfig:null,databaseConfig:null},
      config:{syncDestinations:destinations,isOnlineAccount:true}};
    const edited = 'This answer should survive reload.';
    const confirm = {accept:false};
    let page, errors, close, navigations = 0;
    const textarea = expected => page.waitForFunction(value => document.querySelector('.text-input-feedback textarea')?.value === value, expected);
    const storedValues = async () => (await readStore(page, 'EvaDidInteractionDB', 'events', undefined, 'event')).map(String);
    const input = () => page.locator('.text-input-feedback textarea');
    const openFeedbackSection = async () => {
      await chooseHumanLanguage(page, 'English');
      await chooseSection(page, sections => sections.filter({hasText:testWorkbook.sec7}));
    };
    before(async () => {
      ({page, errors, close} = await openPage({execute: command => {
        if (command.name === 'login-command') return {userKnown:true,tokenValid:true,allUserInfo:profile};
        return undefined;
      }}));
      page.on('dialog', dialog => confirm.accept ? dialog.accept() : dialog.dismiss());
      page.on('framenavigated', frame => { if (frame === page.mainFrame() && frame.url().includes('/homepage/')) navigations++; });
      await page.goto(origin + '/seed');
      await putRecords(page, 'EvaDidCacheDb', 'cache', [{id:'edusquirrel-session', value:JSON.stringify(profile)}]);
    });
    after(() => close?.());

    test('the cached login signs in, and an edited answer survives a reload', async () => {
      await page.goto(origin + '/homepage/workbook/design/');
      await openFeedbackSection();
      await input().fill(edited);
      for (const deadline = Date.now() + 10000; !(await storedValues()).some(value => value.includes(edited));) {
        assert(Date.now() < deadline, 'the answer is stored in IndexedDB');
        await page.waitForTimeout(50);
      }
      await page.reload();
      await openFeedbackSection();
      await textarea(edited);
      assert.equal(await page.locator('.container-login').count(), 0, 'reload preserves cached authentication');
    });

    test('resetting all answers asks first, then resets without reloading and keeps the login', async () => {
      await page.locator('.workbook-user-menu-button').click({modifiers:['Shift']});
      const reset = page.getByRole('menuitem', {name:basic['UserMenu-ResetAllData'], exact:true});
      await reset.click();
      assert.equal(await input().inputValue(), edited, 'dismissing confirmation changes nothing');
      confirm.accept = true;
      const before = navigations;
      await reset.click();
      await textarea('');
      assert.equal(navigations, before, 'resetting does not reload');
      assert.equal(await page.locator('.container-login').count(), 0, 'reset preserves cached authentication');
      assert.deepEqual(errors, []);
    });
  });

  // The class overview's page opens its workbook (German by default), restores the cached login, switches to the
  // teacher's preferred language and, for a confirmed teacher only, reads the class's answers from the backend; ClassOverview, SharedAnswers and the share commands are tested in sbt.
  describe('class overview page', {concurrency:false}, () => {
    const teacher = {name:'Teacher', id:'class-teacher', mail:'teacher@example.test'};
    const learners = ['Ada', 'Ben'].map((name, index) => ({name, id:`learner-${index}`, mail:`learner-${index}@example.test`}));
    const token = {info:{user:teacher,createdAt:'2026-01-01T00:00:00.000000000Z',expiresAt:'2099-01-01T00:00:00.000000000Z',
      mailVerified:true,teacherVerified:true},tokenStringWithSignature:'fixture-token'};
    const profile = {user:teacher,credentials:{signedBackendToken:token,singleAccessToken:null,llmApiConfig:null,databaseConfig:null},
      config:{syncDestinations:[{syncDestination:{$type:'SyncDestinationBasedOnHistoryDatabase',format:'RelationalFormat',buffered:false,
        databaseConfig:{$type:'BackendDatabase'}}}],isOnlineAccount:true,preferredHumanLanguage:'English'}};
    const classRequests = [];
    let page, errors, close;
    before(async () => {
      ({page, errors, close} = await openPage({execute: command => {
        switch (command.name) {
          case 'login-command': return {userKnown:true,tokenValid:true,allUserInfo:profile};
          case 'fetch-history-information-request': return {historyOnlyLatest:[],full:[],metadataOnly:[],cursors:[]};
          case 'sync-histories-to-db-request': return syncSuccess();
          case 'class-answers-request':
            classRequests.push(command.json);
            return {shares:learners.map(student => ({workbookId:'MonksWorkbook',student,teacher,since:'2026-12-30T10:00:00.000000000Z'})),
              latest:{historyOnlyLatest:[],full:[],metadataOnly:[],cursors:[]}};
          default: return undefined;
        }
      }}));
      await page.goto(origin + '/seed');
      await putRecords(page, 'EvaDidCacheDb', 'cache', [{id:'edusquirrel-session', value:JSON.stringify(profile)}]);
    });
    after(() => close?.());

    test('a confirmed teacher sees each learner who shared the workbook, in both tabs and their preferred language', async () => {
      await page.goto(origin + '/homepage/tool/class-overview/?workbook=monks');
      for (const learner of learners) await page.getByRole('rowheader', {name:learner.name}).waitFor();
      assert.ok(classRequests.length >= 1, 'the page asks the backend for the class answers');
      await page.getByRole('tab', {name:basic['ClassOverview-TabTasks']}).click();
      for (const learner of learners) await page.locator('.class-overview__tile', {hasText:learner.name}).getByText(basic['ClassOverview-NotAnswered']).waitFor();
      assert.deepEqual(errors, []);
    });
  });

  // What leaving the page needs a real browser for: a reload or a closed tab ends the page before the browser's
  // asynchronous IndexedDB write can run. Without a server, only the browser itself keeps the answer.
  describe('leaving the page right after typing', {concurrency:false}, () => {
    let page, errors, close;
    const input = () => page.locator('.text-input-feedback textarea');
    const openFeedbackSection = async () => {
      await chooseHumanLanguage(page, 'English');
      await chooseSection(page, sections => sections.filter({hasText:testWorkbook.sec7}));
    };
    before(async () => {
      ({page, errors, close} = await openPage());
      await page.goto(origin + '/homepage/workbook/design/');
      // Start local usage explicitly: there is no default user.
      await page.locator('.section-register .login-area').nth(1).locator('button').click();
      await openFeedbackSection();
    });
    after(() => close?.());

    test('keeps what was typed last when the page is reloaded or closed at once', async () => {
      await input().fill('Typed right before reloading.');
      await page.reload();
      await openFeedbackSection();
      await page.waitForFunction(value => document.querySelector('.text-input-feedback textarea')?.value === value, 'Typed right before reloading.');
      await input().fill('Typed right before closing.');
      const context = page.context();
      // Like closing the tab: the page is hidden and left, as a tab is.
      await page.close({runBeforeUnload:true});
      page = await context.newPage();
      await page.goto(origin + '/homepage/workbook/design/');
      await openFeedbackSection();
      await page.waitForFunction(value => document.querySelector('.text-input-feedback textarea')?.value === value, 'Typed right before closing.');
      assert.deepEqual(errors, []);
    });

    test('keeps the line typed last in the code editor when the page is reloaded at once', async () => {
      const openCodeEditor = async () => {
        await chooseSection(page, sections => sections.first());
        await editorOpeners(page).last().click();
        const code = page.locator('dialog[open] .eva-editor .cm-content');
        await code.waitFor();
        return code;
      };
      const code = await openCodeEditor();
      // The new line goes below the last statement of the program's start.
      await code.click();
      await page.keyboard.press('ControlOrMeta+End');
      await page.keyboard.press('ArrowUp');
      await page.keyboard.press('End');
      await page.keyboard.type('\nsquare(47);');
      await page.reload();
      await chooseHumanLanguage(page, 'English');
      const reopened = await openCodeEditor();
      await page.waitForFunction(element => element.textContent.includes('square(47);'), await reopened.elementHandle());
      assert.deepEqual(errors, []);
    });
  });
});
