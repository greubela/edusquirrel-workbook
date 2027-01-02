# Interaction models, renderers and editors

An interaction defines an exercise; its saved answer lives in the central answer state.
Its renderer binds that answer to workbook controls; an optional editor changes the supplied value.
Keep the saved answer as the single source of truth.

## Responsibilities and locations

| Layer | Location | Responsibility |
| --- | --- | --- |
| Definitions | `modules/core/shared/.../workbook/abstractions/`, `elements/` | General element, format, grader and scaffolder contracts; structure and display elements |
| Interactions | `modules/core/shared/.../workbook/interactions/<kind>/` | Specific exercises with their graders, scaffolders, states and domain models |
| Answer state | `modules/core/shared/.../workbook/model/`, `history/`, `control/` | Immutable answers and histories, and the controller that changes, grades and syncs them |
| Renderer | `modules/client/.../homepage/workbook/htmlRenderer/` | Workbook placement, localization, previews and editor composition |
| Editor | `modules/client/.../homepage/webElements/editor/` | Controls and transient drafts, bound to a supplied `Var[T]` |
| Platform adapters | `modules/core/js/`, `modules/core/jvm/` | Browser/JVM integration kept outside shared models |
| Execution | `modules/worker/`, `modules/server/` | Commands requiring background computation or server resources |

Shared models must run on JVM and Scala.js without DOM, Laminar or renderer
dependencies. Editors should also work outside a workbook: accept the answer,
configuration and services rather than looking up an interaction or owning a
second persistence store. Small inline interactions need no separate editor; add one only when a
task needs a sustained workspace (mail triage, programming, simulation), and reuse text, choice,
table and ordering interactions first.

[WorkbookElement.scala](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/WorkbookElement.scala)
separates display elements, structural containers and interactions.
`WorkbookInteractionElement[F <: InteractionFormat]` declares its saved format and holds no
state. Its answer and event history live in the page's `InteractionInfo`, changed through
`fullInfo.interactions`; the format supplies the state and feedback codecs. `defaultValue`
initializes the answer; it is not another live state. See [state and serialization](state-and-serialization.md).

## Renderer and editor boundary

The renderer registers with `HtmlRenderFactory` and builds the interaction's view on an
[`AnswerBinding`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/AnswerView.scala): the answer
`Var`, whether its parts are judged and which of them are wrong, Reset and text drafts. As an `AnswerView.Factory` it returns an `AnswerView`,
controls inline (`Inline`, optionally with an editor button) or a card with preview and editor (`Card`, optionally with
modules, views of the task that stand beside it in the line and in the editor's task tab, as find-line's drawing); the factory
makes the line from it. The page binds the view to its answers (`AnswerBinding.page`); the class overview and the
submission review bind it to a copy of another person's answer that nothing saves and that the interaction's own
rules judge, whether or not the person checked it (`AnswerBinding.copy`, through
`AnswerPreview` and `HtmlRenderFactory.answerViewFactoryOf`), so every interaction shows such an answer as the workbook
does. Where a brief view tells a reviewer more than the answer itself, the factory's `overview` builds it from the
person's history instead, without the editor (slideshows, find-line exercises, [look](../lookandfeel/class-overview.md)).
Renderers read nothing of the page's answers beside the binding. Exception: programs (`AnswerPreview` opens a detached
Eva, since the page's Eva writes partial answers into the page). A view where seeing the start answer is answering (a slideshow's first slide) records it through the binding
(`AnswerBinding.recordShown`); a copy records nothing.
For example, the [QR renderer](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/interactionRenderer/qr/CreateQrCodeInteractionRenderer.scala)
shares one value between preview and fullscreen editor:

```scala
override def answerView(fullInfo: FullInfo, element: CreateQrCodeInteraction,
    answer: AnswerBinding[State[QrCodeInteractionFormat.type]]): AnswerView =
  AnswerView.Card(InteractionEditorLabel.QrEditor("Title"), QrCodeView.preview(fullInfo, answer.answer.signal, element.requirements),
    () => QrCodeEditor(fullInfo, answer.answer, element.requirements))
```

Renderers, editors and UI elements receive the page's `FullInfo` as an explicit
first parameter; only the composition root (`HtmlFullWorkbookApp`, startup) holds
the page instance. An editable interaction's overview shows one card: its preview on top,
the button opening the editor below (`AtomarLineRendering.editorCard`; an `AnswerView.Card` lays it out as its line, `AnswerView.content`, whose editor
opens beside the task's hints and checks through `TaskEditorShell`). A click on the preview opens the editor too
(`ClickToEdit`, shared with the program card), unless the preview itself is operated (`AnswerView.Preview.Operated`: a
find-line task picks its line there, the mailbox switches its folders and only its messages open the editor). Programming exercises share one rendering,
[`ProgrammingExerciseLine`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/workbookEditors/ProgrammingExerciseLine.scala):
that card with the answer's `CodeView`, then the exercise's own overview cards; the button opens Eva
beside the `TaskSidePanel`: the Aufgabe tab with the task and the exercise's side cards, then its Test and Tipp tabs. The unified `HtmlProgrammingExerciseRenderer` derives Eva's
configuration from shared rules and composes task-specific cards.

Create only the selected editor. Closing fullscreen unmounts it; native handles
and subscriptions belong to that mount. Reopening starts from the saved answer.
Fullscreen editors of a task open through `TaskEditorShell` as an
[`EditorShell`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/EditorShell.scala): the editor beside
its side panel, a row of tabs that starts with the task's tab and the task's others (`InteractionRows.sideTabs`), continue
with the editor's [`sideTabs`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/abstractions/Editor.scala)
and end with the editor's settings (`SettingsSideTab`, its part of the user's settings page, if `Editor.settings` names one). The shell knows
no workbook: without task and task tabs it shows only the editor's tabs, so an editor works standalone. The side panel is an editor shell: in the dark editor theme `colors.css` maps the page's
semantic tokens to the editor's, so task, previews and feedback follow it. Every task editor offers its answer's
history (reset, back, forward, latest:
[`AnswerHistory`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/editor/AnswerHistory.scala) over
`AnswerNavigation`): the shell ends the tabs' row with it (without tabs it stands above the editor), unless the
editor shows it itself (`Editor.showsHistory`, Eva in its toolbar).
Each step restores its answer at once (a MINOR `AnswerRestoredEvent`; the latest answer is always one step away). A
preview of an earlier answer before taking it over is deliberately not offered: it would need a read-only mode for a
foreign answer in every editor, and a TEMPORARY answer cannot stand in for it, since leaving a draft records it as a
step.

Tabs, collapsing, buttons and the editor layout are shared components with one look each:
[controls and layout](../lookandfeel/controls-and-layout.md).

Decide explicitly which incomplete drafts are saved: QR keeps invalid text local,
answer tables save entered strings, and the programming structure editors save only
[committed drafts](structure-editor-drafts-and-commits.md).

Shown content is one type, `WorkbookContent` (core `datastructures/language`): language-map text, code or images
(by id, as a map or hard-coded, or several combined), or named [derived content](derived-content.md) (a program, a
drawing, a comparison, a step replay, a console or a program's data, from sources such as another exercise's answer).
`ContentDisplay`, choices, assignments, reorder tasks and programming exercises' previews all hold it; code lines are
language-map content whose entry is code in its language (`WorkbookContent.code`), so an item says itself that it is
code without a format of its own. The client shows it
through `WorkbookContentView` (derived content through `DerivedContentView`) and, inside items that own selection and
dragging, through `WorkbookContentPreview` (inline text; derived content as a bounded preview whose enlarge button lies
beside the item). Everything shown
but running text lies in a [content frame](../lookandfeel/content-frame.md), the one way to show content large.

Assigning items to categories is one interaction, `AssignmentInteraction` (core `interactions/assignment`): its `flow`
says whether every change is graded (`immediateFeedback`) and whether each item needs a reason first (`reasons`), its
`layout` how it looks (`Lines` connected by lines, a `Board` of fields opened in full screen to place items, its line showing a card per category with a square per item in its judged colour, a `Scale` for surveys).
The companion builds the common configurations (`matching`, `likert`, `sortingImmediateFeedback`, `sortingWithReason`).
Several items can share a category and unused categories act as distractors. A wrong placement stays and is marked
until moved; the answer holds only what the learner chose (categories and reasons by index), no attempts or error
counts, so the content shown changes no answer format. Ordering is one interaction, `ReorderInteraction`, whose items
are `WorkbookContent`.

A flowchart that is a chain is one interaction, `FlowChainInteraction` (core `interactions/flowChain`): the task's
`parts` are fixed boxes (`WorkbookContent`) and gaps in any order, two gaps never touching; the answer
(`FlowChainAnswer`) holds per gap its stations, one line of text each, any number of them. Stations are
added, removed, renamed and moved (also into another gap) only through the interaction's transitions, addressed by a
`StationPosition` (gap, index); a refused edit is a `FlowChainEditProblem`. Whether a chain is right is up to graders.
Open: diagrams that branch or join need a graph model (nodes and edges) that replaces the chain rather than standing
beside it; Mermaid text would suit it as an exchange format.
Looks: [flowchart chain](../lookandfeel/flow-chain.md).

Predicting what a program does before running it is one interaction, `PredictRunInteraction` (core
`interactions/predictRun`), with another inside: its `prediction`, its child as a slide is a slideshow's, saved by
reference. So every kind of question exists once, with its own answer, format and editor. The kinds allowed are one
union type, `PredictRunInteraction.Prediction` (text, number, choice, places in a picture, sketch), and ungraded, as a check
would tell the result (`asPrediction`); the companion has a factory method for each kind in use (`withTextPrediction`,
`withDrawingChoice`). The run holds the `program` and its `result` as [derived content](derived-content.md), rendered
only once it is there. The result is not saved, as it follows from the program.

Its own answer is only whether the program ran. Whether there is a prediction is not saved with it, as it follows from
the prediction's answer: its report's `interacted`, the one check of an answer against its start. Saved twice, the two
could contradict each other when a page restores its answers one by one. The button is enabled once there is a prediction
and records the run when the analysis is there; if that fails, it can be pressed again. The run counts as finished only
then, while the line's rail shows the progress of both. Running is final: the
run offers no earlier answers (`WorkbookInteractionElement.offersEarlierAnswers`), and the prediction's card becomes
`inert`. That lock is a matter of display; `InteractionController` accepts answers as before. The prediction is shown in
the `AnswerView` its renderer builds; as the line's `embedded` interaction (`InteractionRows`) it adds its hints to the
rail, and the rail's sync row stands for both answers. The renderer knows no kind.
Looks: [predict and run](../lookandfeel/predict-run.md).

Marking places in a picture is one interaction, `ImageMarksInteraction` (core `interactions/imageMarks`): the answer
(`ImageMarksAnswer`) holds the marks in the order of their numbers, each a place in fractions of the picture and a line
of text, which only a task with a `question` asks for. With `areas` (rectangles in the same fractions) the task is
graded as a multiple choice: a mark beside all areas is wrong, several in one area count once. Give areas only where
they are the complete solution; other tasks stay open. Every language's picture shows the same places, since they are
stored once. Looks: [marks in a picture](../lookandfeel/image-marks.md).

Dividing drawn points into groups is `PointGroupsInteraction` (core `interactions/clustering`): the element holds the
points by their group, the answer (`PointGroupsAnswer`) the number of groups and the group of each point. The grader
compares which points are together, never the colours. It is no `AssignmentInteraction`, whose categories are given:
here the learner decides how many there are. Looks: [groups of points](../lookandfeel/point-groups.md).

Guessing a covered pixel picture is `PixelGuessingInteraction` (core `interactions/pixel`): the element holds the
pictures to choose from and the covered one of each round, the answer (`PixelGuessingAnswer`) the fields uncovered and
the pictures named per round. Which pictures are still possible, whether a round is solved and how many fields it took
are derived. Looks: [guessing a covered picture](../lookandfeel/pixel-guessing.md).

Sketching with lines is `LineSketchInteraction` (core `interactions/sketch`): the element holds the size of the grid and the
colours, the answer (`SketchAnswer`) the lines between its points with their colours. It is ungraded, so a prediction can be one.
Looks: [sketching with lines](../lookandfeel/line-sketch.md).

Items are dragged with pointer events through the client's `PointerDrag` (reorder tasks, the assignment board, marks in
a picture, SQL blocks), so mouse, touch and pen work alike; matching lines and the block editor have their own pointer
gestures.

## Grading and scaffolding

An interaction attaches independent `WorkbookInteractionGrader[T, GA]` checks and
independent `WorkbookInteractionScaffolder[T, GA, SA]`s, each of which reads the recorded latest
answer, its gradings and the task's earlier hints of every scaffolder as `ScaffoldingEvidence`; hints are recorded
under their scaffolder's content key as results are under their grader's. Gradings belong to the exact answer
assessed ([feedback on an answer](interaction-formats-and-histories.md#feedback-on-an-answer)); hints belong to the
task and name the answer current when they were written
([hints](interaction-formats-and-histories.md#hints)),
with localized feedback and optional typed additional data. Add automated
feedback only where the task has a defensible grading contract.

`WorkbookInteractionGrader.shouldRunGrader(forceGrading, importance)` runs a grader when
grading was requested (the check button) or when its `runningBehavior` (`RUN_ALWAYS`,
`RUN_ON_AT_LEAST_MINOR`, `RUN_ONLY_MANUALLY`) accepts the answer's `UpdateImportance`.
Choices, table cells, line and scale assignments and reorder tasks are graded on request, a board assignment with
immediate feedback on every change; slideshow visits
automatically, and hash and pixel tasks on every change ([immediate verdicts](immediate-verdict-graders.md)):
a renderer shows no verdict of its own.

Answers hold the raw data; what happened over time is read from the history. A grader that reads it
(`readsHistory`, e.g. `AnswersInHistoryGrader`: "was there an answer that …" per condition) receives the learner's
recorded answers in its `GradingEvidence` and is graded again on every request, as its result holds only for the history it
read (`FeedbackControl`). Runs a grader judges are annotations of the answer, which it reads through
`GradingEvidence.annotations` (`AnnotationReader.annotation(format, request, force)`): a recorded one that answers the
request, else one generated now and recorded. A unit-test grader requests its test's run (`ProgramTestRunFormat`,
`AnnotationRequest.RunTest(grader.test)`) and grades its result; graders judging a static run (data tests, command
limits during execution, shape comparisons) request it as `ProgramRunFormat` (`AnnotationRequest.Run`, a
`ProgramRunRequest` of entry and limits, [execution interface](program-execution-interface.md)), so graders asking for the same run share one record. Previews showing a run (the data view, the sort replay) request it the same way through `PreviewRuns` (client), from
`FeedbackControl.annotationReader`; a program outside an exercise runs unrecorded. Graders name the annotators of what they read
(`WorkbookInteractionGrader.annotators`); an interaction holds them beside its own (`WorkbookInteractionElement.annotators`),
and grading outside a session (a review) generates them unrecorded. A slideshow's answer is the shown slide; `SlideshowGrader` checks that each slide was shown
by some answer. LLM grading and hints run only on explicit request; each LLM grader assesses
one criterion. An LLM hint is asked through `LlmHintLoop` (`interactions/gpt`) as one `MessageHistoryCompletionRequest`: the kind writes the prompt and checks the
answer, and the loop asks again with the check's reasons up to the kind's limit. Text and programming exercises share `LlmChatScaffolder`, which sends the task's chat (`TaskChat`, `interactions/gpt/chat`) before the learner's request: what the task says for the LLM (`TaskBriefing`), then in time order the answers in their plain text (`InteractionFormat.plainText`), their test results with the graders' titles and feedback (`GradingTexts`), the hints and the questions with their replies. The chat is derived from the history for every request and never stored; a scaffolder's requests run one after another. `ProgrammingGraders.hints` can choose the feedback demo's tutor (`DemoTutorScaffolder`) instead, until the two are unified. A unit test's assessment carries, for a test that is not hidden, the values its failed assert compared and the program's error (`AdditionalProgrammingTestInfo`). What checking offers is
`InteractionReport.gradingAction` (`GradingAction`): nothing for a starting answer no test judged, a check for an answer some test has not
judged, the running check, a retry of failed runs, or when every test judged it.
Their `ProgrammingGraders` value holds the typed `ProgrammingTestGrader` sequence
and optional public task ID for hints. The runtime scaffolder is derived from
that value and the exercise's initial answer; it is not persisted in the
configuration. Usage-limit and permission graders follow the supplied task checks
([programming exercises](programming-exercises.md#permissions-and-usage-limits)).

Choice options and feedback carry `WorkbookContent` (a language-map ID, a translated map
or literal content), resolved by `HomepageSignalInfo.contentSignal` without
flattening the saved model to strings. Like an assignment's, a choice's `expected` names the right options by index;
without it the choice is ungraded (a survey), single or `multiple`. An option and an assignment's
item carry the same `ItemFeedback`: an optional `wrongFeedback`, shown while the learner has the item wrong, and
`explanation`, shown once the exercise is right; several show as one `WorkbookContent.CombinedContent`. An
answer holds the selected options' contents; answers written before, with whole options (by the version deployed for
the Monks workbook and by main until this model), are read by `GdpDeployedData.choiceState`. Saved check results of
the earlier `ChoiceGrader` no longer match its identity and are computed again; check results need not persist. A `TextInteraction` with a `TextCheck` is checked on request against accepted
spellings, a `NumberInteraction` against accepted numbers read in its mode, both by the rule of table cells
(`AcceptedAnswers`, numbers read by `ReadNumber`). Grader codecs are registered in the
interaction's `InteractionFormat`. Feedback is recorded per answer, independently of display language;
a language change reuses it and merges feedback translations. Request rules are in
[state and serialization](state-and-serialization.md#answer-state-and-sessions).

Feedback views derive everything from the history; nothing is stored separately:

- [`InteractionReport.of`](../../modules/core/shared/src/main/scala/it/evadid/workbook/reports/InteractionReport.scala)
  is the one report of an interaction's history: the latest answer the learner gave (`InteractionHistory.latestGiven`;
  DEFAULT answers are never given, `InteractionHistory.isGiven`), its recorded grading, hint, checks, `finished` and
  `InteractionProgress`, and the default answer's report where the history cannot be read. The page
  (`GradingReporter.report`, one shared report per history update), the review of submitted sessions
  (`InteractionReview`) and the server's submission summary (`SimpleSubmission`) all read it. Its `interacted` (the answer
  differs from `defaultValue`) is the one check for "answered" or "changed"; whether the learner ever gave an answer is the
  history's `latestGiven`. An answer taken back to the start looks untouched, except a start that passes its tests: a
  slideshow seen to its end stays solved on its first slide. `AnswerNavigation.atDefault` compares references instead,
  since it also tells it of an answer whose content is not loaded. So that taking a step back reaches the start again, an
  answer holds what is chosen, not how it came about. The core `GradingSummary`
  and `ScaffoldingReport` own grouping, counts and status, while views own labels, icons and CSS (`ProgressStyle`).
  `GradingSummary` splits required tests (hidden ones included) from optional ones; its `Level` is incorrect (no required
  test passed), partially correct, required correct (an optional one failed) or correct. Only required tests decide
  whether an answer is solved (`finished`, `InteractionProgress.correct`), and the progress mirrors the level between
  interacted and correct, so strips and task points turn red, light red, yellow or green.
  [`CheckReport`](../../modules/core/shared/src/main/scala/it/evadid/workbook/reports/CheckReport.scala)
  derives the learner's checks, whether a complete assessment judged the current answer (`assessed`) and the
  `wrongParts` that renderers mark: those that assessment found wrong, a check or the automatic grading of every edit.
- `fullInfo.reporters.reportersFor(element)` returns the shared `grading` and `sync` reporters of
  one loaded workbook instance. Components consume them rather than constructing their own;
  lookups reject elements of another instance. Reporter signals observe history only while observed.
- Beside each interaction's line lies its rail
  ([`InteractionRail`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/interactionInfo/InteractionRail.scala)),
  coloured by its progress, with an entry per row
  ([`InteractionRow`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/interactionInfo/InteractionRow.scala):
  its `Entry`: icon, short name, tooltip, optional `Badge`: a count or the AI badge; three `Columns`: state | complement | action, where a state wider than its third takes the whole width below the other two (CSS alone, `.interaction-drawer__row`); and its `Calls`
  to the rail). A test graded by an AI (`GradingSummary.Entry.byAi`, from the grader's `gradingEntity`) that passed
  has `Tone.CorrectByAi`; an answer that passed all tests with an AI taking part (`GradingSummary.correctByAi`) has it
  too, the progress `CorrectByAi` (`status-correct-ai`) and `Badge.Ai` on its Test entry
  ([looks](../lookandfeel/controls-and-layout.md#correct-by-an-ai)). A click on an entry opens
  its row below the line in the rail's colour until a second click; hovering an entry with a mouse opens it while the
  pointer stays there, in place of a pinned one. A row can ask to be opened (`Calls.open`): the Test row
  does when a check the user asked for ends (`GradingReporter.requestedCheckEnded`), unless another row is pinned. A
  closed row can ask to be noticed (`Calls.cue`, a pulsing ring on its entry): the Test row does once a changed answer
  has stayed unchecked for `TestRow.cueDelay`, until the user has asked for a check once
  (`LearnedAction.Checked` in the [user's configuration](user-configuration.md)). The
  rail takes the interaction's height; an entry with too little room shows only its icon (CSS size containers). At most one row is open; which one is client state of the line, not
  kept. `InteractionRows.of` is the one place of the rows and their order: Test (with graders: required tests |
  optional tests | check request or when it ran, from `GradingAction`, and the attempts, `CheckReport.attempts`: answers checked until the first that passed the required tests, only shown, never limited, and none where every edit is graded), Tipp (with scaffolders: the chosen hint | the
  hints of every scaffolder | a request per scaffolder, from `ScaffoldingReport.hints` and `kind`), the rows a renderer
  adds (`RenderingInteractionLine.extraRows`, such as a programming line's Code row: downloads and upload | the link
  to the exercise alone | open the editor), Sync (`InteractionSyncReport.summary`: the places and whether each confirmed, is pending or failed its last write |
  the settings | sync now) and Verlauf (where the interaction `offersEarlierAnswers`: copy and paste of the answer, `AnswerClipboard` | `AnswerHistory.stepper`). A result in short (`ResultButton`) lists its parts
  on hover or focus as `FeedbackEntryRow`s. Every copy (the link to an
  exercise, an answer) confirms itself on its button (`ConfirmingButton`: a check and "Copied" for two seconds, a warning where the
  browser refuses, or a warning asking for a second click, as a paste of another task's answer does).
- Beside the fullscreen editor the rows with a panel become tabs in the rail's order
  ([`InteractionRows.sideTabs`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/interactionInfo/InteractionRows.scala),
  each an `InteractionSideTab` with the row's icon, label, tone and badge): Test (`TestPanel`: every visible test as a
  dot, required left and optional right, then the check request, then the chosen test with its call, feedback, its
  visualisations and outputs, `WorkbookInteractionElement.testViews`, and its error) and Tipp (`HintPanel`: one
  scaffolder at a time with all its hints and its request). Several things of one kind are stepped through with a
  `Stepper`, never with tabs inside a tab. `FeedbackPanels` holds the check request and result list they share. Hidden
  tests appear only as status rows of the rail and never in the Test tab; internal test programs and LLM instructions
  are never displayed.

- [`WorkbookJumpRail`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/WorkbookJumpRail.scala),
  fixed at the page's left edge, jumps to the first graded part (an interaction or a
  [stage](programming-exercise-stages.md)) in `Workbook.partsInReadingOrder` whose report
  is not `finished` (answered, and all required tests passed) and not in an [exercise selection](exercise-selection.md)
  that needs no more, switching section if needed. Its arrow buttons, and
  Alt+↑/Alt+↓ outside fields, editors and dialogs, step to the previous or following interaction in that order; the
  current one is the last jump's target while the page stays on that jump's way, else the last whose top has passed
  a line near the window's top. Every jump goes through `WorkbookJumpRail.show`; renderers mark jump targets with
  `data-element-id`.
- [`SectionMenu`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/SectionMenu.scala),
  the rail's section menu, lists every section with one point per task (`WorkbookSection.tasks`: outermost exercise
  containers with interactions, and interactions outside containers). A point is coloured like the info strips by its task's
  [`InteractionProgress.ofTask`](../../modules/core/shared/src/main/scala/it/evadid/workbook/reports/InteractionProgress.scala)
  (the least of its interactions', but interacted once any is answered) and jumps to the task. Where the sections' dependencies are not linear
  ([`SectionDependencies`](../../modules/core/shared/src/main/scala/it/evadid/workbook/elements/structure/SectionDependencies.scala)),
  `SectionGraph` draws them at the right edge in a [`GraphPane`](graph-drawings.md). `SectionPath` repeats the sections with their points, and the lines
  between them (`SectionGraphPane`), below the header's title, collapsible to a chevron. See [the navigation rail](../lookandfeel/workbook-navigation.md).

```scala
val reporters = fullInfo.reporters.reportersFor(exercise)
val score = reporters.grading.summary.map(_.score)
val syncStatus = reporters.sync.report.map(_.status)
```

Costly drawings and previews show the latest result ([`LatestResult`](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/state/LatestResult.scala),
[latest results while typing](../project/latest-results-while-typing.md)): they redraw shortly after the answer changes
(`PreviewRuns.restingDelay`; answers already change only after a pause in typing) and keep the previous drawing,
dimmed below a status line ([`LatestResultStatus`](../../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/LatestResultStatus.scala)), meanwhile.

Content shown in cards (overview lines, the editor side panel and its tabs) lies in a [content frame](../lookandfeel/content-frame.md)
(`ElementCard.preview`); cards themselves have no enlarge button. Step replays (`htmlRenderer/interactionRenderer/steps/`) keep only the selected step in
`StepNavigator` and derive everything else from the answer.

## The study mode's questions

With the study mode on ([user configuration](user-configuration.md)), the same questions stand at the foot of every
numbered task's box: two statements rated on five points and a text for problems. A
[`TaskSurvey`](../../modules/core/shared/src/main/scala/it/evadid/workbook/elements/structure/TaskSurvey.scala) builds
them from the existing interactions (`AssignmentInteraction.likert`, `TextInteraction.question`);
`Workbook.taskSurveys` derives one per box, so no workbook writes them. They are no elements of the workbook: no
progress, task point or jump counts them, and neither the class overview nor a submission's review lists them. Their
answers are kept like all others, also in the user's own session file (`Workbook.interactionsWithAnswers`), and stay
when the mode is switched off. A submission leaves them out (`HomepageInfo.toSubmissionBy`), since it names its submitter. Nothing evaluates them yet.

## Authoring examples

| Example | Architectural pattern |
| --- | --- |
| [QR](qr-code-interaction.md) | Shared requirements, bound preview and standalone fullscreen editor |
| [Turtle recreation](workbooks/embroidery.md) | `ProgrammingExercise.recreateTurtleShape` supplies a shape grader to the shared programming model and renderer; see [programming exercises](programming-exercises.md) |
| [Exercise selection](exercise-selection.md) | A structure element without answer: a gallery of programming exercises, solved once X of them are |
| [Find the drawing statement](find-line-exercise.md) | Read-only `CodeView` with statement and Snap block picking beside a drawing; the click is the answer, graded through the shared interpreter's call origins |
| Text feedback | A text answer with LLM help (`TextInteraction.llm`): criteria graders and a chat scaffolder that answers questions; see [the model](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/basic/TextInteraction.scala), [the chat](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/gpt/LlmChatScaffolder.scala) and [renderer](../../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/interactionRenderer/basic/HtmlSimpleTextInteractionRenderer.scala) |

The text-feedback example is in the test workbook's “Text answers with hints and AI
feedback” section.

## Presentation, dependencies and registration

- Authored text and code live in [language maps](language-maps.md), styles in `homepage/css/`
  ([language maps and styles](../../README.md#language-maps-and-styles)); controls follow language signals.
- Keep native dependency readiness and typed handles in core JS's
  `it.evadid.facades`. Optional preloading must not block the initial page render.
- Register the element type in `WorkbookElementFactory.registry` and its renderer in `HtmlRenderFactory`
  (`HtmlRenderFactorySpec` checks every registered type has one), with a sample in `WorkbookElementSamples`. Add grader codecs
  to the formats that allow them in `InteractionFormat`; element-definition codecs
  read graders through the given `ReadWriter[WorkbookInteractionGrader[T, A]]` (its `registry`).
- Test shared behavior/codecs on JVM and Scala.js, and browser workflows involving
  persistence, language changes and editor lifetimes.

Related guides: [browser loading](browser-startup-loading.md),
[Eva editor architecture](eva-editor.md),
[execution clients](execution-clients.md), [workers](worker-execution-backend.md),
[cache/startup](workbook-catalog-and-language-cache.md) and
[tests](../workflow/tests.md).
