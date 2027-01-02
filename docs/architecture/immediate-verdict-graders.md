# Immediate verdicts as graders

Interactions that judge an answer at once (hash puzzles, pixel images, trained networks) report their verdict through a grader like every
other task, so it reaches a `GradingResult` and with it `GradingReporter`, the jump bar, section colours, the score and
the submission review. A renderer never decides correctness itself.

| Interaction | Graded tasks (grader) | Ungraded tasks |
| --- | --- | --- |
| `Sha256Interaction` | `FindSha256Prefix(n)`: the first input's hash starts with `n` zeros (`Sha256PrefixGrader`) | `CompareSha256` |
| `SquareMiddleHashInteraction` | `FindHashCollision` (`HashCollisionGrader`), `FindHashPreimage(target)` (`HashPreimageGrader`) | none |
| `BlockchainInteraction` | `MineChain(n)`: the first `n` blocks hold data and every block is valid (`MinedChainGrader`) | `ExploreChain` |
| `BinaryPixelInteraction` | with `expected`: image equals target (`PixelTargetGrader`) | without `expected` |
| `PixelGuessingInteraction` | every round names its picture (`PixelGuessingGrader`) | none |
| `NetworkTrainingInteraction` | with `minimumPercent`: the network classifies that percentage of its data set's test images correctly (`NetworkAccuracyGrader`) | without `minimumPercent` |

1. **One grader per graded task, derived from the element** (like `FindLineProgrammingExercise.gradingElements`), not
   configured or persisted in the element definition. Ungraded tasks have no grader and stay outside score and jump bar.
2. **The rule lives in the grader**, which holds the check (as `FindLineGrader.isCorrect`); the shared trait
   [`ImmediateVerdictGrader`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/grading/ImmediateVerdictGrader.scala)
   turns it into a result. The graders are in `blockchain/HashGraders.scala` and `pixel/PixelTargetGrader.scala`. What
   renderers show besides the verdict (computed hashes, invalid input, matching pixel count, probe
   outputs) stays model logic.
3. **Graders run on every change** (`RUN_ON_AT_LEAST_MINOR`; the editors write `MAJOR` updates), so the learner keeps
   the immediate verdict. The check button stays disabled, because every changed answer gets a result at once.
4. **Only the shared feedback shows the verdict:** the rail's colour and its Test row, which an interaction with
   graders has. Renderers show only what is not a verdict: "invalid input" and "exploration saved" for
   the hash tasks, the pixel progress line.
5. Graders are `REQUIRED_TEST`, `TestEntity`, with persisted names equal to the class names, registered in
   `WorkbookInteractionGrader.registry` and `PersistedNamesSpec`. Their descriptions in `InteractionFeedbackView`
   come from the interactions' own language maps (`blockchainWorkbook`, `digitalWorkbooks`).
6. Grading results are persisted with the answer history.

## Reached once: graders that read the history

A goal the learner has to reach once while experimenting (the compression challenges, every slide of a slideshow)
is an [`AnswersInHistoryGrader`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/grading/AnswersInHistoryGrader.scala),
not an immediate verdict: each condition is met when the graded answer or a recorded one satisfies it, so the answer
holds only raw data and "reached once" needs no field of its own.

**Open design question: distinct states.** A task like "find three different states such that …" needs each condition
met by a *different* recorded answer. `AnswersInHistoryGrader` lets one answer meet several conditions, so it covers
such a task only partly. Supporting it would take an option in the trait that assigns every condition its own answer
(a small matching search, in one place, without a new type); it is left out until a task needs it.
