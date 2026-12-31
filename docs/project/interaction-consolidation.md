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

- `TextInteraction` (with `TextCheck`) is the text interaction.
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
- `LabeledNumberInteraction` stays its own element with a +/− spinner. To do: step 1 for integers and 0.1 for decimals
  by default; map the value to an Algebrite number (only the JS facade `Algebrite.scala` exists).

## Choosing, assigning, ordering

- Choice, answer table, checkbox and slideshow interactions are each their own.
- `AssignmentInteraction` is the one assignment interaction: matching, Likert scale, sorting and sorting with reasons
  each give an item one of N categories. The flow (immediate feedback or a check on request, a reason per card, a scale
  without a solution) and the layout (lines or a board) are configuration, with companion factory methods for common
  ones (`matching`, `likert`, `sortingImmediateFeedback`, `sortingWithReason`). The grader decides, and shows the
  items' optional explanations once all are correct, as a choice does; the answer holds only placements and reasons.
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
