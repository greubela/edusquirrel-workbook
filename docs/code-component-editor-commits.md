# Code component editor: drafts and commits

The Java and Python structure editor (`CodeComponentEditor`) keeps what the student types apart from the answer:
typing never waits for parsing, and the answer (central Var, `ProgrammingStateTextBased`) holds committed text only.
Besides commits, the editor writes only TEMPORARY answers: an opened Python answer put in
[definition order](#commits), and drafts a forced commit leaves ([below](#state)).

## State

```scala
final case class CodeComponentEditorState(
    fullProgram: ProgrammingStateTextBased, // the committed program: the editor's modules
    focus: ModuleId,                        // the module the editors edit
    currentlyShowing: StructurePath,        // what the editor shows: program, class, method
    uncommittedChanges: Map[StructurePath, String], // drafts by definition path in the focused module
    clashing: Option[String] = None)        // a rename's derived path another module has (not persisted)
```

- **Drafts** are keyed by `StructurePath` (e.g. `[class Main, function draw(int)]`), so committing one does not move
  another. A draft is a whole method, a whole owner (a class with the text before it, Python's module code) or the
  whole program (owners added, removed or reordered); drafts are disjoint. A change is a method draft only while it
  stays within the method (annotations, decorators, signature included); inserted, renamed or removed members are
  drafts of their owner.
- The state lives in one `Var` (`CodeComponentEditor.state`). A keystroke only updates `uncommittedChanges` (after
  CodeMirror's typing buffer). The editors read the owners with drafts in place (`ProgramCommits.shown`) and write
  owners back as drafts (`ProgramCommits.drafts`); the full source is read like raw text (`ProgramCommits.typed`).
  Owners come from the Parsed layer (`ProgramOwners`), methods and spans from `SourceView.definitions`.
- An outside change of the answer (another tab, reset, reload) replaces `fullProgram`; drafts of untouched definitions
  stay (`ProgramCommits.rebased`).
- **Several modules:** the editors edit the focused module (`focused`, a `ProgrammingStateTextBased.SingleModule`);
  the diagram shows all modules' classes and a box per module holding module code (`SourceKind.holdsModuleCode`).
  Choosing another module's class commits, then focuses it (`CodeComponentCommits.focusOn`; a draft that cannot commit
  keeps the focus). A Java class added in the diagram becomes its own module (`withModule`, `ModuleId.named`); classes
  a commit adds beside a `.java` module's class move to their own modules (`splitOff`), a `.jsh` module keeps them.
- **Renames:** a commit that removes one class and adds one renames the module (position and text kept, path follows
  the class where derived from it, `ModuleId.renamed`); a path another module has is kept and reported (`clashing`).
- **Other languages:** of a mixed-language answer the editor shows its language's modules
  (`ProgrammingStateTextBased.modulesIn`/`withModulesIn`) and asks about each other module: «Convert and display»
  (`ProgrammingStateConverter.convertModule`, MINOR), «Show in original language» (`EditorMode.switchLanguageCallback`)
  or «Cancel».
- **Conversion and reloads:** the state is a `ConvertibleToProgrammingState`; converting it is a forced commit
  ([states](programming-conversions.md#states-and-what-converts-to-them)). Drafts a forced commit leaves on hiding the
  page or unmounting are kept as a TEMPORARY `PseudoProgrammingState` of the editor's state (D4 amended), so a reload
  reopens them (`CodeComponentEditorState.opened`); Eva asks before converting it
  ([Eva](eva-editor-programming-state.md#state-and-conversion)). An explicit save writes its conversion.

## Commits

| Trigger | Commits |
| --- | --- |
| Pause in typing (1 s, `ProgramCommits.automatic`) | `Easy` drafts as typed, and parts of the others (`DraftParts`) |
| Ctrl+S / Cmd+S, commit button, switching mode or diagram entry, language tab, run, grading, unmount, page hidden (`ProgramCommits.forced`) | whole drafts up to `Unreadable` |

- **Formatting** (Ctrl+Shift+I / Cmd+Shift+I, `CodeComponentCommits.format`): a forced commit, then the focused
  module formatted where the editor shows it (`CodeComponentEditorState.formatted`,
  [formatting](programming-conversions.md#formatting)), written as a change of the answer; drafts left or unreadable
  code keep the text as written.
- **Function reset** (diagram button, `CodeComponentCommits.resetFunction`): a forced commit, then the function
  replaced by the template's text as a method draft would be (`CodeComponentEditorState.withTemplateFunction`,
  `TemplateFunctions`), its drafts dropped; always written as MINOR. Offered where the shown function
  (`differingFrom`) differs from the template's at the same path.
- **Completion** (after a dot, or Ctrl+Space): commits nothing; `FragmentCodeEditor.completions` writes the typed
  fragment into a copy of the state as a draft would be written and asks `CodeComponentEditorState.completions`
  ([completion](programming-conversions.md#completion)).
- **Sizes** (`CommitSize`): `Easy` reads completely; `Unreadable` holds text the grammar cannot read; `Impossible`
  changes how the rest of its owner reads (e.g. an unclosed brace) and never commits.
- **Warnings:** a commit stores the text as typed, so automatic commits never warn (a draft whose reading applies a
  pattern such as `n++` commits like any `Easy` draft). A forced commit reports what reading its drafts rewrites
  (`ProgramCommits.rewrites`, `Commit.rewritten`). Buttons warn only when their action converts code; the gutter notes
  what could change later ([marks](#marks)).
- **Parts** (automatic only, `DraftParts`): a held-back draft commits what it can, at whole definitions, then at runs
  of top-level statements (`SourceDiff.hunks` over `SourceView.blockStatements`), only if all parts together are
  `Easy`. Not split: program drafts, forced commits and methods whose signature changed; renames commit with the
  whole owner (renaming `area` to `size` leaves no committed `size` to compare statements with).
- **As written:** each changed owner goes back into the text range it was read from (`ProgramOwners.written`), so
  comments, imports and Python's module code stay where the student wrote them; added or removed owners are joined in
  [definition order](programming-conversions.md#python-definition-order).
- **Definition order on opening:** an opened Python answer with module code on both sides of a class is reordered once,
  in a Future (`ProgrammingStateTextBased.inDefinitionOrder`), and written as a TEMPORARY answer
  (`EvaEditorEnvironment.temporaryAnswer`) only if that changes it and it is still the opened answer. TEMPORARY answers
  are kept only while latest (`cleanedHistory`), not graded automatically and not sent by `SYNC_MAJOR`; the next
  commit or `InteractionController.commitCurrentState` saves it. Without a bound TEMPORARY Var nothing is reordered.
- **Preview:** one structure says how committing behaves: `CommitPreview` (`EvaCommitControls.commitPreview`)
  holds whether drafts are pending, the forced commit's answer and drafts left (analysed for the current drafts or
  not), and whether committing switches the view. Automatic commits (`CommitPreview.automatic`), the commit button
  (`Status.of`) and Eva (tab warnings, Run) read it.
- **Writing:** the automatic commit is computed in a Future (`debounce` + `flatMapSwitch`) and written only if state
  and answer are unchanged (compare-and-set). `MAJOR` when no draft remains, `MINOR` otherwise
  (`EvaEditorEnvironment.partialAnswer`).
- **Commit button** (`CodeComponentCommits.status`), at the right end of Eva's tab row: from the forced commit
  computed in a Future, it shows «Gespeichert» (disabled, check mark), «Analysiere…» (hourglass), «Übernehmen →
  Klasse» (warning icon) when committing switches the view (below), else «Übernehmen» (save icon); it warns of nothing
  else. Each status has an icon, which alone shows where the toolbar is too narrow (`editors.css`, container query);
  the caption then remains the accessible name and leads the tooltip.
- **Requests:** `InteractionController.requestCommit` (grading, `ProgramTraceSource.run`) and Eva's language switch
  (`EvaConversionController.commitRequests`) reach the editor as `EvaEditorContext.commitRequests`.

## Mode and selection follow commits

Mode, selection and `currentlyShowing` change only on an explicit choice or when the committed program changes;
drafts never change them.

- Navigation reads the committed diagram (`CodeComponentEditorState.committedDiagram`); the diagram's boxes, notes and
  marks still show the drafts.
- The fragment editor keeps its fragment between commits; a commit is seen against the fragment as shown
  (`FragmentCodeEditor.committed`, `CodeComponentEditorState.committedSince`): the selection follows a rename
  (`Position.renamed`: `main1` → `main2` stays in Function mode) and the mode widens to a fragment holding several
  declarations (`int y = ;` typed after a method stays in Function mode until Ctrl+S opens the class).
- A commit that would switch the view is never automatic: while a function's draft in Function mode holds another
  declaration (or none), no automatic commit is written (`CodeComponentEditor.switchesView`, `Status.SwitchesView`);
  the button's tooltip and description and a note in the workspace say why. Ctrl+S or the button commits and opens
  the class, e.g. a new method typed beside `main`.
- Ctrl/Cmd+click on a name commits, then navigates ([structure editors](eva-editor-programming-state.md#structure-editors)).

## Marks

- Drafts: background colour (added green, changed blue, removed a thin red marker); unreadable text a red wavy
  underline (`UncommittedMarks`, `SourceDiff`, `CodeMirrorChangeMarks`). Positions are of the shown program text,
  placed in fragments through where the owner is written (`CodeComponentEditorState.written`, `FragmentRange`).
- Eva analyses the answer as a forced commit writes it (`CommitPreview.written`), so gutter notes
  («Switching languages: …»), diagram notes and language tabs cover drafts. Run and the green flags warn only when
  running converts code (`EvaConversionController.Analysed.running`), listing each change with definition, line and
  quoted code (`Analysed.code`, `EvaConversionTexts`); drafts the forced commit leaves (`CommitPreview.leftOnceAnalysed`)
  disable them ([run state](program-analysis-and-execution.md#run-state)).
- Built-ins (`ConversionAnalysis.intrinsics`) are an `info` gutter note («Intrinsic: …», `UiIcon.Info`), no warning;
  the diagram carries the same text in its accessible description (`UncommittedMarks.diagramInformation`).

## Key code

- Core (`vm/editing/commits`, `vm/editing/text`): `ProgramCommits`, `DraftParts`, `CodeComponentEditorState`,
  `TemplateFunctions`, `ProgramOwners`; tests `ProgramCommitsSpec`, `DraftPartsSpec`, `CodeComponentEditorStateSpec`, `ProgramOwnersSpec`.
- Client: `ComponentEditor/CodeComponentCommits.scala` (commits, status, focus); other parts under
  [structure editors](eva-editor-programming-state.md#structure-editors); behaviour in `JavaCodeComponentEditorSpec`,
  `PythonCodeComponentEditorSpec`, `MultiModuleEditorSpec`.
- Eva: `EvaCommitControls`, `EvaConversionController`, `WorkbookEvaEditor.environment` (MINOR and TEMPORARY Vars).
