# EduSquirrel Workbook

EduSquirrel builds interactive, multilingual student workbooks with Scala.js and Laminar. Shared models describe sections, exercises and persistent interaction state; browser renderers provide the editors and feedback.

## Repository layout

| Directory | Responsibility |
| --- | --- |
| `modules/core/shared/` | Cross-platform domain models, VM/parser code, workbook elements, serialization and synchronization contracts |
| `modules/core/js/`, `modules/core/jvm/` | Platform-specific core implementations |
| `modules/client/` | Browser startup, Laminar renderers, editors and authored workbooks |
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
| `tmp/` | Workbook migration references (`bitcoin/`, `evacuation/`, `image-recognition/`, `phishing/`), the active refactors' requirements and plans (`interaction-refactor/`, `pipeline-refactor/`, linked from AGENTS.md) and ignored local scratch files (`work/`) |

Keep migration references in subject directories under `tmp/`. Put disposable
extracts, logs and captures in ignored `tmp/work/<subject>/`; use `integration/`
for cross-workbook checks and `tooling/` for temporary dependencies. Published
teaching assets remain in `resources/`. Site assembly excludes `tmp/`.

The [browser startup loading guide](docs/browser-startup-loading.md) describes the typed dependency facades, startup ownership, and nonblocking rendering, runtime preheating and client configuration.

The [worker execution backend](docs/worker-execution-backend.md) documents background command execution, the shared transport protocol and the worker client in `HomepageDefaults`.

The [authentication guide](docs/authentication.md) describes registration, email/token login, failure diagnosis and regression checks.

The [backend server guide](docs/backend-server.md) describes the server packages, configuration, command access rules and SQL contracts.

The [database guide](docs/database/README.md) links the authoritative SQL setup script and explains schema inspection, history formats and proxy-aware logging. The [interaction-history guide](docs/database/interaction-history.md) describes storage behavior. The [interaction-format guide](docs/interaction-format.md) describes the singleton formats, typed event histories and transport envelope.

### Choosing a location for new content

| Content | Location |
| --- | --- |
| Domain models, workbook elements/interactions, validation and serializers shared by JVM and JS | `modules/core/shared/src/main/scala/`; tests in its matching `src/test/scala/` package |
| Browser interaction renderers, editors and workbook factories | `modules/client/src/main/scala/`; tests in its matching `src/test/scala/` package |
| Platform-specific code, worker execution or backend behavior | The corresponding core JS/JVM, worker or server module |
| Files tests read (fixtures, saved snapshots) | The tested module's `src/test/resources/` (never published); not `resources/`, which the site publishes |
| Workbook entry pages and presentation | `homepage/<workbook>/index.html`, `homepage/css/` and catalogue presentation in `homepage/js/` |
| Presentation styles and shared color/dimension tokens | Dedicated files in `homepage/css/`; static styles belong here rather than in Laminar |
| Translated workbook text | `resources/languageMaps/eva/<workbook-group>/` |
| Published classic PDF/ZIP editions | `resources/workbookpdfs/`; keep public catalogue links available during migration |
| Images, datasets and other published workbook assets | `resources/workbookresources/<workbook>/` |
| Bundled standalone teaching programs and libraries | `resources/programs/` |
| Browser/asset checks, importers and repeatable development utilities | `tools/dev/` |
| Architecture, migration decisions and maintained task inventories | `docs/`; link relevant guides from this README |
| Deliberately retained extracts used as migration references | An appropriate subject directory inside `tmp/` |
| Ad hoc ZIP extracts, logs, screenshots, analysis, drafts and disposable scripts | `tmp/work/<subject>/`; use `integration/` for cross-workbook checks; do not commit these files |
| Screenshots embedded in a pull request description | `tmp/pr-screenshots/<branch-topic>/`, committed and deleted again in the next commit ([how](AGENTS.md#screenshots-for-ui-changes)) |

Reuse these locations and existing subject/package directories. Do not create a new directory at the repository root unless no existing directory can serve the purpose and there is a strong architectural or tooling necessity. Explain that necessity and update this directory guide when such an exception is required. Agent instructions are in [AGENTS.md](AGENTS.md).

The root sbt project aggregates client, server and worker. Client and worker depend on core JS; server depends on core JVM. Run the core test projects explicitly to verify both platforms.

## Finding the code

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
[interaction architecture](docs/workbook-interaction-architecture.md) for the contracts.

[HtmlRenderFactory.scala](modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/HtmlRenderFactory.scala) maps shared elements to browser renderers. [CreateTestWorkbook.scala](modules/client/src/main/scala/it/evadid/homepage/workbook/content/test/CreateTestWorkbook.scala) provides small authoring examples, including QR and email interactions. Factories are organized under `content/`, `content/test/` and `content/wip/`; a package name alone does not establish which components are implemented. Runtime context and language/storage controls live under `modules/client/src/main/scala/it/evadid/homepage/control/`.

## Workbook entry pages

| Page | Content |
| --- | --- |
| [homepage/index.html](homepage/index.html) | Classic catalogue, including PDF/ZIP editions |
| [workbooks](homepage/workbooks/index.html) | Laminar catalogue of available digital workbooks; browsing is public |
| [evacuationWorkbook](homepage/evacuationWorkbook/index.html) | Partial evacuation adaptation with local EVA2 playback, locker/door comparisons with saved graphs, a budget plan and model critique |
| [workbookDesign](homepage/workbookDesign/index.html) | Test workbook and interaction examples, including local EVA2 floor construction |
| [monksWorkbook](homepage/monksWorkbook/index.html) | Mons Komputarius stories, sorting, towers and Koch recursion practice (DE/EN); live for the GdP course |
| [embroideryWorkbook](homepage/embroideryWorkbook/index.html) | Embroidery workbook |
| [primmPythonWorkbook](homepage/primmPythonWorkbook/index.html) | Max Droste's PRIMM Python course with the embedded editor (DE/EN/DK, in migration) |
| [embroideryPreviewWorkbook](homepage/embroideryPreviewWorkbook/index.html) | Separate embroidery edition with geometric turtle previews, conditionals and recursion (DE/EN) |
| [compressionWorkbook](homepage/compressionWorkbook/index.html) | Data compression workbook |
| [plantWorkshopWorkbook](homepage/plantWorkshopWorkbook/index.html) | Plant workshop on the workbook architecture |
| [blockchainWorkbook](homepage/blockchainWorkbook/index.html) | Blockchain learner activities, mining simulator and energy/final assessment; equivalence review pending |
| [imageRecognitionWorkbook](homepage/imageRecognitionWorkbook/index.html) | Partial image-recognition workbook with neuron/pixel experiments, robustness and school-chatbot assessment |
| [phishingWorkbook](homepage/phishingWorkbook/index.html) | Mail simulator, warning/domain/Unicode analysis, attachment risks and checklist; partial adaptation |
| [plantWorkshop](homepage/plantWorkshop/index.html) | Plant-workshop HTML entry page; use the native catalogue for workbook navigation |
| [feedback-demo](homepage/feedback-demo/index.html) | Feedback demonstration |
| [submissionReview](homepage/submissionReview/index.html) | Grading mode for teachers: submitted `.eva` files and ZIPs, automatic and manual criteria, ODS/CSV table ([guide](docs/session-data-serialization.md#grading-submissions)) |

See [catalogue and cache startup](docs/laminar-workbook-catalog-and-cache.md) for the public registry, IndexedDB lifecycle and startup checks.

## Language maps and styles

Default language maps live under `resources/languageMaps/eva/<group>/map-<language>.json`, with `map-universal.json` for language-independent entries. IDs such as `PlantWorkshop/workbookTitle` are resolved through the language sources; each entry declares whether it is plain text, Markdown, HTML, a template or code per programming language (see the [language-map guide](docs/language-maps.md)). [LanguageMapStorageControl.scala](modules/client/src/main/scala/it/evadid/homepage/control/change/LanguageMapStorageControl.scala) registers the default EVA directories and Snap locale sources. Add a new default group there; adding translations to an existing group uses its existing source registration.

Static presentation belongs in dedicated files under `homepage/css/`, using `generic/colors.css` (every color, including shadow ink) and `generic/dimensions.css` (sizes, typography, shadows). Laminar binds semantic state and classes. Every workbook entry page links `workbook/workbook.css`, which only imports, in cascade order, the page frame and navigation (`workbook-structure.css`, `workbook-header.css`, `workbook-catalog.css`) and then workbook content (`display-elements.css`, editors and interaction files); keep page-level and interaction-specific rules in separate files. Workbook-specific sheets such as `monks-workbook.css` follow the entry. Canvas rendering reads styles at the DOM boundary; computed drawing geometry and self-contained SVG/image exports still require values in code. UML classes have square corners; rounded corners are for object cards only.

## Build and local preview

Use Java, sbt and Node.js/npm. CI and the server use Java 21; browser tests use Node 24. Install the locked Node development dependencies before running browser/DOM tests:

```sh
npm ci
sbt buildJS
npm run assemble
npm run preview
```

This builds `artifacts/newest/client.js` and `worker.js`, assembles a local `_site/`, and serves it at `http://localhost:4173`. The npm `assemble` script uses [assemble-site.mjs](tools/dev/assemble-site.mjs), whose local preview layout differs from the deployment layout described below. The npm `build` command runs `sbt buildJS`, updating both published browser artifacts. The client loads CodeMirror from the vendored `resources/programs/20261211CodeMirror/codemirror.mjs`, which no build regenerates ([update procedure](docs/browser-startup-loading.md#ownership)).

Useful artifact tasks:

| Task | Output |
| --- | --- |
| `sbt buildClientDev` | Fast-linked client in `artifacts/newest/client.js` |
| `sbt buildWorkerDev` | Fast-linked worker in `artifacts/newest/worker.js` |
| `sbt buildServerDev` | Server assembly in `artifacts/newest/server.jar` |
| `sbt buildAllDev` | All development artifacts, built sequentially |
| `sbt buildClientDeploy buildWorkerDeploy` | Optimized JS artifacts in newest/stable/history |
| `sbt deployAll` | All deployment artifacts |

Task definitions are in [BuildCommands.scala](project/BuildCommands.scala). The server depends on core JVM. After `sbt buildServerDev`, run `node tools/dev/check-server-assembly.mjs` to verify standalone startup, health and logging.

## Tests

The [test guide](docs/core-package-unit-tests.md) lists the Scala, static, browser and MySQL
checks. All Scala suites, on both shared platforms:

```sh
sbt 'coreJVM/test' 'coreJS/test' 'client/test' 'server/test' 'worker/test'
```

The [test workflow](.github/workflows/tests.yml) runs every check on pull requests and before
publication from main.

Standard sbt launchers read [.sbtopts](.sbtopts), so local builds and CI resolve
sbt, plugins and Scala dependencies through Maven Central first, with Google's
mirror as a fallback, as listed in [project/repositories](project/repositories);
Maven Central rate-limits bursts from shared runners. Dependency and compiler cache keys
include that configuration. Only `scala-js`, which also resolves the JVM-only modules,
saves the dependency cache, so a JVM-only job cannot publish an incomplete one.
Compiled builds are restored from the closest cache, possibly another branch's; jobs compile through
[compile-restored-build.sh](tools/dev/compile-restored-build.sh), which cleans once and recompiles when classes of
sources deleted since break the restored build.

If an agent reports Maven Central HTTP 429/403 errors, check its launcher: a managed
wrapper may override `.sbtopts`, `sbt.repository.config`, or `COURSIER_REPOSITORIES`.
It must use this repository's configuration and preserve explicit caller overrides;
setting a mirror in the build alone cannot fix a launcher that forces a different
repository. Keep dependency caches between runs rather than deleting them to retry.

## Deployment

[deploy.sh](deployment/deploy.sh) deploys the backend server (SSH/Docker Compose), checks the MySQL schema
(creating it in an empty database) and uploads changed website files over FTPS. Credentials live in
ignored `deployment/secrets/*.env` files created from their `*.example` templates; see the
[deployment guide](docs/deployment.md).

[scala.yml](.github/workflows/scala.yml) builds optimized client/worker artifacts and MathWorld on pushes to main. It runs [assemble-pages.mjs](tools/dev/assemble-pages.mjs), which publishes the homepage directory, resources, newest worker/client artifacts and root-level page redirects. It requires the MathWorld `dist/index.html` build too:

```sh
sbt buildClientDeploy buildWorkerDeploy
(cd resources/programs/20260907MathworldMain && npm ci && npm run build -- --base=./)
node tools/dev/assemble-pages.mjs
```

Both assembly scripts replace `_site/`. Generated outputs should not be edited as source.

The feedback demo configures the LLM proxy through its `eva-llm-proxy` HTML meta tag. The deployed configuration points to the existing PyTutorAI Cloudflare worker. For a separate deployment or local development, see the [Cloudflare proxy guide](tools/cloudflare-proxy/README.md) and [FastAPI proxy guide](tools/openai-proxy/README.md). Real email transport is not used by the mailbox simulator.

## Documentation

Keep guides focused on architectural decisions, ownership, package locations and
important behavior. Include examples where they help authors use a contract;
avoid exhaustive class/method lists and historical test-run logs.

- [Deployment](docs/deployment.md): one-click server, database and webspace deployment, secrets and incremental uploads.
- [Digital workbook migration](docs/digital-workbook-migration.md): analysis of linked PDF/ZIP exercises, missing editors and the Blockchain, image-recognition and Phishing adaptations.
- [Interaction architecture](docs/workbook-interaction-architecture.md): module and editor boundaries, element types, grading/scaffolding, localization and dependency loading.
- [Interaction formats](docs/interaction-format.md): singleton types, event semantics and self-describing history exchange.
- [History synchronization](docs/database/interaction-history.md): binding ownership, class responsibilities, per-context batching and storage trade-offs.
- [Session export](docs/session-data-serialization.md): workbook graphs, public session snapshots and import validation.
- [State and serialization](docs/state-and-serialization.md): source-of-truth bindings, update importance, history and default uPickle codecs with examples.
- [Execution clients](docs/execution-clients.md): local, HTTP and implemented worker backends; typed command definitions and calls.
- [Worker execution](docs/worker-execution-backend.md): supported jobs, transport/lifecycle and browser verification.
- [Native compression workbook](docs/compression-workbook.md): complete seven-chapter native copy, saved interactions and the retained standalone version.
- [Email simulator](docs/email-simulator.md): state, grading, content handling and verification.
- [SQL editor](docs/sql-editor.md): SQL exercises, their database references and execution.
- [QR interaction](docs/qr-code-interaction.md): encoding model, requirements, region colors and reference tests.
- [Plant workshop](docs/plant-workshop-workbook.md): sections, code tasks and the retired standalone page.
- [Eva programming state](docs/eva-editor-programming-state.md), [Snap editor](docs/snap-editor.md) and [block editor](docs/block-editor.md): representations and editor lifecycle; the structure editors' [drafts and commits](docs/code-component-editor-commits.md).
- [Program analysis and execution](docs/program-analysis-and-execution.md): static BeExpression analysis (drawings, dependencies) and dynamic Pyodide runs (console).
- [Core extraction proposals](docs/core-extraction-proposals.md): reviewed dependency boundaries and proposed follow-up tasks.
- [Programming conversions](docs/programming-conversions.md): the three converters, the reading pipeline and its patterns, and how text is read as written; [state meta information](docs/programming-state-meta-information.md) and [project formats](docs/programming-project-formats.md) (Layer 0, downloads and imports).
- [Core test guide](docs/core-package-unit-tests.md): test locations, behavioral expectations and verification commands.
- [Serialization boundaries](docs/serialization-boundaries.md): which types need codecs, codec contracts and behavioral verification.

Markdown under bundled third-party libraries documents those distributions. Imported teaching projects retain their conceptual and historical documents; their upstream setup/team instructions do not describe the EduSquirrel repository workflow. MathWorld's README and deployment guide explain its integration here.

Classic PDF/ZIP downloads coexist with digital editions. The public catalogue currently marks native editions as in development for content-review purposes; this is separate from the implementation status of their editors or the working worker backend. See the [migration policy](docs/digital-workbook-migration.md) for edition-specific scope.
