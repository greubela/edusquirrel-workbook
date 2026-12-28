# Language profile

Status: design

Goal: every rule whose answer depends on the programming language lives in one place per language, reached through one
switch, instead of `match`/`==` on the language at about 45 places. Scope: the whole cross-cutting topic "language
knowledge without a language profile" of the architecture review (switches, built-in spellings, writer selection,
Arduino copying Java, Snap through Python names, unit tests depending on Snap, "unsupported" decided twice).

## Decisions

1. **One `LanguageProfile` per language** (`vm.conversion.LanguageProfile`, one object per language next to its frontend:
   `JavaProfile`, `PythonProfile`, `ArduinoProfile`, `SnapProfile`, `EvaProfile`). `LanguageProfile.of(language)` is the
   only switch. A profile names its frontend's and writer's parts rather than reimplementing them; every language answers
   every question (abstract members), so no language falls to another's rule through an `else`.
   - Languages read from source have a `ReadLanguageProfile` (named by their `LanguageFrontend`): what binding needs
     (`SourceSyntax` for kept source, `WrittenForms`, `arranged`).
   - Writers stay per source kind; a profile holds its kinds' writers (`LanguageWriter.forKind` reads them from the
     profiles), the first writes a whole program.
2. **`ParsedProgram` without language cases**: one type holding its frontend and its trees; what `SourceView`,
   `SourceUses`, `MainEntry`, `ControlFlow`, `AtomarModules` and `readState` ask per language, each language answers in
   its `ParsedReading` (`JavaParsedReading`, `PythonParsedReading`, `ArduinoParsedReading`, named by the frontend as
   `trees`). A rule of one language only (BlueJ's loose code) reads that language's trees through `ParsedProgram.of`.
3. **The client's language rules in the core profile**: the profile says how a language is shown (`displayName`,
   `mark`, `view`, `charted`, `download`); the client keeps only what needs the DOM, the icon files (`UiIcon.of`) and
   the editors (`EvaEditorConfig.tabs` picks the editor of the language's `view`, for text its code component). A
   language without a profile shows its own name, the source mark and text. A preview shows a text language's entry
   point (`ProgramEntryPoint.source`); a download's media type is its format's (`ProgrammingProjectFormat.mediaType`).
4. **Package `cfamily`** for what Java and Arduino C share: the token scan and input limits (`CFamilyTokens`,
   `CFamilyInputLimits`), the lexer rules (`CFamilyLexer`, each language naming its names, operators and number
   spellings), numeric widths and the number model's differences (`NumericWidth`, `WholeNumberModel`), and how both
   write a true division of whole numbers and a counting loop's head (`WholeDivision`, `CountingLoops`). The character
   rules Python's scan shares are in `layer.TokenScan`.

5. **Which programs run as written is one rule of execution**, not of the language: `RunnableProgram.runsAsWritten`
   (Python of one module, the language Pyodide runs); runs, traces, the worker and the editor's conversion hint ask it.

6. **Two ways to runnable Python, the reason at both**: the Python students see and the Python that runs come from one
   writing (`RunnableSource.module`), differing only in where turtle calls go; unit tests print a program apart
   (`UnitTestModule`), as they run only the subset with no part to raise, in a layout of their own.

7. **Every built-in spelling in `IntrinsicSpellings`, Snap's blocks included**: Snap's `round`, `pick random`, `url`, and
   the menu blocks `sqrt of`/`abs of` and `length of text` (a spelling's `options`, written first and read where they
   stand) are spellings like `Math.abs`; Snap's reader and writer go through the table, Arduino C's writer too. Left by
   hand, each with its reason: casts, `random()` over [0, 1) and Arduino's exclusive `random` bound, Snap's 1-based
   positions (`letter of`, list blocks) and the custom reporters Snap lacks (`SnapIntrinsicBlocks`).
8. **Unit tests take the turtle from `TurtleOperations`**: a test records every operation by each of its names; the
   counts of numbers and texts a call may have and the calls a test compares follow from the operation's own decoding,
   not from Snap's palette.
9. **Snap without Python names**: Snap's built-in blocks (turtle, `say`/`think`) are its spellings in
   `IntrinsicSpellings`, read through the table like every Snap spelling, and a block the table gives no meaning
   (`doWait`) is read as a call of its selector. The block catalogue is Snap's palette alone: selector, tab, slot kinds
   and the blocks the editor injects. The name a function has in the shared program is `FunctionNames`; a custom
   block's name follows from its spec by `SnapCustomBlockRules.functionName`.
10. **"Unsupported" decided once per language**: what a node cannot do on its own is its language's adjusting step's
    (`JavaUnsupported`, `PythonUnsupported`, `ArduinoUnsupported`); the lowering adds only reasons that need more than
    the node, listed in each adjusting step's documentation, and returns them as values, without exceptions.

## Open decisions

- Snap's own wording for kept source: `SnapProfile.sourceSyntax` describes what Snap's reading keeps as written in
  Python, as Snap's blocks have no text of their own; a wording of Snap's own is a project of its own.
