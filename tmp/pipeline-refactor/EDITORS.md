# Editor commits: implementation steps

Status: implemented on the current state model (drafts in the answer's `uncommitted` field, TEMPORARY pushes). To be
replaced: [GOALS.md](GOALS.md) §3 and §6 move drafts into a local editor Var and the answer to
`ProgrammingStateInternalRepresentation`; this file then describes what is removed. Implements "Editor commits" of [DESIGN.md](DESIGN.md) for the Java and Python
structure editors (`CodeComponentEditor`); Snap and Eva's block editor keep publishing directly.

## Model

- **The answer holds the committed program and the edited view.** `ProgrammingStateJavaStructured` and
  `…PythonStructured` gain `uncommitted`: the sources as edited (Java: classes; Python: classes and module), present
  only while they differ from the committed sources. Conversion, grading, analysis of the committed answer and the
  fingerprint use the committed sources; editors edit the view (`edited` / `withEdited`). Storing the whole view instead of
  offset-keyed changes keeps drafts valid when other parts commit; changes are derived by comparing the two
  (`ProgramCommits`).
- **Changes and their sizes** (`vm/editing/ProgramCommits`), derived from committed vs. view per owner (class, Python
  module):
  - same owners in the same order, owner skeleton (text without its methods) and method list unchanged → one change per
    edited method (definition path `[owner, method]`);
  - otherwise one change of the owner;
  - other owners (a class added, removed or renamed) → one change of the whole program.

  Size: `Impossible` when the method's new text alone changes how the rest of its owner reads (an unclosed brace
  swallowing the next method); `Unreadable` when the change holds statements the grammar cannot read; else `Easy`.
  `committed(upTo)` applies the changes up to a size; what remains stays uncommitted.
- **Importance follows the states** (`ProgrammingState.importance`): only the view changed → `TEMPORARY`; committed
  sources changed and part of the view still uncommitted → `MINOR`; everything committed → `MAJOR`. Programming answers
  are bound with it instead of a fixed `MAJOR`.

## Client

- `CodeComponentEditor` binds its editors, diagram and source view to the edited view (a zoomed Var of the answer).
- Commits: about a second after the last change, what is `Easy` (debounced answer signal); on unmount, page hiding, a
  language switch (`EvaConversionController`) and before running, everything up to `Unreadable`.
- CodeMirror keeps its short typing buffer (400 ms) before writing the view; the view is a `TEMPORARY` answer, so no
  grading runs while typing.
- The draft warning tells when parts are not yet committed (`Impossible` or `Unreadable` ones).

## Marks and transformations (done)

- Uncommitted changes: `SourceDiff` (added, removed, changed regions with lines and columns on both sides) and
  `UncommittedChanges` (plus unreadable code among them), computed in a Future at most once per second while the
  answer changes; CodeMirror marks them (`CodeMirrorChangeMarks`) and underlines unreadable code (error diagnostics).
- Transformations: patterns report `replacedSpans`; pattern steps return them as diagnostics; the worker's conversion
  analysis (S3, `ProgrammingStateConverter.conversionAnalysis`) locates them by definition path and span; the editors'
  gutter (`CodeMirrorLineNotes`) shows them on the first shown line of each affected element. Neutral `While` keeps its
  `origin`, so only loops written as `while` are reported as becoming counting loops.

- The class diagram marks the entries whose definition holds a change (`UmlClassDiagram.entityOf`).
- Separation: `CommittedAnswer` (views, commit timing) and `UncommittedMarks` (marks, underlines, notes in the joined and
  the printed layout) beside `CodeComponentEditor`; elements commit shown edits through `withShownEditsCommitted`.

## Later steps

- Done: the structure dialogs, fragment editors, `JavaMethodEditing`, `PythonMethodEditing` and `ProgramEntryPoint` read
  the pipeline's trees (`JavaSource.declarations`, `PythonSource.declarations`). The old structure step remains for
  raw-text splitting (`StructuredProgramConversions`), Python's flowchart rows and Java's integer-width warning.
