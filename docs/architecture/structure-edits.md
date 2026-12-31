# Structure edits: adding and removing definitions as text

The structure editor's dialogs add classes, functions, constructors and attributes, edit attributes and remove
functions and attributes. All these edits live in core as one language-neutral API on the text, with a writer per
language ([`StructureEdits`](../../modules/core/shared/src/main/scala/it/evadid/vm/editing/text/StructureEdits.scala)),
so the rules are the same for every language and testable without a browser; the dialogs keep only their UI.

## Core API: `vm.editing.text.StructureEdits`

One object, the single place for every structure edit of a text-based module. It works on the same value the dialogs
edit, a `ProgrammingStateTextBased.SingleModule`, and identifies every target by `StructurePath`:

```scala
object StructureEdits {
  /** What a dialog asks for; texts (types, parameters, initializers) are written in the module's language. */
  enum Request {
    case AddFunction(owner: StructurePath, name: String, parameters: String, returnType: String, isStatic: Boolean)
    case AddConstructor(owner: StructurePath, parameters: String, assignAttributes: Boolean)
    case SetAttribute(owner: StructurePath, previous: Option[StructurePath], attribute: AttributeSpec)
    case Remove(definition: StructurePath)
  }

  enum Refusal { case InvalidName, MissingType, Exists, Unreadable, NotFound, Ambiguous }

  /** The module with `request` applied and the path of the added or changed definition (the owner after a removal). */
  def applied(module: SingleModule, request: Request): Either[Refusal, (SingleModule, StructurePath)]

  /** The attribute at `path`, read for the dialog that changes it. */
  def attribute(module: SingleModule, path: StructurePath): Either[Refusal, AttributeDeclaration]

  /** A new class named `name` as its source text and path, or why not */
  def newClass(module: SingleModule, name: String): Either[Refusal, (String, StructurePath)]
}
```

- **Locating** uses `StructurePath.definitions` on the parsed module and nothing else: a path that matches no span
  is `NotFound`, one that matches several spans (a redeclared attribute) is `Ambiguous`. Nothing matches by code text
  or by name.
- **Owners** are named by `ProgramOwners.path` (a class, or the module code), the paths drafts are keyed by.
- **Duplicates** are a path the owner holds twice after the edit: for Java, functions differ by name
  and parameter types (overloads stay allowed, a second constructor with the same types is refused); for Python by
  name (a Python attribute may share a function's name, as in Python). One rule for both languages, derived from how
  `StructurePath` names functions.
- **Acceptance**: the edited owner must read completely and hold the new path exactly once (a constructor's assignments
  may add attribute paths beside it).
- **Removal** cuts the definition's span with its line's indentation and line break (and one of two blank lines around
  it); where the owner then does not read, the writer's placeholder stands in (Python: `pass` in an emptied class).

## Writers per language: `JavaStructureWriter`, `PythonStructureWriter`

The only language-specific part, behind one trait in `vm.editing.text`:

`StructureWriter` names what differs: whether types are required, whether an owner's text reads, the
text of a class, function, constructor (with the attributes it assigns) and attribute, where a member is inserted, and
the placeholder of an emptied body. Whether a name is valid is the one rule of `SourceNames.validName` for the
writer's language, shared with the block editor and the readers ([valid names](programming-conversions.md#writing-patterns)).

Dialogs compose no declaration text of their own. `JavaMethodEditing` holds only what the method editor needs
(ranges, finding an edited method). This is not a converter: it writes new text into one language's own text and
never reads or writes `BeExpression`, so the text stays the single source of truth.

## Dialogs

`JavaStructureDialog` and `PythonStructureDialog` keep their fields and labels. A submit builds a `Request`, calls
`StructureEdits.applied`, writes the module to `state` and shows the returned path's entry
(`CodeComponentLanguage.shownAfterEdit`: a function, else its class, so a changed attribute can be chosen again); a
`Refusal` maps to the dialog's message keys. The block editor's variable names are refused the same way
(`BeProgramStructure.validName`: `InvalidName`, `Exists`), mapped by `BlockVariableDialog`. A new class is written and
checked by the core (`newClass`); placing it stays with the editor, which owns the modules: a Java class becomes a
module of its own (`addModule`, refusing another module's name, `CodeComponentCommits`), a Python class an owner in the
same module.
The actions receive the selected entry's path (`UmlClassDiagram.pathOf`) instead of its code.

## Not chosen

- **Editing through `BeExpression`** (add the definition to the expression and write the module again): it would
  rewrite the student's whole text in the writer's style and lose comments and layout.
- **A tree-edit layer over `ProgramDeclarations`**: more machinery than five edits need; the spans and paths already
  suffice.

## Tests

`StructureEditsSpec` (core, JVM) per language: each request on a small module, refusals, overloads, Python's `pass`
in an emptied class and functions before `main`, and removal leaving no extra blank line.

## Open

- The core offers every request for both languages; the Python dialog does not yet offer removing functions and
  attributes or editing attributes.
- Python shows one message ("invalid declaration") for every refusal, Java several; unify them with the
  [messages design](messages.md).
