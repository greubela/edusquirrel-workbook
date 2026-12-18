# Turtle operations: one record per operation (design)

Status: **proposal, not implemented.** Open decisions are marked **(T?)** and listed at the end, each with a
recommendation. Architecture review finding D9.

## Today

What one turtle operation is (`left`) is spread over six tables, each keyed by its own string:

| Table | Holds per operation | Keyed by |
| --- | --- | --- |
| [`TurtleFunctionality.operations`](../modules/core/shared/src/main/scala/it/evadid/vm/modules/TurtleFunctionality.scala) | canonical name, library parameters, `decode` to a `TurtleCommand`, query | canonical name |
| [`TurtleIntrinsics.table`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/intrinsics/TurtleIntrinsics.scala) | aliases, Java and Python spelling | canonical name (`getOrElse`, so a missing row is silent) |
| [`JavaTurtleLibrary.body`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/dependencies/JavaTurtleLibrary.scala) | the Java method body | `universalName` match, throws for a missing case |
| [`ModuleCommand` codec](../modules/core/shared/src/main/scala/it/evadid/vm/modules/BeModule.scala), `TurtleCommand` `@key`s, `TurtleCommand.name`/`args`/`stringArgs`/`mapNumbers`, `TurtleStitchMode.name` | persisted name, argument layout, canonical name | `TurtleCommand` case (five matches) |
| [`SnapTurtleCatalog.Primitives`](../modules/core/shared/src/main/scala/it/evadid/vm/state/snap/SnapTurtleCatalog.scala) | Snap selector, its own "Python" name and aliases, palette tab, input kinds, injected block spec, example | Snap selector; `turtleCommand` is a **string** (`"pendown"`, an alias, not the canonical `pen_down`) |
| client `TurtleDrawingGrading.commandArity` (D4) | which call draws geometry | aliases, again |

Consequences: the interpreter, `ProgramSteps`, `TurtleCommandSites` and `ReviewChecks` map names through
`SnapTurtleCatalog.turtleCommandByPythonName`, a second alias path beside `TurtleIntrinsics.operation`; adding an
operation means touching six files, and a forgotten row is noticed only at run time (or not at all).

## Proposal

One record per operation, in one table, from which every former table is derived:

```scala
final case class TurtleOperation(
    name: String,                      // canonical, e.g. "left"
    aliases: Seq[String],              // every accepted spelling, any language: "lt", "turn_left", "turnleft", …
    method: Option[TurtleMethod],      // parameters and result when programs call it; None = drawing only (stitches, arcs, towards)
    command: TurtleCommandCodec,       // decode arguments → TurtleCommand, encode back, persisted name (T1)
    java: Option[JavaTurtleMethod],    // name ("turnLeft") and body ("heading += angle;") (T3)
    python: Option[String],            // Python `turtle` name where it differs ("penup")
    snap: Option[SnapTurtleBlock])     // selector, palette tab, input kinds, injected spec, example (T2)
```

Written as one entry per operation, e.g.

```scala
TurtleOperation("left", aliases("lt", "turn_left", "turnleft"), method("angle" -> Numeric), one("Left", Left(_)),
  java = Some(JavaTurtleMethod("turnLeft", "heading += angle;")), snap = Some(SnapTurtleBlock("turnLeft", Motion, n)))
```

`TurtleOperations` (replacing `TurtleFunctionality`) holds the table and its lookups: `byName`, `byAlias`
(the current `TurtleIntrinsics.operation` normalisation, the only alias lookup), `bySnapSelector`, `of(command)`.
Then:

- **Library class and queries:** `turtleClass`, `operationOf`, `queryOf` stay, derived as today.
- **Intrinsics:** `TurtleIntrinsics` keeps its role as a `NamedIntrinsicTheme` but holds no table; `named`, `spellings`,
  `javaName`, `pythonName` and `canonical` read the record.
- **Java library:** `JavaTurtleLibrary` keeps the shared support code (`moveTo`, `circle`, colors, window) and
  generates each method from `java`; a method without `java` is a test failure, not a run-time throw.
- **Recorded runs:** `ModuleCommand` writes and reads turtle commands through `command`; `TurtleCommand.name`,
  `args` and `stringArgs` read it too, so the five matches become one (`mapNumbers` stays, it is structural).
  `TurtleStitchMode.name` comes from the stitch operations.
- **Snap:** the turtle part of `SnapTurtleCatalog` is derived from `snap`; Snap's separate "Python" names
  (`turn_right`, `goto_x_y`, `set_heading`) are already aliases of the operation and are dropped as a second name
  space, so `turtleCommandByPythonName` and its four callers use `byAlias`. Snap's non-turtle blocks (`receiveGo`,
  `doWait`, `print`, `print_to_err`, `fetch_text`) and the spec helpers stay in Snap code, outside the turtle
  register (T2).
- **Drawing check (D4):** "does this command draw geometry" is a derived predicate on the record, not an arity table;
  the turtle-grading thread (D4) takes it from here.
- **Consistency test:** one spec checks every record: aliases unique across operations, each `method` has `java`,
  each `command` round-trips (`decode ∘ encode`), each Snap selector unique, the persisted names pinned by
  `PersistedHistorySnapshotSpec`.

Persisted names stay explicit literals in the record, as the persisted-data policy requires.

## Open decisions

- **T1 – Recorded command format.** (a) Keep today's JSON exactly (`["Forward", 100]`, `["Circle", 50, null, null]`,
  `["Stitch", "Running", [..], [..]]`); the record carries its persisted name and argument layout. (b) One generic
  form `[name, …numbers, …texts]` for every operation (`["Circle", 50]`, `["running_stitch", 2]`), simpler code,
  but a format change (old records removed, snapshot updated). *Recommendation: (a)*, no format change in a
  refactoring.
- **T2 – Snap block data in the record.** (a) The record's `snap` field holds selector, tab, input kinds, injected
  spec and example; `SnapTurtleCatalog` keeps only non-turtle blocks and spec helpers (renamed `SnapBlockCatalog`).
  (b) Snap keeps its own table but keyed by `TurtleOperation`, with a test that both cover the same operations.
  *Recommendation: (a)*, otherwise it stays two tables.
- **T3 – Java body in the record.** (a) Java method body as a string in the record (Java source in the core register).
  (b) Body stays in `JavaTurtleLibrary`, matched on the operation instead of on a string, plus the consistency test.
  *Recommendation: (a)*; it is the point of one record, and the bodies are one or two lines.
- **T4 – Package.** The register lives in `vm.modules.turtle`. `TurtleCommand` sits in `core.datastructures` and
  imports `vm` (review finding R1). (a) Move `TurtleCommand`/`TurtleStitchMode` to `vm.modules.turtle` in the same
  change. (b) Leave them, R1 separately. *Recommendation: (a)*, the move is mechanical and removes one inverse
  dependency.
