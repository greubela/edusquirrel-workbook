# Programming state meta information

`BeExpression` describes a program's structure completely and in one way: program (module) variables, locals of a
function, static and instance members of classes, the entry function. Each language state additionally carries
`ProgrammingStateMetaInformation`: what its language cannot show itself but a conversion needs, so that every conversion
keeps variables, functions and classes in their place. `BeExpression` carries none. Printing a `BeExpression` and reading
the text back as raw source is no conversion, as it would lose the meta information
([programming conversions](programming-conversions.md)).

## Types

`state/ProgrammingStateMetaInformation.scala`; persisted with the state (`$type` literals):

```scala
sealed trait ProgrammingStateMetaInformation { def forLanguage: ProgrammingLanguage; def availableDependencies: Set[BeDependency] }
JavaStateMetaInformation(availableDependencies, mainIsModule: Boolean)   // Main holds module code, main is the entry function
PythonStateMetaInformation(availableDependencies,
  visibilities: Map[String, BeVisibility])   // "Owner.member" → Package, "Owner" → classes not package-visible
SnapStateMetaInformation(availableDependencies,
  variables: Map[String, VariableConfig],    // by Snap name: VariableConfig(name, associatedType, position)
  functions: Map[String, FunctionConfig],    // by block name: parameter, result and own variable types
  visibilities: Map[String, BeVisibility])   // "Owner.member" → every level but Public, "Owner" → but Package
enum VariablePosition { Program; LocalOf(function); StaticOf(owner) }
```

## Raw text and converters

| Raw text (`fromRaw`) | Meta information |
| --- | --- |
| Java | `mainIsModule = false`: `Main` is a class, its `main(String[] args)` a static method startup calls (`Main.main()`). Loose code and an empty `Main` (the empty program) give `true`. |
| Python | the libraries only: module variables, `def main()` + `main()` and classes show themselves. |
| Snap | the scene header entry `metaInformation` (`SnapMetaHeader`), else none: every project variable is the program's, typed by the values the program assigns it (only numbers: `float`, only truth values: `bool`, mixed: untyped). |

- Converter 2 reads a state with its meta information: `JavaSource.parsed(environment, mainIsModule)`,
  `SnapToExpression.convert(model, meta)`.
- Converter 3 records what the expression's structure implies: `ProgrammingStateJavaStructured.of` (`mainIsModule` from
  `EntryFunction.entryClass`), `ProgrammingStatePythonStructured.of`, `ProgrammingStateSnapScalaModel.of`
  (`SnapProjectXml.metaInformation`).

So raw Java converts to Python as `class Main` with static members and a final `Main.main()`; Python module code
converted to Java and back stays module code.

## Static class members

`BeDefineClass.staticAttributes` and `BeClassReference`; code reads them as `Owner.name` (Java prints a class's own ones
unqualified unless a local hides them). Python marks them `ClassVar[T]`; values that call a method of the class are
assigned right after the class, in Java's order. Snap keeps a class of static members only as project variables and blocks
named `Main.count` / `Main.main` (`SnapStaticMembers`, `printing/StaticClassModule`); unit tests call the entry class's
static methods by their plain names (`StaticClassModule.asModule`).

## Visibility

`BeDefineVariable` and `BeDefineFunction` carry a `BeVisibility` (`Public`, `Protected`, `Package`, `Private`; default
`Public`), and `BeDefineClass` one that defaults to `Package` (Java's `public class` is `Public`), read and printed by each language: Java's modifiers (none is `Package`; Python and Eva print none), Python's
prefixes (`__x` private, `_x` protected; dunders stay names; the prefix is stripped from the expression's name and its
uses), and Snap not at all. A level a language cannot spell is kept in its meta information under
`BeProgramStructure.memberKey` (universal names, so Python's snake case does not change it), a class's under
`classKey`. In Java, the class diagram shows every `main` as `+main(args: String[])`. Visibility is not
enforced: `PrivateMemberUses` and the `PrivateAccess` source warning point at private members used outside their class.
Tests: `VisibilityRoundTripSpec`, `PrivateMemberUsesSpec`.

## Snap header

The Snap state's meta information is an attribute; `projectXml` writes its variables and blocks into the scene header
entry when the XML does not already hold them, and Snap's own editor keeps the entry, so a downloaded project keeps it.
Libraries are not written: the blocks call them or the exercise gives them, so equal answers serialize alike.

## Legacy states

The one exception to the persisted-data policy, requested explicitly and limited to this codec: `ProgrammingState`'s
reader (`ProgrammingState.LegacyPayload`) first reads the current schema and, only if that fails, the schema before meta
information (`usesDependencies`). Such states keep the meaning they were saved with: a Java `Main` stays module code
(`mainIsModule = true`), a Snap project's type headers become its meta information (`SnapLegacyHeaders`). States are
always written in the current schema. Tests: `ProgrammingStateSerializationSpec` (legacy JSON of every state kind,
hand-written for Java and Python), `LegacyProgrammingStateHistorySpec` (saved histories of that schema, with Java, Snap
and BeExpression answers, in `core/jvm` test resources), `SnapMetaHeaderSpec` (a legacy Snap state's type headers).

## Edits

- `ProgrammingStateJavaStructured.mergeInto(functionName, fullFunctionDefinition)` replaces or adds one method of the
  class holding the start and re-checks `mainIsModule`: a second `main`, or a `main` that is no start, makes `Main` a
  class. `ProgrammingStatePythonStructured.mergeInto` replaces or adds a module function. Whole-program edits keep the
  meta information (`withSource`, `withClasses`).
- `ProgrammingStateSnapScalaModel.withModel` reads a Snap editor edit with the answer's meta information (entries of
  removed variables and blocks dropped; new project variables are the program's). `SnapNameConflicts` renames a block's
  script variable named like a program variable (`k` → `k2`), which Snap keeps apart but Python and Java cannot.

Tests: `JavaMainIsModuleSpec`, `SnapMetaHeaderSpec`, `ProgrammingStateEditsSpec`, `MetaInformationRoundTripSpec`,
`ProgrammingStateSerializationSpec`, `LegacyProgrammingStateHistorySpec`.
