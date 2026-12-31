# Latest results and diagnostics while typing

Status: **design**; steps 1 and 2 of the [plan](#plan) and the move of the remaining views in step 3 are implemented;
the debugger (step 3) and step 4 are open.

While a student types, most intermediate program texts cannot be read, run or drawn. Views that show a result of the
program (console run, debugger steps, turtle preview, analysis notes) therefore show **the latest result of an earlier
state, marked as outdated with the reason**, instead of blanking or flashing an error. One abstraction decides this
for all of them; problems in the text itself are one list of diagnostics with two severities.

## Decisions

1. **One rule for "latest result".** `LatestResult` is computed in one place for analyses and annotations alike; no
   view keeps its own last value: the code analysis (`CodeComponentAnalysis`), the conversion notes
   (`EvaConversionController.analysed`), the turtle, sort and robot step panels and the data previews
   (`PreviewRuns.latest`) all select through it (`LoadableSignals.latest`, `latestResultOf`). A failing analysis keeps
   the previous result, outdated, like any other state without its own result.
2. **Results belong to states.** A result always names the state it was computed for (`StateReference` for
   annotations, the `ProgrammingState` for analyses). Whether it
   is current is derived by comparing that state with the editor's current one, never stored.
3. **Outdated, not wrong.** A result of an earlier state stays visible, dimmed, with the reason why it is not current.
   When no state had a result yet, a view shows no result but still the reason ("No result yet: …"), so a preview
   never hangs without explanation.
4. **Errors are diagnostics, not results.** Why the current text cannot run is shown at its place in the code, not
   by replacing the result view.
5. **Core first.** The selection lives in shared core (`LatestResult.after`); `InteractionSignals`, `LoadableSignals`
   and `ProgramAnalyzer` only adapt it to signals. The earlier annotation is chosen by `FeedbackRecord.latestCompleted`,
   from the history (`InteractionHistory.latestCompleted`) or, for formats it does not record (program runs), from the
   session (`FeedbackControl.latestAnnotation`).
6. **Reasons are `MessageText`.** A reason is a language-map entry with its arguments, as every text core names; no
   separate reason type. A run's reason too (`ExecutionOutcome.Unrunnable`, `TimedOut`,
   `ProgramExecutionRecord.failure`), so the console and the previews show it in the page's language; what is still
   English is listed in [code cleanup candidates](code-cleanup/candidates.md).

## Model

```scala
final case class LatestResult[S, +A](value: Option[A], from: S, freshness: Freshness)   // core datastructures/state

enum Freshness {
  case Current                         // computed for the current state
  case Pending                         // the current state's result is being computed; value, if any, is the previous one
  case Outdated(reason: MessageText)   // the current state yields none; value, if any, is from an earlier state
}
```

- `LatestResult.after(previous, state, own)` is the one rule: `own` is the current state's status
  (`Loadable[Either[MessageText, A]]`); a value of its own is current, otherwise `previous`'s value stays, pending or
  outdated; without one, `value` is empty and `from` is the current state.
- An annotation's own status (`FeedbackControl.ownResult`): a value where one arrived, also the parts of a running,
  stopped or failed run, so the console stays live; pending while requested; outdated when not run since the answer
  changed or ended without a value.
- Analyses and preview runs are a `Signal[LatestResult[S, A]]`. An annotation's is an `Option`
  (`FeedbackControl.latestAnnotation`): `None` while no answer has a value, as the console then shows the answer's own
  annotation.
- Views show freshness through `LatestResultStatus`: one status line ("Updating …", "Outdated: reason", "No result
  yet: reason") above the result, which is dimmed while outdated.
- Open (step 3): `shift: Option[LineShift]`, mapping lines of the result's state into the current text (from
  `UncommittedChanges.spans`), so line-bound values (debugger position, run flags, notes) stay on the right line or are
  hidden where their code was removed.

Sources:

| Source | Entry point | Previous value from |
| --- | --- | --- |
| Annotation (run, steps, Pyodide trace) | `FeedbackControl.latestAnnotation`, `InteractionSignals.latestAnnotation` | the latest completed record of any answer |
| Static analysis (turtle preview) | `ProgramAnalyzer.latestOf`, `LoadableSignals.latestResultOf` | the last ready analysis |

What an interaction reports as answered, graded and finished is not a `LatestResult`: `InteractionReport` always
reports the latest answer the learner gave (`InteractionHistory.latestGiven`), never an earlier one.

A stopped or failed annotation of the current state without any value is outdated over the last completed one; the
console's status line names the failure.

## Open questions

- **Runs after a reload.** Program runs live in the session only (`ProgramRunFormat.persisted = false`), so the console
  shows no earlier run after a reload. Recording them would need a sync scope per annotation format beside the
  answers' importance, and a cleanup for the run recorded after every change; worth it only once the console is missed
  after a reload.

## Diagnostics

One list per editor (replacing the merge of `CodeComponentAnalysis.warnings` and `UncommittedMarks.unreadable`):

| Severity | Meaning | Look |
| --- | --- | --- |
| **Error** | prevents or aborts running: unreadable or unsupported code, unknown dependency, a runtime error of the last run | error symbol in the gutter, underline; listed as the `Outdated` reason |
| **Warning** | runs, but matters for understanding the behaviour or the next change, e.g. `i++` written as `i = i + 1`, `Integer.MIN_VALUE / -1` behaving as in Python | quiet marker; may be **silent** (only on hover or in the problems list) |

A diagnostic carries its severity, region, a structured message and whether it is silent. Its severity is decided
where it arises (parser, converter, run), not by the view.

## UX

- While typing: the result views keep the last result, dimmed with a small "outdated: …" line (open: naming the first
  error's line, step 4; today the reason the analysis or run gives). The error itself appears at its place in the code after a short pause (no red while a token is
  still being typed).
- When the text becomes readable again, the views switch to `Pending` and then `Current` without flicker.
- Run and green flags keep following `ProgramRunState`; its `Blocked` reason is the same first error.

## Plan

1. Implemented: `LatestResult`, `Freshness` in core; `FeedbackControl.latestAnnotation`; `ProgramAnalyzer.latestOf`.
2. Implemented: turtle shape preview and console read `LatestResult` (`LatestResultStatus`).
3. Debugger reads it, with `LineShift` for its positions (open). Implemented: `lastReady` and `DeferredRendering` are
   gone; their views read `LatestResult` and show `LatestResultStatus`.
4. One diagnostics list with severities; silent warnings.
