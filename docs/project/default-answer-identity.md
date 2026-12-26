# Default answers with a fixed identity

Status: **design**, open decisions below.

Every history starts with the exercise's default answer (`UpdateImportance.DEFAULT`). Today
[`InteractionEntry.defaultHistory`](../../modules/core/shared/src/main/scala/it/evadid/workbook/model/InteractionEntry.scala)
builds it on every load with a random `EventId` and `Instant.now()`, so to the stores it is a new event each time:
[`LocalIndexedDbEventStore`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/syncDestination/LocalIndexedDbEventStore.scala)
decodes, merges and writes the stored events of every exercise again (37 writes on a reload of the embroidery
workbook, about 0.5–1 s of main thread), and each history gains one more default event per load.

## Goal

The default answer is written once per exercise and default value, at the first opening, and never again. Its time
says when the learner first opened the exercise with this default.

## Rules

1. **Identity from content.** The default event's `EventId` is derived from the interaction's serialization key and
   the serialized default value: a name-based UUID, so it stays a canonical UUID as `EventId` requires. The same
   exercise with the same default always yields the same ID, on every device.
2. **Time of the first opening.** The event keeps the time it was first created. Since an ID names exactly one content
   ([`InteractionEvents`](../../modules/core/shared/src/main/scala/it/evadid/workbook/history/events/InteractionEvents.scala)),
   a load never builds a second default event with the same ID and a newer time: the default event is added only where
   the history holds no event with that ID (see D1).
3. **A changed default is a new event.** When a teacher changes the default value, the ID changes with it; the new
   default is recorded at the first opening after the change, and the old one stays in the history as what the learner
   saw before. Which default is current follows the usual answer order (`InteractionHistory.latest`).
4. **One place.** One function builds the default event (today two do: `InteractionEntry.defaultHistory` with
   `Instant.now()` and `InteractionInfo.currentStateOf`'s fallback with `Instant.MIN`); views that need a default
   without a history (an unreadable history, a feedback target of a finished session) call it too.
5. **No new format.** The event stays an `AnswerChangedEvent` with `UpdateImportance.DEFAULT`; only how its ID and time
   are chosen changes. Stored records keep their format; the random-ID defaults already saved stay as they are (no
   migration), and new loads add at most one fixed-ID default per exercise.

## Open decisions

- **D1: When the default event is added.** The entry starts with a default history before the stores have answered
  (`InteractionEntry.create`). With a fixed ID, that early event (time now) and the stored one (time of the first
  opening) would share an ID with different times, which `InteractionEvents` rejects.
  - (a) *Recommended:* the entry starts without a default event; views show the default value until loading is done
    (as `InteractionInfo` already does for unreadable histories), and once the stores have answered the default event
    is added only if no event with its ID was loaded. The rule "an ID names one content" stays without exception.
  - (b) Keep the early event and let the merge keep the earlier of two default events with the same ID: an exception
    to the immutability rule in `InteractionEvents`, stated there.
- **D2: Two devices opening first.** A learner opens the exercise offline on two devices; each records the default with
  its own time under the same ID, and syncing brings both together. With D1 (a) alone this conflict remains.
  - (a) *Recommended:* the one exception is stated in `InteractionEvents`: for two `DEFAULT` events with the same ID
    and value, the earlier one is kept. It concerns only events whose content is otherwise equal.
  - (b) Default events are stored only locally and never sent to the server; then the server does not know the first
    opening, which loses the point of recording it.
- **D3: Reset.** `InteractionController.resetLocalHistory` replaces the history with a new default history. With a fixed
  ID it should instead keep the stored default event and record the reset as the existing
  `AnswerRestoredEvent` without `restoredFrom` (reset to the default), so that the first opening is not lost. To check
  during implementation whether this changes what the reset button shows; if so, it is decided separately.

## What it touches

- core: `InteractionEntry` (default event, create), `InteractionInfo` (fallback), `InteractionEvents` (D2's exception),
  `EventId` (name-based IDs; `java.util.UUID.nameUUIDFromBytes` needs MD5, so the hash must work in Scala.js too),
  `InteractionController` (reset).
- client: none expected; the local store simply finds nothing new to write.
- tests: core specs of the history rules (one default per exercise and default value across loads and devices;
  a changed default adds one event); `PersistedHistorySnapshotSpec` stays unchanged since the format does not change.
