# Package structure

Packages are layered, and dependencies run downwards only: `homepage` (client) → `workbook` → `vm` → `core`.
`distribution` carries commands between browser, worker and backend and knows no domain. `evacuation` is a
separate root for the evacuation simulation. This guide is the reference for where code belongs; the structure is
documented and reviewed, not checked by tests.

## Roots

| Root | Module | Contents |
| --- | --- | --- |
| `it.evadid.core` | core (shared, js, jvm) | Domain-free building blocks: `datastructures` (state, storage, language, geometry, vector shapes, trees, files) and `util` |
| `it.evadid.distribution` | core | Transport: `command` (`ExecutionCommand`, `ExecutionCommandFactory`, `CommandRegistry`, `CommandLog`), `clients` (local, HTTP, web worker), `formats` |
| `it.evadid.vm` | core | Programs: the neutral model `code`, `conversion` (Java, Python, Snap, unit-test programs), `analysis`, `execution` (interpreter, `python`, `turtle`, `data`, `unittest`), `state` (`ProgrammingState`), `blocks`, `uml`, `worker` (worker commands) |
| `it.evadid.workbook` | core | Workbooks: `abstractions`, `elements`, `interactions.<kind>`, `model`, `control`, `history`, `sync` (`destination`, `remote`), `session` (`user`), `serialization`, `registry`, `content` (authored workbooks) |
| `it.evadid.evacuation` | core, client | The evacuation simulation with its own `core` (graph, matrix, codecs, utility), `evacuationFlow`, `evacuationGrid` and the browser parts |
| `it.evadid.facades` | core | Scala.js facades for native libraries |
| `it.evadid.homepage` | client | Browser: `control` (startup, page singletons, `analysis` worker), `webElements` (editors, pages, dialogs), `workbook.htmlRenderer` |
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
- Open: `vm.conversion.layer.PipelineResult` names its messages by `workbook.abstractions.InteractionEditorLabel`, the
  language-map key of editor texts.

## Outlook: areas for one interaction

Some interactions grow into areas far larger than an ordinary interaction: the evacuation simulation, and the
programming exercise with the whole `vm`. For now evacuation has its own root and the programming exercise uses
`vm`; neither is an sbt module of its own. Long term the structure needs a form for such areas, with the engine,
the interaction and its browser parts kept together and the shared layers below them. Deciding that form, and
whether an area becomes its own sbt module, is open.
