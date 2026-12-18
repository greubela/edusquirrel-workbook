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

[WorkbookElement.scala](../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/WorkbookElement.scala)
separates display elements, structural containers and interactions.
`WorkbookInteractionElement[F <: InteractionFormat]` declares its saved format and holds no
state. Its answer and event history live in the page's `InteractionInfo`, changed through
`fullInfo.interactions`; the format supplies the state and feedback codecs. `defaultValue`
initializes the answer; it is not another live state. See [state and serialization](state-and-serialization.md).

## Renderer and editor boundary

The renderer registers with `HtmlRenderFactory`, binds the interaction's saved
state and supplies that binding to its controls, preview and optional editor.
For example, the [QR renderer](../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/interactionRenderer/qr/CreateQrCodeInteractionRenderer.scala)
shares one value between preview and fullscreen editor:

```scala
import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.editor.qr.{QrCodeEditor, QrCodeView}
import it.evadid.workbook.interactions.qr.CreateQrCodeInteraction
import it.evadid.workbook.sync.UpdateImportance

def qrControls(fullInfo: FullInfo, element: CreateQrCodeInteraction): Element = {
  val answer = fullInfo.interactions.boundVar(element, UpdateImportance.MAJOR)
  div(
    QrCodeView.preview(fullInfo, answer.signal, element.requirements),
    button("Edit", onClick --> (_ =>
      fullInfo.displayControl.setFullscreen(QrCodeEditor(fullInfo, answer, element.requirements))))
  )
}
```

Renderers, editors and UI elements receive the page's `FullInfo` as an explicit
first parameter; only the composition root (`HtmlFullWorkbookApp`, startup) holds
the page instance. An editable interaction's overview shows one card: its preview on top,
the button opening the editor below (`AtomarLineRendering.editorCard`, or `editorCardLine` for a
line holding only that card). Programming exercises share one rendering,
[`ProgrammingExerciseLine`](../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/workbookEditors/ProgrammingExerciseLine.scala):
that card with the answer's `CodeView`, then the exercise's own overview cards; the button opens Eva
beside the grading side panel with the task and the exercise's side cards. The unified `HtmlProgrammingExerciseRenderer` derives Eva's
configuration from shared rules and composes task-specific cards.

Create only the selected editor. Closing fullscreen unmounts it; native handles
and subscriptions belong to that mount. Reopening starts from the saved answer.
Fullscreen programming editors open as an `EditorWithSidePanel`: the editor beside
tabs that start with the task's `EditorGradingSideTab` and continue with the editor's
`SimpleWebEditor.sideTabs`. Every tabbed component uses
[`HtmlTabbedElement`](../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/HtmlTabbedElement.scala)
with `HtmlTabElement`s (styled by `homepage/css/generic/controls.css`), so tabs share
their look, keyboard behavior and lifetime: only the selected tab's content exists. Every
tab has a `UiIcon` (an SVG file in `resources/icons/`, drawn as a CSS mask in the text
color; logos keep their colors) and a caption; where the captions do not fit, only the selected tab
shows its caption, the others their icon. A structure editor's modes are a second tab list beside Eva's
language tabs (`EvaToolbarControls.tabs`), with its commit button at the row's right end. The editor and the
side panel touch; their tab panes fill them below the tabs, the structure editors begin right below the tabs with
their heading line (no inner card), and the side panel spaces its cards by `--space-md`. Everything that expands and collapses (cards, instructions,
feedback details, the navigation, the classes of Eva's class diagram) uses
[`Collapsible`](../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/Collapsible.scala):
a header or toggle button with the shared chevron, `aria-expanded` and a hidden body. Buttons whose content,
availability or busy state follow the answer or a request (Check, Hint, login, mailbox actions) are
[`HtmlButtonElement`](../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/HtmlButtonElement.scala)s,
driven by a signal of `ButtonState` (content, enabled, loading, visible), one DOM construction behind its factories.
While loading a button is `aria-busy`, shows its loading icon if it has one and accepts no click. The side
panel is an editor shell: in the dark editor theme `colors.css` maps the page's semantic
tokens to the editor's, so task, previews and feedback follow it. Panels and cards use
`--radius-md`, the controls inside them `--radius-sm`.
Decide explicitly which incomplete drafts are saved: QR keeps invalid text local,
answer tables save entered strings, and the programming structure editors save only
[committed drafts](code-component-editor-commits.md).

Shown content is one type, `WorkbookContent` (core `datastructures/language`): language-map text, code or images
(by id, as a map or hard-coded, or several combined), or a named `ProgramContent` (a `ProgrammingState`) or
`DrawingContent` (a `TurtleGraphic`). `ContentDisplay`, choices, matching and sorting all hold it. The client shows it
through `WorkbookContentView` (on its own: programs through the shared read-only `CodeView`, drawings through
`TurtleJsxGraphRenderer`) and, inside items that own selection and dragging, through `WorkbookContentPreview`
(inline text; programs and drawings as a bounded preview with hover zoom and an enlarge dialog). In matching,
several programs can match the same drawing and unused right-hand items act as distractors. Matching and sorting
histories store only indices, so the content they show changes no answer format.

## Grading and scaffolding

An interaction attaches independent `WorkbookInteractionGrader[T, GA]` checks and
at most one `WorkbookInteractionScaffolder[T, GA, SA]`, which reads the recorded latest
answer and gradings as `ScaffoldingEvidence`. Results belong to the exact answer assessed,
with localized feedback and optional typed additional data. Add automated
feedback only where the task has a defensible grading contract.

`WorkbookInteractionGrader.shouldRunGrader(forceGrading, importance)` runs a grader when
grading was requested (the check button) or when its `runningBehavior` (`RUN_ALWAYS`,
`RUN_ON_AT_LEAST_MINOR`, `RUN_ONLY_MANUALLY`) accepts the answer's `UpdateImportance`.
Choices, table cells, matchings and reorder tasks are graded on request; slideshow visits
automatically.

Answers hold the raw data; what happened over time is read from the history. A grader that reads it
(`readsHistory`, e.g. `AnswersInHistoryGrader`: "was there an answer that …" per condition) receives the learner's
recorded answers in its `GradingEvidence` and is graded again on every request, as its result holds only for the history it
read (`FeedbackControl`). Runs a grader judges are annotations of the answer, which it reads through
`GradingEvidence.annotations` (`AnnotationReader.annotation(format, request, force)`): a recorded one that answers the
request, else one generated now and recorded. A unit-test grader requests its test's run (`ProgramTestRunFormat`,
`AnnotationRequest.RunTest(grader.test)`) and grades its result; graders judging a static run (data tests, command
limits during execution, shape comparisons) request it as `ProgramRunFormat` (`AnnotationRequest.RunProgram`, a
`ProgramRunConfig` of entry and limits), so graders asking for the same run share one record. Graders name the annotators of what they read
(`WorkbookInteractionGrader.annotators`); an interaction holds them beside its own (`WorkbookInteractionElement.annotators`),
and grading outside a session (a review) generates them unrecorded. A slideshow's answer is the shown slide; `SlideshowGrader` checks that each slide was shown
by some answer. LLM grading and hints run only on explicit request; each LLM grader assesses
one criterion. Programming exercises share `ProgrammingHintScaffolder`. The check button is offered only while
`GradingReporter.Report.gradingRequestable`: for a changed answer without a result (failed runs may be retried).
Their `ProgrammingGraders` value holds the typed `ProgrammingTestGrader` sequence
and optional public task ID for hints. The runtime scaffolder is derived from
that value and the exercise's initial answer; it is not persisted in the
configuration. The unified model adds usage-limit checks and a permission grader after
the supplied task checks. Existing drawing and turtle-limit grader identities remain stable.
Permission diagnostics alone do not establish task completion and are excluded from LLM hint evidence.

Choice options and feedback carry `WorkbookContent` (a language-map ID, a translated map
or literal content), resolved by `HomepageSignalInfo.contentSignal` without
flattening the saved model to strings. Optional explanations say why an option is right or wrong
(`WorkbookContentChoiceInteraction.explanations`, rules in `ChoiceGrader`); several show as one
`WorkbookContent.CombinedContent`. A `TextInteraction` with a `TextCheck` is checked on request against accepted
spellings, by the rule of table cells (`AcceptedAnswers`). Without explanations or a check, definitions and grader
identities are unchanged, so saved checks of deployed workbooks stay valid. Grader codecs are registered in the
interaction's `InteractionFormat`. Feedback is recorded per answer, independently of display language;
a language change reuses it and merges feedback translations. Request rules are in
[state and serialization](state-and-serialization.md#answer-state-and-sessions).

Feedback views derive everything from the history; nothing is stored separately:

- `GradingReporter.report` derives one current-answer snapshot; the core `GradingSummary`
  and `ScaffoldingReport` own grouping, counts and status, while views own labels, icons and CSS.
  [`CheckReport`](../modules/core/shared/src/main/scala/it/evadid/workbook/reports/CheckReport.scala)
  derives the learner's checks and the `wrongParts` that renderers mark.
- `fullInfo.reporters.reportersFor(element)` returns the shared `grading` and `sync` reporters of
  one loaded workbook instance. Components consume them rather than constructing their own;
  lookups reject elements of another instance. Reporter signals observe history only while observed.
- [`FeedbackPanels`](../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/interactionInfo/FeedbackPanels.scala)
  is the one component set for both placements: below the exercise in the overview and beside the
  fullscreen editor. Hidden tests appear only as status rows; internal test programs and LLM
  instructions are never displayed.

- [`WorkbookJumpRail`](../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/WorkbookJumpRail.scala),
  fixed at the page's left edge, lists the current section's `exerciseContainers` and jumps to the first
  interaction in `Workbook.interactionsInReadingOrder` whose report is not `finished` (answered, and all authored
  tests passed), switching section if needed. Its arrow buttons, and Alt+↑/Alt+↓ outside fields, editors and dialogs,
  step to the previous or following interaction in that order; the current one is the last jump's target while the
  page stays on that jump's way, else the last whose top has passed the line below the header. Renderers mark jump
  targets with `data-element-id`.
- [`SectionSelectionLine`](../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/controlElements/SectionSelectionLine.scala),
  the header's section overview, shows each section as its number, with its title as accessible name and hover popup.
  Positions come only from `WorkbookMetadata.sectionLayout`
  ([`SectionLayout`](../modules/core/shared/src/main/scala/it/evadid/workbook/elements/structure/SectionLayout.scala)):
  `Line` (default) or `Grid` cells per section id, room for drawing section dependencies later.
  Each number is coloured like the info strips (`GradingReporter.Report.progress`), by the least
  [`InteractionProgress`](../modules/client/src/main/scala/it/evadid/homepage/control/info/interaction/InteractionProgress.scala)
  of the section's interactions: plain while one is untouched, blue once all are answered, green once all are correct.

```scala
val reporters = fullInfo.reporters.reportersFor(exercise)
val score = reporters.grading.summary.map(_.score)
val syncStatus = reporters.sync.report.map(_.status)
```

Costly drawings use [`DeferredRendering`](../modules/client/src/main/scala/it/evadid/homepage/webElements/basic/DeferredRendering.scala):
they redraw shortly after the answer changes (answers already change only after a pause in typing) and keep the
previous drawing, dimmed, meanwhile.

Every [`ElementCard`](../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/atomarLineRenderings/ElementCard.scala)
(overview lines, the editor side panel and its tabs) can be enlarged: a button shown on hover lifts the card's content
itself into a popover above the page, so boards and state stay the same and JSXGraph boards follow the new size; there
is no enlarged copy and no fullscreen editor per task type. A solved exercise (all checks pass) turns the editor's close
button green and makes the turtle drawing glow once, purely in CSS (`fullscreen.css`).
Step replays (`htmlRenderer/interactionRenderer/steps/`) keep only the selected step in
`StepNavigator` and derive everything else from the answer.

## Authoring examples

| Example | Architectural pattern |
| --- | --- |
| [QR](qr-code-interaction.md) | Shared requirements, bound preview and standalone fullscreen editor |
| [Turtle recreation](embroidery-preview-workbook.md) | `ProgrammingExercise.recreateTurtleShape` supplies a shape grader to the shared programming model and renderer; see [programming exercises](programming-exercises.md) |
| [Find the drawing statement](find-line-exercise.md) | Read-only `CodeView` with statement and Snap block picking beside a drawing; the click is the answer, graded through the shared interpreter's call origins |
| Text feedback | Inline text editor and standard hint controls; see [the model](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/gpt/TextInputWithScaffoldingAndGrading.scala) and [renderer](../modules/client/src/main/scala/it/evadid/homepage/workbook/htmlRenderer/interactionRenderer/basic/TextInputWithScaffoldingAndGradingRenderer.scala) |

The text-feedback example is in the test workbook's “Text answers with hints and AI
feedback” section.

## Presentation, dependencies and registration

- Store authored text and code in `resources/languageMaps/eva/<group>/`, declaring
  each entry's format there ([language maps](language-maps.md)); use language signals
  for controls that must update when the selected languages change.
- Put styles in dedicated `homepage/css/` files and reuse shared color/dimension
  tokens. Laminar supplies semantic classes and changing state.
- Keep native dependency readiness and typed handles in core JS's
  `it.evadid.facades`. Optional preloading must not block the initial page render.
- Register the element factory and `HtmlRenderFactory` renderer. Add grader codecs
  to the formats that allow them in `InteractionFormat`; element-definition codecs
  read graders through the given `ReadWriter[WorkbookInteractionGrader[T, A]]` (its `knownCodecs`).
- Test shared behavior/codecs on JVM and Scala.js, and browser workflows involving
  persistence, language changes and editor lifetimes.

Related guides: [browser loading](browser-startup-loading.md),
[Eva editor architecture](eva-editor-programming-state.md),
[execution clients](execution-clients.md), [workers](worker-execution-backend.md),
[cache/startup](laminar-workbook-catalog-and-cache.md) and
[tests](core-package-unit-tests.md).
