# Eva: one editor and downstream panels

`EvaEditor` mounts one language editor bound to the central `Var[ProgrammingState]`. The active tab follows the
answer's representation; mounting never converts. Language/task switches replace the editor; unmount releases its
native handles, workers and subscriptions.

## Packages (`webElements/editor/code`)

| Package | Contents |
| --- | --- |
| `EvaEditor` | Eva, its tabs, settings and side tabs, `CodeView`, `EditorAppearance`; `program` (analysis, execution) and `worker` |
| `ComponentEditor` | `CodeComponentEditor` and its parts ([below](#structure-editors)); `JavaEditor`, `PythonEditor`, `codemirror` |
| `SnapEditor` | The Snap! editor, previews and runtime |
| `BlockEditor` | Eva's block editor |

The only other code editor is `FillInCodeEditor` (C fill-in tasks); SQL has `editor/sql`.

## State and conversion

Answer kinds and what converts to them: [states](programming-conversions.md#states-and-what-converts-to-them).

- **Pseudo answers** (a deployed GdP answer, or the editor state Eva was opened with) convert only when the student
  asks: `EvaPseudoDialog` (`role="alertdialog"`, `EvaStateDialogs.asking`/`report`) lists what converting changes and
  the dependencies it yields, and writes the conversion on «Convert»; a save or tab click converts as well. A deployed
  answer opens in its own language (a block tree in Java); converting it sets the workbook's language to it.
- **Mixed languages:** shown in the first module's language or the chosen one (`EvaEditor.showLanguage`) without
  converting; the editors' foreign-module dialog: [drafts and commits](structure-editor-drafts-and-commits.md#state).
- **`EditorMode`** (`Standalone`/`InExercise`, `switchLanguageCallback`) is given at construction and holds outward
  requests only; Eva adds its tab switches (`EvaEditorContext.mode`), the page its exercise
  (`EvaEditorEnvironment.mode`).
- **Typing:** CodeMirror (its [`TextDraft`](editor-building-blocks.md#textdraft)) and Snap buffer locally and publish
  after a pause, focus loss, page hiding or unmount — CodeMirror to the structure editors'
  [drafts](structure-editor-drafts-and-commits.md), Snap to the answer.

**Language tabs.** `EvaConversionController` has the page's analysis worker analyse the answer as a forced commit
writes it (`CommitPreview.written`, `ProgramAnalyzer.conversionStatusOf`,
[conversion analysis](programming-conversions.md#conversion-analysis)); a newer answer supersedes a pending analysis.
While analysing, the other tabs are disabled, and a click on one meanwhile switches once the analysis allows it (pressing a
tab writes the editor's typed text, which starts a new analysis itself); a blocked language stays disabled with its reason, one converting with
changes warns with each change's definition, line and quoted code (`HtmlTabbedElement.Availability`,
`EvaConversionTexts.availability`), e.g. `Main.main(String[]), line 4: n++; – An increment i++ becomes i = i + 1.`
Without a worker tabs are available and a switch reports its own failure.

**Switching.** In a workbook a tab click sets the workbook's language, which converts the answer (directly when the
language already names the tab, `EvaEditor.choose`). A switch first commits (`EvaConversionController.commitRequests`),
then converts asynchronously: success replaces the answer, failure keeps the editor; warnings or failure show as a
dismissible notice (`EvaConversionController.dismiss`). Newer requests and unmount invalidate stale completions;
`setActiveTab(language)` exposes the awaitable operation.

## Ownership and key locations

| Component | Responsibility |
| --- | --- |
| `EvaEditorTab`, `EvaEditorConfig` | Language tabs and factories (only the selected editor is created); languages, Snap config and transfers, built from the exercise's `ProgrammingEditorConfig` in one place (`EvaEditorConfig.forExercise`); the user's preferences stay in the user configuration |
| `EvaConversionController` | Conversion analysis, each tab's target, switches (committing first) and the outcomes of switches, normalizations and failed downloads; no DOM |
| `HtmlTabbedElement` | Accessible tab list and panel; selection follows the answer |
| `EvaToolbarControls` | The selected editor's mode tabs (right of the language tabs) and commit button (right end of the second toolbar row, which starts with the history and holds the notices between them); its settings are on the user's settings page (`SettingsPage`) |
| `EvaEditorContext`, `EvaEditorEnvironment` | Logger, labels, appearance, diagnostics; MINOR and TEMPORARY answer Vars, commit requests, `ProgramRunState` |
| `WorkbookEvaEditor` | Workbook renderer's construction boundary |
| `EditorShell` (`TaskEditorShell`), `EvaSideTab` | Fullscreen Eva below the task, with the task's tabs (`InteractionRows.sideTabs`), `EditorProgramOutputSideTab` and `SettingsSideTab` |
| `ProgrammingExecutionPanel` | [Download and import](programming-project-formats.md#downloads-and-imports), Run/Stop, the answer's history (`AnswerHistory`), the executed main method and the read-only console of the committed answer's trace ([runs](program-analysis-and-execution.md#runs)) |

Panels receive the central answer and task configuration directly; they never read state back from editors
([program analysis and execution](program-analysis-and-execution.md)). CodeMirror derives fallback visibility and
editability from its native handle (read-only until bound and synced); a failed library load leaves an editable
fallback and permits retry. Flowcharts come from the worker (`FlowchartRequest`, `ProgrammingStateConverter.controlFlow`).

## Structure editors

`CodeComponentEditor` edits Java, Python and Scala alike in two modes, «Code» (Class mode: one class or module code) and
«Diagramm» (UML mode), creating only the selected view; there is no whole-program text view. Parts with one concern
each:

| Part | Concern |
| --- | --- |
| `CodeComponentEditor` | Composes the parts; opens the selection's class in the class editor, whose focus moves follow the reader |
| `CodeComponentEditorState`, `CodeComponentCommits` | Drafts and [commits](structure-editor-drafts-and-commits.md#commits); commit status; opening state (`opened`) |
| `CodeComponentNavigation` | Mode and selection over the committed diagram (`Position` transitions); a selected function is the focus |
| `CodeComponentSelection` | Focused module, what the editors show (`shown`), choices that commit first, renames |
| `CodeComponentDiagram` | UML mode: `UmlStructureSelector` with library/unknown boxes, notes, flags, structure buttons, in a [`GraphPane`](graph-drawings.md) |
| `CodeComponentControls` | Mode tabs, commit button, settings |
| `ForeignModuleDialog` | Question about each module of another language (`EvaStateDialogs.moduleDialog`) |
| `CodeComponentEvaTab` | Eva's Java, Python and Scala tabs |
| `CodeComponentAnalysis` | Worker analysis of all modules: warnings, «unknown» classes, main methods |
| `ProgramOverlays`, `UncommittedMarks` | Diagnostics, draft marks, gutter notes, flags, definition links |
| `CodeComponentLanguage` | Per-language entry point, headings, owners (`OwnerSources`), the one `StructureDialog`; `JavaComponentLanguage`, `ModuleComponentLanguage` (Python and Scala, whose files hold classes and free functions), `ArduinoComponentLanguage` |
| `OwnerCodeEditor`, `OwnerText`, `OwnerSources` | The code view of one class or module (`OwnerText`), placed where the owner is written, focused on a function; the owners' functions ↔ diagram keys from `CodeComponentEditorState.functionsOf` |
| `codemirror` (`CodeMirrorEditor`, `CodeMirrorFocusing`, `CodeEditorClicks`) | The one native editor component, editing an answer or showing code read-only (`Content`); flag clicks (`mainRuns`), Ctrl/Cmd+clicks on names (`definitionClicks`) |

- **Navigation** reads the committed diagram; Ctrl/Cmd+click on a class or function name commits, then chooses its
  definition (`CodeComponentSelection.goTo`, `Position.definition`), with names underlined while the key is held
  (`CodeMirrorLinkMark`).
- **Several modules:** the diagram shows every module's classes and a box per module holding module code. The started
  module's reads "Global code" in the reader's language in every programming language (key `__main__`,
  `UmlEntityKey.globalCode`), the others' their file's stem; choosing one focuses its module ([several modules](structure-editor-drafts-and-commits.md#state)). Located
  warnings show only for single-module programs (warnings carry no module yet).
- **Config:** `FractionalCodeEditorConfig` (core) holds the mode, `UmlDisplayConfig` and the flowchart gutter. It is part
  of the user's `UserConfig`, so it stays across exercises and is saved with the profile (`UserSessionControl`: in the
  browser at once, in an online account after a pause); Eva gets it as a view of the page's user
  (`HomepageControl.structureEditorConfig`, `EvaEditorEnvironment.structureEditorConfig`, `EvaEditorTab.Binding`), so it
  also survives language switches. A stored mode the reader does not know discards the record. The editor opens at the entry point: the class of the `main` method, focused on it.
- **Focus:** choosing a function in the diagram, or opening at `main`, shows its class focused on it
  (`Position.focus`, `OwnerCodeEditor`): the class's other functions are folded once the class is shown and every line
  outside the focus is faint (`CodeMirrorFocus`, `cm-edusquirrel-unfocused`). Unfolding a function or placing the
  cursor in it moves the focus there without committing (`CodeMirrorEditor.focusMoves`, `Position.focusOn`); the
  function left keeps its unfolded state. The functions are read from the text once typing rests (`TextDraft.settled`):
  reading them parses the whole text, too costly for every keystroke; meanwhile the focus and the folds move with the
  text as CodeMirror maps them. The workspace heading offers «Alles aufklappen» / «Andere einklappen».
  `CodeMirrorFocusing` applies the focus to the native editor. Folding uses the vendored bundle's fold commands
  (`foldKeymap`): CodeMirror decides what of a function folds (`CodeMirrorFocus.fold`).
- **Diagram:** one UML model (`vm.uml`, `ProgrammingStateConverter.umlDiagram`) from the syntax tree
  as written; entries carry their `StructurePath` and a warning sign for conversion changes (`UmlClassDiagram.entityOf`);
  «library» boxes from dependencies (`libraryUmlDiagram`), dashed «unknown» boxes from the analysis
  (`unknownUmlDiagram`).
- **Unused commands:** a «library» box lists what the program uses (`ProgramAnalysis.usedPaths`, compared with
  `UmlMember.paths`); its last row shows or hides the rest, when that is at least two members (`LibraryMembers`).
  The opened libraries are `UmlDisplayConfig.showUnusedDetails`, saved with the profile. Besides the answer's own
  dependencies, any library the program uses has a box (`UmlClassDiagram.ofProgram`), so `WorkbookHelper` and `Math`
  appear with their first use. The paths are searched in the normalized program of all its modules
  (`ProgrammingStateConverter.libraryUses`), which writes every spelling of a command as the boxes name it: `fd(10)`
  counts as `turtle.forward`, and Python's `math.pow`, normalized to `**`, as no use. A Python name alone counts only
  when the normalized program imports it, so the program's own `forward` is not the turtle's.
- **Green flags:** each [main method](programming-conversions.md#main-methods) has a flag in its diagram row
  (`UmlStructureSelector.MainFlags`, the accessible one) and in the gutter (`CodeMirrorEditor.RunFlag`). A click
  force-commits and runs that main (`EvaEditorContext.runMain`, `AnnotationRequest.Run` from `ProgramEntry.Startup(main)`), following Run's
  [state](program-analysis-and-execution.md#run-state).
- **Function reset:** a function the exercise's starting answer (`EvaEditorEnvironment.startingAnswer`) defines
  differently at the same path has a reset button in its diagram row (`UmlStructureSelector.Resets`); it restores the
  template's function in the tab's language (`TemplateFunctions.of`) as a MINOR change, unlike the console's reset of
  the whole answer ([commits](structure-editor-drafts-and-commits.md#commits)).

- **Views:** a tab shows its editor, its debugger or its [live mode](program-analysis-and-execution.md#live-mode)
  (`EditorViews`, `EvaEditorContext.Views`).

Labels are in the [interaction-editor map](language-maps.md#interaction-editor-labels) (`LabelSelection`,
`CodeComponentLabels.select`); styles in dedicated CSS (`generic/controls.css`, `--editor-*` tokens in `colors.css`).
Open: `flatMapSwitch` can end on an outdated value when its source changes in consecutive transactions
(`LabelSelectionSpec`). Texts chosen from a finite key set use `LabelSelection`; switches remain only over open sets of
content IDs that load on demand (`HtmlLoginElement`'s status).
