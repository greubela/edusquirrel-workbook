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

## Open decisions

- Where the client's table for browser-only language facts (icon, display name, editor tab, CodeMirror mode) lives, and
  whether the download format moves to `SourceKind`.
- Execution ("runs as Python") as a profile member.
- Package `cfamily` for what Java and Arduino C share.
- Snap without Python names: Snap's kept source and block catalogue in Snap's own terms (`SnapProfile.sourceSyntax`
  describes kept source in Python until then).
- Unit tests taking the allowed turtle operations from `TurtleOperations`, not from Snap's catalogue.
- Built-in spellings only in `IntrinsicSpellings`; "unsupported" decided once per language.
