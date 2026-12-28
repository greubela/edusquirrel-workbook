# History storage and synchronization

Histories use typed events in the self-describing `InteractionHistoryJson(format, historyJson)` envelope; servers decode
each entry through its `InteractionFormat`, independently of workbook definitions or element registries. Formats and
event semantics: [interaction formats](interaction-formats-and-histories.md).

## Classes and ownership

| Class | Responsibility |
| --- | --- |
| [HomepageState](../../modules/client/src/main/scala/it/evadid/homepage/control/change/HomepageState.scala) | Orders user, credential and workbook changes across the page and answer controls |
| [InteractionController](../../modules/core/shared/src/main/scala/it/evadid/workbook/control/InteractionController.scala) | Transitions of the answers (`InteractionInfo`), session-scoped results |
| [InteractionSync](../../modules/core/shared/src/main/scala/it/evadid/workbook/control/InteractionSync.scala) (`controller.sync`) | Deferred per-session stores, batched store/read phases |
| [RemoteHistoryCache](../../modules/core/shared/src/main/scala/it/evadid/workbook/sync/remote/RemoteHistoryCache.scala) | Store/read logic over an immutable `CacheState`: local history, per-destination known [`EventMetadata`](../../modules/core/shared/src/main/scala/it/evadid/workbook/history/events/EventMetadata.scala), cursors and full-comparison times; derives each event's `EventSyncStatus` |
| [FormattedSyncDestination](../../modules/core/shared/src/main/scala/it/evadid/workbook/sync/FormattedSyncDestination.scala) | Typed histories to/from envelopes at a destination |
| [BufferedSyncDestinationHandler](../../modules/core/shared/src/main/scala/it/evadid/workbook/sync/destination/BufferedSyncDestinationHandler.scala) | Merges queued deltas per context, serializes batches, gives each caller the confirmations of its own events; flushes by its `Flushing`: the server database after 30 s or 30 requests, the local IndexedDB store after the current task (`FullInfo.afterCurrentTask`), so a phase that asks per exercise sends one read or write |
| [DatabaseSyncViaBackendServerHandler](../../modules/client/src/main/scala/it/evadid/homepage/workbook/syncDestination/DatabaseSyncViaBackendServerHandler.scala) | Sends database commands with captured credentials and connection configuration |
| [BackendCommandHandler](../../modules/server/src/main/scala/it/evadid/server/commands/BackendCommandHandler.scala) | Decodes typed requests; `OwnRecords(_.ownerUserIds)` authorizes every context |
| [Server history storage](../../modules/server/src/main/scala/it/evadid/server/database/history) | `HistoryDatabase.run` dispatches to the layout; `HistorySql` owns transactions, row identity and constant SQL; [`SqlStatements`](../../modules/server/src/main/scala/it/evadid/server/database/SqlStatements.scala) binds typed parameters |

Each interaction's entry in `InteractionInfo` holds its `CacheState`; see
[answer state](state-and-serialization.md#answer-state-and-sessions).

## Binding and event flow

1. A history change is observed and its store requested after the current task.
2. The cache computes missing events per destination.
3. A phase registers all requests before flushing shared handlers; buffered futures complete with the actual result
   (awaiting queued work requires a flush).
4. Results apply only to the session they started in and to destinations its connection still uses.

A context change (user, workbook) sends pending stores, then replaces the session; a credential or destination change
reconnects the same session. Both start a full read. Old and new requests may overlap, but a retired session's
requests cannot change its successor.

Backend history commands are `requiresLogin` factories: they run only for a verified account, and the browser's
remote client, which attaches the signed token, fails them locally without a valid token.

### Strategies

A destination's `EventSyncStrategy` follows from its kind (`SyncInformation.strategy`), not from configuration:

| Destination | Strategy | Keeps |
| --- | --- | --- |
| backend layouts | `SYNC_SETTLED`: every non-TEMPORARY answer with its feedback | everything it was sent |
| browser IndexedDB, `KEEP_ALL` (default) | `SYNC_EVERYTHING`: all events, TEMPORARY included | the whole history |
| browser IndexedDB, `KEEP_LAST` | `SYNC_LAST`: the latest answer with all its feedback | only that; older events are lost locally at once |
| browser localStorage | `SYNC_LAST` | only the latest answer |

A TEMPORARY answer reaches a server only once a later answer or the sync icon commits it. Not keeping any answers
locally means configuring no browser destination. A store that keeps only its selection
(`RemoteHistoryReaderWriter.keepsOnlySelection`) is told, with each write, to remove the events it is known to hold
that the local history discarded or no longer selects; events the local history never held are left alone. Servers are
never asked to remove anything automatically; `delete-history-events-request` deletes events by ID on request.

The browser's IndexedDB store
([`LocalIndexedDbEventStore`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/syncDestination/LocalIndexedDbEventStore.scala),
`EvaDidInteractionDB` version 3) holds one record per event in `events` (context, event ID, format, event JSON) and its
`EventMetadata` under the same key in `metadata`, so a write adds or deletes only the events it names, in one
transaction, and reads only the stored events the sent ones name; a read lists a context by its metadata records and
reads only the contents the answer sends in full (`HistoryInformation.contentsNeeded`); an event whose content it
reads and cannot read is left out of the listing too, so that it is not asked for again. Opening a database without
`metadata` describes every stored event once (its JSON is unchanged; an event that cannot be read is dropped with a
warning). Opening it imports the per-context records of the earlier store `variableHistoryStore` event by event and
deletes that store; unreadable records are dropped with a warning. A write takes several tasks (opening, reading, writing), which a page that is
reloaded or closed no longer runs, so until it commits its events are also kept synchronously in `localStorage`
(`EvaDidInteractionDB.unconfirmed…`, one item per record); the next opening writes them first. The editors commit
their drafts when the page is hidden, and the page runs its pending stores then (`FullInfo`), so what was typed last
survives. Writes follow the [format rule](#format-and-conflict-rule) like every store. Malformed local records are
excluded individually ([reading histories](#reading-histories)); malformed backend requests fail explicitly.

### Reading histories

Every history is read by one rule, step by step
([`InteractionFormat.Codecs.readHistory`](../../modules/core/shared/src/main/scala/it/evadid/workbook/abstractions/InteractionFormat.scala)),
whether a store keeps it whole (blob, localStorage), as one record per event (IndexedDB, relational) or it travels
between server and browser:

- First the structure, the array of events under `events.values`. If it cannot be read, the whole history is
  unreadable: a read leaves it out, a write replaces it ([format rule](#format-and-conflict-rule)).
- Then each event on its own. An event that cannot be read (unknown type, missing field, an answer of another type,
  data of a withdrawn schema) is left out and reported as a warning; all other events load. Readable events that
  share an ID with other content still fail the whole history.
- A history sent to be stored must read completely (`InteractionHistoryJson.requireReadable`): a malformed request
  fails explicitly instead of storing less than was sent.
- Unreadable events are not sent and are not known events of any destination. A store that rewrites the whole history
  (blob, localStorage) drops them with its next write; stores with one record per event leave their records, and a
  sent event of the same ID takes its place. Data worth keeping across a schema change is migrated deliberately
  ([no legacy data](state-and-serialization.md#rules-for-persisted-data)).
- The envelope keeps the errors (`InteractionHistoryJson.unreadableEvents`, also of envelopes derived from it); the
  reader of a record reports them: the storage read rule (`readable`), the write rule (`Storing.report`), the
  destination adapter (`FormattedSyncDestination`) and the restore (`InteractionController.restoreHistories`).

### Format and conflict rule

Every store (localStorage, IndexedDB, blob and relational layouts) keeps a sent history by one core rule,
[`InteractionHistoryJson.storing`](../../modules/core/shared/src/main/scala/it/evadid/workbook/sync/model/InteractionHistoryJson.scala).
Rules:

- The format of the workbook element, which the sent history carries, decides; a context's format never changes.
  Stores that do not need the format to store (the blob) store with the format given.
- A stored record that cannot be read in that format (it names another format, e.g. an exercise ID that now names an
  exercise of another kind after a workbook gained an element with automatic IDs, or its structure is malformed) is
  replaced by the sent history and reported as a warning. A single unreadable stored event is left out instead
  ([reading histories](#reading-histories)). Records are not read again in another format: formats with identical
  payloads (text and SQL) must stay apart.
- Events are immutable: where a sent ID names other stored content, the store changes nothing, reports a warning and
  confirms none of the sent events (a no-op, not an error; the server does not roll the batch back). The check is
  `InteractionHistory.mergeWith` (`InteractionEvents`); stores that keep one record per event give the rule only the
  stored events the sent history names.
- A read of another format than the element's is discarded with a warning (`typedAs`).

### Known events, reads and cost

- A destination is tracked by the events it is known to hold, as `EventMetadata` (ID, time, kind, importance, the
  reference of the answer the event belongs to, the answer a restoration returns to): those
  a read reported or returned, and those a committed write acknowledged
  ([`SyncSuccess[T]`](../../modules/core/shared/src/main/scala/it/evadid/workbook/sync/SyncSuccess.scala) names added,
  changed, unchanged and removed elements; a requested write alone is no evidence). Per destination, an event is
  `Synced` (local and confirmed), `LocalOnly` or `RemoteOnly`; nothing is stored as status. A store sends the strategy's
  selection minus known events; failed or unacknowledged writes are resent. The last failed write of a key per
  destination (`DestinationKnowledge.failedWrite`: when, and its `FailureCause`) is kept until a write of that key to
  that destination succeeds; the sync report shows it per place (`InteractionSyncReport.PlaceState`). A read event
  whose ID names different local content is discarded.
- A read (`RemoteHistoryCache.refresh`) is a `HistoryRequest` of `HistoryQuery`s and lists every destination in
  parallel: `AllKnown` when the destination's last full comparison is older than the bound (five minutes for a poll),
  else `StoredSince` its `RemoteCursor`. The `HistoryResponse` carries content (`historyOnlyLatest`, `full`), events
  known only by `metadataOnly`, and new cursors; the destination decides how much content it sends. Content of events
  that are only reported is then asked for with `Details` where the [holding rule](#contents-in-memory) wants it, once,
  from the first destination in configuration order that reports them; a destination that fails leaves them to the
  next. A read phase (`InteractionSync`) first asks, in one batch, only
  for the latest answers with their feedback of keys never listed (`RemoteHistoryCache.readLatest`, `Latest`), which a
  store of one row per event decodes alone; the listing follows in a second batch. Events the local history discarded (cleaned
  TEMPORARY or default answers) are not asked for again. A read's latest answers with their feedback are merged at
  once, so that the page shows them; its other events follow in later tasks (`NextTask`), 200 at a time. Events not yet
  merged are not held locally, so no write removes them. Read failures do not suppress healthy writes. A replaced
  binding runs its pending stores before its final flush.
- The sync icon commits the current answer as MAJOR, stores, flushes and reads. It shows synchronized once the latest
  answer and all its feedback (pending included) are held; at the databases (`SYNC_SETTLED`) a TEMPORARY latest answer stays
  unsynchronized until committed.
- An envelope decodes once (`InteractionHistoryJson.toTyped`) and keeps its events' JSON for merged or selected
  envelopes, which render only new events; the IndexedDB store writes only new events. A localStorage record
  (`SyncDestinationHistoryHandler.fromBasic`) read in the deployed GdP schema is rewritten in the current format by its
  first store. `cleanedHistory()` and `mergeWith` return the history itself when unchanged.

### Contents in memory

Every event of an entry is known by its metadata
(`CacheState.metadataHistory`: the held events and those a destination is known to hold, without discarded ones);
only part of the contents is held. Which part is the one rule
[`HistoryHolding`](../../modules/core/shared/src/main/scala/it/evadid/workbook/history/HistoryHolding.scala):

- Always held: the latest answer and every event a destination still misses (`RemoteHistoryCache.unconfirmed`), so
  that nothing unsent is ever released.
- Wanted besides: the first 2 and the last 20 answers and, where the current answer is a restoration, the 20 steps up
  to the one it restored and the step after it, each with its feedback, so that back and forward find their targets at
  once (without a restoration, back's target is among the last answers). Answers known without a reference (a server of an earlier version)
  are loaded once.
- Released only above 200 held answers for an exercise of the shown section (`InteractionSync.showing`), else above
  50, so that switching sections back and forth reloads nothing. A 300-line program is about 16 KB per answer.
- Applied after every read (`RemoteHistoryCache.hold`), and in idle time (`requestIdleCallback`) after a store and
  after the shown section changes. Released events stay known, so the cleanup and the navigation weigh them
  (`InteractionHistory.cleanedAmong`, `AnswerNavigation.of`); they are not discarded and are loaded again on demand.
- Reading old contents is asynchronous only where all answers are read: graders that read the history
  (`FeedbackTarget.loadAll`), the submitted and the downloaded session (`InteractionSync.loadEverything`). Going back
  to a released answer records the restoration at once by its metadata (`AnswerNavigation.PendingRestoration`) and
  loads its content at once; the shown answer stays until it arrives, and the restoration is stored only then.

## Storage layouts

| Layout | Representation | Trade-off |
| --- | --- | --- |
| `BlobHistoryStorage` / `BlobFormat` | One format name and complete history JSON in `blob_history` per context | Simple fallback; merges and reads decode the whole history, cursors are event times (`HistoryInformation.Stored.byEventTime`) |
| `RelationalHistoryStorage` / `RelationalFormat` | Format metadata on `sync_context_id`; separate answer, grading, scaffolding and annotation event rows (`annotation_event` names its `annotation_format`) | More tables and writes; cursors are row IDs, so a poll finds an event stored late whatever its time |

- Identity is `(programId, scenarioId, userId, keyForSerialisation)`: the `Application` (`edusquirrel` for the
  workbooks, `ultrichDemo` for the feedback demo), the open workbook's `WorkbookId` (`[no workbook]` without one), the
  account's `UserId` and the key. Exercise IDs are the keys (case and trailing
  spaces significant; a new ID is a new exercise). Formats follow the [format rule](#format-and-conflict-rule): a
  blob of another format is replaced, relational events of another format are deleted and the context takes the sent
  format. Numeric row IDs stay on the server, apart from the cursor text.
- Both layouts confirm a replayed equal event as unchanged and leave the stored history unchanged where a sent ID
  names different content; relational rows are unique per `(sync_id, event_id)`. Timestamps are never adjusted for uniqueness. Events without an ID are
  unsupported. Synchronization only inserts. `delete-history-events-request` removes events by ID (account
  deletion, moving a context to another format); nothing sends it automatically, and there are no tombstones.
- Rows the deployed GdP version wrote decode through `GdpDeployedData` and compare equal to their events sent back:
  relational rows keep that JSON, a blob merge rewrites the history in the current format, neither adds rows
  (`HistoryStatementsSpec`).
- Both layouts decode through the declared format; JDBC bindings accept only `String | Long`.
  `DatabaseHistoryFormat.tables` declares typed `DatabaseTable`/`DatabaseColumn`/`MySqlType`s checked against
  [setup.sql](../../deployment/database/setup.sql), which initializes empty databases only and never alters tables.

### Timestamp representation

`timestamp_nano` (and the log and token time columns) store `DefaultSerializer.instantText`: ISO 8601 UTC with exactly
nine fractional digits, e.g. `2026-11-18T12:00:00.123456789Z` (MySQL `DATETIME` has only six). There is no `timestamp_millies`
or epoch encoding. Reads verify the text against the serialized event.

## Bulk writes and reads

Writes use `bulkStoreToDbCommand` (`sync-histories-to-db-request`): a nonempty flush makes one request per
destination, with parallel `syncContexts` and `histories` sequences (entries never merge across interactions). The
backend authorizes every context first; a batch commits atomically, and retrying exact events confirms them as
`elementsUnchanged`. Direct server integrations send typed envelopes (formats may differ):

```scala
def storePair(backend: ExecutionClient, context: UsageContext,
    first: InteractionHistoryJson, second: InteractionHistoryJson)
    (using ExecutionContext): Future[SyncSuccess[EventId]] = {
  val request = SQLCommands.BulkStoreToDbRequest(
    syncContexts = Seq(context.toSyncContext("first_history"), context.toSyncContext("second_history")),
    histories = Seq(first, second), databaseConfig = BackendDatabase, databaseFormat = BlobFormat)
  SQLCommands.bulkStoreToDbCommand.sendCommandTo(backend, request).map(_.result)
}
```

The sole read command is `fetch-history-information-request`: a `HistoryRequest` (`AllKnown`, `StoredSince` a cursor,
`Details` by ID, `Latest` answer with its feedback, plus the latest events the reader holds) and a strategy, answered by `HistoryInformation.answer`, the
one rule of all destinations: listings send the latest answer with its feedback in full and the other events as
metadata, polls and details send their events in full. Buffered reads of one
strategy share one request; each caller receives the part for its keys.

`/executeCommand` accepts JSON or gzip up to a decoded body of 100 MiB (`HttpApi.maxCommandBodyBytes`); CORS allows
`Content-Encoding`, `Authorization` and `Content-Type`. Errors keep their failure envelope; SQL diagnostics omit bound
values and credentials.

## Resetting answers

Every task editor offers history buttons (`AnswerHistory`: reset, back, forward, latest; `InteractionController.navigate`):
a reset returns that exercise to its default as a new MINOR answer, unless it already is the default. The user menu's
"reset all answers" (menu opened with Shift) calls `InteractionController.resetAllToDefaults`, which is that reset for
every exercise at once, stored like any other answer; nothing is deleted. Which answers back and forward step through
is `AnswerNavigation.stepsAmong`, also what `HistoryHolding` keeps around a restoration.

## Verification

`HomepageStateSpec` covers production buffers and HTTP adaptation (switches, A → B → A, delayed results, confirmation
isolation, reset); `InteractionGradingConcurrencySpec` grading while answers change; `RemoteHistoryCacheSpec` and
`BufferedSyncDestinationHandlerSpec` cache and batch contracts. `HistoryStatementsSpec` checks, against a scripted
JDBC connection, the statements and bound values both layouts send (mixed-format batches, ignored formats, event
deduplication, row-ID cursors, deletes) and how they read rows back (corruption, deployed GdP rows).
`InteractionHistoryMysqlSpec` keeps what needs MySQL itself: the HTTP commands end to end with authorization,
rollback, polls by row ID, exact matching under the collations, row locks and schema inspection.

```sh
sbt 'client/testOnly *HomepageStateSpec'
sbt 'server/testOnly *HistoryStatementsSpec'
sbt 'coreJVM/testOnly *InteractionControllerSpec *InteractionGradingConcurrencySpec *RemoteHistoryCacheSpec *BufferedSyncDestinationHandlerSpec'
# Only against the disposable localhost edusquirrel_account_test database:
sbt 'server / MysqlIntegration / test'
```

See [setup and connection configuration](database-setup-and-connections.md) and the [test guide](../workflow/tests.md).
