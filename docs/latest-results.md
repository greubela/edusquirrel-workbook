# Latest results and diagnostics while typing

Status: **design**, not implemented yet.

While a student types, most intermediate program texts cannot be read, run or drawn. Views that show a result of the
program (console run, debugger steps, turtle preview, analysis notes) therefore show **the latest result of an earlier
state, marked as outdated with the reason**, instead of blanking or flashing an error. One abstraction decides this
for all of them; problems in the text itself are one list of diagnostics with two severities.

## Decisions

1. **One rule for "latest result".** `LatestResult` is computed in one place for analyses and annotations alike; no
   view keeps its own last value (today: `ProgramAnalyzer.latest`, the drawing kept in `CompareShapePreview`, the
   debugger's and console's own matching against `AnnotationState`).
2. **Results belong to states.** A result always names the state it was computed for (`StateReference`). Whether it
   is current is derived by comparing that state with the editor's current one, never stored.
3. **Outdated, not wrong.** A result of an earlier state stays visible, dimmed, with the reason why it is not current.
   Only when there was never a result does a view show its empty state.
4. **Errors are diagnostics, not results.** Why the current text cannot run is shown at its place in the code, not
   by replacing the result view.
5. **Core first.** The selection lives in shared core (history + current state → `LatestResult`); `InteractionSignals`
   and `ProgramAnalyzer` only adapt it to signals. The choice of the latest annotation stays in `InteractionHistory`.

## Model

```scala
final case class LatestResult[+A](value: A, from: StateReference, freshness: Freshness, shift: Option[LineShift])

enum Freshness {
  case Current                    // computed for the current state
  case Pending                    // the current state's result is being computed; value is the previous one
  case Outdated(reason: Reason)   // the current state yields none; value is from an earlier state
}
```

- `Reason` is a structured value (unreadable at line n, unsupported construct, run stopped/failed, editor has
  uncommitted drafts), rendered through the language maps; views never parse texts.
- `shift` maps lines of the result's state into the current text (from `UncommittedChanges.spans`), so line-bound
  values (debugger position, run flags, notes) stay on the right line or are hidden where their code was removed.
- `Signal[Option[LatestResult[A]]]`: `None` only before the first result.

Sources:

| Source | Entry point | Previous value from |
| --- | --- | --- |
| Annotation (run, steps, Pyodide trace) | `InteractionHistory.latestCompleted(format, request)`, `InteractionSignals.latestAnnotation` | the latest completed record of any earlier answer |
| Static analysis (turtle preview, warnings, mains) | `ProgramAnalyzer.latestOf` | the last ready analysis |

What an interaction reports as answered, graded and finished is not a `LatestResult`: `InteractionReport` always
reports the latest answer the learner gave (`InteractionHistory.latestGiven`), never an earlier one.

A stopped or failed annotation of the current state is `Outdated(run stopped/failed)` over the last completed one;
the run's own error stays visible in the console as today.

## Diagnostics

One list per editor (replacing the merge of `CodeComponentAnalysis.warnings` and `UncommittedMarks.unreadable`):

| Severity | Meaning | Look |
| --- | --- | --- |
| **Error** | prevents or aborts running: unreadable or unsupported code, unknown dependency, a runtime error of the last run | error symbol in the gutter, underline; listed as the `Outdated` reason |
| **Warning** | runs, but matters for understanding the behaviour or the next change, e.g. `i++` written as `i = i + 1`, `Integer.MIN_VALUE / -1` behaving as in Python | quiet marker; may be **silent** (only on hover or in the problems list) |

A diagnostic carries its severity, region, a structured message and whether it is silent. Its severity is decided
where it arises (parser, converter, run), not by the view.

## UX

- While typing: the result views keep the last result, dimmed with a small "outdated: …" line naming the first
  error's line. The error itself appears at its place in the code after a short pause (no red while a token is
  still being typed).
- When the text becomes readable again, the views switch to `Pending` and then `Current` without flicker.
- Run and green flags keep following `ProgramRunState`; its `Blocked` reason is the same first error.

## Plan

1. `LatestResult`, `Freshness`, `Reason` in core; `InteractionHistory.latestCompleted`; `ProgramAnalyzer.latestOf`
   replaces `ProgramAnalyzer.latest`.
2. Turtle preview and console run read `LatestResult` (dimmed outdated view).
3. Debugger reads it, with `LineShift` for its positions.
4. One diagnostics list with severities; silent warnings.
