# Interaction formats and histories

`InteractionFormat` is a sealed family of singleton values in
[`InteractionFormat.scala`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/InteractionFormat.scala)
describing saved state, grading and scaffolding information. It has no workbook, exercise ID or element-factory
dependency; several exercises can share one.

- Consumers carry `[F <: InteractionFormat]`; match types `InteractionFormat.State[F]`, `Grading[F]` and
  `Scaffolding[F]` recover its value types. Only format declarations use the `Typed[S, G, A]` base.
- A `WorkbookInteractionElement[F]` obtains its singleton via `ValueOf[F]` (`interactionFormat`). The format owns
  state, feedback, event and history codecs; `codecsFor(format)` keeps the generic association with one internal
  narrowing.
- Exercise-specific constraints (table dimensions, graph axes) belong in `validateState`, checked when applying
  history; a server without the exercise cannot infer them. Element definitions: [session data](session-data-serialization.md).
- The closed registry makes wire names decodable everywhere; a new format must be deployed wherever its history is
  exchanged.

## Current wire format

Persisted names are fixed literals, never class names, so code can be renamed without touching saved data. Where the
name lives depends on the kind:

- Enum cases and sealed singletons are saved with `derives ReadWriter` and an `@upickle.implicits.key` literal on each
  case. The language gives them their closed set and exact reading; nothing is listed by hand.
- A `PersistedNames` registry (`core/util/io/serializer`) is used only where that is not enough: a name is looked up
  outside a codec (formats by route or table column, element types in `ElementRef`), or the values are not singletons
  of a sealed type (graders' codecs, atomic data types, libraries). Its values are `Persisted` with a `persistedName`;
  it checks the names are distinct, looks them up and gives the string codec. Sealed kinds take its values from the
  compiler (`PersistedNames.ofSealed`).

| Saved value | Name source |
| --- | --- |
| Format | `Typed(persistedName, …)`, in `InteractionFormat.registry` (likewise `AnnotationFormat.registry`) |
| Event | `@key` on each event case class (`$type`) |
| Grader | its companion's `codec` (`$type`), listed in `WorkbookInteractionGrader.registry` |
| Feedback reference | `GraderReference(<key>)` and `StateReference(<fingerprint>)` |
| Workbook element type, `ElementRef(<type>/<id>)` | its `ElementType` in `WorkbookElementFactory.registry` (`$type`) |
| Enum cases and sealed singletons (`SourceKind`, `PipelineLayer`, `MailFolder`, `AppLanguage`, …) | `@upickle.implicits.key` on each case, written as that string |
| Other sealed cases (`$type`) | `@upickle.implicits.key` on each case class |
| Atomic data type, library (`KnownDependencies`) | their `PersistedNames` registry; `BeExpression` and the rest of `BeDataType` have hand-written codecs |

Unknown names are rejected (no dynamic class loading or element-ID lookup). Pinned by
[PersistedNamesSpec](../../modules/core/shared/src/test/scala/it/evadid/workbook/serialization/PersistedNamesSpec.scala),
[PersistedHistorySnapshotSpec](../../modules/core/shared/src/test/scala/it/evadid/workbook/content/PersistedHistorySnapshotSpec.scala)
(a saved history of every published format vs. `modules/core/shared/src/test/resources/persisted-histories/`) and
[PersistedRecordSnapshotSpec](../../modules/core/shared/src/test/scala/it/evadid/workbook/content/PersistedRecordSnapshotSpec.scala)
(user configuration, session file and saved review, `persisted-records/`). Rewrite references only for an intended schema change.

```scala
val history = InteractionHistory.empty[TextInteractionFormat.type].addEvent(
  AnswerChangedEvent[TextInteractionFormat.type]("My answer", Instant.now(), UpdateImportance.MAJOR))
val transport = InteractionHistoryJson.fromHistory(TextInteractionFormat, history)
val restored: Option[InteractionHistory[TextInteractionFormat.type]] =
  InteractionHistoryJson.deserialize(transport.serialized).typedAs(TextInteractionFormat)
```

`InteractionHistoryJson(format, historyJson)` is the transport/storage boundary. `toTyped` uses its own format;
`typedAs(expected)` gives the history only where it is of the expected format, otherwise none. `deserialize(json)` validates the inner history immediately, a plain
`read[InteractionHistoryJson]` defers that to `toTyped`/`typedAs`. A history of another format replaces the one it is merged into, as a sent history replaces a stored one; how stores keep a
sent history is one rule ([storage](history-storage-and-synchronization.md#format-and-conflict-rule)). Apart from
[data written by the DEPLOYED_FOR_GDP_DO_NOT_CHANGE version](state-and-serialization.md#data-written-by-the-deployed_for_gdp_do_not_change-version)
there are no older-schema readers, fallback formats or workbook-dependent type resolution; [storage](history-storage-and-synchronization.md)
handles malformed records.

### Malformed data at the control layer

What reaches the answers from outside is ignored piece by piece: nothing throws, the rest stays, and the logger in
charge reports it (`logExceptionWarn`: the connection's `SyncLogger` or `restoreHistory`'s `Logger`). A piece is a
restored or read history per key (`InteractionEntry.validate` rejects answers the exercise does not accept), a read
event that cannot be read ([reading histories](history-storage-and-synchronization.md#reading-histories)), is
incomplete or whose ID names other content, one key of a write (a stored record conflicting with the sent
events is kept and nothing counts as stored), a destination's flush, a grader's, scaffolder's or annotator's result (`Failed`), an annotation
part and a reaction to a change.

`InteractionEvents` is the one guard of events: it holds only complete ones (`InteractionEvents.missingField`: no
`null`/`undefined` in the event, its fields or its answer or record), so the decoder discards an incomplete event's
record, so a read leaves the event out, and a transition adding one is ignored, each with a warning. Received values are checked
with `InteractionEntry.isMissing` before being read, since a development Scala.js build makes reading through
`null`/`undefined` a fatal error no `Try` catches. `InteractionInfo` shows an exercise whose history still cannot be read
with its default and a warning, so the rest of the page renders
([`MalformedDataSpec`](../../modules/core/shared/src/test/scala/it/evadid/workbook/control/MalformedDataSpec.scala)).

## Event contract

`InteractionHistory[F]` stores one `InteractionEvents[F]` set of answer changes and the requests and results of
gradings, hints and annotations (`FeedbackRequestedEvent`, `FeedbackEndedEvent`). State and feedback views are derived projections, not separate
stores.

- Every event has a client-generated [`EventId`](../../modules/core/shared/src/main/scala/it/evadid/workbook/history/events/EventId.scala)
  (canonical UUID), an `Instant` and an importance. Answer events hold the answer; feedback events refer to it.
  Completed feedback takes its timestamp from its record.
- Events are immutable: an ID names one content; a revision is a new event. Merging unions events, so retries are
  idempotent and same-time events survive; a different event under a known ID is rejected. Missing or malformed IDs
  are rejected on read, never generated.
- Instants are written only as `DefaultSerializer.instantText`
  ([timestamp representation](history-storage-and-synchronization.md#timestamp-representation)); display converts with
  `InfoUtil.localDateTime`, whose `LocalZone` takes the browser's offset, so no zone database is bundled.
- Failed gradings, hints and annotations keep a `FeedbackFailure`: a cause and only the messages of the error and its
  causes, never a stack trace ([Gradings](#gradings)).
- Feedback never copies its grader, scaffolder or answer: it refers to the grader (`GraderReference`) and the
  scaffolder (`ScaffolderReference`) by content key (hash of persisted type and parameters) and to the answer by its
  [fingerprint](state-and-serialization.md#fingerprints-and-canonical-codecs). Readers pass the current grader or
  scaffolder and the answer (`gradingForState`, `hintForState`), so results of removed ones are not shown. A newer request is a retry in progress; a completed result beats failures and stops of the
  same answer, otherwise the later result wins (`FeedbackOutcome.preferred`).
- Requests and completions default to `MAJOR`, so a history keeps what was asked even without a result; codecs omit
  fields at their default.
- `cleanedHistory()` is the one cleanup: it drops DEFAULT answers once another exists, TEMPORARY answers once a later
  one exists, and an answer the next one upgrades (same value, more important), with feedback tied only to them; the
  current answer and every answer a hint names stay ([Hints](#hints)). Transmission: [storage](history-storage-and-synchronization.md#binding-and-event-flow).
- Answer events (`AnswerEvent`) are changes (`AnswerChangedEvent`) or returns to an earlier answer
  (`AnswerRestoredEvent`, `restoredFrom` the written answer's `EventId`, empty for a reset to the default). A
  restoration holds the answer itself, so it reads without the event it names; its feedback is found by the
  fingerprint and is not computed again. [`AnswerNavigation`](../../modules/core/shared/src/main/scala/it/evadid/workbook/history/AnswerNavigation.scala)
  derives the history buttons (reset, back, forward, latest) over the written MINOR/MAJOR answers; restorations are no
  steps, and an uncommitted draft being left is first recorded as MINOR (`InteractionController.navigate`).

## Feedback on an answer

Gradings, hints and annotations are feedback on one answer and share one model, one saved format and one request
path; the kinds differ only in their source and value ([Gradings](#gradings), [Hints](#hints), [Annotations](#annotations)).

- [`Feedback.scala`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/feedback/Feedback.scala):
  a `FeedbackSource` (`Grading(grader)`, `Hint(entity)`, `Annotation(format)`) names what gives the feedback, a
  `FeedbackRecord` holds its source, the answer's reference, a `FeedbackOutcome` and the time.
  `Completed(value)` means the producer delivered its result (a program that raised an error included: that is part
  of the run); `Stopped(partial)` and `Failed(failure, partial)` mean it gave none, keeping the parts so far.
  `FeedbackState` is what is known about it: `NotRequested`, `Requested`, `Running(partial)`, `Ended(outcome)`.
- A [`FeedbackFailure`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/feedback/FeedbackFailure.scala)
  is a typed [`FailureCause`](../../modules/core/shared/src/main/scala/it/evadid/core/util/error/FailureCause.scala)
  (`Unreachable`, `TimedOut`, `Unreadable`, `Unavailable`, `Internal`; the page shows it by its language-map entry
  `FeedbackFailure-<cause>`, and `retryHelps` says whether running again may help) and a technical English detail.
  Where an error arises, `SerializedException.failed` states its cause; it survives serialization between clients,
  workers and the server, and an error without one is `Internal`. A cause rather than a translated text, because
  failures often arise where no language map is loaded (the server, a worker).
- Saved as two events for every kind, `FeedbackRequestedEvent(source, state, time)` and `FeedbackEndedEvent(record)`;
  the source's `$type` (`grading`, `hint`, `annotation`) selects the value codec. Feedback events of other shapes
  are not read (answers stay); one pair of events is what lets the kinds share their rules.
- Each rule is implemented once and used by every kind. **Retry**: a request reuses a completed record of its
  answer and source; a forced one generates again what has no completed record (`FeedbackOutcome.shouldRetry`).
  **Merge**: of the records of one answer and source (and request), a completed one beats failed and stopped ones,
  otherwise the later one wins, and the winner takes the translations it lacks from the others
  (`FeedbackOutcome.preferred`, `FeedbackSource.completedWith`). **Cleanup**: `cleanedHistory` drops failed and stopped
  records that a completed one supersedes. **Projection**: `InteractionHistory.recordedFeedback` and `feedbackState`
  read an answer's feedback; each kind passes only its `FeedbackSelection`.
- **One request path**: [`FeedbackControl`](../../modules/core/shared/src/main/scala/it/evadid/workbook/control/FeedbackControl.scala)
  joins a running request for the same key (shared through `EvaDataCache`), reuses a recorded or session-computed
  record (`reuseOrRun`), and otherwise runs the producer (`run`): it stops a running request the key does not tell
  apart and the oldest beyond the producer's limit (`maxConcurrentRuns`), records the request, buffers parts in
  [`StreamedResults`](../../modules/core/shared/src/main/scala/it/evadid/workbook/control/StreamedResults.scala)
  (parts never enter the history), and records the end once: completed, failed or stopped. Graders, scaffolders and
  annotators keep their own interfaces, since their evidence differs; each is adapted to one
  [`FeedbackRun`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/feedback/FeedbackRun.scala)
  (result, cancel, parts). A producer that gives no result fails its future; a missing or malformed result is
  reported and recorded as failed. Only annotators send parts and can be stopped.
- Results of an earlier answer are recorded for that answer while the history holds it; results of a previous session
  record nothing into the new one.

## Annotations

An annotation describes an answer rather than judging it (e.g. a program run's console log).

- An [`AnnotationFormat`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/annotation/AnnotationFormat.scala)`[S, A]`
  is a sealed singleton with a stable name (`ProgramRun`, `ProgramTestRun`, …), the codec of its value `A` and how parts build it
  (`empty`, `append`). It is typed by the annotated state; each interaction format lists the annotation formats its
  histories may hold (`annotationFormats`, e.g. program runs, `ProgramRun`, by any engine, and unit-test runs, `ProgramTestRun`, for the program formats), others are rejected. A format the history does not record (`persisted = false`: program runs and the evacuation grid's runs, which are derived and repeatable) stays in the session's `FeedbackControl`, where equal requests share it; after a reload it is generated anew.
- An interaction has at most one
  [`WorkbookInteractionAnnotator`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/annotation/Annotation.scala)
  per format (`annotators`): its own `annotationElements` and those its graders read (`WorkbookInteractionGrader.annotators`). Like a grader it has a `FeedbackRunningBehavior`: the controller annotates a
  changed answer (or changed importance) when allowed, reusing a recorded or running annotation; `maxConcurrentRuns`
  stops the oldest run (recorded as stopped).
- Annotations use the [common feedback model](#feedback-on-an-answer) with the source `Annotation(format)`; an
  annotator starts a `FeedbackRun` and sends parts as they arrive. `FeedbackControl.getOrCalculateAnnotation(format,
  force, request)` requests one; `getCurrentStateOfAnnotation` and `InteractionSignals.annotationSignal` give its
  `FeedbackState`: the parts while it runs in this session, otherwise the history (the session for a format the history
  does not record); `stopAnnotation` stops a run. The server stores recorded annotation events in `annotation_event`
  with their `annotation_format`.
- An `AnnotationRequest` is `OfAnswer` (default, automatic runs), `Run(run: ProgramRunRequest)`, `RunTest(test)` or `SimulateFlow(strategy)`. Requests are not saved;
  `AnnotationFormat.answers` decides whether a record answers one (a program run records its resolved request, whose entry is `Startup(None)`
  only for programs without a main method: Python module code, Snap, blocks; a `ProgramTestRun` the key of its test), and
  the latest record that answers it is reused. An unanswered request generates anew and stops a running annotation of
  the same answer for another request, unless the format's requests run side by side (`concurrentRequests`: the
  unit-test runs of different tests, static runs of different configurations; `AnnotationFormat.canonical` makes requests
  for the same run one, e.g. Run and the startup run graders read). Graders read annotations through `GradingEvidence.annotations`. `cleanedHistory` drops stopped/failed records
  superseded by a completed one for the same request (`AnnotationFormat.sameRequest`).

## Hints

A hint helps with the task without judging an answer. Hints use the [common feedback model](#feedback-on-an-answer),
but belong to the task: a hint's record names the answer that was current when it was written, the hint stays the
task's when the answer changes, and that answer stays in the history.

- A [`Hint`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/scaffolding/Hint.scala)`[SA]`
  is the hint's text in the human languages, its author (`FeedbackEntity`: an LLM or the authored fallback) and the
  scaffolder's data `SA` (e.g. the LLM conversation). An interaction has any number of scaffolders side by side
  (`scaffoldingElements`, e.g. authored hint cards beside LLM help), as it has graders. Its source is
  `FeedbackSource.Hint(scaffolder)`, saved as `{"$type":"hint","scaffolder":"ScaffolderReference(<key>)"}`: the
  content key of the `WorkbookInteractionScaffolder` (its `persistedName`, listed in
  `WorkbookInteractionScaffolder.registry`, and its parameters), so a hint written by the fallback still answers its
  scaffolder's request, and changed parameters make a new scaffolder whose hints are its own. Hints saved before
  hints named their scaffolder (`"entity"`) are unreadable events, left out and not rewritten; the learner asks again.
  All scaffolders of a format share its data type `SA`. A hint also names the request it answers (`HintRequest`): `OfAnswer`, a hint on the current answer, or
  `Question(text)`, the learner's question; a saved hint without `request` is `OfAnswer`. A completed hint on an
  answer takes the translations of another completed hint on the same answer (`completedWith`); questions are each
  a request of their own (`sameRequest`).
- Help on a task is a hint card on its interaction (`HintCardScaffolder`), recorded as a hint taken: tips and sample
  solutions alike. A collapsible text (`CollapsibleInstructionElement`) is reading material, not help.
- `FeedbackControl.getOrCalculateScaffolding(scaffolder, retryErrors, request)` asks the scaffolder with the current
  answer. A hint on the answer joins a pending one of that scaffolder or reuses its recorded one of an unchanged answer (`retryErrors` forces
  failed ones again), except of a scaffolder that gives its hints step by step (`hintSteps`, e.g.
  [`HintCardScaffolder`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/scaffolding/HintCardScaffolder.scala),
  the author's cards in every language, by `FeedbackEntity.AuthoredEntity`; a card is any language-file content, i.e.
  formatted text, code or an image, saved in the hint as it was and shown like any workbook content; derived content
  such as a live view is not supported, as it cannot be saved with the hint): each request gives its next hint, counted
  over the task, whatever the answer, and fails `Unavailable` after the last; a question joins the same pending question and is otherwise asked anew, and only of a
  scaffolder that `answersQuestions`. A scaffolder that cannot give a hint fails its future with a stated cause
  (`Unavailable` when no text in the needed language came back). The scaffolder reads `ScaffoldingEvidence`: the
  latest answer, the gradings of the answer and the task's hints of every scaffolder (`InteractionHistory.taskHints`,
  oldest first). `getCurrentStateOfScaffolding` and `InteractionHistory.hintForState` give the `FeedbackState` of a
  scaffolder's hint on an answer (pending while any of its hint requests of that answer is);
  [`ScaffoldingReport`](../../modules/core/shared/src/main/scala/it/evadid/workbook/reports/ScaffoldingReport.scala)
  reads it for the views, one per scaffolder in `InteractionReport.scaffolding`; of a stepwise scaffolder it also lists
  the hints it gave the task (`Steps`), which the views number in order, offering the next one until all are shown.
  The views show the first scaffolder's hints; how several are shown is not designed yet. The server stores hint events in `scaffolding_event`.

## Gradings

A grading judges an answer. Gradings use the [common feedback model](#feedback-on-an-answer).

- An [`Assessment`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/grading/Assessment.scala)`[GA]`
  is the grader's `Verdict` (`Correct`, `PartiallyCorrect`, `Incorrect`), the feedback it shows and the grader's data
  `GA` (e.g. the LLM conversation or the test's call). A grader that cannot judge the answer gives no verdict: its
  future fails (`gradeStateSafe`), and the grading ends `Failed` with a stated cause. The verdict is apart from the
  lifecycle, so views and reports never match a verdict and a pending state together. Its source is
  `FeedbackSource.Grading(grader)`, the grader's content key; a completed assessment takes the translations of another
  completed one for the same answer (`completedWith`).
- [`GradingResult`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/grading/GradingResult.scala)
  is a grader's `FeedbackState` for one answer. `FeedbackControl.getOrCalculateGrading` requests a grading per grader
  that `shouldRunGrader` allows; graders that read the history grade again on every such request. Requests share a
  grader's running grading. `InteractionHistory.gradingForState`, `recordedGrading` and `recordedGradings` read them;
  outside a session (a review) `resultFor` grades unrecorded and never fails. [`GradingSummary`](../../modules/core/shared/src/main/scala/it/evadid/workbook/reports/GradingSummary.scala)
  derives the overall `Status` (`NotRequested`, `Pending`, `Error`, `Assessed(verdict)`) the views, reports and
  submissions show. The server stores grading events in `grading_event`.

## Verification

[`InteractionHistoryJsonSpec`](../../modules/core/shared/src/test/scala/it/evadid/workbook/sync/model/InteractionHistoryJsonSpec.scala)
checks envelope round trips (JSON/MessagePack) for every format, populated histories, timestamp precision and malformed
inputs:

```sh
sbt 'coreJVM/testOnly *InteractionHistoryJsonSpec'
```
