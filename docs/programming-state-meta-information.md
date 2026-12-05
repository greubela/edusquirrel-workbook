# Programming state meta information

A Java or Python state is its text ([text is the state](programming-conversions.md#text-is-the-state)): it carries
only its text and its dependencies, and what the text cannot show is changed by the writer with a warning
([writing patterns](programming-conversions.md#writing-patterns)). `BeExpression` carries none either.

The one exception is Snap: its blocks show no types, no variable places and no visibility, and losing all of them is not
wanted, so a Snap state keeps `SnapStateMetaInformation` (`state/ProgrammingStateMetaInformation.scala`, `$type`
literal `SnapStateMetaInformation`):

```scala
SnapStateMetaInformation(availableDependencies,
  variables: Map[String, VariableConfig],    // by Snap name: VariableConfig(name, associatedType, position)
  functions: Map[String, FunctionConfig],    // by block name (`name/count` for overloads): parameter, result and own variable types
  visibilities: Map[String, BeVisibility])   // every member that is not public, every class that is not package-private
enum VariablePosition { Program; LocalOf(function); StaticOf(owner) }
```

## Snap header

The meta information is stored in the project itself, so it survives saving and loading: `projectXml` writes it into
the scene header entry `metaInformation` (`SnapMetaHeader`) when the XML does not already hold it, and Snap's own editor
keeps the entry (`NativeSnapFormatSpec`). Reading XML takes the header's meta information and adds its dependencies to
those it is given; without a header every project variable is the program's, typed by the values the program assigns
it (only numbers: `float`, only truth values: `bool`, mixed: untyped). Converter 3 for Snap records what the expression's
structure implies (`ProgrammingStateSnapStructured.of`, `BeToSnap.metaInformation`).

## Static class members

`BeDefineClass.staticAttributes` and `BeClassReference`; code reads them as `Owner.name` (Java prints a class's own ones
unqualified unless a local hides them). Python marks them `ClassVar[T]`; values that call a method of the class are
assigned right after the class, in Java's order. Snap keeps a class of static members only as project variables and blocks
named `Main.count` / `Main.main` (`SnapStaticMembers`, `printing/StaticClassModule`); unit tests call the entry class's
static methods by their plain names (`StaticClassModule.asModule`).

## Visibility

`BeDefineClass`, `BeDefineVariable` (attributes) and `BeDefineFunction` (methods, constructors) carry a `BeVisibility`
(`Public`, `Protected`, `Package`, `Private`; classes default to `Package`, members to `Public`). Java shows all four
with modifiers. Python shows members by name (`__x` private, `_x` protected; `PythonMemberVisibility`); it cannot show
package-private members or a class's visibility, so writing Python makes them public and package-private with a warning
(`python-package-members-public`, `python-class-visibility-dropped`), and they stay so. Snap keeps them in its meta
information. Module variables and functions have no visibility; Java writes global code as `public class Main`, whatever
class held the start (`MoveMainMethodsToGlobalCode`). Programs run without checking visibility. Test:
`VisibilityRoundTripSpec`.

## Edits and deployed GdP states

- `ProgrammingStateTextBased.mergeInto(functionName, fullFunctionDefinition)` replaces or adds one method
  of the Java class holding the start, or a Python module function, in the module holding it; one module's
  `SingleModule.withText`, `withOwners`, `withClasses` keep the dependencies.
- `ProgrammingStateSnapStructured.withModel` reads a Snap editor edit with the answer's meta information (entries of
  removed variables and blocks dropped; new project variables are the program's). `SnapNameConflicts` renames a block's
  script variable named like a program variable (`k` → `k2`), which Snap keeps apart but Python and Java cannot.
- Answers [written by the DEPLOYED_FOR_GDP_DO_NOT_CHANGE version](state-and-serialization.md#data-written-by-the-deployed_for_gdp_do_not_change-version)
  are held as pseudo states until the student converts them; a converted Snap answer keeps its type headers
  (`name: type` lines, `def f(a: int) -> t:` block signatures) as meta information. A pseudo state carries no meta
  information of its own: it is its convertible's (text, tree or editor state) and libraries.

Tests: `SnapMetaHeaderSpec`, `ProgrammingStateEditsSpec`, `MetaInformationRoundTripSpec`, `ProgrammingStateSerializationSpec`,
`GdpDeployedDataSpec`, `VisibilityRoundTripSpec`.
