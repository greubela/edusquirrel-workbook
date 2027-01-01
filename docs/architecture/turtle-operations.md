# Turtle operations: one record per operation

Everything about one turtle operation (`left`) is one `TurtleOperation` record in
[`TurtleOperations.operations`](../../modules/core/shared/src/main/scala/it/evadid/vm/execution/turtle/TurtleOperations.scala).
Names, aliases, recorded commands and Snap blocks all follow from it; parameters and documentation come from the library's
files (`resources/libraries/java/Turtle.java`, `python/turtle.py`; [libraries](programming-conversions.md#libraries-and-built-ins)).
Add no table of turtle operations elsewhere, since a row forgotten there shows only at run time.

## The record

```scala
TurtleOperation("left", Seq("lt"), one[Left[?]]("Left", [T] => (value: T) => Left(value)),
  javaName = Some("turnLeft"), snap = block("turnLeft", Motion, NumericInput))
```

| Field | Holds | Read by |
| --- | --- | --- |
| `name`, `aliases`, `javaAliases`, `pythonName`, `javaName` | canonical name and every accepted spelling | `TurtleOperations.named` (the only alias lookup), [`TurtleIntrinsics`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/intrinsics/TurtleIntrinsics.scala) |
| `command` | `Drawing` (persisted name, command class, decoding, recorded arguments), `Stitched(mode)` or `Query` | `TurtleCommand.fromCall`/`name`, `TurtleStitchMode.name`, the [`ModuleCommand`](../../modules/core/shared/src/main/scala/it/evadid/vm/modules/BeModule.scala) codec |
| `snap` | selector, which the operation is written as in Snap, palette tab, slot kinds, injected spec | [`SnapBlockCatalog`](../../modules/core/shared/src/main/scala/it/evadid/vm/state/snap/SnapBlockCatalog.scala) |

`TurtleOperations.of(command)` finds a command's operation (by class, stitches by mode). `TurtleOperation.python` is the
Python spelling, also the command name a unit test's recorded drawing shows (`[["penup"], ["forward", 20]]`).
`SnapBlockCatalog` derives its turtle blocks from the records and keeps only Snap matters of its own: the control blocks
`receiveGo`/`doWait`, the library blocks (`print`, `fetch_text`), the palette order and the custom-block spec helpers.
Whether a command draws geometry is decided by its type in `TurtleGradingLogic`, not by an arity table.

[`TurtleOperationsSpec`](../../modules/core/shared/src/test/scala/it/evadid/vm/execution/turtle/TurtleOperationsSpec.scala)
checks the records: each spelling names one operation, each Snap selector one block, and each
drawing command maps back to its operation, reads back from its recorded form and carries its persisted name as its
`$type` tag.

## Rules

- **Recorded format.** Each `Drawing` carries its persisted name and how its arguments are recorded (numbers, then
  texts; a circle keeps all three slots with `null`, so steps without an extent stay steps). The derived
  `TurtleCommand` codec keeps its `@key` tags; the spec checks they equal the persisted names.
- **Snap block data in the record.** Read Snap code calls the turtle by its blocks' selectors, so a custom block `right`
  stays a custom block. All other spellings are accepted names of the block, so the Python console and unit-test turtle accept every
  alias (`width`, `setsize`, …).
- **A method in both files.** An operation the files do not declare is only drawn (stitches, `towards`) and cannot be called from Java or Python code.
- **Further names.** `aliases` are names Python's module has (`fd`) and Java programs may use too, `javaAliases` only Java's.
  `Turtle.java` holds the written name alone: a download writes a program with these names, so only one Eva cannot read,
  which is saved as typed, keeps another one (`Turtle.fd(10)`) and then needs it changed by hand.
- **`done()` is no operation**: it draws nothing and ends nothing (`BeIntrinsic.TurtleDone`, `TurtleIntrinsics`).
- `TurtleCommand` and `TurtleStitchMode` live in `vm.execution.turtle`, so `core.datastructures` imports nothing of `vm`.
