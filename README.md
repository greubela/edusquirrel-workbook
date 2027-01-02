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
| `deployment/` | Deployment scripts per target (`database/` with the authoritative `setup.sql`, `server/`, `client/`), shared `lib/` and ignored `secrets/` with tracked `*.example` templates; `deploy.sh` runs them all, `local-test.sh` builds and runs a local stack with a disposable database |
| `docs/` | Guides: `architecture/` (technical design), `lookandfeel/` (looks, behavior, wording, workbook content), `workflow/` (instructions), `project/` (open work) |
| `.github/` | CI workflows and repository tooling instructions |
| `target/` | Generated Scala build output and reports; ignored by Git |
| `node_modules/` | Installed Node development dependencies; generated and ignored by Git |
| `_site/`, `dist/` | Generated site/export output; ignored by Git |
| `tmp/` | Ignored local scratch files (`work/`); nothing that must last |

Site assembly excludes `tmp/`.

### Choosing a location for new content

| Content | Location |
| --- | --- |
| Domain models, workbook elements/interactions, workbook factories and review schemes (`it.evadid.workbook.content`), validation and serializers shared by JVM and JS | `modules/core/shared/src/main/scala/`; tests in its matching `src/test/scala/` package (`core/jvm` for tests that run Python on CPython) |
| Browser interaction renderers and editors | `modules/client/src/main/scala/`; tests in its matching `src/test/scala/` package |
| Platform-specific code, worker execution or backend behavior | The corresponding core JS/JVM, worker or server module |
| Files tests read (fixtures, saved snapshots) | The tested module's `src/test/resources/` (never published); not `resources/`, which the site publishes |
| Test helper code shared by the JVM and Scala.js tests and the client tests (shape fixtures, `SvgPathParser`) | `modules/core/shared/src/fixtures/scala/` (Test sources of both core platforms; the client sees it through `test->test`) |
| Pages and presentation | Addresses in `SiteRoute` and `SitePages` (one document, `homepage/app.html`), `homepage/css/` |
| Presentation styles and shared color/dimension tokens | Dedicated files in `homepage/css/`; static styles belong here rather than in Laminar |
| Translated workbook text | `resources/languageMaps/eva/<workbook-group>/` |
| Published classic PDF/ZIP editions | `resources/workbookpdfs/`; keep public catalogue links available during migration |
| Images, datasets and other published workbook assets | `resources/workbookresources/<workbook>/` |
| Bundled standalone teaching programs and libraries | `resources/programs/` |
| Browser/asset checks, importers and repeatable development utilities | `tools/dev/` |
| Guides, design documents and open-work inventories | The matching directory under `docs/` ([documentation](docs/workflow/documentation.md)) |
| Original workbook materials used as migration sources | The published ZIP/PDF in `resources/workbookpdfs/`, or `resources/workbookresources/<workbook>/` when the site uses them; extract into ignored `tmp/work/<subject>/` |
| Ad hoc ZIP extracts, logs, screenshots, analysis, drafts and disposable scripts | Ignored `tmp/work/<subject>/`; `integration/` for cross-workbook checks, `tooling/` for temporary dependencies |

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
page; any other address to the catalogue. `index.html` forwards there too. The document finds the site's root itself (an inline script the
policy allows by its hash), so the site works at `/`, `/edusquirrel/` or `/edusquirrel-workbook/` alike.

| Address below `homepage/` | Content |
| --- | --- |
| [index.html](homepage/index.html) | Forwards to `workbook/`, keeping query and fragment |
| `workbook/` | Laminar catalogue of available digital workbooks; browsing is public |
| `workbook/<id>/` | A native workbook of [DigitalWorkbookCatalog](modules/core/shared/src/main/scala/it/evadid/workbook/content/DigitalWorkbookCatalog.scala), by its entry id: `evacuation`, `monks` (live for the GdP course), `embroidery`, `primm-python`, `compression`, `plant`, `blockchain`, `images`, `phishing` |
| `workbook/design/` | Test workbook and interaction examples, including local evacuationGrid floor construction |
| `editor/eva/` | Eva on its own, without workbook, task or login: one hidden free exercise (`CreateEvaEditorWorkbook`) runs, debugs and keeps the program in the browser's profile as in a workbook |
| `editor/evacuation-grid/` | The grid simulator (evacuationGrid, EVA2) on its own (`CreateEvacuationEditorWorkbook`): build a floor, simulate and record runs; `?mode=build` or `?mode=simulate` shows only one of them ([SimulatorMode](modules/core/shared/src/main/scala/it/evadid/workbook/content/SiteRoute.scala)) |
| `editor/evacuation-flow/` | The flow simulator (evacuationFlow, EVA1) on its own (`CreateEvacuationEditorWorkbook`): build a network of rooms, exits and connections and play it; `?mode=` as above |
| `editor/network-trainer/` | The [network trainer](docs/architecture/workbooks/network-trainer.md) on its own (`CreateNetworkTrainerWorkbook`): change, train and test a small neural network on images |
| `editor/cluster-lab/` | The [cluster lab](docs/architecture/cluster-lab.md) on its own: explore k-means and hierarchical clustering on two-dimensional data, without saved answers; `?mode=data`, `cluster` or `analyze` shows only one of its modes |
| `editor/<editor>/?workbook=<id>&exercise=…` | One exercise of a workbook on its own, on the page of its editor, beside its task ([SingleExercise](modules/core/shared/src/main/scala/it/evadid/workbook/content/SingleExercise.scala)) |
| `editor/workbook/` | Author tool (first version): build a workbook from sections, boxes, texts, images, code and programming exercises with a live preview; download as ZIP (`<id>.evaworkbook` in the saved workbook format plus language maps) |
| `tool/review/` | Grading mode for teachers: submitted `.eva` files and ZIPs, automatic and manual criteria, ODS/CSV table ([guide](docs/architecture/session-data-serialization.md#grading-submissions)) |
| `tool/feedback-demo/` | Python feedback demo (Feedback Studio), stand-alone beside the workbooks |

A new page is a `SiteRoute` case and its entry in `SitePages`; a page besides catalogue and workbooks uses the frame of
[SitePage](modules/client/src/main/scala/it/evadid/homepage/webElements/sitePage/SitePage.scala).

See [catalogue and cache startup](docs/architecture/workbook-catalog-and-language-cache.md) for the public registry, IndexedDB lifecycle and startup checks.

## Language maps and styles

Default language maps live under `resources/languageMaps/eva/<group>/map-<language>.json`, with `map-universal.json` for language-independent entries. IDs such as `PlantWorkshop/workbookTitle` are resolved through the language sources; each entry declares whether it is plain text, Markdown, HTML, a template or code per programming language (see the [language-map guide](docs/architecture/language-maps.md)). [LanguageMapStorageControl.scala](modules/client/src/main/scala/it/evadid/homepage/control/change/LanguageMapStorageControl.scala) registers the default EVA directories and Snap locale sources. Add a new default group there; adding translations to an existing group uses its existing source registration.

Styles live in dedicated files under `homepage/css/` with shared color and dimension tokens ([CSS styles](docs/architecture/css-styles.md)).

## Build and local preview

Use Java, sbt and Node.js/npm. CI and the server use Java 21; browser tests use Node 24. Install the locked Node development dependencies before running browser/DOM tests:

```sh
npm ci
sbt buildJS
npm run assemble
npm run preview
```

This builds `artifacts/newest/client.js` and `worker.js`, assembles `_site/` as for GitHub Pages ([assemble-pages.mjs](tools/dev/assemble-pages.mjs)), and serves it at `http://localhost:4173/homepage/`.

For the full local setup, [local-test.sh](deployment/local-test.sh) builds server, client and worker and runs the
pages at `http://localhost:8000/homepage/` and the backend on port 9000 against a disposable database in Docker
(`--pages-only` without backend, `--skip-build`, more in its header and the [deployment guide](docs/workflow/deployment.md#local-backend)).
To serve only the repository's pages after a build, run `node tools/dev/serve-site.mjs` in the repository root (port
8000). A plain file server such as `python -m http.server` answers the page addresses
(`homepage/workbook/<id>/` and so on) with 404, because it does not deliver `app.html` for them. The npm `build` command runs `sbt buildJS`, updating both published browser artifacts. The client loads CodeMirror from the vendored `resources/programs/20261211CodeMirror/codemirror.js`, which no build regenerates ([update procedure](docs/architecture/browser-startup-loading.md#ownership)).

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

The feedback demo asks the backend for LLM completions (`feedback-llm-request`, `CommandLlmClient`). The mailbox simulator sends no real mail.

## Documentation

Guides state architectural decisions, contracts and key code locations, with a few examples; they link to the
source for implementation details rather than listing classes and methods. They are sorted by kind:
[architecture](docs/architecture/) (technical design), [look and feel](docs/lookandfeel/) (looks, behavior, wording,
workbook content), [workflow](docs/workflow/) (instructions such as [tests](docs/workflow/tests.md) and
[deployment](docs/workflow/deployment.md)) and [project](docs/project/) (open work); [AGENTS.md](AGENTS.md#documentation-structure)
explains the structure.

Markdown under bundled third-party libraries documents those distributions. Imported teaching projects retain their conceptual and historical documents; their upstream setup/team instructions do not describe the EduSquirrel repository workflow. MathWorld's README and deployment guide explain its integration here.

## Licences

Full licence information for everything in this repository is to follow. Until then: the following bundled packages
are provided under the GNU Affero General Public License, version 3 or (at your option) any later version
(AGPL-3.0-or-later), as the notices in their files state.

| Package | Location | Source |
| --- | --- | --- |
| Snap! 12.4.6, by Jens Mönig and contributors (authors in each file's header) | `resources/programs/20260212TurtleStitch/turtlestitchsrc/`, except `sha512.js`, `ypr.js` and `FileSaver.min.js` below | [snap.berkeley.edu](https://snap.berkeley.edu), [github.com/jmoenig/Snap](https://github.com/jmoenig/Snap) |
| TurtleStitch's embroidery extension, by Michael Aschauer and Jens Mönig | `resources/programs/20260212TurtleStitch/turtlestitchsrc/embroider.js` | [turtlestitch.org](https://www.turtlestitch.org) |
| Snap!'s translations, modified: TurtleStitch's labels merged in (December 2026, January 2027) | `resources/programs/20260212TurtleStitch/locale/` | as above |
| EduSquirrel's port of Snap!'s block reading, layout and drawing code, with TurtleStitch's stitch blocks (January 2027) | `modules/core/shared/src/main/scala/it/evadid/vm/blocks/snap/` and the `SnapBlockData` the build generates for it (`project/SnapBlockData.scala`) | derived from Snap! 12.4.6 and TurtleStitch above |

The files Snap! ships from other projects keep their own licences: `sha512.js` (derived from CryptoJS by Jeff Mott,
BSD-style), `ypr.js` (Nathan Dinsmore, MIT) and `FileSaver.min.js` (Eli Grey, MIT). EduSquirrel does not edit the
bundled Snap! files; the client adapts Snap! at runtime ([Snap editor](docs/architecture/snap-editor.md)).
