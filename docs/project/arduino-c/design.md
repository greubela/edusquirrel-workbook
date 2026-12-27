# Arduino C as a language of programming exercises

Status: **design**. Decisions E0, E1, C1 to C6b are made; open points are listed at the end.

Goal: the plant workshop's code tasks become stages of one programming exercise
([stages](../../architecture/programming-exercise-stages.md)) checked by unit tests. That needs an Arduino sketch to be
read, run, tested and written like a Java or Python program. Today the workshop marks its snippets as
`AppLanguage.C`, which is only a name (ordering snippets, syntax colours); no frontend reads it and no writer writes it.

Follow-up designs in the same series: a workbook level ("Niveau", one variant per level of a task) and the plant
workshop rebuilt on stages (`docs/project/plant-workshop-stages/`, written when they start).

## Decisions

- **E0 Arduino C is not C.** Arduino C (the Arduino dialect: C++ with `String`, `setup`/`loop` and the Arduino
  library) is a language of its own, `AppLanguage.ArduinoC` (name "Arduino C", file ending `ino`), not a form of
  `AppLanguage.C`. Everything below is about Arduino C; `AppLanguage.C` stays as it is. The workshop's ordering
  snippets switch to Arduino C.
- **E1 Own language.** Arduino C becomes a text language of its own (frontend, writer, Arduino library), not Java
  statements dressed as Arduino C: a hidden second way would show "Java" and need its own `.ino` translation.
- **C1 Breadth.** The reader understands broader Arduino C, not only the workshop's subset: global and local variables with
  `const`, functions (`int`, `long`, `float`, `double`, `bool`, `char`, `void`), `if`/`else`, `while`, `do`/`while`,
  `for`, `switch`, `break`/`continue`, arithmetic, comparison, logic and compound assignment, string literals, arrays
  (fixed size, initialiser lists, indexing) and `struct`s (fields, initialisers, member access). What it does not
  understand stays as an unsupported node with its reason, as in the other frontends.
- **C1b Pointers.** Only pointers to structs and arrays: `&s`, `p->f`, `*p` of a struct and arrays as parameters read
  as references to the object, which the neutral layer already has. Pointers to scalars, pointer arithmetic, `malloc`
  and casts between pointer types are unsupported: the neutral layer has no memory model, and one would touch every
  language.
- **C2 Converting.** Arduino C converts both ways like Java and Python: an Arduino C frontend reads to the neutral layer and an Arduino C writer
  writes from it, so a program can switch between Arduino C, Python and Java tabs where an exercise offers them.
- **C3 Arduino library.** `pinMode`, `digitalWrite`, `digitalRead`, `analogRead`, `analogWrite`, `delay`, `millis`,
  `Serial.begin`, `Serial.print`, `Serial.println` and the constants `HIGH`, `LOW`, `INPUT`, `OUTPUT`, `A0` to `A5`
  form one library with one operation table, like the turtle's (`TurtleOperations`). Its calls go to recording stubs
  (`ExecutionRecording`); unit tests set the values `analogRead`/`digitalRead` answer and check the recorded calls.
  `Serial.print*` writes to the console. Python and Java spell the operations the same.
- **C4 Running.** A run of a sketch calls `setup()` once, then `loop()` once. `delay` is recorded, not waited for.
  Unit tests call single functions directly.
- **C5 Integer width.** `int` is 32 bits, as in Java, so converting between Arduino C and Java keeps every type. On an
  Arduino Uno `int` is 16 bits: a value above 32767 overflows on the board but not in the browser.
- **C6 Texts.** Arduino's `String`, string literals and `char[]`/`char*` holding text are all read as texts. The
  `char` forms read only as whole texts: `strlen`, `strcmp`, `strcpy` and `strcat` as the text operations, a `char*`
  as text the one exception to C1b. Indexing a single `char` reads as a character of the text; writing the terminating
  `'\0'` or past the array's length is unsupported. Two read forms for one thing are a deliberate exception to "one
  way to do a thing", as sketches use both.
- **C6b Written texts.** The Arduino C writer writes every text as `String`, its operations as `String` methods: one
  written form, without fixed lengths, matching the texts of Python and Java.
- **S-A5 Own writer.** Arduino C has its own writer (`BeToArduino`, `ArduinoWriter`) beside Java's, not a mode of
  `BeToJava` and not a shared C-family core: Arduino C lacks Java's collections and classes with methods, so the
  overlap is small. Rules both writers apply (operator precedence, literals, true division) live in one place both call.
- **S-A1 Library as a module.** The Arduino library is a third `BeModule` beside `Turtle` and `SystemFunctionality`:
  `BeModules.Arduino` with its operation table (`ArduinoOperations`), its recorded command (`ModuleCommand.Arduino`)
  and its dependency in `KnownDependencies`. Its calls are recorded like the turtle's, through `ProgramRunRequest` and
  `ProgramRunRecord`.
- **S-A2 Start calls at joining.** Joining a sketch's parts appends `setup()`, then `loop()`, as statements of the
  program, when the sketch defines them without parameters (`ArduinoToNeutral.joined`). The writer removes trailing
  calls of the program's own `setup()`/`loop()` and writes a program's start statements into a generated `setup()`. A
  Python program written as Arduino C and read back therefore defines `setup()`.
- **S-A3 Pin values in tests.** A test gives each pin a sequence of values (`A0: 300, 700`). Each `analogRead` or
  `digitalRead` of the pin answers the next value, then the last one stays; a fixed value is a sequence of one. The
  sequences are part of the run request, beside its limits.
- **S-A4 Module code as a property.** Whether a language's programs hold module code (statements, functions and
  variables outside any class) is one property, `SourceKind.holdsModuleCode`, read for a language through the kind of
  its whole-program text. Checks that mean module code read it instead of comparing with `Python`; checks of Python's
  own syntax stay.
- **S-A6 Qualified library calls.** Python and Java spell the library's calls and constants with the module name, as
  every module but the turtle (`BeModules.qualifiedName`): `Arduino.pinMode(13, Arduino.OUTPUT)`, the same names in all
  languages; Arduino C writes them bare (`pinMode(13, OUTPUT)`).
- **S-X1 Structs not supported for now.** No workshop task needs structs, and the shared tree does not keep that C
  copies a struct on assignment. Each struct type, definition and member access reads as unsupported with the reason
  "Structs are not supported yet" (`ArduinoUnsupported.structsSupported`), and the writer writes no class as Arduino C.
  Their reading and conversion stay in place for when they are supported.
- **S-E1 Editor without dialogs.** The Arduino C tab is the structure editor of module code, as Python's: the sketch as
  text and its class diagram (structs, functions), starting at `setup()`. It has no structure dialogs: functions and
  structs are added as text.

## Architecture

Each transformation is its own pipeline step or pattern, as small as it can be, so every step is visible in the
pipeline and testable on its own (as in `JavaFrontend`, `PythonFrontend`).

- `AppLanguage.ArduinoC` and `SourceKind.ArduinoSketch` (`ino`, persisted `arduino-sketch`): one sketch per
  module.
- `ArduinoFrontend extends TextFrontend` in `vm/conversion/arduinocode/`: `ArduinoTokens`, `ArduinoGrammar` and
  `ArduinoProgramParser`
  (Parsed), then layers of single patterns:
  - Normalized: redundant parentheses, `x += 1`/`x++` as one assignment form, `for` with one counter as a counting
    loop, `do`/`while` and `switch` as their neutral forms or unsupported.
  - Adjusted: a `struct` as a class with fields only; `&s`, `p->f`, `(*p).f` as references and member access
    (C1b); arrays as fixed-size lists; `setup`/`loop` as the program's start (C4); unsupported constructs with reasons.
  - Lowered: `ArduinoToNeutral` with the program's facts (types, scopes), then Arduino C's spellings of built-ins and the Arduino
    library (`ReadIntrinsicCalls`).
- `ArduinoWriter` in `vm/conversion/arduinocode/`, registered in `LanguageWriter.all`: writing patterns like Java's (types from
  hints, `struct` for field-only classes, an Arduino C spelling per intrinsic); constructs Arduino C cannot express (dicts, sets,
  classes with methods) are reported as not writable, as Java does for what it lacks.
- Arduino library: `ArduinoOperations` (one record per operation: name, spellings, arguments, what a call records)
  beside `TurtleOperations`; a `KnownDependencies.arduino` dependency; the recording prelude generated from both tables.
- `Pipelines.textReadings` gains the Arduino C reading, so editor features (completion, diagnostics, layout) follow.

## Tests

- Core: one round-trip spec per direction with a program of about 15 lines covering what the others do not
  (Arduino C → neutral → Arduino C; Python → Arduino C; Arduino C → Python run with recorded calls), extending the existing conversion specs.
- One unit-test spec: a sketch's function called with a set `analogRead` value, its recorded calls checked.

## Open points

- Block (Snap) view of Arduino C programs: none until an exercise needs it.
