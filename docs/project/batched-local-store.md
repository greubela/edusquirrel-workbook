# Batched writes and reads of the local store

Status: **design**, open decisions below.

[`InteractionSync`](../../modules/core/shared/src/main/scala/it/evadid/workbook/control/InteractionSync.scala) runs
its phases (read the latest answers, fetch, store) per exercise: `batch` calls one operation per entry, and each sends
its own request to every destination. Destinations that are wrapped in
[`BufferedSyncDestinationHandler`](../../modules/core/shared/src/main/scala/it/evadid/workbook/sync/destination/BufferedSyncDestinationHandler.scala)
(the server database) collect these requests and send one per phase; the local IndexedDB store
([`LocalIndexedDbEventStore`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/syncDestination/LocalIndexedDbEventStore.scala))
is not wrapped (`HomepageInfo.resolveSyncDefinition`), so it opens one transaction per exercise and request. On a reload
of the embroidery workbook that is 117 transactions, 39 of them writing (37 `events` transactions with one `getAll`, one
`delete` and one `put` each), although `storeHistories` and `readHistoryInformation` already take all keys at once and
write them in one transaction.

## Rules

1. **One way to batch.** The local store is wrapped in `BufferedSyncDestinationHandler` like the server database; no
   second batching inside the store.
2. **Local requests leave at the end of their batch.** The server buffer sends after 30 s or 30 requests, so typing
   does not send a request per commit. The local store must not wait that long: until `storeHistories` runs, nothing
   protects a change against closing the page (its `Unconfirmed` copy is made there). So a buffer gets a flush policy,
   and `InteractionSync.batch` ends every batch, forced or not, by flushing the buffers whose policy says "at the end
   of a batch". The server buffer keeps its current policy.
3. **Page hiding stays as it is.** `sendPending` already runs pending stores and force-flushes every buffer.

Expected effect: a reload sends one read per read phase and one write per store phase to IndexedDB instead of one per
exercise. The store still decodes and merges each exercise's records in that one transaction; what
[default answers with a fixed identity](default-answer-identity.md) removes (rewriting the default answers) is
independent and adds to it.

## Open decisions

- **D1: Where the policy lives.** (a) *Recommended:* a parameter of `BufferedSyncDestinationHandler` (flush at the end
  of a batch, or after time and count), chosen in `HomepageInfo.resolveSyncDefinition` for each destination kind.
  (b) A field of the destination definition (like the database definition's `buffered`); that would persist a runtime
  choice in the user configuration and change its saved format, so not recommended.

## What it touches

- core: `BufferedSyncDestinationHandler` (policy), `InteractionSync.batch` (flush at the end of a batch),
  `SyncConnection` (flushing by policy).
- client: `HomepageInfo.resolveSyncDefinition` (wrap the local store).
- tests: the existing core specs of the buffered handler and of `InteractionSync` phases get the end-of-batch flush;
  `LocalIndexedDbEventStoreSpec` is unaffected.
