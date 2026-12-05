# Eva: one editor and downstream panels

`EvaEditor` mounts one language editor bound to the central `Var[ProgrammingState]`.
The active tab follows the answer's representation; mounting never converts it
implicitly. Ordinary edits update the mounted editor. Language/task switches replace
it, and unmount releases its native handles, workers and subscriptions.

## Packages (`webElements/editor/code`)

| Package | Contents |
| --- | --- |
| `EvaEditor` | Eva, its tabs, settings and side tabs, `CodeView`, `EditorAppearance`; `program` (analysis, execution) and `worker` |
| `ComponentEditor` | `CodeComponentEditor` and its parts ([below](#structure-editors)); `JavaEditor`, `PythonEditor` and the `codemirror` wrapper |
| `SnapEditor` | The Snap! editor, previews and runtime |
| `BlockEditor` | Eva's block editor |

These are the reference programming editors. `FillInCodeEditor` (C fill-in tasks of the code-task
toggle) is the only other code editor; SQL has its own `editor/sql` package.

## State and conversion

Answers are `ProgrammingStateTextBased` (Java and Python), `ProgrammingStateSnapStructured`,
`ProgrammingStateBeExpression` (`EvaLanguage`) or `PseudoProgrammingState`; text and XML enter only through converter 1,
anything else that is no state yet through the convert pipeline
([states and what converts to them](programming-conversions.md#states-and-what-converts-to-them)).

Eva converts a pseudo answer (a deployed GdP answer, or the editor state it was opened with) only when the student asks:
`EvaPseudoDialog` above the editor (`role="alertdialog"`, `EvaStateDialogs`) lists what converting changes and the
dependencies it yields (computed in a Future, `EvaStateDialogs.asking`, as the structure editors' module dialog does;
`EvaStateDialogs.report`, which the project import shows as well) and writes the conversion on «Convert»; a save or a tab click converts as
well, the workbook's language does not. An answer whose modules mix languages is shown in its first module's
language, or the one chosen for it (`EvaEditor.showLanguage`: a tab click on one of its languages, or an editor's «Show
in original language»), without converting; the editors' foreign-module dialog is described in
[drafts and commits](code-component-editor-commits.md#state). Editors receive an `EditorMode` at construction
(`Standalone` or `InExercise`, `configuredExercise`, `switchLanguageCallback`: per language Eva can switch to, a request
taking the definition to select). These are outward requests to the owner, not editor-listener callbacks: Eva adds its
tab switches when it creates an editor (`EvaEditorContext.mode`), and the page's mode comes from
`EvaEditorEnvironment.mode` (`WorkbookEvaEditor`: the exercise, which also names project downloads). The central Var is authoritative
([state rules](state-and-serialization.md)). CodeMirror and Snap buffer typing locally and publish after a pause,
focus loss, page hiding or unmount: CodeMirror to the structure editors' drafts, Snap to the answer. Java and Python
answers hold committed text only; `CodeComponentEditor` keeps, marks and commits the drafts
([drafts and commits](code-component-editor-commits.md)).

The page's analysis worker analyses what a language switch converts (the answer as a forced commit writes it,
`EvaCommitControls.forcedAnswer`; [conversion analysis](programming-conversions.md#conversion-analysis)), requested by
`EvaConversionController` through `ProgramAnalyzer.conversionStatusOf`; a newer answer supersedes a pending analysis.
While the answer is analysed, the other language tabs are disabled (`aria-disabled`, clicks ignored); a blocked
language stays disabled with its reason, one converting with changes shows a warning icon listing them
(`EvaConversionTexts.availability`, `HtmlTabbedElement.Availability`), each with its definition, line and the code it
changes (`EvaConversionController.Analysed.code`): `Main.main(String[]), line 4: n++; – An increment i++ becomes i = i + 1.`
Buttons warn only of what their action changes now; the gutter notes what could change later. Without a worker the tabs are available and a
switch reports its own failure.

In a workbook a tab click sets the workbook's language, which converts the answer; when that language names the tab's
already (a converted pseudo answer keeps its own language), the click converts directly (`EvaEditor.choose`).
A switch first asks the editor to commit (`EvaConversionController.commitRequests`), then converts the committed
answer asynchronously; success replaces the answer, failure keeps the editor. The switch's warnings or failure show
as a notice with a close button (`EvaConversionController.dismiss`). Source changes, newer requests and unmount
invalidate stale completions. `setActiveTab(language)` exposes this awaitable operation.

## Ownership and key locations

| Component | Responsibility |
| --- | --- |
| `EvaEditorTab`, `EvaEditorConfig` | Language tabs (`HtmlTabElement`s) and their factories; only the selected editor is created. The config holds the languages, the Snap config and the `FractionalCodeEditorConfig` |
| `EvaConversionController` | The conversion analysis of the answer as a forced commit writes it, each tab's target, requested switches (committing drafts first) and outcomes; no DOM |
| `HtmlTabbedElement` | Eva's accessible language tab list and editor panel; the selection follows the answer, a click on an available tab requests the conversion |
| `EvaToolbarControls` | Selected editor's modes, shown after the language tabs in Eva's single toolbar line (Snap adds none) |
| `EvaConfigControls` | Selected editor's settings; `switch` is a Show/Hide pair over a Boolean view (the class diagram's private members, adding buttons) |
| `EvaEditorContext`, `EvaEditorEnvironment` | Logger, labels, display language, appearance and diagnostics (the answer carries its libraries); the MINOR and TEMPORARY answer Vars, commit requests and the run state (`ProgramRunState`) |
| `WorkbookEvaEditor` | Workbook renderer's construction boundary |
| `EditorWithSidePanel` | Fullscreen Eva beside its side tabs: `EditorGradingSideTab` (`GradingSidePanel`: task, previews, grading and hints), then Eva's `EditorConfigSideTab` and `EditorProgramOutputSideTab` |
| `EvaSideTab` | Base of Eva's side tabs (settings, program output); the side panel supplies Eva's shell and theme |
| `ProgrammingExecutionPanel` | Program output tab: Run, Stop, `ProjectDownloadButton` and the [import](programming-project-formats.md#downloads-and-imports) (`ProjectImportDialog`), then an always-shown, full-height read-only console with the run's log (output, errors, traced calls), showing the trace annotation of the committed answer, which the exercise's `FeedbackControl` runs (`ProgramTraceSource`); without a trace source Eva has no output tab |

Panels receive the central answer and task configuration directly. They do not read
state back from editors or use an activation protocol; drawings and the console follow
[program analysis and execution](program-analysis-and-execution.md).

CodeMirror derives fallback visibility and editability from its native handle: until the native editor is
bound to the answer and synced (it becomes the handle), the fallback and the native editor are read-only, so no input
can be replaced by the binding. Startup and mounted editors share the library load; failure leaves an editable
fallback and permits retry.
Diagnostics and worker-generated flowcharts arrive through signals; a chart reads the text with the answer's
dependencies (`FlowchartRequest`, `ProgrammingStateConverter.controlFlow`). The gutter reuses
`FlowLayout` on physical source lines; CodeMirror alone renders source text.

## Structure editors

`CodeComponentEditor` (`editor/code/ComponentEditor`) edits Java and Python answers alike in a Function, Class or
UML mode («Funktion», «Klasse», «UML»), creating only the selected view; UML mode shows the class diagram in the main
area, its classes on top of each other, and choosing an entry opens it in Function or Class mode. There is no view of
the whole program text. It wires parts with one concern each:

| Part | Concern |
| --- | --- |
| `CodeComponentEditor` | Composes the parts below: the workspace (heading, the shown panel), opening the shown selection in the fragment editors and following their commits |
| `CodeComponentEditorState`, `CodeComponentCommits` | Drafts and [commits](code-component-editor-commits.md); the commit button's status and the state an editor opens with (`opened`) |
| `CodeComponentNavigation` | Mode and selection over the committed diagram, changed together through `Position` transitions |
| `CodeComponentSelection` | The focused module following the selection, what the editors show (`shown`), choices and mode switches that commit first, `currentlyShowing`, renames, the owner's `target` |
| `CodeComponentDiagram` | UML Mode's diagram: `UmlStructureSelector` with library and unknown boxes, notes, flags and the structure buttons acting on their module |
| `CodeComponentControls` | Mode tabs and commit button (Eva's toolbar) and the settings |
| `ForeignModuleDialog` | The question about each module of another language (`EvaStateDialogs.moduleDialog`) |
| `CodeComponentEvaTab` | Eva's Java and Python tabs: the view of the answer's modules of the tab's language |
| `CodeComponentAnalysis` | The worker's analysis of the shown program (all modules): located warnings, «unknown» classes, main methods of the edited module |
| `ProgramOverlays`, `UncommittedMarks` | Diagnostics, draft marks, gutter notes, flags and definition links in the shown text's positions |
| `CodeComponentLanguage` | What differs per language: entry point, headings, fragment editors, dialogs (`JavaComponentLanguage` with `JavaStructureDialog`, `PythonComponentLanguage` with `PythonStructureDialog`; both shown by `ModalDialog`) |
| `FragmentCodeEditor` (`MemberCodeEditor`, `OwnerCodeEditor`), `FragmentSource` | Class and function views over a `FragmentRange` of the program, placed where the owner is written (`ProgramOwners.Written`); `FragmentSource` holds what reading owners differs per language |
| `codemirror` (`CodeMirrorEditor`, `CodeEditorClicks`) | Native editor; reports flag clicks (`mainRuns`) and Ctrl/Cmd+clicks on names (`definitionClicks`) |

Navigation reads the committed program's diagram; the diagram highlights what the mode shows (`highlighted`), keeping
the selection for the next switch. Ctrl/Cmd+click on a class or function name commits, then chooses its definition like
a diagram click (`CodeComponentSelection.goTo`, `Position.definition`: the class of that name, else the function in
the selected class or in exactly one class; variables lead nowhere); while the key is held, such a name is underlined
(`CodeMirrorLinkMark`). A committed rename keeps mode and selection on the renamed entry (`Position.renamed`).

An answer of several modules of the editor's language is edited one module at a time: the diagram shows every module's
classes and a box for each module's module code (Python's, named `__main__` or the module's stem; a `.jsh` module's
loose statements, `Main`; a `.java` module's loose code, `Main`), which opens in Class mode and writes back into its
module. A class or box chosen there focuses its module and opens at once; classes added in the diagram or typed beside
a Java class get modules of their own, a class rename renames its module
([several modules](code-component-editor-commits.md#state)). What the editors show (`shown`) derives from the
selection filtered to the focused module, which `CodeComponentSelection` sets to the selection's module, so one click opens an entry
of another module. The analysis reads the whole program; the diagram flags every module's main methods,
the gutter the focused module's, its located warnings only for a program of one module (warnings carry no module yet).

`FractionalCodeEditorConfig` (`editor/config`) holds the mode (`FractionalEditorMode`), the diagram's
`UmlDisplayConfig` (private members and adding buttons, hidden by default) and the `CodeMirrorEditorConfig`. Eva
passes a view of its configuration Var (`EvaEditorTab.Binding`), so mode and diagram settings survive language
switches. The editor opens at the program's entry point in the configured mode; Function mode without an entry
function opens the main Java class (or module code box) in Class mode, otherwise UML mode, and writes that back. Methods are shown
without their class indentation (`SourceText.dedent`) and stored with it (`SourceText.indentedLike`); a draft that
grows beyond its declaration switches to the most local view that shows it (`FragmentCodeEditor.Scope`), never
while brackets are open.

Both languages share one UML model (`core.datastructures.uml`) from `ProgrammingStateConverter.umlDiagram`, drawn from
the syntax tree as written (also interfaces), rendered by `UmlStructureSelector`. Entries carry their
`StructurePath`; those holding a conversion change show a warning sign (`UmlClassDiagram.entityOf`). «library» boxes
come from the answer's dependencies (`libraryUmlDiagram`, also while the program does not read), dashed «unknown» boxes
from the analysis (`unknownUmlDiagram`, faded and `aria-busy` while pending). The Java diagram omits `: void`.

Each main method ([main methods](programming-conversions.md#main-methods)) ends its diagram row in a green flag
(`UiIcon.Flag`, `UmlStructureSelector.MainFlags`) and has one in the run gutter on its first line
(`CodeMirrorEditor.RunFlag`), mapped to the shown text as notes are (`UncommittedMarks.shownLines`). A click runs that
main like Run (force commit, then `ProgramTraceSource.run(AnnotationRequest.RunMain(path))` through
`EvaEditorContext.runMain`) and shows the output tab; flags follow Run's [state](program-analysis-and-execution.md#run-state).
Gutter flags are pointer shortcuts (CodeMirror hides gutters from assistive technology); the diagram's are the
accessible ones.

Design rule: UML classes are drawn with square corners; rounded corners are reserved for object cards.
Hovering a diagram entry only tints its background: text does not move and no frame appears.

Labels are `CodeComponentEditor`, `JavaEditor`, `PythonEditor`, `BlockEditor`, `ClassDiagram` and `EvaEditor`
entries of the [interaction-editor map](language-maps.md#interaction-editor-labels). Use `LabelSelection` or
`CodeComponentLabels.select` for reactive text selection. Styles belong in dedicated CSS:
tabs, segmented groups and `sr-only` share `generic/controls.css`, whose colors come from the
`--editor-*` theme tokens in `colors.css` inside an editor shell and from page tokens elsewhere.

Current codecs preserve structured answers and lossless Snap models; no historical
schema aliases are supported. Scala tests cover state/conversion/lifetime contracts;
browser tests cover native editing, language switching, loading failures and layout.
Pending editor work is tracked in [editor-todos.md](editor-todos.md).
