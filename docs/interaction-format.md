# Interaction formats and histories

`InteractionFormat` is a sealed family of singleton values in
[`InteractionFormat.scala`](../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/InteractionFormat.scala).
A format describes saved state, grading information and scaffolding information.
It has no workbook, exercise ID or element-factory dependency. Several exercises
can share a format.

Consumers carry one parameter, `[F <: InteractionFormat]`. Scala match types
`InteractionFormat.State[F]`, `Grading[F]` and `Scaffolding[F]` recover its value
types. Only format declarations use the `Typed[S, G, A]` implementation base.
The closed registry makes wire names explicit and decodable on every platform;
adding a format requires deploying its codec wherever that history is exchanged.

A `WorkbookInteractionElement[F]` obtains its singleton with `ValueOf[F]` and
exposes it as `interactionFormat`. The format owns state, additional feedback,
event and complete-history codecs. `codecsFor(format)` preserves the generic
format association at call sites; its single internal narrowing bridges Scala's
invariant codecs and singleton-dependent types. Exercise-specific constraints,
such as table dimensions or graph axes, belong in `validateState` and are checked
when applying history. They cannot be inferred by a server without that exercise.
Element definitions have their own codecs; see [session data](session-data-serialization.md).

## Current wire format

Persisted names are fixed literals, never derived from class names, so classes and
packages can be renamed without touching saved data:

| Saved value | Name source |
| --- | --- |
| Format | `Typed(name, …)`, resolved by the finite `knownFormats` registry |
| Event | `@key` on each event case class (`$type`) |
| Grader | its companion's `codec` (`serializedType`), for workbook definitions |
| Feedback reference | `GraderReference(<key>)` and `StateReference(<fingerprint>)` |
| Workbook element type, `ElementRef(<type>/<id>)` | the literal key in `WorkbookElementFactory`'s registry |
| Other sealed cases (`$type`) and enum values | `@upickle.implicits.key` on each case; hand-written codecs (`BeExpression`, `BeDataType`, `AppLanguage`, `ReorderType`) name theirs explicitly |

Unknown names are rejected, without dynamic class loading or element-ID lookup;
[PersistedNamesSpec](../modules/core/shared/src/test/scala/it/evadid/workbook/serialization/PersistedNamesSpec.scala)
pins them. [PersistedHistorySnapshotSpec](../modules/client/src/test/scala/it/evadid/homepage/workbook/content/PersistedHistorySnapshotSpec.scala)
compares a saved history of every published format, including nested type tags, field names and
fingerprints, with reference files in `modules/client/src/test/resources/persisted-histories/`;
[PersistedRecordSnapshotSpec](../modules/client/src/test/scala/it/evadid/homepage/workbook/content/PersistedRecordSnapshotSpec.scala)
does the same for a user configuration and a session file (`persisted-records/`).
Rewrite them only for an intended schema change.

```scala
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.history.events.AnswerChangedEvent
import java.time.Instant

val history = InteractionHistory.empty[TextInteractionFormat.type].addEvent(
  AnswerChangedEvent[TextInteractionFormat.type]("My answer", Instant.now(), UpdateImportance.MAJOR))
val transport = InteractionHistoryJson.fromHistory(TextInteractionFormat, history)
val decoded = InteractionHistoryJson.deserialize(transport.serialized)
val restored = decoded.typedAs(TextInteractionFormat)
```

`InteractionHistoryJson(format, historyJson)` is the transport/storage boundary.
`toTyped` uses its own format; `typedAs(expected)` additionally checks the expected
format before decoding. `deserialize(json)` validates the inner history immediately;
a plain uPickle `read[InteractionHistoryJson]` reconstructs the envelope, with payload
validation deferred until `toTyped` or `typedAs`. Merging different formats fails
immediately. Apart from [data written by the DEPLOYED_FOR_GDP_DO_NOT_CHANGE version](state-and-serialization.md#data-written-by-the-deployed_for_gdp_do_not_change-version),
there are no older-schema readers, fallback formats or workbook-dependent type resolution; [storage](database/interaction-history.md) defines how malformed records are handled.

## Event contract

`InteractionHistory[F]` stores one `InteractionEvents[F]` set. Its events
are answer changes, grading starts/completions, scaffolding starts/completions and annotation
requests/results.
Every event has a client-generated [`EventId`](../modules/core/shared/src/main/scala/it/evadid/workbook/history/events/EventId.scala)
(a canonical UUID), an `Instant` and an importance; answer events hold the answer, feedback
events a reference to it. Completed feedback takes its timestamp from its record.

Events are immutable: an ID names exactly one content, and a revision is a new event
with a new ID. Merging unions events, so retries are idempotent and distinct same-time
events survive, while a different event under a known ID is rejected
(`InteractionEvents` requires unique IDs). IDs are preserved during decoding; missing
or malformed IDs are rejected rather than generated on read.
All saved and exchanged points in time are `Instant`s written in one text form,
`DefaultSerializer.instantText`: ISO 8601 UTC with exactly nine fractional digits
(`2026-11-28T12:00:00.123456789Z`). The JSON codec and every database time column use it,
so event order survives device zones and DST. Display converts with `InfoUtil.localDateTime`, whose
`LocalZone` takes the offset from the browser on JS, so no time zone database is bundled.
Saved error statuses (`TestError`, `ScaffoldingError`) keep only the messages of an error
and its causes; stack traces stay in logs. State/feedback history views are derived projections,
not separate persisted stores. A newer grading start represents a retry in progress;
completion wins a timestamp tie. Feedback events never copy their grader or answer. They refer to the grader by its content key
(a hash of the persisted grader type and its parameters, so two unit tests differ) and to the
answer by its fingerprint, the content key of the JSON its format's codec writes, alike on every platform
([state and serialization](state-and-serialization.md)). Each history carries its
format to resolve them; readers pass the current graders and the answer they ask about
(`gradingForState`, `completedScaffolding`), so results of removed graders are not shown.

Requests (grading and scaffolding starts, annotation requests) and completions default to `MAJOR`, so a history
keeps what was asked for even when no result arrived. Codecs omit fields at their default, so an event's importance
is saved only where it differs. `cleanedHistory()` is the one
history cleanup: it drops DEFAULT answers once another answer exists, TEMPORARY answers once a later one exists and
an answer the next one upgrades (the same value, more important, e.g. TEMPORARY committed as MAJOR), with feedback tied
only to them; the current answer always stays.
Transmission strategies are described with [storage](database/interaction-history.md).

## Annotations

An annotation is feedback that describes an answer rather than judging it, such as the console log of a program
run. An [`AnnotationFormat`](../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/annotation/AnnotationFormat.scala)`[S, A]`
is a sealed singleton like an interaction format: a stable name (`ProgramTrace`), the codec of its value `A` and how
parts build it (`empty`, `append`). It is typed by the state it annotates, so one format serves every interaction
format with that state; each interaction format lists the annotation formats its histories may hold
(`annotationFormats`, e.g. `ProgramTrace` for the four program formats), and histories reject others when built or
read. An interaction configures at most one
[`WorkbookInteractionAnnotator`](../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/annotation/Annotation.scala)
per format in `annotationElements`; it generates the value with the execution context, reports parts and can be
cancelled. Like a grader, it has a `FeedbackRunningBehavior`: the controller annotates a changed answer (or one whose
importance changed) when the behaviour allows, reusing a recorded or running annotation. `maxConcurrentRuns` bounds its runs
in a session: starting another stops the oldest, which is recorded as stopped.

`FeedbackControl` handles annotations like grading and hints: `getOrCalculateAnnotation(format, force, request)` joins a
running request or reuses the recorded result unless forced, records `AnnotationRequestedEvent`, keeps parts in a
[`StreamedResults`](../modules/core/shared/src/main/scala/it/evadid/workbook/control/StreamedResults.scala) buffer
and records `AnnotationGeneratedEvent` with an `AnnotationRecord` (`Completed`, `Stopped` with the parts so far, or
`Failed` with its reason). Parts never enter the history. `getCurrentStateOfAnnotation` and
`InteractionSignals.annotationSignal` show the buffer while a request runs in this session and the history
otherwise (`Requested`, `Running`, `Generated`). `stopAnnotation` stops a run. Runs of an earlier answer continue
after a change and are recorded for that answer; runs of a previous session continue but record nothing into the new
one. `StreamedResults` is generic, so hints can adopt it once they stream.

An [`AnnotationRequest`](../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/annotation/Annotation.scala)
says what a request asks besides the answer: `OfAnswer` (the default; automatic runs), or `RunMain(path)`, a program
run from a chosen main method. Requests are not saved; the format decides whether a recorded value answers one
(`AnnotationFormat.answers`: a `ProgramTrace` records the main method it ran, from the run's start (`empty(state,
request)`), for a plain Run the program's first main method; `None` only for programs without one: Python module code,
Snap and block programs). A request that the latest record (completion wins a time tie) does
not answer generates anew, and starting it stops a running annotation of the same answer for another request.
`cleanedHistory` drops stopped and failed records that a completed one of the same answer, format and request
supersedes (`AnnotationFormat.sameRequest`: runs of the same main method); those of other requests stay.

## Verification

[`InteractionHistoryJsonSpec`](../modules/core/shared/src/test/scala/it/evadid/workbook/sync/model/InteractionHistoryJsonSpec.scala)
checks JSON/MessagePack envelope round trips for every format, populated answer and
feedback histories, heterogeneous sequences, timestamp precision and malformed inputs.

```sh
sbt 'coreJVM/testOnly *InteractionHistoryJsonSpec' 'coreJS/testOnly *InteractionHistoryJsonSpec'
```
