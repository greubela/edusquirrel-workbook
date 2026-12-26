# Repository rules

This document contains the core rules of the project that priority over other rules. The rules in this document are ordered by priority. It is structured from general to specific. This document links to other design documents that are more specific, e.g., it is only relevant for specific modules.

## How work starts

- **Design first.** A new feature, a refactoring or a UX change that is more than a local fix starts with the design. The design contains both visual design like aestethics, behavior design like what to do in an edge case, and architectural design like how the data is structured and what traits and case classes to use.
- **Design process.** The design should be an iterative process including the user. The user should be warned if design decisions would go against prior design decisions, esp. if they go against the general repository rules outlined here. The idea behind different design should be explained and an informed recommendation made. If there is only one realistic option to implement sth., a comparison is unnecessary. Do not start implementing unless the user explicitely approved the design.
- **Design Goals** The homepage is designed for young students and extended by teachers. It is important that the general architectural design is simple with clear module boundaries, well-named, useful and re-used abstractions, and an intuitive and performant user-interface.
- **Design Violations** If you come accross desing-violations during your work, notify the user and suggest a follow-up design session to fix them.

## Golden rules

Do not break or modify these without explicit approval to detail (the user should explicitely agree to a new phrasing of a rule here before a PR changes it).

- **Design before features.** Structure, architecture and an elegant design (look and UX) take priority over feature breadth. In plans and discussions, analyse each change technically (where it belongs, what it touches, whether it fits the existing structure), visually and for UX. Recommend not adding a feature or refactoring the code base first if a design would weaken architectural structure. When comparding designs, comparing it with not adding a feature is welcome if the cost to architectural structure would be high.
- **One way to do a ting** There should be one way to do a thing. Functionalities, interfaces/traits, and esp. data structures should be re-used when possible. This includes CSS-styles and variable definitions (esp. for colors or gap units). Only add additional structures when necessary or when the user explicitely asks for it.
- **Clear Behavior** Better leave things unsupported than introduce wierd edge-case behavior. Prefer leaving a feature out, or recording it as an open design question, to one that bends the structure, adds a second way or has no clearly fitting design; give the reason (e.g. "would change Snap's logic, not inherent program logic").
- **One place per rule.** Implement each rule or piece of functionality in exactly one place and call it from everywhere it is needed (e.g. which answer is the latest: `InteractionHistory.latest`). Repeat it elsewhere, even in part, only for an extremely good reason, stated at both places.
- **Canonical names.** When moving or renaming code, update the callers; add no compatibility aliases, re-exports or forwarding methods.
- **Core unless it needs the DOM.** Everything that does not touch the DOM, Laminar or browser-only APIs (grading,
  evaluation, answer and history rules, simulations, editing transitions, format handling) belongs in core; the client only renders, binds signals and adapts browser APIs. Package dependencies point downwards only (client → workbook →  vm → core utilities); add no import against that direction ([package structure](docs/architecture/package-structure.md)).
- **State.** Changing application, editor and lifecycle state lives in `val`-bound Airstream `Var[T]`s in the client or, wherever it need not depend on the UI, in a core `State[T]` (e.g. the answers in `InteractionController`). Change it only through transitions on its owner and observe its signals; no Scala `var` fields, captured mutable locals or mutable collection holders, also not in tab adapters, optional modules or asynchronous guards. Derive values with signals and immutable transformations. Shared core stays independent of Laminar/Airstream; client views adapt core State through `StateHelper`/`InteractionSignals` ([state and serialization](docs/architecture/state-and-serialization.md)).
- **Absence and multiplicity.** Where zero or several values are a legitimate state (a program's modules, a lookup by id or name, a language without a writer), accessors return `Option`/`Seq` (or `Either`/`PipelineResult` in pipelines) and callers choose (e.g. `ProgrammingStateTextBased.moduleTexts`); no `require`/throw, `.head` or `.get` for them. Throw only for invariants guarded by construction.
- **No custom caches.** Anything that keeps results per input uses `EvaDataCache` (core `datastructures/storage`),
  configured with its `CacheFunction` (`SyncCacheFunction`, `AsyncCacheFunction`, `AsyncCacheFunctionWithContext`) and  optional `CacheLoggingConfig`, not subclassed. It shares running loads, retries failures, bounds inputs with its optional `capacity`, answers synchronous functions at once (`tryLoadingSync`) and accepts results computed elsewhere (`informAboutResult`); pipelines cache through it (`cached`, `cachedBy`). Long-lived caches get a non-recording logger such as `ConsoleLogger`.
- **JSON through `JsonText`.** Main code reads and writes JSON with upickle only through `JsonText`
  (`read`/`write`, `parse`/`render`), never upickle's own `read`/`write`: in the browser it uses the engine's
  `JSON.parse`/`JSON.stringify`, many times faster. Codecs stay plain upickle (`derives ReadWriter`, `writeJs`);
  `JsonTextUsageSpec` reports direct calls.

## Documentation

Documentation has two main purposes: outlining design decisions and giving an overview for future development. Both should be kept at seperate places. May be different section in the same doc, though different documents are encouraged for longer docs. Docs should be written concisely. And documenting the current process with the current state and what future work needs: contracts, architecture decisions with their reason, key code locations, a few examples and open questions.

- **No history.** Do not record what was done, how it used to be, or when and by whom something was decided: no
  "previously", "no longer", "once did", PR or issue numbers, dates, review finding numbers, before/after narratives or change lists. That belongs in commit messages and pull request descriptions. A reason stays when it prevents a plausible mistake, in one sentence and without the anecdote.
- **Update in place.** When code changes, change the guide so it describes the new state; delete what no longer holds rather than noting that it changed.
- **Designs become descriptions.** While open, a design guide carries status "design" and its open decisions; record each decision in it as it is made. Once implemented, rewrite it as a description of the current state: drop the status line and the decision log, keep each decision as a present-tense rule (with its reason where useful) and keep only the points still open.
- **Concise.** Link to source or focused guides for details; no method-by-method explanations, extensive prose or
  repetition. A fact lives in one guide; others link to it. This file holds only rules that apply across the
  repository; area details go into the area's guide. The main goal is to give an overview and include background-information to find the specific code files or interfaces to read. Those may have comments further outlining behavior. However, each description should be "as local as possible" to the code.

## Tests

Tests exist to find bugs in technical dependencies: places where code relies on other code, on data or on a library or platform, so that a change in one place breaks another. The core suite runs on every pull request, so it holds only such tests.

- **Test contracts other code relies on:** saved and transported formats, conversions and round trips, pipeline
  results, grading, state transitions, what is run or saved, and the behaviour of libraries and platforms the code
  depends on (Scala.js, upickle, Pyodide, Snap, CodeMirror, MySQL, the browser).
- **Do not test design or product decisions:** looks, wording, styling, icons, sizes, positions, layout, CSS classes as such, label texts, order or presence of controls, collapsed/expanded defaults, where an editor opens, which language wins, which previews a line shows. These are documented as design decisions, not tested. Test such a rule only where other code depends on it technically. When a design change breaks an assertion that only pinned a design decision, remove the assertion instead of updating it. However, always warn a user if design violations are spotted.
- **The rule, not the regression.** A bug fix gets a test of the general rule it broke, not of the steps or timings that once exposed it. Do not pin incidental details (intermediate states, counts of internal calls, log texts).
- **Lowest level, few broad tests.** Write a test as an sbt unit test wherever it can be (core first, then client); use browser tests (`tools/dev/`) only for behaviour that needs a real browser (focus, pointer input, a full page flow), and never for something an sbt spec already covers. Extend an existing broad case before adding one; for conversions, check a program of about 15 (+/- 5 lines), each covering what the others do not.
- **Robust handles.** Find elements by role and accessible structure; where a label is the only handle, take it from the language map. Name a test after what it checks.

Commands, locations and suite structure: [test guide](docs/workflow/tests.md).

Always keep in mind that compiling, building, and running the tests currently already takes a long time (several minutes). Try to implement tests in a way not adding to this time or re-writing existing tests in a way that does reduce these times.

## Area rules

(a future revision of this document should consider moving those to are-specific documents and linking them from here)

### Programming states and conversions (hard rule)

There are only three converter kinds, with exactly one implementation each per language: raw text → language state
(`ProgrammingState.fromRaw`), language state → `ProgrammingStateBeExpression`, and `ProgrammingStateBeExpression` → language state (the language's writer). Never add direct language-to-language converters. `BeExpression` is the single source of truth: what it cannot represent is unsupported; a round trip keeps everything it holds, or the target's writer
changes it through an explicit writing pattern and warns. A Java or Python state's text is its source of truth: internal
forms derive from it and add nothing; the one exception is Snap's `SnapStateMetaInformation`. Anything that is not yet a
state becomes one only through `ProgrammingStateConverter.convert`; deployed GdP answers and an editor state Eva was
opened with convert only on the student's request (Convert in Eva's dialog, or saving). Details, states and
dependencies: [programming conversions](docs/architecture/programming-conversions.md).

### Workbook elements and editors

- Follow the element/interaction → renderer → optional editor structure of the
  [interaction architecture](docs/architecture/workbook-interaction-architecture.md).
- Create only the selected editor, bind it to the central answer state (through an `InteractionSignals` Var view) and
  release it on unmount; no retained hidden editors and no fullscreen lifecycle interfaces. Observe Var signals instead
  of editor-listener callbacks (an `EditorMode` may hold outward requests such as `switchLanguageCallback`; nothing
  reports back through them); treat all changes alike, without edit/restoration channels or synchronization baselines.
  Panels receive the answer state and task configuration; Eva does not bind or activate them. Run long computations in
  Futures, in workers where supported. Derive UI flags from authoritative state instead of storing copies
  ([editor architecture](docs/architecture/editor-architecture.md)).

### Persisted data and serialization

- **No legacy data.** When a saved schema changes, existing records are removed and only the current format is written and read: no migration readers, adapters for earlier formats, old field/tag aliases or backward-compatible payloads. The one exception is data written by the DEPLOYED_FOR_GDP_DO_NOT_CHANGE version, read by `GdpDeployedProgram` and `GdpDeployedData` only after the current reader fails and written again in the current format; add no such readers for other schemas ([details](docs/architecture/state-and-serialization.md#data-written-by-the-deployed_for_gdp_do_not_change-version)).
- Persisted names (formats, element types, `$type` tags and enum values, grader types) are explicit literals, not class  names. `PersistedHistorySnapshotSpec` and `PersistedRecordSnapshotSpec` pin the saved formats.
- Points in time are `Instant`s, written only as `DefaultSerializer.instantText` (nine-digit ISO 8601 UTC, also in
  database columns); convert to `LocalDateTime` only for display (`InfoUtil.localDateTime`) or zone-less boundaries
  such as ZIP entries. Browser code names no time zones, so no time zone database is bundled.
- Catch malformed or unsupported data at storage boundaries and discard the affected record without crashing or clearing
  unrelated data.
- History APIs carry `[F <: InteractionFormat]`; formats are sealed singletons serialized by a stable name, independent
  of workbook definitions and element IDs, and own the state, feedback, event and history codecs. Use
  `InteractionFormat.State[F]`, `Grading[F]`, `Scaffolding[F]`, not generic projections such as
  `F#InteractionStateType`. Exercise-specific constraints belong in `WorkbookInteractionElement.validateState`, not the
  codec. Transport and persisted histories use `InteractionHistoryJson(format, historyJson)`; never infer a format from
  an element ID or rebuild histories from raw JSON ([interaction formats](docs/architecture/interaction-formats-and-histories.md)).
- History reads use only `fetch-history-information-request` (`HistoryRequest`, answered by `HistoryInformation.answer`),
  with no second command or fallback. The database has one setup script, `deployment/database/setup.sql`, which rejects
  nonempty databases ([history synchronization](docs/architecture/history-storage-and-synchronization.md)).

### Styles

- **Avoid `:has()`** wherever a class can say the same: set the class where the DOM is rendered. Chrome re-checks a
  `:has()` rule on every DOM change below its subject, which above an editor means every keystroke. Use it only on small
  subtrees that hold no editor, never on `html`, `body`, dialogs or editor containers, and state the reason next to it.

## Files, code style and pull requests

### Where files go

Place new files by the [layout guide](README.md#repository-layout): reuse existing root, module, package and subject
directories; add a root directory only out of strong architectural or tooling necessity, stated in the guide. Temporary
material goes to ignored `tmp/work/<subject>/`, never loose in `tmp/work/` or in root scratch directories.

### Code style

Format before every commit with `tools/dev/format-scala.sh`, which formats the Scala and sbt files changed against the
base branch like IntelliJ's Reformat Code with the repository's [.editorconfig](.editorconfig) (pass files to format
others; the first run downloads IntelliJ into ignored `tmp/work/tooling/`). Commit the formatted files, not a separate
formatting commit.

Refer to classes and objects through imports, not fully qualified names (`Instant.parse(…)` after
`import java.time.Instant`). Keep a name qualified only where an import would clash (such as `java.util.List`) and in
`derives` clauses; one-segment library prefixes (`ujson.Obj`) stay.

### Pull requests

- **Up to date first.** Before working on a branch, fetch it and its base (`git fetch origin <branch> <base>`) and merge what you lack (the base too, before opening or updating a pull request).
- **One merge brings everything in.** Work that builds on an unmerged pull request branches from it, targets the base branch, and closes the earlier pull request with a link to the new one; leave no pull requests that must be merged in order. Never push to a merged pull request's branch for new work: open a new pull request.
- **Local tests: only the affected ones.** An up-to-date branch's tests are assumed to pass. Run locally only the tests dedicated to your change, building only the half it needs: shared core on the JVM (`coreJVM/test`); `coreJS` and `client` only for client, facade and browser-platform code. CI runs the full suites.
- **Finish on green CI.** Push the final state, get notified when CI completes (in cloud sessions
  `subscribe_pr_activity`, elsewhere a scheduled check-in), and fix what fails until CI is green on the head.
- Fill in the [pull request template](.github/pull_request_template.md).
- Related functionality should get their own commits, but land in the same PR for a review that analzes all of them.

### Screenshots for UI changes

A pull request that changes what users see (pages, editors, dialogs, styles, texts) shows screenshots in its
description: before → after, or at least after. Take them with Playwright at `deviceScaleFactor: 2`, cropped to the
changed area (`locator.screenshot()`); take "before" from a build of the base branch.

GitHub has no API for uploading images into a description, so agents that cannot drag and drop publish them through the
branch:

1. Commit the PNGs (small, cropped) to `tmp/pr-screenshots/<branch-topic>/` and push.
2. Embed them by the commit's SHA, which keeps the link stable after the files are gone:
   `![after](https://raw.githubusercontent.com/greubela/edusquirrel-workbook/<sha>/tmp/pr-screenshots/<branch-topic>/after.png)`.
   Where embedded images arrive as plain text (cloud sessions), list the same URLs bare, one per line; if even those
   arrive as code, name the commit's SHA.
3. Delete the directory in the next commit, so the merged tree holds no screenshots; the pull request keeps the commit
   reachable.

### Browser tests in agent containers

`npm run test:workbooks` launches Chromium with its sandbox, which fails as root in agent containers. Do not disable the
sandbox in the repository; point `CHROMIUM_PATH` at a wrapper that adds `--no-sandbox`
(`/usr/local/bin/chromium-nosandbox` where the setup script installed it; otherwise create it):

```bash
mkdir -p tmp/work/tooling
printf '#!/bin/sh\nexec /opt/pw-browsers/chromium --no-sandbox "$@"\n' > tmp/work/tooling/chrome-nosandbox
chmod +x tmp/work/tooling/chrome-nosandbox
CHROMIUM_PATH=$PWD/tmp/work/tooling/chrome-nosandbox npm run test:workbooks -- <file-name-filter>
```

The tests need `artifacts/newest/client.js` and `worker.js`: build them with `sbt -batch buildClientDev buildWorkerDev`,
or, when only tests changed, unpack the `browser-bundles-*` artifact of a CI run on the same client code.
