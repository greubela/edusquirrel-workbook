# To-do: history metadata in memory, contents only where needed

Status: **wanted**, design not started.

Every history is held in memory with the full content of all its events. Programming states can grow large and change
often, so long editing makes these histories heavy. Wanted: all event metadata
([`EventMetadata`](../../modules/core/shared/src/main/scala/it/evadid/workbook/history/events/EventMetadata.scala),
already used by synchronization) stays in memory; contents only for a selection, e.g. always the latest answer with
its feedback, everything of the current section and everything not yet confirmed by a store.

Starting points for the design:

- The current answer is always held and read through `State` and derived signals, so it stays synchronous.
- Value comparisons over older answers (`FeedbackControl`, the history cleanup, `EventSyncStrategy`) need only the
  answer's state reference, which the metadata could carry.
- Reading older contents is needed only on demand and can be asynchronous: answer navigation (the target of back and
  forward), `GradingEvidence` (graders that see all given answers), submissions and exports (load everything first).
- Contents would be cached through `EvaDataCache`, not a custom cache.
- Measure first with a long programming history: memory and startup time.
