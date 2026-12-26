# Default answers derived, not stored on every load

Status: **design**, open decisions below.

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
   answer where the recorded one holds no answer of its own. The derivation lives in one place (next to
   `InteractionEntry`), not in each consumer.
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

## Open decisions

- **D1: Recording the first opening.** With rules 1–2 the default is not stored, so the time of the first opening is
  not recorded either.
  - (a) Not recorded; the derived default carries a fixed time (`Instant.MIN`, as the fallback today), so the history
    with default never changes on its own.
  - (b) Recorded once: after the stores have answered and no default event with the fixed ID was loaded, the default
    event is added to the recorded history with the current time and stored once. Two devices opening first record
    the same ID with two times. Merging two default events is allowed, but today's cleanup
    (`InteractionHistory.retained`, run by `InteractionHistoryJson.merge`) keeps the *latest* default, which would lose
    the first opening, and events with one ID and two times are rejected before the cleanup
    ([`InteractionEvents`](../../modules/core/shared/src/main/scala/it/evadid/workbook/history/events/InteractionEvents.scala));
    both would change to keep the earliest default.
  - (c) Recorded as its own information (e.g. an "opened" record of the session), not as an answer; a separate design.

## What it touches

- core: `InteractionEntry` (recorded history, history with default, the one default event), `InteractionInfo` (reads
  the history with default), `RemoteHistoryCache` usage in `InteractionSync` (reads the recorded history),
  `InteractionController` (removes `resetLocalHistory`), `EventId` (name-based IDs;
  `java.util.UUID.nameUUIDFromBytes` needs MD5, so the hash must work in Scala.js too).
- client: `InteractionSignals` (two derived signals).
- tests: core specs of the history rules (loading does not store anything new; the history with default always has a
  current answer); `PersistedHistorySnapshotSpec` stays unchanged since the format does not change.
