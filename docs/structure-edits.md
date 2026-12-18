# Structure edits: adding and removing definitions as text (design)

Status: **design approved and implemented** ([`StructureEdits`](../modules/core/shared/src/main/scala/it/evadid/vm/editing/text/StructureEdits.scala)). Decisions are marked **(S?)** and listed at the end.

The structure editor's dialogs add classes, functions, constructors and attributes, edit attributes and remove
functions and attributes. Each language did this in its client dialog, so the rules differed by language and
none of them could be tested without a browser. This design moves the edits into core as one language-neutral API on
the text, with a writer per language, and leaves the dialogs only their UI (architecture review, finding D11).

## Before this change

| Step | Java (`JavaStructureDialog`) | Python (`PythonStructureDialog`) |
| --- | --- | --- |
| Name check | own `validName` regex in the dialog | `PythonMethodEditing.validName` (keywords) |
| Duplicate check | class: `ProgramOwners.sameName`; function: none; constructor: parameter types; attribute: name in owner | class: key in `definedClasses`; function: name; attribute: name in the UML diagram |
| Declaration text | composed in the dialog (field, constructor with assignments) or `JavaMethodEditing.methodDeclaration` | composed in the dialog's `Request.declaration` |
| Insertion | `JavaMethodEditing.insertMethod` (before the closing brace) | `PythonMethodEditing.insert` (replaces `pass`, before `main`) |
| Acceptance | `parses` of the class or the whole program | `PythonMethodEditing.valid` |
| Identifying the target | function: by **code text** (`_.code.trim == entity.fullCode.trim`); attribute: name + code | function: by **name** |
| Removal | function, attribute: cut the span | none |
| Edit attribute | replace the span | none |
| Revealing the result | `UmlClassDiagram.key(className, functionCode)` (by code) | first function of that name in the diagram |

`StructurePath` already identifies definitions independently of offsets (drafts, conversion changes and diagram
entries are keyed by it), and `StructurePath.definitions` gives each definition's span from the module's
`ProgramDeclarations` (`ProgrammingStateConverter.source`). The edits do not use it.

## Design

### Core API: `vm.editing.text.StructureEdits`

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

  /** A new class named `name` as its source text and path, or why not (S3). */
  def newClass(module: SingleModule, name: String): Either[Refusal, (String, StructurePath)]
}
```

- **Locating** uses `StructurePath.definitions` on the parsed module and nothing else: a path that matches no span
  is `NotFound`, one that matches several spans (a redeclared attribute) is `Ambiguous`. This replaces the matching by
  code text and by name.
- **Owners** are named by `ProgramOwners.path` (a class, or the module code), the paths drafts are keyed by.
- **Duplicates** are a path the owner holds twice after the edit: for Java, functions differ by name
  and parameter types (overloads stay allowed, a second constructor with the same types is refused); for Python by
  name. One rule for both languages, derived from how `StructurePath` already names functions.
- **Acceptance**: the edited owner must read completely and hold the new path exactly once (a constructor's assignments
  may add attribute paths beside it).
- **Removal** cuts the definition's span with its line's indentation and line break (and one of two blank lines around
  it); where the owner then does not read, the writer's placeholder stands in (Python: `pass` in an emptied class).

### Writers per language: `JavaStructureWriter`, `PythonStructureWriter`

The only language-specific part, behind one trait in `vm.editing.text`:

`StructureWriter` names what differs: valid names, whether types are required, whether an owner's text reads, the
text of a class, function, constructor (with the attributes it assigns) and attribute, where a member is inserted, and
the placeholder of an emptied body.

They absorb what was spread: `JavaMethodEditing.methodDeclaration`/`insertMethod`, `PythonMethodEditing.insert`/
`validName`/`valid` and the dialogs' declaration code. `JavaMethodEditing` keeps only what the method editor needs
(ranges, finding an edited method). This is not a converter: it writes new text into one language's own text and
never reads or writes `BeExpression`, so the text stays the single source of truth (D9).

### Dialogs

`JavaStructureDialog` and `PythonStructureDialog` keep their fields and labels. A submit builds a `Request`, calls
`StructureEdits.applied`, writes the module to `state` and shows the returned path's entry
(`CodeComponentLanguage.shownAfterEdit`: a function, else its class, so a changed attribute can be chosen again); a
`Refusal` maps to the dialog's message keys.
The actions receive the selected entry's path (`UmlClassDiagram.pathOf`) instead of its code.

### Not chosen

- **Editing through `BeExpression`** (add the definition to the expression and write the module again): it would
  rewrite the student's whole text in the writer's style and lose comments and layout, against D9.
- **A tree-edit layer over `ProgramDeclarations`**: more machinery than five edits need; the spans and paths already
  suffice.

### Tests

`StructureEditsSpec` (core, JVM) per language: each request on a small module, refusals, overloads, Python's `pass`
in an emptied class and functions before `main`, and removal leaving no extra blank line. The dialogs'
behaviour does not change visibly (S2), so no screenshots.

## Decisions

Approved as recommended (2026-12-18).

- **S1 – Scope of the API.** The core offers every request for both languages (also removing functions and
  attributes and editing attributes in Python). *Decided:* yes; the Python dialog offers the new actions only in
  a follow-up, so this change has no visible effect.
- **S2 – Refusal messages.** Python shows one message ("invalid declaration") for every refusal, Java several.
  *Decided:* keep each dialog's texts in this change; unify the messages with the [messages design](messages.md).
- **S3 – Where a new class goes.** A Java class becomes a module of its own (`addModule`), a Python class an owner in
  the same module. *Decided:* the core writes the class text and checks the name against the module's classes
  (`newClass`); placing it stays with the editor, which owns the modules and refuses another module's name
  (`CodeComponentCommits`).
- **S4 – Duplicate rule.** *Decided:* the path rule above; this newly refuses a Java method with the same name and
  parameter types as an existing one (before, the dialog added it and only compiling failed) and newly allows a
  Python attribute whose name a function has (as Python does).
- **S5 – Base branch.** `dev` renames the dialogs' CSS classes (`structure-editor__…`) and slims
  `JavaMethodEditing`. *Decided:* implement on `main` like the other review findings; the overlap with `dev` is
  the dialogs' class names and `insertMethod`, small to merge.
