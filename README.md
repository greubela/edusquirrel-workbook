# EduSquirrel Workbook

EduSquirrel builds interactive, multilingual student workbooks with Scala.js and Laminar. Shared models describe sections, exercises and persistent interaction state; browser renderers provide the editors and feedback.

## Repository layout

| Directory | Responsibility |
| --- | --- |
| `modules/core/shared/` | Cross-platform domain models, VM/parser code, workbook elements, authored workbooks and their review schemes, serialization and synchronization contracts |
| `modules/core/js/`, `modules/core/jvm/` | Platform-specific core implementations |
| `modules/client/` | Browser startup, Laminar renderers and editors |
| `modules/worker/` | Scala.js browser worker and shared command execution |
| `modules/server/` | JVM backend and command handlers |
| `homepage/` | Entry pages, CSS and catalogue presentation |
| `resources/` | Language maps, teaching materials and bundled programs/libraries |
| `tools/` | Site assembly, browser checks, fixture generators and optional LLM proxies |
| `artifacts/` | Generated bundles and server assemblies; ignored by Git |
| `project/` | sbt build definitions, plugins and artifact tasks |
| `deployment/` | Deployment scripts per target (`database/` with the authoritative `setup.sql`, `server/`, `client/`), shared `lib/` and ignored `secrets/` with tracked `*.example` templates; `deploy.sh` runs them all, `dev.sh` builds and runs a local stack with a disposable database |
| `docs/` | Maintained architecture, migration status, authoring and development guides |
| `.github/` | CI workflows and repository tooling instructions |
| `target/` | Generated Scala build output and reports; ignored by Git |
| `node_modules/` | Installed Node development dependencies; generated and ignored by Git |
| `_site/`, `dist/` | Generated site/export output; ignored by Git |
| `tmp/` | Ignored local scratch files (`work/`) and short-lived PR screenshots (`pr-screenshots/`); nothing that must last |

Site assembly excludes `tmp/`.

### Choosing a location for new content

| Content | Location |
| --- | --- |
| Domain models, workbook elements/interactions, workbook factories and review schemes (`it.evadid.workbook.content`), validation and serializers shared by JVM and JS | `modules/core/shared/src/main/scala/`; tests in its matching `src/test/scala/` package (`core/jvm` for tests that run Python on CPython) |
| Browser interaction renderers and editors | `modules/client/src/main/scala/`; tests in its matching `src/test/scala/` package |
| Platform-specific code, worker execution or backend behavior | The corresponding core JS/JVM, worker or server module |
| Files tests read (fixtures, saved snapshots) | The tested module's `src/test/resources/` (never published); not `resources/`, which the site publishes |
| Test helper code shared by the JVM and Scala.js tests and the client tests (shape fixtures, `SvgPathParser`) | `modules/core/shared/src/fixtures/scala/` (Test sources of both core platforms; the client sees it through `test->test`) |
| Pages and presentation | Addresses in `SiteRoute` and `SitePages` (one document, `homepage/app.html`), `homepage/css/` and catalogue presentation in `homepage/js/` |
| Presentation styles and shared color/dimension tokens | Dedicated files in `homepage/css/`; static styles belong here rather than in Laminar |
| Translated workbook text | `resources/languageMaps/eva/<workbook-group>/` |
| Published classic PDF/ZIP editions | `resources/workbookpdfs/`; keep public catalogue links available during migration |
| Images, datasets and other published workbook assets | `resources/workbookresources/<workbook>/` |
| Bundled standalone teaching programs and libraries | `resources/programs/` |
| Browser/asset checks, importers and repeatable development utilities | `tools/dev/` |
| Architecture, migration decisions and maintained task inventories | `docs/`; link relevant guides from this README |
| Original workbook materials used as migration sources | The published ZIP/PDF in `resources/workbookpdfs/`, or `resources/workbookresources/<workbook>/` when the site uses them; extract into ignored `tmp/work/<subject>/` |
| Ad hoc ZIP extracts, logs, screenshots, analysis, drafts and disposable scripts | Ignored `tmp/work/<subject>/`; `integration/` for cross-workbook checks, `tooling/` for temporary dependencies |
| Screenshots embedded in a pull request description | `tmp/pr-screenshots/<branch-topic>/`, committed and deleted again in the next commit ([how](AGENTS.md#screenshots-for-ui-changes)) |

Reuse these locations and existing subject/package directories. A new root directory needs a strong architectural or tooling necessity, stated in this guide. Agent instructions are in [AGENTS.md](AGENTS.md).

The root sbt project aggregates client, server and worker. Client and worker depend on core JS; server depends on core JVM. Run the core test projects explicitly to verify both platforms.

## Finding the code

Packages are layered (client → workbook → vm → core); the [package structure](docs/architecture/package-structure.md) says which root holds what and where new parts go.

Start with [MainApp.scala](modules/client/src/main/scala/MainApp.scala) and [HomepageStartupLogic.scala](modules/client/src/main/scala/it/evadid/homepage/control/startup/HomepageStartupLogic.scala) for page mounting.

Shared workbook code lives under `modules/core/shared/src/main/scala/it/evadid/workbook/`:

| Package | Contents |
|---|---|
| `abstractions` | General definitions: [WorkbookElement.scala](modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/WorkbookElement.scala), `InteractionFormat`, grader and scaffolder contracts |
| `elements.structure`, `elements.display` | General elements: workbooks, sections, groups and display content |
| `interactions.<kind>` | Specific interactions with their graders, scaffolders and domain models |
| `model` | Central answer state: `InteractionInfo` with an entry per interaction |
| `control` | `InteractionController`, its `InteractionSync` and feedback control, which change and synchronize that state |
| `history`, `sync`, `serialization` | Immutable histories and events, sync destinations and strategies, definition codecs |
| `reports`, `session` | Status reports, saved sessions |

Interactions declare their `InteractionFormat` and grading/scaffolding definitions;
the format owns saved-state and feedback codecs. Structure elements compose them
into workbooks. See the
[interaction architecture](docs/architecture/workbook-interaction-architecture.md) for the contracts.

[HtmlRenderFactory.scala](modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/HtmlRenderFactory.scala) maps shared elements to browser renderers. [CreateTestWorkbook.scala](modules/core/shared/src/main/scala/it/evadid/workbook/content/test/CreateTestWorkbook.scala) provides small authoring examples, including QR and email interactions. Factories are organized under `content/`, `content/test/` and `content/wip/`; a package name alone does not establish which components are implemented. Runtime context and language/storage controls live under `modules/client/src/main/scala/it/evadid/homepage/control/`.

## Pages and addresses

Every page of the client is the one document [homepage/app.html](homepage/app.html): the servers deliver it for any
address below `homepage/` without a file extension that names no file (webspace: [homepage.htaccess](deployment/client/homepage.htaccess);
GitHub Pages: `404.html`; locally: [serve-site.mjs](tools/dev/serve-site.mjs) with [site-files.mjs](tools/dev/site-files.mjs)).
[SiteRoute](modules/core/shared/src/main/scala/it/evadid/workbook/content/SiteRoute.scala) turns the address into a
page and a page into its address, in one place; [SitePages](modules/client/src/main/scala/it/evadid/homepage/control/startup/SitePages.scala)
loads the page's stylesheets and starts it. The former page folders (`homepage/monksWorkbook/` and so on) lead to their
page; any other address to the static start page. The document finds the site's root itself (an inline script the
policy allows by its hash), so the site works at `/`, `/edusquirrel/` or `/edusquirrel-workbook/` alike.

| Address below `homepage/` | Content |
| --- | --- |
| [index.html](homepage/index.html) | Classic static catalogue, including PDF/ZIP editions |
| `workbook/` | Laminar catalogue of available digital workbooks; browsing is public |
| `workbook/<id>/` | A native workbook of [DigitalWorkbookCatalog](modules/core/shared/src/main/scala/it/evadid/workbook/content/DigitalWorkbookCatalog.scala), by its entry id: `evacuation`, `monks` (live for the GdP course), `embroidery`, `embroidery-preview`, `primm-python`, `compression`, `plant`, `blockchain`, `images`, `phishing` |
| `workbook/design/` | Test workbook and interaction examples, including local evacuationGrid floor construction |
| `editor/eva/` | Eva on its own, without workbook, task or login: one hidden free exercise (`CreateEvaEditorWorkbook`) runs, debugs and keeps the program in the browser's profile as in a workbook; `?workbook=<id>&exercise=…` opens one programming exercise of a workbook on its own (`SingleExercise`) |
| `editor/evacuation/` | The evacuation workbook's simulation editor on its own (`CreateEvacuationEditorWorkbook`): build a floor, simulate and record runs |
| `editor/workbook/` | Author tool (first version): build a workbook from sections, boxes, texts, images, code and programming exercises with a live preview; download as ZIP (`<id>.evaworkbook` in the saved workbook format plus language maps) |
| `tool/review/` | Grading mode for teachers: submitted `.eva` files and ZIPs, automatic and manual criteria, ODS/CSV table ([guide](docs/architecture/session-data-serialization.md#grading-submissions)) |
| `tool/feedback-demo/` | Python feedback demo (Feedback Studio), stand-alone beside the workbooks |

A new page is a `SiteRoute` case and its entry in `SitePages`; a new editor page uses the frame of
[EditorPage](modules/client/src/main/scala/it/evadid/homepage/webElements/editorPage/EditorPage.scala).

See [catalogue and cache startup](docs/architecture/workbook-catalog-and-language-cache.md) for the public registry, IndexedDB lifecycle and startup checks.

## Language maps and styles

Default language maps live under `resources/languageMaps/eva/<group>/map-<language>.json`, with `map-universal.json` for language-independent entries. IDs such as `PlantWorkshop/workbookTitle` are resolved through the language sources; each entry declares whether it is plain text, Markdown, HTML, a template or code per programming language (see the [language-map guide](docs/architecture/language-maps.md)). [LanguageMapStorageControl.scala](modules/client/src/main/scala/it/evadid/homepage/control/change/LanguageMapStorageControl.scala) registers the default EVA directories and Snap locale sources. Add a new default group there; adding translations to an existing group uses its existing source registration.

Static presentation belongs in dedicated files under `homepage/css/`, using `generic/colors.css` (every color, including shadow ink) and `generic/dimensions.css` (sizes, typography, shadows). Laminar binds semantic state and classes. Every workbook page and editor page loads `workbook/workbook.css` (`SitePages`), which only imports, in cascade order, the page frame and navigation (`workbook-structure.css`, `workbook-header.css`, `workbook-catalog.css`) and then workbook content (`display-elements.css`, editors and interaction files); keep page-level and interaction-specific rules in separate files. Workbook-specific sheets such as `monks-workbook.css` follow it. Canvas rendering reads styles at the DOM boundary; computed drawing geometry and self-contained SVG/image exports still require values in code. UML classes have square corners; rounded corners are for object cards only.

## Build and local preview

Use Java, sbt and Node.js/npm. CI and the server use Java 21; browser tests use Node 24. Install the locked Node development dependencies before running browser/DOM tests:

```sh
npm ci
sbt buildJS
npm run assemble
npm run preview
```

This builds `artifacts/newest/client.js` and `worker.js`, assembles `_site/` as for GitHub Pages ([assemble-pages.mjs](tools/dev/assemble-pages.mjs)), and serves it at `http://localhost:4173/homepage/`. The npm `build` command runs `sbt buildJS`, updating both published browser artifacts. The client loads CodeMirror from the vendored `resources/programs/20261211CodeMirror/codemirror.js`, which no build regenerates ([update procedure](docs/architecture/browser-startup-loading.md#ownership)).

Useful artifact tasks:

| Task | Output |
| --- | --- |
| `sbt buildClientDev` | Fast-linked client in `artifacts/newest/client.js` |
| `sbt buildWorkerDev` | Fast-linked worker in `artifacts/newest/worker.js` |
| `sbt buildServerDev` | Server assembly in `artifacts/newest/server.jar` |
| `sbt buildAllDev` | All development artifacts, built sequentially |
| `sbt 'buildClientDeploy ; buildWorkerDeploy'` | Optimized JS artifacts in newest/stable/history |
| `sbt deployAll` | All deployment artifacts |

Task definitions are in [BuildCommands.scala](project/BuildCommands.scala). The server depends on core JVM. After `sbt buildServerDev`, run `node tools/dev/check-server-assembly.mjs` to verify standalone startup, health and logging.

## Tests

The [test guide](docs/workflow/tests.md) lists the Scala, static, browser and MySQL
checks. All Scala suites, on both shared platforms:

```sh
sbt 'coreJVM/test ; coreJS/test ; client/test ; server/test ; worker/test'
```

sbt 2 runs `test` incrementally: it skips suites that passed and whose inputs did not change. Use `testFull`
(for example `sbt coreJVM/testFull`) to run every suite; CI does.

The [test workflow](.github/workflows/tests.yml) runs every check on pull requests and before
publication from main.

Dependencies resolve through Maven Central, then Google's mirror ([project/repositories](project/repositories),
read by standard launchers through [.sbtopts](.sbtopts)). On Maven Central HTTP 429/403 errors, check that the
launcher does not override `.sbtopts`, `sbt.repository.config` or `COURSIER_REPOSITORIES`, and keep dependency
caches rather than deleting them. In CI only the `scala-js` job saves the dependency cache (it resolves every
module); restored compiled builds go through [compile-restored-build.sh](tools/dev/compile-restored-build.sh),
which recompiles once when sources deleted since break them.

## Deployment

[deploy.sh](deployment/deploy.sh) deploys the backend server (SSH/Docker Compose), checks the MySQL schema
(creating it in an empty database) and uploads changed website files over FTPS. Credentials live in
ignored `deployment/secrets/*.env` files created from their `*.example` templates; see the
[deployment guide](docs/workflow/deployment.md).

[scala.yml](.github/workflows/scala.yml) builds optimized client/worker artifacts and MathWorld on pushes to main. It runs [assemble-pages.mjs](tools/dev/assemble-pages.mjs), which publishes the homepage directory, resources, newest worker/client artifacts and root-level page redirects. It requires the MathWorld `dist/index.html` build too:

```sh
sbt 'buildClientDeploy ; buildWorkerDeploy'
(cd resources/programs/20260907MathworldMain && npm ci && npm run build -- --base=./)
node tools/dev/assemble-pages.mjs
```

Both assembly scripts replace `_site/`. Generated outputs should not be edited as source.

The feedback demo asks the backend for LLM completions (`feedback-llm-request`, `CommandLlmClient`); its ML router logs examples to and loads its model from the local [FastAPI proxy](tools/openai-proxy/README.md) (`BlockFeedbackConfig.mlLogUrl`/`mlModelUrl`). No client code calls the [Cloudflare proxy](tools/cloudflare-proxy/README.md) or reads the demo page's `eva-llm-proxy` meta tag. The mailbox simulator sends no real mail.

## Documentation

Guides state architectural decisions, contracts and key code locations, with a few examples; they link to the
source for implementation details rather than listing classes and methods.

- [Browser startup](docs/architecture/browser-startup-loading.md): dependency facades, nonblocking startup, preheating and client configuration.
- [Authentication](docs/architecture/authentication.md) and [backend server](docs/architecture/backend-server.md): login, server packages, configuration, command access and SQL contracts.
- [Database](docs/architecture/database-setup-and-connections.md): the authoritative setup script, schema inspection, connections and logging.
- [Deployment](docs/workflow/deployment.md): one-click server, database and webspace deployment, secrets and incremental uploads.
- [Digital workbook migration](docs/project/digital-workbook-migration.md): analysis of linked PDF/ZIP exercises, missing editors and the Blockchain, image-recognition and Phishing adaptations.
- [Interaction architecture](docs/architecture/workbook-interaction-architecture.md): module and editor boundaries, element types, grading/scaffolding, localization and dependency loading.
- [Interaction formats](docs/architecture/interaction-formats-and-histories.md): singleton types, event semantics and self-describing history exchange.
- [History synchronization](docs/architecture/history-storage-and-synchronization.md): binding ownership, class responsibilities, per-context batching and storage trade-offs.
- [Session export](docs/architecture/session-data-serialization.md): workbook graphs, public session snapshots and import validation.
- [State and serialization](docs/architecture/state-and-serialization.md): source-of-truth bindings, update importance, history and default uPickle codecs with examples.
- [Execution clients](docs/architecture/execution-clients.md): local, HTTP and implemented worker backends; typed command definitions and calls.
- [Worker execution](docs/architecture/worker-execution-backend.md): supported jobs, transport/lifecycle and browser verification.
- [Native compression workbook](docs/architecture/workbooks/compression.md): complete seven-chapter native copy, saved interactions and the retained standalone version.
- [Email simulator](docs/architecture/email-simulator.md): state, grading, content handling and verification.
- [SQL editor](docs/architecture/sql-editor.md): SQL exercises, their database references and execution.
- [QR interaction](docs/architecture/qr-code-interaction.md): encoding model, requirements, region colors and reference tests.
- [Plant workshop](docs/lookandfeel/workbooks/plant-workshop.md): sections and code tasks.
- [Programming exercises](docs/architecture/programming-exercises.md): the shared exercise model, permissions, usage limits and previews; [find the statement that draws a line](docs/architecture/find-line-exercise.md) and the [embroidery preview edition](docs/architecture/workbooks/embroidery.md).
- [Eva programming state](docs/architecture/eva-editor.md), [Snap editor](docs/architecture/snap-editor.md) with its [project model](docs/architecture/snap-project-model.md) and [block editor](docs/architecture/block-editor.md): representations and editor lifecycle; the structure editors' [drafts and commits](docs/architecture/structure-editor-drafts-and-commits.md).
- [Program analysis and execution](docs/architecture/program-analysis-and-execution.md): static BeExpression analysis (drawings, dependencies) and dynamic Pyodide runs (console).
- [Program execution interface](docs/architecture/program-execution-interface.md): the shared request, entry and result types of every program run, and the one preparation of runnable code.
- [Latest results and diagnostics while typing](docs/project/latest-results-while-typing.md) (design): outdated results stay visible with their reason; errors and warnings as one diagnostics list.
- [Messages: diagnostics and consequences](docs/architecture/messages.md): one model for errors, warnings, "not supported" and what an action changes, and where each appears.
- [Type inference on the neutral layer](docs/architecture/type-inference.md): one inference with one rule set for untyped Python and Snap, and how what it cannot decide is reported.
- [Turtle operations](docs/architecture/turtle-operations.md): one record per turtle operation, from which names, aliases, the Java library, recorded commands and Snap blocks follow.
- [Language-map texts](docs/architecture/language-map-texts.md): one way to resolve a text and one argument syntax for all language-map entries.
- [Shared editor building blocks](docs/architecture/editor-building-blocks.md): one parsed draft, one playback loop, resets through the answer's history, one file choice, one modal dialog and one icon system for all editors.
- [Editor architecture](docs/architecture/editor-architecture.md): one editor contract with a configurable tier, and one shell with task and editor tabs and the answer's history.
- [Structure edits](docs/architecture/structure-edits.md): adding and removing classes, functions and attributes as text edits in core, by `StructurePath`, with a writer per language.
- [Immediate verdicts as graders](docs/architecture/immediate-verdict-graders.md): interactions that judge an answer at once report it through a grader like every other task.
- [Deferred previews](docs/architecture/deferred-previews.md): previews of a section draw near the view, one per browser task, through one scheduler.
- [Native dependency loading](docs/architecture/native-dependency-loading.md): Snap and CodeMirror load their native runtimes through one path, `FetchFromRemote.getAsResource`.
- [Package structure](docs/architecture/package-structure.md): package roots, dependency direction, where an interaction's parts and commands go, and the outlook for large per-interaction areas.
- [Programming conversions](docs/architecture/programming-conversions.md): the three converters, the reading pipeline and its patterns, and how text is read as written; [state meta information](docs/architecture/programming-state-meta-information.md) and [project formats](docs/architecture/programming-project-formats.md) (Layer 0, downloads and imports).
- [Core test guide](docs/workflow/tests.md): test locations, behavioral expectations and verification commands.
- [Serialization boundaries](docs/architecture/serialization-boundaries.md): which types need codecs, codec contracts and behavioral verification.

Markdown under bundled third-party libraries documents those distributions. Imported teaching projects retain their conceptual and historical documents; their upstream setup/team instructions do not describe the EduSquirrel repository workflow. MathWorld's README and deployment guide explain its integration here.
