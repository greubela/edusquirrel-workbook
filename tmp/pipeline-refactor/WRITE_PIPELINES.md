# Write pipelines: implementation steps

Status: in progress on `pipeline-writers` (PR into `andre-dev`). The reading pipeline is
`text → language tree → neutral → (patterns) → binder → BeExpression` (`ControllerPipelines`). Writing starts from
`BeExpression`, which alone knows types, bound call targets and scopes, writes canonical text, and then applies the
inverses of the reading patterns on the language's own syntax tree.

```
BeExpression ─ beToJava (one match; type-dependent choices) → canonical Java text
             ─ javaSyntax (the reading step, cached)
             ─ inverse patterns on the Java tree (MoveMainMethodsToGlobalCode.inverter, ++, +=, …)
             ─ javaPrinting → RawProgram (one module per class) ─ withDependencyDefinitions(Java)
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
- **Syntactic idioms are pattern inverters.** Everything a reading pattern turns into a shared form without types
  (`i++`, `x += y`, `xs[-n]`, `class Main`, `print(…, file=sys.stderr)`) is written by that pattern's `inverter`,
  applied to the tree read from the canonical text. Each pair is tested: `inverter ∘ pattern = id` on the pattern's
  domain and vice versa.
- **The converter emits strings.** It creates no `SourceSpan`s or trees; trees come from reading its text again.
- **Tree printing keeps untouched text.** `JavaPrinter`/`PythonPrinter` print a tree after the inverse patterns: a node
  the patterns did not replace keeps its source text (its span); replaced nodes are printed canonically.
- **One module per class.** Java: one `RawProgram.classDefinitions` entry per class, global code as `class Main`
  (`Main2`, …). Python: one entry per class, the rest as the main script. Converter 3 maps modules to `definedClasses`
  keyed by class name (and Python's `mainScript`) without `javaParts`/`pythonParts`.
- **Round trips are the gate.** Per language: `xWriting andThen xToNeutral andThen xFromNeutral` is the identity on
  `ProgrammingStateBeExpression` (up to documented normalizations), and writing is a fixpoint. Existing specs that pin
  printed text may change their expected text only where the canonical layout changed.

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
  | `vm/conversion/parsed/ParsedProgramBuilder.scala:340` | a bound value as source text (in the source language) |
  | `vm/editing/BeValueInput.scala:43` | a value as Python |
  | `core/datastructures/vectorShapes/renderer/BeExpressionToFlowchart.scala:58` | flowchart labels as Python |
  | `core/datastructures/vectorShapes/blocks/BeExpressionBlocks.scala:154` | block labels as Python |
  | `vm/structure/PythonUmlDiagram.scala:37` | `standardTurtleNames` for method names |
  | client `BlockEditor/BlockLibraryPanel.scala:37` | aria labels as Python |
  | client `legacy/.../BlockFeedbackModel.scala:36` | feedback as Python |
  | tests (`PythonParserSpec`, …) | also `JavaScript`, printed by the Java printer |

## Steps

Each step keeps the core suite green; languages switch one at a time (Java, then Python, then Snap), and old printers
are deleted as soon as nothing uses them.

1. **W0 Routes.** In `ControllerPipelines`: `javaWriting(humanLanguage)`, `pythonWriting(humanLanguage)`,
   `snapWriting(humanLanguage)`, and the fragment routes `javaFragment` / `pythonFragment` (a statement or expression
   → text: the converter alone, without module layout, patterns or dependencies).
2. **W1 Converters.** `BeToJava` and `BeToPython` in `pipeline/javacode` and `pipeline/pythoncode`: one match over
   `BeExpression` each, immutable (scope information is passed down, no `var`s), names spelled in the requested human
   language. They take over the behavior of today's printers, written in canonical form (no `++`, `+=`, `xs[-n]`; Java
   global code loose, not yet in `class Main`). Shared helpers: `EntryFunction`, `ModuleLayout`, `StaticClassModule`,
   naming and reserved words, `IntrinsicSpellings`.
3. **W2 Bidirectional spellings.** `IntrinsicSpellings` gets the write direction (shared intrinsic → language call);
   where several spellings read to one meaning, one is canonical for writing. It absorbs `JavaSpelling` (reading in
   `JavaToNeutral` uses it too) and `standardTurtleNames`; Turtle and System become intrinsic themes (spelling side).
4. **W3 Inverse patterns.** Fill the `inverter`s of the language patterns that have syntactic inverses:
   `MoveMainMethodsToGlobalCode` (exists), `ExpandIncrements`, `ExpandCompoundAssignments`, and Python's
   `PythonSourcePatterns` (negative indices, compound assignments, `print_to_err`). `TextComparisonsToOperators` has no
   syntactic inverse (needs types): the converter writes `.equals`.
5. **W4 Tree printers.** `JavaPrinter` and `PythonPrinter`: a tree back to module texts, untouched nodes by their span's
   text, replaced nodes canonically; Python's indentation and line endings canonical here.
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
| `beToJava(humanLanguage)` (`be-to-java`) | `ProgrammingStateBeExpression → String` | W1, canonical Java |
| `javaSyntax` (`java-syntax`, existing) | `String → JavaRead` | reading step, cached |
| `javaWritePatterns` | `JavaRead → JavaRead` | W3 inverters, in reverse reading order |
| `javaPrinting` (`java-print`) | `JavaRead → RawProgram` | W4, one module per class |
| `beToPython` / `pythonSyntax` / `pythonWritePatterns` / `pythonPrinting` | alike | classes + main script |
| `beToSnap(humanLanguage)` (`be-to-snap`) | `ProgrammingStateBeExpression → (Document, SnapStateMetaInformation)` | W5 |
| `withDependencyDefinitions(language)` (`dependency-definitions`) | `RawProgram → RawProgram` | W6 |

Composite routes (the only ones callers use): `javaWriting`, `pythonWriting`, `snapWriting`, `pythonForExecution`,
`javaFragment`, `pythonFragment`.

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
- **B. Idioms:** syntactic idioms are the inverters of the reading patterns, applied to the re-read language tree.
- **C. Formatting:** writing is canonical (no source layout kept); comments survive.
- **D. Grouping:** one converter per target with one exhaustive match, no per-node printing methods.
- **Persisted data** is unaffected: state formats do not change.
