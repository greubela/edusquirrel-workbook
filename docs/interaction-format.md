# Interaction formats and histories

`InteractionFormat` is a sealed family of singleton values in
[`InteractionFormat.scala`](../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/InteractionFormat.scala)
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

Persisted names are fixed literals, never class names, so code can be renamed without touching saved data:

| Saved value | Name source |
| --- | --- |
| Format | `Typed(name, …)`, resolved by the finite `knownFormats` registry |
| Event | `@key` on each event case class (`$type`) |
| Grader | its companion's `codec` (`serializedType`), for workbook definitions |
| Feedback reference | `GraderReference(<key>)` and `StateReference(<fingerprint>)` |
| Workbook element type, `ElementRef(<type>/<id>)` | the literal key in `WorkbookElementFactory`'s registry |
| Other sealed cases (`$type`) and enum values | `@upickle.implicits.key`; hand-written codecs (`BeExpression`, `BeDataType`, `AppLanguage`, `ReorderType`) name theirs explicitly |

Unknown names are rejected (no dynamic class loading or element-ID lookup). Pinned by
[PersistedNamesSpec](../modules/core/shared/src/test/scala/it/evadid/workbook/serialization/PersistedNamesSpec.scala),
[PersistedHistorySnapshotSpec](../modules/client/src/test/scala/it/evadid/homepage/workbook/content/PersistedHistorySnapshotSpec.scala)
(a saved history of every published format vs. `modules/client/src/test/resources/persisted-histories/`) and
[PersistedRecordSnapshotSpec](../modules/client/src/test/scala/it/evadid/homepage/workbook/content/PersistedRecordSnapshotSpec.scala)
(user configuration and session file, `persisted-records/`). Rewrite references only for an intended schema change.

```scala
val history = InteractionHistory.empty[TextInteractionFormat.type].addEvent(
  AnswerChangedEvent[TextInteractionFormat.type]("My answer", Instant.now(), UpdateImportance.MAJOR))
val transport = InteractionHistoryJson.fromHistory(TextInteractionFormat, history)
val restored = InteractionHistoryJson.deserialize(transport.serialized).typedAs(TextInteractionFormat)
```

`InteractionHistoryJson(format, historyJson)` is the transport/storage boundary. `toTyped` uses its own format;
`typedAs(expected)` also checks it. `deserialize(json)` validates the inner history immediately, a plain
`read[InteractionHistoryJson]` defers that to `toTyped`/`typedAs`. Merging different formats fails. Apart from
[data written by the DEPLOYED_FOR_GDP_DO_NOT_CHANGE version](state-and-serialization.md#data-written-by-the-deployed_for_gdp_do_not_change-version)
there are no older-schema readers, fallback formats or workbook-dependent type resolution; [storage](database/interaction-history.md)
handles malformed records.

### Malformed data at the control layer

What reaches the answers from outside is ignored piece by piece: nothing throws, everything else stays, and the logger in
charge reports it with `logExceptionWarn` (the connection's `SyncLogger`, or the `Logger` given to `restoreHistory`).
The pieces are a restored or read history per key (`InteractionEntry.validate` rejects answers the exercise does not
accept), a read event that is incomplete or whose ID names other content (`RemoteHistoryCache`), one key of a write
(`SyncDestinationHistoryHandler.storeHistories`, buffered merges; a stored record that conflicts with the sent events is
kept and nothing counts as stored), a destination's flush, a grader's result (recorded as its `TestError`), an annotation
part or missing result (`Failed`) and a reaction to a change. Received values are checked with
`InteractionEntry.isMissing` before they are read: a development Scala.js build makes reading through `null`/`undefined`
a fatal error that no `Try` catches.

`InteractionEvents` is the one guard of events: it holds only complete ones (`InteractionEvents.missingField`: the event,
its fields and those of its answer or record are neither `null` nor `undefined`), checked at construction and in
`updated` before any set compares an event. The decoder rejects an incomplete event (its record is discarded), a read
drops it per event, and a transition that would add one is ignored, each with a warning; so cleanup, answers, navigation
and storing never read a missing field. Views read answers, navigation and sync reports through `InteractionInfo`, which
shows an exercise whose history still cannot be read (a value nested deeper in an answer) with its default and a
warning, so the rest of the page renders. See
[`MalformedDataSpec`](../modules/core/shared/src/test/scala/it/evadid/workbook/control/MalformedDataSpec.scala).

## Event contract

`InteractionHistory[F]` stores one `InteractionEvents[F]` set of answer changes, grading and scaffolding
starts/completions and annotation requests/results. State and feedback views are derived projections, not separate
stores.

- Every event has a client-generated [`EventId`](../modules/core/shared/src/main/scala/it/evadid/workbook/history/events/EventId.scala)
  (canonical UUID), an `Instant` and an importance. Answer events hold the answer; feedback events refer to it.
  Completed feedback takes its timestamp from its record.
- Events are immutable: an ID names one content; a revision is a new event. Merging unions events, so retries are
  idempotent and same-time events survive; a different event under a known ID is rejected. Missing or malformed IDs
  are rejected on read, never generated.
- Instants are written only as `DefaultSerializer.instantText` (`2026-11-28T12:00:00.123456789Z`, also in database
  columns, see [timestamp representation](database/interaction-history.md#timestamp-representation)); display converts
  with `InfoUtil.localDateTime`, whose `LocalZone` takes the browser's offset, so no zone database is bundled.
- Saved error statuses (`TestError`, `ScaffoldingError`) keep only the messages of the error and its causes.
- Feedback never copies its grader or answer: it refers to the grader by content key (hash of persisted type and
  parameters) and to the answer by its [fingerprint](state-and-serialization.md#fingerprints-and-canonical-codecs).
  Readers pass the current graders and the answer (`gradingForState`, `completedScaffolding`), so results of removed
  graders are not shown. A newer grading start is a retry in progress; completion wins a timestamp tie.
- Requests and completions default to `MAJOR`, so a history keeps what was asked even without a result; codecs omit
  fields at their default.
- `cleanedHistory()` is the one cleanup: it drops DEFAULT answers once another exists, TEMPORARY answers once a later
  one exists, and an answer the next one upgrades (same value, more important), with feedback tied only to them; the
  current answer stays. Transmission: [storage](database/interaction-history.md#binding-and-event-flow).
- Answer events (`AnswerEvent`) are changes (`AnswerChangedEvent`) or returns to an earlier answer
  (`AnswerRestoredEvent`, `restoredFrom` the written answer's `EventId`, empty for a reset to the default). A
  restoration holds the answer itself, so it reads without the event it names; its feedback is found by the
  fingerprint and is not computed again. [`AnswerNavigation`](../modules/core/shared/src/main/scala/it/evadid/workbook/history/AnswerNavigation.scala)
  derives the history buttons (reset, back, forward, latest) over the written MINOR/MAJOR answers; restorations are no
  steps, and an uncommitted draft being left is first recorded as MINOR (`InteractionController.navigate`).

## Annotations

An annotation describes an answer rather than judging it (e.g. a program run's console log).

- An [`AnnotationFormat`](../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/annotation/AnnotationFormat.scala)`[S, A]`
  is a sealed singleton with a stable name (`ProgramTrace`), the codec of its value `A` and how parts build it
  (`empty`, `append`). It is typed by the annotated state; each interaction format lists the annotation formats its
  histories may hold (`annotationFormats`, e.g. `ProgramTrace` for the four program formats), others are rejected.
- An interaction configures at most one
  [`WorkbookInteractionAnnotator`](../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/annotation/Annotation.scala)
  per format in `annotationElements`. Like a grader it has a `FeedbackRunningBehavior`: the controller annotates a
  changed answer (or changed importance) when allowed, reusing a recorded or running annotation; `maxConcurrentRuns`
  stops the oldest run (recorded as stopped).
- `FeedbackControl.getOrCalculateAnnotation(format, force, request)` joins a running request or reuses the record
  unless forced, records `AnnotationRequestedEvent`, buffers parts in
  [`StreamedResults`](../modules/core/shared/src/main/scala/it/evadid/workbook/control/StreamedResults.scala) and
  records `AnnotationGeneratedEvent` with an `AnnotationRecord` (`Completed`, `Stopped` with parts so far, `Failed`).
  Parts never enter the history. `getCurrentStateOfAnnotation` and `InteractionSignals.annotationSignal` show the
  buffer while running in this session, otherwise the history; `stopAnnotation` stops a run. Runs of an earlier answer
  are recorded for that answer; runs of a previous session record nothing into the new one.
- An `AnnotationRequest` is `OfAnswer` (default, automatic runs) or `RunMain(path)`. Requests are not saved;
  `AnnotationFormat.answers` decides whether a record answers one (a `ProgramTrace` records the main method it ran,
  `None` only for programs without one: Python module code, Snap, blocks). An unanswered request generates anew and
  stops a running annotation of the same answer for another request. `cleanedHistory` drops stopped/failed records
  superseded by a completed one for the same request (`AnnotationFormat.sameRequest`).

## Verification

[`InteractionHistoryJsonSpec`](../modules/core/shared/src/test/scala/it/evadid/workbook/sync/model/InteractionHistoryJsonSpec.scala)
checks envelope round trips (JSON/MessagePack) for every format, populated histories, timestamp precision and malformed
inputs:

```sh
sbt 'coreJVM/testOnly *InteractionHistoryJsonSpec' 'coreJS/testOnly *InteractionHistoryJsonSpec'
```
