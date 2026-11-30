# Programming state meta information (design, in progress)

Status: design for branch `claude/state-meta-information`; it replaces the print-and-reparse third converter of
[programming conversions](programming-conversions.md) once implemented.

## Goal

`BeExpression` describes a program's structure completely and in one way: program (module) variables, locals of a
function, static and instance members of classes, the entry function. Each language state additionally carries
`ProgrammingStateMetaInformation`: what its language cannot show itself but a later conversion needs, so that every
conversion keeps variables, functions and classes in their place. A state built from raw text has the defaults of its
language; a state built from a `BeExpression` (`toJavaState`, `toPythonState`, `toSnapState`) derives its meta
information from the expression's structure. Printing a `BeExpression` and reading the text back as raw source is no
conversion: it would lose the meta information.

## Types

```scala
sealed trait ProgrammingStateMetaInformation {
  def forLanguage: ProgrammingLanguage
  def availableDependencies: Set[BeDependency]
}

final case class JavaStateMetaInformation(availableDependencies: Set[BeDependency],
    /** Main holds module code (program variables and functions, main as the entry function), not a class. */
    mainIsModule: Boolean) extends ProgrammingStateMetaInformation

final case class PythonStateMetaInformation(availableDependencies: Set[BeDependency]) extends ProgrammingStateMetaInformation

final case class SnapStateMetaInformation(availableDependencies: Set[BeDependency],
    variables: Map[String, VariableConfig],      // by Snap name
    functions: Map[String, FunctionConfig])      // by block spec: signature types, own variables
    extends ProgrammingStateMetaInformation

final case class VariableConfig(name: BeEntityName, associatedType: BeDataType, position: VariablePosition)

enum VariablePosition {
  case Program                                   // Python module variable, Java static field of a module Main
  case LocalOf(function: BeEntityName)           // e.g. a local of main
  case StaticOf(owner: BeEntityName)             // static field of a class, e.g. Main.count
}
```

Meta information is serialized with its state. As a requested exception to the persisted-data policy, reading falls
back to the schema before meta information (`usesDependencies`; `ProgrammingState`'s `LegacyPayload`): Java gets raw
Java's meta information, Python and Snap keep their libraries.

## Defaults of raw text

| Raw text | Meta information |
| --- | --- |
| Java | `mainIsModule = false`: `Main` is a class; its static fields and methods are static members, `main(String[] args)` is a static method that startup calls (`Main.main()`). |
| Python | none needed: module variables are program variables, `def main()` + `main()` is the entry function, classes are classes. |
| Snap | every project variable is a program variable; numbers are `float`; the scene header's meta information, when present, overrides this. |

## Converters

1. Raw text → state: `fromRaw`, with the language's default meta information.
2. State → `BeExpression`: the language's parser, guided by its meta information (Java with `mainIsModule` maps `Main`'s
   statics to program variables and functions and `main` to the entry function; Snap places each variable by its
   `VariableConfig`).
3. `BeExpression` → state: `toJavaState` / `toPythonState` / `toSnapState` print the program and record the meta
   information its structure implies (module code printed as Java gives `mainIsModule = true`; a class `Main` with
   static members gives `false`; Snap records every variable's position and type and every block's types).

So raw Java converts to Python as `class Main` with static members and a final `Main.main()`, while Python module code
converted to Java and back stays module code.

## Static class members in BeExpression

`BeDefineClass` gains static attributes next to its static methods. Code inside the class reads them unqualified; other
code as `Owner.name`. The interpreter keeps them per class. Python prints them as class attributes (`count: int = 3`)
and static methods with `@staticmethod`; Snap keeps them as project variables named `Main.count` whose `VariableConfig`
is `StaticOf(Main)`, and methods as blocks named `Main.main`, so the reader restores the class.

## Snap header

The scene's code-mapping header holds all of Snap's meta information as one JSON entry (single source of truth),
replacing today's `variables` lines and the blocks' `<header>` signatures. Snap's own editor keeps it unchanged.

## Edits

- `ProgrammingStateJavaStructured.mergeInto(functionName, fullFunctionDefinition)` (and Python's counterpart) replace or
  add one function and re-check the meta information: a second `main` makes `mainIsModule` impossible, so the state
  falls back to `false` (Python then shows `class Main` and calls `Main.main()`).
- A Snap edit is read with the previous meta information. A name that would mean two variables (a new program variable
  named like a local) renames the local everywhere, in the program and in the header, so reading back stays unambiguous.

## Phases (each with tests, all suites green)

1. Static class members in `BeExpression`: tree, interpreter, Java and Python readers and printers. **Done**: Python marks
   them `ClassVar[T]`; an unannotated class attribute is static when the program uses it as `Owner.name` and no method
   uses it through `self`. A program whose state depends on a library cannot define a class of that library's name.
2. Meta information types, codecs and state attributes (replacing `usesDependencies`); persisted snapshots rewritten.
   **Done**: Java and Python states hold their meta information, Snap derives it (its header entries follow in phase 4),
   `mainIsModule` is `true` for raw Java until phase 3; the previous schema is still read.
3. Java: `mainIsModule`, raw default `false`, `toJavaState`.
4. Snap: JSON header meta information, raw default all-program, `toSnapState`, static members as `Owner.name`.
5. `toPythonState`; `convertToLanguage` uses the three `to…State` converters; print-and-reparse removed.
6. `mergeInto` and Snap edits with conflict renaming.
7. AGENTS.md hard rule, docs, round-trip specs for every language pair and position.
