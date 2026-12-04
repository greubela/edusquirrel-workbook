# Programming conversions

For lossless module/file/archive storage before parsing, see [project formats (Layer 0)](programming-project-formats.md).
The [pipeline overview](programming-pipeline-overview.html) (open it in a browser) shows every step by layer and language, each
pipeline's route and how the pipelines build on each other; `PipelineOverviewSpec` keeps its step catalogue in line with the code.

## Hard rule: three converters, one implementation each

There are exactly three kinds of converters, and exactly **one implementation of each kind per language**:

1. **Raw → state**: text in a language becomes that language's state through `ProgrammingStateConverter.readState(text,
   language, dependencies)` (the program's libraries, see [below](#libraries-and-built-ins)), which returns a
   `PipelineResult`: Java and Python by the language's parse step, Snap XML by `ProgrammingStateSnapScalaModel.fromRaw`
   as Snap's step `snap-state` (`SnapFrontend.readXml`, which also reads a program's Snap module).
   `ProgrammingState.fromRaw` (and the internal representation's typed `fromRaw`) delegate to it and throw its failure,
   for fixed texts such as workbook templates; nothing else turns text into a state. The internal representation
   keeps the text as typed (trimmed; Python's block headers without a body get `pass`; a blank text is the empty
   program) as one module of its `RawProgram`, and its Parsed tree from the parse step's per-text cache.
2. **State → `ProgrammingStateBeExpression`**: each language's one parser (`ProgrammingStateConverter.toBeExpression(state)`),
   guided by the state's meta information (Snap's variable places and types). The internal representation's
   `RawProgram` is read by `ProgrammingStateConverter.read`, the rest of the route from the cached Parsed layer
   (Python's visibilities are its module meta); a Snap state through `readSnap`. Analyses and editors read a single
   text as one module through `read` too. Both routes bind by one step, `bind` (`Pipelines`).
3. **`ProgrammingStateBeExpression` → state**: `ProgrammingStateInternalRepresentation.of(program, language)` and
   `ProgrammingStateSnapScalaModel.of` (behind `toJavaState`, `toPythonState`, `toSnapScalaModel`): each writes the
   program and records the meta information its structure implies. For the internal representation the writer's text
   goes through the parse step (decision D2: Java and Python keep no information the text cannot show besides their
   module meta and dependencies); other printed text is never read back as raw text.

There are no direct language-to-language converters (no Python → Snap, Java → Python, …): every conversion and every
execution in another language goes through `BeExpression`. **`BeExpression` is the single source of truth**: behavior is
the same whatever the source language, and what `BeExpression` cannot represent is not supported. **Everything a
`ProgrammingStateBeExpression` holds must survive every round trip to any other language and back**; a loss is a bug in
that language's parser or printer, tested by round-trip specs (e.g. `CrossLanguageRoundTripSpec`).

States carry their `availableDependencies`, and language states their meta information
([state meta information](programming-state-meta-information.md)): `fromRaw` gives text its language's defaults and the
dependencies of its context (libraries it merely calls are reported, not added: [a state is self-contained](#a-state-is-self-contained));
edits (`withText`, `withOwners`, `withClasses`, `mergeInto`, Snap's `withModel`) and all three converters keep them.
Views such as the UML diagrams read them from the state instead of re-analysing the code.

```
raw text → (1) → language state → (2) → BeExpression → (3) → language state
```

`convertToLanguage(state, language)` (a structured target state plus diagnostics) is cached per state and language
(`StateConversion.converting`: the reading, then the target's writing step; Snap's is `be-to-snap`, as a Snap state
holds the document, not XML). A `ProgrammingStateBeExpression` hashes its tree once (`hashCode` is a lazy val, as
`RawProgram`'s), so repeated lookups of a block answer do not walk the tree. `ProgrammingStateConverter.toBeExpression(state)` has no cache of its own: a Java or
Python state's reading is kept per `RawProgram` (`Pipelines.rawToBe`), a Snap state's per document and meta information
(`Pipelines.snapDocumentToBe`), and the shared tree is taken as it is; the check against library class names is a lazy
property of the read program (`ProgrammingStateBeExpression.libraryClassConflict`). Equal states share them; the state's
`toBeExpression`, `toJavaState`, … and the texts `toJavaCode`, `toPythonCode` and `toSnapXml` are their results,
throwing a failure.
See [reading text as written](#reading-text-as-written) for the textual entry points.

| Responsibility | Location under `vm` |
| --- | --- |
| Editing API for the editors, on top of the conversion API (never frontends or syntax trees): the shared tree (`tree`: `BeNodePath`, `BeProgramEditing`, `BeProgramStructure`, `BeFreeScripts`, `BeValueInput`, `BeBlockLibrary`), program text (`text`: `ProgramOwners`, `JavaMethodEditing`, `PythonMethodEditing`, `ProgramEntryPoint`), committing (`commits`: `ProgramCommits`, `DraftParts`, `CommitSize`, `SourceDiff`, `UncommittedChanges`) | `editing` |
| Public API: Layer 0 I/O (`readProject`, `readText`, `writeProject`, `toRaw`, `toBytes`: the [project download](#project-downloads) and [import](#project-imports)), reading (`parse`, `readState`, `read`, `toBeExpression`, `calledLibraries`, `definitionPaths`, `conversionAnalysis`, `readingPatterns`), converting (`convertToLanguage`), writing (`fragment`, `writtenModule`, `toSnapDocument`), Snap (`snapDocument`, `readSnap`), views (`source`, `umlDiagram`, `libraryUmlDiagram`, `unknownUmlDiagram`), what readers outside the package take from the Parsed layer as plain results (`controlFlow`: `FlowStatement`s for the flowchart gutters; `uses`, `redeclaredLocals`, `unsupportedParts`: `UnsupportedPart`s for the source warnings; `SourceView.statements`), main methods (`mainEntries`, `withEntry`), the entry function for the block editor (`entryFunction`, `withoutEntryFunction`, `withEntryFunction`). The layers (node families, `Phase`, frontends, patterns, `Pipeline`) and the step objects behind it are `private[conversion]`; only the types its signatures name stay public | `conversion` (`ProgrammingStateConverter`, `ParsedProgram`, `SourceView`, `ReadProgram`) |
| Layer 0: formats (single file, archive, BlueJ), `RawProgram`, `ProjectCodec` (the one project writer; `ZipDirectory` reads and writes ZIPs), manifest | `conversion.project` |
| Route assembly (`private[conversion]`): the layers' fixed order, per-layer caches, each text frontend's reading (to the neutral layer and [as written](#reading-text-as-written)), Snap's reading after its Parsed layer, a program's modules merged at the language-independent layer, binding; whole states read and converted | `conversion` (`Pipelines`: `TextReading`, `snapFromParsed`, `rawToBe`, `snapToBe`, `snapDocumentToBe`, `bind`; `StateConversion`) |
| Steps beside the route (`private[conversion]`): Snap's XML document as written and writing parts (fragments, Python to run) | `conversion` (`SourceSteps`, `WritingSteps`) |
| Layers and steps (`private[conversion]`): `Phase`, `Program`, `Origin`, `LanguageFrontend`, `PhaseRewrite`, patterns, `Pipeline`, `Declarations`; the one lexer `CodeLexer`. Public: `PipelineResult`, declaration results, positions as written (`SourceSpan`, `SourceLines`, `SourceIdentity`), paths (`StructurePath`) and text operations (`SourceText`) | `conversion.layer` |
| Language frontends (parse, normalize, adjust, lower), syntax trees, grammars and writers; Java's input limits; Snap's XML reader and its `SyntaxFailure` | `conversion.javacode` (`JavaFrontend`, `JavaInputLimits`, `JavaWriter`), `conversion.pythoncode`, `conversion.snapcode` (`SourceParsing`) |
| Language-independent layer: `NeutralProgram`, neutral patterns; built-in spellings | `conversion.neutral`, `conversion.intrinsics` |
| Binding (neutral → `BeExpression`) | `conversion.binding` (`ParsedProgramBuilder`, `JavaToExpression`, `PythonToExpression`) |
| Views: declaration queries, UML class diagrams (library boxes from `KnownDependencies.api`, `LibraryStubs`), layout-free comparison | `conversion.views`, `structure` |
| Writing a project: `LanguageWriter`, `ProjectLayout`; module layout of printers | `conversion.writing`, `conversion.printing` |
| Snap block validation and mapping | `conversion.snapexpression`, `turtlestitchexpression` |
| Lossless Snap XML writer / program mapping | `conversion.snapmodelxml`, `turtlestitchexpression` |
| SQL blocks | `conversion.sqlblocks` |

Writing is converter 3 and has one writer per language, reached from outside `vm` only through
`ProgrammingStateConverter` (`writtenModule` for a state's text, `toSnapDocument`, `fragment` for single
statements and values, e.g. labels) and, for projects, `ProgrammingStateConverter.toRaw` (one `LanguageWriter` per source
kind and the module layout; see [project formats](programming-project-formats.md#writing-a-project)). Snap's writer
writes the document first (`SnapWriter.document`, step `be-to-snap`, which `toSnapDocument`, `write` and converting
to a Snap state run), then its XML (`be-to-snap-xml`). Each writer is one immutable converter with one match over `BeExpression`, where
the types, bound calls and scopes are known: it writes the normalized form the reading patterns produce (`i = i + 1`,
not `i++`), one module per class. Round trips compare layout-free programs (`Pipelines.java.comparable`,
`python.comparable`: the Normalized layer, positions erased, `views/LayoutFreeProgram`); see `JavaWritingRoundTripSpec` and `PythonWritingRoundTripSpec`.

Snap reads like Java and Python: `SnapToNeutral` lowers the project (custom blocks to functions, the green flag to
the entry function, detached scripts to `unused_code…`, `Owner.member` names to static classes) to a `NeutralProgram`,
which passes `Pipelines.neutralReading` and the shared `bind` step. Snap's untyped variables take their types from
the meta information, else from the values the program assigns them (`SnapVariableTypes`), before binding.

The offered Turtle commands are the shared subset in `TurtleFunctionality.turtleClass`, read from its one table of
operations and spelled by the intrinsic theme `TurtleIntrinsics` ([below](#libraries-and-built-ins)), with real Python `turtle` names
and a generated Java implementation. Stitch commands, custom arc functions and queries misrepresented as commands
are excluded. Use `circle(radius, extent, steps)` for arcs/polygons. Exported Java supports `#RRGGBB`/`#RGB` colours
and common named colours; movement, pen settings, dots and reset are retained.

## Neutral object model

`BeExpression` represents definitions, calls, values and control flow independently
of source language. `BeFunctionCall.target` distinguishes free calls, static methods,
instance methods and constructors; receivers and members are explicit nodes. Printers
supply target syntax such as Python's `self`. The tree contains no metadata that selects alternate semantics.

Drawing and console execution are described in [analysis and execution](program-analysis-and-execution.md):
every language is drawn by the BeExpression interpreter and run (the editor's run button, unit tests) as the Python
printed from its BeExpression; there is no separate Java runtime. Declared types keep their kind: Java `int`, `long`,
`short` and Python `int` become `BeDataType.Int` and print as `int`, Java `double`/`float` and Python `float` become
`Numeric` (`double`/`float`). Whole decimal literals within the Java `int` range infer `Int`; decimal literals stay
`Numeric`. Integer-preserving arithmetic, `abs`/`min`/`max` and nonnegative literal powers keep `Int`; mixed operands
widen to `Numeric`. Decimal slots explicitly widen whole values (`3.0`, `float(n)`), including parameters and list items.
The interpreter's numbers are untyped doubles, so `print`, `str` and text `+` show a value by its expression's static
type: whole `Numeric` values show a decimal point (`4 / 2` is `2.0`, as in CPython and Java), others as integers
(`NumberPrintingSpec`); Snap shows its own values. As programs run as Python, booleans show as `True`/`False` (also
in collections) and large whole floats in Python's notation, in Java programs too (`println` would write `true`, `1.0E7`). Java's `char` and `byte` (also boxed or
as list items) are unsupported, as Python has neither type. `VariablePlacementRoundTripSpec` checks that variables of every
supported type keep their place, type and initialization order on every route. Java keeps integer division and
remainder; true division of two whole numbers prints as `(double) a / b`, which the parser reads back as division. The
shared numeric type has no fixed width, so `int` overflow is not preserved (no conversion reports it). The bitwise
operators (`&`, `|`, `^`, `~`, `<<`, `>>`) compute like Python's integers, exactly up to 2^53; fractions, negative shift
counts and larger results stop the run. Java's `int` agrees within its range and for shift counts below 32 (it wraps and
masks the count, the same unpreserved overflow). Java integer division
requires known 32-bit operands and a proven constant divisor other than `0` or `-1`; other cases remain unsupported. Snap shows the truncation
`int(x)` of a repeatable number as `sign of x × floor of (abs of x)` and reads that pattern back as `int(x)`, so
whole-number division keeps truncating towards zero (`-7 / 2` is `-3`) through Snap. Snap has no types: state meta information keeps variables' types and places, custom blocks' signatures and the program's dependencies. Exported
XML stores it as one JSON entry in the scene's code-mapping headers, which native Snap preserves
([`SnapMetaHeader`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/snapexpression/SnapMetaHeader.scala)).
An `int` variable takes only whole values; a fractional assignment rejects the conversion. Missing or damaged entries are ignored; values in native Snap projects supply the missing types.
Variables start with their type's default (`0`, `False`, `""`) where Snap needs a value; the writer's guard around a
one-way loop with computed bounds reads back as that loop. `NativeSnapFormatSpec` checks that the bundled
editor keeps them. Names compare by their
parts (`Main` and `main` are one name), so Python prints no `main` entry function for a program with a class `Main`.
Names in capitals (`DEFAULT`, `MAX_SIZE`) keep their spelling in every naming style (`NamingStyle.isConstant`), and
Python calls a class without a shared form by the class's name (`PythonNames.calledName`). The Java parser's input
is bounded by `JavaInputLimits`. Snap rejects object features without a supported representation. Source frontends own interpretation and
validation, printers own syntax: unsupported features are rejected or represented explicitly,
never silently dropped, and UI components do not duplicate conversion dispatch. Extend supported
subsets with semantic round-trip tests, not alternate interpreters or source replay.

## Libraries and built-ins

`BeIntrinsic` identifies built-in behavior independently of names. `BeDependency`
holds library definitions; `KnownDependencies` supplies them. Printers add required
libraries, and parsers mask only exact library definitions (ignoring layout); Java's verbatim library classes leave the
text as dependencies of the program (`readState`). Edited copies remain user code.

`IntrinsicSpellings` lists the intrinsic themes (operators, math, text, conversions, lists, sets, dictionaries, library
calls, Turtle, System), each defining its shared functions once with their spellings per language (Java, Python, and
Snap where it has a block), read and written alike. `ReadIntrinsicCalls` reads most themes on the neutral layer. Turtle
(`TurtleIntrinsics`) and System (`SystemIntrinsics`: `print`, `print_to_err`, `print_inline`, `print_inline_to_err`) are `NamedIntrinsicTheme`s that the binder
reads by name through `IntrinsicSpellings.named`, accepting any language's alias (`fd`, `Turtle.turnRight`,
`System.out.println`), because a parameter, variable or definition of that name shadows them in its scope and a call
of a library the state does not depend on keeps its written name. Turtle calls need the turtle library
(`BeIntrinsic.Turtle`, `KnownDependencies.libraryOf`); console output is built in. `TurtleFunctionality` stays the
runtime side: the operations, their library class and the decoding of drawing commands.

`print_inline` and `print_inline_to_err` print without ending the line (Java `System.out.print`, `System.err.print`).
Python lowering reads `print(…, end=e)` for a text literal `e` (`PythonToNeutral.printEnding`): `""` prints inline, a
line break is `print`, any other text is joined to the last value (`print(i, end=" ")` is `print_inline(i + " ")`, Java
`System.out.print(i + " ")`). The Python writer writes it back as `end=` where the last value is such a `+` of a
value not converted with `str`, else with `end=""`. Other `end` values and `sep=` have no shared form, nor has Snap a
block for inline output: writing Snap fails with that reason. The runtime and the console panel keep a line open
until a later print ends it.

Editors show where reading binds code to a built-in as gutter information ([conversion analysis](#conversion-analysis)):
`ConversionAnalysis.intrinsics` holds, per line of a one-module state, the distinct `IntrinsicUse`s of its calls
(intrinsic, `IntrinsicThemeId`, meaning in English and German from `IntrinsicMeanings`), e.g. Java `prime[p]` and
Python `prime[p]` → "list item (get)", `new boolean[p]` → "new list of p items", `forward(10)` → "turtle command
forward", `System.out.println` → "print". It comes from the binder's records, not from the text: neutral statements and
fields carry the `origin` of the source statement they were lowered from, the binder records what it builds from each
(`ParsedSources.statement`, `ReadProgram.sourceOrigins`), and a line lists the intrinsic calls in its statements outside
their nested statements. A call the program's own definitions shadow is no built-in and is not listed.

Unresolved paths bind to `BeUnknownDependency`: for example, `System.out2.println(x)`
requires a root `System`, an `out2` attribute and its receiver's method. Generated
stubs make the exported structure compile; they do not implement unknown behavior.

### A state is self-contained

Every state carries its dependencies (`availableDependencies`; persisted by name, Snap also in its scene header), and
its library calls bind to these only, in `Pipelines.rawToBe`: a call of a library the program does not depend on binds
to its `BeUnknownDependency` like any unresolved name. Language operators and built-ins, console output included, always
exist; the optional libraries' functions (turtle, `fetchText`; `KnownDependencies.libraryOf`) only through a
dependency. Exercises configure their answers' dependencies (`KnownDependencies.libraries`, these and console output,
for general programming exercises; drawing and sorting tasks give fewer). Nothing else selects libraries: graders,
previews, annotators, Eva's conversions and the worker's analysis take the state alone, and caches are keyed by the
program, which holds its dependencies. Snap's palette controls available blocks.

Text read without a context (`fromRaw(text, language)`) depends on no library, so a lone `forward(10)` is an unknown
call. Reading reports the known libraries a program calls without adding them (`ReadProgram.calledLibraries`,
`ProgrammingStateConverter.calledLibraries`); whoever reads text decides: exercises give their starting programs their
dependencies (`withDependencies`), editors' edits keep the answer's, and authored content passes them to `fromRaw`.
Class diagrams draw the state's libraries as «library» boxes (`libraryUmlDiagram`, also while the program does not read)
and the analysis's unknown dependency as separate «unknown» boxes (`unknownUmlDiagram`).

Names a program defines keep their spelling: there is no dictionary of names across human languages.

## Lists and arrays

Lists are objects of the built-in class `List` ([`ListFunctionality`](../modules/core/shared/src/main/scala/it/evadid/vm/modules/ListFunctionality.scala)):
two constructors (`BeIntrinsic.ListOf` from items, `ListFilled` with *n* copies of a value) and the methods `get`, `set`,
`append` and `length`, typed per call by `BeDataType.ListType(element)`. Each language's existing converters read and
print them; Java arrays are lists too:

| | Python | Java | Snap |
| --- | --- | --- | --- |
| type | `list[int]` | `List<Integer>`, `ArrayList<Integer>`, `int[]` | `list[int]` in the `variables` header |
| new | `[1, 2]`, `[0] * n` | `new ArrayList<>(List.of(1, 2))`, `{1, 2}`, `new int[n]`, `Collections.nCopies(n, 0)` | `list`, `reshape 0 to n` |
| read, replace | `xs[i]`, `xs[i] = v` | `xs.get(i)`, `xs.set(i, v)`, `xs[i]`, `xs[i] = v` | `item (i + 1) of`, `replace item` |
| append, count | `xs.append(v)`, `len(xs)` | `xs.add(v)`, `xs.size()`, `xs.length` | `add … to`, `length of` |

Indices count from 0; Snap's positions are shifted where Snap is read and written. `new int[n]` holds the type's
default (`0`, `False`); `new ArrayList<>(n)` only reserves room, so it is empty, as in Java. Whole-number literals make
`int` lists; brackets after a declared name (`boolean prime[]`, `int xs[]` as a field or parameter) belong to the type,
normalized by the relevant pattern `java-array-brackets-after-name`. Java prints casts only where a `double` meets an `int` item or index. Indexing a value not known to be a
list stays unsupported (and is marked in the source). The interpreter keeps lists in a per-run store, so assigned and
passed lists are shared and changes show everywhere. Python's literal negative indices count from the end of a list
(`xs[-1]` is `xs[len(xs) - 1]`, Java `xs.get(xs.size() - 1)`): Python's lowering marks its indices
(`NeutralExpression.Index.fromEnd`) and the binder, which knows the receiver's type, rewrites them for lists only, so a
dictionary's key `d[-1]` stays the key; computed indices and receivers that would be computed twice keep the shared
meaning. Loops over lists are shared with sets and dictionaries ([below](#sets-and-dictionaries)). Not yet supported:
arrays of arrays, slices and removing items. `ListConversionSpec` and `CrossLanguageRoundTripSpec` cover lists.

## Sets and dictionaries

Sets and dictionaries are objects of the built-in classes `Set` and `Dict`, like lists
([`SetFunctionality`](../modules/core/shared/src/main/scala/it/evadid/vm/modules/SetFunctionality.scala),
[`DictFunctionality`](../modules/core/shared/src/main/scala/it/evadid/vm/modules/DictFunctionality.scala)), typed by
`BeDataType.SetType(element)` and `DictType(key, value)` (saved as `{"setOf": …}`, `{"dictOf": {"key": …, "value": …}}`).
Reading: Python literals and Java constructions in the lowerings (`NeutralExpression.SetOf`/`DictOf`), factories and
methods in the intrinsic themes `SetIntrinsics`/`DictIntrinsics`, bound by the receiver's type; Python's `in` is
`NeutralExpression.CollectionOperation(Contains, …)`, which the binder makes list, set or key membership.

| | Python (printed first) | Java (printed first) |
| --- | --- | --- |
| type | `set[int]`, `dict[str, int]` | `Set<Integer>`, `LinkedHashSet<…>`, `HashSet<…>`; `Map<String, Integer>`, `LinkedHashMap<…>`, `HashMap<…>` |
| new | `{1, 2}`, `set()`, `set([1, 2])`; `{"a": 1}`, `{}`, `dict()` | `new LinkedHashSet<>(List.of(1, 2))`, `new LinkedHashSet<>()`, `new HashSet<>(…)`, `Set.of(…)`; `new LinkedHashMap<>(Map.of("a", 1))` (more than ten entries `Map.ofEntries(Map.entry(…), …)`), `new LinkedHashMap<>()`, `new HashMap<>(…)`, `Map.of(…)` |
| set | `s.add(x)`, `s.discard(x)` (`s.remove(x)`), `x in s`, `len(s)` | `s.add(x)`, `s.remove(x)`, `s.contains(x)`, `s.size()` |
| dict | `d[k]`, `d.get(k, v)`, `d[k] = v`, `k in d`, `d.pop(k, None)` (`d.pop(k)`), `len(d)`, `list(d.keys())`, `list(d.values())` | `d.get(k)`, `d.getOrDefault(k, v)`, `d.put(k, v)`, `d.containsKey(k)`, `d.remove(k)`, `d.size()`, `new ArrayList<>(d.keySet())`, `new ArrayList<>(d.values())` |
| algebra | `c = a \| b`, `c = a & b`, `c = a - b` (`a.union(b)`, …); `a.update(b)` (`a \|= b`), `a.intersection_update(b)` (`a &= b`), `a.difference_update(b)` (`a -= b`); `a >= b` (`a.issuperset(b)`, `b <= a`, `b.issubset(a)`) | `c = new LinkedHashSet<>(a); c.addAll(b);`, … `retainAll`, … `removeAll`; `a.addAll(b)`, `a.retainAll(b)`, `a.removeAll(b)`; `a.containsAll(b)` |
| list | `x in xs` | `xs.contains(x)` |
| copy | `list(c)`, `set(c)`, `dict(d)`; `list(d)` is `list(d.keys())`, `set(d)` is `set(list(d.keys()))` | `new ArrayList<>(c)`, `new LinkedHashSet<>(c)`, `new LinkedHashMap<>(d)` |
| loop | `for x in xs:`, `for k in d:` (`for k in d.keys():`) | `for (int x : xs)`, `for (String k : d.keySet())` |

Loops over collections are one shared loop, [`BeForEach`](../modules/core/shared/src/main/scala/it/evadid/vm/code/controlStructures/BeForEach.scala)
(saved as `BeForEach`; neutral `NeutralStatement.ForEach`): the items of a list or set, the keys of a dictionary, in
order; the binder decides by the collection's type, and a value not known to be a collection stays unsupported. The
loop's variable is the one of its scope, else a new one of the items' type; Python keeps it after the loop, so Java
writes a variable that exists before the loop or is read after it as a fresh loop variable copied into it
(`for (int x2 : xs) { x = x2; … }`, declared with the type's default), which the reader reads back. Snap writes and
reads loops over lists as `for each item in list`. Copies of computed collections are the intrinsics `ListFrom`,
`SetFrom` and `DictFrom` (themes `ListIntrinsics`, `SetIntrinsics`, `DictIntrinsics`; neutral
`CollectionOperation(ToList | ToSet | ToDict, …)`), Python's `del d[k]` is the dictionary's removal.

Shared meaning: sets and dictionaries are mutable and keep insertion order (also when printed and iterated; Java writes
`LinkedHashSet`/`LinkedHashMap`, though the entries of `Map.of` and the items of CPython's sets come in their own
order, so only order-independent uses of those agree everywhere); items and keys are
numbers or text; removing a missing item or key does nothing (also `del d[k]` and `d.pop(k)`, which Python would stop
for); reading a missing key stops the run (Java's `get` would give `null`); changing a collection's size while a loop
iterates it stops the run (Java and, for sets and dictionaries, Python fail; Python would go on over a list).

Set algebra ([`SetFunctionality`](../modules/core/shared/src/main/scala/it/evadid/vm/modules/SetFunctionality.scala)):
the intrinsics `SetUnion`, `SetIntersection`, `SetDifference` make a new set in the receiver's order and leave the
operands unchanged; `SetAddAll`, `SetRetainAll`, `SetRemoveAll` change the receiver in place (also with a list's items),
`SetContainsAll` tests containment. The binder reads Python's operators by type: only on two sets (other collections
stay unsupported, values of unknown type keep the number operators); `a op= b` (neutral `CollectionOperation(Update(op),
…)`) changes a set in place and is `a = a op b` otherwise. Java has no expression for a new set, so the new-set
operations are only the whole value of an assignment `c = a | b` whose right set neither reads `c` nor calls functions
(`SetFunctionality.placed`); Java writes it as a copy and the in-place operation, which the binder joins again
(`SetAlgebraStatements`), also Python's `c = set(a)` followed by `c.update(b)`. Elsewhere (`len(a | b)`, `return a | b`)
it is unsupported with a reason. `b <= a` and `b.issubset(a)` evaluate `a` first as `a.containsAll(b)`, so they need
operands without calls. Not supported: the symmetric difference (`^`, `^=`, `symmetric_difference`: Java's sets have
none), strict subsets (`<`, `>`), `d.get(k)` without a default (its missing value `None` has no shared form) and
deleting list items. Snap has no sets, dictionaries or copies of computed lists: converting such a program to Snap
fails with a reason.
`SetDictConversionSpec`, `SetAlgebraConversionSpec`, `CollectionIntrinsicsSpec` and the JVM `SetDictExecutionSpec` (javac
and CPython) cover them.

## Loops

`NeutralStatement.countingLoop` lowers both languages consistently: unused literal
counters become `BeRepeatNr`, unit steps become inclusive `BeFor`, and other steps
become initialization plus `BeWhile`. The shared pattern `WhileToCountingFor` turns a while loop that counts with a
variable of its own scope (set right before the loop, changed only by its last statement, used nowhere else) into such
a counting loop in every language. Empty literal ranges remain empty; mutable
bounds/counters must preserve their original behavior. `CountingLoopSpec` and
`ParsedStructureSpec` cover these decisions.

A counter has a type like any variable: Java's declared one (`for (double d = 0; …)`), else `int`, as Python's
`range` counts with whole numbers, or the type of a variable already visible (an assignment before the loop). Python
cannot annotate a counter, so a `float` one is declared just before the loop (`d: float`); Snap keeps it in the header
of its scope, and an untyped Snap counter prints as `double`. Python and the interpreter leave the counter at its last
value, which Java cannot do with a loop's own counter: when the variable exists before the loop or a later statement
reads it, Java declares it before the loop (`int j = 0;`, as Java needs a value) and counts with a fresh counter copied
into it (`for (int j2 = 0; …) { j = j2; … }`), which the reader reads back as the loop over `j`. Snap saves every
variable with a value (its first literal one), which reads back as a starting assignment only where the program needs
one: not for a variable that its first statement using it sets (an assignment that does not read it, or a loop's
counter), so `int x = 3;` after other statements stays a single assignment. `JavaCompilationRoundTripSpec` compiles
these forms.

## Modules and the shared interpreter

`BeModule[C]` owns typed library calls, intrinsic identities and dependency definitions
for the turtle and console output. `BeProgramInterpreter` executes startup or calls one
function (`ProgramEntry.Call`) with numbers and new lists (`ProgramArgument`), recording
module calls in order, the lists the call received as they end up and the reads and changes
on the first one (`ListCommand`). Expression calls run before their consumer; boolean
operators short-circuit and recursive calls isolate locals.

```scala
state.toBeExpression.moduleCommands(BeModules.Turtle)
run.completedModuleCommands(BeModules.Turtle) // refuses partial executions
```

`turtleCommandExecutionInfo`
provides the shared turtle status and commands used by drawing and grading.

## Types of untyped functions

`ParsedTypeInference` combines call-site and usage evidence for unannotated parameters
(of functions, methods and constructors; an instance field assigned from a parameter takes its type)
and return values. Explicit annotations survive; conflicting evidence remains `Any`
(Java `Object`). Compatible integer and decimal evidence widens to `Numeric`. Snap's type headers retain the distinction.
A function only tests call (`sortiere(liste)`) has no call site to learn from, so its list parameters are annotated
(`def sortiere(liste: list[int]):`); otherwise they are untyped and cannot be indexed.

## Functions that return a value

Declared results round-trip between Java and Python. Snap uses reporter/predicate
blocks, with `report` ending the function. Unused reporter results, bare returns and
undeclared return types without a supported Snap form are rejected. See
`ReturningFunctionConversionSpec` and `ParsedTypeInferenceSpec`.

## Overloads

As `BeDefineFunction`s, functions and methods of one name are told apart by their number of parameters: Java's
overloads read as distinct functions, and each call binds to the overload of its number of arguments (the binder's
`SymbolTable` and `CallBinding`, `ParsedTypeInference`, the interpreter). Overloads of as many parameters
(`area(int)`, `area(double)`) and constructor overloads (Python has one `__init__`) are unsupported parts at their
declarations (`JavaUnsupported.overloads`), as is a Python `def` replacing one of its name with other parameters.
Java writes overloads natively; a Snap block's spec holds its inputs (`draw %size`, `draw`), and the meta information
keys an overloaded block's signature by name and count (`draw/1`, `SnapMetaHeader.functionKey`). Python has one
function per name: the writer (`PythonOverloads`) keeps the name for the overload of fewest parameters and writes the
others as `name_<count>` (a name the program does not use), noting each as a writing message; the module meta
information maps the written names back (`ModuleMeta.overloads`, `{"draw_1": "draw"}`), applied by `Pipelines.withMeta`,
so Java → Python → Java keeps the tree and text. `OverloadedMethodsSpec` checks the round trips and runs.

## Unfinished and unsupported source

`BeExpressionUnparsable` retains unreadable source; `BeExpressionUnsupported` retains
recognized constructs without a shared form, with a reason. Native editing preserves both.
The syntax trees hold the program as written, also what has no shared form: in Java interfaces, enums,
records, annotations, generic types and methods, `throws`, varargs, `instanceof` and patterns, `super`,
anonymous classes, labels, `assert`, try-with-resources; in Python `with`, `match`, comprehensions,
lambdas, slices, `*args`, decorators with arguments, unpacking, `yield`, type aliases, prefixed strings.
Only broken text is a node of its own (`JavaUnparsable`, `PythonUnparsable`). The adjusting step after the
normalizing patterns decides what has no shared form
([`JavaUnsupported`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/javacode/JavaUnsupported.scala),
[`PythonUnsupported`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/pythoncode/PythonUnsupported.scala),
applied by `AdjustJavaUnsupported` and `AdjustPythonUnsupported`: the Adjusted layer of
[the layered pipeline](../tmp/pipeline-refactor/LAYERED_PIPELINE.md)), so editors and class diagrams read every
declaration from the syntax tree. `JavaUnsupportedSyntaxSpec` and `PythonUnsupportedSyntaxSpec` list the constructs.
The Java and Python node families are typed by their layer
([`Phase`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/Phase.scala): `JavaStatement[Parsed]` …
`PythonStatement[Adjusted]`), and each layer change is a total `PhaseRewrite`. Normalizing (`NormalizeJava`,
`NormalizePython`) removes the Parsed-only shorthand: `x op= y` becomes `x = x op y` (Java's `/=` and `%=` keep their
narrowing as `JavaNarrowed`; Java's unsigned `>>>` is unsupported), Java's statement increments become assignments and
Python's `a < b < c` becomes `a < b and b < c`. Adjusting (`AdjustJavaUnsupported`, `AdjustPythonUnsupported`) removes
the nodes that never have a shared form, which exist only up to Normalized, so the lowering matches only what it can
represent. Nested functions, overloads of as many parameters ([overloads](#overloads)) and Java object-method
overrides remain placeholders: the shared model does not provide their scope or dispatch semantics.
Readable code never fails reading: what the lowering or the binder cannot represent (a local hiding a module field,
program arguments, further `main` methods, instance members beside a start, types such as `char`, calls that do not
bind) becomes an unsupported part at the smallest statement or expression (`UnsupportedPartsSpec`).
Cross-language conversion rejects the first such construct with its category and
available source location, rather than returning a partial program. Malformed XML
fails syntax validation. Drawing stops at placeholders. `IncompleteSourceConversionSpec`
checks every language pair.

## Entry points and empty programs

A program starts with its entry function ([`EntryFunction`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/printing/EntryFunction.scala)):
a parameterless `main` that startup defines and calls once, last. Variables keep their place on every route: startup's
variables are the program's (Python module variables, Java's static fields of `Main`), and the entry function's are
locals of `main`. Readers build it from each language's start:

| | Python | Java | Snap |
| --- | --- | --- | --- |
| entry function | `def main()` + final `main()` | `main(String[] args)`; loose code (`.jsh`) is a snippet of it | the green flag script |
| program variables | module variables | static fields of `Main` (also `static` loose declarations) | project variables a custom block or loose script uses |
| locals of `main` | `main`'s variables | `main`'s variables, loose declarations | all other project variables |

A program has one `main`, its start: a further Java `main` of other parameters is a helper function (an
[overload](#overloads)), and Python defines it once. A `main` that is no entry function (it takes parameters, or is not called once, last) prints in Python and Snap,
but Java, whose `main` is the start, rejects it. An empty `main` starts nothing, so an empty program stays empty.

Printers follow this structure. `ModuleLayout` places startup's definitions (classes, functions, declared variables,
first literal assignments) in [definition order](#python-definition-order), never sorted by kind, and the rest in
`main`; Java keeps that order among `Main`'s members, and Python writes its classes among the module code
([`WrittenProgram.classesAt`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/writing/LanguageWriter.scala)).
Python prints `def main():` with startup's other statements, whose module variables it declares `global`, before the
entry function's body; Java prints them in `main(String[] args)`. Snap has no functions to start a program: its writer
dissolves the entry function into the green flag (`EntryFunction.lowered`), so its locals become project variables, and
its reader builds it again. Snap keeps every program variable as a project variable, so its meta information marks the
program's own ones (`VariablePosition.Program`, in the scene header entry), and they stay global through Snap. A program variable that startup sets before anything can read it is
declared there rather than by Snap's saved value: a literal value initializes it where the program declares its variables,
a computed one keeps its place after a typed declaration (`static List<String> names;`). Only a
project variable without that mark, as one made in Snap, falls back to the rule above: global when a custom block or
loose script uses it, else a local of `main`. A block's script variable hides a project variable of its name, as in
Snap, and a function's local hides a module variable of its name. Unit tests run the program with its entry function
dissolved, so they read its variables.

Each detached Snap script becomes its own reserved, uncalled function (`unused_code`,
`unused_code_2`, … in Python; `unusedCode`, `unusedCode2`, … in Java; see `BeProgram.unusedCodeName`)
and exports as a separate loose script, so scripts are never merged. A single Java or Python text keeps them as these
functions; an archive writes them as a module of their own ([project formats](programming-project-formats.md#writing-a-project)). Empty source remains an empty program across all conversions, including
a green flag in Snap. `StructuredProgrammingStateSpec` tests these contracts.

Language-specific spellings are printer concerns: Snap slots hold a string's text (never its
quoted literal), `join`/`say`/`pick random` map to text `+`, printing and the shared `random()`
built-in, and Java uses `Math.*` where Python imports from `math`/`random`.
`NativeSnapRoundTripSpec` runs a project saved by native Snap through Python and Java.

### Python definition order

Python runs a module from top to bottom, so where a definition stands matters: a class body reading `DEFAULT` fails
when `DEFAULT = 5` comes later. `BeExpression` lists definitions apart from the statements that run and has no such
order, so writing Python, and joining classes to Python's module code in the editors, must pick one.
[`DefinitionOrder`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/DefinitionOrder.scala) is that one
rule: imports lead, then the definitions (imports, `def`, `class`, assignments to a name whose value calls nothing) as
one block, then the script statements, each keeping its relative order. It is one linear pass, without a dependency
graph: a definition stays among the script statements, and its names join the script's, when its definition-time code
(bases, decorators, class-level values and annotations, default values; not bodies) or its own name meets a name an
earlier script statement bound or used, when it binds a name again, or when, after a script statement, it calls a
module function or has decorator arguments. So after `n = int(input())`, `class Grid: size = n` stays where it is.

The writer orders the `BeExpression`'s statements by it (`ModuleLayout`: a definition that stays keeps its place in the
module, a variable's value moves to `main`); the editors order the Parsed tree's (`ParsedProgram.definitionOrder`,
`PythonDefinitionOrder`), where `ProgramOwners.joinedWritten` joins added classes. Python's module code is one owner of
the structure editors; on both sides of a class its pieces are shown joined, and text typed where they meet could belong
to either. So an opened answer of that shape is put in definition order once (`ProgramOwners.inDefinitionOrder`),
written as a TEMPORARY answer
([definition order on opening](code-component-editor-commits.md#commits)):

```
as typed          in definition order
print(1)          class Box:
class Box:            pass
    pass          print(1)
print(Box())      print(Box())
```

### Main methods

A program's main methods are where a run can start (the green flags of the class diagram and the editor gutter).
`ProgrammingStateConverter.mainEntries(raw)` lists them as [`MainEntry`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/MainEntry.scala)s
(`path`, a [`StructurePath`](#conversion-analysis) such as `[class Second, function main(String[])]`, `module`, and
the definition's `span` as `definitionPaths` gives it, from its signature, where the flag sits: Java's after any
annotations, `JavaMethodDef.signature`, Python's `def` line after any decorators, `PythonFunctionDef.signature`), in
program order, from the cached layers:

- Java (decision D7): each class whose global script `MoveMainMethodsToGlobalCode` makes, at the method it starts
  (`startOf`: `static void main(String[])`, else a static parameterless `main`); an instance `main` never counts.
  Several mains are several global scripts: the first one's start is the entry function, later ones' the uncalled
  `main2`, `main3`, … (`JavaToNeutral.startName`).
- Python: at most one, the function the module code starts: its last statement besides comments and imports, on the
  Normalized layer (a main guard is module code), calls a module function `main()` or a module class's `main`
  (`Main.main()`) without arguments. A `main` the module code does not start last is no main method.

A run starts at the first main unless another one is chosen: `withEntry(raw, path)` is the shared tree with startup
calling the chosen start last instead of the entry function (`EntryFunction.startingAt`, a pure selection), so the
other mains do not run; their scripts' fields are still initialized. The interpreter (`ProgramAnalysis.turtle`) and
the Python a run executes (`ProgramAnalysis.python`, written by converter 3) both start from it; a Python state runs as
written, as its only main is its start. A first class that overloads `main` (calling a `main` from its start) cannot
name its start `main`: alone it runs the start as startup code; beside later mains its start is the entry function
`main1`, so choosing another main skips it (`JavaToNeutral.firstStartNames`).

## Project downloads

The editor's download ([`ProjectDownload`](../modules/client/src/main/scala/it/evadid/homepage/webElements/download/ProjectDownload.scala))
is Layer 0's writing API: `ProgrammingStateConverter.toBytes` in the format of the state's language — `BlueJ(title)`
for Java, a single source file for Python (`.py`), Snap (`.xml`) and Eva (`.evacode`, the shared tree's
`ProgrammingState.serializer` JSON) — saved as `InfoUtil.downloadName` (time, then subject) plus the format's
extension; archive entries carry the download time. When nothing is saved, the failed step's message (localized; a
`ProjectError` fails the packing step) is shown beside the button. `ProjectDownloadSpec` pins every language's download
in a reference file.

### Project imports

The Import button beside it ([`ProjectImportDialog`](../modules/client/src/main/scala/it/evadid/homepage/webElements/download/ProjectImportDialog.scala))
opens a modal dialog with a file area (chosen or dropped) and a code area; the last one used is previewed and
imported. Core logic is [`ProgramImport`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/ProgramImport.scala)
(`ProgramImportSpec`), using only the public converter API:

- **Reading:** a file through `readProject` in the format of `ProgrammingProjectFormat.forFileName` (a ZIP as `BlueJ`,
  whose reading also takes an archive with its manifest at the root); pasted code as one module (`readText`). One Java,
  Python or Snap module becomes a state by converter 1 (`readState`), an `.evacode` file by the state's serializer, other
  programs (BlueJ's several classes, a `.jsh`) by `toBeExpression(raw)`; Java modules that are a library's class verbatim leave
  as that library, as in `readState`.
- **Detection** (`ProgramImport.detect`, when "Detect automatically" is chosen): text starting with `<` whose XML holds a
  Snap project is Snap; otherwise Java or Python, whichever parse step leaves fewer unparsable nodes in the Parsed layer
  (`SourceView.unreadable` of the text as `readState` reads it); later layers (parts without a shared form) do not count.
  Ties go to the answer's language if Java or Python, then Java. The detected language is shown and can be overridden.
- **Libraries:** the state depends only on the libraries of the exercise's starting answer (`EvaEditorEnvironment.startingAnswer`,
  so libraries an answer gained later don't widen it); those it holds or calls beyond them (`calledLibraries`) are
  listed as not provided, never added.
- **Preview and import:** in a Future, debounced: the language, `unsupportedParts`, the relevant reading changes and
  what converting to the answer's language does (`conversionAnalysis`, listed as a language tab lists it). A blocked
  conversion disables Import. Import writes `convertToLanguage(state, answer's language)` to Eva's answer Var as a MAJOR
  change, like a language switch; Cancel and Escape change nothing.

## Applied patterns and diagnostics

Every conversion returns a [`PipelineResult`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/PipelineResult.scala):
the output or the failing step, and every step's diagnostics in step order. Each step's `PipelineStepInfo` names its
`PipelineLayer` (Raw, Parsed, Normalized, Adjusted, LanguageIndependent, BeExpression, Writing), so `byLayer` groups
them by layer, then step. A diagnostic's kind is a `Message`, a `Loss` (the output behaves differently;
`losesFunctionality`) or an `AppliedPattern(patternId)`; `messages` leaves the patterns out. `convertToLanguage`
returns the result of the target state: reading's diagnostics (when it goes through the shared tree; Java's lowering
reports its fixed-width integers as a loss), then the target writer's step with what the language cannot hold
(`LanguageWriter.diagnostics`: Snap drops comments), which fails at a part kept as written in another language.

Every pattern has a stable `PatternId`. A same-layer pattern is its own step (step id = pattern id); a `PhaseRewrite`
reports each kind of change under its own pattern (`patterns`). Every Java and Python syntax node has an
[`Origin`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/Origin.scala): `Source(module, span)`
when read, or `Replaced(pattern, of)` when a pattern creates it in place of another node, so its `span` still points at
the source. Each step returns what its patterns replaced (`replacedLocations`) as diagnostics; `AppliedPattern.from`
(`PipelineResult.appliedPatterns`) reads them back, and the [conversion analysis](#conversion-analysis) locates them by definition for editors. There is no second pass over the
patterns, and patterns have no inverse: writers write the form they produce. The neutral layer and the binder keep only
spans, so their locations have no module.

Each frontend declares its layers' patterns as one ordered list (`LayerRewrites`: patterns on the previous layer's
trees, the phase rewrite, patterns on the new layer's trees); `ProgrammingStateConverter.readingPatterns(language)`
lists them, in this order, each with its relevance:

| Reading | Layer | Patterns | Relevant |
| --- | --- | --- | --- |
| Java | Normalized | `java-compound-assignment`, `java-increment`, `java-array-brackets-after-name` (`int a[]` is written `int[] a`) | yes |
| | | `java-move-main-methods-to-global-code` | no: how Java holds a program's start (the user's decision) |
| | Adjusted | `java-text-comparisons-to-operators` (`s.isEmpty()` is written `s.equals("")`), `java-unsupported-statement`, `java-unsupported-expression` | yes |
| | Language independent | `intrinsics-read-java`, then the shared `neutral-while-to-counting-for` | yes |
| Python | Normalized | `python-augmented-assignment`, `python-comparison-chain`, `python-remove-main-guard` (written without the guard) | yes |
| | | `python-print-to-error-stream` | no: written back as `print(…, file=sys.stderr)` |
| | Adjusted | `python-unsupported-statement`, `python-unsupported-expression` | yes |
| | Language independent | `intrinsics-read-python` (`pow(a, b)` is written `a ** b`), then the shared ones | yes |
| Snap | Normalized | `snap-variable-getter` | no: the same variable block |
| | Adjusted | `snap-intrinsic-helper-definitions` | no: the writer adds them again |
| | | `snap-timed-speech`, `snap-unsupported-block` | yes |
| | Language independent | `intrinsics-read-snap`, then the shared ones | yes |

**Relevance.** Every pattern declares whether its change is relevant (`ReplacementPattern.relevant`,
`PatternInfo.relevant`): whether it alters how the student's source looks once committed or written back in its
language. An unsupported part is relevant: only its own language keeps it, as text. Applied-pattern diagnostics carry the
flag (`PipelineDiagnosticKind.AppliedPattern(pattern, relevant)`); the [conversion analysis](#conversion-analysis) keeps
only relevant ones as changes, so only they are noted, warned of and held back from automatic commits
([commits](code-component-editor-commits.md)). Every application stays in the step diagnostics.

Snap's patterns ([`SnapPatterns`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/snapcode/SnapPatterns.scala))
report blocks, not spans: their applied patterns have no location. `snap-unsupported-block` reports each unsupported
block with its reason before adjusting fails. `ConversionDiagnosticsSpec` and `SnapPhasesSpec` pin these lists and flags.

Diagnostics students see carry their text in English and German (`PipelineMessage`, a `LanguageMap`); editors show them
in the page's language (`environment.humanLanguage`), also a blocked conversion's reason.

## Reading text as written

Outside `vm/conversion`, text is read only through `ProgrammingStateConverter`. A program's text is read with
`readText` and then `read`/`toBeExpression`, its Parsed layer with `parse`, and a state with `readState`. Editors and
analyses read a single text with `source(text, language)`, which gives a
[`SourceView`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/SourceView.scala) and no syntax tree. The
view holds the text's declarations, the spans the grammar cannot read, and whether brackets, strings and comments close
(`balanced`). It also gives the code of a range without comments (`code`), tells whether a range holds only
comments and whitespace (`onlyTriviaAround`) and lists the text's `definitions` with their paths and spans, as
`definitionPaths` names those of a program's modules. Snap XML is read with `snapDocument`.

- **One route for both text languages.** [`Pipelines.TextReading`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/Pipelines.scala)
  defines reading as written once, generic over the text frontend; `Pipelines.java` and `Pipelines.python` are its
  instances and differ only in their frontend, how their Parsed program is held (`ParsedProgram.Java`/`Python`) and
  their UML builders (`views.JavaUmlClasses`/`PythonUmlClasses` per text, `JavaUmlDiagram`/`PythonUmlDiagram` per
  state). From the frontend's `parse` (trees cached per module text): `parsed`; `declarations` (one `Declared` per
  text, cached) and on it `umlDiagram`; `sourceView` (cached per text, its declarations read when asked); and
  `definitionPaths`, each module's `sourceView` definitions. A program reaches its reading through one dispatch
  (`textModules`, composing `Pipelines.parse`, `rawComparable` and `definitionPaths`, each listing both languages'
  steps; `textToNeutral` for `UnsupportedPart.of`), a text through its language (`textReading`: `source`,
  `umlDiagram`, library stubs' boxes through `libraryClasses`). No other code picks `Pipelines.java` or `python` by
  language.
- **One lexer.** [`layer.CodeLexer`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/CodeLexer.scala)
  holds both grammars' tokens. It also checks the closure, trivia and comments of text the grammars cannot read.
  `JavaLexer` holds only the Java grammar's keyword and name rules on top of it. There is no token-level structure step.
- **Unfinished and invalid text.** It stays in the Parsed layer as unparsable nodes: Java's per statement, or one
  placeholder at the offset where an input limit stops reading (`JavaInputLimits`, a character scan before the grammar
  runs: the grammar lexes inline, so there is no token stream to bound instead). Later layers keep them as placeholders
  and never drop them.
- **Owners and definitions.** One way each: the structure editors' owners (Java's classes with the text before them,
  Python's classes and module code) and the ranges they are read from come from the program's Parsed layer
  (`ParsedProgram.classes`, which names an unfinished Java class by its header; `ProgramOwners`); a definition's path
  and span within a text from `SourceView.definitions` (`StructurePath.definitions`). Editing an owner replaces only the
  range it was read from (`ProgramOwners.written`), so the rest stays as written; owners added or removed are joined
  anew, Python's classes in [definition order](#python-definition-order). The written text tells where each owner's
  pieces lie (`ProgramOwners.Written`), which places the editors' fragments, marks and flags.
- **Libraries and models.** Java and Python library definitions are masked with spaces before parsing, so source
  offsets are preserved. Typed models enter converters directly: a `SnapScalaModel.Document` is never written to XML to
  be read again.
- **Snap's reader.** `snapcode.SourceParsing` keeps one `SnapSource` per text. Its lazy steps are the XML structure,
  the document and the TurtleStitch project (with the blocks that have no shared form); the shared tree is read only by
  Snap's route ([below](#intrinsics-and-corpus-checks)). Snap XML keeps its lexical spelling and unknown extensions, and
  DTDs are never resolved.
- **Declarations.** `layer.Declarations[T]` reads one `ProgramDeclarations` from each language's Parsed tree, and only
  `conversion.views` inspects declaration nodes. `functions` are module functions; `allFunctions` also includes methods
  and nested functions. `JavaMethodEditing` and `PythonMethodEditing` locate and replace members on these
  declarations: `syntaxSpan` for structural comparisons, `span` (whole lines in Python) for replacements.
- **Positions.** Python's grammar reads a normalized text (`PythonSourceText`: tabs, dedenting, line endings, joined
  logical lines) whose map back to the original offsets gives every node its span as written. Function definitions
  carry their spans into binding (`ReadProgram.sourceFunctions`). Positions are never recovered by searching for
  source fragments.
- **Readers outside the package** see no trees. The flowchart gutters chart `controlFlow` (Python's read with the
  program's dependencies, which decide what binding supports; Java's support is syntactic); the located source
  warnings (`vm.analysis`) place `uses`, `unsupportedParts`, `SourceView.unreadable` and Java's `redeclaredLocals` (a local
  declared again while one of its name is in scope, JLS 6.4: a warning only, reading assigns the earlier local); `ProgramEntryPoint` opens
  Java at the `mainEntries` paths. Of the Java and Python steps, only those `vm` code outside `conversion` must see
  stay `private[vm]`:
  feedback's `PythonSourceFacts` (read from the unmasked tree by `views.PythonSourceFactsReading`) and the writer and
  diagram `vm` tests use (`BeToJava`, `PythonUmlDiagram`).

Tests: `SourceViewSpec`, `SourceTextSpec`, `SourceBindingSpec`, `LocatedSourceWarningsSpec`, `SnapSourceSpec`,
`PipelinesSpec`.

## Conversion analysis

`ProgrammingStateConverter.conversionAnalysis(state, targets)` tells editors before a switch what converting does
([`ConversionAnalysis`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/ConversionAnalysis.scala)):
`reading`, the patterns reading a Java or Python state into the shared tree applied (on the cached `read`; not its
losses), and per target a `TargetConversion`: `Blocked(error, message)` (the reason in each language) when `convertToLanguage` fails, `Lossless`
without diagnostics, otherwise `WithChanges` with reading's and the writer's diagnostics. Applied patterns whose change is
not [relevant](#applied-patterns-and-diagnostics) are left out of both: they are no changes. Each `ConversionChange` keeps
its layer, step, kind and message, the span it was reported at (`location`; module-less spans lie in the only text
module) and the path of the innermost definition holding it. `intrinsics` ([`IntrinsicLine`](#libraries-and-built-ins))
are information, no change. It is serializable with literal tags (`blocked`,
`lossless`, `with-changes`) and runs in the page's analysis worker (`WorkerCommands.conversionAnalysis`).

A [`StructurePath`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/StructurePath.scala) names a
definition by its enclosing definitions, outermost first: `StructureDefinition`s of a `StructureType` (`module`,
`class`, `function`, `variable`) with the identifier as written and, in Java, the parameter types that tell overloads
apart, e.g. `[class Main, function draw(int)]`. Paths do not shift when other text changes. Python's module code is
`[module __main__]` and holds the module's functions and variables. `definitionPaths(raw)` lists a program's
definitions with their spans (each module's `SourceView.definitions`); class diagram entries carry their path
(`UmlClassDiagram.entityOf`), and the changes within a definition are those whose path `startsWith` it.

## Intrinsics and corpus checks

Snap reading enters its Parsed layer only by `SnapFrontend.parse` (a document and its meta information; a program's
Snap module is first read to them by `snap-state`, `SnapFrontend.fromModules`), reads on by `Pipelines.snapFromParsed`
(`normalize → adjust → lower`), then by the same language-independent reading and `bind` step as every language
(`Pipelines.snapToBe`; a program's Snap module goes through `rawToBe`). Its native node family
is unchanged between phases; `SnapProgram[P]` fixes their order. Normalization is currently an identity: native blocks
are canonical Snap syntax; the writer plans its custom blocks itself (`SnapRendering`). `SnapUnsupported` owns structural support
checks; lowering validates local type constraints once project-variable inference has typed the variables, and otherwise
only translates adjusted projects. Script positions on the canvas have no shared form: a written project lays its
scripts out anew.

`vm/conversion/intrinsics` registers text, list and math meanings; the ordinary binder, writers and bounded interpreter
implement them. Text positions and list positions count from zero, missing list searches return `-1`, splitting uses a
nonempty literal separator and keeps empty pieces, random integer bounds are inclusive, and rounding uses
`floor(x + 0.5)`. `None` is distinct from zero and empty text. Static analysis deliberately refuses random draws.
Snap uses native blocks plus small reporters for trim, literal splitting, containment, π and a removed item's value;
list deletion without a result remains a command. Invalid positions and empty separators are outside this shared subset.

The Java/Python corpora in `vm/conversion/roundtrip` test normalized trees, writing fixpoints, interpreter behavior and
preserved placeholder text, in each program's own language and through the other (`CorpusRoundTripSpec`).
`ExternalExecutionSpec` also runs the exported programs with `javac` and `python3`, each language's programs in one
bounded run. Java mains are module code; `print(a, b)` through Java becomes one joined text. Unsupported
declarations carry their definition's name and kind so they keep their module position without writers parsing source.
Native Snap fixtures and `tools/dev/snap-conversion.browser.test.mjs` check the bundled runtime too.
