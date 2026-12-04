# Eva: one editor and downstream panels

`EvaEditor` mounts one language editor bound to the central `Var[ProgrammingState]`.
The active tab follows the answer's representation; mounting never converts it
implicitly. Ordinary edits update the mounted editor. Language/task switches replace
it, and unmount releases its native handles, workers and subscriptions.

## Packages (`webElements/editor/code`)

| Package | Contents |
| --- | --- |
| `EvaEditor` | Eva, its tabs, settings and side tabs, `CodeView`, `EditorAppearance`; `program` (analysis, execution) and `worker` |
| `ComponentEditor` | `CodeComponentEditor`, its navigation, fragment editors and UML diagram; `JavaEditor`, `PythonEditor` and the `codemirror` wrapper |
| `SnapEditor` | The Snap! editor, previews and runtime |
| `BlockEditor` | Eva's block editor |

These are the reference programming editors. `FillInCodeEditor` (C fill-in tasks of the code-task
toggle) is the only other code editor; SQL has its own `editor/sql` package.

## State and conversion

Answers are `ProgrammingStateInternalRepresentation` (Java and Python), `ProgrammingStateSnapScalaModel` or
`ProgrammingStateBeExpression` (`EvaLanguage`); answers the [GdP deployment](state-and-serialization.md#data-written-by-the-deployed_for_gdp_do_not_change-version) saved
as structured states are read as the internal representation. Text and XML enter only through the explicit `ProgrammingState.fromRaw(text, language)`; unfinished
Java/Python stay as typed. The structure editors edit owners (`ProgramOwners`, from the Parsed tree): Java's top-level
classes, each with the text before it; Python's top-level classes and its module code (`FragmentSource.java`/`python`). See [programming conversions](programming-conversions.md) and
[reading text as written](programming-conversions.md#reading-text-as-written).

The central Var is authoritative ([state rules](state-and-serialization.md)).

CodeMirror and Snap buffer typing locally and publish after a pause, focus loss,
page hiding or unmount: CodeMirror to the structure editors' drafts, Snap to the answer.
External answer changes replace pending local text.

Java and Python answers hold committed text only. `CodeComponentEditor` keeps the student's drafts in its own state
(`CodeComponentEditorState`; not saved across reloads, decision D4), marks them and commits them: automatically after a
pause what reads completely without rewriting code (or the parts of a draft that do), and everything up to unreadable
statements on Ctrl+S, the commit button and actions that need the committed program. A commit leaving drafts is a MINOR
answer change, a complete one MAJOR; the only TEMPORARY programming answer is an opened Python answer put in definition
order once. See [drafts and commits](code-component-editor-commits.md).

The page's analysis worker analyses what a language switch converts (the answer as a forced commit of the drafts
writes it, `EvaCommitControls.forcedAnswer`)
for the tab languages: `ProgrammingStateConverter.conversionAnalysis` gives a `ConversionAnalysis` with what reading
changes and, per language, `Blocked`, `Lossless` or `WithChanges`, each change located by its definition's
`StructurePath` and span ([programming conversions](programming-conversions.md#conversion-analysis)).
`EvaConversionController` requests it through `ProgramAnalyzer.conversionStatusOf`; a newer answer supersedes a pending
analysis. While the current answer is analysed, at first and after every change, the other language tabs are disabled
(`aria-disabled`, greyed out, clicks ignored); a blocked language
stays disabled with its reason, and one converting with changes shows a warning icon whose tooltip and accessible
description list them (`EvaConversionTexts.availability`, `HtmlTabbedElement.Availability`); tabs and Run also warn
while the forced commit would rewrite drafts (`EvaCommitControls.forcedRewrites`). Without a worker the tabs
are available and a switch reports its own failure. The structure editors note the reading changes of the latest
analysis in their gutter, on the shown line of each change's first line, and on the class diagram entry whose definition
holds it (`UncommittedMarks`).

A switch first asks the editor to commit its drafts (`EvaConversionController.commitRequests`), then converts the
committed answer asynchronously. Success replaces the answer with the target representation; failure keeps the editor. Source changes, newer requests and unmount invalidate stale
conversion completions. `setActiveTab(language)` exposes this awaitable operation.

## Ownership and key locations

| Component | Responsibility |
| --- | --- |
| `EvaEditorTab`, `EvaEditorConfig` | Language tabs (`HtmlTabElement`s) and their factories; only the selected editor is created. The config holds the languages, the Snap config and the `FractionalCodeEditorConfig` |
| `EvaConversionController` | The conversion analysis of the answer as a forced commit writes it, each tab's target, requested switches (committing drafts first) and outcomes; no DOM |
| `HtmlTabbedElement` | Eva's accessible language tab list and editor panel; the selection follows the answer, a click on an available tab requests the conversion |
| `EvaToolbarControls` | Selected editor's modes, shown after the language tabs in Eva's single toolbar line (Snap adds none) |
| `EvaConfigControls` | Selected editor's settings; `switch` is a Show/Hide pair over a Boolean view (the class diagram's private members, adding buttons) |
| `EvaClassDiagramControls` | Selected editor's class diagram, shown by `EditorClassDiagramSideTab` with its classes on top of each other; choosing an entry opens it in the editor |
| `EvaEditorContext`, `EvaEditorEnvironment` | Logger, labels, display language, appearance and diagnostics (the answer carries its libraries); the MINOR and TEMPORARY answer Vars, commit requests and the run state (`ProgramRunState`) |
| `WorkbookEvaEditor` | Workbook renderer's construction boundary |
| `EditorWithSidePanel` | Fullscreen Eva beside its side tabs: `EditorGradingSideTab` (`GradingSidePanel`: task, previews, grading and hints), then Eva's `EditorConfigSideTab`, `EditorClassDiagramSideTab` and `EditorProgramOutputSideTab` |
| `EvaSideTab` | Base of Eva's side tabs (settings, class diagram, program output); the side panel supplies Eva's shell and theme |
| `ProgrammingExecutionPanel` | Program output tab: Run, Stop, `ProjectDownloadButton` and the [import](programming-conversions.md#project-imports) (`ProjectImportDialog`), then an always-shown, full-height read-only console with the run's log (output, errors, traced calls), showing the trace annotation of the committed answer, which the exercise's `FeedbackControl` runs (`ProgramTraceSource`); without a trace source Eva has no output tab |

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

`CodeComponentEditor[S]` (`editor/code/ComponentEditor`) edits Java and Python answers alike: class, function
and full-source views, creating only the selected one, and the class diagram for Eva's class diagram tab. Its
`CodeComponentLanguage[S]` supplies what differs: the diagram, the entry point, the language's
fragment editors and the dialogs adding classes and members (`JavaComponentLanguage` with
`JavaStructureDialog`, `PythonComponentLanguage` with `PythonStructureDialog`).
`CodeComponentNavigation` changes mode and selection together; the diagram highlights what the mode
shows (`highlighted`): the function in Function Mode, its class in Class Mode and nothing in Full Mode,
while the selection is kept for the next switch.
Ctrl/Cmd+click on a class or function name in any of the code editors chooses its definition like a
click in the diagram (`CodeComponentNavigation.goTo`, `Position.definition`: the class of that name,
else the function in the selected class or in exactly one class; variables and attributes lead nowhere).
While the key is held, such a name under the pointer is underlined (`CodeMirrorEditor.definitions`,
the runtime's `nameAt`/`setLink`).

`FractionalCodeEditorConfig` (`editor/config`) holds everything the editor configures: the selected
`FractionalEditorMode` (`Function`, `Class`, `Program`), the class diagram's `UmlDisplayConfig`
(`shouldShowPrivateMembers`, `showStructureButtons`; private members (attributes and methods) and adding buttons are
hidden by default and shown from the settings tab) and the `CodeMirrorEditorConfig`.
Eva passes a view of its configuration Var in `EvaEditorTab.Binding`; the editor writes mode and
diagram changes back, so they survive language switches, and only languages and the Snap config
rebuild the tabs. It opens at the program's entry point in the configured mode. Configured Function
Mode on a program without an entry function opens its main Java class in Class Mode, otherwise Full
Mode, and writes that mode back.

`JavaMethodEditing`/`PythonMethodEditing` (core) locate and replace members on the parsed
declarations. Class and function views are `FragmentCodeEditor[S, I]`s (`editor/code/ComponentEditor`)
that splice a partial draft into a `FragmentRange` of the structured answer. A fragment lies in the shown program text
where its owner is written (`CodeComponentEditorState.written`, `ProgramOwners.Written`), which places its line
numbers, diagnostics, draft marks, notes and flags; nothing assumes a layout of joined owners. Methods of both languages
are shown without their class indentation (`SourceText.dedent`) and stored with it (`SourceText.indentedLike`). A draft that grows
beyond its declaration keeps its code and switches to the most local view that shows it
(`FragmentCodeEditor.Scope`), never while brackets are open.

Both languages share one UML model (`core.datastructures.uml`), derived by `JavaUmlDiagram` and
`PythonUmlDiagram` (reached as `ProgrammingStateConverter.umlDiagram`) and rendered by
`UmlStructureSelector`. Java's diagram comes from the syntax tree as written
(`Pipelines.java.umlDiagram`: `JavaFrontend.parse` then the cached `views/JavaUmlClasses` step, built on the
structure editors' `ProgramDeclarations`, which also hold declarations without a shared form, such as interfaces). Program classes are editable; classes and members carry their definition's `StructurePath`, and
entries holding a change of the conversion analysis show a warning sign (`UmlClassDiagram.entityOf`);
`ExternalUmlClasses` adds read-only «library» boxes of the answer's own dependencies (`libraryUmlDiagram`, shown also
while the program does not compile) and, as the selector's separate `unknown` input, dashed «unknown» boxes of the worker
analysis's unknown dependency (`unknownUmlDiagram`), which stay faded and `aria-busy` while the next analysis is pending.
Each main method of the shown program (`ProgramAnalysis.mains`, the worker's `ProgrammingStateConverter.mainEntries`,
[main methods](programming-conversions.md#main-methods)) ends its row in a green flag (`UiIcon.Flag`,
`UmlStructureSelector.MainFlags`, matched by `StructurePath`) and has one in the editor's run gutter on its first line
(`CodeMirrorEditor.RunFlag`, `CodeMirrorLineMarkers`, first on its line): the analysed text's line is mapped to the shown text as the
reading notes are (`UncommittedMarks.shownLines`), and the fragment editors show those within their fragment. While drafts leave brackets or comments open, the last flags stay. Clicking a flag runs that main as the
output tab's Run does (force-commit the drafts, then `ProgramTraceSource.run(AnnotationRequest.RunMain(path))`) through
`EvaEditorContext.runMain`, and Eva shows the program output tab, whose status names the main a run started at
(`ProgramTrace.main`); without a way to run the answer there are no flags. The flags follow Run
(`EvaEditorContext.run`, [run state](program-analysis-and-execution.md#run-state)): disabled and greyed out with the
reason as tooltip while it cannot run, warned of what the forced commit rewrites. Gutter flags are pointer shortcuts outside the tab order (CodeMirror
hides its gutters from assistive technology); the diagram's flags are the accessible ones.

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
