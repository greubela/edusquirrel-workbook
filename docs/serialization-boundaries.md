# Serialization boundaries and verification

## What needs a codec

A type needs a uPickle codec only when its values cross a serialization boundary:

| Boundary | Types |
| --- | --- |
| Database and browser storage | Interaction histories through their `InteractionFormat` (state, grading, scaffolding and events); user, session and synchronization data |
| Workbook definitions | Workbook and structure elements, interaction definitions and their grading/scaffolding configuration. Workbooks are to be loaded from the database, so these keep codecs even before that loader exists |
| Server and worker transport | `ExecutionCommandFactory` requests and results, `ExecutionClientResponse` and serialized exceptions |

Everything else has no codec: parser tokens, syntax trees and symbol tables, VM runtime and analysis results, layout,
flowchart and SVG geometry, editor and UI state. Do not derive a codec for completeness, a hypothetical use or a test
comparison (compare the values): each derivation compiles for both platforms, and derivations once took about three
quarters of `core`'s compile time.

The compiler checks that codecs suffice: `write`/`read`, `InteractionFormat` and `ExecutionCommandFactory` require a codec
for the type and, through derivation, its fields. Add codecs when a type starts crossing a boundary, with a round-trip
test; a sealed hierarchy gets them for all members or none.

- Prefer `derives ReadWriter`; keep an explicit companion codec only where constructor evidence, an open hierarchy,
  validation or wire compatibility requires it. Library-type codecs belong in `DefaultSerializer`.
- Never `ReadWriter[Any]` or `toString` serialization; a genuinely dynamic payload may be `ujson.Value`, formats without
  grading/scaffolding data use `Unit`.
- Convert to a saved form with `ReadWriter.bimap`, never by wrapping a JSON serializer in `uPickleReadWrite` (JSON
  inside a string). `Serializer[T]` is the text layer with careful parsing (`tryDeserialize`, `safeSeqReadWriter`).
- Callbacks, futures, subscriptions, DOM/worker handles, services, connections and controllers are not snapshots: a
  boundary type stores their explicit data instead.

## Important explicit contracts

| Model/boundary | Contract that tests must preserve |
| --- | --- |
| Numeric geometry and SVG builders | Reconstruct numeric evidence; mutable builders resume from current geometry, not the constructor seed |
| Programming expressions and data types | Preserve the active representation and literal/type descriptors; reject unsupported tags instead of reconstructing executable serializer callbacks |
| Workbook elements | `ReadWriter[WorkbookElement]` writes a flat `SerializedWorkbook` listing each element once; single-element text formats embed referenced elements |
| Interaction history | `InteractionFormat` owns typed event/history codecs; transport uses `InteractionHistoryJson` |
| Execution transport | `ExecutionClientResponse` carries a typed result or serialized failure, from which the client builds `ExecutionInfo[T]`; requests/results must decode on the selected backend |
| Snap primitive defaults | Supported tagged primitives retain integer/double distinctions and special floating values; arbitrary executable objects are rejected |
| Evacuation graphs/simulations | Preserve graph weights and routing/event state; decoded simulations can continue without serializing a weight function |
| Unicode evidence | Preserve UTF-16 code units, including deliberately malformed input; lossy UTF-8 replacement would discard evidence |

Test locations and commands: [test guide](core-package-unit-tests.md).

## Maintaining tests

Test JSON and MessagePack, concrete and interface codecs, optional/default fields, malformed input and what a decoded
model can still do (validation, protocol compatibility), not only that it encodes. Compare serialized exception data,
not throwable identity. Command tests use synthetic data and local or injected handlers, never real mail or production
connections. Remove tests of deleted APIs instead of hiding them with `ignore`.
