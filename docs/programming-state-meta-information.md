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
JavaStateMetaInformation(availableDependencies)                          // a class's start and static members are global code
PythonStateMetaInformation(availableDependencies,
  visibilities: Map[String, BeVisibility])   // what the name prefixes cannot show (see Visibility)
SnapStateMetaInformation(availableDependencies,
  variables: Map[String, VariableConfig],    // by Snap name: VariableConfig(name, associatedType, position)
  functions: Map[String, FunctionConfig],    // by block name (`name/count` for overloads): parameter, result and own variable types
  visibilities: Map[String, BeVisibility])   // Snap shows no visibility
enum VariablePosition { Program; LocalOf(function); StaticOf(owner) }
```

## Raw text and converters

`fromRaw(text, language, dependencies)` gives the state the `dependencies` of its context (e.g. the exercise's) and the
libraries whose exact definitions the text holds; libraries the text merely calls are reported, not added
([libraries and built-ins](programming-conversions.md#libraries-and-built-ins)).

| Raw text (`fromRaw`) | Meta information |
| --- | --- |
| Java | its dependencies only: a class with `static void main(String[] args)` holds global code (`MoveMainMethodsToGlobalCode`): its static fields and methods are the program's variables and functions, its `main` the entry function; instance members beside them are unsupported members. With several such classes, the first one's `main` runs (the run output warns), later ones are the uncalled functions `main2`, … |
| Python | its dependencies only: module variables, `def main()` + `main()` and classes show themselves. |
| Snap | the scene header entry `metaInformation` (`SnapMetaHeader`, dependencies included), else none: every project variable is the program's, typed by the values the program assigns it (only numbers: `float`, only truth values: `bool`, mixed: untyped). |

- Converter 2 reads a state with its meta information: `ProgrammingStateConverter.read` (a raw program), `ProgrammingStateConverter.readSnap` (model and meta).
- Converter 3 records what the expression's structure implies: `ProgrammingStateInternalRepresentation.of` (Java's
  global code written as `Main`; Python's visibilities and the names it writes overloads under as its module's `ModuleMeta`,
  see [overloads](programming-conversions.md#overloads)), `ProgrammingStateSnapScalaModel.of`
  (`BeToSnap.metaInformation`).

Java's and Python's `ProgrammingStateInternalRepresentation` holds a `RawProgram` of one module: its text, its
`ModuleMeta` (Python's visibilities and overload names) and the program's dependencies; `metaInformation` is derived from them. It is
persisted as that program (`$type` `InternalRepresentation`; module `path`, `kind` literal, `text`, `meta` when not
empty, `dependencies` by name), never as a tree; the tree is read again by the cached parse step.

So raw Java's `Main` converts to Python module code, and Python module code converted to Java and back stays module code.
A read of `Main.x` where a parameter or local `x` hides the global variable has no shared form.

## Static class members

`BeDefineClass.staticAttributes` and `BeClassReference`; code reads them as `Owner.name` (Java prints a class's own ones
unqualified unless a local hides them). Python marks them `ClassVar[T]`; values that call a method of the class are
assigned right after the class, in Java's order. Snap keeps a class of static members only as project variables and blocks
named `Main.count` / `Main.main` (`SnapStaticMembers`, `printing/StaticClassModule`); unit tests call the entry class's
static methods by their plain names (`StaticClassModule.asModule`).

## Visibility

`BeDefineClass`, `BeDefineVariable` (attributes) and `BeDefineFunction` (methods, constructors) carry a `BeVisibility`
(`Public`, `Protected`, `Package`, `Private`; classes default to `Package`, members to `Public`). Java shows all four
with its modifiers on class members and classes. Python shows members by name: `__x` is private, `_x` protected
(`PythonMemberVisibility`, a lowering step; dunder names are public); `BeToPython` prints the prefixes. A language's meta
information keeps what its text cannot show, keyed by `BeVisibility.classKey`/`memberKey` (`Owner`, `Owner.member`;
a constructor under its class's name): Python the package-private members and non-package classes, Snap every member
that is not public and every non-package class. Module variables and functions have no visibility; Java's global code
(`Main`'s static members) is public. Programs run without checking visibility. Test: `VisibilityRoundTripSpec`.

## Snap header

The Snap state's meta information is an attribute; `projectXml` writes its dependencies, variables and blocks into the
scene header entry when the XML does not already hold them, and Snap's own editor keeps the entry, so a downloaded project
keeps it and is self-contained: reading XML adds the header's dependencies to those it is given.

## Legacy states

The one exception to the persisted-data policy, requested explicitly and limited to this codec: `ProgrammingState`'s
reader first reads the current schema and, only if that fails, the schemas of `ProgrammingStateJavaStructured` and
`…PythonStructured` (now `ProgrammingStateLegacy`, read only): with meta information and `uncommitted` sources
(`MetaInformationPayload`; drafts are dropped), and before it (`usesDependencies`, `LegacyPayload`). Java and Python
states of both are read again from their program text with their libraries and Python's visibilities through the one
route `ProgrammingStateConverter.fromLegacy`; a Snap project's type headers become its meta information (`SnapLegacyHeaders`). Java states saved with
the former `mainIsModule` read in the current schema (the field is ignored) and their text follows the current rules.
States are always written in the current schema. Tests: `ProgrammingStateSerializationSpec` (legacy JSON of every state kind,
hand-written for Java and Python), `LegacyProgrammingStateHistorySpec` (saved histories of that schema, with Java, Snap
and BeExpression answers, in `core/jvm` test resources), `SnapMetaHeaderSpec` (a legacy Snap state's type headers).

## Edits

- `ProgrammingStateInternalRepresentation.mergeInto(functionName, fullFunctionDefinition)` replaces or adds one method
  of the Java class holding the start, or a Python module function. Whole-program edits keep the meta information
  (`withText`, `withOwners`, `withClasses`).
- `ProgrammingStateSnapScalaModel.withModel` reads a Snap editor edit with the answer's meta information (entries of
  removed variables and blocks dropped; new project variables are the program's). `SnapNameConflicts` renames a block's
  script variable named like a program variable (`k` → `k2`), which Snap keeps apart but Python and Java cannot.

Tests: `JavaGlobalCodeSpec`, `SnapMetaHeaderSpec`, `ProgrammingStateEditsSpec`, `MetaInformationRoundTripSpec`,
`ProgrammingStateSerializationSpec`, `LegacyProgrammingStateHistorySpec`, `VisibilityRoundTripSpec`.
