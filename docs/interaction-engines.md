# Engines for large interactions (design)

**Status: design, agreed and implemented 2026-12-19.** It answered the former outlook of
[package structure](package-structure.md): which form areas take that are far larger than an ordinary interaction, and
whether such an area becomes its own sbt module. The rules now live in
[package structure, engines](package-structure.md#engines); this document keeps the reasons.

## State before the change (December 2026)

| | Evacuation | Programming |
| --- | --- | --- |
| Engine | `it.evadid.evacuation`: 6,400 lines shared, 800 in core/js (DOM: `html`, `css`, `control`), 300 in core/jvm, 1,800 in the client (the evacuation grid app) | `it.evadid.vm`: 40,000 lines shared, 22,000 lines of tests |
| Interaction | `workbook.interactions.evacuation` 470, `editor.evacuation` 760, renderer 95 | `workbook.interactions.programming` 3,800, `editor.code` 9,100 |
| Used by others | `workbook.abstractions.annotation.Annotation` (flow strategy) | `TurtleProjectFormat`, find-line and reorder code, the worker (Pyodide), `editor.sql`, `codemirror`, downloads, review, `ultrichdemo` |
| Imports against the direction | client `evacuationGrid.model.ProgramState` → `workbook.interactions.evacuation.EvacuationFloorPlan` | `vm.conversion.layer.PipelineResult` → `workbook.abstractions.InteractionEditorLabel`; `vm.state.ProgrammingState` and `vm.execution.python.ProgramTrace` → `workbook.interactions.programming.GdpDeployedData`; `core…vectorShapes.renderer.FlowchartGutter` → `vm` |

Both areas consist of the same two parts:

- an **engine**: a large domain model with its algorithms (simulation, program model, conversion, execution) that
  needs nothing of workbooks, and
- the **interaction glue**: format, element, graders, editor and renderer, a few hundred to a few thousand lines, which
  needs the workbook layer and the client.

The programming area is no longer one interaction: `vm` serves five interactions, the worker and several editors. So
the useful unit is the engine, not "the area of one interaction".

Two constraints shape the options:

- `InteractionFormat` is sealed and lists every format; `workbook.registry` lists every command. A module above
  `workbook` cannot add a format without giving up the sealing.
- The client is one Scala.js application. Editors build on shared client parts (`EditorShell`, `codemirror`,
  `commits`); a module holding an area's editor would have to sit above those, so the client would have to split.

## Seams between engine and glue

How cleanly the two parts separate, checked at every import against the direction:

- **Evacuation: clean.** The engine needs nothing of workbooks. The one edge was the grid app taking its default
  sprite map from `EvacuationFloorPlan`; with the grid's browser parts in `editor.evacuation.grid` that is a client
  import, which the direction allows.
- **`vm`: clean after three fixes.**
  - *Saved answers* (the real seam): `ProgrammingState` is both the engine's program state and the saved answer. Its
    codec fell back to the GdP reader in `workbook`. Closed by moving the reading of deployed programs and runs to
    `vm.state.GdpDeployedProgram` (PR 1090); records of other formats stay in `GdpDeployedData`.
  - *Message keys*: `PipelineResult` named its warnings by `InteractionEditorLabel.Message`. The texts core names are
    a core concept (`MessageText`), so their entry id is now `MessageText.entryId`, in the same `interactionEditor`
    map (no language map changes).
  - *Flowchart gutter*: `core…FlowchartGutter` draws programs and moved to `vm.analysis`.
- **Grey zone in the other direction.** `workbook.interactions.programming` held code that needs no workbook type
  (`TurtleGraphic`, `SvgToTurtleProgram`, `AllowedChanges`, `findLine.SnapBlockMarks`, `findLine.WrittenStatements`).
  The compiler allows both places; the rule decides: code about programs that needs no workbook type and serves more
  than one interaction goes to `vm`, code for one interaction stays with it. So `TurtleGraphic` (turtle exercises,
  find-line, review, content views) and its `SvgToTurtleProgram` moved to `vm.execution.turtle`; `AllowedChanges`
  (programming exercise) and the find-line parts stay. Graders stay glue even where their logic needs only
  `GradingStatus`.
- **Eva** (`editor.code`, 9,100 lines) is the browser part of `vm` and serves several interactions; it stays a shared
  editor part under `homepage.webElements.editor`.

## Options

### A. Package convention (recommended)

Keep the one `core` sbt module. Write down the form: an engine has its own root `it.evadid.<engine>`; its glue lives in
the three standard places with one `<kind>`; DOM parts of an engine move to the client (evacuation's core/js `html`,
`css`, `control`).

- For: no build change, no moved tests or fixtures; fits "documented, not tested". Once the seams are closed, `vm` and
  `evacuation` no longer depend on `workbook`, so zinc already recompiles neither when only `workbook` changes; a
  module boundary adds nothing there.
- Against: only review keeps engines free of workbook imports, and the five imports above show that review alone has
  let some in.

### B. Engine as its own sbt module

An engine becomes a cross project between the domain-free base and `workbook`. The glue stays in the three standard
places; registration stays sealed and central. Modules follow roots:

```
core (it.evadid.core, facades, distribution)
  ├─ vm (it.evadid.vm)
  └─ evacuation (it.evadid.evacuation, no DOM)
       workbook (it.evadid.workbook, incl. interactions.<kind> and registry) ← dependsOn vm, evacuation
            client · worker · server
```

- For: the compiler enforces the direction, so an import against it fails to build.
- Against: no clear speed gain. Incremental builds gain nothing over A (see above); a clean build may gain a little
  from compiling `vm` and `evacuation` in parallel, while every extra cross project costs sbt overhead on both
  platforms; CI runs the full suites either way, and `testOnly` already runs single suites. Unmeasured. On top: four
  cross projects instead of one (settings, coverage gate per module), and tests that cross layers move up: 14 test
  files under `vm`, `core` and `evacuation` import `workbook`, 11 under `core` and `evacuation` import `vm`; the shared
  fixtures (`src/fixtures`) split by root.

### C. Vertical slice module with registration

One sbt module per area holding engine, glue and browser parts; the area registers its format, element, renderer and
commands with the application.

- For: everything of an area in one place; an area can be left out of a build.
- Against: `InteractionFormat` stops being sealed (no exhaustive matches, a format looked up by name at runtime); the
  client splits into a framework and an application; ordinary interactions stay in `workbook`, so there would be two
  ways to add an interaction until all of them move. For the programming area it does not fit at all, since `vm` has
  many users.

## Recommendation

A, with these rules. The seams are the actual work and are needed under every option; a module boundary would only
enforce what the rules already say, at a build cost with no measured gain. B stays possible later without changing
the packages, if imports against the direction keep slipping through review.

1. **When an engine gets its own root.** It is large (several thousand lines), has its own model and algorithms, and
   needs nothing of workbooks. Below that it stays in `workbook.interactions.<kind>` (today every other interaction).
2. **What the engine root holds in core.** Only DOM-free code (shared, plus js/jvm parts that only adapt platform
   APIs). No formats, no elements, no graders, no commands that name workbook types, no import of `workbook`.
3. **Glue.** Unchanged: model, format and graders in `workbook.interactions.<kind>`, editor in
   `homepage.webElements.editor.<kind>`, renderer in `…interactionRenderer.<kind>`; registered in
   `InteractionFormat` and `workbook.registry` like any interaction.
4. **Browser parts of an engine** (the evacuation grid app, its canvas and DOM controls) live with the interaction's
   editor in `homepage.webElements.editor.<kind>`; the client keeps no engine root. Browser parts of an engine that
   serves several interactions are a shared editor part (`vm`: Eva in `editor.code`).

Implemented:

1. The seams listed above (the saved-answer seam and `SignedToken` in PR 1090).
2. Evacuation's browser parts (core/js `html`, `css`, `control` and the client's `it.evadid.evacuation.evacuationGrid`)
   moved to `homepage.webElements.editor.evacuation` (`grid` for the grid app).
3. The rules are in [package structure](package-structure.md#engines); the outlook is gone.

## Decisions

1. ~~Option: A, B, or C.~~ Decided 2026-12-19: **A**, package convention. B stays possible later if imports against
   the direction keep slipping through review.
2. ~~Browser parts of an engine: in the client under the engine's root, or with the interaction's editor.~~ Decided
   2026-12-19: with the interaction's editor in `homepage.webElements.editor.<kind>`.
