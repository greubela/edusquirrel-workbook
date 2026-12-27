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
- To do: every program is saved under `ProgrammingExerciseFormat`; `TurtleRecreateShapeInteractionFormat` and
  `ProgrammingExerciseWithLlmScaffoldingAndGrading` go, old histories are migrated by hand.
- To do: restricted language constructs (`ProgrammingPermissionsGrader`) are an optional test; the command limits
  (`CommandUsageGrader`, `TurtleCommandUsageGrader`) stay required.
- To do: `SqlCommandExercise` (design workbook only) saves under `SqlCommandExerciseFormat` and has no grader.
- To do: the plant workbook's Arduino tasks (`CodeTaskToggleInteraction`, `SketchDownloadInteraction`) stay as they are
  until Arduino C is planned as a language of `ProgrammingExercise`. Their C check runs in the editor instead of a
  grader, and the download saves an empty text as its answer.

## Text

- `TextInteraction` (with `TextCheck`) is the text interaction.
- To do: an optional LLM scaffolder on `TextInteraction`, shown as a button that opens a chat which continues; the chat
  replaces `GptInteractionElement`, `MessagingInteraction` and `TextInputWithScaffoldingAndGrading`. Its design is
  agreed in the chat first.
- `LabeledNumberInteraction` stays its own element with a +/− spinner. To do: step 1 for integers and 0.1 for decimals
  by default; map the value to an Algebrite number (only the JS facade `Algebrite.scala` exists).

## Choosing, assigning, ordering

- Choice, answer table, checkbox and slideshow interactions are each their own.
- To do: one assignment interaction for matching, Likert scale, sorting and sorting with reasons. All give each item one
  of N categories; the flow (immediate feedback, a reason per card, a scale without a solution) is configuration, with
  companion factory methods for common ones. Sorting decides correctness in its state and saves UI state (error
  count, a wrong placement's preview) in its answer; in the merged interaction a grader decides and the answer holds
  only placements.
- To do: `ReorderMapIdInteraction` (monks) and `ReorderCodeInteraction` (plants) become one reorder interaction.

## Simulations and special tools

Evacuation, blockchain/SHA-256/square-middle hashing, compression, pixels, neuron, coordinates, Unicode, mailbox and
QR code stay separate. To do: mark what is unfinished and order the demo workbook by domain (evacuation, QR code, …).
