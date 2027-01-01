# Language profile

Every rule whose answer depends on the programming language lives in one place per language, reached through one
switch. Conversions themselves are described in [programming conversions](programming-conversions.md).

## Rules

- **One `LanguageProfile` per language** (`vm.conversion.LanguageProfile`, one object next to each frontend:
  `JavaProfile`, `PythonProfile`, `ArduinoProfile`, `SnapProfile`, `EvaProfile`). `LanguageProfile.of(language)` is the
  only switch on the language. A profile names its frontend's and writer's parts rather than reimplementing them, and
  every language answers every question (abstract members), so no language falls to another's rule through an `else`.
  - Languages read from source have a `ReadLanguageProfile` (named by their `LanguageFrontend`) with what binding needs:
    `SourceSyntax` for kept source, `WrittenForms`, `arranged`.
  - Writers stay per source kind; a profile holds its kinds' writers (`LanguageWriter.forKind` reads them), the first
    writes a whole program.
- **`ParsedProgram` has no language cases**: one type holding its frontend and its trees. What `SourceView`,
  `SourceUses`, `MainEntry`, `ControlFlow`, `AtomarModules` and `readState` ask per language, each language answers in its
  `ParsedReading` (`JavaParsedReading`, `PythonParsedReading`, `ArduinoParsedReading`). A rule of one language only
  (BlueJ's loose code) reads that language's trees through `ParsedProgram.of`.
- **How a language is shown is core**: the profile says `displayName`, `mark`, `view`, `charted` and `download`; the
  client keeps only what needs the DOM, the icon files (`UiIcon.of`) and the editors (`EvaEditorConfig.tabs` picks the
  editor of the language's `view`). A language without a profile shows its own name, the source mark and text.
- **Package `cfamily`** holds what Java and Arduino C share: token scan and input limits (`CFamilyTokens`,
  `CFamilyInputLimits`), lexer rules (`CFamilyLexer`; each language keeps its operators and number spellings), numeric
  widths and the number model's differences (`NumericWidth`, `WholeNumberModel`), and how both write a true division of
  whole numbers, Python's remainder and a counting loop's head (`WholeDivision`, `FlooredRemainder`, `CountingLoops`).
  Both read a whole-number division spelled with a decimal operand as the division of the whole numbers, and report a
  loop bound or division they write back otherwise, each with patterns naming its language (`JavaWrittenForms`,
  `ArduinoWrittenForms`), as the texts students read name it.
- **Text rules shared by every language** are in `conversion.layer`: the delimiters every grammar reads (`Delimiters`),
  the character rules of the token scans (`TokenScan`) and the checks on text no grammar reads (`ClosedText`, by the
  reading's `TextStyle`). Python's grammar has its own lexer (`PythonLexer`).
- **Names follow `vm.naming.SourceNames`**: one rule for the characters of a name in every language, each language's
  reserved words, which its lexer rejects as names and its writer keeps apart, and the entry function's name
  (`SourceNames.entryFunction`). The token scans also keep Java's `$` inside a word, so laying out a text the readers
  reject never splits a name. The name a function has in the shared program is `FunctionNames`.
- **A computed number reads as `NumberText`** wherever it is shown as Python's `str` would: `print`, turtle `write`,
  run logs, Arduino's pin names, review sheets and the program data preview.
- **Which programs run as written is a rule of execution**: `RunnableProgram.runsAsWritten` (Python of one module, the
  language Pyodide runs); runs, traces, the worker and the editor's conversion hint ask it.
- **Two ways to runnable Python, the reason at both**: the Python students see and the Python that runs come from one
  writing (`RunnableSource.module`), differing only in where turtle calls go; unit tests print a program apart
  (`UnitTestModule`), in a layout of their own, and run any program without untranslatable parts.
- **Every built-in spelling is in `IntrinsicSpellings`**, Snap's blocks included: `round`, `pick random`, `url`, the
  menu blocks `sqrt of`/`abs of`/`length of text` (a spelling's `options`), the turtle blocks and `say`/`think`. Every
  reader and writer goes through the table. Left by hand, each with its reason at its place: casts, `random()` over
  [0, 1) and Arduino's exclusive `random` bound, Snap's 1-based positions and the custom reporters Snap lacks
  (`SnapIntrinsicBlocks`). Operators read through `OperatorIntrinsics` (`readCFamily` for Java and Arduino C); Snap's
  operator blocks are one table (`SnapControlFlow.OperatorToSnapReporter`) its reader reads back.
- **The themes also hold what reading needs beyond calls**, so the binder has no case per language: constants written
  as names or fields (`IntrinsicField`: `Math.PI`, `pi`, Arduino's `HIGH`), calls known to have no shared meaning
  (`UnsupportedCall`), and how uses are resolved whose meaning needs the operands' types (`TypedResolution`, listed by
  each theme: methods of texts and collections, set algebra on operators and `issubset`, `len`, `index_of(xs, v)`,
  Python's `remove`/`pop`, Java's `repeat`). The binder asks them at one place (`IntrinsicSpellings.resolve`) and has
  no case per language; what needs no types is resolved before binding (`ReadIntrinsicCalls`). A negative bound
  counting from the end is said by the lowering (`fromEnd` on `Index` and `ListOperation`).
- **Writers write from the same tables**: an operation a language writes as a method of its receiver takes its name
  from the theme's `methods` (`IntrinsicSpellings.methodName`; where several names mean one operation, the first is
  written: Python's `discard`, Java's `trim`), and Python's set operators from the table the binder reads them by
  (`SetIntrinsics.operator`: `a | b`, `a >= b` of two sets). A writer keeps by hand only forms that are no such method:
  subscripts, `len`, `in`, constructions and the wrappers around a method (`list(d.keys())`, `d.pop(k, None)`).
- **Several spellings of one thing are unified once**: if a language has several spellings for the same thing, its
  normalizer unifies them where that is unambiguous without types, otherwise the binder does through the intrinsics
  tables. Each such resolution is a data type of its own (replacement pattern or typed resolution), not part of the
  other reading or binding logic. Reader, binder and writer have no language cases.
- **A built-in's name is the built-in's alone**: the names a language's library takes (`SourceNames.libraryNames`), its
  constants' (`pi`) and console output's (`print`, `println`) are reserved on reading as keywords are
  (`IntrinsicSpellings.reservedNames`). A function, class, variable or parameter a program names so is renamed with a
  trailing underscore wherever it stands (`ReadIntrinsicCalls`: a function `len` and its calls become `len_`), as the
  writers keep such names apart; naming styles read the underscore back, so a writer of another language writes the
  plain name. Reading and binding therefore need no check whether the program shadows a built-in; only a library the
  program holds as its own definitions (Java's `WorkbookHelper`, Python's `index_of`) still shadows its spellings.
- **Snap has no Python names**: a block the table gives no meaning (`doWait`) is read as a call of its selector. The
  block catalogue is Snap's palette alone (selector, tab, slot kinds, injected blocks); a custom block's name follows
  from its spec (`SnapCustomBlockRules.functionName`).
- **Unit tests take the turtle from `TurtleOperations`**: a test records every operation by each of its names; the
  arguments a call may have and the calls a test compares follow from the operation's own decoding.
- **"Unsupported" is decided once per language**: what a node cannot do on its own is its language's adjusting step's
  (`JavaUnsupported`, `PythonUnsupported`, `ArduinoUnsupported`). The lowering adds only reasons that need more than the
  node, listed in each adjusting step's documentation, and returns them as values; a shape the adjusting step excludes
  is an invariant of the lowering.

## Open points

- **Snap's own wording for kept source**: `SnapProfile.sourceSyntax` describes what Snap's reading keeps as written in
  Python, as Snap's blocks have no text of their own; a wording of Snap's own is a project of its own.
- **Symmetric difference without a shared form**: Python's `symmetric_difference`, `symmetric_difference_update`, `^`
  and `^=` on sets are read through `SetAlgebra.SymmetricDifference` in `SetIntrinsics`, as no other language has a
  form of its own for it. This stays as it is; a shared intrinsic would follow only once another language needs one.
- **To do: `len` beyond lists**: Python's `len` on texts, sets and dictionaries is placed in the list topic
  (`ListIntrinsics.lengthFunction`). It moves to a topic of its own at the next recut of the topics.
