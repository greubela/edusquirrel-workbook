# Write pipelines: implementation steps

Status: plan agreed, not started. Branch: `pipeline-writers` (PR into `andre-dev`). The reading pipeline is
`text → language tree → neutral → (patterns) → binder → BeExpression` (`ControllerPipelines`). Writing goes back through
the neutral layer, but emits text directly: no language syntax trees are built on the write side.

```
BeExpression → (W1 beToNeutral, shared) → NeutralProgram → (W2 neutral write patterns) → (W3 per-language writer) → RawProgram
                                                                                         ↘ (W5) Snap document + meta information
```

## Agreed principles

- **One source of truth per target language.** A composed route `javaWriting: ProgrammingStateBeExpression →
  RawProgram` (likewise Python, Snap) is the only way a `BeExpression` becomes Java text, for whole programs and for
  fragments alike. Nothing else prints `BeExpression`s.
- **Writing is grouped by target, not spread over node classes.** `BeToNeutral` is one converter with one exhaustive
  `expression match { case BeRepeatNr(…) => … }`; each language writer (`NeutralToJavaText`, `NeutralToPythonText`,
  `NeutralToSnap`) is one converter matching the sealed neutral tree. No per-class printing methods
  (`structureInfo.toStringInLanguage`, the printing part of `toJavaStyleLines`); they are removed (W8).
- **Writers emit strings.** No `SourceSpan`s or `ParsedAstElement`s are created when writing. Whoever needs a tree reads
  the written `RawProgram` again through the (cached) reading steps.
- **One module per class.** Java: one `RawProgram.classDefinitions` entry per class, global code as `class Main`
  (`Main2`, …). Python: one entry per class, the rest as the main script. Converter 3 maps modules to
  `definedClasses` keyed by class name (and Python's `mainScript`) without re-lexing (`javaParts`/`pythonParts` go away
  from converter 3).
- **Round trips are the gate.** Per language: `xWriting andThen xToNeutral andThen xFromNeutral` is the identity on
  `ProgrammingStateBeExpression` (up to documented normalizations), and writing is a fixpoint (write ∘ read ∘ write =
  write). Existing specs that pin printed text may change their expected text only where the canonical layout changed.

## Today (what the steps replace)

- Java/Python text: `ExpressionToJava` / `ExpressionToPython` → `structureInfo.toStringInLanguage` →
  `GenericJavaLikeStringPrinter` (mutable `var` state), `BeExpressionToJavaStr` (437 lines),
  `BeExpressionToPythonString` (236), plus `EntryFunction`, `ModuleLayout`, `StaticClassModule`, `PythonEntryPoint`,
  `JavaSpelling` and the nodes' `toJavaStyleLines`. Library definitions: `KnownDependencies.definitionsFor`.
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
   → text, the same steps without module layout and dependencies).
2. **W1 `BeToNeutral`.** The binder's inverse, one implementation for all languages, one match over `BeExpression`:
   definitions → `FunctionDef` / `ClassDef` / `Declare`, calls → `Call` with shared names, operators →
   `NeutralOperator`, types → `NeutralType`, lists, placeholders (`Unsupported`/`Unparsable` with their source text),
   the entry function and unused scripts kept recognizable. Names are spelled in the requested human language
   (dictionary names, `BeEntityName.getNameIn`), in parts form; each writer applies its naming style. Type-dependent
   choices (Java `(int) x` vs `Integer.parseInt(x)`, text `equals`, truth values `x != 0`) are resolved here into
   explicit neutral forms (decision A); the neutral layer gains the nodes these need.
3. **W2 Neutral write patterns.** Shared, on `NeutralProgram`, inverses of the reading patterns as `SameTypePattern`s
   filling the `inverter` slots: `WriteIntrinsicCalls(language)` (inverse of `ReadIntrinsicCalls`, from the same
   `IntrinsicSpellings` table, made bidirectional) and counting loops (`For` stays; each writer chooses its form).
   `UnifyNames` needs no inverse (W1 spells names). Round-trip test per pattern pair.
4. **W3 Language writers.** `NeutralToJavaText(program) → RawProgram` and `NeutralToPythonText`: one match over the
   sealed neutral tree each, emitting indented lines. Language-specific idioms that reading turns into shared forms are
   written here, as documented inverses of the reading patterns (`x = x + y` → `x += y`, `i = i + 1` → `i++`,
   `len(xs) - n` → `xs[-n]`, `For` → `for (int i …)` / `range(…)`, text `==` → `.equals`, `print_to_err` →
   `file=sys.stderr`); Java global code becomes `class Main` (`MoveMainMethodsToGlobalCode`'s inverter defines the
   shape; the writer emits it as text), Python gets `global` declarations, `def main()` + `main()` and `ClassVar`
   statics. Layout rules of `ModuleLayout` (classes, fields, functions) move here. Comments are written as lines.
   Python's line endings and indentation are canonical here (decision C).
5. **W5 Snap writer.** `NeutralToSnap`: neutral → `SnapScalaModel.Document` directly (no XML text parsed again), with
   the meta information computed from the program (variable places and types, function types, header entries), static
   members as `Main.member` variables/blocks, the entry function dissolved into the green flag, unused functions as
   detached scripts, module blocks; replaces `SnapProjectXml`'s writing and `SnapCustomBlockMerge`.
   `SnapProjectXml.empty`/`mini` become the written empty program (or stay as constant documents if smaller).
6. **W6 Dependencies.** `withDependencyDefinitions(language)`: `RawProgram → RawProgram`, adding the definitions of the
   required dependencies (Java `Turtle`, `Web`, `WorkbookMath`; Python imports and helpers such as `ieee_divide`), the
   inverse of reading verbatim library classes as dependencies; replaces `KnownDependencies.definitionsFor` in printing.
7. **W7 Callers.** Converter 3 (`ProgrammingStateJavaStructured.of`, `…PythonStructured.of`, `…SnapScalaModel.of`)
   take the route's `RawProgram`/document; `ProgrammingStateDerivations` (`toJavaCode`, `toPythonCode`, `toSnapXml`,
   `pythonSource`) and `ProgramForUnitTestExecution` use the routes (entry function dissolved as a step option,
   `pythonForExecution(entryDissolved)`); every fragment caller in the table uses the fragment routes.
   `ParsedProgramBuilder`'s source text for unsupported values should come from the reading side (the span's text)
   rather than printing, if available.
8. **W8 Clean-up.** Delete `GenericJavaLikeStringPrinter`, `BeExpressionToJavaStr`, `BeExpressionToPythonString`,
   `ExpressionToJava/Python/Snap`, `SnapProjectXml` (writing parts), `SnapCustomBlockMerge`, `EntryFunction`,
   `ModuleLayout`, `StaticClassModule`, `toStringInLanguage`, and `javaParts`/`pythonParts` where only converter 3 used
   them. `JavaSpelling` moves into `IntrinsicSpellings` (reading in `JavaToNeutral` uses it too). Printing for
   `JavaScript`/`Cpp` is dropped (tests only). `toJavaStyleLines` feeds `BeExpressionTree` segments: delete it only if
   that view is unused, otherwise leave it out of scope. Update `docs/programming-conversions.md`.
9. **W9 Human language.** Snap writes dictionary names in the human language; the client passes the workbook's human
   language to `convertToLanguage` (an editor-branch change, see below).

## Structure (routes and step names)

Every step is a `SyncPipeline` with a literal step id; writing is synchronous and callers run it in a `Future` or
worker like reading. Unrepresentable constructs (e.g. classes in Snap) fail the step with a `ProgrammingConversionException`
as today; placeholders succeed with warnings.

```
                                  shared (one implementation each)                       per language
ProgrammingStateBeExpression ─ beToNeutral(humanLanguage) ─ neutralWriting(language) ─┬ java:   javaText ───┐
                                                                                      ├ python: pythonText ─┴─ withDependencyDefinitions(language) ─ RawProgram
                                                                                      └ snap:   neutralToSnap ─ (Document, SnapStateMetaInformation)
```

| Step (id) | Type | Content |
| --- | --- | --- |
| `beToNeutral(humanLanguage)` (`be-to-neutral`) | `ProgrammingStateBeExpression → NeutralProgram` | W1 |
| `neutralWriting(language)` (`write-intrinsic-calls`, …) | `NeutralProgram → NeutralProgram` | W2 |
| `javaText` (`java-write`) | `NeutralProgram → RawProgram` | W3 `NeutralToJavaText`, one module per class |
| `pythonText` (`python-write`) | `NeutralProgram → RawProgram` | W3 `NeutralToPythonText`, classes + main script |
| `neutralToSnap` (`snap-write`) | `NeutralProgram → (SnapScalaModel.Document, SnapStateMetaInformation)` | W5 |
| `withDependencyDefinitions(language)` (`dependency-definitions`) | `RawProgram → RawProgram` | W6 |

Composite routes (the only ones callers use): `javaWriting`, `pythonWriting`, `snapWriting`, `pythonForExecution`,
`javaFragment`, `pythonFragment`. Fragment routes take a `BeExpression` (no program, no dependencies) and return text.

## Interfaces shared with the editor branch

- The editor branch uses `SourceParsing` / `JavaSource` / `PythonSource` (reading),
  `ProgrammingStateDerivations.convertToLanguage(language, humanLanguage)` and converter 3.
- **Signature change:** `ProgrammingStateSnapScalaModel.of(program)` gains `humanLanguage` (default `English`), like
  Java's and Python's `of`. Callers with the default keep compiling.
- Client files the writer branch touches: only the two fragment callers (`BlockLibraryPanel`, `BlockFeedbackModel`),
  one line each. Neither branch changes the other's packages otherwise; `DESIGN.md` and the docs are merged by hand.

## Additional work the writers need

- **Turtle and System intrinsic themes** (from the design's TODOs), at least on the spelling side: the writers spell
  turtle commands and printing from the table instead of `standardTurtleNames` / printer constants. Moving the
  binder's by-name resolution onto them is a reading change and optional here.
- **Bidirectional `IntrinsicSpellings`:** each spelling gets a writer (neutral call → language call); where several
  spellings read to one meaning, one is marked canonical for writing.
- **Neutral nodes for decision A** (conversions/casts, text comparison, truth values) and anything W1 finds the neutral
  layer cannot hold yet; reading must keep producing the same `BeExpression`s.
- **Persisted data** is unaffected: state formats do not change.
- **Sets and dictionaries** (added on `andre-dev` after this plan; the old printers have them in the separate
  `setOrDictOperation` of `BeExpressionToJavaStr` and `BeExpressionToPythonString`, plus `ListContains` in their
  `listOperation`, the Java `setImports`/`mapImports` and the Python `forOperand` override). W1 maps the intrinsics
  `SetOf`, `DictOf` to `NeutralExpression.SetOf`/`DictOf` (with `SetType`/`DictType` as `NeutralType.SetOf`/`DictOf`),
  membership (`ListContains`, `SetContains`, `DictContainsKey`) to `CollectionOperation(Contains, …)`, `DictGet`/`DictPut`
  to `Index`/`AssignIndex`, and the other methods (`SetAdd`, `SetRemove`, `SetSize`, `DictGetOrDefault`, `DictRemove`,
  `DictSize`, `DictKeys`, `DictValues`) to method calls spelled from `SetIntrinsics`/`DictIntrinsics` (canonical
  spellings to mark there). W3 writes exactly the canonical forms of the table in
  [programming conversions](../../docs/programming-conversions.md#sets-and-dictionaries): Python `{a, b}` / `set()`,
  `s.discard(x)`, `x in s` (parenthesized as an operand, `not (x in s)`), `len(…)`, `{k: v}`, `d[k]`, `d.get(k, v)`,
  `d[k] = v`, `d.pop(k, None)`, `list(d.keys())`, `list(d.values())`; Java `new HashSet<>()` /
  `new HashSet<>(List.of(…))` (not `Set.of`, which rejects duplicates), `new HashMap<>()` /
  `new HashMap<>(Map.of(k, v, …))`, more than ten entries `new HashMap<>(Map.ofEntries(Map.entry(k, v), …))`, the methods
  `add`/`remove`/`contains`/`size`/`get`/`getOrDefault`/`put`/`containsKey`, `new ArrayList<>(d.keySet())` and
  `new ArrayList<>(d.values())`, boxed casts of items, keys and values like list items, and the `java.util` imports
  (`HashSet`, `List`, `Set`, `HashMap`, `Map`; `ArrayList` for keys and values). W5 (Snap) keeps refusing them
  (`SnapExpressionSupport.validateSubset`). `SetDictConversionSpec` and `SetDictExecutionSpec` pin the printed forms.

## Decisions

- **A. Types on the write side:** W1 resolves type-dependent choices into explicit neutral forms, so the neutral layer
  stays untyped and the writers need no types.
- **B. No syntax trees when writing:** writers emit text; trees come from reading the text again. (The `pythoncode`
  tree serves reading only.)
- **C. Formatting:** writing is canonical (no source layout kept); comments survive as nodes.
- **D. Grouping:** one converter per direction and target with one exhaustive match, no per-node printing methods.
