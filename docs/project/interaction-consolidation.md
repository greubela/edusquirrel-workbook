# Interaction consolidation

Open work: which interactions do the same thing in two ways, which are semantically their own, and which are unfinished.
Maturity: the embroidery workbook chapters 1–4 and the monks (GdP) workbook are finished; embroidery chapters 5–7 with
the stitching chapter, the design workbook and the other catalogue workbooks are not.

## Programming (the answer is a program)

- `ProgrammingExercise` is the one programming interaction: recreate a shape, unit tests, read-only projects, sorting
  (`ProgrammingExercise.sortList`, a sorting-method grader and the list shown step by step) and free drawing
  (`ProgrammingExercise.freeDrawing`, green once the turtle draws anything).
- `FindLineProgrammingExercise` stays its own: the answer is a line in a program, not a program.
- Editor configuration: the task holds what it allows (`ProgrammingEditorConfig`), the user what they prefer
  (`FractionalCodeEditorConfig`, programming and display language); Eva's configuration is built from the task in one
  place (`EvaEditorConfig.forExercise`).
- Every program is saved under `ProgrammingExerciseFormat`; the names the GdP deployment wrote for programs are read as
  it. Restricted language constructs (`ProgrammingPermissionsGrader`) are an optional test; the command limits
  (`CommandUsageGrader`, `TurtleCommandUsageGrader`) stay required.
- To do: `SqlCommandExercise` (design workbook only) saves under `SqlCommandExerciseFormat` and has no grader.
- The plant workbook's Arduino tasks are `ProgrammingExerciseStage`s of one Arduino C exercise; its downloads are
  `SketchDownload` display elements and save no answer.

## Text

- `TextInteraction` (with `TextCheck` of spellings) is the text interaction; `NumberInteraction` is the number
  interaction (see below).
- `TextInteraction.llm` (`LlmHelp`) adds LLM help to a text answer: criteria the LLM grades (`TextInputLlmGrader`)
  and a chat with the LLM (`LlmChatScaffolder`): a hint on the current answer or an answer to the learner's question,
  recorded as the task's hints. It replaces `GptInteractionElement`, `MessagingInteraction` and
  `TextInputWithScaffoldingAndGrading`.
- `TextInteraction.hintCards` and `WorkbookContentChoiceInteraction.hintCards` are the author's hint cards
  (`HintCardScaffolder`): each request shows the next card, listed under the earlier ones.
- "KI fragen" in the hint row opens the task's chat (`TaskChatDialog`): the chat derived from the history (`TaskChat`),
  a question or a hint on the current answer below; requests wait in the dialog for their turn. For confirmed
  teachers (`HomepageSignalInfo.verifiedTeacher`) it adds the switch "Alle Nachrichten", which shows the entries only the LLM
  reads (instruction, notes, examples, starting program, sample solution) dashed. The hint row shows the latest reply.
- `NumberInteraction` is the one number interaction: the text the learner wrote, an optional label before the field,
  a mode (`NumberMode`: whole numbers, without their decimals (`2.9` reads as 2, `-4.1` as -4), stepped by 1 from the value read; decimals stepped by 0.1), an optional `TextCheck`
  of numbers and hint cards. A number in a `TextInteraction` is not allowed.
- Every number is read by `ReadNumber.parse` (core, `workbook/abstractions/grading`), for number fields and table cells
  alike: an optional mark (`ca.`, `~`, `>=`, `mindestens`, … in any letter case; `NumberBound`), an expression of
  literals, `+ - * / ^`, brackets, `pi`, `e` and functions (`3sin(2)+4`; implicit multiplication only before a
  bracket, constant or function), and an optional unit after it (`NumberUnit`: a known unit by symbol or name in
  de/en/dk/fr, else the learner's words, compared ignoring letter case). Whatever fits none of it is ignored; the field
  marks it red, and shows the reading below (`NumberReading`). The grader decides whether a bound is fine
  (`AcceptedAnswer.Number.bound`).
- The field with its marks, reading and spinner is `NumberField`, also for the network trainer's weights.
- The spinner (`NumberSpinner`, also in the evacuation simulators) steps the number (`NumberMode.stepped`): a whole
  one from the value read, a decimal one as Algebrite simplifies it with the step (exact fractions so that 0.2 + 0.1 is
  0.3); it keeps the mark and the unit.
- Reading, checking and stepping calculate with Algebrite in the browser (`SymbolicMath`), so `sqrt(3)^2` is exactly 3
  in all of them. `ReadNumber`'s own floating point calculation covers what has no exact value (`sin(2)`), the time
  until Algebrite has loaded, and the JVM; it is rounded to 15 digits, so that `sqrt(3)^2` is 3 there too.

## Choosing, assigning, ordering

- Choice, answer table, checkbox and slideshow interactions are each their own.
- `AssignmentInteraction` is the one assignment interaction: matching, Likert scale, sorting and sorting with reasons
  each give an item one of N categories. The flow (immediate feedback or a check on request, a reason per card, a scale
  without a solution) and the layout (lines or a board) are configuration, with companion factory methods for common
  ones (`matching`, `likert`, `sortingImmediateFeedback`, `sortingWithReason`). The grader decides, and shows the
  items' optional explanations once all are correct, as a choice does; the answer holds only placements and reasons.
- To do: an assignment of an item to several categories (n:m, e.g. a search query that reveals interests and place of
  residence); the answer holds one category per item.
- `ReorderInteraction` is the one reorder interaction; its items are workbook content, code lines in the language map
  (`ReorderInteraction.codeLines`, `texts`).

## Simulations and special tools

Evacuation, blockchain/SHA-256/square-middle hashing, compression, pixels, neuron, coordinates, Unicode, mailbox and
QR code stay separate. To do: mark what is unfinished and order the demo workbook by domain (evacuation, QR code, …).

## Answer views

Renderers build an interaction's view on an `AnswerBinding` (`AnswerView.Factory`, see the
[renderer boundary](../architecture/workbook-interaction-architecture.md#renderer-and-editor-boundary)), so the class
overview and the submission review show other people's answers as the workbook does. Documented exceptions, still
`LineBasedRenderingFactory`, whose answers show there as text:

- To do: `ProgrammingExercise` and `ProgrammingExerciseStage`: the page's Eva writes partial answers into the page's
  answers; the overview previews programs through `AnswerPreview` with a detached Eva instead.
- To do: `FindLineProgrammingExercise`: its line and fullscreen editor bind the page's answer and grading. As an
  `AnswerView.Card` it would need the task's cards (the drawing) in the line and the side panel, the check in the task's
  tab and a program card cut to the preview height; programming exercises need the same, so both move together.
