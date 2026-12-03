# Shared-core test guide

Shared domain behavior runs on both JVM and Scala.js. Keep tests alongside the
matching production package under `modules/core/shared/src/test/scala`; use
`modules/core/js`/`core/jvm` for platform boundaries and client/worker/server suites
for their adapters. Tests in a parent package can exercise subpackages, so absence
of a same-package spec is not a coverage measurement.

## Finding tests

Behavioral suites live beside their production packages in each module's
`src/test/scala/` tree. Shared tests cover domain transitions, validation,
serialization and supported execution on both platforms; adapter tests cover
platform-specific transport and lifecycle behavior.

Use `rg --files modules | rg '(Spec|Test)\.scala$'` for the current inventory.

## Run tests

Shared core tests behave alike on both platforms; one run is enough for everyday work. Prefer
Scala.js, the platform of the deployed client:

```sh
npm ci
sbt coreJS/test client/test worker/test server/test
```

`coreJVM/jvmPlatformTests` runs the suites under `modules/core/jvm` alone; add `coreJVM/test`
when changing platform boundaries.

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
core code and requires branch coverage above 60%. It runs on pushes to `main` (the Pages
deploy), not in pull requests. Run locally with
`sbt 'project coreJVM' coverage test coverageReport`. CI uploads reports and keeps
instrumented output out of normal build caches. Scoverage does not support Scala 3
Scala.js instrumentation; JavaScript adapters remain covered by functional tests.

For a narrow shared package:

```sh
sbt 'coreJVM/testOnly *RemoteHistoryCacheSpec *InteractionHistorySpec'
sbt 'coreJS/testOnly *RemoteHistoryCacheSpec *InteractionHistorySpec'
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
unit tests cannot prove. The runner runs three isolated suites at a time (`WORKBOOK_TEST_CONCURRENCY`
sets another number), the longest first, reports each
suite's duration and uses Playwright's Chromium, or `CHROMIUM_PATH` when set. It serves
the CodeMirror bundle it builds from the locked npm packages, as the site does. Use its
filename filter for focused runs, for example `npm run test:workbooks -- codemirror`;
single files also run with `node --test`. Related scenarios share one browser: launch Chromium
once per file and give each scenario its own context, as `account-session` does, so they can run
concurrently with isolated storage.

Do not freeze chapter counts, lesson wording, button inventories, CSS dimensions
or source-code spelling in automated tests. Review those when editing content or
presentation. `WorkbookDefinitionsSpec` checks the current catalogue factories
for unique element IDs and serialization without fixing their lesson structure.

CI ([tests.yml](../.github/workflows/tests.yml)) runs each test suite once: shared core tests on
Scala.js (`scala-js`); `scala-jvm` runs the JVM-only core suites, the server, its MySQL integration
and the assembly check. On `main`, `core-coverage` also runs the shared tests instrumented on the
JVM. Browser bundles link in their own job and the Chromium suites run in two shards
(`WORKBOOK_TEST_SHARD=i/n`). The required `tests` status gates everything.

About half of a clean `core` compile is macro expansion: roughly a quarter uPickle
`derives ReadWriter` (median 45 ms per derivation, large sealed hierarchies up to seconds) and a fifth
the fastparse grammars. `ThisBuild / usePipelining` lets downstream modules and test sources
type-check while that expansion runs. Deleting fast assertions barely changes compile time; removing
duplicated scenarios, generated case matrices and whole-application browser boots does.
Run MySQL tests only against a disposable localhost database: the suite clears its tables and
refuses any database other than `edusquirrel_account_test` on localhost.
