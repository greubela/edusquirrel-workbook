# Source parsing

All textual `ProgrammingState` parsing enters through
[`SourceParsing.parse(source, language)`](../modules/core/shared/src/main/scala/it/evadid/vm/parsing/source/SourceParsing.scala).
Java, Python and Snap own separate, lazy stages behind this entry point. Recent small
sources are reused globally; large projects stay with their owner. Java/Python binding
results are cached per program, which holds the dependencies its library calls bind to.
Editors and analyses read these stages instead of invoking grammars themselves. Code outside `vm` (editors, states,
graders, the worker) reads a text through `ProgrammingStateConverter.source(text, language)`, a `SourceView` of the
same stages with the declarations, unreadable parts, balance and Java's entry classes, and no syntax tree, and Snap XML
through `ProgrammingStateConverter.snapDocument`. Only the flowchart gutters read language-specific syntax trees.

| Stage | Java / Python | Snap |
| --- | --- | --- |
| `structured` | Tolerant FastParse tokens and declarations with source spans; read only by raw-text splitting (`StructuredProgramConversions`), Python's flowchart rows and Java's integer-width warning | Tolerant FastParse XML tokens with spans and completion flags |
| `syntax` | The language's sealed syntax tree of any text (`conversion.javacode`, `conversion.pythoncode`); unreadable parts stay as unparsable nodes | FastParse XML grammar: a lossless `SnapScalaModel.Document`, or a located `SyntaxFailure` |
| `declarations`, `balanced`, `onlyTriviaAround` | Read from `syntax`: classes, members and functions with spans (`ProgramDeclarations`), whether the unreadable parts close their brackets, strings and comments, and whether a range holds only comments and whitespace (`SyntaxTrivia`) | — |
| Conversion | `neutral` lowers the tree to `NeutralProgram`; `parsed(dependencies)` binds it to `BeExpression` with the program's libraries (routes in `Pipelines`) | `project`, `unsupportedSelectors` and `parsed` (lowered to the neutral layer and bound like Java and Python), each an `Either` with a located conversion error |

Unfinished or invalid text remains inspectable in `structured`. Later stages may fail
or preserve unreadable statements as explicit source placeholders; they must not
silently discard them. Java/Python library definitions are masked with spaces before
syntax parsing, preserving source offsets.

```scala
val source = SourceParsing.parse(code, SourceLanguage.Java)
val declarations = source.declarations.allFunctions // read from the tree, also while typing
val program = source.parsed(state.availableDependencies) // may report a conversion failure
```

Typed models enter converters directly: a `SnapScalaModel.Document` must not be
serialized to XML and parsed again to obtain expressions. Snap XML retains lexical
spelling and unknown extensions; DTDs are never resolved or fetched. Bare block
fragments are grouped into a script from the decoded nodes, without reparsing.

Java/Python lowerings (`JavaToNeutral`, `PythonToNeutral`) produce the shared `NeutralProgram`; its builder reserves
class/function signatures before binding bodies. User declarations and local names
shadow built-in aliases. `TurtleCommand` and `KnownBeEntityNames` own canonical
library names; printers choose language-specific spellings independently of identity.

`conversion.layer.Declarations[T]` extracts one shared `ProgramDeclarations` view from each language's Parsed tree;
only the instances in `conversion.views` inspect declaration AST nodes. Editors and UML consume those records.
`functions` means module functions; `allFunctions` also includes class methods and nested functions.
`Children[T]` traverses a Parsed node family without consumer downcasts. Flowcharts still inspect language-specific
control-flow nodes. Raw-text splitting deliberately uses tolerant `structured` ranges so unfinished code survives.

The structure editors read the syntax tree only: declarations the grammar reads, or unsupported declarations through
their outline (`JavaDeclarationOutline`, `PythonFunctionOutline`); text the grammar cannot read declares nothing.
[`JavaMethodEditing`](../modules/core/shared/src/main/scala/it/evadid/vm/editing/text/JavaMethodEditing.scala) and
`PythonMethodEditing` locate and replace members on these declarations. Functions retain an exact `syntaxSpan` for
structural comparisons and a `span` for editor replacements; Python's replacement spans cover whole lines.

Function definitions carry source spans into binding; the binder returns their exact
source-to-definition associations. Diagnostics retain those same occurrences. Python's
grammar reads a normalized text (`PythonSourceText`: tabs, dedenting, line endings and
joined logical lines) whose map back to original UTF-16 offsets gives every node of the
Python tree its span in the text as written; positions are never recovered by searching
for source fragments. Bound placeholders
retain their syntax identity. A state's text is read as it is printed, so the bound locations are its own.

Tests: `SourceBindingSpec`, `LocatedSourceWarningsSpec`, `JavaStructuredSpec`, `PythonStructuredSpec`, `SnapSourceSpec` and
`SourceParsingSpec`. See [programming conversions](programming-conversions.md)
for state formats, libraries and conversion semantics.
