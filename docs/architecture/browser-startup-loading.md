# Browser startup and optional runtime loading

The page document `homepage/app.html` loads `artifacts/newest/client.js` through a native module script
marked `data-eva-client`. Until the page mounts, the document itself shows the start image in `#app`, the same on every
page: the site's name above a moving bar (`homepage/css/page-start.css`). It copies no part of a page, so nothing has to
be kept alike. `MainApp` mounts after DOM readiness. Asset paths derive
from that script URL, supporting both local preview and repository-prefixed sites.
`SitePages` picks the page by its address (`SiteRoute`): it adds the page's stylesheets (render-blocking), mounts
and starts the page (a workbook through `HomepageStartupLogic.initHomepage`, an editor page, the grading page or the
feedback demo), which share `HomepageStartupLogic`'s preheating, mounting (`renderElementIntoApp`) and
language startup (`startLanguages`).

`HomepageStartupLogic.preheat(turtle)` starts CodeMirror, Algebrite and configuration
loading before rendering, independently of editor creation; a page that only goes on to another one
([shape of the day](workbooks/shape-of-the-day.md)) preheats nothing. Turtle pages (`WorkbookFactory.preloadsTurtle`, read by `SitePages`) also
preheat Snap and JSXGraph. Mounting never awaits these requests, language-cache
restoration or remote refresh. CodeMirror keeps an editable textarea until ready.
Dependency failures have bounded deadlines and remain local to their consumers.

## Ownership

Native bindings and loading support live in
`modules/core/js/src/main/scala/it/evadid/facades/`, with one facade file per
dependency and private CodeMirror implementation helpers in `internal`.
`EvaExternalDependency[T]` separates shared code readiness (`preload`) from typed
handle access (`createInstance`). Editors and interpreters belong to individual
consumers; library APIs such as Algebrite are shared. Synchronous renderers may use
`createLoadedInstance` after awaiting readiness.

Page startup owns scheduling and configuration. Facades declare their native code as a
`NativeRuntime` (compatibility patches included) and create native handles; all of it is
loaded through `FetchFromRemote.getAsResource`, which fetches in parallel, runs in order and
retries failed loads ([native dependency loading](native-dependency-loading.md)). CodeMirror imports one vendored
module, `resources/programs/20261211CodeMirror/codemirror.js`: a third-party file
like Snap's and JSXGraph's, which nothing in this repository builds. It ends in `.js`, not
`.mjs`: some static servers (such as Python's `http.server` on Windows) send `.mjs` as
`text/plain`, which browsers refuse for module scripts. Its header lists
the bundled npm packages, their versions and licence. To update it, bundle newer
versions as one ES module exporting the names the facade reads (`CodeMirror.scala`),
put it in a new dated `resources/programs/` folder with that header, and point the
facade there. Python initializes Pyodide inside the command worker, which therefore
starts as a module worker (`Workers.module`); the page's shared worker that preloads Python loads it at page start
(`worker.loadPython`), so the first check does not wait for it: Pyodide 314 and later load only as an ES
module (`pyodide.mjs`, imported by the facade) and refuse classic workers. To update
Pyodide, change the version in `package.json` and the facade's CDN folder together; the
browser tests serve the installed package under the version it names.
Mounted editors own cleanup and discard late completion after unmount. Scala editor
settings and flowchart results stay typed; JavaScript conversion belongs only at
the external browser API boundary.

## Configuration

`ClientRuntimeConfig.settings` reads the public `deployment/client/.env` relative to the
site root, once per page; failure or its deadline selects defaults. A deployment may instead set
`window.EDUSQUIRREL_CLIENT_CONFIG` before the client script runs.

`EDUSQUIRREL_BACKEND_URL` (an `http(s)://host[:port]` origin) replaces the production
backend, for example `http://localhost:9000` for a local server started with
`SERVER_ALLOWED_ORIGINS` naming the page's origin (see [deployment](../workflow/deployment.md#local-backend)).
Backend commands wait for the configuration; an invalid address fails each of them.

`EDUSQUIRREL_BACKEND_MODULE_WORKERS` sets the warm pool size (default 1; 0 disables
warmup). `EDUSQUIRREL_BACKEND_MODULE_WORKER_SCRIPT` overrides the worker URL,
relative to the page. On-demand workers count toward the pool. Bundle selection
belongs to the HTML script's `src`, independently of runtime configuration.

## Verification

CI permits Chromium's sandbox through an executable-scoped AppArmor profile on
Ubuntu. The browser runner checks sandbox startup before running workbook tests.

See the [test guide](../workflow/tests.md) for module checks and rebuilt
browser artifacts. Run `npm run test:workbooks -- startup-loading codemirror worker-execution`
for stalled loads, reuse and unmount cleanup; failed loads and their retries are tested in sbt. Startup
fixtures cover both site-root and GitHub Pages repository paths.

EVA translation sources use the resource inventory generated by
`project/LanguageMapInventory.scala` during client compilation. Only existing
`map-*.json` files are requested; adding a translation requires rebuilding the
client. CodeMirror needs no external host in the pages' content security policy.
