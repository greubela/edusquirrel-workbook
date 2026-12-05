# Programming conversions

Storage before parsing (files, archives, downloads, imports) is [Layer 0](programming-project-formats.md); Snap's meta
information, static members and visibility are in [state meta information](programming-state-meta-information.md). The
[pipeline overview](programming-pipeline-overview.html) (open it in a browser) shows every step by layer and language
and how the pipelines build on each other; `PipelineOverviewSpec` keeps its catalogue in line with the code.

## Hard rule: three converters, one implementation each

1. **Raw → state**: `ProgrammingStateConverter.readState(text, language, dependencies)` returns a `PipelineResult`:
   Java and Python through the language's parse step, Snap XML as the step `snap-state` (`SnapFrontend.readXml`).
   `ProgrammingState.fromRaw` delegates to it and throws its failure (fixed texts such as templates); nothing else
   turns text into a state. The internal representation keeps the text as typed (trimmed; Python's block headers
   without a body get `pass`; blank text is the empty program) as the one module of its `RawProgram`
   (`ProgrammingStateTextBased.single`, on `RawProgram.single`).
2. **State → `ProgrammingStateBeExpression`**: `ProgrammingStateConverter.toBeExpression(state)` (a Snap state guided
   by its meta information). A text-based state is read by `read` from the cached Parsed layer, a Snap state by
   `readSnap`; both routes end in one composition (`Pipelines.bound`: the shared patterns per part, then the binding
   step `bind`), which binds a program part by part
   (`ParsedProgramBuilder.bindParts`), each language arranging its own part (`JavaToExpression.arranged`: methods
   before the first field whose initializer calls one; `PythonToExpression.arranged`: an empty entry function dropped).
3. **`ProgrammingStateBeExpression` → state**: `ProgrammingStateTextBased.of(program, language)` and
   `ProgrammingStateSnapStructured.of` write the program, their [writing patterns](#writing-patterns) first (Snap also
   records its meta information). The internal representation's text goes through the parse step ([GOALS.md](../tmp/pipeline-refactor/GOALS.md) D2);
   other printed text is never read back.

```
raw text → (1) → language state → (2) → BeExpression → (3) → language state
```

There are no language-to-language converters: every conversion and every run in another language goes through
`BeExpression`, the single source of truth. Behavior is the same whatever the source language, what `BeExpression`
cannot represent is unsupported, and everything a `ProgrammingStateBeExpression` holds survives every round trip unless
a writing pattern changes it with a warning; any other loss is a parser or writer bug (`CrossLanguageRoundTripSpec`,
`CorpusRoundTripSpec`).

States carry their `availableDependencies` (persisted by registry name, a custom definition in full); edits (a module's
`withText`, `withOwners`, `withClasses`, `mergeInto`, Snap's `withModel`, `updateDependencies`) and all three converters keep them, and views read them from the state instead of
re-analysing code.

### States and what converts to them

A `ProgrammingState` is `ProgrammingStateTextBased` (ordered Java/Python source modules, languages may mix),
`ProgrammingStateSnapStructured`, `ProgrammingStateBeExpression` or `PseudoProgrammingState`
([state model](../tmp/pipeline-refactor/STATE_MODEL.md)). What is no state yet is a `ConvertibleToProgrammingState`:
raw text (`TextBasedProgramModule`, `RawProgram`), an answer of the deployed GdP version (`GdpDeployedData.DeployedAnswer`)
or a code component editor's state with drafts (`CodeComponentEditorState`). It becomes a state only through
`ProgrammingStateConverter.convert(convertible, language, dependencies)` (`ConvertibleReading.converting`, cached):
one step per kind (`convertible-raw-text`, `convertible-gdp-deployed` with a notice, `convertible-editor-commit`: the
drafts committed as a forced commit, rewrites reported, drafts that cannot commit dropped as a loss), then converters 2
and 3 for another language, then `convertible-dependencies`. Raw text converts by `SourceKind`:

| Raw text | State |
| --- | --- |
| one `.java`, `.py` or Snap `.xml` module (any encoding) | converter 1 (`readState`) |
| one `.evacode` module | the state its JSON serializes, with the given libraries; beside other modules it fails |
| Java (`.java`, `.jsh`) and Python modules, several of a language too | text-based, each module read by `readState` under its id (a library's verbatim Java classes become that library, a module of only such classes and blank modules are left out); the texts stay the state |
| Snap beside other modules | the shared tree (`Pipelines.rawToBe` after the same module reading), with a notice |

Its `ConvertedState` holds the state and the dependencies
the conversion yields: `added` (e.g. a verbatim `Turtle` class), `missing` (known libraries called without depending on
them) and `unknown`. Both routes below (`ModuleConversion`) place the one module the target's writer wrote.
`convertModule(state, module, language)` converts one module of a text-based state alone and
writes it under the same path with the target's extension (step `module-language`); the other modules stay.
`mergeModules(state, language)` writes all modules (of one or several languages) as one Java or Python module, for a
view of the whole program as one text (step `modules-merge`): they are read as one program (converter 2; modules of
definitions only first, as imported modules, the others in program order, so the result runs as before) and written
once by the target's writer (converter 3), under the path of the language's first module (else the first module's, with
the target's extension); a notice names the merge. A class, or a function of the same number of parameters, that
several modules define refuses the merge with the names and modules: nothing is dropped or renamed.

A `PseudoProgrammingState(convertible, hash)` holds a convertible unconverted, identified by `hash` (its reference):
deployed GdP answers (that version's fingerprint) and, as a TEMPORARY answer only, an editor's state with drafts left
after a forced commit (the key of its JSON). `pseudo.converted` is its conversion; readers (graders, runs, analyses)
use `ProgrammingState.readable`, which reads it without writing it; `ProgrammingState.settled` converts an editor
state when the latest answer is committed. A deployed answer converts only on the student's request (Eva's dialog,
a save). Tests: `ConvertibleReadingSpec`.

### Text is the state

A Java or Python state's text is its central source of truth ([GOALS.md](../tmp/pipeline-refactor/GOALS.md) D9): saved,
downloaded and loaded again, the text is all that remains. Internal forms are fine where they save computing time or ease
serialization (the cached Parsed layer, `RawProgram`), but they derive from the text, stay as close as possible to the
language as written and hold nothing the text does not show; there is no meta information beside the text. What a
language cannot show, its writer changes explicitly and reports ([writing patterns](#writing-patterns)); the change
stays, also on the way back. Snap is the one exception: it lacks too many concepts (types, variable places,
visibility) to lose them all, so its state keeps `SnapStateMetaInformation` in the project's scene header
([state meta information](programming-state-meta-information.md)).

`convertToLanguage(state, language)` (`StateConversion.converting`: the state itself in its own language, otherwise
`StateConversion.rewritten`, the reading, then the target's writing step) is cached per state and language. Java and
Python are written as one module by `WritingSteps.module` (`writtenModule`, `ProgrammingStateTextBased.of`). `toBeExpression(state)` has no cache of its own: readings are kept per `RawProgram`
(`Pipelines.rawToBe`) and per Snap document and meta information (`Pipelines.snapDocumentToBe`). States hash their
tree or program once (lazy `hashCode`). The state's `toBeExpression`, `toJavaState`, … and `toJavaCode`,
`toPythonCode`, `toSnapXml` are these results, throwing a failure.

| Responsibility | Location under `vm` |
| --- | --- |
| Editing API on top of the converter (never frontends or trees): shared tree (`tree`: `BeNodePath`, `BeProgramEditing`, `BeProgramStructure`, `BeFreeScripts`, `BeValueInput`, `BeBlockLibrary`), program text (`text`: `ProgramOwners`, `JavaMethodEditing`, `PythonMethodEditing`, `ProgramEntryPoint`), commits (`commits`: `ProgramCommits`, `DraftParts`, `CommitSize`, `SourceDiff`, `UncommittedChanges`) | `editing` |
| Public API `ProgrammingStateConverter`: Layer 0 (`readProject`, `readText`, `writeProject`, `toRaw`, `toBytes`), reading (`parse`, `readState`, `read`, `toBeExpression`, `calledLibraries`, `definitionPaths`, `conversionAnalysis`, `readingPatterns`), `convertToLanguage`, writing (`fragment`, `writtenModule`, `toSnapDocument`, `writingPatterns`), Snap (`snapDocument`, `readSnap`), views (`source`, `umlDiagram`, `libraryUmlDiagram`, `unknownUmlDiagram`), plain Parsed-layer results (`controlFlow`, `uses`, `redeclaredLocals`, `unsupportedParts`), main methods (`mainEntries`, `withEntry`), the block editor's entry function (`entryFunction`, `withoutEntryFunction`, `withEntryFunction`) | `conversion` (`ProgrammingStateConverter`, `ParsedProgram`, `SourceView`, `ReadProgram`) |
| Layer 0: formats, `RawProgram`, `ProjectCodec`, `ZipDirectory`, manifest | `conversion.project` |
| Route assembly (`private[conversion]`): fixed layer order, per-layer caches, text readings, Snap after its Parsed layer, merging modules, binding; whole states read and converted; convertibles read; modules converted and merged | `conversion` (`Pipelines`, `StateConversion`, `ConvertibleReading`, `ModuleConversion`) |
| Steps beside the route: Snap's document as written, writing a program as one Java or Python module, parts (fragments, Python to run) | `conversion` (`SourceSteps`, `WritingSteps`) |
| Layer types (`private[conversion]`: `Phase`, `Program`, `Origin`, `LanguageFrontend`, `PhaseRewrite`, patterns, `Pipeline`, `Declarations`, `CodeLexer`); public: `PipelineResult`, `SourceSpan`, `SourceLines`, `SourceIdentity`, `StructurePath`, `SourceText` (`replaced`, `dedent`, `indentedLike`, `reindentedOffset`) | `conversion.layer` |
| Frontends (parse, normalize, adjust, lower), syntax trees, grammars, writers; `JavaInputLimits`, `JavaLibraryClasses`; Snap's XML reader | `conversion.javacode`, `conversion.pythoncode`, `conversion.snapcode` |
| Language-independent layer and built-in spellings | `conversion.neutral`, `conversion.intrinsics` |
| Binding (neutral → `BeExpression`) | `conversion.binding` (`ParsedProgramBuilder`, `CallBinding`, `ParsedTypeInference`) |
| Views: declarations, UML diagrams (library boxes from `KnownDependencies.api`, `LibraryStubs`), layout-free comparison | `conversion.views`, `structure` |
| Writing a project (`LanguageWriter`, `WritingPattern`, `ProjectLayout`); printers' module layout; writing patterns per language (`JavaWritingPatterns`, `PythonWritingPatterns`, `SnapWritingPatterns`) | `conversion.writing`, `conversion.printing`, the language packages |
| Snap block validation, mapping and lossless XML | `conversion.snapexpression`, `conversion.snapmodelxml`, `turtlestitchexpression` |
| SQL blocks | `conversion.sqlblocks` |

**Writing** has one writer per language, reached only through `ProgrammingStateConverter` (`writtenModule`,
`toSnapDocument`, `fragment` for labels and single statements, `toRaw` for [projects](programming-project-formats.md#writing-a-project)).
Each writer first applies its [writing patterns](#writing-patterns), then is one immutable converter with one match over `BeExpression`, where types, bound calls and scopes are
known, and writes the normalized form the reading patterns produce (`i = i + 1`, not `i++`). Snap's writer builds the
document (`SnapWriter.document`, step `be-to-snap`), then its XML (`be-to-snap-xml`). Round trips compare layout-free
Normalized programs (`Pipelines.rawComparable`, `views/LayoutFreeProgram`; `JavaWritingRoundTripSpec`,
`PythonWritingRoundTripSpec`, `WritingRoundTripLawSpec`).

## Numbers, text and names

`BeExpression` represents definitions, calls, values and control flow independently of the language;
`BeFunctionCall.target` distinguishes free calls, static and instance methods and constructors. Every language is
drawn by the BeExpression interpreter and run as the Python printed from its BeExpression
([analysis and execution](program-analysis-and-execution.md)); there is no Java runtime.

- **Types.** Java `int`, `long`, `short` and Python `int` are `BeDataType.Int`; `double`/`float` are `Numeric`. Whole
  literals in Java's `int` range are `Int`; integer-preserving arithmetic, `abs`/`min`/`max` and nonnegative literal
  powers keep `Int`, mixed operands widen. Decimal slots widen whole values explicitly (`3.0`, `float(n)`). Java's
  `char` and `byte` are unsupported (Python has neither).
- **Printing.** The interpreter's numbers are doubles, so `print`, `str` and text `+` show a value by its static type:
  whole `Numeric` values with a decimal point (`4 / 2` is `2.0`), booleans as `True`/`False`, large floats in Python's
  notation, in Java programs too (`NumberPrintingSpec`).
- **Division and overflow.** Java keeps integer division and remainder; true division of two whole numbers is written
  `(double) a / b`. Java integer division needs known 32-bit operands and a constant divisor other than `0`/`-1`. The
  shared numeric type has no fixed width, so `int` overflow is not preserved; this is documented, not reported. The
  bitwise operators compute like Python's integers, exactly up to 2^53 (Java agrees within `int` and for shift counts
  below 32). Snap writes `int(x)` as `sign of x × floor of (abs of x)` and reads that back.
- **Names** compare by their parts (`Main` and `main` are one name). Names in capitals keep their spelling
  (`NamingStyle.isConstant`); Python calls a class without a shared form by its name (`PythonNames.calledName`). There
  is no dictionary of names across human languages.
- **Snap** has no types: its meta information (the one exception to [text is the state](#text-is-the-state)) keeps
  variables' types and places and blocks' signatures, stored in the scene header (`SnapMetaHeader`, kept by native Snap: `NativeSnapFormatSpec`); missing types come from assigned
  values. Variables start with their type's default where Snap needs a value.

Frontends own interpretation and validation, writers own syntax: unsupported features are rejected or represented
explicitly, never dropped, and UI components do not dispatch conversions. Extend the subset with round-trip tests.

## Libraries and built-ins

`BeIntrinsic` identifies built-in behavior independently of names; `BeDependency` holds library definitions, supplied
by `KnownDependencies`. Writers add required libraries. Java classes that are a library's class verbatim
(`JavaLibraryClasses`) and Python library code (`PythonLibraryCode.masked`, blanked keeping offsets) are the library's;
`readState` turns Java's into dependencies. Edited copies are user code.

`IntrinsicSpellings` lists the themes (operators, math, text, conversions, lists, sets, dictionaries, library calls,
Turtle, System), each defining its functions once with their Java, Python and Snap spellings, read and written alike.
`ReadIntrinsicCalls` reads most themes on the neutral layer. Turtle (`TurtleIntrinsics`) and System
(`SystemIntrinsics`) are `NamedIntrinsicTheme`s the binder reads by name (`IntrinsicSpellings.named`, any language's
alias: `fd`, `Turtle.turnRight`, `System.out.println`), as a definition of that name shadows them and a call of a library
the state lacks keeps its written name. Console output comes from one table, `SystemFunctionality.outputs`: `print`,
`print_to_err`, `print_inline`, `print_inline_to_err` (Java `System.out.println`, `System.err.println`,
`System.out.print`, `System.err.print`). `TurtleFunctionality` is the runtime side of Turtle; its offered commands are
the shared subset (`circle(radius, extent, steps)` for arcs and polygons).

Python's `print(…, end=e)` with a text literal `e` (`PythonToNeutral.printEnding`): `""` prints inline, a line break is
`print`, other text is joined to the last value (`print(i, end=" ")` is Java `System.out.print(i + " ")`, written back
with `end=`). Other `end` values and `sep=` have no shared form; Snap has no inline output, so writing Snap fails.

Editors show where reading binds a call to a built-in as gutter information: `ConversionAnalysis.intrinsics`
(`IntrinsicLine`s of `IntrinsicUse`s, meanings from `IntrinsicMeanings` in English and German), e.g. `prime[p]` →
"list item (get)", `forward(10)` → "turtle command forward". It comes from the binder's records
(`ReadProgram.sourceOrigins`), not from the text; calls the program's own definitions shadow are not listed.

Unresolved paths bind to `BeUnknownDependency` (`System.out2.println(x)`); generated stubs make exports compile but do
not implement unknown behavior.

### A state is self-contained

A state's library calls bind only to its own dependencies (`Pipelines.rawToBe`); calls of other libraries are
unknown dependencies. Operators and built-ins, console output included, always exist; the optional libraries (turtle,
`fetchText`; `KnownDependencies.libraryOf`) only through a dependency. Exercises configure their answers' dependencies
(`updateDependencies`); graders, previews, annotators, conversions and the worker take the state alone, and caches are
keyed by the program. Text read without a context depends on nothing, so a lone `forward(10)` is an unknown call;
reading reports the known libraries a program calls without adding them (`calledLibraries`). Class diagrams draw the
state's libraries (`libraryUmlDiagram`) and the analysis's unknown dependency (`unknownUmlDiagram`) as separate boxes.

## Lists and arrays

Lists are objects of the built-in class `List` ([`ListFunctionality`](../modules/core/shared/src/main/scala/it/evadid/vm/modules/ListFunctionality.scala)),
typed `BeDataType.ListType(element)`; Java arrays are lists too:

| | Python | Java | Snap |
| --- | --- | --- | --- |
| type | `list[int]` | `List<Integer>`, `ArrayList<Integer>`, `int[]` | `list[int]` in the `variables` header |
| new | `[1, 2]`, `[0] * n` | `new ArrayList<>(List.of(1, 2))`, `{1, 2}`, `new int[n]`, `Collections.nCopies(n, 0)` | `list`, `reshape 0 to n` |
| read, replace | `xs[i]`, `xs[i] = v` | `xs.get(i)`, `xs.set(i, v)`, `xs[i]`, `xs[i] = v` | `item (i + 1) of`, `replace item` |
| append, count | `xs.append(v)`, `len(xs)` | `xs.add(v)`, `xs.size()`, `xs.length` | `add … to`, `length of` |

Indices count from 0 (Snap's are shifted where it is read and written). `new int[n]` holds the type's default;
`new ArrayList<>(n)` is empty. `int xs[]` is normalized to `int[] xs` (`java-array-brackets-after-name`). Indexing a
value not known to be a list is unsupported. Lists are shared by reference in the interpreter. Python's literal
negative indices count from the end of a list only (`NeutralExpression.Index.fromEnd`, decided by the binder), so
`d[-1]` stays a key. Not supported: arrays of arrays, slices. `ListConversionSpec`.

## Sets and dictionaries

Objects of the built-in classes `Set` and `Dict` ([`SetFunctionality`](../modules/core/shared/src/main/scala/it/evadid/vm/modules/SetFunctionality.scala),
[`DictFunctionality`](../modules/core/shared/src/main/scala/it/evadid/vm/modules/DictFunctionality.scala)), typed
`SetType(element)` and `DictType(key, value)`, read through the themes `SetIntrinsics`/`DictIntrinsics` by the
receiver's type; Python's `in` is `NeutralExpression.CollectionOperation(Contains, …)`.

| | Python (written first) | Java (written first) |
| --- | --- | --- |
| type | `set[int]`, `dict[str, int]` | `Set<Integer>`, `LinkedHashSet<…>`, `HashSet<…>`; `Map<String, Integer>`, `LinkedHashMap<…>`, `HashMap<…>` |
| new | `{1, 2}`, `set()`, `set([1, 2])`; `{"a": 1}`, `{}`, `dict()` | `new LinkedHashSet<>(List.of(1, 2))`, `new LinkedHashSet<>()`, `Set.of(…)`; `new LinkedHashMap<>(Map.of("a", 1))` (`Map.ofEntries` beyond ten), `new LinkedHashMap<>()`, `Map.of(…)` |
| set | `s.add(x)`, `s.discard(x)` (`s.remove(x)`), `x in s`, `len(s)` | `s.add(x)`, `s.remove(x)`, `s.contains(x)`, `s.size()` |
| dict | `d[k]`, `d.get(k, v)`, `d[k] = v`, `k in d`, `d.pop(k, None)` (`d.pop(k)`, `del d[k]`), `len(d)`, `list(d.keys())`, `list(d.values())` | `d.get(k)`, `d.getOrDefault(k, v)`, `d.put(k, v)`, `d.containsKey(k)`, `d.remove(k)`, `d.size()`, `new ArrayList<>(d.keySet())`, `new ArrayList<>(d.values())` |
| algebra | `c = a \| b`, `a & b`, `a - b` (`a.union(b)`, …); `a.update(b)` (`a \|= b`), `intersection_update`, `difference_update`; `a >= b` (`issuperset`, `b <= a`, `issubset`) | `c = new LinkedHashSet<>(a); c.addAll(b);`, `retainAll`, `removeAll`; `a.addAll(b)`, …; `a.containsAll(b)` |
| copy | `list(c)`, `set(c)`, `dict(d)`; `list(d)` is `list(d.keys())` | `new ArrayList<>(c)`, `new LinkedHashSet<>(c)`, `new LinkedHashMap<>(d)` |
| loop | `for x in xs:`, `for k in d:` | `for (int x : xs)`, `for (String k : d.keySet())` |

- **Loops** over lists, sets and dictionary keys are one [`BeForEach`](../modules/core/shared/src/main/scala/it/evadid/vm/code/controlStructures/BeForEach.scala);
  Python keeps the loop variable after the loop, so Java copies a fresh one into a variable that is used outside
  (`for (int x2 : xs) { x = x2; … }`), which reads back. Snap writes `for each item in list`.
- **Shared meaning:** mutable, insertion-ordered (Java writes `LinkedHashSet`/`LinkedHashMap`; `Map.of` and CPython's
  sets order their own way); items and keys are numbers or text; removing a missing item does nothing; reading a missing
  key, and changing a collection's size while iterating it, stop the run.
- **Set algebra:** `SetUnion`, `SetIntersection`, `SetDifference` make a new set; `SetAddAll`, `SetRetainAll`,
  `SetRemoveAll` change the receiver; `SetContainsAll` tests. Python's operators apply only to two sets. Java has no
  expression for a new set, so new-set operations are only the whole value of an assignment whose right side neither
  reads the target nor calls functions (`SetFunctionality.placed`); Java writes a copy and the in-place operation,
  which the binder joins again (`SetAlgebraStatements`). Elsewhere (`len(a | b)`) they are unsupported with a reason.
- **Not supported:** the symmetric difference (Java's sets have none), strict subsets (`<`, `>`), deleting list items,
  and `d.get(k)` without a default (its missing value `None` has no shared form; maybe in the future). Snap has no
  sets, dictionaries or copies of computed lists: converting such a program to Snap fails with a reason.

`SetDictConversionSpec`, `SetAlgebraConversionSpec`, `CollectionIntrinsicsSpec`, JVM `SetDictExecutionSpec`.

## Loops

`NeutralStatement.countingLoop` lowers both languages alike: unused literal counters become `BeRepeatNr`, unit steps an
inclusive `BeFor`, other steps a `BeWhile`. The shared pattern `WhileToCountingFor` turns a while loop counting with a
variable of its own scope (set right before the loop, changed only by its last statement) into a counting loop in
every language. A counter has a type like any variable (Python declares a `float` one before the loop: `d: float`).
Python leaves the counter at its last value; where it is used after the loop, Java declares it before and counts with a
fresh counter copied into it (`for (int j2 = 0; …) { j = j2; … }`), which reads back as the loop over `j`.
`CountingLoopSpec`, `JavaCompilationRoundTripSpec`.

## Modules and the shared interpreter

`BeModule[C]` owns typed library calls, intrinsics and dependency definitions for the turtle and console output.
`BeProgramInterpreter` runs startup or one function (`ProgramEntry.Call`, `ProgramArgument`), recording module calls
in order and the lists a call received (`ListCommand`). `turtleCommandExecutionInfo` provides the turtle status and
commands for drawing and grading.

```scala
state.toBeExpression.moduleCommands(BeModules.Turtle)
run.completedModuleCommands(BeModules.Turtle) // refuses partial executions
```

## Functions

- **Types of untyped functions:** `ParsedTypeInference` combines call-site and usage evidence for unannotated
  parameters and results; explicit annotations survive, conflicts stay `Any` (Java `Object`). A function only a test
  calls has no call site, so annotate its list parameters (`def sortiere(liste: list[int]):`).
- **Results** round-trip between Java and Python; Snap uses reporter/predicate blocks with `report`
  (`ReturningFunctionConversionSpec`).
- **Overloads:** functions of one name are told apart by their number of parameters; calls bind by their number of
  arguments (`CallBinding`). Overloads of as many parameters and constructor overloads are unsupported at their
  declaration (`JavaUnsupported.overloads`). Java writes overloads natively, Snap as blocks of their inputs (meta keys
  `draw/1`, `SnapMetaHeader.functionKey`). Python has one function per name: the writing pattern
  `python-overloads-renamed` names all but the one with the fewest parameters `name_<count>` (`draw_1`), calls too,
  with a warning, and they stay so: Java → Python → Java gives `draw_1` (`OverloadedMethodsSpec`).

## Unfinished and unsupported source

`BeExpressionUnparsable` keeps unreadable source, `BeExpressionUnsupported` recognized constructs without a shared
form, with a reason; native editing preserves both. The syntax trees hold the program as written, including what has
no shared form (Java interfaces, enums, records, generics, lambdas, …; Python `with`, `match`, comprehensions,
slices, …); only broken text is a node of its own (`JavaUnparsable`, `PythonUnparsable`).

The node families are typed by their layer ([`Phase`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/Phase.scala):
`JavaStatement[Parsed]` … `PythonStatement[Adjusted]`); each layer change is a total `PhaseRewrite`. Normalizing
(`NormalizeJava`, `NormalizePython`) removes shorthand (`x op= y`, Java's `++`, Python's `a < b < c`; Java's `/=` and
`%=` keep their narrowing as `JavaNarrowed`); a Java method declared inside a method, which Java rejects but students
write, becomes a method of its own named `outer_inner` before it, wherever in the body (any block, at any depth) it
stands; it stays in the class holding the outermost enclosing method (a local or anonymous class for their methods), and
the calls of it within its block (block scoping, inner declarations shadow) call it
([`LiftNestedMethods`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/javacode/LiftNestedMethods.scala),
`LiftNestedMethodsSpec`). Adjusting (`AdjustJavaUnsupported`, `AdjustPythonUnsupported`, rules in
[`JavaUnsupported`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/javacode/JavaUnsupported.scala) and
[`PythonUnsupported`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/pythoncode/PythonUnsupported.scala))
removes what never has a shared form. Readable code never fails reading: what lowering or binding cannot represent
(a local hiding a module field, program arguments, nested functions, `char`, calls that do not bind) becomes an
unsupported part at the smallest statement or expression (`UnsupportedPartsSpec`). Converting to another language
fails at the first such part with its location; drawing stops at placeholders (`IncompleteSourceConversionSpec`,
`JavaUnsupportedSyntaxSpec`, `PythonUnsupportedSyntaxSpec`).

## Entry points and empty programs

A program starts with its entry function ([`EntryFunction`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/printing/EntryFunction.scala)):
a parameterless `main` that startup defines and calls once, last. Startup's variables are the program's, the entry
function's are locals of `main`:

| | Python | Java | Snap |
| --- | --- | --- | --- |
| entry function | `def main()` + final `main()` | `main(String[] args)`; loose code (`.jsh`) is its body | the green flag script |
| program variables | module variables | static fields of `Main` (also `static` loose declarations) | project variables marked as the program's (`VariablePosition.Program`), else those a custom block or loose script uses |
| locals of `main` | `main`'s variables | `main`'s variables, loose declarations | other project variables |

A further Java `main` of other parameters is an [overload](#functions); a `main` that is no entry function prints in
Python and Snap but Java rejects it. An empty program stays empty everywhere, including Snap's green flag.

Writers follow this structure: `ModuleLayout` places startup's definitions in [definition order](#python-definition-order)
and the rest in `main`. Java writes global code as `public class Main`, whatever class held the start
(`MoveMainMethodsToGlobalCode`), so `public` survives Python. Snap dissolves the entry function into the green flag
(`EntryFunction.lowered`) and its reader builds it again. Each detached Snap script becomes an uncalled function
(`unused_code`, `unused_code_2`, … / `unusedCode`, `unusedCode2`, …; `BeProgram.unusedCodeName`), kept in a single
text and written apart in [archives](programming-project-formats.md#writing-a-project). Variables of every type keep
their place, type and initialization order on every route (`VariablePlacementRoundTripSpec`,
`StructuredProgrammingStateSpec`, `NativeSnapRoundTripSpec`).

### Python definition order

Python runs a module top to bottom, so a class body reading `DEFAULT` fails when `DEFAULT = 5` comes later.
`BeExpression` has no such order, so writing Python, and joining classes to Python's module code in the editors, uses
one rule, [`DefinitionOrder`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/DefinitionOrder.scala): imports
lead, then the definitions (`def`, `class`, assignments whose value calls nothing), then the script statements, each
keeping its relative order. In one linear pass, a definition stays among the script statements when its
definition-time code or name meets a name an earlier script statement bound or used, when it binds a name again, or
when it calls a module function after a script statement: after `n = int(input())`, `class Grid: size = n` stays.

The writer applies it to the `BeExpression` (`ModuleLayout`), the editors to the Parsed tree (`PythonDefinitionOrder`,
`ProgramOwners.joinedWritten`). An opened answer whose module code lies on both sides of a class is put in this order
once ([commits](code-component-editor-commits.md#commits)):

```
as typed          in definition order
print(1)          class Box:
class Box:            pass
    pass          print(1)
print(Box())      print(Box())
```

### Main methods

A program's main methods are where a run can start (the green flags). `ProgrammingStateConverter.mainEntries(state)`
lists them in program order as [`MainEntry`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/MainEntry.scala)s:
a `path` such as `[class Second, function main(String[])]`, the `module` and the `span` from the signature (after
annotations, `JavaMethodDef.signature`, or decorators, `PythonFunctionDef.signature`).

- Java ([GOALS.md](../tmp/pipeline-refactor/GOALS.md) D7): each class whose global script `MoveMainMethodsToGlobalCode` makes, at its
  `static void main(String[])`; an instance `main` never counts. Later mains are the uncalled `main2`, `main3`, …
  (`JavaToNeutral.startName`).
- Python: at most one, the module function `main()` or class method `Main.main()` that the module code's last
  statement (a main guard included) calls without arguments.

`withEntry(state, path)` is the shared tree with startup calling the chosen start instead of the entry function
(`EntryFunction.startingAt`); the interpreter and the run's Python both start from it. A first class that overloads
`main` names its start `main1`, so choosing a later main skips it (`JavaToNeutral.firstStartNames`).

## Applied patterns and diagnostics

Every conversion returns a [`PipelineResult`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/PipelineResult.scala):
the output or the failing step, with every step's diagnostics in step order. Each `PipelineStepInfo` names its
`PipelineLayer` (Raw, Parsed, Normalized, Adjusted, LanguageIndependent, BeExpression, Writing), so `byLayer` groups
them. A diagnostic is a `Message`, a `Loss` (the output behaves differently; `losesFunctionality`) or an
`AppliedPattern`. `convertToLanguage` reports reading's diagnostics, then the target writer's patterns' (its writing
step fails at a part kept as written in another language). `PipelineResult.notices` (messages and relevant writing
patterns) is what the editor's closable notice shows after a language switch.

Every pattern has a stable `PatternId`; a same-layer pattern is its own step, a `PhaseRewrite` reports each kind of
change under its own pattern. Every Java and Python node has an [`Origin`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/Origin.scala):
`Source(module, span)`, or `Replaced(pattern, of)` for a node a pattern created, so locations point at the source.
Patterns have no inverse: writers write the form they produce. Each frontend lists its patterns in order
(`LayerRewrites`); `ProgrammingStateConverter.readingPatterns(language)` returns them:

| Reading | Layer | Patterns | Relevant |
| --- | --- | --- | --- |
| Java | Normalized | `java-compound-assignment`, `java-increment`, `java-array-brackets-after-name` | yes |
| | | `java-lift-nested-methods` (a method declared in any block of a method becomes `outer_inner` in the same class) | yes |
| | | `java-move-main-methods-to-global-code` | no (the user's decision) |
| | Adjusted | `java-text-comparisons-to-operators` (`s.isEmpty()` is written `s.equals("")`), `java-unsupported-statement`, `java-unsupported-expression` | yes |
| | Language independent | `intrinsics-read-java`, then the shared `neutral-while-to-counting-for` | yes |
| Python | Normalized | `python-augmented-assignment`, `python-comparison-chain`, `python-remove-main-guard` | yes |
| | | `python-print-to-error-stream` | no: written back as `print(…, file=sys.stderr)` |
| | Adjusted | `python-unsupported-statement`, `python-unsupported-expression` | yes |
| | Language independent | `intrinsics-read-python` (`pow(a, b)` is written `a ** b`), then the shared ones | yes |
| Snap | Normalized | `snap-variable-getter` | no: the same block |
| | Adjusted | `snap-intrinsic-helper-definitions` | no: the writer adds them again |
| | | `snap-timed-speech`, `snap-unsupported-block` | yes |
| | Language independent | `intrinsics-read-snap`, then the shared ones | yes |

**Relevance** (`ReplacementPattern.relevant`): whether the change alters how the student's source looks once
committed or written back; unsupported parts are relevant. The [conversion analysis](#conversion-analysis) keeps only
relevant applications, so only they are noted in the gutter and warned of where converting or running applies them
([warnings](code-component-editor-commits.md#commits)); all stay in the step diagnostics. Snap's patterns
([`SnapPatterns`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/snapcode/SnapPatterns.scala)) report
blocks without location. Messages students see are `PipelineMessage`s (English and German), shown in the page's
language. `ConversionDiagnosticsSpec`, `SnapPhasesSpec`.

## Writing patterns

The writer's counterpart of the reading patterns: what a target language cannot hold as the shared tree has it is
changed explicitly before writing and reported, so students learn what converting loses or changes. A
[`WritingPattern`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/writing/WritingPattern.scala) has a
stable id, an English and German description, its relevance and `rewrite: BeExpression => BeExpression` with one
message per place it changed; each is its own step of layer Writing before the writer's step
(`LanguageWriter.patterns`, `prepared`), reporting `AppliedPattern` diagnostics (unlocated: the tree has no places).
A change the writer's syntax makes (Java's joining) leaves the tree as it is and only reports. The change is not undone
when the text is read back ([text is the state](#text-is-the-state)), so round trips compare with the program as the
patterns changed it. `ProgrammingStateConverter.writingPatterns(language)` lists them:

| Writer | Pattern | Change, with a warning |
| --- | --- | --- |
| Java | `java-printed-values-joined` | printing several values becomes printing one text joined with spaces |
| Python | `python-overloads-renamed` | overloads other than the one of fewest parameters become `name_<count>` |
| | `python-package-members-public` | package-private members (fields, methods, constructors) become public |
| | `python-class-visibility-dropped` | classes become package-private (`public class Robot` → `class Robot`) |
| Snap | `snap-comments-dropped` | comments are removed |

All are relevant, so they count as changes in the [conversion analysis](#conversion-analysis) (the tab's warning) and
in the switch notice. `WritingPatternsSpec`, `VisibilityRoundTripSpec`, `OverloadedMethodsSpec`.

## Reading text as written

Outside `vm/conversion`, text is read only through `ProgrammingStateConverter`: a state with `readState` (raw modules
with `convert`), then `read`/`toBeExpression`, the Parsed layer with `parse`, Snap XML with `snapDocument`. Editors and analyses read a
single text with `source(text, language)`, a [`SourceView`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/SourceView.scala)
without a tree: declarations, unreadable spans, `balanced`, `code` without comments, `onlyTriviaAround`,
`blockStatements` and `definitions` with their paths and spans.

- **One route for both text languages.** [`Pipelines.TextReading`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/Pipelines.scala)
  defines reading as written once over a frontend; `Pipelines.java` and `Pipelines.python` are its instances.
  Programs reach it through one dispatch (`Pipelines.parse`, `rawComparable`, `definitionPaths`, `textToNeutral`), a
  text through `textReading`; nothing else picks a language's reading.
- **Per module as long as possible, then the whole program.** Each module is read alone through its module-local steps
  (`TextFrontend.local`, kept per module by `TextReading.local`; the parser also keeps each tree per id and text): Java's
  `java-normalize` and `java-lift-nested-methods`, Python's Normalized and Adjusted layers. What needs facts of other
  modules runs in the language's whole-program stage (`TextFrontend.resolving`): still per module, each with the facts
  the modules summarize (`JavaFrontend.inProgram`: the other modules' classes with a start for
  `MoveMainMethodsToGlobalCode` and their loose methods for `AdjustJavaUnsupported`, then the lowering with all modules'
  declarations, `JavaProgramFacts`; `PythonFrontend.inProgram`: `PythonProgramContext`) and kept per module and facts,
  so editing a method body reads only its module again (`PipelinesSpec`). The modules' parts are then joined
  (`java-join-modules`: global scripts numbered `main`, `main2`, … across modules and their shared namespace checked;
  `python-join-modules`: the unused code before the start), and the built-in spellings read. The languages' parts are
  merged at the language-independent layer (`neutral-merge`, parts that only define first, as imported modules) and
  bound in one context (`ParsedProgramBuilder.bindParts`), which resolves calls across modules and languages: a Java
  class calls a Python function or class, Python calls a Java class's static method or constructs it
  (`CrossLanguageCallsSpec`).
- **One lexer:** [`layer.CodeLexer`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/CodeLexer.scala),
  also for closure, trivia and comments of text the grammars cannot read; `JavaLexer` adds Java's keyword and name
  rules.
- **Unfinished text** stays in the Parsed layer as unparsable nodes (Java's per statement, or one placeholder where
  `JavaInputLimits`, a character scan before the grammar, stops reading); later layers keep them.
- **Owners and definitions:** the structure editors' owners (Java's classes with the text before them, Python's classes
  and module code) come from `ParsedProgram.classes` (`ProgramOwners`), a definition's path and span from
  `SourceView.definitions`. Editing an owner replaces only the range it was read from (`ProgramOwners.written`);
  owners added or removed are joined anew. `ProgramOwners.Written` tells where each owner's pieces lie.
- **Positions.** Python's grammar reads a normalized text (`PythonSourceText`) whose offset map gives every node its
  span as written; positions are never recovered by searching text. `SourceText.reindentedOffset` maps offsets between
  a text and its re-indented form.
- **Snap's reader** (`snapcode.SourceParsing`) keeps one `SnapSource` per text: XML structure, document and project,
  lazily; Snap XML keeps its spelling and unknown extensions, and DTDs are never resolved. Typed models enter the
  converters directly, never through XML text.
- **Analyses take states:** `read`, `parse`, `mainEntries`, `withEntry`, `uses`, `unsupportedParts`, `redeclaredLocals`
  and `definitionPaths` take a `ProgrammingStateTextBased`, `calledLibraries` any state; `RawProgram` is Layer 0 (I/O
  and `convert`), read inside `conversion` only. `StateConversion.Read` keeps the read state, so a failure is placed
  in the text of the module its location names.
- **Readers outside the package see no trees:** flowchart gutters chart `controlFlow` (the text as written through
  `source`, so lines stay as typed; Python's support decided by its state with the program's
  dependencies); source warnings (`vm.analysis`) place `uses`, `unsupportedParts`, `SourceView.unreadable` and Java's
  `redeclaredLocals` (`JavaRedeclaredLocals`: a local declared again while one of its name is in scope, JLS 6.4; a
  warning only, reading assigns the earlier local); `ProgramEntryPoint` opens Java at the `mainEntries` paths. Only
  `PythonSourceFactsReading` (feedback's `PythonSourceFacts`) and steps `vm` tests use stay `private[vm]`.

`SourceViewSpec`, `SourceTextSpec`, `SourceBindingSpec`, `LocatedSourceWarningsSpec`, `SnapSourceSpec`, `PipelinesSpec`.

## Conversion analysis

`ProgrammingStateConverter.conversionAnalysis(state, targets)` tells editors what converting does, before a switch
([`ConversionAnalysis`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/ConversionAnalysis.scala)):
`reading`, the relevant patterns reading applied, and per target a `TargetConversion`: `Blocked(error, message)` when
`convertToLanguage` fails, `Lossless`, or `WithChanges` with reading's and the writer's diagnostics. Each
`ConversionChange` keeps its layer, step, kind, message, `location` and the path of the innermost definition holding
it; `intrinsics` are information, no change. It is serializable (tags `blocked`, `lossless`, `with-changes`) and runs in
the analysis worker (`WorkerCommands.conversionAnalysis`).

A [`StructurePath`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/StructurePath.scala) names a
definition by its enclosing definitions (`module`, `class`, `function`, `variable`, with Java's parameter types for
overloads), e.g. `[class Main, function draw(int)]`; Python's module code is `[module __main__]`. Paths do not shift
when other text changes. `definitionPaths(state)` lists a program's definitions; diagram entries carry theirs
(`UmlClassDiagram.entityOf`).

## Snap reading and shared semantics

Snap enters its Parsed layer by `SnapFrontend.parse` (a program's Snap module first by `snap-state`,
`SnapFrontend.fromModules`), reads on by `Pipelines.snapFromParsed` (`SnapToNeutral`: custom blocks to functions, the
green flag to the entry function, detached scripts to `unused_code…`, `Owner.member` names to static classes) and the
same language-independent reading and `bind` as every language (`Pipelines.snapToBe` through `Pipelines.bound`). Untyped variables take types
from the meta information, else from assigned values (`SnapVariableTypes`). `SnapUnsupported` owns structural support
checks; the writer plans its custom blocks (`SnapRendering`); script positions are laid out anew.

The state's form is the lossless document (`SnapScalaModel.Document`). The frontend reads a program view of it
(`TurtleStitchProgramModel.Project`, `private[vm]`, mapped by `TurtleStitchModelMapper` in `SnapProgram.fromDocument`)
that holds no meta information: `SnapProgram` carries the document, that view and the state's
`SnapStateMetaInformation`, its one source of types, places and visibilities (`SnapMetaHeader.typedVariables`,
`globalVariables`, `blockTypes`, and `kept` for an edit in Snap). Unit tests run a Snap state as the Python of its
`toBeExpression` (`ProgramForUnitTestExecution`), as every other state; there is no separate Snap subset.

`vm/conversion/intrinsics` registers text, list and math meanings: positions count from zero, missing list searches
return `-1`, splitting needs a nonempty literal separator and keeps empty pieces, random integer bounds are inclusive,
rounding is `floor(x + 0.5)`, `None` is distinct from zero and empty text; static analysis refuses random draws.

The Java/Python corpora in `vm/conversion/roundtrip` check normalized trees, writing fixpoints, interpreter behavior
and kept placeholder text, in each language and through the other (`CorpusRoundTripSpec`); JVM `ExternalExecutionSpec`
runs the written programs with `javac` and `python3`. Through Java, `print(a, b)` becomes one joined text. Native
Snap fixtures and `tools/dev/snap-conversion.browser.test.mjs` check the bundled runtime.
