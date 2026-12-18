# Active interaction refactor

The full user requirements are retained in [tmp/interaction-refactor/USER_PROMPT.txt](tmp/interaction-refactor/USER_PROMPT.txt). Follow them throughout this branch. Additional requirements are retained in [tmp/interaction-refactor/ADDITIONAL_REQUIREMENTS.txt](tmp/interaction-refactor/ADDITIONAL_REQUIREMENTS.txt).

# Active parsing pipeline refactor

The agreed design for the parsing pipeline refactor is retained in [tmp/pipeline-refactor/DESIGN.md](tmp/pipeline-refactor/DESIGN.md). Follow it on this branch. The user's goals for finishing it are retained in [tmp/pipeline-refactor/USER_PROMPT.txt](tmp/pipeline-refactor/USER_PROMPT.txt); their status, plan and open decisions are in [tmp/pipeline-refactor/GOALS.md](tmp/pipeline-refactor/GOALS.md).

# Design before features

Structure, architecture and an elegant design (look and UX) take priority over feature breadth. In discussions, plans
and to-do lists, analyse each change's design technically (where it belongs, what it touches, whether it fits the
existing structure), visually and for UX, and ask how it can look so that the architecture stays clean, not how to
support more.

- Keep the golden rules: one way to do a thing; better unsupported than weird without an explicit warning.
- Prefer leaving a feature out, or recording it as an open design question, to one that bends the structure, adds a
  second way or has no clearly fitting design. Note the reason in to-do lists and plans (e.g. "would change Snap's
  logic, not inherent program logic", "intrudes on the structure", "no obvious design option").

# Repository directory rules

Read the repository layout and content-placement guide in [README.md](README.md) before choosing a location for new files.

- Reuse existing root directories and the appropriate module, package or workbook subdirectory.
- Do not create new directories at the repository root unless no existing directory can serve the purpose and there is a very strong architectural or tooling necessity. Document the reason and update the README directory guide if an exception is required.
- Keep all temporary material under `tmp/`, grouped by its actual subject. Put ad hoc extracts, logs, screenshots, analysis, drafts and disposable scripts in ignored `tmp/work/<subject>/` (for example `evacuation/`, `image-recognition/` or `compression/`). Use `tmp/work/integration/` for cross-workbook checks and `tmp/work/tooling/` for temporary tool dependencies. Do not leave loose files in `tmp/work/` or create root `work/`, `temp_*` or other scratch directories.
- Retained workbook migration references belong in subject directories inside `tmp/`. Published materials, including classic PDF/ZIP downloads, belong in `resources/`; do not move public assets into `tmp/`.
- Keep application code and its tests in the corresponding `modules/` source tree, browser/asset checks in `tools/dev/`, maintained documentation in `docs/`, and presentation styles in dedicated `homepage/css/` files rather than in Laminar.

- Implement each rule or (partial) piece of functionality in exactly one place and call it from everywhere it is needed (e.g. which answer is the latest: `InteractionHistory.latest`). Do not repeat it elsewhere, even in part, without an extremely good reason, which is then stated at both places.

- Use canonical definitions and API names. Update callers when moving or renaming code; do not add compatibility aliases, re-exports or forwarding methods merely to retain old source names.

- Keep documentation concise: focus on architectural decisions, contracts, key code locations and a few useful examples. Link to source or focused guides for implementation details; avoid method-by-method explanations, extensive prose and repetition.

Programming conversions (hard rule): there are only three converter kinds — raw text → language state
(`ProgrammingState.fromRaw`), language state → `ProgrammingStateBeExpression`, and `ProgrammingStateBeExpression` →
language state (the language's writer: the Java/Python `ProgrammingStateTextBased` is written as text and
read by its parse step, see [GOALS.md](tmp/pipeline-refactor/GOALS.md) D2; `ProgrammingStateSnapStructured.of` writes Snap's document
and meta information) — with exactly one implementation of each per language; never add direct language-to-language
converters.
`BeExpression` is the single source of truth: behavior is consistent across languages and what it cannot represent is not
supported. A language state's text is its central source of truth (D9): internal forms (parsed trees, caches,
serialization helpers) may exist for speed or convenience, but they derive from the text, stay as close as possible to the
language as written and add nothing the text does not hold, so there is no side channel of meta information for Java or
Python. The one sanctioned exception is Snap's `SnapStateMetaInformation` (types, variable places, visibilities, kept in
the project's scene header), because Snap lacks too many concepts to lose them all. A round trip keeps everything in a
`ProgrammingStateBeExpression`, or the target's writer changes it through an explicit writing pattern and warns that it
is lost or changed; the change then stays (it is not restored on the way back). States carry their dependencies
(`availableDependencies`). See [programming conversions](docs/programming-conversions.md).

Programming states (D10, [state model](tmp/pipeline-refactor/STATE_MODEL.md)): a `ProgrammingState` is
`ProgrammingStateTextBased` (ordered Java/Python source modules, languages may mix), `ProgrammingStateSnapStructured`,
`ProgrammingStateBeExpression` or `PseudoProgrammingState`. What is not yet a state is a `ConvertibleToProgrammingState`
(raw text modules, a deployed GdP answer, a `CodeComponentEditorState`); it becomes one only through the core convert
pipeline (`ProgrammingStateConverter.convert`, one module: `convertModule`), whose result reports what converting
changes and the dependencies it yields; editors ask the pipeline and show its result. A `PseudoProgrammingState` holds a
convertible unconverted and is never a non-temporary answer, except deployed GdP answers: those, and an editor state
Eva was opened with, convert only when the student clicks Convert in Eva's dialog or saves, never on their own
(grading reads the conversion without writing it). Dependencies persist by registry name, custom ones in full; names the registry no longer holds are left out on reading (the exercise supplies the libraries), and the answer keeps the reference its feedback uses.

Follow the workbook element/interaction → renderer → optional editor structure described in [docs/workbook-interaction-architecture.md](docs/workbook-interaction-architecture.md).

State rule: keep changing application, editor and lifecycle state either in `val`-bound Airstream `Var[T]` values in the client or, wherever it need not depend on the UI, in a core `State[T]` (for example the answers in `InteractionController`). Both are transactional and encapsulated: change them only through transitions on their owner and observe their signals or observables, in a functional, event-based style. Do not introduce Scala `var` fields, captured mutable locals or mutable collection holders for this state. Derive values with signals and immutable transformations; keep temporary calculations immutable as well. This applies to tab adapters, optional modules and asynchronous request/lifecycle guards. Shared core remains independent of Laminar/Airstream; client views adapt core State through `StateHelper`/`InteractionSignals`. See [state and serialization](docs/state-and-serialization.md).

Absence and multiplicity rule: where zero or several values are a legitimate state (a program's modules, a lookup by id or name, a language without a writer), accessors return `Option`/`Seq` (or `Either`/`PipelineResult` inside pipelines) and callers choose what they need (e.g. `ProgrammingStateTextBased.moduleTexts`, a one-module `SingleModule`); do not `require`/throw or take `.head`/`.get` for them. Keep throwing only for invariants guarded by construction.

Editor architecture: create only the selected editor, bind it to the central answer state (through an `InteractionSignals` Var view), and release it on Laminar unmount. Observe Var signals instead of adding editor-listener callbacks (an editor's `EditorMode`, given at construction, may hold outward requests to its owner, such as `switchLanguageCallback`; nothing reports back through them); treat all changes alike, without edit/restoration channels or synchronization-baseline stores. Panels are downstream GUI components receiving the central answer state and task configuration, not contexts bound or activated by Eva. Run long computations in Futures and use workers where supported. Do not introduce fullscreen lifecycle interfaces or retained hidden editors. Derive UI flags from authoritative state (for example, a native handle determines fallback visibility) instead of storing copies.

Cache rule: do not implement custom caches. Anything that keeps results per input uses `EvaDataCache` (core `datastructures/storage`), configured with its `CacheFunction` (`SyncCacheFunction` or `AsyncCacheFunction`; `AsyncCacheFunctionWithContext` for an `EvaDataCacheWithContext` whose loads depend on the request, see `FeedbackControl`) and optional `CacheLoggingConfig` rather than subclassed: it shares running loads, retries failures, bounds unbounded inputs with its optional `capacity`, answers synchronous functions at once through `tryLoadingSync` (see `SourceParsing`) and accepts outputs computed elsewhere through `informAboutResult`. Pipelines cache through it (`cached`, `cachedBy`). Give long-lived caches a non-recording logger such as `ConsoleLogger`.

Persisted-data policy: there is no legacy data. When a saved schema changes, existing records are removed and only the current format is written and read; do not add migration readers, adapters for earlier formats, old field/tag aliases, or backward-compatible payloads. The one requested exception: data written by the DEPLOYED_FOR_GDP_DO_NOT_CHANGE version (the GdP deployment), read by `GdpDeployedData` only after the current reader fails: answers held unconverted as `PseudoProgrammingState`s of `GdpDeployedData.DeployedAnswer` (their plain program text or block tree and libraries, written again in the current format under that version's fingerprint, converted by the pipeline from the text only when the student asks: the text is kept, the current construction decides the structure), runs without `main` (their history names the program's start main), feedback of programs finding the answer by that fingerprint and of other formats through `AnswerChangedEvent.gdpDeployedReference` (that version's fingerprints stay in `GdpDeployedData`), chat participants written as strings in messaging transcripts, LLM-graded text answers and LLM programming hints (`GdpDeployedData.chatParticipant`), and session files continued in the current workbook definition; keep those readers and add none for other schemas (see [deployed GdP data](docs/state-and-serialization.md#data-written-by-the-deployed_for_gdp_do_not_change-version)). Persisted names (formats, element types, `$type` tags and enum values, grader types) are explicit literals, not class names; `PersistedHistorySnapshotSpec` and `PersistedRecordSnapshotSpec` reference files pin each format's saved history and the saved user configuration and session JSON. Points in time are `Instant`s, written only as `DefaultSerializer.instantText` (nine-digit ISO 8601 UTC text, also in database columns) through its single codec; convert to `LocalDateTime` only for display (`InfoUtil.localDateTime`; browser code names no zones, so no time zone database is bundled) or zone-less boundaries such as ZIP entries. Catch malformed/unsupported data at storage boundaries and discard the affected record without crashing or clearing unrelated data.

## Serialization architecture

History APIs carry `[F <: InteractionFormat]`. Formats are sealed singleton values,
serializable by a stable name independently of workbook definitions and element IDs.
`InteractionFormat.State[F]`, `Grading[F]` and `Scaffolding[F]` recover their types;
do not use illegal generic projections such as `F#InteractionStateType`.
The format owns state, feedback, event and history codecs. Exercise-specific
constraints belong in `WorkbookInteractionElement.validateState`, not its codec.

History reads use only `fetch-history-information-request` (a `HistoryRequest`,
answered by `HistoryInformation.answer`). Do not reintroduce a separate full-fetch
or time-window command or a dual-operation fallback. Database setup has one source,
`deployment/database/setup.sql`, and rejects nonempty databases.

Transport and persisted histories use `InteractionHistoryJson(format, historyJson)`.
Do not infer a format from an element ID, reconstruct histories with raw JSON, or
add compatibility readers. See [docs/interaction-format.md](docs/interaction-format.md)
and [docs/database/interaction-history.md](docs/database/interaction-history.md).

Main code reads and writes JSON with upickle only through `JsonText` (`read`/`write` for values from text or JSON
trees, `parse`/`render` for trees), never with upickle's own `read` and `write`: in the browser it reads and writes
text with the engine's `JSON.parse`/`JSON.stringify`, many times faster than ujson in Scala.js, with exactly the same
values and texts. Codecs stay plain upickle (`derives ReadWriter`, `writeJs`). `JsonTextUsageSpec` reports direct calls.

## Hover and focus styles

Hovering or focusing must never move or resize anything: do not add or widen borders, padding, margins, outlines
that take space, or transforms on hover (the generic `button:hover` once framed the gutter's green flag and made
the editor jump). Highlight a hovered element by changing its background colour; recolouring an existing border
is fine.

## Code style

Format before every commit: run `tools/dev/format-scala.sh`, which formats the Scala and sbt files changed against
`origin/dev` exactly like IntelliJ's Reformat Code with the repository's [.editorconfig](.editorconfig) (pass files to
format others). The first run downloads IntelliJ IDEA with the Scala plugin into ignored `tmp/work/tooling/`. Commit
the formatted files, not a separate formatting commit.

Refer to classes and objects through imports, not by fully qualified names: `import java.time.Instant` and
`Instant.parse(…)`, not `java.time.Instant.parse(…)`. Keep a name qualified only where an import would clash with
another name in the file (such as `java.util.List` next to Scala's `List`) and in `derives` clauses; library prefixes
of one segment (`ujson.Obj`) stay as they are.

## Pull requests

Never update a pull request that is already merged. Before pushing follow-up work, check whether the branch's pull request has merged; if it has, open a new pull request for the new commits (for example from a new branch based on the current base branch).

Before starting or continuing work on a branch, check that your local copy is up to date: fetch the branch and its base
(`git fetch origin <branch> <base>`) and merge any commits you lack (the remote branch's and, before opening or
updating a pull request, the base branch's) before building on it, so you neither redo nor conflict with work already
pushed.

Once the branch is up to date, you may assume its tests pass: start working without running the full suites first,
and run locally only the tests dedicated to your change. Build only the half your change needs: shared core is tested
on the JVM (`coreJVM/test`); `coreJS` and `client` are needed only for client, facade and browser-platform code. From
scratch, each half takes about 3 minutes to compile (see [core tests](docs/core-package-unit-tests.md#run-tests)).
Open (or update) the pull request into the base branch and let
GitHub CI run the full suites. Wait for CI at the end, not the beginning: before finishing, push your final state, set up
a notification for when the PR's CI completes (in cloud sessions `subscribe_pr_activity`; elsewhere a scheduled
check-in), read the results and keep fixing what fails until CI is green on the head.

Fill in the [pull request template](.github/pull_request_template.md).

### Screenshots for UI changes

A pull request that changes what users see (pages, editors, dialogs, styles, texts) shows screenshots in its
description: before → after, or at least after. Take them with Playwright at `deviceScaleFactor: 2`, cropped to the
changed area (`locator.screenshot()`); take the "before" one from a build of the base branch. Leave the section out
for changes without visible effect.

GitHub has no API for uploading images into a description, so agents that cannot drag and drop in the web editor
publish screenshots through the branch:

1. Commit the PNGs to `tmp/pr-screenshots/<branch-topic>/` (small, cropped images only) and push.
2. Embed them by the commit's SHA, which keeps the link stable after the files are gone (the repository is public):
   `![after](https://raw.githubusercontent.com/greubela/edusquirrel-workbook/<sha>/tmp/pr-screenshots/<branch-topic>/after.png)`.
   Where the session's GitHub access turns embedded images into plain text (cloud sessions do), list the same URLs
   bare instead, one per line (`- After: https://raw.githubusercontent.com/…/after.png`); GitHub makes them
   clickable. If even those arrive as code, name the commit's SHA: GitHub links it, and the commit's view shows the
   images.
3. Delete the directory again in the next commit, so the merged tree holds no screenshots. GitHub keeps the commit
   reachable through the pull request (`refs/pull/<n>/head`), so the images keep rendering.

People editing in the browser can paste or drop images into the description instead.

## Where tests belong

Write a test as a unit test in the sbt project wherever it can be (core first, then client), not as a browser test or
only through GitHub CI: sbt tests run much faster. Use browser tests (`tools/dev/`) only for behaviour that needs a real
browser, such as focus, pointer input or a full page flow.

What a test checks:

- **Behaviour, not design.** Test what the program does (what is saved, run, graded, converted, shown as the answer),
  not how it looks or is worded: no assertions on styling, colours, icons, hover looks, sizes, positions, alignment or
  overlap of elements, CSS classes as such, label texts, the order or presence of controls, or collapsed/expanded
  defaults; no layout audits. Such choices are documented (e.g. the hover
  rule above), not tested. Find elements by role and accessible structure; when a label is the only handle, take it
  from the language map rather than writing it out.
- **The contract, not the regression.** A bug fix gets a test of the general rule it broke, not of the exact steps or
  timings that once exposed it. Don't pin incidental details (intermediate states, exact counts of internal calls,
  log texts) unless they are the contract.
- **Few, broad tests.** The suites are slow: extend an existing broad case before adding one. For conversions, check a
  program of about 15 lines exactly (the text it converts to, the warnings with their lines, what it prints), each
  program covering what the others do not ([core tests](docs/core-package-unit-tests.md)).
- **Named after what it checks.** Browser tests may share a page (`before`/`after`, `describe` with
  `concurrency: false`) when each test leaves it as it found it.
- **No duplicates.** Before adding a browser test, check the sbt specs; a behaviour tested in sbt is not tested again
  in the browser.
- **Contracts, not design decisions.** Product rules (where an editor opens, which language wins, which previews a line
  shows) are documented, not tested; test a rule only where other functionality depends on it.

## Browser tests in agent containers

`npm run test:workbooks` launches Chromium with its sandbox enabled, which fails as root in agent containers ("Chromium sandboxing failed!"). Do not disable the sandbox in the repository; point `CHROMIUM_PATH` at a wrapper that adds `--no-sandbox` instead (GitHub runners keep the sandbox). Use `/usr/local/bin/chromium-nosandbox` where the environment's setup script installed it; otherwise create the wrapper in ignored `tmp/work/tooling/`:

```bash
mkdir -p tmp/work/tooling
printf '#!/bin/sh\nexec /opt/pw-browsers/chromium --no-sandbox "$@"\n' > tmp/work/tooling/chrome-nosandbox
chmod +x tmp/work/tooling/chrome-nosandbox
CHROMIUM_PATH=$PWD/tmp/work/tooling/chrome-nosandbox npm run test:workbooks -- <file-name-filter>
```

The tests need `artifacts/newest/client.js` and `worker.js`: build them with `sbt -batch buildClientDev buildWorkerDev`, or, when only tests changed, unpack the `browser-bundles-*` artifact of a CI run on the same client code.
