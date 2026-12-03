# Code component editor: drafts and commits

Status: target design (stream S4 of [GOALS.md](../tmp/pipeline-refactor/GOALS.md)); sections marked *(current)*
describe what exists until then.

The Java and Python structure editor (`CodeComponentEditor`) keeps what the student types apart from the answer.
Typing never waits for parsing; the answer (central Var, `ProgrammingStateInternalRepresentation`) changes only when a
draft is committed.

## State

```scala
final case class CodeComponentEditorState(
    fullProgram: ProgrammingStateInternalRepresentation, // the committed program, Parsed layer + texts
    currentlyShowing: StructurePath,                     // what the editor shows: program, class, method
    uncommittedChanges: Map[StructurePath, String])      // drafts by definition path
```

- `StructurePath` is a definition path, e.g. `[class Main, method draw(int)]` (parameter types tell overloads apart;
  Python's module code is its own owner). Paths, not offsets, key drafts, so committing one draft does not move another.
- The state lives in one `Var` owned by the editor, created on mount and released on unmount. A keystroke only
  updates `uncommittedChanges` (after CodeMirror's short typing buffer), so writes return to the UI thread at once.
- The shown text is `fullProgram`'s text of `currentlyShowing` with the drafts applied.

## Commits

| Trigger | Commits | Rewritten changes |
| --- | --- | --- |
| Pause in typing (1 s, automatic) | drafts of size `Easy` | kept back, gutter warning |
| Ctrl+S, commit button (manual, `forceCommit`) | drafts up to `Unreadable` | committed |
| Switching editor or language tab, running (`forceCommit`) | drafts up to `Unreadable` | committed; the button warns beforehand |
| Closing the editor (unmount), page hidden (`forceCommit`) | drafts up to `Unreadable` | committed (the gutter warned beforehand) |

- Sizes (`vm/editing/commits/CommitSize`): `Easy` reads completely; `Unreadable` holds text the grammar cannot read;
  `Impossible` changes how the rest of its owner reads (e.g. an unclosed brace) and never commits.
- Granularity: whole definitions and whole statements only, so no program nobody wrote runs.
- **Rewritten:** a draft whose reading applies a replacement pattern or makes a part unsupported (e.g. a `while` that
  becomes a counting loop, `x += 1`) is not committed automatically: committing would keep the text, but switching
  editors or languages would change it, and the student should decide that knowingly. Manual commits take it.
- Timing: each change of the editor state starts the analysis of the candidate commit after 1 s without changes
  (Airstream `debounce`); a result that arrives for an older editor state is dropped (`flatMapSwitch`), so a commit
  only applies to the state it was computed for. The analysis runs the pipeline (cached per module text) off the UI
  thread where workers exist.
- Each commit writes the central answer: `MAJOR` when no draft remains, `MINOR` when drafts remain.

## Marks

- Uncommitted text: background colour (added green, changed blue, removed a thin red marker); unreadable text: red wavy
  underline *(current: `SourceDiff`, `UncommittedChanges`, `CodeMirrorChangeMarks`)*.
- Rewrites: a gutter warning on the first line of each element a pattern would change, from the candidate's
  `AppliedPattern` diagnostics (pattern description as tooltip); also on uncommitted drafts. The class diagram shows
  the same warnings on its classes and methods; the language tabs show a warning icon when converting would apply them.
- Buttons whose action force-commits (tabs, run) show a warning while a forced commit would rewrite code.

## Not kept

Drafts left after a forced commit (`Impossible` ones, or typing within the last moment before a reload) are not
saved: a reload loses them. Possible later: `ProgrammingStateWithUncommittedChanges(editorState)`,
pushed as a TEMPORARY answer, restoring drafts on reload.
