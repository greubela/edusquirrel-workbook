# Tests: locations, commands and CI

Keep tests beside the matching production package under `modules/core/shared/src/test/scala`; use
`modules/core/js`/`core/jvm` for platform boundaries and the client, worker and server suites for their adapters.
What a test checks and where it belongs: [AGENTS.md](../../AGENTS.md#tests). Inventory:
`rg --files modules | rg '(Spec|Test)\.scala$'` (a parent package's spec may cover subpackages).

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
sbt 'coreJS/test ; client/test'  # client, facades and browser-platform code
```

Node dependencies include jsdom for DOM fixtures. Browser checks additionally
require rebuilt client/worker artifacts and Playwright Chromium:

```sh
sbt buildClientDev buildWorkerDev
npx playwright install chromium
npm run test:static
npm run test:workbooks
```

The MySQL integration suite needs a disposable MySQL (`MYSQL_IMAGE` of `deployment/lib/common.sh`); it clears its
tables and refuses any database other than `edusquirrel_account_test` on localhost. For example in Docker (the variables match the CI job):

```sh
MYSQL_IMAGE=$(sed -n 's/^MYSQL_IMAGE=//p' deployment/lib/common.sh)
docker run -d --name edu-mysql -p 3306:3306 -e MYSQL_DATABASE=edusquirrel_account_test \
  -e MYSQL_USER=account_test -e MYSQL_PASSWORD=disposable -e MYSQL_RANDOM_ROOT_PASSWORD=yes "$MYSQL_IMAGE"
SQL_HOST=127.0.0.1 SQL_PORT=3306 SQL_DATABASE=edusquirrel_account_test SQL_USER=account_test \
  SQL_PW=disposable SERVER_SECRET=disposable sbt 'server / MysqlIntegration / test'
```

`ProgrammingUnitTestGraderSpec` (coreJVM) grades answers through the worker's
unit-test harness in a local `python3` via the test-only `CPythonRuntime` client; it
is skipped when no `python3` is installed.

[Core coverage](../../.github/workflows/core-coverage.yml) instruments shared and JVM
core code and requires branch coverage above 60%; it runs on pushes to `main`, not in pull
requests. Run locally with `sbt 'project coreJVM' coverage test coverageReport`. Scoverage
cannot instrument Scala 3 Scala.js; JavaScript adapters remain covered by functional tests. Report coverage with
tool, platform, scope and revision; never reuse historical percentages or add assertions just to raise it.

For a narrow shared package:

```sh
sbt 'coreJVM/testOnly *RemoteHistoryCacheSpec *InteractionHistorySpec'
```

Domain tests need no live accounts, network timing or production databases: use deterministic inputs, in-memory
services, injected schedulers and controlled futures, restore DOM globals and cancel owned subscriptions and timers.
Codec tests follow the [serialization boundaries](../architecture/serialization-boundaries.md#maintaining-tests).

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

`WorkbookDefinitionsSpec` checks every catalogue factory for unique element IDs and serialization without fixing its
lesson structure; no test freezes chapter counts, lesson wording or source-code spelling. Suite time comes from
duplicated scenarios, generated case matrices and whole-application browser boots, not from fast assertions.

The [browser runner](../../tools/dev/run-workbook-browser-tests.mjs) runs three isolated suites at a time
(`WORKBOOK_TEST_CONCURRENCY`), longest first by their CI durations, with Playwright's Chromium or `CHROMIUM_PATH`, and
serves the vendored CodeMirror bundle as the site does. Filter by file name (`npm run test:workbooks -- codemirror`);
single files also run with `node --test`. Launch Chromium once per file and give each scenario its own context, as
`account-session` does.

## CI

[tests.yml](../../.github/workflows/tests.yml) runs each suite once: `scala-jvm` the core tests, the server, its MySQL
integration and the assembly check; `scala-js` the Scala.js modules; browser bundles link in their own job and the
Chromium suites run in three shards (`WORKBOOK_TEST_SHARD=i/n`). The required `tests` status gates everything.
The sbt jobs restore their incremental build from another commit's cache together with sbt's disk cache
(`~/.cache/sbt/v2`): `target/out` links Zinc's analyses, classes and jars into it, so without it Zinc compiles
everything again. [prune-sbt-disk-cache.sh](../../tools/dev/prune-sbt-disk-cache.sh) keeps it to one build's size. On
`main`, `core-coverage` reruns the core tests instrumented, beside the Pages build.

## Browser tests in agent containers

`npm run test:workbooks` launches Chromium with its sandbox, which fails as root in agent containers. Do not disable the
sandbox in the repository; point `CHROMIUM_PATH` at a wrapper that adds `--no-sandbox`
(`/usr/local/bin/chromium-nosandbox` where the setup script installed it; otherwise create it):

```bash
mkdir -p tmp/work/tooling
printf '#!/bin/sh\nexec /opt/pw-browsers/chromium --no-sandbox "$@"\n' > tmp/work/tooling/chrome-nosandbox
chmod +x tmp/work/tooling/chrome-nosandbox
CHROMIUM_PATH=$PWD/tmp/work/tooling/chrome-nosandbox npm run test:workbooks -- <file-name-filter>
```

The tests need `artifacts/newest/client.js` and `worker.js`: build them with `sbt -batch buildClientDev buildWorkerDev`,
or, when only tests changed, unpack the `browser-bundles-*` artifact of a CI run on the same client code.
