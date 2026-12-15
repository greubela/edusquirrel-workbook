# History storage and synchronization

Histories use typed events in the self-describing `InteractionHistoryJson(format, historyJson)` envelope; servers decode
each entry through its `InteractionFormat`, independently of workbook definitions or element registries. Formats and
event semantics: [interaction formats](../interaction-format.md).

## Classes and ownership

| Class | Responsibility |
| --- | --- |
| [HomepageState](../../modules/client/src/main/scala/it/evadid/homepage/control/change/HomepageState.scala) | Orders user, credential and workbook changes across the page and answer controls |
| [InteractionController](../../modules/core/shared/src/main/scala/it/evadid/workbook/control/InteractionController.scala) | Transitions of the answers (`InteractionInfo`), session-scoped results |
| [InteractionSync](../../modules/core/shared/src/main/scala/it/evadid/workbook/control/InteractionSync.scala) (`controller.sync`) | Deferred per-session stores, batched store/read phases |
| [RemoteHistoryCache](../../modules/core/shared/src/main/scala/it/evadid/core/datastructures/storage/remote/RemoteHistoryCache.scala) | Store/read logic over an immutable `CacheState`: local history, per-destination known [`EventMetadata`](../../modules/core/shared/src/main/scala/it/evadid/workbook/history/events/EventMetadata.scala), cursors and full-comparison times; derives each event's `EventSyncStatus` |
| [FormattedSyncDestination](../../modules/core/shared/src/main/scala/it/evadid/workbook/sync/FormattedSyncDestination.scala) | Typed histories to/from envelopes at a destination |
| [BufferedSyncDestinationHandler](../../modules/core/shared/src/main/scala/it/evadid/workbook/sync/destination/BufferedSyncDestinationHandler.scala) | Merges queued deltas per context, serializes batches, gives each caller the confirmations of its own events |
| [DatabaseSyncViaBackendServerHandler](../../modules/client/src/main/scala/it/evadid/homepage/workbook/syncDestination/DatabaseSyncViaBackendServerHandler.scala) | Sends database commands with captured credentials and connection configuration |
| [BackendCommandHandler](../../modules/server/src/main/scala/it/evadid/server/commands/BackendCommandHandler.scala) | Decodes typed requests; `OwnRecords(_.ownerUserIds)` authorizes every context |
| [Server history storage](../../modules/server/src/main/scala/it/evadid/server/database/history/) | `HistoryDatabase.run` dispatches to the layout; `HistorySql` owns transactions, row identity and constant SQL; [`SqlStatements`](../../modules/server/src/main/scala/it/evadid/server/database/SqlStatements.scala) binds typed parameters |

Each interaction's entry in `InteractionInfo` holds its `CacheState`; see
[answer state](../state-and-serialization.md#answer-state-and-sessions).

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

`EventSyncStrategy` selects transmissions, never retention or pruning:

| Strategy | Sends | Default for |
| --- | --- | --- |
| `SYNC_EVERYTHING` | all missing events, TEMPORARY included | |
| `SYNC_MAJOR` | major answers plus the latest non-TEMPORARY answer, with all their feedback | both backend layouts |
| `SYNC_LAST` | the latest answer with all its feedback | local IndexedDB |

Other importance strategies filter individual events; latest/count strategies keep timestamp ties and `Since`
includes its boundary. Stores union events and apply `cleanedHistory()`; IndexedDB merges in one read-write
transaction. Malformed local records are excluded individually; malformed backend requests or stored events fail
explicitly.

### Known events, reads and cost

- A destination is tracked by the events it is known to hold, as `EventMetadata` (ID, time, kind, importance): those
  a read reported or returned, and those a committed write acknowledged
  ([`SyncSuccess[T]`](../../modules/core/shared/src/main/scala/it/evadid/workbook/sync/SyncSuccess.scala) names added,
  changed, unchanged and removed elements; a requested write alone is no evidence). Per destination, an event is
  `Synced` (local and confirmed), `LocalOnly` or `RemoteOnly`; nothing is stored as status. A store sends the strategy's
  selection minus known events; failed or unacknowledged writes are resent. A read event whose ID names different local
  content is discarded.
- A read (`RemoteHistoryCache.refresh`) is a `HistoryRequest` of `HistoryQuery`s and lists every destination in
  parallel: `AllKnown` when the destination's last full comparison is older than the bound (five minutes for a poll),
  else `StoredSince` its `RemoteCursor`. The `HistoryResponse` carries content (`historyOnlyLatest`, `full`), events
  known only by `metadataOnly`, and new cursors; the destination decides how much content it sends. Content of events
  that are only reported is then asked for with `Details`, once, from the first destination in configuration order
  that reports them; a destination that fails leaves them to the next. Events the local history discarded (cleaned
  TEMPORARY or default answers) are not asked for again. Read failures do not suppress healthy writes. A replaced
  binding runs its pending stores before its final flush.
- The sync icon commits the current answer as MAJOR, stores, flushes and reads. It shows synchronized once the latest
  answer and all its feedback (pending included) are held; under `SYNC_MAJOR` a TEMPORARY latest answer stays
  unsynchronized until committed.
- A long history costs once, when read: an envelope decodes once (`InteractionHistoryJson.toTyped`) and keeps its
  events' JSON for merged or selected envelopes, which render only new events. Local records are kept by text
  (`SyncDestinationHistoryHandler.fromBasic`); a record read in the deployed GdP schema is rewritten in the current
  format by its first store. `cleanedHistory()` and `mergeWith` return the history itself when unchanged.

## Storage layouts

| Layout | Representation | Trade-off |
| --- | --- | --- |
| `BlobHistoryStorage` / `BlobFormat` | One format name and complete history JSON in `blob_history` per context | Simple; merges lock and decode the whole history, ranges filter decoded events |
| `RelationalHistoryStorage` / `RelationalFormat` | Format metadata on `sync_context_id`; separate answer, grading, scaffolding and annotation event rows (`annotation_event` names its `annotation_format`) | More tables and writes; indexed ranges fetch feedback without its answer |

- Identity is `(programId, scenarioId, userId, keyForSerialisation)`; exercise IDs are the keys (case and trailing
  spaces significant; a new ID is a new exercise). The format is metadata: a store under another format replaces the
  record, even if the schemas match. Numeric row IDs stay on the server.
- Both layouts confirm a replayed equal event as unchanged and reject different content under a stored ID; relational
  rows are unique per `(sync_id, event_id)`. Timestamps are never adjusted for uniqueness. Events without an ID are
  unsupported. Storage only grows; there is no deletion or retention policy.
- Rows the deployed GdP version wrote decode through `GdpDeployedData` and compare equal to their events sent back:
  relational rows keep that JSON, a blob merge rewrites the history in the current format, neither adds rows
  (`HistoryStatementsSpec`).
- Both layouts decode through the declared format; JDBC bindings accept only `String | Long`.
  `DatabaseHistoryFormat.tables` declares typed `DatabaseTable`/`DatabaseColumn`/`MySqlType`s checked against
  [setup.sql](../../deployment/database/setup.sql), which initializes empty databases only and never alters tables.

### Timestamp representation

`timestamp_nano` (and the log and token time columns) store `DefaultSerializer.instantText`: ISO 8601 UTC with exactly
nine fractional digits, e.g. `2026-11-18T12:00:00.123456789Z` (MySQL `DATETIME` has only six). Its binary text index
serves range queries; there is no `timestamp_millies` or epoch encoding. Four-digit years sort chronologically;
signed/expanded years use safe SQL candidate bounds plus typed filtering. `Instant.MIN` and `MAX` are open read
bounds. Reads verify the text against the serialized event.

## Bulk writes and range reads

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

The sole read command is `fetch-events-from-db-request` with inclusive bounds (complete reads: `Instant.MIN`/`MAX`);
selection precedes the window. Buffered reads sharing a context and strategy query the union once and clip each
caller's result.

`/executeCommand` accepts JSON or gzip up to a decoded body of 100 MiB (`HttpApi.maxCommandBodyBytes`); CORS allows
`Content-Encoding`, `Authorization` and `Content-Type`. Errors keep their failure envelope; SQL diagnostics omit bound
values and credentials.

## Resetting answers

The user menu's "reset all answers" (menu opened with Shift) calls `InteractionController.resetAllToDefaults`: each
exercise's default becomes a new MAJOR answer, stored like any other; nothing is deleted. Large editors bring their own
history buttons (Eva's console: reset, back, forward, latest; `InteractionController.navigate`): a reset returns that
exercise to its default as a new MINOR answer, unless it already is the default. The backend still offers
`reset-user-histories-in-db-request`, but the client does not send it.

## Verification

`HomepageStateSpec` covers production buffers and HTTP adaptation (switches, A → B → A, delayed results, confirmation
isolation, reset); `InteractionGradingConcurrencySpec` grading while answers change; `RemoteHistoryCacheSpec` and
`BufferedSyncDestinationHandlerSpec` cache and batch contracts. `HistoryStatementsSpec` checks, against a scripted
JDBC connection, the statements and bound values both layouts send (mixed-format batches, format replacement, event
deduplication, range bounds, deletes) and how they read rows back (corruption, deployed GdP rows).
`InteractionHistoryMysqlSpec` keeps what needs MySQL itself: the HTTP commands end to end with authorization,
rollback, the text order of timestamps, exact matching under the collations, row locks and schema inspection.

```sh
sbt 'client/testOnly *HomepageStateSpec'
sbt 'server/testOnly *HistoryStatementsSpec'
sbt 'coreJVM/testOnly *InteractionControllerSpec *InteractionGradingConcurrencySpec *RemoteHistoryCacheSpec *BufferedSyncDestinationHandlerSpec'
# Only against the disposable localhost edusquirrel_account_test database:
sbt 'server / MysqlIntegration / test'
```

See [setup and connection configuration](README.md) and the [test guide](../core-package-unit-tests.md).
