# Immediate verdicts as graders

Status: **approved and implemented.** Decisions are marked **(D?)** and listed at the end.

Finding R2 of the architecture review: three interactions judge answers outside the grading infrastructure. Their
renderers call the model's `isCorrect` and show the verdict as text, so the verdict reaches no `GradingResult`. The tasks
are therefore missing from `GradingReporter`, the jump bar, section colours, the score and the submission review.

## Today

| Interaction | Graded tasks | Ungraded tasks | Verdict shown by |
| --- | --- | --- | --- |
| `Sha256Interaction` | `FindSha256Prefix(n)`: the first input's hash starts with `n` zeros | `CompareSha256` | `Sha256Renderer:50` ("correct" / "try again") |
| `SquareMiddleHashInteraction` | `FindHashCollision`, `FindHashPreimage(target)` | `ExploreSquareMiddleHash` | `SquareMiddleHashRenderer:59` |
| `BinaryPixelInteraction` | with `expected`: image equals target | without `expected` | not shown; only "n of m pixels match" (`matchingPixels`) |

All three formats are `Typed[…, Unit, Unit]` without graders; `gradingElements` is empty.

## Design

1. **One grader per graded task, derived from the element** (like `FindLineProgrammingExercise.gradingElements`), not
   configured or persisted in the element definition:
   - `Sha256PrefixGrader(zeros)` for `FindSha256Prefix`,
   - `HashCollisionGrader()` for `FindHashCollision`, `HashPreimageGrader(target)` for `FindHashPreimage`,
   - `PixelTargetGrader(expected)` when `expected` is set.

   Ungraded tasks keep no grader and stay outside score and jump bar, as today.
2. **The rule lives in the grader.** The models' `isCorrect` is removed; the grader holds the check (as
   `FindLineGrader.isCorrect`). The shared trait
   [`ImmediateVerdictGrader`](../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/grading/ImmediateVerdictGrader.scala)
   turns it into a result; the graders are in `blockchain/HashGraders.scala` and `pixel/PixelTargetGrader.scala`.
   What renderers still show besides the verdict (computed hashes, invalid input, differing bits, matching pixel
   count, probe outputs) stays model logic.
3. **Running (D1):** graders run on every change (`RUN_ON_AT_LEAST_MINOR`; the editors write `MAJOR` updates), so the
   learner keeps the immediate verdict. The check button stays disabled, because every changed answer gets a result
   at once.
4. **Display (D2, D3):** the verdict is shown only by the shared feedback panel below the interaction, which appears as
   soon as an interaction has graders. Its details open when a new verdict arrives, so the learner sees it without a
   click (`FeedbackPanels.collapsedOverview`); verdicts recorded before the page showed the panel leave them closed.
   The renderers drop their own "correct" / "try again" branch and keep only what is not a verdict: "invalid input"
   and "exploration saved" for the hash tasks, the pixel progress line.
5. Graders are `REQUIRED_TEST`, `TestEntity`, with persisted names equal to the class names, registered in
   `WorkbookInteractionGrader.knownCodecs` and `PersistedNamesSpec`. Their descriptions in `InteractionFeedbackView`
   use new texts in the interactions' own language maps (`blockchainWorkbook`, `digitalWorkbooks`), e.g. "The hash
   starts with {zeros} zero(s)", "Two different numbers with the same hash", "A number with the hash {target}",
   "The image matches the target".
6. Grading results are persisted with the answer history. There is no legacy data, so no migration is needed.

Coordination: finding D2 ("one report per interaction") changes how `GradingReporter`, review and server build their
reports. This design only adds graders, which every report already reads, so it is independent of that work.

## Decisions

- **D1** Graders run on every change, keeping the immediate verdict, not only on request (agreed).
- **D2** The verdict is shown only in the shared feedback panel; the renderers' own verdict texts are removed.
- **D3** The panel's details open on their own when a new verdict arrives, for every graded interaction (agreed).
