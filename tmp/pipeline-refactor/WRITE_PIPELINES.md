# Write pipelines: implementation steps

Status: plan, not started. The reading pipeline is `text → language tree → neutral → (patterns) → binder → BeExpression`
(`ControllerPipelines`). Writing is its mirror image, built from the same layers, with one implementation per atomic
step and each read step's inverse next to it.

```
BeExpression → (W1 raise) → NeutralProgram → (W2 inverse patterns) → (W3 language) → language tree → (W4 print) → RawProgram
                                                                                     ↘ (W5) Snap document + meta information
```

## Today (what the steps replace)

- Java/Python text: `ExpressionToJava` / `ExpressionToPython` → `BeExpression.structureInfo.toStringInLanguage` →
  `GenericJavaLikeStringPrinter` (mutable `var` state), `BeExpressionToJavaStr` (437 lines), `BeExpressionToPythonString`
  (236), plus `EntryFunction`, `ModuleLayout`, `StaticClassModule`, `PythonEntryPoint`, `JavaSpelling.spell` and the
  nodes' own `toJavaStyleLines`. Library definitions: `KnownDependencies.definitionsFor`.
- Converter 3 prints one text and splits it again with `StructuredProgramConversions.javaParts/pythonParts` (re-lexing
  printed text).
- Snap: `ExpressionToSnap` → `SnapProjectXml` (572 lines) builds XML text, which `ProgrammingStateSnapScalaModel.of`
  parses again; `SnapCustomBlockMerge`; meta information from `SnapProjectXml.metaInformation`.
- Execution prints Python too: `ProgramAnalysis` (run button) and `ProgramForUnitTestExecution` (entry dissolved).

## Steps

Each step keeps the core suite green; languages switch one at a time (Java, then Python, then Snap), old printers are
deleted as soon as their language writes through the pipeline.

1. **W0 Routes.** `ControllerPipelines.javaWriting(humanLanguage)`, `pythonWriting(humanLanguage)`,
   `snapWriting(humanLanguage)`: `BeExpression → RawProgram` (Snap: document + `SnapStateMetaInformation`), each a
   composition of the steps below; converter 3 (`ProgrammingStateJavaStructured.of`, …) and the execution printers use
   them.
2. **W1 Raise (`BeToNeutral`).** The binder's inverse, one implementation for all languages: definitions → `FunctionDef`
   / `ClassDef` / `Declare`, calls → `Call` with shared names (intrinsics, library functions), operators →
   `NeutralOperator`, types → `NeutralType`, lists, placeholders (`Unsupported`/`Unparsable` with their origin), the
   entry function and unused scripts kept recognizable. Names are spelled here in the requested human language
   (dictionary names, `BeEntityName.getNameIn`), in parts form; each language applies its naming style later.
   Type-dependent choices that printers make today from static types (Java `(int) x` vs `Integer.parseInt(x)`, text
   `equals`, truth values `x != 0`) need the bound types: see decision A.
3. **W2 Inverse patterns.** Each reading pattern gets its writer: `WriteIntrinsicCalls(language)` (inverse of
   `ReadIntrinsicCalls`, from the same `IntrinsicSpellings` table, which then becomes bidirectional and absorbs
   `JavaSpelling`), dictionary names already spelled by W1 (inverse of `UnifyNames`), counting loops left to each
   language (they have no single while form). Round-trip tests per pair: read ∘ write is the identity on the pattern's
   domain.
4. **W3 Language trees.** `NeutralToJava`: neutral → `JavaCompilationUnit`s, global code through
   `MoveMainMethodsToGlobalCode.inverter` (`class Main`, `Main2`, …), Java-only forms (copied loop counters, casts,
   `WorkbookMath`, division forms) as Java patterns' inverses. `NeutralToPython`: neutral → Python tree (needs decision
   B), `global` declarations, `def main()` + `main()`, `ClassVar` statics.
5. **W4 Printing.** One pretty-printer per language tree: `JavaPrinter` (one module per class, so the output is the
   state's `RawProgram` and `javaParts` re-lexing goes away), `PythonPrinter` (classes + main script; indentation and
   line endings normalized here, the Python normalization noted in the design). Layout rules of `ModuleLayout`
   (classes, then fields, then functions) move into the language step. Comments are printed as nodes.
6. **W5 Snap writing.** `NeutralToSnap`: neutral → `SnapScalaModel.Document` directly (no XML text parsed again), with
   the meta information computed from the neutral program (variable places and types, function types, header
   entries), static members as `Main.member` variables/blocks, the entry function dissolved into the green flag
   (`EntryFunction.lowered`), unused functions as detached scripts, module blocks. Dictionary names spelled in the
   human language (TODO item).
7. **W6 Dependencies.** `WithDependencyDefinitions(language)`: adds the definitions of the dependencies the program
   requires to the `RawProgram` (Java classes `Turtle`, `Web`, `WorkbookMath`; Python imports and helpers): the inverse
   of reading verbatim library classes as dependencies.
8. **W7 Converter 3 and execution.** `ProgrammingStateXxx.of(program, humanLanguage)` take the route's `RawProgram`
   and meta information; `ProgramAnalysis` and `ProgramForUnitTestExecution` print through `pythonWriting` (the unit
   test variant with the entry function dissolved as a step option).
9. **W8 Clean-up.** Delete `GenericJavaLikeStringPrinter`, `BeExpressionToJavaStr`, `BeExpressionToPythonString`,
   `ExpressionToJava/Python/Snap`, `SnapProjectXml` (writing parts), `StructuredProgramConversions.javaParts/pythonParts`
   in converter 3, and the printing parts of `BeExpressionStructureInfo` (`toJavaStyleLines`) where nothing else uses
   them; update `docs/programming-conversions.md`.
10. **W9 Client TODOs.** The client passes the workbook's human language; Snap prints dictionary names in it.

## Structure (routes and step names)

Writing mirrors reading in `ControllerPipelines`. Reading names stay (`javaToNeutral`, `javaFromNeutral`, …); writing steps
start from the shared side. Every step is a `SyncPipeline` with a literal step id; writing is synchronous and callers
run it in a `Future` or worker like reading.

```
                                  shared (one implementation)                         per language
ProgrammingStateBeExpression ─ beToNeutral(humanLanguage) ─ neutralWriting(language) ─┬ java:   neutralToJava ─ javaWritePatterns ─ javaMainClasses ─ javaPrinting ─┐
                                                                                      ├ python: neutralToPython ─ pythonWritePatterns ─ pythonPrinting ─────────────┤─ withDependencyDefinitions(language) ─ RawProgram
                                                                                      └ snap:   neutralToSnap ──────────────────────── (Document, SnapStateMetaInformation)
```

| Step (id) | Type | Content |
| --- | --- | --- |
| `beToNeutral(humanLanguage)` (`be-to-neutral`) | `ProgrammingStateBeExpression → NeutralProgram` | W1 `BeToNeutral`; names in the human language; explicit neutral forms for type-dependent choices (decision A) |
| `neutralWriting(language)` | `NeutralProgram → NeutralProgram` | W2: `pattern(WriteIntrinsicCalls(language))` (`write-intrinsic-calls`), from the themed `IntrinsicSpellings` |
| `neutralToJava` (`java-from-neutral-tree`) | `NeutralProgram → JavaWrite` | W3 `NeutralToJava`: `Program[JavaCompilationUnit]` with global code still global |
| `javaWritePatterns` | `JavaWrite → JavaWrite` | inverses of `javaPatterns`, in reverse order (`i = i + 1` → `i++`, `x = x + y` → `x += y`) |
| `javaMainClasses` (`java-main-classes`) | `JavaWrite → JavaWrite` | `MoveMainMethodsToGlobalCode.inverter`: `class Main`, `Main2`, … |
| `javaPrinting` (`java-print`) | `JavaWrite → RawProgram` | W4 `JavaPrinter`, one module per class |
| `neutralToPython` / `pythonWritePatterns` / `pythonPrinting` | `NeutralProgram → PythonWrite → … → RawProgram` | W3/W4 on the `pythoncode` tree; patterns: `len(xs) - n` → `xs[-n]`, `x = x + y` → `x += y`, `print_to_err` → `file=sys.stderr`; `PythonPrinter` normalizes layout |
| `neutralToSnap` (`snap-from-neutral-tree`) | `NeutralProgram → (SnapScalaModel.Document, SnapStateMetaInformation)` | W5, no XML text read again |
| `withDependencyDefinitions(language)` | `RawProgram → RawProgram` | W6 library classes, imports, helpers (`ieee_divide`) |

Composite routes (the only ones callers use):

- `javaWriting(humanLanguage)`, `pythonWriting(humanLanguage)`: `ProgrammingStateBeExpression → RawProgram`;
  `snapWriting(humanLanguage)`: `→ (Document, SnapStateMetaInformation)`.
- `pythonForExecution(entryDissolved: Boolean)`: `pythonWriting` with the entry function dissolved, for `ProgramAnalysis`
  and `ProgramForUnitTestExecution`.
- Callers: converter 3 (`ProgrammingStateJavaStructured.of`, `…PythonStructured.of`, `…SnapScalaModel.of`) and, through
  it, `ProgrammingStateDerivations.convertToLanguage`.

Round trip per language, tested in one spec per language: `xWriting andThen xToNeutral andThen xFromNeutral` is the
identity on `ProgrammingStateBeExpression` (up to the documented normalizations).

### Splitting the work across two branches

- **Writer branch:** `vm/pipeline` (new steps), `vm/conversion` printers (deleted at W8), converter 3, execution.
- **Editor branch:** client editors and the editor commit behavior of the design. It uses only the stable interfaces
  `SourceParsing` / `JavaSource` / `PythonSource` (reading), `ProgrammingStateDerivations.convertToLanguage(language,
  humanLanguage)` and `ProgrammingState…of(program, humanLanguage)` (writing), whose signatures do not change on the
  writer branch. Neither branch changes the other's packages; `DESIGN.md` and the docs are merged by hand.

## Decisions

- **A. Types on the write side:** W1 resolves type-dependent choices into explicit neutral forms (conversions/casts,
  text comparison, truth values), so the neutral layer stays untyped and later steps need no types.
- **B. Python syntax tree:** a new sealed `pipeline/pythoncode` tree with spans, used for reading and writing; Python's
  reading is ported to it (grammar and lowering, like Java's), replacing `PyAST` and `PythonAstParserSimple`.
- **C. Formatting:** printing is canonical; layout details are left to a normalizer (no source layout is kept);
  comments survive as nodes.
