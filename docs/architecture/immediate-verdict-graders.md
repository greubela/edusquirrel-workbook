# Immediate verdicts as graders

Interactions that judge an answer at once (hash puzzles, pixel images) report their verdict through a grader like every
other task, so it reaches a `GradingResult` and with it `GradingReporter`, the jump bar, section colours, the score and
the submission review. A renderer never decides correctness itself.

| Interaction | Graded tasks (grader) | Ungraded tasks |
| --- | --- | --- |
| `Sha256Interaction` | `FindSha256Prefix(n)`: the first input's hash starts with `n` zeros (`Sha256PrefixGrader`) | `CompareSha256` |
| `SquareMiddleHashInteraction` | `FindHashCollision` (`HashCollisionGrader`), `FindHashPreimage(target)` (`HashPreimageGrader`) | `ExploreSquareMiddleHash` |
| `BinaryPixelInteraction` | with `expected`: image equals target (`PixelTargetGrader`) | without `expected` |

1. **One grader per graded task, derived from the element** (like `FindLineProgrammingExercise.gradingElements`), not
   configured or persisted in the element definition. Ungraded tasks have no grader and stay outside score and jump bar.
2. **The rule lives in the grader**, which holds the check (as `FindLineGrader.isCorrect`); the shared trait
   [`ImmediateVerdictGrader`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/grading/ImmediateVerdictGrader.scala)
   turns it into a result. The graders are in `blockchain/HashGraders.scala` and `pixel/PixelTargetGrader.scala`. What
   renderers show besides the verdict (computed hashes, invalid input, differing bits, matching pixel count, probe
   outputs) stays model logic.
3. **Graders run on every change** (`RUN_ON_AT_LEAST_MINOR`; the editors write `MAJOR` updates), so the learner keeps
   the immediate verdict. The check button stays disabled, because every changed answer gets a result at once.
4. **Only the shared feedback panel shows the verdict.** It appears as soon as an interaction has graders; its details
   open when a new verdict arrives (`FeedbackPanels.collapsedOverview`), while verdicts recorded before the page showed
   the panel leave them closed. Renderers show only what is not a verdict: "invalid input" and "exploration saved" for
   the hash tasks, the pixel progress line.
5. Graders are `REQUIRED_TEST`, `TestEntity`, with persisted names equal to the class names, registered in
   `WorkbookInteractionGrader.knownCodecs` and `PersistedNamesSpec`. Their descriptions in `InteractionFeedbackView`
   come from the interactions' own language maps (`blockchainWorkbook`, `digitalWorkbooks`).
6. Grading results are persisted with the answer history.
