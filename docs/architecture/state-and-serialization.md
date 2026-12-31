# State, bindings and serialization

The saved answer is the source of truth. Its type, transitions, validation and codecs live in `modules/core/shared`,
so browser, worker and JVM code share one contract. Client-only `Var`s hold transient UI state (focus, selection,
invalid drafts); they are not a second answer store. Layers: [interaction architecture](workbook-interaction-architecture.md).

## Rules for persisted data

- **No legacy data.** When a saved schema changes, existing records are removed and only the current format is written and read: no migration readers, adapters for earlier formats, old field/tag aliases or backward-compatible payloads. The one exception is data written by the DEPLOYED_FOR_GDP_DO_NOT_CHANGE version, read by `GdpDeployedProgram` and `GdpDeployedData` only after the current reader fails and written again in the current format; add no such readers for other schemas ([details](#data-written-by-the-deployed_for_gdp_do_not_change-version)).
- Persisted names (formats, element types, `$type` tags and enum values, grader types) are explicit literals, not class names. Enum cases and sealed singletons carry theirs in `@key` with `derives ReadWriter`; a `PersistedNames` registry only where a name is looked up outside a codec or the values are not sealed singletons ([where names live](interaction-formats-and-histories.md#current-wire-format)). `PersistedHistorySnapshotSpec` and `PersistedRecordSnapshotSpec` pin the saved formats.
- Points in time are `Instant`s, written only as `DefaultSerializer.instantText` (nine-digit ISO 8601 UTC, also in
  database columns); convert to `LocalDateTime` only for display (`InfoUtil.localDateTime`) or zone-less boundaries
  such as ZIP entries. Shown and file-name forms come only from `InfoUtil` (`datetimeFormattedForHumans`,
  `datetimeFormattedInFull`, `downloadName`); no other code defines a date pattern. Browser code names no time zones, so
  no time zone database is bundled.
- Element IDs (of workbooks, sections and elements, and every reference to one) have one type,
  [`ElementId`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/ElementId.scala), an opaque
  type over the ID text that is written exactly like a string, also as a JSON object key. IDs in code are written
  `ElementId("…")`; `id.text` gives the text where a string is needed (keys, DOM attributes, file names).
- Catch malformed or unsupported data at storage boundaries and discard the affected record without crashing or clearing
  unrelated data.
- History APIs carry `[F <: InteractionFormat]`; formats are sealed singletons serialized by a stable name, independent
  of workbook definitions and element IDs, and own the state, feedback, event and history codecs. Use
  `InteractionFormat.State[F]`, `Grading[F]`, `Scaffolding[F]`, not generic projections such as
  `F#InteractionStateType`. Exercise-specific constraints belong in `WorkbookInteractionElement.validateState`, not the
  codec. Transport and persisted histories use `InteractionHistoryJson(format, historyJson)`; never infer a format from
  an element ID or rebuild histories from raw JSON ([interaction formats](interaction-formats-and-histories.md)).
- History reads use only `fetch-history-information-request` (`HistoryRequest`, answered by `HistoryInformation.answer`),
  with no second command or fallback. The database has one setup script, `deployment/database/setup.sql`, which rejects
  nonempty databases ([history synchronization](history-storage-and-synchronization.md)).

## Changing client state

- All changing client application, editor and lifecycle state — counters, request identities and native handles
  included, rendered or not — lives in `val`-bound Airstream `Var[T]`s, read with `now()` and changed with
  `set`/`update`. No Scala `var` fields, captured mutable locals or `val`s holding mutable collections.
- Values inside a `Var` are immutable; derive others through signals instead of duplicating state. Temporary
  calculations stay immutable (maps, folds, tail recursion).
- A `Var` write inside an Airstream observer is queued in a child transaction, so an immediate `now()` may still see
  the old value. Commands that flush a native draft and then read several Vars (tab navigation, Run) start through the
  Scala.js execution queue after the click transaction (event ordering, not a background thread).
- Shared core stays free of Airstream: its models and transitions are immutable and platform independent. Native
  browser/editor APIs own their internal state; Scala keeps their handles in `Var`s and releases them with the owning
  lifecycle.

```scala
private val requestGeneration = Var(0L)

def invalidate(): Unit = requestGeneration.update(_ + 1)
val canRun = answer.signal.map(_.nonEmpty)
```

## Shared State and browser Var

`State[T]` and `ObservableValue[T]` are shared; `Var`, `Signal` and DOM bindings are JavaScript only. The bridge is
[StateHelper.scala](../../modules/core/js/src/main/scala/it/evadid/core/datastructures/state/StateHelper.scala):
`fromAirstreamVarToState(var, owner)` adapts the original store without mirroring it; functional updates (also through
`State.biMap`) compose in the Var's transaction queue; releasing the owner detaches observations. Core `State`
transitions are synchronous.

A renderer obtains a bound `Var` with `fullInfo.interactions.boundVar(element, importance)`, usually through
`AnswerBinding.page` (see the [renderer boundary](workbook-interaction-architecture.md#renderer-and-editor-boundary)). It is a deduplicated view of the
page's answers: it reads the element's current answer, records each write as a user change and observes only while its
signal has observers, so creating one per mount leaks nothing. Pass the same `Var` to the editor and observe its signal
for previews; prefer `text <--`, `child <--`, `children <--` and mount-owned subscriptions:

```scala
def observedAnswer(answer: Var[String]): Element = div(
  onMountBind(_ => answer.signal --> (value => org.scalajs.dom.console.log(value)))
)
```

`FullInfo` is the client context: `HomepageControl` owns `Var[HomepageInfo]` (workbook, user, display, language), the
core `InteractionController` owns the answers (`InteractionInfo`) in a core `State`, and `HomepageState` performs
changes concerning both. Renderers read answers through `InteractionSignals` and `fullInfo.signals`; standalone editors
receive their value, configuration and services instead of the global context.

## Two-way views and external editors

Use `bimap` when both conversions express a valid view of the same value:

```scala
def pythonView(program: Var[ProgrammingStateTextBased.SingleModule], libraries: Set[BeDependency]): Var[String] =
  program.bimap(_.text)(code => ProgrammingStateTextBased.readModule(code, Python, libraries))
```

Eva converts the central answer before replacing its editor; there are no retained inactive drafts or separate edit
events ([Eva programming state](eva-editor.md)). Every Var change means the same: observe its signal
rather than adding listener arguments (`onStateEdited`, `handleFunctionInput`), and store no second answer or
synchronization baseline to classify edits versus restorations. Native adapters may compare against their live
document to avoid redraws.

## Fingerprints and canonical codecs

An answer's fingerprint (`InteractionFormat.referenceOf`) is `ContentIdentity.key` of the JSON its format's codec
writes: SHA-256 of the text with sorted object members and ECMAScript number notation, identical on JVM and browser and
across runs. Never derive it from `toString`, identity or iteration order. It identifies the stored representation, not
semantic equivalence; formats keep it per answer in an `EvaDataCache`. upickle writes a `Set` or non-text-keyed map
in iteration order, so types holding one put a canonical codec beside their derived codec
(`DefaultSerializer.canonicalSet`/`canonicalMap`, ordered by the items' JSON; item codecs are explicit arguments):

```scala
private given ReadWriter[Set[Int]] = DefaultSerializer.canonicalSet(readwriter[Int])
```

A value that is loaded or computed asynchronously is a
[`Loadable`](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/state/Loadable.scala) (`Pending`,
`Ready`, `Failed` with a `SerializedException` that keeps its `FailureCause`), held in a `Var`/`Signal` or `State` like
any other value; there is no separate container for asynchronous data.
[`LoadableSignals`](../../modules/core/js/src/main/scala/it/evadid/core/datastructures/state/LoadableSignals.scala)
builds it from a future (`fromFuture`), follows the latest of changing requests so that a superseded result is never
shown (`latestOf`), and keeps the last ready view while the next is pending (`lastReady`). A view that keeps showing
an earlier result while the current state has none reads a `LatestResult` instead (`latestResultOf`,
[latest results while typing](../project/latest-results-while-typing.md)). Feedback on answers has its
own recorded lifecycle (`FeedbackState`); it shares only the failure cause.

## Answer state and sessions

Interactions are stateless exercise definitions. The answers of one sync context (program, workbook, user) form one
immutable [`InteractionInfo`](../../modules/core/shared/src/main/scala/it/evadid/workbook/model/InteractionInfo.scala):
per interaction its `InteractionHistory[F]` and what each destination is known to hold, plus the `SyncConnection`
(destinations, credentials, execution context) and a session identity. An interaction belongs to it by serialization
key and instance; another instance under the same key reads its default answer and its writes are ignored.

- **Recorded history and history with default.** An entry
  ([`InteractionEntry`](../../modules/core/shared/src/main/scala/it/evadid/workbook/model/InteractionEntry.scala)) holds
  only recorded events (`history`); synchronization reads and writes it. `historyWithDefault` derives from it the
  exercise's default answer while it holds no answer, so rendering, navigation and feedback always have a current
  answer, also before the stores have answered; `InteractionInfo.historyOf` and `InteractionSignals` serve it.
  Transitions run on the history with default and record what they add without the derived default, so a page that
  loads stores nothing. `InteractionEntry.defaultEvent` is the one default answer: `DEFAULT`, at the epoch, with an ID
  named by the interaction and its default value (`EventId.named`), so deriving it again yields the same event and a
  changed default another one. `DEFAULT` marks only this generated start value; a reset the learner asks for is an
  explicit `AnswerRestoredEvent` ([resetting answers](history-storage-and-synchronization.md#resetting-answers)).

- [`InteractionController`](../../modules/core/shared/src/main/scala/it/evadid/workbook/control/InteractionController.scala)
  makes every change as a pure transition of its core `State` and owns the session's feedback computations; its
  [`sync`](../../modules/core/shared/src/main/scala/it/evadid/workbook/control/InteractionSync.scala) owns the sync phases
  and pending stores.
- Effects follow the observed change: a changed history is stored through the injected scheduler (the client defers to
  the next task, so an answer and its grading starts share one store); a changed answer runs the graders that run
  automatically for its importance.
- The client adds only Airstream views
  ([`InteractionSignals`](../../modules/core/js/src/main/scala/it/evadid/workbook/control/InteractionSignals.scala)) and
  window listeners that send pending stores when the page is hidden.

`HomepageState` forwards page changes in a fixed order: send pending stores, select user/credentials/workbook, let the
answers follow the page's `InteractionScope`, read everything. Several switches in one transaction bind the final page.

| Scope after the change | Answers |
| --- | --- |
| Same context and interaction instances | kept; a user or credential change reconnects them, forgetting what removed destinations held |
| Anything else | a new session with default answers |

A replaced session keeps its own connection: its pending writes finish there, its feedback is dropped and its reads
never reach the new state. Resetting is described in [resetting answers](history-storage-and-synchronization.md#resetting-answers).

`boundVar(element, relevance)` chooses the importance of each edit; typing editors publish after a pause
([Eva](eva-editor.md)). Importance is neither a debounce interval nor a persistence guarantee:

| Importance | Meaning |
| --- | --- |
| `DEFAULT` | Initial answer |
| `TEMPORARY` | Transient edit (mid-word typing; an opened Python answer [put in definition order](structure-editor-drafts-and-commits.md#commits)) or in-progress feedback |
| `MINOR` | Intermediate edit |
| `MAJOR` | Significant edit or completed feedback |

Cleanup is part of the [event contract](interaction-formats-and-histories.md#event-contract); transmission is chosen by the
[sync strategies](history-storage-and-synchronization.md#binding-and-event-flow).

Grading and hints run through `interactions.feedback(element)` ([Gradings](interaction-formats-and-histories.md#gradings)). The history is the record of feedback: statuses
are read from it; starts and results are published into it while it holds their answer. A request joins a pending
request for the same answer; otherwise it runs the graders without a completed result (and, when forced, those whose
result asks for a retry). A start read from another device marks the answer pending without blocking local grading.
Session results are reused after `resetLocalHistory`; a new session starts without them, and a running request keeps
the execution context it started with (backend token, LLM settings).

## Synchronization boundary

Renderers update their bound value; the observed change schedules the store. To await all destinations:

```scala
def syncWorkbook(fullInfo: FullInfo): Future[Unit] = fullInfo.interactions.sync.ensureSynced()
```

`ensureSynced` fetches and stores with forced flushes after the current transaction; read failures still let pending
writes run, then fail the future. Details: [history storage and synchronization](history-storage-and-synchronization.md).

## Codecs

Only types crossing a [serialization boundary](serialization-boundaries.md) have codecs. History logic works on typed
events, never JSON fields; element definitions: [session data](session-data-serialization.md). Current schemas are
strict: no migration readers or aliases, with one requested exception, data written by the
DEPLOYED_FOR_GDP_DO_NOT_CHANGE version.

A copied answer (the History row's copy and paste) is text in an envelope, `{"format", "task", "answer"}`: the format's
name, the interaction's element id and the answer as its format writes it (`InteractionFormat.Codecs.answerText`).
`Codecs.readAnswer` reads it for a task as `CopiedAnswer`: this task's answer, another task's answer in the same
format (pasted only after a second click), or none (other text, another format, an answer the format cannot read).

### Data written by the DEPLOYED_FOR_GDP_DO_NOT_CHANGE version

That version (branch `DEPLOYED_FOR_GDP_DO_NOT_CHANGE`, commit `9df5fe916`) served only the Monks workbook
(`CreateMonksWorkbook`; no other workbook ran, so no chats or LLM text feedback were saved; histories keyed by program `edusquirrel`, scenario `MonksWorkbook`, `<elementId>_history`;
element IDs unchanged). [`GdpDeployedProgram`](../../modules/core/shared/src/main/scala/it/evadid/vm/state/GdpDeployedProgram.scala) (programs)
and [`GdpDeployedData`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/GdpDeployedData.scala) (other records, sessions)
have one reader per record kind whose schema changed; each runs only after the current reader fails, and only the
current format is written. Current codecs read the rest unchanged.

| Record | Handling |
| --- | --- |
| Answers (`ProgrammingState`, saved with `usesDependencies`) | A `PseudoProgrammingState` of `GdpDeployedProgram.DeployedAnswer`: plain program text (Java classes, Python classes and module code joined as that version did; Snap project XML with type headers) or a block tree, libraries, and that version's fingerprint as hash. Rewritten as `{"$type":"Pseudo",…,"convertible":{"$type":"GdpDeployedAnswer",…}}`. Converted only when the student asks (Eva's dialog, save) by `ProgrammingStateConverter.convert` from the text: the text is kept, the current construction decides structure (owners, main); Snap type headers become meta information; a block tree converts to Java, which always has a main class. Eva sets the workbook's language to a converted answer's, so reopening does not convert it again. Graders and runs read the conversion (`ProgrammingState.readable`) without writing it. |
| Format names of formats merged since (`TurtleRecreateShapeInteractionFormat`, `MatchingInteractionFormat`, …) | Read as the current format (`GdpDeployedData.format`, through `InteractionFormat.fromName`, which every store and codec uses), the answers by that format's reader there; written under the current name. |
| Withdrawn libraries (`IeeeDivide`, …) | Left out, as in every program's libraries (`KnownDependencies`). |
| Slideshow answers (`{"allPanels":…,"events":…}`, the navigation up to the answer) | The slide the answer showed (`GdpDeployedData.slideshowState`): the latest navigation's target, else the first slide. Each navigation wrote an answer, so the history keeps every slide shown. Feedback finds the answer by the key of its JSON as written. |
| Runs (`AnnotationRequestedEvent`, `AnnotationGeneratedEvent`) | Not read: left out like any event of a withdrawn schema; runs are not saved, a program runs again when asked. |
| Hints (`ScaffoldingStartedEvent`, `ScaffoldingCompletedEvent`) | Not read: left out like any event of a withdrawn schema; a hint is requested again. |
| Gradings (`GradingStartedEvent`, `GradingCompletedEvent`) | Not read: left out like any event of a withdrawn schema; the answer is graded again. |
| Feedback | Refers to answers by that version's fingerprint (programs: printed text; others: key of their JSON as written, sets in that version's order). Programs' pseudo states carry it; other formats keep it as `AnswerChangedEvent.gdpDeployedReference` where it differs, resolved by `InteractionHistory.stateOf`. |
| Browser histories (IndexedDB store `variableHistoryStore`, one record per context) | Imported into the current event store when it opens, then that store is deleted (`LocalIndexedDbEventStore.importPrevious`); an unreadable record is dropped with a warning. |
| Session files | The deployed workbook copy is ignored; the session continues in the current Monks workbook (`GdpDeployedData.session`, used by `UserSessionControl`). |

Tests: `GdpDeployedDataSpec` (core) and
`GdpDeployedSessionSpec` (client) read that version's references and samples in
[`gdp-deployed`](../../modules/core/shared/src/test/resources/gdp-deployed) (the Monks session sample holds synthetic
program histories and excerpts of an anonymised deployed session); `gdp-deployed-answer.browser.test.mjs` continues it
in the Monks page.
