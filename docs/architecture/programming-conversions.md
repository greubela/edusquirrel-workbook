# Programming conversions

Storage before parsing (files, archives, downloads, imports) is [Layer 0](programming-project-formats.md); Snap's meta
information, static members and visibility are in [state meta information](programming-state-meta-information.md). The
[pipeline overview](programming-pipeline-overview.html) (open it in a browser) shows every step by layer and language;
`PipelineOverviewSpec` keeps its catalogue in line with the code. Rules that depend on the language live in its
[language profile](language-profile.md).

## Hard rule: three converters, one implementation each

```
raw text → (1) → language state → (2) → BeExpression → (3) → language state
```

1. **Raw → state:** `ProgrammingStateConverter.readState(text, language, dependencies)` (a `PipelineResult`): Java,
   Python and Arduino C through their parse step, Snap XML as step `snap-state` (`SnapFrontend.readXml`). `ProgrammingState.fromRaw`
   delegates to it and throws (fixed texts such as templates). The text is kept as typed (trimmed; Python block headers
   without a body get `pass`; blank text is the empty program) as the one module (`ProgrammingStateTextBased.single`).
2. **State → `ProgrammingStateBeExpression`:** `toBeExpression(state)`; text through `read` (cached Parsed layer), Snap
   through `readSnap` guided by its meta information. Both end in `Pipelines.bound` (shared patterns per part, then
   `bind`: `ParsedProgramBuilder.bindParts`, each language arranging its part, `JavaToExpression.arranged`,
   `PythonToExpression.arranged`).
3. **`ProgrammingStateBeExpression` → state:** `ProgrammingStateTextBased.of(program, language)` and
   `ProgrammingStateSnapStructured.of` apply their [writing patterns](#writing-patterns), then write (Snap also records
   its meta information). The written text is read by the parse step;
   other printed text is never read back.

There are no language-to-language converters: every conversion and every run in another language goes through
`BeExpression`, the single source of truth. What it cannot represent is unsupported; what it holds survives every round
trip unless a writing pattern changes it with a warning; any other loss is a bug (`CrossLanguageRoundTripSpec`,
`CorpusRoundTripSpec`).

States carry their `availableDependencies`; edits and all three converters keep them, and views read them from the state.

### States and what converts to them

A `ProgrammingState` is `ProgrammingStateTextBased`, `ProgrammingStateSnapStructured`, `ProgrammingStateBeExpression` or
`PseudoProgrammingState` ([persisted form](#persisted-form)). A `ConvertibleToProgrammingState`
(raw text `TextBasedProgramModule`/`RawProgram`, `GdpDeployedProgram.DeployedAnswer`, `CodeComponentEditorState`) becomes
one only through `ProgrammingStateConverter.convert(convertible, language, dependencies)` (`ConvertibleReading`, cached):
one step per kind (`convertible-raw-text`; `convertible-gdp-deployed` with a notice; `convertible-editor-commit`, the
drafts committed as a forced commit, rewrites reported, uncommittable drafts reported as a loss), converters 2 and 3 for
another language, then `convertible-dependencies`. The `ConvertedState` holds the state and the dependencies it yields:
`added` (e.g. a `Turtle` class), `missing` (known libraries called but not depended on), `unknown`.

| Raw text | State |
| --- | --- |
| one `.java`, `.py` or Snap `.xml` module | converter 1 |
| one `.evacode` module | the state its JSON serializes (fails beside other modules) |
| Java (`.java`, `.jsh`) and Python modules, also a lone `.jsh` | text-based, as written; `.java`/`.py` modules read by `readState` under their ids (classes named like a library's become that library, blank modules are left out) |
| Snap beside other modules | the shared tree (`Pipelines.rawToBe`), with a notice |

`ModuleConversion`: `convertModule` rewrites one module in another language under the same path (`module-language`);
`mergeModules` writes all modules as one Java or Python module (`modules-merge`) in the run order (`runOrder`:
definition-only modules first, the others in program order), which Python as written also runs its files in, and
refuses when several modules define the same class, variable or function arity; nothing is dropped or renamed.

`ModuleConversion.rewriting` normalizes a program of one language, each module by itself (`modules-apart`). It reads the
modules as one program, so that names fit, then tells them apart as the language's modules see each other
(`LanguageProfile.moduleScope`):

- **Shared** (Java): the program is written once and each class goes to the module that defines it.
- **Own** (Python): each module's statements, by where reading found them (`ReadProgram.sourceOrigins`), are written by
  themselves. [`PythonOwnModules`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/pythoncode/PythonOwnModules.scala)
  then gives each module the imports of what it uses from the others, in the form of a library's: a class by its name
  (`from kreis import Kreis`), a function or variable through its module (`import kreis`, `kreis.zeichne_kreis(k)`), whose
  value is always the current one. Reading takes `kreis.zeichne_kreis` of the program's own module `kreis` as
  `zeichne_kreis`.

Each module is written with the whole program's names (`LanguageWriter.written`, `partOf`), so that what one defines is
what another calls.

It fails, and the program stays as typed, where the modules are not one program (`ProgramDownloadSpec`):

- a name has two owners: several modules define one class, function or variable, a Python module has a name of its own
  like the module whose function or variable it uses there, or gives a name it imports from another a value of its own;
- more than one module runs code, or the one that does is imported by another (`if __name__ == "__main__":`), as the
  start would run where the original does not;
- modules import each other.

A Python program also stays as typed, in one module too, where the written text would use a name that its imports no
longer give it. That holds where such a name stands in a part the grammar
keeps as text (`PythonKeptText`: type hints, f-strings with a format), or where the program uses an imported name and then gives it
a value of its own (`pi = round(pi, 2)`). Names from the libraries are written in full in the source that is kept as well
(`from math import sqrt` with `[sqrt(x) for x in …]` becomes `[math.sqrt(x) for x in …]`), and `from math import *` gives every
name of Python's own module (`PythonLibraryModule.all`).

A `PseudoProgrammingState(convertible, hash)` holds a convertible unconverted (deployed GdP answers; TEMPORARY editor
states with drafts left after a forced commit). Readers use `ProgrammingState.readable` (converts without writing);
`ProgrammingState.settled` converts an editor state once the latest answer is committed; deployed answers convert only on
the student's request. `ConvertibleReadingSpec`.

### Persisted form

Literal `$type` tags; libraries of the registry (`KnownDependencies`) are written by name, others (teacher-defined) in
full; a name the registry no longer holds is left out on reading (the exercise supplies the libraries). Only `GdpDeployedAnswer` and
`CodeComponentEditorState` are stored inside a Pseudo state, never raw text.

```json
{"$type":"TextBased","value":{"modules":[{"id":{"$type":"PathBased","path":"main.py"},"kind":"python-module","text":"forward(10)"}],"dependencies":["Turtle"]}}
{"$type":"SnapStructured","value":{"model":…,"metaInformation":{…,"availableDependencies":["Turtle"]}}}
{"$type":"Expression","value":{"expression":…,"availableDependencies":[]}}
{"$type":"Pseudo","value":{"hash":"<fingerprint>","convertible":{"$type":"CodeComponentEditorState","value":{"fullProgram":…,"focus":…,"currentlyShowing":…,"uncommittedChanges":[…]}}}}
```

A module id is `ModuleIdPathBased(path)` or `ModuleIdUuidBased(uuid)` (a new module is named after its class).
`AtomarModules` is the one splitter of a module's text into one module per top-level class plus its global code.

### Text is the state

A Java or Python state's text is its central source of truth: saved,
downloaded and loaded again, the text is all that remains. Internal forms (the cached Parsed layer, `RawProgram`) derive
from the text and add nothing to it; there is no meta information beside it. What a language cannot show, its writer
changes explicitly and reports ([writing patterns](#writing-patterns)); the change stays on the way back. Snap is the one
exception: its `SnapStateMetaInformation` keeps types, variable places and visibilities in the project's scene header
([state meta information](programming-state-meta-information.md)).

`convertToLanguage(state, language)` (`StateConversion`) is cached per state and language, readings per `RawProgram`
(`Pipelines.rawToBe`) and Snap document (`Pipelines.snapDocumentToBe`); the state's `toJavaState`, `toPythonCode`, … are
these results, throwing on failure.

### Code locations (under `it.evadid.vm`)

| Responsibility | Location |
| --- | --- |
| Public API: Layer 0, reading, converting, writing, views, main methods, analyses | `conversion.ProgrammingStateConverter` |
| Route assembly (`private[conversion]`): layer order, caches, module merging, binding; states, convertibles, modules | `conversion` (`Pipelines`, `StateConversion`, `ConvertibleReading`, `ModuleConversion`, `SourceSteps`, `WritingSteps`) |
| Editing on top of the converter: shared tree, program text, commits | `editing.tree`, `editing.text`, `editing.commits` |
| Layer 0 | `conversion.project` |
| Layer types (`Phase`, `Origin`, `PhaseRewrite`, `Pipeline`, `Delimiters`, `ClosedText`, `TokenScan`; public `PipelineResult`, `SourceSpan`, `StructurePath`, `SourceText`) | `conversion.layer` |
| Language profiles, frontends, syntax trees, grammars, writers per language (Snap also its blocks, TurtleStitch mapping and lossless XML) | `conversion.javacode`, `conversion.pythoncode`, `conversion.arduinocode`, `conversion.snapcode`; shared by Java and Arduino C: `conversion.cfamily` |
| Language-independent layer, built-in spellings, binding | `conversion.neutral`, `conversion.intrinsics`, `conversion.binding` |
| Views (declarations, UML, layout-free comparison), libraries | `conversion.views`, `conversion.dependencies` |
| Writing a project, writing patterns, module layout | `conversion.writing`, `conversion.printing` |
| SQL blocks | `conversion.sqlblocks` |

**Writing:** one writer per language, reached only through `ProgrammingStateConverter` (`writtenModule`,
`toSnapDocument`, `fragment`, `toRaw` for [projects](programming-project-formats.md#writing-a-project)). Each applies its
[writing patterns](#writing-patterns), then matches once over `BeExpression` and writes the Normalized form reading
produces (`i = i + 1`, not `i++`). Snap writes its document (`be-to-snap`), then XML (`be-to-snap-xml`). Round trips
compare layout-free Normalized programs (`Pipelines.rawComparable`; `WritingRoundTripLawSpec`).

## Definitions and references

Every function, class and attribute is defined once in the tree; what uses it holds its signature, never its body.

- **`BeDefineFunction`** is a `BeFunctionSignature` and, if it has code, a body. The signature's `kind` (`BeFunctionKind`) tells
  functions, operators, static and instance methods and constructors apart and names them; a constructor has its class's
  name. `BeFunctionCall` holds the signature, the arguments and, for an instance method or a constructor only, the
  receiver.
- **`BeObjectCreation`** makes an object and gives it. A constructor makes nothing: it sets up an object that is there,
  so the creation holds the constructor's call on the object just made (`BeNewInstance`, which names the class). The
  constructor may be an inherited one. Lists, sets and dictionaries are values of built-in functions, not created objects.
- **`BeDefineClass`** has attributes (`BeDefineAttribute`: a `BeAttributeSignature` and a starting value), at most one
  constructor, methods and static attributes, and names its `superclass`. `BeMemberAccess` and `BeAssignMember` hold the attribute's signature.
- **`BeReference`** (`OfClass`, `OfFunction`, `OfAttribute`) names a definition without its types: signatures give theirs
  (`reference`), exercises and graders store them. References to the same definition are equal in every language.

### Inheritance

The tree says what a program means; how a language writes it (`extends`, `@Override`, `super().__init__`) is its
reader's and writer's.

- A class holds a reference to its superclass and no copy of it: it declares only what it adds. `ClassHierarchy` finds
  inherited members along the chain, the constructor an object is set up by, and whether an object fits a variable of a superclass's type;
  a call or access holds the signature of the class that defines the member.
- **`BeSuperInstance`** is the receiver `super`: the current object as one of its superclass. A method or the constructor
  called on it is the superclass's.
- A constructor calls the superclass's first, always in the tree: where a source leaves the call
  out, `binding/Inheritance` adds it and each language reports it (`WrittenForms.superConstructorCalled`), Java's silent
  `super();` too. A class without a constructor is made as its superclass is, also with values, as in Python; Java writes it a
  constructor that passes them on.
- An inherited static attribute is the superclass's (`B.n` is written `A.n`). Python's `B.n = …` would make a new one and is
  unsupported. Java's `super.x` for a field is unsupported; `x` and `this.x` read it.
- A Java class with a program start becomes global code and keeps no superclass (`java-move-main-methods-to-global-code`):
  what it uses of the superclass has to be called on that class (`Base.greet()`).
- `ModuleLayout` places a superclass before the classes deriving from it, as Python needs it.
- `binding/Inheritance` decides which classes have a shared form, for every language. Unsupported, with the classes
  deriving from them: superclasses outside the program, several superclasses, interfaces, attributes declared again,
  methods named like an inherited one with other parameters, result or visibility (one overload of several may be
  overridden), members the tree spells like an inherited one (`getName` and `get_name`), an attribute and a method of one
  name and visibility (Python has one place for both), a later call of the superclass's
  constructor, and a missing one where that constructor takes values.
- Private members are usable in the code of their class alone (`Lineage.mayUse`), whatever the object: binding refuses any
  other use (`UnsupportedReason.PrivateMember`), so the tree holds none and no writer or run checks it. Java lets the
  whole outermost class use them; the tree has no classes inside each other, so reading opens those its other code uses
  (`PrivateMembersOfNestedClassesOpened`). Python names a member with its prefix, so `pet.name` is not its `__name`.
  Protected and package members stay usable. Python spells visibility in the name (`PythonMemberVisibility`): two
  attributes or two methods of a class that differ in the underscores alone (`name`, `__name`) are unsupported, as other
  languages spell them alike.
- A function has a body or none (`BeFunctionWithBody`, `BeFunctionWithoutBody`); code that needs the body asks for the
  first type, as a constructor always has one. Without one are a library's functions, known by their intrinsics, and
  abstract methods. A class is abstract by a method without code, its own or an inherited one
  (`ClassHierarchy.openMethods`), and has no mark of its own: writers derive `abstract` and `ABC`, and a source's mark
  without such a method is left out and reported (`WrittenForms.abstractWithoutMethods`). Unsupported are an object of an
  abstract class, a call of the superclass's abstract method, and an abstract method in a class that is not abstract.

### Errors

The tree names an error by what went wrong, never by a language's class. `ErrorKind` lists the kinds and which is one of
which (an invalid number is an invalid argument); each is a built-in class (`error.invalid_argument`), so errors are
objects like others, made (`BeObjectCreation`) with an optional message. `BeThrow` throws one, `BeTry` holds a body and its
handlers, each with the kind it catches and, if named, its variable.

- `ErrorNames` has the one table of names: Java's `IllegalArgumentException` and Python's `ValueError` are the
  same kind. Reading turns a class without a kind of its own into the closest one, otherwise the general one
  (`ErrorClasses`); writing a kind the target has no class for takes the next broader one (`ErrorKindsWritten`). Both
  are reported, since other errors are then caught too.
- Java shows an error as text with its class's name, the tree and Python show its message: reading `"…" + e` reads
  the message and reports it (`ErrorIntrinsics`). Java's `throws` is left out, as the classes written need none.
- Unsupported, with the reason: a handler an earlier one covers (also when only the target's classes make it so), several
  classes or none in one handler, `finally`, Python's `else` and bare `raise`, error classes of the program's own, a
  handler's variable named like one around it. Snap and Arduino C have no errors.
- A program catches its own errors and those of the world it acts on (no more input, a robot before a wall). The run's
  stops (limits, `EvaNotSupported`) derive from Python's `BaseException`; the interpreter raises a `ProgramError` with
  its kind where the error arises and keeps every other stop apart.
- Small differences: Python quotes the key in the message of a `KeyError`, its `except RuntimeError` also catches
  `NotImplementedError`, and an error made without a message has an empty one, in Java `null`. Too deep a recursion is
  an error in Python, which `except Exception` catches, and a limit of the interpreter, which nothing catches.
  In Java itself a decimal division by zero is infinite and `d.get(k)` of a missing key `null`, so a handler written for
  them catches nothing there.

`ErrorsSpec`.

## Numbers, text and names

`BeExpression` is language-independent ([definitions and references](#definitions-and-references)). Every language is drawn by the BeExpression interpreter and run as the Python printed from it
([analysis and execution](program-analysis-and-execution.md)); there is no Java runtime.

- **Types:** Java `int`/`long`/`short` and Python `int` are `BeDataType.Int`; `double`/`float` are `Numeric`;
  integer-preserving arithmetic keeps `Int`, mixed operands widen, decimal slots widen explicitly (`3.0`, `float(n)`).
  Java `char` and `byte` are unsupported; a literal `'a'` is read as the text `"a"`, with a warning.
- **Printing** by static type: `4 / 2` prints `2.0`, booleans `True`/`False`, in Java too (`NumberPrintingSpec`).
- **Division:** Java's whole division is the truncated true quotient, by Python's number model, which never overflows
  (`JavaNumberModel`, see [behavior differences](#behavior-differences)): two `int`s with a constant divisor other than
  `0`/`-1` or a constant dividend other than `Integer.MIN_VALUE` exactly as Java; other `int`s, `int` arithmetic that
  may overflow and `long`s with a reported difference. Calls with a fixed result type count as written (`Math.round`
  gives a `long` for a `double`, an `int` for a `float` or a whole number; `JavaNumericWidths`). Only an operand whose
  number type the source does not show stays unsupported (it may be a decimal); true division
  of whole numbers makes one operand a decimal (`7.0 / n`, `n / 2.0`, else `(double) n / m`; `cfamily.WholeDivision`, also Arduino C's); decimal
  `//` and `%` are plain Java operators (`BeToJava`). A division or remainder by zero is an
  [error](#errors) in the tree. `int` overflow is not preserved (documented, not reported).
- **Parentheses** stand around an arithmetic operand only where precedence needs them, in every writer
  (`OperatorIntrinsics.bare`); the shared tree holds no other parentheses. Java's and Python's reading report the
  parentheses written elsewhere (`*-redundant-parentheses-left-out`, by the same rule).
- **Names** compare by their parts (`Main` and `main` are one name); capitals keep their spelling
  (`NamingStyle.isConstant`). Snap's types come from its meta information.

Frontends own interpretation and validation, writers own syntax: unsupported features are rejected or represented
explicitly, never dropped. Extend the subset with round-trip tests.

## Libraries and built-ins

`BeIntrinsic` identifies built-in behavior independently of names; `BeDependency` holds library definitions
(`KnownDependencies`).

**A library's files are the source.** Each library has one or more files per language under `resources/libraries`
([`LibraryFile`](../../modules/core/shared/src/main/scala/it/evadid/vm/code/defining/LibraryFile.scala); the build embeds their text). Signatures, documentation, class
boxes, the needed imports and the delivered files all follow from the file; nothing lists them a second time. A file's
`Origin` says how a program comes by its names: `Always` (Java's `Math`, Python's built-ins: the file holds only
headers), `Imported` (Python's `math`, `turtle`) or `Delivered` (Java's `Turtle`, Python's `robot`: a download takes the file along).

- **Imports are required.** A Python name means the library only where the program imports it, and Java names a class's
  methods with the class (`Turtle.forward(10)`, not `forward(10)`). A missing import is reported with the import to add.
  A program written by a converter, and an empty program, start with the imports of their libraries
  (`LibraryFilesUsed.pythonImports`).
- **Files go along.** [`LibraryFilesUsed`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/dependencies/LibraryFilesUsed.scala) finds the files a text uses by the names it
  writes, and those these files use themselves. They come with a BlueJ project or a Python folder and never into the
  program's text. Reading such a project recognizes a library's file by its name (`ofModule`), whatever its text, so older or
  changed copies get the current library. A class pasted into the editor is the program's own code.
- **Deployed GdP answers** are the exception: they called the turtle without an import or its class, so reading one writes its
  calls in full and adds the import (`GdpDeployedTurtle`). Other bare names of that version (`println(…)`) are not read, as the
  course's programs only draw.
- **`turtle.done()`** (also `mainloop()`) is read so programs for Python's own turtle run; it does nothing, no writer adds it,
  and the languages without it leave it out (`*-turtle-done-left-out`).

`SharedOperations` holds each built-in and operator once, with its signature, its notation in every language and its behaviour ([language profile](language-profile.md#rules)).
A program's own definition named like a built-in is reported while typing (`NameTaken`), and so is calling a variable or
parameter (`CalledValue`); see [names](#writing-patterns).
Java's `Turtle` class names every method in camelCase (`setHeading`, `penSize`, `hideTurtle`, getters `getX`/`getY` for `xcor`/`ycor`; `goto`, reserved in Java,
is `setPosition`), while Python keeps its turtle module's names (`setheading`, `pensize`); the Java names live in
`TurtleIntrinsics`. Console output is one table, `SystemFunctionality.outputs`.

- `print(i, end=" ")` (`PythonToNeutral.printEnding`, literal `end` only) is Java `System.out.print(i + " ")`; `sep=`
  is unsupported, Snap has no inline output.
- The gutter shows calls bound to built-ins (`ConversionAnalysis.intrinsics`, meanings from `IntrinsicMeanings`, e.g.
  `forward(10)` → "turtle command forward"), from the binder's records, not the text. The sign is a
  console, a turtle or a robot where the line acts on one (`UncommittedMarks.themeIcon`), else the information sign; the
  flowchart gutter shows control flow only.
- Unresolved paths bind to `BeUnknownDependency` (`System.out2.println(x)`).

### A state is self-contained

A state's library calls bind only to its own dependencies; calls of other libraries are unknown dependencies. Operators
and built-ins always exist, optional libraries (turtle, `fetchText`; `KnownDependencies.libraryOf`) only through a
dependency. Exercises configure their answers' dependencies (`updateDependencies`); graders, previews, conversions and
the worker take the state alone. Text read without a context depends on nothing (a lone `forward(10)` is unknown);
`calledLibraries` reports known libraries called without adding them. Diagrams draw the state's libraries
(`libraryUmlDiagram`) and unknown dependencies (`unknownUmlDiagram`) as separate boxes.

## Lists, sets and dictionaries

Built-in classes `List`, `Set`, `Dict` (`vm/modules/ListFunctionality`, `SetFunctionality`, `DictFunctionality`), typed
`ListType`, `SetType`, `DictType`; Java arrays are lists. Python is written first:

| | Python | Java | Snap |
| --- | --- | --- | --- |
| list | `[1, 2]`, `[0] * n`, `xs[i]`, `xs.append(v)`, `len(xs)`, `xs[a:b]` | `new ArrayList<>(List.of(1, 2))`, `new int[n]`, `xs.get(i)`, `xs[i]`, `xs.add(v)`, `xs.size()`, `new ArrayList<>(xs.subList(a, b))` | `list`, `item (i + 1) of`, `add … to`, `list slice` |
| set | `{1, 2}`, `s.add(x)`, `x in s`, `a \| b`, `a.update(b)` | `new LinkedHashSet<>(…)`, `s.contains(x)`, `c = new LinkedHashSet<>(a); c.addAll(b);` | — |
| dict | `{"a": 1}`, `d[k]`, `d.get(k, v)`, `d.pop(k, None)` | `new LinkedHashMap<>(Map.of("a", 1))`, `d.get(k)`, `d.getOrDefault(k, v)`, `d.remove(k)` | — |
| a text's characters | `list(text)` | `WorkbookHelper.characters(text)` | `split text by letter` |
| loop | `for x in xs:`, `for c in text:` | `for (int x : xs)`, `for (String c : WorkbookHelper.characters(text))` | `for each item in list` |

- Indices count from 0 (Snap's shifted); negative ones count from the end of lists and texts, as in Python. Reading
  Python writes a literal one of a variable or attribute with the length (`xs[-1]` → `xs[len(xs) - 1]`, `xs.pop(-1)`
  alike; `NeutralExpression.Index.fromEnd`) and reports it. Any other (`make()[-1]`, `xs[-n]`, `xs.insert(-1, v)`) stays
  in the tree, and the writers of the other languages write it as it stands and report it (`PositionsFromEnd`). A
  run counts a position below 0 from the end whatever language the program is written in
  ([behavior differences](#behavior-differences)). A part's negative bound that cannot be written with the length (`t[-n:]`,
  `words[0][-2:]`) is unsupported. Collections are mutable, insertion-ordered, shared by reference; reading a missing key
  is an [error](#errors), and so is resizing while iterating.
- A loop over a text iterates the list of its characters (`BeIntrinsic.TextCharacters`, added when the loop is bound), so
  no writer, interpreter or dependency treats such loops as a case of their own. Python's writer leaves `list(…)` out there.
- Java's `for (String c : text.split(""))` is read as `for (String c : WorkbookHelper.characters(text))`
  (`LoopsOverCharacters`). `for (char c : text.toCharArray())` is unsupported as a whole, as any use of `char`: the
  shared model has no type for a character, and `c + 1` on a text would join instead of adding to the character's code.
- New-set operations (`a | b`) are only the whole right side of an assignment (`SetFunctionality.placed`); Java writes a
  copy plus the in-place operation, which the binder joins (`SetAlgebraStatements`).
- Python's `xs.remove(v)` and `xs.pop()` are the removal at a computed position (`ListFunctionality.Removal`); the
  other languages write that position (`xs.remove(xs.indexOf(v))`).
- A part of a text (`BeIntrinsic.TextSlice`) follows a list's: Python `t[a:b]`, Java `t.substring(a, b)`, Snap `text slice`. A part up to
  the text's end (`t[a:]`, `t.substring(a)`) is `TextIntrinsics.toEnd`, whose text is computed once; Snap's block names the text twice, so
  a text that calls a function of the program (`word()[2:]`) has no Snap form. Bounds outside the text stop the run in Java and in the
  interpreter, while Python, in which graded answers of every language run, cuts them to the text.
- A part's negative bound (`t[-5:]`, `xs[-5:]`) is read as `len(t) - 5`, as a single position is. Limit: for a text or list
  shorter than that, `xs[-5]` stops Python, while `xs[len(xs) - 5]` may count from the end again and yield an item; of a part, Python
  takes all of it, while the converted program has a bound below 0, which stops the run in Java and in the interpreter and
  counts from the end in Python. Cutting it to 0 would put a `max(0, …)` into every such program.
- A table (`BeIntrinsic.ListTable`) is a list of new rows, changed on their own: Java `new int[n][m]` (written
  `WorkbookHelper.table(n, m, 0)`), Python `[[0] * m for _ in range(n)]` (the only comprehension read), Snap `reshape`. Its columns
  and value call no functions of the program, as Python computes them for every row (`ListFunctionality.recomputable`). `[[0] * m] * n` stays one row held n times. Snap has no form
  for that, as `reshape` flattens a repeated list.
- Not supported: more than two dimensions made by their sizes, `new int[n][]`, slices with a step, symmetric difference, strict subsets, `del xs[i]`, `d.get(k)`
  without default. Snap has no sets or dictionaries: converting them to Snap fails with a reason.

`ListConversionSpec`, `SetDictConversionSpec`, `SetAlgebraConversionSpec`, `CollectionIntrinsicsSpec`.

## Loops, functions and the interpreter

- **Loops:** `NeutralStatement.countingLoop` lowers both languages alike (`BeRepeatNr`, inclusive `BeFor`, else
  `BeWhile`); `WhileToCountingFor` turns a while loop counting with its own variable into a counting loop. A Python loop
  variable used after its loop is kept through `java-loop-variable-kept`, which reads back as the loop over that variable
  (`CountingLoopSpec`). Java writes loop bounds as `i < n` (`JavaCountingLoops`).
- **Variables of blocks:** Java ends a variable with the block that declares it, Python does not. `BeToJava` declares one
  needed outside the block (after it, in a handler, in a loop's next pass) before the statement, without a value, if
  every way to that use gives it one or leaves, as Java asks (`int x;` before `if … else …` or `try … catch …`).
  Otherwise it is unsupported
  (`UnsupportedReason.VariableOfBlock`), as a made-up first value would hide the mistake. A later statement may set it anew.
- **Untyped functions and variables:** `ParsedTypeInference` combines call-site and usage evidence, and types a variable by
  the values it is assigned (numbers widen to decimals); conflicts stay `Any` (Java
  `Object`); its unification with Snap's is designed in [type inference](type-inference.md). Annotate list parameters of functions only a test calls.
- **Results** round-trip; Snap uses reporter/predicate blocks (`ReturningFunctionConversionSpec`).
- **Overloads** are told apart by parameter count (`CallBinding`); same-arity and constructor overloads are unsupported
  (`JavaUnsupported.overloads`). Snap keys them `draw/1` (`SnapMetaHeader.functionKey`); Python's writing pattern
  `python-overloads-renamed` names them `draw_1`, which stays (`OverloadedMethodsSpec`).
- **Interpreter:** `BeModule[C]` owns typed library calls (turtle, console); `BeProgramInterpreter` runs startup or one
  function, recording module calls in order (`BeProgramInterpreter.run(expression).moduleCommands(BeModules.Turtle)`,
  `run.completedModuleCommands(BeModules.Turtle)`, which refuses partial executions); product code runs programs only
  through an engine ([program execution](program-execution-interface.md#one-run-service)).

## Unfinished and unsupported source

Syntax trees hold the program as written, including what has no shared form; only broken text is a node of its own
(`JavaUnparsable`, `PythonUnparsable`; in `BeExpression`, `BeExpressionUnparsable` and `BeExpressionUnsupported` with a
reason). Node families are typed by layer ([`Phase`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/Phase.scala)),
each layer change a total `PhaseRewrite`: Normalizing removes shorthand (`x op= y`, `++`, `a < b < c`) and lifts a Java
method declared inside a method to `outer_inner` (`LiftNestedMethods`); Adjusting removes what never has a shared form
(`JavaUnsupported`, `PythonUnsupported`). A `PhaseRewrite` handles only the nodes it changes or the target layer drops
and carries every other node over with a `JavaPhaseChange` or `PythonPhaseChange`, whose one structural map
(`JavaAstRewrite`, `PythonAstRewrite`) also serves rewrites within a layer; the node markers `…InEveryPhase` and
`…UpToNormalizedNode` let the compiler check which node may reach which layer. Readable code never fails reading: what cannot be represented becomes an
unsupported part at the smallest statement or expression; converting fails at the first one with its location, drawing
stops at placeholders (`UnsupportedPartsSpec`, `IncompleteSourceConversionSpec`).

## Entry points and empty programs

A program starts with its entry function ([`EntryFunction`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/printing/EntryFunction.scala)),
a parameterless `main` startup calls once, last:

| | Python | Java | Snap |
| --- | --- | --- | --- |
| entry function | `def main()` + final `main()` | `main(String[] args)`; loose `.jsh` code is its body | the green flag script |
| program variables | module variables | static fields of `Main` | project variables marked `VariablePosition.Program` |
| program functions | module functions | `public static` methods of `Main` (loose `.jsh` code: `static`) | custom blocks |
| locals of `main` | `main`'s variables | `main`'s variables | other project variables |

An empty program stays empty everywhere; Python writes it as `def main(): pass` + `main()`, while definitions without any statement to run (a module of classes) get no `main`. `ModuleLayout` places definitions in [definition order](#python-definition-order)
and the rest in `main`; Java writes global code as `public class Main` (`MoveMainMethodsToGlobalCode`); Snap dissolves the
entry function into the green flag (`EntryFunction.lowered`). Detached Snap scripts become uncalled functions
`unused_code`, `unused_code_2`, … (`BeProgram.unusedCodeName`), written apart in
[archives](programming-project-formats.md#writing-a-project). Variables keep place, type and initialization order on
every route (`VariablePlacementRoundTripSpec`).

### Python definition order

Python runs a module top to bottom, `BeExpression` has no such order. Writing Python and joining classes in the editors
use one rule, [`DefinitionOrder`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/DefinitionOrder.scala):
imports, then definitions (`def`, `class`, assignments whose value calls nothing), then script statements, each keeping
relative order. A definition stays among the script statements when it uses or rebinds a name an earlier script
statement bound or used, or calls a module function after one: after `n = int(input())`, `class Grid: size = n` stays.
The writer applies it to `BeExpression` (`ModuleLayout`), editors to the Parsed tree (`PythonDefinitionOrder`); an
opened answer is reordered once ([commits](structure-editor-drafts-and-commits.md#commits)):

```
as typed          in definition order
print(1)          class Box:
class Box:            pass
    pass          print(1)
print(Box())      print(Box())
```

### Main methods

`ProgrammingStateConverter.mainEntries(state)` lists where a run can start (the green flags) as
[`MainEntry`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/MainEntry.scala)s: a `path` (e.g.
`[class Second, function main(String[])]`), the `module` and the signature's `span`.

- Java: each class's `static void main(String[])`; later ones become
  the uncalled `main2`, `main3`, … (`JavaToNeutral.startName`).
- Python: at most one, the `main()` or `Main.main()` the module code's last statement calls without arguments.

`withEntry(state, path)` makes startup call the chosen start (`EntryFunction.startingAt`); the interpreter and the run's
Python start from it.

## Applied patterns and diagnostics

Every conversion returns a [`PipelineResult`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/PipelineResult.scala):
the output or the failing step, with each step's [diagnostics](messages.md#model) (`Notice`, `Loss`, `AppliedPattern`) in order, by
`PipelineLayer` (`byLayer`); `notices` is what the editor shows after a language switch. Patterns have stable
`PatternId`s and no inverse (writers write the form they produce); every Java and Python node has an
[`Origin`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/Origin.scala) (`Source(module, span)` or
`Replaced(pattern, of)`), so locations point at the source. `readingPatterns(language)` lists them; a selection:

| Reading | Layer | Patterns | Relevant |
| --- | --- | --- | --- |
| Java | Normalized | `java-compound-assignment`, `java-increment`, `java-array-brackets-after-name`, `java-redundant-parentheses-left-out`, `java-throws-clauses-left-out`, `java-lift-nested-methods`, `java-private-members-of-nested-classes-opened` (Java lets the whole outermost class use them) | yes |
| | | `java-move-main-methods-to-global-code` | no (the user's decision) |
| | Adjusted | `java-loop-over-characters` (`split("")`), `java-text-comparisons-to-operators`, `java-non-counting-for-to-while` (`i != 3` and other loops that do not count, reported only), `java-unsupported-statement`, `java-unsupported-expression`, `java-character-literal-to-text` (`'a'` → `"a"`, which may change the behavior: reported only, and said so) | yes |
| | Shared tree (binding) | `java-counting-loop-bound`, `java-widening-cast-left-out`, `java-whole-division-written-otherwise`, `java-empty-check-to-comparison` (`s.isEmpty()` → `s == ""`, `xs.isEmpty()` → `xs.size() == 0`), `java-override-written` (`@Override`), `java-abstract-without-methods-left-out`, `java-error-shown-by-message` (`"…" + e` → `"…" + e.getMessage()`) | yes |
| Python | Normalized | `python-augmented-assignment`, `python-comparison-chain`, `python-f-string-to-concatenation` (`f"Hi {name}"` → `"Hi " + str(name)`; with `!r`, a format or `=` unsupported), `python-redundant-parentheses-left-out`, `python-remove-main-guard`, `python-method-without-self-is-static` | yes |
| | | `python-print-to-error-stream` | no (written back) |
| Snap | Normalized, Adjusted | `snap-variable-getter`, `snap-intrinsic-helper-definitions` | no |
| | Adjusted | `snap-timed-speech`, `snap-comparison-chain`, `snap-unsupported-block` | yes |
| | Language independent | `snap-green-flag-scripts-in-order` | yes |
| Java, Python | Language independent | `error-classes-read-<language>` (`IOException` → `RuntimeException`) | yes |
| all | Language independent | `intrinsics-read-<language>`, `neutral-while-to-counting-for` | yes |
| | Shared tree (binding) | `whole-literal-to-decimal-literal` (`3` → `3.0`), `conversion-to-own-type-left-out` (`float(d)` → `d`, Python's `str(s)` of a text → `s`), `class-name-capitalized` (`class math` → `class Math`), `java-super-constructor-written` (`super();`) and `python-super-constructor-written` (`super().__init__()`) where a constructor leaves it out | yes |
| Arduino C | Shared tree (binding) | `arduino-counting-loop-bound`, `arduino-whole-division-written-otherwise` (as Java's) | yes |
| Python | Shared tree (binding) | `python-variable-type-written` (`x = 5` → `x: int = 5`), `python-signature-types-written` (`def twice(n)` → `def twice(n: int) -> int`), `python-attribute-type-written` (`self.name = name` adds `name: str`), `python-position-written-with-length` (`xs[-1]` → `xs[len(xs) - 1]`) | yes |

A C-family form that depends on types (`cfamily.CountingLoops`, `cfamily.WholeDivision`, Java's `JavaImplicitWidening`)
has one rule, used by the writer and by binding, which reports a source written otherwise at its statement (`ParsedSources.applying`). The
binder asks the source language's `WrittenForms` (`JavaWrittenForms`, `ArduinoWrittenForms`, `PythonWrittenForms`; none for Snap) rather than
checking the language. Python's writer writes every type binding knows, so binding reports each type a Python source
leaves out at its statement: a variable's where it is first assigned, a function's parameters and result (as
`ParsedTypeInference` found them, else `Any`), a class's attributes.

**Relevance** (`ReplacementPattern.relevant`): whether the change alters how the student's source looks once committed or
written back; unsupported parts are relevant. The [conversion analysis](#conversion-analysis) keeps only relevant
applications: gutter notes show what could change later; buttons warn only of what that action changes now; forced
commits, conversions and runs report the rewrites they apply, while automatic commits commit `Easy` drafts as typed and
never warn ([commits](structure-editor-drafts-and-commits.md#commits)). Student messages are `PipelineMessage`s (English and
German). `ConversionDiagnosticsSpec`, `SnapPhasesSpec`.

### Behavior differences

Java, Snap and Arduino C are views of one program. What lies too deep in a language to be rebuilt in the shared tree
behaves as in Python in every view, such as whole numbers that do not overflow and positions below 0 that count from the
end. What computes otherwise than the language as written, but needs no rewriting, is supported and reported as a
[`BehaviorDifference`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/BehaviorDifference.scala)
rather than refused: a stable id, a description in several languages and whether it is `silent`. A lowering wraps the
value in `NeutralExpression.Differing`; binding reports it at its statement (`ParsedSources.differing`) as a
`DiagnosticKind.BehaviorDifference` diagnostic. One that only the bound types show comes from
`ReadLanguageProfile.boundDifferences`. It rewrites nothing: `ConversionAnalysis.differences` holds
them apart from `reading`, and the structure editors show them as gutter warnings (`UncommittedMarks`), the silent ones
only when the editor setting `showSilentWarnings` asks for every warning. Those that are not silent are also among the changes of converting the program and of running it
(`ConversionAnalysis.target`). Java's (`JavaNumberModel.differences`,
`JavaProfile.positionFromEnd`, `JavaObjectText`):

| Id | Silent | Where |
| --- | --- | --- |
| `java-int-division-overflow` | yes | `n / d` of `int`s without a constant ruling out `Integer.MIN_VALUE / -1` |
| `java-int-without-overflow` | yes | whole division or remainder of `int` arithmetic that may overflow (`(a + b) / 2`) |
| `java-long-as-python-number` | no | whole division or remainder of `long`s |
| `java-object-as-text` | no | an object printed, converted to text or joined to one, alone or in a collection (`println(pet)`): Java writes `Pet@1e4a7dd4`, the program `<__main__.Pet object at 0x…>` as Python does. Writing Java reports it too, without a place |
| `java-position-from-end` | no | a position written negative (`xs.get(-1)`, `xs[-1]`, `String.valueOf(s.charAt(-n))`), at which Java stops; binding reports it, as only types tell it from a dictionary's key |

Not reported: a position only the run makes negative (`xs.get(i - 1)`), and Snap's `item 0 of` and Arduino's negative
positions, which count from the end too. Nor is `ord` of a text with more than one character, which stops the program in
Python, while the Java written for it (`Character.codePointAt(text, 0)`) takes the first character.

## Writing patterns

The writer's counterpart of reading patterns: what a target cannot hold is changed explicitly before writing and
reported. A [`WritingPattern`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/writing/WritingPattern.scala)
has a stable id and English and German descriptions, and reports unlocated `AppliedPattern`s (`applied`). A
`WritingRewrite` changes the tree, or only reports a place in it (`rewrite`, a message each), as its own Writing-layer step before the writer
(`LanguageWriter.patterns`, `prepared`). A change the writer makes as it writes is reported by the writer's own step:
`BeToJava` reports Java's two as it writes them (`JavaScope.reported`). Changes are not undone on reading back
([text is the state](#text-is-the-state)). `writingPatterns(language)` lists them:

| Writer | Pattern | Change, with a warning |
| --- | --- | --- |
| Java | `java-printed-values-joined` | printing several values prints one text joined with spaces |
| | `java-loop-variable-kept` | a loop variable used outside its loop is set from a fresh counter (`i = i2;`) |
| | `java-names-kept-apart` | a keyword, or a name that could otherwise hide a library name the writer writes unqualified, is renamed with a trailing underscore (`new_`, a class `math` → `Math_`) |
| | `java-untyped-as-object` | a parameter or result whose values agree on no type is written as `Object` ([type inference](type-inference.md)) |
| | `java-inherited-constructor-written` | a class made by its superclass's constructor, with values, gets one that passes them on |
| Java, Snap, Arduino | `java-positions-from-end`, `snap-…`, `arduino-…` | nothing: a position that is negative as written (`make()[-1]`, `xs[-n]`) is reported, since only Python counts it from the end |
| | `java-turtle-done-left-out`, `snap-…`, `arduino-…` | `turtle.done()` is left out: only Python's own turtle needs it |
| Java, Python | `java-error-kinds`, `python-error-kinds` | an error of a kind the language has no class for is one of the next broader kind (`NumberFormatException` → `ValueError`) |
| Python | `python-overloads-renamed` | overloads other than the one of fewest parameters become `name_<count>` |
| | `python-package-members-public` | package-private members become public |
| | `python-class-visibility-dropped` | classes become package-private (`public class Robot` → `class Robot`) |
| | `python-attribute-values-in-constructor` | an attribute's value made for each object (a list, an object, a call) is assigned in the constructor: in the class body all objects would share it |
| | `python-statements-in-main` | the statements of startup are written into `def main()`, called at the module's end (reported by the writer; `BeToPython.entryPoint`) |
| | `python-names-kept-apart` | the same for Python (`lambda_`, a function `print` → `print_`) |
| Snap | `snap-comments-without-block` | comments not on a block are removed |
| | `snap-program-variables-start-with-value` | a program variable declared without a value starts with its type's default |

All are relevant (the [conversion analysis](#conversion-analysis) and the switch notice report them).

**Names kept apart** have one rule, [`SourceNames`](../../modules/core/shared/src/main/scala/it/evadid/vm/naming/SourceNames.scala):
a program's name that is a keyword of the target language or a name of its own library the writer writes unqualified
(Java `Math`, `String`, `List`; Python `print`, `len`, `max`) would hide it, so the writer spells it with a trailing
underscore wherever it writes it (class names through `BeDataType.ClassType`) and reports it once (`NamesKeptApart`). A name that
source kept as written uses stays as the program spells it, wherever it is written (`KeptNames`): beside
`[flaecheVon(k) for k in …]`, which has no shared form, the function stays `flaecheVon`.
Library functions and calls the program does not define keep their names. Reading drops the underscore again, so the
name is kept apart only in the language that needs it. In a program's own text such a name is not renamed but reported
(`SourceNames.taken`, `UnsupportedReason.NameTaken`), for functions, methods, attributes, parameters, classes and variables alike.
`WritingPatternsSpec`, `VisibilityRoundTripSpec`.

**Valid names** have one rule too, in `SourceNames`: a name starts with a letter (also `ä`, `ß`) or `_` and goes on
with letters, digits and `_` (`isName`), in every language and for every reader of names in a text (the lexers,
`namesIn`). Java's `$` is left out, as Python could not spell such a name. The text editors' dialogs refuse the
reserved words and library names of their language (`validName`), since a name stands there as typed; the block editor takes them, and
the writers keep them apart as above. The keyword lists of the formatters (`PythonLayout`, `JavaLayout`) are a
different rule, the words after which a space stands.

## Reading text as written

Outside `vm/conversion`, text is read only through `ProgrammingStateConverter`: `readState`/`convert`, then
`read`/`toBeExpression`, `parse` for the Parsed layer, `snapDocument` for Snap XML. Editors read a single text with
`source(text, language)`, a treeless [`SourceView`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/SourceView.scala)
(declarations, unreadable spans, definitions with paths and spans).

- **One route for both text languages:** [`Pipelines.TextReading`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/Pipelines.scala),
  instantiated as `Pipelines.java` and `Pipelines.python`; nothing else picks a language's reading.
- **Per module as long as possible:** module-local steps (`TextFrontend.local`) are cached per module; steps needing
  other modules' facts (`TextFrontend.resolving`: `JavaFrontend.inProgram`, `PythonFrontend.inProgram`) are cached per
  module and facts, so editing a method body rereads only its module (`PipelinesSpec`). Parts are then joined
  (`java-join-modules`, `python-join-modules`), merged across languages (`neutral-merge`) and bound in one context, so
  Java and Python call each other (`CrossLanguageCallsSpec`).
- **Text details:** one lexer per grammar (`PythonLexer`, `JavaLexer`, `ArduinoLexer`, the last two on `cfamily.CFamilyLexer`),
  sharing `layer.Delimiters` and naming by `SourceNames` with each language's reserved words, and one token scan per
  language (`CFamilyTokens`, `PythonTokens`) on `layer.TokenScan`; `layer.ClosedText` checks text no grammar reads; unfinished text stays as unparsable nodes; Python's spans come from `PythonSourceText`'s offset map,
  never from searching text.
- **Snap's reader** (`snapcode.SourceParsing`) keeps one lazy `SnapSource` per text; DTDs are never resolved.
- **Analyses take states and expose no trees:** `read`, `parse`, `mainEntries`, `withEntry`, `uses`, `unsupportedParts`,
  `redeclaredLocals`, `redefinedFunctions`, `definitionPaths`, `completions` take a `ProgrammingStateTextBased` (`controlFlow`, for flowchart gutters, the
  text as written); `RawProgram` is Layer 0 only.

`SourceViewSpec`, `SourceBindingSpec`, `ReadingDiagnosticsSpec`, `SnapSourceSpec`.

## Formatting

Formatting is an edit of the text, not a converter: it changes only the whitespace between tokens, so the module
keeps its tokens and comments and reads as the same program; where it would not, or the code there cannot be read, it
fails and the text stays as written. `ProgrammingStateConverter.formatted(module, path)` formats one module, or the
definition at a structure path, through `TextReading.formatting`:

- tokens: [`CFamilyTokens`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/cfamily/CFamilyTokens.scala) (also
  `CFamilyInputLimits`'s counts), [`PythonTokens`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/pythoncode/PythonTokens.scala)
  (also `PythonSourceText`'s brackets and continuations);
- layout from the Parsed tree: `JavaLayout` (an opening brace on its header's line, one statement per line, `}` before
  `else`/`catch`/`finally`, binary operators spaced, 4-space indent and 8 for continued lines), `PythonLayout` (PEP 8
  indentation and spacing only: Python's line breaks are its syntax); both write through
  [`SourceLayout`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/SourceLayout.scala);
- style: [`LayoutStyle`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/LayoutStyle.scala), shared
  with the writers and `PythonStaticRules`, so written code is already formatted (`FormattingSpec`). Line breaks inside
  expressions are kept; blank lines are capped (Java 1, none at block edges; Python 2).

## Completion

Editors offer the members of the receiver before the cursor (`servers.`, `self.box.`), elsewhere the names in scope, from the program as written,
never by guessing: `ProgrammingStateConverter.completions(state, module, offset)` (
[`MemberCompletion`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/views/MemberCompletion.scala),
`CodeCompletionSpec`).

- The receiver's steps come from the tokens before the cursor
  ([`MemberAccess`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/views/MemberAccess.scala)); its type
  follows declared types only, as reading lowers them (Java generics erased), through locals
  ([`Scopes`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/Scopes.scala)), `this`/`self`,
  fields, method results, class names and Python library modules. An undeclared type offers nothing.
- Members come from the declarations of the program's modules and its libraries' files (bases included, private
  ones only within their class); a built-in value's from the operations' methods (`SharedOperations.methodsOf`), so
  only operations with a shared form are offered, spelled by the language's writer.
- Receivers resolve over the declarations, not through binding: the code being written does not bind.
- Where no receiver and dot precede the cursor (and it is in no comment, literal or number, `MemberAccess.writesName`),
  the names in scope are offered instead (`MemberCompletion.names`): locals and parameters (Python's include names
  assigned without a hint and `for` targets), the enclosing classes' members where Java names them alone, the
  program's functions, variables and classes, its libraries' classes, modules and Python `builtins`, the shared
  built-ins the language calls by a name or a class (`SharedOperations.calls`, minus names of libraries the program
  lacks), and the language's keywords (`SourceNames.reservedWords`). The editor asks for these on Ctrl+Space only; a
  typed dot asks for members.
- In the editor (`CodeMirrorRuntime.completion`), Enter and Tab accept the selected option as IntelliJ does: a method
  or function gets its parentheses, the cursor between them when it takes parameters (else after them); Tab also
  replaces the rest of the word after the cursor.

## Conversion analysis

`ProgrammingStateConverter.conversionAnalysis(state, targets)`
([`ConversionAnalysis`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/ConversionAnalysis.scala)) tells
editors what converting does: `reading` (relevant reading patterns) and per target `Blocked(error, message)`, `Lossless`
or `WithChanges`. Each `ConversionChange` keeps layer, step, the `Diagnostic` (kind, message, location) and the innermost definition's
path; `intrinsics` are information only. It is serializable and runs in the analysis worker
(`WorkerCommands.conversionAnalysis`).

With `normalize`, it also holds the
[`Normalization`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/Normalization.scala) of a
text state: each module written back from the shared tree (`ModuleConversion.rewriting`, formatted), when that
changes the text, with the pattern changes on the way and `normalized-text` changes for the rest, line by line: a line
changed (unless a pattern reports at it; with the words it leaves out, adds or replaces, e.g. „public ergänzt“), left out or added, blank lines, and once that indentation changes. The
component editor's commit button then reads „Normalize“, lists these changes in its tooltip, marks the located ones
in the gutter (`UncommittedMarks.notes`) and commits the normalized state.

A [`StructurePath`](../../modules/core/shared/src/main/scala/it/evadid/vm/conversion/layer/StructurePath.scala) names a
definition by its enclosing definitions, e.g. `[class Main, function draw(int)]`, Python module code `[module __main__]`;
paths do not shift when other text changes (`definitionPaths(state)`, `UmlClassDiagram.entityOf`).

## Snap reading and shared semantics

Snap is parsed by `SnapFrontend.parse`, lowered by `SnapToNeutral` (custom blocks to functions, green flag to the entry
function, detached scripts to `unused_code…`, `Owner.member` names to static classes) and bound like every language
(`Pipelines.snapToBe`). Its state is the lossless document (`SnapScalaModel.Document`); `SnapProgram` adds a program
view and the meta information; untyped variables take types from assigned values (`SnapVariableTypes`).
Snap's writer keeps what the shared tree holds: a local declared without a value is a `script variables` block where it
stands, a reporter in a script is an expression statement, text a slot would read as a number is a one-item `join`, and
a widening shown as text keeps its `float` block (`SnapExpressionSupport`, `SnapReporters`, `SnapControlFlow.shownWidening`).

`vm/conversion/intrinsics` fixes shared semantics: positions count from zero, missing list searches return `-1`, random
integer bounds are inclusive and random numbers follow from the run's seed, rounding is `floor(x + 0.5)`, `None` is distinct from zero and empty text. Directions count as in Python's turtle
(0 = right, counterclockwise), also in Snap's `point in direction`: Snap's own executor is not used, and the editor's
direction menu and dial show that convention ([Snap editor](snap-editor.md)).

The corpora in `vm/conversion/roundtrip` check normalized trees, writing fixpoints and interpreter behavior in each
language and through the other (`CorpusRoundTripSpec`); JVM `ExternalExecutionSpec` runs written programs with `javac`
and `python3`; `tools/dev/snap-conversion.browser.test.mjs` checks the bundled Snap runtime.

## Design rules and open points

Rules that keep the pipeline small (see also the hard rule above):

- Atomic steps opt in to an `EvaDataCache`; compositions never cache again. Cache keys are text or tree roots that
  cache their own hash. Editors run expensive steps only after a pause in typing and keep the latest result only;
  saving, submitting and grading use the current state at once.
- Neutral operators are a closed set; operators without a shared meaning (Python `is`, `@`) are unsupported with a
  reason. Python's `in` is membership, not an operator.
- Kept as text scans on purpose (they need no tree): layout metrics, `PromptTemplates`, `QualityGate`, test-code call
  names in `FunctionNameChecker`, `PythonModuleText.splitImports`, `CFamilyInputLimits`. Snap's block catalog
  (`SnapTurtleCatalog`) stays its own table. Java's scoping rules live once in `JavaLocals`; the lowering's own walk
  (`JavaToNeutral.Scope`) reads them.

Open:

- Several modules: located warnings (`SourceWarning` has no module), a Python program of several modules runs as its
  written conversion, a class defined in several modules is drawn and edited from the first; loose Java code (`.jsh`)
  is lowered per module; `Owner.name` staticness and built-in hiding look at the module's own language only; object
  programs across languages are checked as Python only.
- A class diagram for the block editor and Snap: through the Java writer and the Java UML route, never a second
  diagram builder.
- Error classes of a program's own, deriving from a built-in kind; `finally`.
- Arduino C: a variable made in a block and used after it is declared in the block, which does not compile; Java
  declares it before.
- `d.get(k)` without a default (no shared form for `None`).
