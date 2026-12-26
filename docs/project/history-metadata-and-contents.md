# History metadata in memory, contents only where needed

Status: **design**, decisions recorded below; implementation not started.

Every history is held in memory with the full content of all its events. Programming states grow large and change
often: a programming exercise with 2000 stored versions of a 300-line program (33 MB of event text) adds about 37 MB of
heap and about 1 s of blocked main thread to a reload of the PRIMM Python workbook (optimized build, local account).
Wanted: all event metadata stays in memory; contents only where they are needed.

## What exists

- [`EventMetadata`](../../modules/core/shared/src/main/scala/it/evadid/workbook/history/events/EventMetadata.scala)
  (ID, time, kind, importance) orders answers and picks the latest without contents.
- Servers answer listings with the latest answer and its feedback in full and the other events as metadata
  (`HistoryInformation.answer`); [`RemoteHistoryCache`](../../modules/core/shared/src/main/scala/it/evadid/workbook/sync/remote/RemoteHistoryCache.scala)
  keeps them per destination (`DestinationKnowledge.known`) and derives `RemoteOnly` events.
- But `RemoteHistoryCache.loadDetails` then loads every `RemoteOnly` content, and
  [`LocalIndexedDbEventStore`](../../modules/client/src/main/scala/it/evadid/homepage/workbook/syncDestination/LocalIndexedDbEventStore.scala)
  answers everything in full (`inFull = true`), so after a reload every history is complete in memory.

## Two layers

- **Metadata history:** every known event of an entry as `EventMetadata` (ID, time, kind, importance, state reference,
  for a restoration the restored event's ID). Always complete, in memory, synchronous. It alone decides the order, which
  answer is current and the navigation steps.
- **Contents:** the held events' contents, a subset. An event ID names one content forever, so a content is either held
  or loadable, never stale.
- **Shown state:** the content of the current answer by the metadata history when it is held; otherwise the last
  shown state stays (the default before any), and the missing content is a load request of the holding function, served
  at once rather than in idle time. Every view listens to this state, which always exists, and redraws when the content
  arrives.

## Rules

1. **A history holds a subset; the entry knows every event by metadata (D1).** `InteractionHistory` stays "the events
   held locally". What is known but not held is metadata in the entry's `CacheState`. Rules over all answers (the
   latest answer, navigation steps) read metadata; rules over contents read the held events.
2. **One holding function, in core (D4).** A pure function gets the view (the exercises of the shown section), the
   entry's cache state (which events are held, known, unconfirmed) and the history, and answers which contents to
   release and which to load. Always held: the latest answer with its feedback and every event no store has confirmed
   yet. Besides those, an answer history keeps its first 2 and its last 20 answers (with their feedback) when it is
   reduced. Reduction starts only above a threshold, so that switching back and forth reloads nothing:
   - in view: above 200 held answers;
   - out of view: above 50 held answers, checked when the section changes.

   Sizes: a 300-line program is about 16 KB per version, so 200 versions of one exercise are about 3 MB and the kept
   22 about 0.4 MB; a long session stays bounded by the number of exercises, not by the number of edits.
3. **Load and release in idle time.** The holding function runs after a section change and after recording an
   answer, and its result is applied in idle time (`requestIdleCallback`); only a content that is read now (navigation,
   grading, export) is loaded at once. `loadDetails` loads only what the function asks for. `CacheState` distinguishes
   *released* events (still known, content loadable) from *discarded* ones (dropped by the cleanup, never asked for
   again).
4. **Compare answers by reference (D2).** Each answer event's metadata carries its state reference (fingerprint). The
   feedback lookup (`FeedbackControl`), the cleanup (`InteractionHistory.retained`) and `EventSyncStrategy` compare
   references instead of values, so they need no released content.
5. **Navigation records at once (D5).** Going back records the restoration immediately in the metadata history, with
   the restored event's ID and its state reference (from its metadata, D2), so the comparisons and the navigation see
   it at once. Its content is the restored event's content; until that is loaded, the shown state stays and the
   restoration counts as unconfirmed, so it reaches the stores (whose event format carries the content) once the
   content is there. A change the user makes meanwhile is simply a newer answer. Graders that see all given answers
   (`GradingEvidence`), submissions and exports load what they need before they run.
6. **The local store lists like a server.** It answers listings with the latest answer and its feedback in full and
   the rest as metadata, and details by ID, by `HistoryInformation.answer` (one rule for all destinations). A row stores
   its metadata in its own fields (event ID, timestamp, kind, importance, state reference) next to the unchanged event
   text, so listing decodes no event.
7. **No answer is lost by the new row layout.** The event format does not change. The database upgrade
   (`onupgradeneeded`, as `importPrevious` does for the earlier store) reads every row once and adds its fields from the
   event text; a row that cannot be read is dropped with a warning, as today. For a local account IndexedDB is the only
   store, and online accounts keep unconfirmed answers there, so rows are never removed for this.

## Decisions

- **D1: Held contents live in the history,** as a subset chosen by the holding function, not in a separate `EvaDataCache` per
  event: a held event reads synchronously as today, and the state of a history stays in one place.
- **D2: The state reference is computed when the event is created** and stored with it (row field, listed metadata),
  so a start decodes and hashes nothing; computing it on load would decode every content again.
- **D3: The server follows later.** Until its listings carry the reference, the client loads the contents of events a
  server reports without one, as today; this concerns online accounts with events from other devices. A server column
  would need its own decision under the persisted-data policy.
- **D4: Forgetting and loading follow one function with thresholds** (rules 2 and 3): first 2 and last 20 answers
  kept, reduction above 200 in view and above 50 out of view, applied in idle time. The numbers are defaults in one
  place and get checked by the measurement below.

- **D5: Navigation never waits:** it records the restoration at once, the view keeps the last shown state until the
  content arrives (rule 5). With the thresholds of D4 the content is usually held anyway.

## Open

- Align with the history codec change that reads events one by one (separate work).
- Measure the cost per change of the history rules over long histories before and after.

## What it touches

- core: `InteractionHistory` and `EventMetadata` (reference), `RemoteHistoryCache` (`CacheState` released vs
  discarded, `loadDetails` by the holding function), the holding function next to `InteractionSync`, `InteractionController` (view,
  `navigate` recording before the content), `AnswerNavigation` (steps from metadata), `FeedbackControl`, `EventSyncStrategy`,
  `GradingEvidence`, `HistoryInformation`.
- client: `LocalIndexedDbEventStore` (row fields, upgrade, listing by metadata), the section view telling the controller
  what is in view, `InteractionSignals` unchanged.
- tests: core specs of the holding function (what is held after a reload, a view change, a confirmation, above and below the thresholds), of navigation to a
  released answer, of the cleanup by reference; `LocalIndexedDbEventStoreSpec` for the upgrade keeping every row.
