# Programming state meta information

Java and Python states carry only their text and dependencies ([text is the state](programming-conversions.md#text-is-the-state));
what the text cannot show, the writer changes with a warning ([writing patterns](programming-conversions.md#writing-patterns)).
`BeExpression` carries no meta information either.

Snap is the one exception: its blocks show no types, variable places or visibility, so a Snap state keeps
`SnapStateMetaInformation` (`state/ProgrammingStateMetaInformation.scala`, `$type` literal `SnapStateMetaInformation`):

```scala
SnapStateMetaInformation(availableDependencies,
  variables: Map[String, VariableConfig],    // by Snap name: VariableConfig(name, associatedType, position)
  functions: Map[String, FunctionConfig],    // by block name (`name/count` for overloads): parameter, result and own variable types
  visibilities: Map[String, BeVisibility])   // members that are not public, classes that are not package-private
enum VariablePosition { Program; LocalOf(function); StaticOf(owner) }
```

## Snap header

`projectXml` writes the meta information into the scene header entry `metaInformation` (`SnapMetaHeader`), which Snap's
own editor keeps (`NativeSnapFormatSpec`). Reading XML takes the header and adds its dependencies; without a header every
project variable is the program's, typed by assigned values (only numbers: `float`, only truth values: `bool`, else
untyped). Converter 3 records what the expression's structure implies (`BeToSnap.metaInformation`).

## Static class members

`BeDefineClass.staticAttributes`, read as `Owner.name` (`BeClassReference`). Python marks them `ClassVar[T]`; Snap keeps
them as project variables and blocks named `Main.count` / `Main.main` (`SnapStaticMembers`, `printing/StaticClassModule`);
unit tests call the entry class's static methods by plain names (`StaticClassModule.asModule`).

## Visibility

Classes, attributes, methods and constructors carry a `BeVisibility` (`Public`, `Protected`, `Package`, `Private`;
classes default to `Package`, members to `Public`):

| Language | Shown as |
| --- | --- |
| Java | modifiers; global code is `public class Main` (`MoveMainMethodsToGlobalCode`) |
| Python | member names (`__x` private, `_x` protected; `PythonMemberVisibility`); package-private members become public and classes lose their visibility, with a warning (`python-package-members-public`, `python-class-visibility-dropped`), and stay so |
| Snap | meta information |

Module variables and functions have no visibility; runs do not check it (`VisibilityRoundTripSpec`).

## Edits and deployed GdP states

- `ProgrammingStateTextBased.mergeInto(functionName, fullFunctionDefinition)` replaces or adds a method of the class
  holding the start, or a Python module function; `withText`, `withOwners`, `withClasses` keep the dependencies.
- `ProgrammingStateSnapStructured.withModel` reads a Snap editor edit with the answer's meta information (removed
  entries dropped, new project variables the program's). `SnapNameConflicts` renames a block's script variable named
  like a program variable (`k` → `k2`).
- [Deployed GdP answers](state-and-serialization.md#data-written-by-the-deployed_for_gdp_do_not_change-version) are
  pseudo states without meta information of their own; a converted Snap answer keeps its type headers (`name: type`
  lines, `def f(a: int) -> t:` signatures) as meta information.

Tests: `SnapMetaHeaderSpec`, `ProgrammingStateEditsSpec`, `MetaInformationRoundTripSpec`,
`ProgrammingStateSerializationSpec`, `GdpDeployedDataSpec`.
