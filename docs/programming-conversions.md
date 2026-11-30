# Programming conversions

## Hard rule: three converters, one implementation each

There are exactly three kinds of converters, and exactly **one implementation of each kind per language**:

1. **Raw → state**: text in a language becomes that language's state. `ProgrammingState.fromRaw(text, language)`
   dispatches to `ProgrammingStateJavaStructured.fromRaw`, `ProgrammingStatePythonStructured.fromRaw` or
   `ProgrammingStateSnapScalaModel.fromRaw`; nothing else turns text into a state.
2. **State → `ProgrammingStateBeExpression`**: each language's one parser (`ProgrammingStateDerivations.expression`).
3. **`ProgrammingStateBeExpression` → state**: each language's one printer, read back by converter 1
   (`toJavaStructured`, `toPythonStructured`, `toSnapScalaModel`).

There are no direct language-to-language converters (no Python → Snap, Java → Python, …): every conversion and every
execution in another language goes through `BeExpression`. **`BeExpression` is the single source of truth**: behavior is
the same whatever the source language, and what `BeExpression` cannot represent is not supported. **Everything a
`ProgrammingStateBeExpression` holds must survive every round trip to any other language and back**; a loss is a bug in
that language's parser or printer, tested by round-trip specs (e.g. `CrossLanguageRoundTripSpec`).

States carry their `usesDependencies` (`getDependencies`): `fromRaw` detects the libraries text calls — also when it
does not compile — plus optional `allowedDependencies`; edits (`withClasses`, `withSource`) and all three converters keep
them. Views such as the UML diagrams read them from the state instead of re-analysing the code.

```
raw text → (1) → language state → (2) → BeExpression → (3) → language state
```

Each immutable state owns `ProgrammingStateDerivations`, shared by views and graders.
`convertToLanguage` returns a structured target state plus diagnostics; the texts `toJavaCode`, `toPythonCode` and
`toSnapXml` print a state. See [source parsing](source-parsing.md) for the single textual entry point.

| Responsibility | Location under `vm` |
| --- | --- |
| Source stages for Java, Python and Snap | `parsing.source` |
| Shared Java/Python model and binding | `conversion.parsed` |
| Language adapters | `conversion.javaexpression`, `pythonexpression`, `snapexpression` |
| Printers and module layout | `conversion.printing`, `expressionjava`, `expressionpython`, `expressionsnap` |
| Class hoisting / structured states | `conversion.structured` |
| Lossless Snap XML writer / program mapping | `conversion.snapmodelxml`, `turtlestitchexpression` |
| SQL blocks | `conversion.sqlblocks` |

The offered Turtle commands are the shared subset in `TurtleCommand.turtleClass`, with real Python `turtle` names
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
`short`, `byte` and Python `int` become `BeDataType.Int` and print as `int`, Java `double`/`float` and Python `float` become
`Numeric` (`double`/`float`); inferred types of unannotated Python stay `Numeric`. Java keeps integer division and
remainder; true division of two whole numbers prints as `(double) a / b`, which the parser reads back as division. The
shared numeric type has no fixed width, so `int` overflow is not preserved (conversions warn). Snap shows the truncation
`int(x)` of a repeatable number as `sign of x × floor of (abs of x)` and reads that pattern back as `int(x)`, so
whole-number division keeps truncating towards zero (`-7 / 2` is `-3`) through Snap. Snap has no types; its code-mapping headers,
which Snap loads and saves unchanged and shows only with its hidden codification setting, keep them
([`SnapTypeHeaders`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/snapexpression/SnapTypeHeaders.scala)):
every function and every variable keeps its type in the header of the scope that owns it. A function's type is its
custom block's signature (`def koch(laenge: float, tiefe: int) -> int:`); a variable's is one `name: type` line, under
that signature for the block's own variables (script variables and loop counters), and in the scene's `variables`
header for the program's variables wherever startup first assigns them (also in branches, loops and detached
scripts). A block variable declared `int` takes only whole numbers: assigning it a fractional value in Snap rejects
the conversion. Missing or damaged entries are ignored, so projects from Snap's own editor read numbers as `float`.
Variables start with their type's default (`0`, `False`, `""`) where Snap needs a value; the writer's guard around a
one-way loop with computed bounds reads back as that loop. `NativeSnapFormatSpec` checks that the bundled
editor keeps them. Names compare by their
parts (`Main` and `main` are one name), so Python prints no `main` entry function for a program with a class `Main`. The Java parser's input
is bounded by `JavaInputLimits`. Snap rejects object features without a supported representation. Source frontends own interpretation and
validation, printers own syntax: unsupported features are rejected or represented explicitly,
never silently dropped, and UI components do not duplicate conversion dispatch. Extend supported
subsets with semantic round-trip tests, not alternate interpreters or source replay.

## Libraries and built-ins

`BeIntrinsic` identifies built-in behavior independently of names. `BeDependency`
holds library definitions; `KnownDependencies` supplies them. Printers add required
libraries, and parsers mask only exact definitions (ignoring layout). Edited copies
remain user code. `JavaSpelling` owns Java operator/built-in spellings in both directions.

Unresolved paths bind to `BeUnknownDependency`: for example, `System.out2.println(x)`
requires a root `System`, an `out2` attribute and its receiver's method. Generated
stubs make the exported structure compile; they do not implement unknown behavior.

### Exercise environments

`ProgrammingEnvironment` selects available libraries. `state.inEnvironment(env)`
shares derivations for that environment; ordinary state projections use all libraries.
Exercises pass their environment to graders, Eva conversions and worker analysis.
Language operators/built-ins always exist; unavailable library calls bind as unknown
code. Snap's palette controls available blocks. See `ProgrammingLibrary` and
`ProgrammingExerciseEnvironment` for library names and exercise defaults.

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
`int` lists; Java prints casts only where a `double` meets an `int` item or index. Indexing a value not known to be a
list stays unsupported (and is marked in the source). The interpreter keeps lists in a per-run store, so assigned and
passed lists are shared and changes show everywhere. Python's literal negative indices count from the end
(`xs[-1]` is `xs[len(xs) - 1]`, Java `xs.get(xs.size() - 1)`); computed indices keep the shared meaning. Not yet
supported: arrays of arrays, slices, removing items and iterating with `for x in xs`. `ListConversionSpec` and `CrossLanguageRoundTripSpec` cover lists.

## Loops

`ParsedStatement.countingLoop` lowers both languages consistently: unused literal
counters become `BeRepeatNr`, unit steps become inclusive `BeFor`, and other steps
become initialization plus `BeWhile`. Empty literal ranges remain empty; mutable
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
for Turtle, NumberList and Sudoku. `BeProgramInterpreter` executes startup or a chosen
`ProgramEntry` on a `DataWorld`, recording module calls in order. Expression calls run
before their consumer; boolean operators short-circuit and recursive calls isolate locals.

```scala
state.toBeExpression.moduleCommands(BeModules.Turtle)
run.completedModuleCommands(BeModules.NumberList) // refuses partial executions
```

Snap module blocks use ordinary runnable definitions and saved data. Import recognizes
them as library functionality; export restores them. `turtleCommandExecutionInfo`
provides the shared turtle status and commands used by drawing and grading.

## Types of untyped functions

`ParsedTypeInference` combines call-site and usage evidence for unannotated parameters
and return values. Explicit annotations survive; conflicting evidence remains `Any`
(Java `Object`). Snap numeric types do not preserve Java's integer/double distinction.

## Functions that return a value

Declared results round-trip between Java and Python. Snap uses reporter/predicate
blocks, with `report` ending the function. Unused reporter results, bare returns and
undeclared return types without a supported Snap form are rejected. See
`ReturningFunctionConversionSpec` and `ParsedTypeInferenceSpec`.

## Unfinished and unsupported source

`BeExpressionUnparsable` retains unreadable source; `BeExpressionUnsupported` retains
recognized constructs without a shared form, with a reason. Native editing preserves both.
The distinction belongs to the grammars: valid Java and Python the shared tree cannot represent
(interfaces, annotations, generic types, `with`, comprehensions, slices, `*args`, …) is read by
recognizer rules (`JavaParser.unsupportedStatement`, `PythonGrammar.unsupportedStatement` and
`JavaUnsupportedExpression`/`PyUnsupportedExpression` nodes), tried after the supported forms and
before the unparsable fallback, so broken text stays unparsable. `JavaUnsupportedSyntaxSpec` and
`PythonUnsupportedSyntaxSpec` list the recognized constructs. Compound assignments have no node of
their own: `x op= y` is read as its canonical form `x = x op y` (bitwise and shift operators
included; Java's unsigned `>>>` is unsupported).
Cross-language conversion rejects the first such construct with its category and
available source location, rather than returning a partial program. Malformed XML
fails syntax validation. Drawing stops at placeholders. `IncompleteSourceConversionSpec`
checks every language pair.

## Entry points and empty programs

`ModuleLayout` gives startup one canonical form: Snap's green flag, Java's static
`Main.main`, and a called Python `main`. Object classes precede module code. A parameterless
`main` called once as the final top-level statement (Python) or Java's `main` lowers back to
startup, so startup's variables are module variables in `BeExpression`. If a local of `main` has
the name of a variable another function or class uses, lowering would merge the two, so `main`
stays an ordinary function that startup calls (Java prints it as `static void main()` called by
`main(String[])`). Printers make a startup variable that no
function or class uses a local of `main` (`int total = 3;` in Java, `total: int = 3` in Python's
`main`); behavior is the same, and Java fields only `main` uses normalise to locals once. Shared
variables stay module variables: literal initializers may become fields, other initialization
stays in execution order, and Python's `main` declares them `global`. Unit-test execution keeps
every startup variable at module level so tests can read it (`ModuleLayout.of(…, startupLocals = false)`).

Each detached Snap script becomes its own reserved, uncalled function (`unused_code`,
`unused_code_2`, … in Python; `unusedCode`, `unusedCode2`, … in Java; see `BeProgram.unusedCodeName`)
and exports as a separate loose script, so scripts are never merged. Empty source remains an empty program across all conversions, including
a green flag in Snap. `StructuredProgrammingStateSpec` tests these contracts.

Language-specific spellings are printer concerns: Snap slots hold a string's text (never its
quoted literal), `join`/`say`/`pick random` map to text `+`, printing and the shared `random()`
built-in, and Java uses `Math.*` where Python imports from `math`/`random`.
`NativeSnapRoundTripSpec` runs a project saved by native Snap through Python and Java.

## Project downloads

`ProjectExport` produces BlueJ Java projects, Python `main.py`, Snap XML or the Eva expression
state (`ProgrammingState.serializer` JSON) with required libraries and exercise data; file endings
are `ProgrammingLanguage.fileEnding` (`java`, `py`, `xml`, `evacode`). Single-file projects download
as that file, others as a ZIP (`ZipArchive`). `InfoUtil.downloadName` names every download (time, then subject).
