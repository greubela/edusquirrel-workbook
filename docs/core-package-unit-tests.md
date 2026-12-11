# Shared-core test guide

Shared domain behavior runs on both JVM and Scala.js. Keep tests alongside the
matching production package under `modules/core/shared/src/test/scala`; use
`modules/core/js`/`core/jvm` for platform boundaries and client/worker/server suites
for their adapters. Tests in a parent package can exercise subpackages, so absence
of a same-package spec is not a coverage measurement.

## Finding tests

Shared tests cover domain transitions, validation, serialization and supported
execution; adapter tests cover platform-specific transport and lifecycle. Use
`rg --files modules | rg '(Spec|Test)\.scala$'` for the current inventory.

## Run tests

Shared core tests (`modules/core/shared`) run on the JVM only, several times faster than on Scala.js;
`coreJS/test` runs the suites of `modules/core/js`, which test what differs on that platform (time,
facades, workers). When shared code turns out to behave differently on Scala.js (for example around
`Instant`), add a case there or in the client tests.

Compile only the platform the change needs: a fresh build of `coreJVM` and its tests takes about
3 minutes, of `coreJS` and `client` about as long again.

```sh
sbt coreJVM/test                 # core logic
npm ci
sbt coreJS/test client/test      # client, facades and browser-platform code
```

Node dependencies include jsdom for DOM fixtures. Browser checks additionally
require rebuilt client/worker artifacts and Playwright Chromium:

```sh
sbt buildClientDev buildWorkerDev
npx playwright install chromium
npm run test:static
npm run test:workbooks
```

The MySQL integration suite needs a disposable MySQL 8.4, for example in Docker
(the variables match the CI job):

```sh
docker run -d --name edu-mysql -p 3306:3306 -e MYSQL_DATABASE=edusquirrel_account_test \
  -e MYSQL_USER=account_test -e MYSQL_PASSWORD=disposable -e MYSQL_RANDOM_ROOT_PASSWORD=yes mysql:8.4
SQL_HOST=127.0.0.1 SQL_PORT=3306 SQL_DATABASE=edusquirrel_account_test SQL_USER=account_test \
  SQL_PW=disposable SERVER_SECRET=disposable sbt 'server / MysqlIntegration / test'
```

`ProgrammingUnitTestGraderSpec` (coreJVM) grades answers through the worker's
unit-test harness in a local `python3` via the test-only `CPythonRuntime` client; it
is skipped when no `python3` is installed.

[Core coverage](../.github/workflows/core-coverage.yml) instruments shared and JVM
core code and requires branch coverage above 60%; it runs on pushes to `main`, not in pull
requests. Run locally with `sbt 'project coreJVM' coverage test coverageReport`. Scoverage
cannot instrument Scala 3 Scala.js; JavaScript adapters remain covered by functional tests.

For a narrow shared package:

```sh
sbt 'coreJVM/testOnly *RemoteHistoryCacheSpec *InteractionHistorySpec'
```

The [CI workflow](../.github/workflows/tests.yml) runs every Scala module, static
checks and browser checks. Domain tests should not require live backend accounts,
network timing or production databases. Use deterministic inputs, in-memory
services, injected schedulers and controlled futures. Restore DOM globals and
cancel owned subscriptions/timers so one suite cannot alter another's environment.

## Coverage and serialization are different checks

Only types crossing a [serialization boundary](serialization-boundaries.md) have
codecs, and the compiler rejects a boundary type without one. Round-trip tests
show that a codec encodes; behavioral tests must also check what a decoded model
can do, validation failures and protocol compatibility.

When measuring coverage, report the tool, platform, source scope and current
revision. Line/branch measurements, class inventories and test totals answer
different questions. Do not reuse historical percentages after code moves or API
removal, and do not add artificial assertions just to raise a count.

## Keep the suite focused

- Test each behavior once, at the lowest level that can show it: a core spec before a client
  (jsdom) spec, and a client spec before a browser check.
- One action, several properties: run the action once and assert everything it should change,
  rather than repeating it in one test per property.
- One test, one action: split tests that do A, check A, then do B and check B.
- Parametrize over representative boundaries, not full cross products; fold single-construct
  examples into one program where every line still reports separately.
- Share immutable expensive fixtures (built workbooks, parsed programs) per suite. Inject timers
  and debounces instead of waiting for real time.

Keep checks for domain behavior, saved-data compatibility, persistence,
authentication and execution. Browser checks should exercise integration that
unit tests cannot prove. The [runner](../tools/dev/run-workbook-browser-tests.mjs) runs three
isolated suites at a time, longest first by their CI durations, which also balance the shards
(`WORKBOOK_TEST_CONCURRENCY`), with Playwright's Chromium
or `CHROMIUM_PATH`, and serves the vendored CodeMirror bundle as the site does. Filter by file name
(`npm run test:workbooks -- codemirror`); single files also run with `node --test`. Launch Chromium
once per file and give each scenario its own context, as `account-session` does.

Do not freeze chapter counts, lesson wording, button inventories, CSS dimensions
or source-code spelling in automated tests. Review those when editing content or
presentation. `WorkbookDefinitionsSpec` checks the current catalogue factories
for unique element IDs and serialization without fixing their lesson structure.

CI ([tests.yml](../.github/workflows/tests.yml)) runs each suite once: `scala-jvm` runs the core
tests, the server, its MySQL integration and the assembly check; `scala-js` the Scala.js modules;
on `main`, `core-coverage` reruns the core tests instrumented, and the Pages build runs alongside
the tests. Browser bundles link in their own job; the Chromium suites run in three shards
(`WORKBOOK_TEST_SHARD=i/n`). The required `tests` status gates everything.

About half of a clean `core` compile is macro expansion (mostly uPickle `derives ReadWriter`, then
the fastparse grammars); `ThisBuild / usePipelining` lets downstream modules type-check meanwhile.
Deleting fast assertions barely changes compile time; removing duplicated scenarios, generated case
matrices and whole-application browser boots does.
Run MySQL tests only against a disposable localhost database: the suite clears its tables and
refuses any database other than `edusquirrel_account_test` on localhost.
