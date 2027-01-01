# Repository rules

This document contains the core rules of the project that priority over other rules. The rules in this document are ordered by priority. It is structured from general to specific. This document links to other design documents that are more specific, e.g., it is only relevant for specific modules.

## How work starts

- **Design first, structure first.** A new feature, a refactoring or a UX change that is more than a local fix starts with the design. The design covers the technical structure (how the data is modelled, which traits, case classes and modules carry it), behavior (what happens in an edge case) and looks. Start with the structure: before the first design question, analyse what already exists that does the same or something similar, and design the change as a use of it ([technical analysis](docs/workflow/agent-collaboration.md#technical-analysis-comes-first)). Behavior and looks follow from the structure, not the other way round.
- **Design process.** The design should be an iterative process including the user. The user should be warned if design decisions would go against prior design decisions, esp. if they go against the general repository rules outlined here. The idea behind different design should be explained and an informed recommendation made. If there is only one realistic option to implement sth., a comparison is unnecessary. Do not start implementing unless the user explicitely approved the design.
- **Decisions in the chat.** Split every design into single decisions and describe and discuss each with the user in the chat, not only in a design document in a pull request: what is decided, the options with their trade-offs, starting with each option's cost to the architecture, and a recommendation. The first decisions of a design are the structural ones, based on the technical analysis; a design whose questions are only about behavior or looks is incomplete. A decision is final only when the user explicitly approves it in the chat; do not offer to approve a whole design at once; the design document then records the approved decisions ([agent collaboration](docs/workflow/agent-collaboration.md#central-decisions-are-discussed-in-the-chat)).
- **One pull request per functionality.** Functionality that belongs together lands in one pull request made of several commits; split it into several pull requests only when the parts are independent in content or when projects running in parallel depend on one part ([pull requests](docs/workflow/pull-requests.md#rules)).
- **Draft pull requests while in development.** A pull request stays a draft while work on it goes on and is marked ready for review only when it is finished and CI is green ([pull requests](docs/workflow/pull-requests.md#rules)).
- **Design Goals** The homepage is designed for young students and extended by teachers. It is important that the general architectural design is simple with clear module boundaries, well-named, useful and re-used abstractions, and an intuitive and performant user-interface.
- **Design Violations** If you come accross desing-violations during your work, notify the user and suggest a follow-up design session to fix them.

## Golden rules

Do not break or modify these without explicit approval to detail (the user should explicitely agree to a new phrasing of a rule here before a PR changes it).

- **Design before features.** Structure, architecture and an elegant design (look and UX) take priority over feature breadth. In plans and discussions, analyse each change technically (where it belongs, what it touches, whether it fits the existing structure), visually and for UX. Name each option's cost to the architecture and weigh it against what the feature brings: whether the abstractions it touches become clearer or blurrier, and which near-duplicates, special cases, settings and dependencies it adds. Prefer the option that keeps the structure simple over the one with more features. Where the cost is high, compare with leaving the feature out or refactoring the code base first, and recommend that.
- **Clarity is the measure, not effort.** Judge an architecture by how clear it is: central interfaces and data classes with one purpose each, things that belong together in one place, few dependencies. The work a change takes is not a cost to the architecture and no argument against the clearer design; name it separately, to plan the steps. A large refactoring that makes the structure clearer is explicitly wanted. One more case of a structure that already has many is no cost either. Costs arise where clarity suffers: two nearly identical types or cases, a second way to do a thing, a special case, a blurred purpose, an additional dependency. Where two cases become nearly identical, analyse whether one form can serve both, a level between them helps, or the whole structure should be replaced.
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

## Documentation structure

Guides live in four directories under `docs/`; each guide covers one topic and its file name says which:

- **`docs/project/`**: open work: design documents with their approaches, open decisions and to-dos, and the files
  Claude projects mirror for it. Finished modules are not described here.
- **`docs/architecture/`**: technical design: contracts, data structures, packages, key code locations and the rules of
  each area (`workbooks/` for single workbooks).
- **`docs/lookandfeel/`**: non-technical design: looks, behavior a user sees, wording, workbook content and didactics
  (`workbooks/` for single workbooks).
- **`docs/workflow/`**: instructions: pull requests, tests, code conventions, documentation, deployment and how agents
  work with the user.

Only documents that cannot realistically be split live directly in `docs/`. This file does not list every guide: list
the directories (`find docs -type f`) and read the guides relevant to the task at hand.

### Read before every task

- [Working with the user and other agents](docs/workflow/agent-collaboration.md)
- [Pull requests](docs/workflow/pull-requests.md), [code and file conventions](docs/workflow/code-and-file-conventions.md)
  and [tests](docs/workflow/tests.md)
- [Writing and placing documentation](docs/workflow/documentation.md)
- [Package structure](docs/architecture/package-structure.md)

### Area rules

Read the rules of every area a task touches:

- **Programming states and conversions** (hard rule: three converters, one implementation each):
  [programming conversions](docs/architecture/programming-conversions.md#hard-rule-three-converters-one-implementation-each).
- **Workbook elements and editors**: [editor architecture](docs/architecture/editor-architecture.md#rules) and
  [interaction architecture](docs/architecture/workbook-interaction-architecture.md).
- **Settings**: [user configuration](docs/architecture/user-configuration.md).
- **Persisted data and serialization**:
  [state and serialization](docs/architecture/state-and-serialization.md#rules-for-persisted-data).
- **Styles**: [CSS styles](docs/architecture/css-styles.md#rules).
- **UI changes**: the [look and feel](docs/lookandfeel/) guides of the area, and screenshots in the chat before merging
  ([how](docs/workflow/pull-requests.md#screenshots-for-ui-changes)).
