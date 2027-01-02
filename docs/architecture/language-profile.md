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
- **Everything about a shared operation is one entry**, a `SharedOperation`, for intrinsics and operators alike, composed
  of parts that know nothing of each other:
  - `signature` (`OperationSignature`): the same for every call, a method typed by the collection it is called on, a
    construction typed by its items, or any number of values;
  - `notations`: per language how it is written and what else is read as it, each a `SourceForm` (a call by name, a
    method, a field, an operator, an index, a `Shape` of several such as `math.floor(x + 0.5)`, or `Syntax` of its own);
    Snap's blocks are calls of their selector, a menu choice (`sqrt of`) their `options`;
  - `behaviour` (`vm.execution.behaviour.Behaviour`): what the shared runtime does with the evaluated operands.
- **Themes list their operations, everything else is derived** (`SharedOperations`): reading, the writers, the
  runtime, completion, Snap's operator blocks and class diagrams ask it, and none has a table or a case per operation
  of its own. To add an operation, add its entry to a theme; only a form that is `Syntax` also needs its language's
  lowering and writer. A call finds its entry by the `SharedFunction` it means.
- **Reading goes from the special to the general**: a theme's `patterns` (`CallPattern`: calls that mean an operation by
  their arguments, such as `Map.of(k, v)`), then the notations; both before binding (`ReadIntrinsicCalls`). A use whose
  meaning needs its operands' types is a `TypedResolution` of its theme (methods of texts and collections, set algebra
  on operators, `len`, `index_of(xs, v)`, Python's `remove`/`pop`, Java's `repeat`), which the binder asks at one place
  (`SharedOperations.resolve`). Calls known to have no shared meaning are the theme's `unsupported`. A negative bound
  counting from the end is said by the lowering (`fromEnd` on `Index` and `ListOperation`).
- **Writers write an entry's first form** through `FormWriter`, the counterpart of reading it; each language's writer only
  says how operands stand in it. By hand stay the forms that are `Syntax` and what wraps one (`list(d.keys())`,
  `d.pop(k, None)`), casts, `random()` over [0, 1), Snap's 1-based positions and the custom reporters Snap lacks
  (`SnapIntrinsicBlocks`), each with its reason at its place.
- **Several spellings of one thing are unified once**: if a language has several spellings for the same thing, its
  normalizer unifies them where that is unambiguous without types, otherwise the binder does through the
  shared operations. Each such resolution is a data type of its own (replacement pattern or typed resolution), not part of the
  other reading or binding logic. Reader, binder and writer have no language cases.
- **A built-in's name is the built-in's alone**: a function, class, variable, parameter or attribute named like a keyword
  (`SourceNames.reservedWords`) or like something the language's library provides (`SourceNames.libraryNames`) is reported
  while typing and stays as typed (`NameTaken`). Only a language switch renames: a writer spells a name the target takes
  with a trailing underscore, and reading drops it again. Reading and binding therefore need no check whether the
  program shadows a built-in.
- **Whether a variable hides a function** is the profile's (`ReadLanguageProfile.variablesHideFunctions`: Python and Arduino
  C yes, Java and Snap no); calling a hidden one is reported (`CalledValue`).
- **Further names belong to the entry**: another spelling of a library function is one more name in its notation, for one
  language. Suggestions and class diagrams show only the name writers write (`SharedOperations.isShown`).
- **Snap has no Python names**: a block no operation is written as (`doWait`) is read as a call of its selector. The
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
  and `^=` on sets have a relation of their own in `SetIntrinsics` (reported as unsupported), as no other language has a
  form of its own for it. This stays as it is; a shared intrinsic would follow only once another language needs one.
