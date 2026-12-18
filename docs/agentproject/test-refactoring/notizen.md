# Arbeitsnotizen Test-Refactoring (Thread „Testdateien refactoren und ausdünnen“)

Stand dev: 97ba8ac9. Verschiebung ProgrammingStates (workbook.interactions.programming.state → vm) NOCH NICHT in dev.
196 Testdateien importieren das state-Paket → Änderungen dort erst nach der Verschiebung.
Umfang: ~690 Testdateien, 3366 Tests, ~71k Zeilen (core shared 45k, client 17k, browser tools/dev 5.5k).

## Hilfsmethoden (Duplikate)
- `converted(state, language)` (convertToLanguage + losesFunctionality-Check + fail) in 14 Specs (vm/conversion, NativeSnapRoundTripSpec)
- Turtle-Zeichnung `state.toBeExpression.turtleCommandExecutionInfo.completedCommands(.flatMap(_.args))` in 18 Specs (drawing/drawn/commands/distances/turtle)
- `snapOf(python): Either` 5x identisch
- `python(src)`/`java(src)` = ProgrammingState.fromRaw(.., KnownDependencies.libraries), `java(main, members)` wraps class Main ~25x
- `rendered(state, language)` / `text(state, language)` 3x
- `shape(value: Any)` Product-Printer in Java/PythonGrammarSpec, Java/PythonSourcePatternsSpec
- Language-map-Resolver-Stub (`new LanguageMapIdResolver(...){ resolveMap = humanMap(id).map(forEverySecond) }`) 5x in gpt/programming specs
- `roundTrip[T: ReadWriter]` 5x (Codec-Specs)
- client: `python(source): BeProgram` 4x (BlockEditor, ultrichdemo); `english` Language-Map-Lader 2x (Java/MultiModuleEditorSpec)
- server: `fake[T](kind)(handle)` Proxy 2x (CommandLogWriterSpec, SqlEditorExecutionSpec)
- intrinsics(state) 2x (SetAlgebra/SetDict)

## Obsolet
- `EvaEntityName`/`EvaParsingHint` existieren im Main-Code nicht mehr (D9: kein Seitenkanal):
  PythonTypeHintConversionSpec: „printer comments …“, „entity-looking text …“, „printer hints …“, „printer-generated instance method named main …“;
  ProgrammingStateConversionSpec: „entity hints inside literals cannot hide a Java class“, Teilassertion in „generated Java is a complete Main class without source-name hints“

## Redundanz-Kandidaten
- ProgrammingStateConversionSpec „class words inside Java comments and strings…“ ≈ StructuredProgrammingStateSpec „class words inside strings, multiline strings and comments…“
- PythonTypeHintConversionSpec „Python class with two typed methods round trips through Java“ ≈ StructuredProgrammingStateSpec „Python classes with two typed instance methods…“
- ProgrammingStateConversionSpec „full Java state execution distinguishes wrong square sides and turns“ (prüft nur: andere Programme zeichnen anders)
- StructuredProgrammingStateSpec letzte 7 Regressionstests → in breite Fälle falten
