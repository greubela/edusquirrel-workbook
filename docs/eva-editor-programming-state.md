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

Answers are `ProgrammingStateJavaStructured`, `ProgrammingStatePythonStructured`,
`ProgrammingStateSnapScalaModel` or `ProgrammingStateBeExpression` (`EvaLanguage`).
Text and XML enter only through the explicit `ProgrammingState.fromRaw(text, language)`;
unfinished Java/Python remain in their structured states. See [programming conversions](programming-conversions.md) and
[source parsing](source-parsing.md).

The central Var is authoritative ([state rules](state-and-serialization.md)).

CodeMirror and Snap buffer typing locally and publish after a pause, focus loss,
page hiding or unmount. Eva binds directly to the answer; there is no second buffer.
External answer changes replace pending local text.

Conversions run asynchronously. Success commits the target representation; failure
keeps the draft/editor. Source changes, newer requests and unmount invalidate stale
conversion completions. `setActiveTab(language)` exposes this awaitable operation.

## Ownership and key locations

| Component | Responsibility |
| --- | --- |
| `EvaEditorTab`, `EvaEditorConfig` | Language tabs (`HtmlTabElement`s) and their factories; only the selected editor is created. The config holds the languages, the Snap config and the `FractionalCodeEditorConfig` |
| `EvaConversionController` | Availability checks, requested switches and outcomes; no DOM |
| `HtmlTabbedElement` | Eva's accessible language tab list and editor panel; the selection follows the answer, a click requests the conversion |
| `EvaToolbarControls` | Selected editor's modes, shown after the language tabs in Eva's single toolbar line (Snap adds none) |
| `EvaConfigControls` | Selected editor's settings; `switch` is a Show/Hide pair over a Boolean view (the class diagram's private members, adding buttons) |
| `EvaClassDiagramControls` (`uml`) | Selected editor's class diagram, shown by `EditorClassDiagramSideTab` with its classes on top of each other; choosing an entry opens it in the editor |
| `EvaEditorContext`, `EvaEditorEnvironment` | Logger, labels, exercise environment, appearance and diagnostics |
| `WorkbookEvaEditor` | Workbook renderer's construction boundary |
| `EditorWithSidePanel` | Fullscreen Eva beside its side tabs: `EditorGradingSideTab` (`GradingSidePanel`: task, previews, grading and hints), then Eva's `EditorConfigSideTab`, `EditorClassDiagramSideTab` and `EditorProgramOutputSideTab` |
| `EvaSideTab` | Base of Eva's side tabs (settings, class diagram, program output); the side panel supplies Eva's shell and theme |
| `ProgrammingExecutionPanel` | Program output tab: Run, Stop and `ProjectDownloadButton`, then an always-shown, full-height read-only console with the run's log (output, errors, traced calls), showing the trace annotation of the committed answer, which the exercise's `FeedbackControl` runs (`ProgramTraceSource`); without a trace source Eva has no output tab |

Panels receive the central answer and task configuration directly. They do not read
state back from editors or use an activation protocol; drawings and the console follow
[program analysis and execution](program-analysis-and-execution.md).

CodeMirror derives fallback visibility from its native handle. Startup and mounted
editors share the library load; failure leaves an editable fallback and permits retry.
Diagnostics and worker-generated flowcharts arrive through signals. The gutter reuses
`FlowLayout` on physical source lines; CodeMirror alone renders source text.

## Structure editors

`CodeComponentEditor[S]` (`editor/code/ComponentEditor`) edits Java and Python answers alike: class, function
and full-source views, creating only the selected one, and the class diagram for Eva's class diagram tab. Its
`CodeComponentLanguage[S]` supplies what differs: the diagram, the entry point, the language's
fragment editors and its `UmlStructure` (`JavaComponentLanguage` with `JavaStructureDialog`,
`PythonComponentLanguage` with `PythonStructureDialog`).
`CodeComponentNavigation` changes mode and selection together; the diagram highlights what the mode
shows (`highlighted`): the function in Function Mode, its class in Class Mode and nothing in Full Mode,
while the selection is kept for the next switch.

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
that splice a partial draft into a `FragmentRange` of the structured answer. Methods of both languages
are shown without their class indentation (`SourceText.dedent`) and stored with it (`SourceText.indentedLike`). A draft that grows
beyond its declaration keeps its code and switches to the most local view that shows it
(`FragmentCodeEditor.Scope`), never while brackets are open.

Both languages and the block editor share one UML model (`core.datastructures.uml`), derived by
`JavaUmlDiagram`, `PythonUmlDiagram` and `BeUmlDiagram`. Program classes are editable;
`ExternalUmlClasses` adds read-only «library» and dashed «unknown» boxes from the worker analysis.

### Class diagram as annotation

The class diagram is an annotation of the answer like the console output: `AnnotationFormat.ClassDiagramFormat`
(value `UmlClassDiagram`, saved under `ClassDiagram`), generated by `ClassDiagramAnnotator` after each change of at
least MINOR importance from the worker's `ProgramAnalysis.classDiagram` (`BeUmlDiagram` of the shared expression).
Eva receives it as `EvaEditorEnvironment.classDiagram`; a program that cannot be read fails the annotation, and the
tab keeps the last generated diagram with a hint. The block editor shows it today. Java and Python follow once
converters keep unchanged code (branch `claude/state-meta-information`, its phase 5): they then show the annotation
and edit through `BeStructure` on a `Var[BeProgram]` view of their answer (`toBeExpression`, edit, `to…State`),
which replaces `JavaStructureDialog`, `PythonStructureDialog`, `JavaUmlDiagram` and `PythonUmlDiagram`. That needs
readers that wrap only the smallest unreadable statement, member or class as `BeExpressionUnparsable` and printers that
write it back verbatim in place, so that a structure edit never loses code.

`ClassRenaming` (core `vm.editing`) renames a Java or Python class from the analysed source: the lexer's tokens
(`JavaSource.tokens`/`PythonSource.tokens`, without comments and strings) give each word its context, the syntax
tree gives scopes and the names they bind. A word spelled like the class is renamed where only a class fits
(declaration, constructor, `new`, Java types and type arguments, Python annotations), kept where it is a member,
a declared variable, parameter, method or function or a keyword argument, and otherwise renamed unless a
same-named variable, parameter or field is visible. Sources with unreadable parts are not renamed.

Class diagram UI lives in `editor/code/uml`, one type per file, with a sub-package per editor
(`JavaEditor`, `PythonEditor`, `BlockEditor`):

| Type | Responsibility |
| --- | --- |
| `UmlStructureSelector` | Renders the class boxes, relations, selection and collapsing. |
| `UmlStructurePanel` | The shared class diagram tab: hint, diagram, adding buttons, empty notice, and rename/delete tools below each program class's collapse button. |
| `UmlStructure` | What an editor contributes: `addClass`, `addMembers`, `functionActions`, `editsClass`, `renameClass`, `deleteClass`, its `dialog`. |
| `UmlStructureDialog` | The modal frame and fields every class diagram dialog uses. |
| `JavaStructureDialog`, `PythonStructureDialog` | Java's and Python's `UmlStructure`, editing source text. |
| `BeStructure` | The language-independent `UmlStructure` of a `Var[BeProgram]` (the block editor's). |
| `ClassDiagramSource` | The class diagram annotation: the last generated diagram stays shown, marked stale, while the code cannot be read. |
| `ClassRenaming`, `BeProgramStructure.renameClass` | Renaming a class renames its uses and nothing else of that name: in source via `ClassRenaming`, in the expression via `BeProgramStructure.renameClass` (class positions only). |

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
