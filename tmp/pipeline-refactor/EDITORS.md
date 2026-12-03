# Editor commits: implementation steps

Status: implemented with the editor's local state (stream S4). Implements "Editor commits" of [DESIGN.md](DESIGN.md)
for the Java and Python structure editors (`CodeComponentEditor`); Snap and Eva's block editor keep publishing
directly. The design and its key code locations are in [docs/code-component-editor-commits.md](../../docs/code-component-editor-commits.md).

## Model

- **The answer holds the committed program only** (`ProgrammingStateInternalRepresentation`). The editor holds its
  drafts in `CodeComponentEditorState(fullProgram, currentlyShowing, uncommittedChanges: Map[StructurePath, String])`,
  one Var created with the editor and released on unmount.
- **Drafts and their sizes** (`vm/editing/commits/ProgramCommits`, pure functions): writing shown owners derives drafts
  (`drafts`): per owner, each changed method (`[owner, method]`) where the owner's skeleton and method list stay, else
  the owner; other owners (a class added, removed or renamed by the full source) → the whole program. `shown` applies
  them as written. Size: `Impossible` when a method's new text alone changes how the rest of its owner reads (an
  unclosed brace swallowing the next method); `Unreadable` when it holds statements the grammar cannot read; else `Easy`.
- **Automatic and forced commits**: `automatic` takes `Easy` drafts without new reading changes (`rewrites`), `forced`
  everything up to `Unreadable`; `rebased` keeps drafts across outside changes of the answer.
- **Importance is decided by the editor when it writes**: `MAJOR` when no drafts remain, `MINOR` otherwise
  (`EvaEditorEnvironment.partialAnswer`). Removed: the `uncommitted` field, `ProgrammingState.importance`,
  `withShownEditsCommitted`, `CommittedAnswer`.

## Client

- `CodeComponentEditor` binds its fragment editors, diagram and source view to its state (`FragmentSource` over
  `CodeComponentEditorState`); structure dialogs edit the shown program (`CodeComponentLanguage.shownProgram`).
- Commits: automatically 1 s after the drafts last changed (`debounce` + `flatMapSwitch`, compare-and-set); forced on
  Ctrl+S, the commit button, mode/entry switches, `commitRequests` (language switch, running, grading), page hiding and
  unmount.
- CodeMirror keeps its short typing buffer (400 ms) before writing the drafts; Ctrl+S flushes it.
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
- Separation: `UncommittedMarks` (marks, underlines, notes in the joined and the printed layout) beside
  `CodeComponentEditor`, which owns the state and the commits.

## Later steps

- Done: the structure dialogs, fragment editors, `JavaMethodEditing`, `PythonMethodEditing` and `ProgramEntryPoint` read
  the pipeline's trees (`JavaSource.declarations`, `PythonSource.declarations`). The old structure step remains for
  raw-text splitting (`StructuredProgramConversions`), Python's flowchart rows and Java's integer-width warning.
