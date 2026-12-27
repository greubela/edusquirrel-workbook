# Interaction consolidation

Open work: which interactions do the same thing in two ways, which are semantically their own, and which are unfinished.
Maturity: the embroidery workbook chapters 1–4 and the monks (GdP) workbook are finished; the embroidery preview, the
design workbook, the other catalogue workbooks, embroidery "Stiche" and chapter 7 are not.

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
- To do: the plant workbook's Arduino tasks (`CodeTaskToggleInteraction`, `SketchDownloadInteraction`) stay as they are
  until Arduino C is planned as a language of `ProgrammingExercise`. Their C check runs in the editor instead of a
  grader, and the download saves an empty text as its answer.

## Text

- `TextInteraction` (with `TextCheck`) is the text interaction.
- `TextInteraction.llm` (`LlmHelp`) adds LLM help to a text answer: criteria the LLM grades (`TextInputLlmGrader`)
  and a chat with the LLM (`TextChatScaffolder`): a first hint on the answer, then an answer to each of the learner's
  questions, recorded as the task's hints. It replaces `GptInteractionElement`, `MessagingInteraction` and
  `TextInputWithScaffoldingAndGrading`.
- `TextInteraction.hintCards` and `WorkbookContentChoiceInteraction.hintCards` are the author's hint cards
  (`HintCardScaffolder`): each request shows the next card, listed under the earlier ones.
- To do: show the chat in the page (a button that opens the continuing chat). Until then the page shows the first
  hint as other hints; the display is planned separately.
- `LabeledNumberInteraction` stays its own element with a +/− spinner. To do: step 1 for integers and 0.1 for decimals
  by default; map the value to an Algebrite number (only the JS facade `Algebrite.scala` exists).

## Choosing, assigning, ordering

- Choice, answer table, checkbox and slideshow interactions are each their own.
- `AssignmentInteraction` is the one assignment interaction: matching, Likert scale, sorting and sorting with reasons
  each give an item one of N categories. The flow (immediate feedback, a reason per card, a scale without a solution)
  and the layout (lines or a board) are configuration, with companion factory methods for common ones
  (`matching`, `likert`, `sortingImmediateFeedback`, `sortingWithReason`). The grader decides; the answer holds only
  placements and reasons.
- `ReorderInteraction` is the one reorder interaction; its items are workbook content, code lines in the language map
  (`ReorderInteraction.codeLines`, `texts`).
- To do: the evacuation floor editor still drags with HTML5 drag and drop instead of pointer events (`PointerDrag`).

## Simulations and special tools

Evacuation, blockchain/SHA-256/square-middle hashing, compression, pixels, neuron, coordinates, Unicode, mailbox and
QR code stay separate. To do: mark what is unfinished and order the demo workbook by domain (evacuation, QR code, …).
