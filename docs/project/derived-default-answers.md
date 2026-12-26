# Default answers derived, not stored on every load

Status: **design**, decisions recorded below.

Every history starts with the exercise's default answer (`UpdateImportance.DEFAULT`), so that rendering, navigation
and everything else that expects a current answer always has one, also before the stores have answered. Today
[`InteractionEntry.defaultHistory`](../../modules/core/shared/src/main/scala/it/evadid/workbook/model/InteractionEntry.scala)
puts it into the history as an event with a random `EventId` and `Instant.now()` on every load, so to the stores it is a
new event each time:
[`LocalIndexedDbEventStore`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/syncDestination/LocalIndexedDbEventStore.scala)
decodes, merges and writes the stored events of every exercise again (37 writes on a reload of the embroidery
workbook, about 0.5–1 s of main thread), and each history gains one more default event per load.

## Rules

1. **Two views of one history.** An entry holds its *recorded* history: only events that were really recorded (answers,
   feedback, resets). Its *history with default* is derived from it in core: the recorded history plus the default
   answer where the recorded one holds no answer of its own. Both live in the same place: the entry (in the
   central `InteractionInfo` state) holds only the recorded history, and the history with default is a derived value of
   that entry, never a second stored state that could diverge. The derivation lives in one place, not in each consumer.
2. **Who reads which.** Rendering, navigation, grading targets and everything that expects a current answer read the
   history with default (today's `InteractionInfo.historyOf`, `currentStateOf`, `navigationOf`). Synchronization (the
   cache writer, `RemoteHistoryCache`, the stores) reads only the recorded history, so the default never reaches a
   store on its own.
3. **Derived at the infrastructure level.** In the client, `InteractionSignals` exposes both as derived signals
   (`map` + `distinct`), so a consumer subscribes to the one it needs; no consumer checks event by event whether an
   event is a default.
4. **One default event.** The default answer is built by one function with a fixed `EventId` derived from the
   interaction's serialization key and the serialized default value (a name-based UUID, as `EventId` requires a
   canonical UUID), so deriving it twice yields the same event and nothing changes between derivations. Today two
   places build it (`InteractionEntry.defaultHistory` with `Instant.now()`, `InteractionInfo.currentStateOf`'s fallback
   with `Instant.MIN`).
5. **DEFAULT means initial.** `UpdateImportance.DEFAULT` marks only the automatically generated start value; technical
   intermediate versions are `TEMPORARY`. A reset the learner asks for is an explicit event: it stays the
   `AnswerRestoredEvent` without `restoredFrom` with importance `MAJOR` that `InteractionController.resetAllToDefaults`
   records. `InteractionController.resetLocalHistory`, which replaces a history with a new default history and is
   called only by tests, is removed; those tests use `resetAllToDefaults`.
6. **No new format.** Stored records keep their format; random-ID defaults already saved stay as they are (no
   migration) and are ordinary recorded events.

## Decisions

- **D1: The first opening is not recorded separately.** A current answer must exist from the moment the workbook is
  open (rendering and other listeners rely on it); the history with default guarantees that. That a stored default
  showed the first opening was a side effect, not a requirement, so the derived default carries a fixed time
  (`Instant.MIN`, as the fallback today) and the history with default never changes on its own. Recording visits
  (e.g. a workbook-level history of "opened" events) would be a separate design.

## What it touches

- core: `InteractionEntry` (recorded history, history with default, the one default event), `InteractionInfo` (reads
  the history with default), `RemoteHistoryCache` usage in `InteractionSync` (reads the recorded history),
  `InteractionController` (removes `resetLocalHistory`), `EventId` (name-based IDs;
  `java.util.UUID.nameUUIDFromBytes` needs MD5, so the hash must work in Scala.js too).
- client: `InteractionSignals` (two derived signals).
- tests: core specs of the history rules (loading does not store anything new; the history with default always has a
  current answer); `PersistedHistorySnapshotSpec` stays unchanged since the format does not change.
