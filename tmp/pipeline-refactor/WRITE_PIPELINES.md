# Write pipelines: implementation steps

Status: merged into `andre-dev`; remaining items in [GOALS.md](GOALS.md). Done: Java (`BeToJava`, `javaWriting`, `javaFragment`,
`javaNormalized`, `JavaWritingRoundTripSpec`) and Python (`BeToPython`, `pythonWriting`, `pythonForExecution`,
`pythonFragment`, `pythonNormalized`, `PythonWritingRoundTripSpec`); the old Java and Python printers,
`GenericJavaLikeStringPrinter` and `toStringInLanguage` are deleted and every fragment caller uses the writers. Snap:
`BeToSnap` behind `snapWriting` builds the document from nodes (`SnapNodes`), no XML text is read again. W2: the writers
spell built-ins through `IntrinsicSpellings.spelling` (the first spelling of a meaning is the written one); `JavaSpelling`
is deleted (Java's operator symbols in `OperatorIntrinsics`, casts in `ConversionIntrinsics`, type-dependent choices in
`BeToJava`). W6 dropped: Java writes no library code (libraries are the state's dependencies, exported as files) and
Python's imports and helpers depend on the program's calls, so `BeToPython` writes them. Turtle and System are intrinsic
themes (`TurtleIntrinsics`, `SystemIntrinsics`; the binder reads them through `IntrinsicSpellings.named`, the writers
spell them through `IntrinsicSpellings.spelling`, Snap's blocks included). W9 is done (`SnapSpelling`).
Unused code: a single text keeps the `unused_code` functions; `BeToJava` / `BeToPython` write them apart for archives
(class `UnusedCode`, module `unused_code`, `LanguageWriter.writeWithUnusedCodeApart`). `.jsh` done: `BeToJava` writes
Java loose code too (`JavaStatementsWriter`, same `be-to-java` step): `Main`'s members outside a class, then `main`'s
body as statements; `ArchiveLayout.default` is written and read back
([project formats](../../docs/programming-project-formats.md#java-statements-jsh)).

```
BeExpression ─ beToJava (one match; type-dependent choices) → RawProgram (normalized Java, one module per class)
             ─ withDependencyDefinitions(Java)
Python alike; Snap: beToSnap → (SnapScalaModel.Document, SnapStateMetaInformation)
```

## Agreed principles

- **One source of truth per target language.** A composed route `javaWriting: ProgrammingStateBeExpression →
  RawProgram` (likewise Python, Snap) is the only way a `BeExpression` becomes Java text, for whole programs and for
  fragments alike. Nothing else prints `BeExpression`s.
- **Grouped by target, not spread over node classes.** `BeToJava`, `BeToPython`, `BeToSnap`: one immutable converter
  each with one exhaustive `expression match { case BeRepeatNr(…) => … }`. No per-class printing methods
  (`structureInfo.toStringInLanguage`, the printing part of `toJavaStyleLines`); they are removed (W8).
- **Types are decided in the converter.** Choices that need static types, bound call targets or scopes (Java casts vs
  `Integer.parseInt`, text `.equals`, truth values `x != 0` / `!s.isEmpty()`, `(double) a / b`, list item casts,
  `String.valueOf`/`str()` in text `+`, `Main.f(…)`, declarations on first assignment, Python `global` and `ClassVar`)
  are made by the converter, which writes one canonical form and no idioms. The neutral layer stays reading-only.
- **Writers write the normalized form.** Once a reading pattern applied, its result is the canonical version: writers
  write `i = i + 1`, `x = x + y`, `len(xs) - n`, not the idioms, and patterns need no inverters. The one exception is
  form that is no valid text: Java's global code is written as `class Main` (`Main2`, …).
- **The converter emits strings.** It creates no `SourceSpan`s or trees.
- **One module per class.** Java: one `RawProgram.classDefinitions` entry per class, global code as `class Main`
  (`Main2`, …). Python: one entry per class, the rest as the main script. Converter 3 maps modules to `definedClasses`
  keyed by class name (and Python's `mainScript`) without `javaParts`/`pythonParts`.
- **Round trips compare normalized programs.** `normalize(text)` is the reading steps up to the language patterns
  (`javaSyntax → javaGlobalCode → javaPatterns`; Python alike), with spans erased, which also normalizes whitespace.
  A round trip through any languages must give the same normalized program:
  `normalize(raw) == normalize(javaWriting(read(pythonWriting(read(raw)))))`, and writing is a fixpoint
  (`javaWriting ∘ read` is the identity on written text). Normalizing with the reading steps alone, not with
  write ∘ read, keeps reading losses visible. Existing specs that pin printed text may change their expected text only
  where the canonical layout changed.
- **Known normalizations of round trips.** Through Java, `print(a, b)` becomes one joined text (Java's `println` takes one
  value). Through Snap, division reads as IEEE division (`WorkbookMath.divide`) and variables get Snap's types and
  values once; a second pass changes nothing. Snap has no block for printing several values.

## Today (what the steps replace)

- Java/Python text: `ExpressionToJava` / `ExpressionToPython` → `structureInfo.toStringInLanguage` →
  `GenericJavaLikeStringPrinter` (mutable `var` state), `BeExpressionToJavaStr` (437 lines),
  `BeExpressionToPythonString` (236), `PythonEntryPoint`, `JavaSpelling`, the nodes' `toJavaStyleLines`. Layout helpers
  on `BeExpression` that stay: `EntryFunction`, `ModuleLayout`, `StaticClassModule`. Library definitions:
  `KnownDependencies.definitionsFor`.
- Converter 3 prints one text and splits it again with `StructuredProgramConversions.javaParts/pythonParts`.
- Snap: `ExpressionToSnap` → `SnapProjectXml` (572 lines) builds XML text, which `ProgrammingStateSnapScalaModel.of`
  parses again; `SnapCustomBlockMerge`; meta information from `SnapProjectXml.metaInformation`.
- Execution prints Python: `ProgramAnalysis` (through `ProgrammingStateDerivations.pythonSource`) and
  `ProgramForUnitTestExecution.printedPython` (entry function dissolved).
- Fragment printing (single expressions/statements) outside the converters:

  | Caller | Prints |
  | --- | --- |
  | `vm/conversion/binding/ParsedProgramBuilder.scala:340` | a bound value as source text (in the source language) |
  | `vm/editing/BeValueInput.scala:43` | a value as Python |
  | `core/datastructures/vectorShapes/renderer/BeExpressionToFlowchart.scala:58` | flowchart labels as Python |
  | `core/datastructures/vectorShapes/blocks/BeExpressionBlocks.scala:154` | block labels as Python |
  | client `BlockEditor/BlockLibraryPanel.scala:37` | aria labels as Python |
  | client `legacy/.../BlockFeedbackModel.scala:36` | feedback as Python |
  | tests (`PythonParserSpec`, …) | also `JavaScript`, printed by the Java printer |

## Steps

Each step keeps the core suite green; languages switch one at a time (Java, then Python, then Snap), and old printers
are deleted as soon as nothing uses them.

1. **W0 Routes.** In `Pipelines`: `javaWriting(humanLanguage)`, `pythonWriting(humanLanguage)`,
   `snapWriting(humanLanguage)`, and the fragment routes `javaFragment` / `pythonFragment` (a statement or expression
   → text: the converter alone, without module layout, patterns or dependencies).
2. **W1 Converters.** `BeToJava` and `BeToPython` in `pipeline/javacode` and `pipeline/pythoncode`: one match over
   `BeExpression` each, immutable (scope information is passed down, no `var`s), names spelled in the requested human
   language. They take over the behavior of today's printers, written in the normalized form (no `++`, `+=`,
   `xs[-n]`), Java's global code as `class Main`. Shared helpers: `EntryFunction`, `ModuleLayout`, `StaticClassModule`,
   naming and reserved words, `IntrinsicSpellings`.
3. **W2 Bidirectional spellings.** `IntrinsicSpellings` gets the write direction (shared intrinsic → language call);
   where several spellings read to one meaning, one is canonical for writing. It absorbs `JavaSpelling` (reading in
   `JavaToNeutral` uses it too) and `standardTurtleNames`; Turtle and System become intrinsic themes (done).
4. **W3 Normalization and round-trip specs.** `Pipelines.javaNormalized` / `pythonNormalized` (reading steps
   up to the patterns, spans erased); one round-trip spec per language over the existing sample programs, through every
   other language, plus the fixpoint check. Patterns' `inverter`s are removed where nothing uses them.
6. **W5 Snap.** `BeToSnap`: `BeExpression` → `SnapScalaModel.Document` directly (no XML text parsed again), with the
   meta information (variable places and types, function types, header entries), static members as `Main.member`,
   the entry function dissolved into the green flag, unused functions as detached scripts, module blocks; replaces
   `SnapProjectXml`'s writing and `SnapCustomBlockMerge`.
7. **W6 Dependencies.** `withDependencyDefinitions(language)`: `RawProgram → RawProgram`, adding the definitions of the
   required dependencies (Java `Turtle`, `Web`, `WorkbookMath`; Python imports and helpers such as `ieee_divide`);
   replaces `KnownDependencies.definitionsFor` in printing.
8. **W7 Callers.** Converter 3, `ProgrammingStateDerivations` (`toJavaCode`, `toPythonCode`, `toSnapXml`,
   `pythonSource`), `ProgramForUnitTestExecution` (`pythonForExecution(entryDissolved)`) and every fragment caller in
   the table use the routes.
9. **W8 Clean-up.** Delete `GenericJavaLikeStringPrinter`, `BeExpressionToJavaStr`, `BeExpressionToPythonString`,
   `ExpressionToJava/Python/Snap`, `PythonEntryPoint`, `SnapProjectXml` (writing parts), `SnapCustomBlockMerge`,
   `JavaSpelling`, `toStringInLanguage`, and `javaParts`/`pythonParts` where only converter 3 used them. Printing for
   `JavaScript`/`Cpp` is dropped (tests only). `toJavaStyleLines` feeds `BeExpressionTree` segments: delete it only if
   that view is unused. Update `docs/programming-conversions.md`.
10. **W9 Human language.** Snap writes dictionary names in the human language; the client passes the workbook's human
    language to `convertToLanguage` (an editor-branch change, see below).

## Structure (routes and step names)

Every step is a `SyncPipeline` with a literal step id; writing is synchronous and callers run it in a `Future` or
worker like reading. Unrepresentable constructs (e.g. classes in Snap) fail the step with a
`ProgrammingConversionException` as today.

| Step (id) | Type | Content |
| --- | --- | --- |
| `javaWriting(humanLanguage)` (`be-to-java`) | `ProgrammingStateBeExpression → WrittenProgram` | W1, classes by name (`rawProgram` for the modules) |
| `pythonWriting(humanLanguage)` (`be-to-python`) | `ProgrammingStateBeExpression → WrittenProgram` | W1, classes + main script |
| `beToSnap(humanLanguage)` (`be-to-snap`) | `ProgrammingStateBeExpression → (Document, SnapStateMetaInformation)` | W5 |
| `withDependencyDefinitions(language)` (`dependency-definitions`) | `RawProgram → RawProgram` | W6 |

Composite routes (the only ones callers use): `javaWriting`, `pythonWriting`, `snapWriting`, `pythonForExecution`,
`javaFragment`, `pythonFragment`. Test-side: `javaNormalized`, `pythonNormalized`.

## Interfaces shared with the editor branch

- The editor branch uses `SourceParsing` / `JavaSource` / `PythonSource` (reading),
  `ProgrammingStateDerivations.convertToLanguage(language, humanLanguage)` and converter 3.
- **Signature change:** `ProgrammingStateSnapScalaModel.of(program)` gains `humanLanguage` (default `English`), like
  Java's and Python's `of`. Callers with the default keep compiling.
- Client files the writer branch touches: only the two fragment callers (`BlockLibraryPanel`, `BlockFeedbackModel`),
  one line each. Neither branch changes the other's packages otherwise; `DESIGN.md` and the docs are merged by hand.

## Decisions

- **A. Types on the write side:** made by the per-language converter from `BeExpression`; the neutral layer is not
  used for writing (it would have to carry types and call kinds again).
- **B. Normalized form:** writers write the form the reading patterns produce; round trips compare normalized
  programs (reading steps up to the patterns, spans erased), so patterns need no inverses.
- **C. Formatting:** writing is canonical (no source layout kept); comments survive.
- **D. Grouping:** one converter per target with one exhaustive match, no per-node printing methods.
- **Persisted data** is unaffected: state formats do not change.
