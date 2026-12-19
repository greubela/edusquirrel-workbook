# Turtle operations: one record per operation

Status: **approved and implemented** (architecture review finding D9). Decisions T1–T4 are recorded at the end.

Everything about one turtle operation (`left`) is one `TurtleOperation` record in
[`TurtleOperations.operations`](../modules/core/shared/src/main/scala/it/evadid/vm/execution/turtle/TurtleOperations.scala).
Before, it was spread over six tables keyed by their own strings (`TurtleFunctionality`, `TurtleIntrinsics`,
`JavaTurtleLibrary`, the `ModuleCommand`/`TurtleCommand` matches, `SnapTurtleCatalog` and the client's arity table),
and a forgotten row showed only at run time.

## The record

```scala
TurtleOperation("left", Seq("lt", "turn_left", "turnleft"), method("heading += angle;", "angle" -> Numeric),
  one[Left[?]]("Left", [T] => (value: T) => Left(value)), javaName = Some("turnLeft"),
  snap = block("turnLeft", "turn_left", Motion, NumericInput))
```

| Field | Holds | Read by |
| --- | --- | --- |
| `name`, `aliases`, `pythonName`, `javaName` | canonical name and every accepted spelling | `TurtleOperations.named` (the only alias lookup), [`TurtleIntrinsics`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/intrinsics/TurtleIntrinsics.scala) |
| `method` | library parameters and the Java body | `turtleClass`, [`JavaTurtleLibrary`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/dependencies/JavaTurtleLibrary.scala) (shared support code stays there) |
| `command` | `Drawing` (persisted name, command class, decoding, recorded arguments), `Stitched(mode)` or `Query` | `TurtleCommand.fromCall`/`name`, `TurtleStitchMode.name`, the [`ModuleCommand`](../modules/core/shared/src/main/scala/it/evadid/vm/modules/BeModule.scala) codec |
| `snap` | selector, Snap's call name, palette tab, slot kinds, injected spec | [`SnapBlockCatalog`](../modules/core/shared/src/main/scala/it/evadid/vm/state/snap/SnapBlockCatalog.scala) |

`TurtleOperations.of(command)` finds a command's operation (by class, stitches by mode). `TurtleOperation.python` is the
Python spelling, also the command name a unit test's recorded drawing shows (`[["penup"], ["forward", 20]]`).
`SnapBlockCatalog` derives its turtle blocks from the records and keeps only Snap matters of its own: the control blocks
`receiveGo`/`doWait`, the library blocks (`print`, `fetch_text`), the palette order and the custom-block spec helpers.
Whether a command draws geometry is decided by its type in `TurtleGradingLogic` (D4), not by an arity table.

[`TurtleOperationsSpec`](../modules/core/shared/src/test/scala/it/evadid/vm/execution/turtle/TurtleOperationsSpec.scala)
checks the records: each spelling names one operation, each Snap name is a spelling of its operation, and each
drawing command maps back to its operation, reads back from its recorded form and carries its persisted name as its
`$type` tag.

## Decisions

- **T1 – Recorded format unchanged.** Each `Drawing` carries its persisted name and how its arguments are recorded
  (numbers, then texts; a circle keeps all three slots with `null`, so steps without an extent stay steps). The
  derived `TurtleCommand` codec keeps its `@key` tags; the spec checks they equal the persisted names.
- **T2 – Snap block data in the record.** `SnapTurtleCatalog` became `SnapBlockCatalog`. Snap's call name for a block
  (`turn_right` for `turn`) stays a field of the record, one of the operation's aliases: read Snap code calls the
  turtle by it, so a custom block `right` stays a custom block. The other spellings are now all accepted names of
  the block, so the Python console and unit-test turtle accept every alias (`width`, `setsize`, …).
- **T3 – Java body in the record.** A method without a body cannot be built.
- **T4 – `TurtleCommand` and `TurtleStitchMode` moved to `vm.execution.turtle`**, removing an import of `vm` from
  `core.datastructures`.
