# Programming conversions

## Hard rule: three converters, one implementation each

There are exactly three kinds of converters, and exactly **one implementation of each kind per language**:

1. **Raw → state**: text in a language becomes that language's state. `ProgrammingState.fromRaw(text, language)`
   dispatches to `ProgrammingStateJavaStructured.fromRaw`, `ProgrammingStatePythonStructured.fromRaw` or
   `ProgrammingStateSnapScalaModel.fromRaw`; nothing else turns text into a state.
2. **State → `ProgrammingStateBeExpression`**: each language's one parser (`ProgrammingStateDerivations.expression`),
   guided by the state's meta information (Java's `mainIsModule`, Snap's variable places and types).
3. **`ProgrammingStateBeExpression` → state**: `ProgrammingStateJavaStructured.of`, `ProgrammingStatePythonStructured.of`
   and `ProgrammingStateSnapScalaModel.of` (behind `toJavaStructured`, `toPythonStructured`, `toSnapScalaModel`): each
   prints the program and records the meta information its structure implies. Printed text is never read back as raw
   text, which would lose that information.

There are no direct language-to-language converters (no Python → Snap, Java → Python, …): every conversion and every
execution in another language goes through `BeExpression`. **`BeExpression` is the single source of truth**: behavior is
the same whatever the source language, and what `BeExpression` cannot represent is not supported. **Everything a
`ProgrammingStateBeExpression` holds must survive every round trip to any other language and back**; a loss is a bug in
that language's parser or printer, tested by round-trip specs (e.g. `CrossLanguageRoundTripSpec`).

States carry their `availableDependencies`, and language states their meta information
([state meta information](programming-state-meta-information.md)): `fromRaw` gives text its language's defaults and
detects the libraries it calls — also when it does not compile — plus optional `allowedDependencies`; edits
(`withClasses`, `withSource`, `mergeInto`, Snap's `withModel`) and all three converters keep them. Views such as the UML
diagrams read them from the state instead of re-analysing the code.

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
`short` and Python `int` become `BeDataType.Int` and print as `int`, Java `double`/`float` and Python `float` become
`Numeric` (`double`/`float`); inferred types of unannotated Python stay `Numeric`. Java's `char` and `byte` (also boxed or
as list items) are unsupported, as Python has neither type. `VariablePlacementRoundTripSpec` checks that variables of every
supported type keep their place, type and initialization order on every route. Java keeps integer division and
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
| contains, index | `v in xs`, `index_of(xs, v)` | `xs.contains(v)`, `xs.indexOf(v)` | `contains`, `(index of …) - 1` |
| remove, insert | `xs.pop(i)`, `xs.insert(i, v)` | `xs.remove(i)`, `xs.add(i, v)` | `delete`, `insert … at` |

Indices count from 0; Snap's positions are shifted where Snap is read and written. `new int[n]` holds the type's
default (`0`, `False`); `new ArrayList<>(n)` only reserves room, so it is empty, as in Java. Whole-number literals make
`int` lists; Java prints casts only where a `double` meets an `int` item or index. Indexing a value not known to be a
list stays unsupported (and is marked in the source). The interpreter keeps lists in a per-run store, so assigned and
passed lists are shared and changes show everywhere. Python's literal negative indices count from the end
(`xs[-1]` is `xs[len(xs) - 1]`, Java `xs.get(xs.size() - 1)`); computed indices keep the shared meaning. Not yet
supported: arrays of arrays and slices. A value's index is -1 without one; Python's `index` fails instead, so Python calls
the function `index_of` its printed program defines. Java's `remove` with a value (not an `int` index) stays unsupported. `ListConversionSpec` and `CrossLanguageRoundTripSpec` cover lists.

## Texts and maths

Texts are objects of the built-in class `String` ([`TextFunctionality`](../modules/core/shared/src/main/scala/it/evadid/vm/modules/TextFunctionality.scala),
dependency `Text`), like lists. A method call on a value of no known class stays an unsupported part with its source.

| | Python | Java | Snap |
| --- | --- | --- | --- |
| length, letter | `len(t)`, `t[i]` | `t.length()`, `String.valueOf(t.charAt(i))` | `length of text`, `letter (i + 1) of` |
| case | `t.upper()`, `t.lower()` | `t.toUpperCase()`, `t.toLowerCase()` | `upper case` / `lower case of text` |
| trim, contains | `t.strip()`, `part in t` | `t.trim()`, `t.contains(part)` | `trim`, `contains` |
| π, rounding | `math.pi`, `math.floor(x + 0.5)` | `Math.PI`, `Math.round(x)` | `pi`, `round` |
| split | `t.split(sep)` | `WorkbookText.split(t, sep)` | `split … by` |
| random whole number | `randint(a, b)` | `WorkbookRandom.between(a, b)` | `pick random a to b` |

Snap has no primitive for trim, contains and π: written projects define them as custom blocks built from primitives
([`SnapLibraryBlocks`](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/state/snap/SnapLibraryBlocks.scala)),
whose calls read back as the built-ins. Java's own `split` takes a pattern and drops trailing empty pieces, so the shared
split, which keeps them, is the dependency class `WorkbookText`; random whole numbers include both bounds. Rounding goes halves up everywhere; Python's own `round` (halves to even) is not
shared. `abs`, `min` and `max` of two are Snap's `abs of`, `min` and `max`. `TextAndMathConversionSpec` covers them.

## Loops

`ParsedStatement.countingLoop` lowers both languages consistently: unused literal
counters become `BeRepeatNr`, unit steps become inclusive `BeFor`, and other steps
become initialization plus `BeWhile`. Empty literal ranges remain empty; mutable
bounds/counters must preserve their original behavior. `CountingLoopSpec` and
`ParsedStructureSpec` cover these decisions.

`BeForEach` loops over a list's items, read once before the first pass: Java's `for (T x : xs)`, Python's
`for x in xs` (any iterable that is not `range(...)`), Snap's `for each`. A loop over anything but a list stays
unsupported. `ForEachConversionSpec` covers it.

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
and return values. Explicit annotations survive; conflicting evidence remains `Any`
(Java `Object`). Snap numeric types do not preserve Java's integer/double distinction.
A function only tests call (`sortiere(liste)`) has no call site to learn from, so its list parameters are annotated
(`def sortiere(liste: list[int]):`); otherwise they are untyped and cannot be indexed.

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
Readers never fail on readable code: what the shared tree cannot represent becomes an unsupported part at the smallest
statement or expression (a local hiding a module field, uses of program arguments, an extra `main`, instance members
beside static ones in `Main`, `char` signatures, `new String[n]`, a class a Python method lacks `self` in, and calls the
builder cannot bind: unknown classes or methods, wrong argument counts, instance methods without an object).
Unreadable statements are unparsable parts in both languages; the program runs up to them. Only a source that cannot
be read at all and library conflicts fail. `UnsupportedPartsSpec` covers them.
Cross-language conversion rejects the first such construct with its category and
available source location, rather than returning a partial program. Malformed XML
fails syntax validation. Drawing stops at placeholders. `IncompleteSourceConversionSpec`
checks every language pair.

## Round trips and the shared subset

The corpora [`PythonCorpus`](../modules/core/shared/src/test/scala/it/evadid/vm/conversion/roundtrip/PythonCorpus.scala)
and [`JavaCorpus`](../modules/core/shared/src/test/scala/it/evadid/vm/conversion/roundtrip/JavaCorpus.scala) hold short
programs, one construct each, marked supported, unsupported or unparsable with the fragment that must stay as written.
`PythonRoundTripSpec` and `JavaRoundTripSpec` check source → BeExpression (E1) → source (P2) → BeExpression (E2): P2 and
E2 are fixpoints, E1 and E2 behave alike, and placeholders keep their text ([`RoundTripChecks`](../modules/core/shared/src/test/scala/it/evadid/vm/conversion/roundtrip/RoundTripChecks.scala)).
`CrossLanguageCorpusSpec` sends every supported program through the other language: nothing is lost, it behaves alike
and prints the same text in its own language afterwards. `ExternalExecutionSpec` (JVM, where `python3` and `javac`
exist) runs originals and printed forms with the real languages. A construct that does not pass belongs in the corpus
as unsupported, not as a special case of a printer.

- Numbers: whole literals and `int` values are `Int`, others `Numeric`. A whole number in a `Numeric` slot prints as
  `3.0` or `float(n)` ([`DecimalPlaces`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/printing/DecimalPlaces.scala)).
  Java's `int / int` and `int % int` are `int(a / b)` and `int(math.fmod(a, b))`, printed back as `/` and `%`; `long`
  operands stay unsupported. Java's 32-bit overflow is the one known numeric difference.
- Literals are canonical ([`SourceLiterals`](../modules/core/shared/src/main/scala/it/evadid/vm/parsing/source/SourceLiterals.scala)):
  texts JSON-quoted, whole numbers decimal (`0x1F`, `1_000`, `017`, `10L`), Java text blocks are texts.
- Shapes with one shared form, so the first print normalizes them: `bool(n)` is `n != 0`; Java's
  `println(a + " " + b)` is `print(a, b)` (so Python's `print(a + " " + b)` becomes `print(a, b)` through Java);
  `== null` is `is None`; Java's `strip()` is `trim()`; a for-each over a variable declared before it is copied into
  it (`for (int v2 : xs) { v = v2; … }`), as counting loops are.
- Unsupported in Java besides the grammar's list: overloads (Python has one function per name), overriding
  `toString`/`equals`/…, abstract classes, enums, records, `var`, a bare `charAt` (a `char`), and calls into Java's
  standard library without a shared form (`System.out.print`, `String.format`, `Collections.sort`, …).
- Placeholders keep the source as written and record where it stands (`BeSourcePlaceholder.Role`: expression,
  statement, type or member declaration), as the reader saw it; printers place kept types with the classes and kept
  members with the functions and end a kept expression used as a statement, without reading the text.
  `WholeTruncation` is the one definition of `int(a / b)` and `int(math.fmod(a, b))` for every printer.

## Entry points and empty programs

A program starts with its entry function ([`EntryFunction`](../modules/core/shared/src/main/scala/it/evadid/vm/conversion/printing/EntryFunction.scala)):
a parameterless `main` that startup defines and calls once, last. Variables keep their place on every route: startup's
variables are the program's (Python module variables, Java's static fields of `Main`), and the entry function's are
locals of `main`. Readers build it from each language's start:

| | Python | Java | Snap |
| --- | --- | --- | --- |
| entry function | `def main()` + final `main()` | `main(String[] args)`; loose code is a snippet of it | the green flag script |
| program variables | module variables | static fields of `Main` (also `static` loose declarations) | project variables a custom block or loose script uses |
| locals of `main` | `main`'s variables | `main`'s variables, loose declarations | all other project variables |

A program has one `main`, its start: Java's `Main` may not overload it (the class, or in module code the extra `main`, is unsupported), and Python defines it
once. A `main` that is no entry function (it takes parameters, or is not called once, last) prints in Python and Snap,
but Java, whose `main` is the start, rejects it. An empty `main` starts nothing, so an empty program stays empty.

Printers follow this structure. `ModuleLayout` places startup: classes first, then the module variables with a literal
or no value (Java lists fields before methods), then functions; values that call functions keep their order. Python
prints `def main():` with startup's other statements, whose module variables it declares `global`, before the entry
function's body; Java prints them in `main(String[] args)`. Snap has no functions to start a program: its writer
dissolves the entry function into the green flag (`EntryFunction.lowered`), so its locals become project variables, and
its reader builds it again. Snap keeps every program variable as a project variable, so the scene's `variables` header
marks the program's own ones `global` (`global x: int`, see `SnapTypeHeaders`), and they stay global through Snap. A program variable that startup sets before anything can read it is
declared there rather than by Snap's saved value: a literal value initializes it where the program declares its variables,
a computed one keeps its place after a typed declaration (`static List<String> names;`). Only a
project variable without that mark, as one made in Snap, falls back to the rule above: global when a custom block or
loose script uses it, else a local of `main`. A block's script variable hides a project variable of its name, as in
Snap, and a function's local hides a module variable of its name. Unit tests run the program with its entry function
dissolved, so they read its variables.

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
