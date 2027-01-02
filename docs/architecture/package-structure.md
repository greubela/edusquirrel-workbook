# Package structure

Packages are layered, and dependencies run downwards only: `homepage` (client) → `workbook` → `vm` → `core`.
`distribution` carries commands between browser, worker and backend and knows no domain. `vm` and `evacuation` are
engines: large domain models below `workbook` that serve interactions ([engines](#engines)). This guide is the
reference for where code belongs.

## Direction

Each root package has a rank and depends only on roots of a lower rank; roots of one rank depend on none of each other:

| Rank | Roots |
| --- | --- |
| 5 | `homepage`, `server`, `worker` (applications) |
| 4 | `workbook` |
| 3 | `vm`, `evacuation` (engines) |
| 2 | `distribution` |
| 1 | `facades` |
| 0 | `core` |

`PackageDirectionSpec` checks the ranks over every mention of `it.evadid.<root>` in main code (imports and qualified
names), and that `vm` sub-packages form no new pair that depends on each other. Its lists of known exceptions
(dependencies against the rank, with their reason, and `vm` cycles) are the places still to resolve; it fails when
one is resolved but still listed.

## Roots

| Root | Module | Contents |
| --- | --- | --- |
| `it.evadid.core` | core (shared, js, jvm) | Domain-free building blocks: `datastructures` (state, storage, language, geometry, graph drawings, vector shapes, trees, files) and `util` |
| `it.evadid.distribution` | core | Transport: `command` (`ExecutionCommand`, `ExecutionCommandFactory`, `CommandRegistry`, `CommandLog`), `clients` (local, HTTP, web worker), `formats` |
| `it.evadid.vm` | core | Programs: the neutral model `code`, `conversion` (Java, Python, Snap, unit-test programs), `analysis`, `execution` (interpreter, `python`, `turtle`, `data`, `unittest`), `state` (`ProgrammingState`), `live` (the live mode's program and end state), `blocks`, `uml`, `worker` (worker commands) |
| `it.evadid.workbook` | core | Workbooks: `abstractions`, `elements`, `interactions.<kind>`, `model`, `control`, `history`, `sync` (`destination`, `remote`), `session` (`user`), `serialization`, `registry`, `content` (authored workbooks) |
| `it.evadid.evacuation` | core | The evacuation simulation, DOM-free: its own `core` (graph, matrix, codecs, utility), `evacuationFlow`, `evacuationGrid`, `js` (platform adapters) |
| `it.evadid.facades` | core | Scala.js facades for native libraries |
| `it.evadid.homepage` | client | Browser: `control` (startup, page singletons, `analysis` worker), `webElements` (editors, pages, dialogs; `editor.evacuation` also holds the evacuation grid's browser parts), `workbook.htmlRenderer` |
| `it.evadid.server`, `it.evadid.worker` | server, worker | Backend and worker adapters |

## Where a new part goes

- An interaction has three places: the model, format and graders in `workbook.interactions.<kind>`, the editor in
  `homepage.webElements.editor.<kind>` and the renderer in `homepage.workbook.htmlRenderer.interactionRenderer.<kind>`.
  Use the same `<kind>` in all three (for example `mailbox`).
- A command is declared next to its domain (`vm.worker.WorkerCommands`, `workbook.interactions.qr.QrCommands`,
  `workbook.session.MailCommands`, …) and listed once in `workbook.registry.Commands`. The transport reads command
  policies from the `given CommandRegistry` there ([execution clients](execution-clients.md)).
- Code used by several editors goes to `homepage.webElements.editor.<shared part>` (`codemirror`, `commits`,
  `abstractions`); page-wide services go to `homepage.control`.
- A helper with no domain goes to `core.util`; a helper that only one area uses stays in that area.
- A stand-alone page keeps only its view in the client: the Python feedback demo's pipeline (rules, decision,
  diagnosis, prompts, quality gate, exercises) lives in `workbook.interactions.programming.feedbackdemo`, its page in
  `homepage.ultrichdemo`.

## Engines

An engine is a large domain model with its own algorithms that serves interactions but needs nothing of workbooks:
`vm` (programs) and `evacuation` (the evacuation simulation). Engines stay packages of the one `core` module, not sbt
modules of their own: `InteractionFormat` is sealed and the client is one Scala.js application, so a module per engine
would buy only compiler-checked imports, with no measured build gain, at the cost of more cross projects and moved
tests; a slice module per area would unseal `InteractionFormat`. Reconsider a module if the known exceptions of
`PackageDirectionSpec` keep growing.

- Code gets an engine root `it.evadid.<engine>` when it is large (several thousand lines), has its own model and
  algorithms and needs no workbook type. Below that it stays in `workbook.interactions.<kind>`.
- An engine holds only DOM-free code (shared, and js/jvm parts that only adapt platform APIs). It imports nothing of
  `workbook` or `homepage`: no formats, elements, graders, or commands that name workbook types.
- Its interactions use the three usual places and register like any interaction (`InteractionFormat`,
  `workbook.registry`).
- Its browser parts live with the interaction's editor in `homepage.webElements.editor.<kind>` (the evacuation grid in
  `editor.evacuation.grid`); an engine serving several interactions has a shared editor part (`vm`: Eva in
  `editor.code`).
- Code about programs that needs no workbook type and serves more than one interaction goes to `vm`; code for one
  interaction stays with it. Graders stay with their interaction. `ProgrammingState` is both the program state and the
  saved answer, so its codec, including the reader of deployed GdP programs (`vm.state.GdpDeployedProgram`), lives in
  `vm`; texts core names are `MessageText`, not workbook labels.

## Naming

- New packages are lowercase (`code.eva`, `code.snap`, `code.component.javaeditor`). Older lowerCamel names such as
  `htmlRenderer` or `sortingExercise` stay until their area is reworked.
- Saved data never depends on a package or class name: persisted names are explicit `@key` literals, so moving a
  class keeps saved answers and histories readable. `PersistedRecordSnapshotSpec` and `PersistedHistorySnapshotSpec`
  check the saved formats, not the packages.

## Decisions and exceptions

- Interaction formats stay one sealed family in `workbook.abstractions.InteractionFormat`, which therefore names every
  interaction's state type. Sealed formats keep saved histories self-describing and their codec complete; this is a
  deliberate exception to "declare it next to its domain", unlike commands.
- Data written by the version deployed for the GdP course is read where its records belong: programs and runs in
  `vm.state.GdpDeployedProgram`, records of other formats and sessions in `workbook.interactions.programming.GdpDeployedData`.
- The transport carries an opaque `distribution.clients.Authorization`; the session layer fills it from its signed
  token.
- The texts core names (`MessageText`) are entries `Message-<key>` of the `interactionEditor` language map, which
  also holds the editors' labels; `MessageText.entryId` names them, so `vm` needs no workbook type for them.
