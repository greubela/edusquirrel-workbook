# Workbook catalogue and language-cache startup

`homepage/workbook/` mounts the public Laminar catalogue, the start page. `DigitalWorkbookCatalog` is its one registry:
every card the page shows, and the factories of the native workbooks with a page of their own
(`homepage/workbook/<entry id>/`, `SiteRoute`). `WorkbookRegister` adds the unlisted design workbook and the
[shape of the day](workbooks/shape-of-the-day.md)'s, and is the one lookup by page id or workbook
id, for the pages, single-exercise links, the class overview, session files and the review.
Selecting a workbook uses its normal login/local-session flow; the user menu's navigation leads back to the catalogue.

An `Entry` keeps four things apart, and the card shows them in separate places:

- **Identity:** id, author, image (a path below `resources/`: every preview image lies in the repository, so the page's
  Content-Security-Policy needs no image hosts); the description comes from
  `workbookSelection/<id in camelCase>Description`, the title from the page the card leads to where it has one
  (`SiteRoute.title`, so a page and its card share one title), else from `workbookSelection/<id in camelCase>Title`.
- **Topic** (`Topic`): `Audience` and `Tag`, enums with one language-map key per value (`audience…`, `tag…`), shown as
  chips. A new tag is a code change, so tags stay one spelling.
- **Kind** (`EntryKind`): what the entry is (native workbook with its factory, standalone workbook, download, tool
  (an editor or tool to work with on its own), demo (this site's demos, the daily pattern and its source code), offer of
  another provider). Every editor page (`SiteEditor`) has a card; a test checks it.
- **Maturity** (`Maturity`), three stages: `Ready(since)` (finished), `Unstable` (complete, its content still under
  review or technically new) and `Unfinished` (tasks missing or replaced by simpler ones). A ready entry always has its
  date, so there is no "ready since unknown". The card's `Status` derives from it: ready entries count as new for
  `NewForDays`. Within a section, cards go new → ready → unstable → unfinished, and in catalogue order among equals.

Kind and maturity give the entry's `Section`, one rule (`Entry.section`): digital workbooks, native or standalone, are
finished (`Ready`), being migrated (`Unstable`) or unfinished material, a preview (`Unfinished`); downloads, tools, demos
and offers each have their own section. The page shows the sections in the enum's order (`sections`): finished workbooks,
to print, being migrated, editors and tools, demos and more, offers, unfinished material. A workbook moves up
on its own as its maturity changes.

Where a card leads is a `Target`: a client page (`SiteRoute`), a file below the site's root, or another site. Another
site and every standalone workbook (its own controls and storage, even below the site's root) open in a new tab
(`Entry.inNewTab`) and show "external ↗"; downloads show "⤓ PDF/ZIP" (`Opening`). So ↗ always means a new tab.

See [migration scope](../project/digital-workbook-migration.md) for remaining content and
[startup loading](browser-startup-loading.md) for runtime preheating.

## Exercises shared between workbooks

An exercise that several workbooks contain is built once in
[CreateSharedSections](../../modules/core/shared/src/main/scala/it/evadid/workbook/content/CreateSharedSections.scala),
as an `ExerciseContainer` each workbook puts into one of its sections; a part only one workbook adds (the Monks'
farewell below the snowflake) is passed in. Its texts are the language-map group `sharedSections`, which has every human
language of these workbooks (`SharedSectionsSpec`). The element IDs are the same in every workbook: answers are stored
per workbook, and the workbook the exercise came from keeps its saved answers.

## Language cache

Startup mounts before restoring cached translations; labels update through
signals. The IndexedDB record `EvaDidCacheDb/cache/tripleCache` stores
`ParsedTriples` in its established wire format. Restoration installs cached values
without rewriting them. Remote refresh runs in a later task and merges by content
identifier/language, preserving unrelated entries. It loads the language maps the page shows
(`HomepageInfo.shownLanguageMaps`) before all others and shows and persists each of the two loads once, not each file:
every merge builds all maps anew. Groups that only some pages name in code (`sitePage`, `workbookEditor`) come with the
others. Until a text is there, its place shows that it is loading.

Unavailable or corrupt caches fall back to sources. Refresh failure cannot undo
successful cached startup. Transactions own their connections and close them on
completion or version changes; serialization remains in the content layer.
Immediate and full-load strategies retain their separate semantics.

## Verification

`LanguageCacheStartupSpec` and `WorkbookContentStorageSpec` cover cached startup,
failed refreshes and serialization. The `startup-loading` browser suite verifies
that stalled translations do not block rendering; `account-session` covers
a corrupt cached login (`SavedLoginSpec` covers saved preferences). Run the
[standard checks](../workflow/tests.md) or:

```sh
sbt 'client/testOnly *LanguageCacheStartupSpec *WorkbookContentStorageSpec'
npm run test:workbooks -- startup-loading account-session
```
