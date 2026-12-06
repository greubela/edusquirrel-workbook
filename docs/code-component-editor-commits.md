# Code component editor: drafts and commits

The Java and Python structure editor (`CodeComponentEditor`) keeps what the student types apart from the answer.
Typing never waits for parsing; the answer (central Var, `ProgrammingStateTextBased`) changes only when a
draft is committed and holds committed text only. The one other write is an opened Python answer put in
[definition order](#commits) once, as a TEMPORARY answer.

## State

```scala
final case class CodeComponentEditorState(
    fullProgram: ProgrammingStateTextBased, // the committed program: the editor's modules
    focus: ModuleId,                        // the module the editors edit
    currentlyShowing: StructurePath,        // what the editor shows: program, class, method
    uncommittedChanges: Map[StructurePath, String], // drafts by definition path in the focused module
    clashing: Option[String] = None)        // a rename's derived path another module has (not persisted)
```

- **Several modules:** the editors edit one module at a time (`focused`, a `ProgrammingStateTextBased.SingleModule`: one
  text and its owners, which the drafts and all commit logic are keyed in; a whole program has `moduleTexts`); the class diagram is the union of all modules' classes (`diagram`, `whole`; Python's module box
  is `ProgrammingStateTextBased.scriptModule`'s; every module holding module code, `SourceKind.holdsModuleCode`, has
  its box: Python's modules and a `.jsh` module's loose statements, written back as loose statements without a class).
  Choosing a class of another module commits the drafts, then focuses its module (`CodeComponentSelection`,
  `CodeComponentCommits.focusOn`, `focusedOn`; a draft that cannot commit keeps the focus). A commit writes the focused module back in place
  (`committed`). A Java class added in the diagram is a module of its own, named after the class (`withModule`,
  `ModuleId.named`, a MAJOR change after the drafts commit); classes a commit adds beside a `.java` module's class move
  to modules of their own (`splitOff`), a `.jsh` module keeps them. There is no merged view of several modules.
- **Renames:** a commit of the focused module that removes one class and adds one renames the module (any route: class
  editor, full source, a structure dialog), never a deletion plus an addition: the module keeps its position and its
  text, and its path follows the class when it was derived from it, is a UUID, or names a Java file whose public class
  it is (`ModuleId.renamed`); a path another module has (ignoring case) is kept, and the editor says so (`clashing`).

- `StructurePath` is a definition path, e.g. `[class Main, function draw(int)]` (parameter types tell overloads apart;
  Python's module code is its own owner). Paths, not offsets, key drafts, so committing one draft does not move another.
  A draft is a whole method, a whole owner (a class with the text before it, Python's module code) or the whole
  program (owners added, removed or reordered); drafts are disjoint.
- A change is a method's draft only while it lies within that method (its annotations, decorators and signature
  included) and the rest of the owner keeps its definitions (`ProgramCommits.changedMethods`). Members inserted before,
  between or after methods (also right before a method or its annotations), and methods renamed or removed, are drafts
  of their owner, so they commit like any owner change.
- The full source is read like raw text (`ProgramCommits.typed`: trimmed, Python's open blocks with `pass`, which only
  the draft holds; the editor keeps the typed text). When the owners it reads as would be written elsewhere (e.g.
  Python code typed between classes), it is one program draft.
- The state lives in one `Var` owned by the editor (`CodeComponentEditor.state`); its drafts are released on unmount.
  A keystroke only updates `uncommittedChanges` (after CodeMirror's typing buffer), so writes return to the UI at once.
- The editors read and change the shown owners (`owners`, `definedClasses`, `mainScript`): `fullProgram`'s owners with
  the drafts in place, as written (`ProgramCommits.shown`); writing owners computes the drafts (`ProgramCommits.drafts`).
  Owners come from the program's Parsed layer (`ProgramOwners`, `ParsedProgram.classes`), an owner's methods and their
  spans from its text's definitions (`SourceView.definitions`), as conversion changes and diagram entries are named.
- An outside change of the answer (another tab, reset, reload) replaces `fullProgram`; drafts of definitions it left
  alone stay, the others are dropped (`ProgramCommits.rebased`).
- The state is a `ConvertibleToProgrammingState` (core, `vm/editing/commits`): converting it commits its drafts as a
  forced commit (`ProgrammingStateConverter.convert`). Drafts a forced commit leaves on hiding the page or unmounting are
  kept as a TEMPORARY `PseudoProgrammingState` of the editor's state (D4 amended; only while the central answer is the
  committed program), so a reload reopens them with the shown definition (`CodeComponentEditorState.opened`); Eva asks
  before converting it ([Eva](eva-editor-programming-state.md#state-and-conversion)). An explicit save (Ctrl+S, the
  commit button) of a pseudo answer writes its conversion; committing the latest answer (`commitCurrentState`) settles it.
- Of a text-based answer whose modules are written in several languages, the editor shows its language's modules
  (`ProgrammingStateTextBased.modulesIn`, written back in place by `withModulesIn`) and asks about each other module:
  «Convert and display» (`ProgrammingStateConverter.convertModule`, written as a MINOR change), «Show in original
  language» (its owner's switch to that language, `EditorMode.switchLanguageCallback`, with the whole program selected)
  or, without one, «Cancel» (the module stays unshown and unchanged).

## Commits

| Trigger | Commits | Rewritten drafts |
| --- | --- | --- |
| Pause in typing (1 s, automatic) | drafts of size `Easy`, and the parts of the others that are | held back, gutter and tab warnings |
| Ctrl+S / Cmd+S, commit button (`forceCommit`) | drafts up to `Unreadable` | committed |
| Switching mode or diagram entry, language tab, running, grading (`forceCommit`) | drafts up to `Unreadable` | committed; tabs and Run warn beforehand |
| Unmount, page hidden (`forceCommit`) | drafts up to `Unreadable` | committed |

- Sizes (`CommitSize`): `Easy` reads completely; `Unreadable` holds text the grammar cannot read; `Impossible` changes
  how the rest of its owner reads (e.g. an unclosed brace) and never commits.
- **Rewritten:** a draft whose reading applies a relevant replacement pattern or makes a part unsupported that reading
  the committed program does not (`ProgramCommits.rewrites`: the candidate's reading changes,
  `conversionAnalysis(_, Nil).reading`, under the draft's path, minus the committed program's) is not committed
  automatically; forced commits take it. Patterns whose change is not
  [relevant](programming-conversions.md#applied-patterns-and-diagnostics), such as Java's main methods moved to global
  code, are no rewrites: a draft needing only them commits after the pause, and nothing warns of them.
- **Parts of held-back drafts** (`DraftParts`, automatic commits only): a held-back draft commits what it can, at whole
  definitions, then at whole statements. An owner's draft commits its outline (its text with the changed methods as
  committed) with each changed method that commits with it, else the committed outline with each method that commits
  alone. A method still held back commits the runs of its body's top-level statements that differ from the committed
  body (`SourceDiff.hunks` over `SourceView.blockStatements`) if each commits alone and all do together, else nothing. A
  part is the committed text with the draft's text at read spans, read back as drafts; it commits only if they are all
  `Easy` without rewrites, checked for the parts of all drafts together. The rest stays a draft (MINOR).
- **Not split, as decided:** program drafts (owners added, removed or reordered); forced commits, which take whole
  drafts; and a method whose signature changed, which is not split by statements. Renames commit as a change of the
  whole owner: a path names a definition, so a renamed method is one removed and one added and, like a renamed class,
  belongs to the owner's outline, committing whole or not at all. Renaming `area` to `size` in
  `class Box { int area() { return w * h; } }` leaves no committed `size` to compare statements with.
- **As written:** a commit puts each changed owner back into the range of the program text it was read from
  (`ProgramOwners.written`), so blank lines, comments, imports and Python's module code between classes stay where the
  student wrote them; a change at the blank line joining two ranges of Python's module code goes to the range it reads
  back from. A program draft is committed as its text. Owners added or removed in the structure editors are joined anew
  (`ProgramOwners.joinedWritten`): Python's classes stay where they were read from, a new one next to the class before
  it, and classes joined after the module code move before its first script statement as
  [definition order](programming-conversions.md#python-definition-order) allows.
- **Definition order on opening:** an opened Python answer whose module code sits on both sides of a class is put in
  [definition order](programming-conversions.md#python-definition-order) once per editor, in a Future
  (`ProgrammingStateTextBased.inDefinitionOrder`), and written only if that changes it and the answer is
  still the opened one, as a TEMPORARY answer (`EvaEditorEnvironment.temporaryAnswer`, bound by `WorkbookEvaEditor`).
  It is the only TEMPORARY programming answer: kept only while it is the latest answer (`cleanedHistory`), not graded
  automatically (`FeedbackRunningBehavior`) and not sent by `SYNC_MAJOR`; the next commit, or the explicit save
  (`InteractionController.commitCurrentState`), writes it as part of a saved answer. Without a bound TEMPORARY Var
  nothing is reordered, so opening never writes a MAJOR answer. An answer that cannot be ordered safely stays as
  written.
- Timing: the automatic commit is computed in a Future 1 s after the drafts last changed (`debounce` + `flatMapSwitch`);
  it is written only if the editor state and the answer are still those it was computed from (compare-and-set).
- Each commit writes the central answer: `MAJOR` when no draft remains (the renderers' bound Var), `MINOR` when drafts
  remain (`EvaEditorEnvironment.partialAnswer`).
- One structure says how committing behaves: `CommitPreview` (`EvaCommitControls.commitPreview`) holds whether drafts
  are pending, the forced commit's answer, rewrites and drafts left (analysed for the current drafts or not), and whether
  committing switches the view. Automatic commits (`CommitPreview.automatic`), the commit button (`Status.of`) and Eva
  (tab warnings, Run) read it.
- Commit button (`CodeComponentCommits.status`): what a forced commit writes is computed in a Future and kept
  with the drafts it was computed from (`forced`); compared with the current drafts, the button shows «Keine
  ungespeicherten Änderungen» (check mark, disabled) while no draft changes the program, «(Änderungen werden
  analysiert)» while the result is of earlier drafts, «Mit Änderungen übernehmen» (warning icon; tooltip and
  description list the rewrites) when the commit makes relevant rewrites, «Übernehmen und Klasse anzeigen» when it
  switches the view (below), else «Übernehmen»; only the first shows the
  check mark. Enabled, a click commits as Ctrl+S.
- Commit requests: `InteractionController.requestCommit` (grading on request, `ProgramTraceSource.run`) and Eva's
  language switch (`EvaConversionController.commitRequests`) reach the editor as `EvaEditorContext.commitRequests`; a
  switch converts the committed answer after that commit.

## Mode and selection follow commits

The mode (Program, Class, Function), the selection and what the editor shows (`currentlyShowing`) change only on an
explicit switch or choice, or when the committed program changes; drafts alone, read or not, never change them.

- Navigation reads the class diagram of `fullProgram` (`CodeComponentEditorState.committedDiagram`), not the drafts'.
- Between commits, the fragment editor keeps the fragment being edited, also when the draft holds more than one
  declaration or renames it. A commit, whole or in parts, is seen with the fragment as it was shown
  (`FragmentCodeEditor.committed`, `CodeComponentEditorState.committedSince`): the selection follows a renamed function and the
  mode widens to a fragment holding several declarations (`CodeComponentEditor.onCommit`). For example, `int y = ;`
  typed after a method stays in the Function mode until Ctrl+S, which opens the class.
- A commit that would switch the view is never automatic: while a function's draft in Function mode holds another
  declaration (or none), no automatic commit is written (`CodeComponentEditor.switchesView`). The commit button shows
  «Übernehmen und Klasse anzeigen» (warning icon, `Status.SwitchesView`), and its tooltip and a note in the workspace
  say why. Ctrl+S or the button commits and opens the class. A new method typed beside `main` is an example.
- A committed rename keeps mode and selection (`Position.renamed`, `CodeComponentNavigation.rename`): with as many
  classes, and in the selected entry's class as many members, as before and exactly one of the selected kind named
  anew, the selection moves to it (`main1` → `main2` stays in Function mode on `main2`).
- Ctrl/Cmd+click on a name commits, then navigates ([structure editors](eva-editor-programming-state.md#structure-editors)).
- A fragment editor mounted by a new choice locates its fragment in a transaction of its own, after the choice's, so
  the fragment of its last mount never replaces the chosen one (`JavaCodeComponentEditorSpec`,
  `PythonCodeComponentEditorSpec`: «… never reaches another method chosen afterwards»).
- The diagram's boxes, flags, notes and marks still show the drafts. A selected entry that a draft makes unreadable is
  therefore not highlighted until the draft reads again or commits.

## Marks

- Drafts: background colour (added green, changed blue, removed a thin red marker); unreadable text: red wavy underline
  (`UncommittedMarks`, `SourceDiff`, `UncommittedChanges`, `CodeMirrorChangeMarks`).
- Placement: marks, notes, diagnostics and flags are positions of the shown program text; a fragment editor shows those
  within its fragment, placed through where its owner is written (`CodeComponentEditorState.written`,
  `ProgramOwners.Written.at`/`offsetIn`, `FragmentRange`), also for line numbers.
- Rewrites: Eva analyses the answer as a forced commit would write it (`CommitPreview.written`), so the gutter
  notes and class diagram notes cover drafts too. Language tabs (`Availability.Warned`), Run and the main methods' green
  flags (`EvaEditorContext.run`) warn with the list of what the forced commit rewrites
  (`CommitPreview.rewrites`, `EvaConversionTexts.committing`): a warning icon beside the control's own icon
  (Run: `ProgrammingExecutionPanel`), the list as its tooltip and description. Drafts the forced commit leaves
  (`CommitPreview.leftOnceAnalysed`) disable Run and the flags, naming their definitions
  ([run state](program-analysis-and-execution.md#run-state)).
- Built-ins: from the same analysis, a line's shared built-ins (`ConversionAnalysis.intrinsics`) are a gutter note of
  severity `info` (`UncommittedMarks.notes`): a neutral information sign (`UiIcon.Info`) after the flag and the warning
  sign (`CodeMirrorLineMarkers`), its title listing them. It is no warning: it neither shows the warning sign nor affects
  Run or commits. CodeMirror hides gutters from assistive technology, so the class diagram's entries carry the same text
  in their accessible description only (`UncommittedMarks.diagramInformation`).

## Key code

- Pure commit logic: `modules/core/shared/.../vm/editing/commits/ProgramCommits.scala` (`shown`, `drafts`, `typed`,
  `sizes`, `automatic`, `forced`, `rewrites`, `pending`, `rebased`), `DraftParts.scala` and `vm/editing/text/ProgramOwners.scala` (`of`,
  `written` with the owners' pieces); tests in `ProgramCommitsSpec`, `DraftPartsSpec`, `ProgramOwnersSpec`.
- Editor state: `modules/core/shared/.../vm/editing/commits/CodeComponentEditorState.scala` (`CodeComponentEditorStateSpec`);
  commits: `modules/client/.../ComponentEditor/CodeComponentCommits.scala` (commits, commit status, focusing modules);
  the editor's other parts are listed under [structure editors](eva-editor-programming-state.md#structure-editors).
  Behaviour in `JavaCodeComponentEditorSpec` and, for several modules, `MultiModuleEditorSpec`.
- Eva: `EvaCommitControls`, `EvaConversionController.switchTo`, `EvaEditor` (tab warnings, `ProgramRunState`),
  `WorkbookEvaEditor.environment` (MINOR Var, commit requests).

## Not kept

Drafts are not saved across reloads (decision D4): those left after a forced commit (`Impossible` ones, or typing
within the last moment before a reload) are lost. This is deliberate: the commit button saves them explicitly, and no
state carries uncommitted editor changes.
