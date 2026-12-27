# One lifecycle for feedback on an answer

Status: **design**, open for approval. Nothing here is implemented.

Grading, hints (scaffolding) and annotations (program runs, unit-test runs, flow simulations) are feedback on one
answer. They share one lifecycle: requested, running, ended with a result or a failure, recorded in the history,
generated again on a forced request. Each has its own status type, error case, retry rule, record, merge and request
path. This design gives them one model; each kind adds only its value type and its producer.

## Current state

| | Grading | Hint | Annotation |
| --- | --- | --- | --- |
| Value / record | `GradingResult` / `GradingRecord` | `ScaffoldingResult` / `ScaffoldingRecord` | value `A` / `AnnotationRecord` |
| Not requested | `GradingStatus.NotRequested` | `None` | `None` |
| Requested elsewhere | `NotFinished` | `ScaffoldingRequestedButNotFinished()` | `AnnotationState.Requested` |
| Running here | same as requested | same as requested | `AnnotationState.Running(partial)` |
| Failure | `TestError(message)` | `ScaffoldingError(message)` | `AnnotationStatus.Failed(message)` |
| Stopped | none | none | `AnnotationStatus.Stopped` |
| Retry when forced | `shouldRetryExecution` | `isError` (`retryErrors` flag) | `shouldRetry` |
| Merge of two records | `GradingResult.merged` (status priority) | `ScaffoldingResult.merged` | `sameRequest`, `recency` |
| Superseded failures cleaned | no | no | yes (`cleanedHistory`) |
| Request path in `FeedbackControl` | `grading` | `hint`, `requestHint` | `annotation`, `annotate` (stop, parts, `maxConcurrentRuns`) |
| History projection | `gradingForState`, `completedGradings` | `scaffoldingForState`, `completedScaffolding` | `annotationForState`, `completedAnnotation` |
| View status | `GradingSummary.Group` | `ScaffoldingReport.Status` | matched directly in `ProgrammingExecutionPanel`, `ProgramDebugger`, `EvacuationFlowPlayer` |

Further points:

- `GradingStatus` mixes the verdict (`Correct`, `PartiallyCorrect`, `Incorrect`) with lifecycle states
  (`NotRequested`, `NotFinished`, `TestError`); every grader and view (about 80 files) matches both together.
- Annotation records are typed existentially; `InteractionHistory` and `FeedbackControl` cast nine times
  (`asInstanceOf`).
- Program execution ([execution interface](../../architecture/program-execution-interface.md)) already separates the
  two levels this design needs: `ExecutionOutcome` (completed, program error, limit, time-out, cancelled) is part of a
  run's value, and only a failure of the execution itself fails the annotation. This design adopts that split for all
  kinds.

## Model

All types live in core, `workbook/abstractions/feedback/`.

```scala
/** How generating one feedback ended. A result of the answer, also a negative one, is `Completed`; `Failed` and
  * `Stopped` mean the producer gave no result, so a forced request generates it again.
  */
enum FeedbackOutcome[+V] {
  case Completed(value: V)
  /** `reason` is technical (an exception's message); views show a translated label and the reason as detail. */
  case Failed(reason: String, partial: Option[V])
  case Stopped(partial: Option[V])

  def shouldRetry: Boolean = !this.isInstanceOf[Completed[?]]
}

/** One recorded feedback: who produced it, for which answer, how it ended, when. */
final case class FeedbackRecord[K, V](source: K, state: StateReference, outcome: FeedbackOutcome[V], time: Instant)

/** What is known about one feedback of one answer, in this session. */
enum FeedbackState[+V] {
  case NotRequested
  /** Recorded as requested without a result here: it runs in another session, or its session ended first. */
  case Requested(since: Instant)
  /** Running in this session; `partial` holds the parts that arrived so far (only producers that stream send parts). */
  case Running(partial: Option[V], since: Instant)
  case Ended(outcome: FeedbackOutcome[V], at: Instant)
}
```

The three kinds differ only in source and value:

| Kind | Source `K` | Value `V` |
| --- | --- | --- |
| Grading | `GraderReference` | `Assessment[GA](verdict: Verdict, feedback: Option[WorkbookContent], data: Option[GA])`, `Verdict = Correct \| PartiallyCorrect \| Incorrect` |
| Hint | `FeedbackEntity` | `Hint[SA](text: LanguageMap[HumanLanguage], data: Option[SA])` |
| Annotation | `AnnotationFormat[S, A]` (+ request, `AnnotationFormat.answers`) | `A` (e.g. `ProgramRunRecord` with its `ExecutionOutcome`) |

A `FeedbackKind[K, V]` object per kind holds what differs: the value codec, which records answer a request (only
annotations have requests; the others answer every request) and how a newer value takes missing translations from an
older one (`Assessment.feedback`, `Hint.text`; annotations take none).

## Rules

Each rule is implemented once, in `FeedbackRecord` / `FeedbackKind`, and used by all kinds:

1. **Retry.** A request reuses a completed record of its answer and source. A forced request generates again whatever
   has no completed record (`FeedbackOutcome.shouldRetry`). Graders that read the history (`readsHistory`) still grade
   on every request that runs them, as today.
2. **Merge.** Of two records for the same answer, source (and request): a completed one beats a failed or stopped one;
   otherwise the later one wins, a completed one winning a tie. The winner takes missing translations from the other
   (`FeedbackKind`).
3. **Cleanup.** `cleanedHistory` drops failed and stopped records that a completed one of the same answer, source and
   request supersedes, for all kinds.
4. **Projection.** One history function gives the `FeedbackState` of one answer, source and request, and one gives
   the completed record. They replace the six functions in the table. The records are held in one map whose lookup by
   a `FeedbackKind` is typed; its single cast sits there, with the reason.
5. **One request path.** `FeedbackControl` runs every kind the same way: join a running request, reuse a completed
   record, record the request, buffer parts (`StreamedResults`), record the end, stop on request, respect a producer's
   `maxConcurrentRuns`. Graders, scaffolders and annotators keep their own interfaces (their evidence differs) and are
   adapted to one internal run (`result: Future[V]`, `cancel`, parts). A grader reports a failure by failing its
   future, no longer by returning `TestError`.
6. **Views read `FeedbackState`.** `GradingSummary` and `ScaffoldingReport` derive their groups from it;
   `ProgrammingExecutionPanel`, `ProgramDebugger` and `EvacuationFlowPlayer` read `FeedbackState` instead of
   `AnnotationState`. Labels, icons and CSS stay in the client (`FeedbackPresentation`).

## Saved format

The saved events and records keep their exact JSON (`GradingStartedEvent`, `GradingCompletedEvent` with
`gradingStatus`, `ScaffoldingStartedEvent`, `ScaffoldingCompletedEvent` with `scaffoldingStatus`,
`AnnotationRequestedEvent`, `AnnotationGeneratedEvent` with `status`, and `SavedReview`). Each kind's codec maps its
current saved form to `FeedbackRecord`; nothing else reads the saved shape. This is the current format, not a legacy
reader: `PersistedHistorySnapshotSpec` and `PersistedRecordSnapshotSpec` stay unchanged. A stopped grading or hint is
not recorded (as today), because their saved form has no such case.

Reason: a changed schema would drop every recorded verdict, hint and run of existing histories ("no legacy data"),
including the progress shown to learners and teachers, and LLM hints cannot be regenerated identically. Histories
written by the DEPLOYED_FOR_GDP_DO_NOT_CHANGE version keep using today's event shapes, so they would lose their
feedback as well.

## Decisions

- **D1 Saved format.** (a) Keep the saved JSON, map it in the codecs (recommended, above). (b) One pair of new events
  (`FeedbackRequestedEvent`, `FeedbackEndedEvent`) and drop existing feedback records. (c) New events plus a deliberate
  migration of stored records on the server, and readers in `GdpDeployedData`.
- **D2 Verdict apart from lifecycle.** (a) `GradingStatus` splits into `Verdict` (part of `Assessment`) and the
  shared lifecycle (recommended). (b) `GradingStatus` stays as the grading value with its lifecycle cases; only hints
  and annotations move to the model.
- **D3 One request path.** (a) Running, stop, parts and the concurrency limit become part of the shared path; only
  annotators send parts for now, streamed LLM hints could follow without new structure (recommended). (b) Only
  statuses, records and rules are shared; the three request paths in `FeedbackControl` stay.
- **D4 Failure reason.** (a) A technical `String` under a translated label, as today (recommended: failures here are
  exceptions of the infrastructure; a program's own errors are `ExecutionOutcome` values in the run). (b)
  `MessageText`, translated where core knows the reason.

Small behaviour changes that follow from the rules: two gradings with the same time from different sessions no longer
prefer the stricter verdict, only the completed one (rule 2); failed gradings and hints superseded by a completed one
are cleaned from histories (rule 3); views can show a grading or hint that runs in this session as running.

## Steps

Each step is one pull request with no saved-format change:

1. Model, rules and `FeedbackKind` in core; annotations move to it (`AnnotationStatus`, `AnnotationState` go), with
   the execution panel, debugger and flow player.
2. Hints move to it (`ScaffoldingStatus` goes; `ScaffoldingReport`, `FeedbackPresentation`).
3. Gradings move to it (`GradingStatus` splits; graders return `Assessment` or fail; `GradingSummary`,
   `SimpleSubmission`, `SavedReview`).
4. One request path and one projection (`FeedbackControl`, `InteractionHistory`); the guides
   ([interaction architecture](../../architecture/workbook-interaction-architecture.md#grading-and-scaffolding),
   [formats and histories](../../architecture/interaction-formats-and-histories.md#annotations)) describe the result
   and this file is removed.

## Related work

- The feedback-demo consolidation moves the demo onto `FeedbackControl` and the reports; it follows this model's names
  once they are merged.
- Translatable texts (report item 6) may later turn `Failed.reason` into `MessageText` (D4b).
