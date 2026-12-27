# One lifecycle for feedback on an answer

Status: **in progress**. D1 to D4 are decided; steps 1 (annotations), 2 (hints, with the one history projection) and 3 (gradings) are implemented, step 4 (one request path) follows.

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
  /** `failure` says why (D4). */
  case Failed(failure: FeedbackFailure, partial: Option[V])
  case Stopped(partial: Option[V])

  def shouldRetry: Boolean = !this.isInstanceOf[Completed[?]]
}

/** One recorded feedback: who produced it, for which answer, how it ended, when. */
final case class FeedbackRecord[V](source: FeedbackSource[V], state: StateReference, outcome: FeedbackOutcome[V], time: Instant)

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

| Kind | Source (`FeedbackSource[V]` case) | Value `V` |
| --- | --- | --- |
| Grading | `Grading(grader: GraderReference)` | `Assessment[GA](verdict: Verdict, feedback: Option[WorkbookContent], data: Option[GA])`, `Verdict = Correct \| PartiallyCorrect \| Incorrect` |
| Hint | `Hint(entity: FeedbackEntity)`, the scaffolder's entity | `Hint[SA](text: LanguageMap[HumanLanguage], author: FeedbackEntity, data: Option[SA])`; `author` says who wrote the text (an LLM or the authored fallback), so a fallback hint still answers the scaffolder's request |
| Annotation | `Annotation(format: AnnotationFormat[?, A])` (+ request, `AnnotationFormat.answers`) | `A` (e.g. `ProgramRunRecord` with its `ExecutionOutcome`) |

The sealed `FeedbackSource[V]` holds what differs: the value codec, which records are the same request (only
annotations have requests; the others answer every request) and how a newer value takes missing translations from an
older one (`Assessment.feedback`, `Hint.text`; annotations take none). Its saved form names the kind and its source,
e.g. `{"$type":"annotation","format":"ProgramTrace"}`.

## Rules

Each rule is implemented once, in `FeedbackRecord` / `FeedbackSource`, and used by all kinds:

1. **Retry.** A request reuses a completed record of its answer and source. A forced request generates again whatever
   has no completed record (`FeedbackOutcome.shouldRetry`). Graders that read the history (`readsHistory`) still grade
   on every request that runs them, as today.
2. **Merge.** Of two records for the same answer, source (and request): a completed one beats a failed or stopped one;
   otherwise the later one wins, a completed one winning a tie. The winner takes missing translations from the other
   (`FeedbackSource`).
3. **Cleanup.** `cleanedHistory` drops failed and stopped records that a completed one of the same answer, source and
   request supersedes, for all kinds.
4. **Projection.** One history function gives the `FeedbackState` of one answer, source and request, and one gives
   the completed record. They replace the six functions in the table. The records are held in one map whose lookup by
   a `FeedbackSource` is typed (`FeedbackRecord.as`); its single cast sits there, with the reason.
5. **One request path.** `FeedbackControl` runs every kind the same way: join a running request, reuse a completed
   record, record the request, buffer parts (`StreamedResults`), record the end, stop on request, respect a producer's
   `maxConcurrentRuns`. Graders, scaffolders and annotators keep their own interfaces (their evidence differs) and are
   adapted to one internal run (`result: Future[V]`, `cancel`, parts). A grader reports a failure by failing its
   future, no longer by returning `TestError`.
6. **Views read `FeedbackState`.** `GradingSummary` and `ScaffoldingReport` derive their groups from it;
   `ProgrammingExecutionPanel`, `ProgramDebugger` and `EvacuationFlowPlayer` read `FeedbackState` instead of
   `AnnotationState`. Labels, icons and CSS stay in the client (`FeedbackPresentation`).

## Saved format

Feedback is saved as two events for every kind: `FeedbackRequestedEvent(kind, source, state, time)` and
`FeedbackEndedEvent(record)`, with `kind` a fixed `@key` name (`grading`, `hint`, `annotation`) that selects the
source and value codecs. They replace the six events `GradingStartedEvent`, `GradingCompletedEvent`,
`ScaffoldingStartedEvent`, `ScaffoldingCompletedEvent`, `AnnotationRequestedEvent` and `AnnotationGeneratedEvent`.
A stopped grading or hint is recorded like a stopped annotation.

Following "no legacy data", saved feedback events of the old shapes become unreadable and are left out on read
(answers stay); the persisted-history and record snapshots (`PersistedHistorySnapshotSpec`,
`PersistedRecordSnapshotSpec`, `SavedReview`) are rewritten. Should old verdicts, hints or runs be needed again, they
are migrated by hand. The version deployed for the GdP course writes no data that cannot be migrated, so
`GdpDeployedData` gets no reader for old feedback events.

## Decisions

- **D1 Saved format: one pair of new events.** Existing feedback records are dropped; a manual migration remains
  possible if they are needed (decided). Reason: one event pair is what allows the shared abstractions; keeping the
  old shapes would need a mapping per kind in the codecs.
- **D2 Verdict apart from lifecycle** (decided). `GradingStatus` splits into `Verdict`, part of `Assessment`, and the
  shared lifecycle; a grader returns an `Assessment` or fails.
- **D3 One request path** (decided). Running, stop, parts and the concurrency limit are part of the shared path in
  `FeedbackControl`; only annotators send parts for now.
- **D4 Failure reason: a typed cause plus a technical detail** (decided, option c below).

### D4: failure reason

A failure here means the producer gave no result: the execution server or worker could not be reached, a response
could not be read, no worker or LLM is available, a grader threw. A program's own errors are not failures but run
values (`ExecutionOutcome`). The reason should tell a learner whether trying again helps, and be translatable, although
it often arises where no language map is loaded (the server, the worker).

Options:

- (a) An English technical text, as today. Simple, but not translatable and nothing tells whether a retry helps.
- (b) `MessageText` at each place that fails. `MessageText.Entry` holds only an entry ID and arguments, so the server
  can create it without a language map; the client translates. But every failure site needs its own entry, and
  "does a retry help" is still not machine-readable.
- (c) A typed cause plus a technical detail (chosen):

  ```scala
  enum FailureCause derives ReadWriter {
    case Unreachable     // server, worker or LLM did not answer (network, HTTP 5xx, worker crashed): retry later helps
    case TimedOut        // no answer in time: retry helps
    case Unreadable      // an answer arrived but could not be read (other client version): reloading the page helps
    case Unavailable     // nothing here can produce it (no worker, no annotator, no LLM configured): retry does not help
    case Internal        // the producer threw: retry does not help

    def retryHelps: Boolean = this == Unreachable || this == TimedOut
  }
  final case class FeedbackFailure(cause: FailureCause, detail: String)  // in FeedbackOutcome.Failed
  ```

  The cause is classified once, where the failure arises: the execution clients (`JsRemoteExecutionClient`,
  `WebWorkerExecutionClient`), the server's execution response (`ExecutionClientResponse` carries the cause beside its
  `SerializedException`), the LLM client and `FeedbackControl` (missing producer). An exception without a cause is
  `Internal`. Only the enum crosses the wire, so no language map is needed where it arises; the client shows one
  translated label per cause (five entries) and whether to try again, and writes `detail` (the message with its
  causes, English) to the console and an expandable detail.
Small behaviour changes that follow from the rules: two gradings with the same time from different sessions no longer
prefer the stricter verdict, only the completed one (rule 2); failed gradings and hints superseded by a completed one
are cleaned from histories (rule 3); views can show a grading or hint that runs in this session as running; saved
feedback of existing histories is dropped (D1).

## Steps

The steps are commits of one pull request; each changes the saved events of its kind:

1. Model, rules and `FeedbackSource` in core; annotations move to it (`AnnotationStatus`, `AnnotationState` go), with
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
- The GdP-deployed version can be replaced; whether `GdpDeployedData` and `GdpDeployedProgram` can then go is a
  separate question.
