# Structure edits: adding and removing definitions as text (design)

Status: **design approved (S1–S5 as recommended, Andre, 2026-12-18), being implemented.** Decisions are marked
**(S?)** and listed at the end.

The structure editor's dialogs add classes, functions, constructors and attributes, edit attributes and remove
functions and attributes. Today each language does this in its client dialog, so the rules differ by language and
none of them can be tested without a browser. This design moves the edits into core as one language-neutral API on
the text, with a writer per language, and leaves the dialogs only their UI (architecture review, finding D11).

## Today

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

  /** A new class named `name` as its source text and path, or why not (S3). */
  def newClass(program: ProgrammingStateTextBased, language: ProgrammingLanguage, name: String): Either[Refusal, (String, StructurePath)]
}
```

- **Locating** uses `StructurePath.definitions` on the parsed module and nothing else: a path that matches no span
  is `NotFound`, one that matches several spans (a redeclared attribute) is `Ambiguous`. This replaces the matching by
  code text and by name.
- **Duplicates** are a path the module already holds after the edit would add it: for Java, functions differ by name
  and parameter types (overloads stay allowed, a second constructor with the same types is refused); for Python by
  name. One rule for both languages, derived from how `StructurePath` already names functions.
- **Acceptance**: the edited module must read without unreadable parts and must hold the new path exactly once.
- **Removal** cuts the definition's span with its leading indentation and one trailing line break (Java leaves a blank
  line today), and lets the writer restore what the owner then needs (Python: `pass` in an emptied class).

### Writers per language: `JavaStructureWriter`, `PythonStructureWriter`

The only language-specific part, behind one trait in `vm.editing.text`:

```scala
trait StructureWriter {
  def validName(name: String): Boolean
  def function(request: AddFunction, inModuleCode: Boolean): String      // declaration text, a constructor with its assignments
  def attribute(spec: AttributeSpec, inModuleCode: Boolean): String
  def classSource(name: String): String
  def inserted(ownerText: String, owner: Defined, declaration: String): String   // where a member goes in its owner
  def afterRemoval(ownerText: String, owner: Defined): String                    // e.g. Python's `pass`
}
```

They absorb what is spread today: `JavaMethodEditing.methodDeclaration`/`insertMethod`, `PythonMethodEditing.insert`/
`validName`/`valid` and the dialogs' declaration code. `JavaMethodEditing` keeps only what the method editor needs
(ranges, finding an edited method). This is not a converter: it writes new text into one language's own text and
never reads or writes `BeExpression`, so the text stays the single source of truth (D9).

### Dialogs

`JavaStructureDialog` and `PythonStructureDialog` keep their fields and labels. A submit builds a `Request`, calls
`StructureEdits.applied`, writes the module to `state` and reveals the returned path through a new
`UmlClassDiagram.keyAt(path)` (the inverse of the existing `pathOf`); a `Refusal` maps to the dialog's message keys.
The actions receive the selected entry's path (`UmlClassDiagram.pathOf`) instead of its code.

### Not chosen

- **Editing through `BeExpression`** (add the definition to the expression and write the module again): it would
  rewrite the student's whole text in the writer's style and lose comments and layout, against D9.
- **A tree-edit layer over `ProgramDeclarations`**: more machinery than five edits need; the spans and paths already
  suffice.

### Tests

`StructureEditsSpec` (core, JVM) per language: each request on a small module, refusals, overloads, Python's `pass`
in an emptied class and before `main`, a `.jsh` module's module code, and removal leaving no blank line. The dialogs'
behaviour does not change visibly (S2), so no screenshots.

## Decisions

All five approved as recommended (Andre, 2026-12-18).

- **S1 – Scope of the API.** The core offers every request for both languages (also removing functions and
  attributes and editing attributes in Python). *Recommended:* yes; the Python dialog offers the new actions only in
  a follow-up, so this change has no visible effect.
- **S2 – Refusal messages.** Python shows one message ("invalid declaration") for every refusal, Java several.
  *Recommended:* keep each dialog's texts in this change; unify the messages with the [messages design](messages.md).
- **S3 – Where a new class goes.** A Java class becomes a module of its own (`addModule`), a Python class an owner in
  the same module. *Recommended:* the core writes the class text and checks the name against the whole program
  (`newClass`); placing it stays with the editor, which owns the modules (`CodeComponentCommits`).
- **S4 – Duplicate rule.** *Recommended:* the path rule above; this newly refuses a Java method with the same name and
  parameter types as an existing one (today the dialog adds it and only compiling fails) and newly allows a
  Python attribute whose name a function has (as Python does).
- **S5 – Base branch.** `dev` renames the dialogs' CSS classes (`structure-editor__…`) and slims
  `JavaMethodEditing`. *Recommended:* implement on `main` like the other review findings; the overlap with `dev` is
  the dialogs' class names and `insertMethod`, small to merge.
