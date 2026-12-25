# Engines for large interactions: why packages, not modules

The rules for engines are in [package structure, engines](package-structure.md#engines). This guide keeps the reasons
behind them, so a later proposal to change the form can weigh them.

## Engine and glue

Areas far larger than an ordinary interaction (`vm` for programs, `evacuation` for the evacuation simulation) consist
of two parts:

- an **engine**: a large domain model with its algorithms (simulation, program model, conversion, execution) that
  needs nothing of workbooks, and
- the **interaction glue**: format, element, graders, editor and renderer, a few hundred to a few thousand lines, which
  needs the workbook layer and the client.

The useful unit is the engine, not "the area of one interaction": `vm` serves five interactions, the worker and several
editors.

Two constraints shape the form:

- `InteractionFormat` is sealed and lists every format; `workbook.registry` lists every command. A module above
  `workbook` cannot add a format without giving up the sealing.
- The client is one Scala.js application. Editors build on shared client parts (`EditorShell`, `codemirror`,
  `commits`); a module holding an area's editor would have to sit above those, so the client would have to split.

## Where code between engine and glue goes

- Code about programs that needs no workbook type and serves more than one interaction belongs to `vm` (e.g.
  `TurtleGraphic`, `SvgToTurtleProgram` in `vm.execution.turtle`); code for one interaction stays with it
  (`AllowedChanges`, the find-line parts). Graders stay glue even where their logic needs only `GradingStatus`.
- `ProgrammingState` is both the engine's program state and the saved answer, so its codec, including the reader of
  deployed GdP programs (`vm.state.GdpDeployedProgram`), lives in `vm`; records of other formats stay in
  `GdpDeployedData`.
- Texts that core names are a core concept (`MessageText`, `MessageText.entryId`), not workbook labels.
- Eva (`editor.code`) is the browser part of `vm` and serves several interactions; it is a shared editor part under
  `homepage.webElements.editor`.

## Chosen: one `core` module, engines as package roots

An engine has its own root `it.evadid.<engine>` in the one `core` sbt module; its glue lives in the three standard
places; its browser parts live with the interaction's editor (`homepage.webElements.editor.<kind>`), never under an
engine root in the client.

No build change is needed, and as long as engines import nothing of `workbook`, zinc recompiles neither `vm` nor
`evacuation` when only `workbook` changes, so a module boundary adds no incremental speed. The cost: only review keeps
engines free of workbook imports.

## Not chosen

- **Engine as its own sbt module** (cross projects `vm` and `evacuation` between `core` and `workbook`). The compiler
  would enforce the direction, but there is no measured speed gain: incremental builds gain nothing, a clean build might
  gain a little from compiling in parallel while every cross project costs sbt overhead on both platforms, and CI runs
  the full suites either way. It also costs four cross projects instead of one (settings, coverage gate per module) and
  moves tests that cross layers. Reconsider it if imports against the direction keep slipping through review; the
  packages need not change for it.
- **Vertical slice module per area** (engine, glue and browser parts, registering themselves). `InteractionFormat`
  would stop being sealed (no exhaustive matches, formats looked up by name at runtime), the client would split into
  framework and application, and ordinary interactions would stay in `workbook`, a second way to add an interaction.
  It does not fit `vm` at all, which has many users.
