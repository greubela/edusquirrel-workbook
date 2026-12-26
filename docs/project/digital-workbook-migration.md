# PDF/ZIP workbook migration inventory

Reviewed on 2026-10-09 against the downloads linked in `homepage/index.html`, plus the embroidery PDF linked by its workbook. ZIP contents were inspected without running their programs; PDF text was extracted locally with `pdftotext`. Page references below are physical PDF pages, not exercise numbering. Figures, open-ended responses and external tools need an authoring/visual review before declaring a complete migration.

## Intentional classic/digital coexistence

Every classic PDF/ZIP stays downloadable under **Analoge Workbooks (PDF /ZIP)** on the central landing page, which links
the digital catalogue (`homepage/workbook/`) under **Digitale Workbooks (In Arbeit)**. Titles keep both forms
until content equivalence (tasks, explanations, figures, hints, teacher resources) has been reviewed; a working
simulator or passing tests do not establish it. Until then do not replace classic links or call a migration finished.
`DigitalWorkbookCatalog` marks every native entry `inProgress`: a content-review label, not an implementation status.
That label is the only place a learner sees the review status: workbook texts name neither the source edition, its pages,
its modules nor what is still missing, and say nothing about whether an answer is graded automatically (Stickmaschine
and Mönche excepted).
Mons Komputarius has no classic edition in this repository, so none is linked.

`workbook-migration-links.test.mjs` protects the classic downloads, the catalogue link and native registrations;
browser catalogue tests check the rendered cards.

## Resource-to-interaction map

| Workbook / source | Observed activities | Reuse now | Missing specialized interactions/editors |
| --- | --- | --- | --- |
| [Bitcoin ZIP](../../resources/workbookpdfs/20260908WorkbookBitcoin.zip): learner PDF, 29 pages; help cards and solutions | Claim/research table (pp. 1–2), third-party advantages/disadvantages (p. 5), balances and signed transaction ledger (pp. 6–13), square-middle hashing (pp. 14–15), SHA-256 experiments (pp. 16–17), linked blocks/mining/tampering (pp. 18–24), energy arithmetic and final argument (pp. 25–29) | Text inputs, choices, answer tables, collapsible hints, Hashq/SHA-256 interactions, fullscreen linked-block editor with bounded mining | Learner activities now adapted; supplementary-hint and pedagogical content-equivalence review remains outstanding. No real wallet, key management or transactions needed. |
| [Autonomous systems ZIP](../../resources/workbookpdfs/20260907WorkbookAutonomeWaffensysteme.zip): learner PDF, 50 pages; teacher version | Train and fool a classification model (pp. 5–8); 2×2-pixel network configuration/training/test statistics (pp. 11–19); saliency/Clever Hans/overfitting (pp. 20–26); case analysis, criteria hierarchy and ethical argument (pp. 28–43) | Text, choices, reorder, sorting with reasons; threshold neuron and binary pixel canvases for introductory calculations | Small inspectable network/training simulator; training/test split controls and confusion matrix; annotation/saliency comparison; criteria hierarchy/argument map. The single-neuron editor does not implement multilayer training or image classification. |
| [Image recognition ZIP](../../resources/workbookpdfs/20260925Bilderkennung.zip): `Workbook_Teil1.pdf`, 8 pages; `Workbook_Teil2.pdf`, 10 pages | Hazard marking (part 1 p. 2), technology comparison and searching images, flowchart/algorithm discussion; pool decision/binary encoding/weights and threshold (part 1 pp. 6–8); pixel/hidden-neuron recognition, grid game and network extension (part 2 pp. 1–5), MNIST/generalization and advisory argument (pp. 6–9) | Text, choices, answer tables, binary pixel canvases and threshold-neuron interaction; robustness counterfactuals, generalization reflections and school-chatbot research/advice | Image hotspots/annotation; multilayer network editor; local grid-game state. Full source figures, early chapters and detailed network-design activities still need authoring. |
| [Face recognition ZIP](../../resources/workbookpdfs/20251117ArbeitsheftGesichtserkennung.zip): PDF, 29 pages; Python working material | Compare embeddings (p. 6), color clusters (p. 7), k-nearest-neighbor votes/ties (pp. 11–13), k-means and unknown faces (pp. 14–16), algorithm implementation (pp. 17–20), vary k on LFW examples (pp. 22–24), evidence and reflection (pp. 25–29) | Text, code exercises for supported languages, choices | Scatter/cluster editor with saved labels; deterministic k-NN/k-means step simulator; distance/vote table; explicit unknown-class policy. ZIP includes Python scripts and packaged support files: do not import their dependencies into shared core. Real face detection/model downloads are unnecessary for the coordinate exercises. |
| [Phishing ZIP](../../resources/workbookpdfs/20260907WorkbookPhishing.zip): main workbook, warning/technical/deepening modules; Python mailbox | Inspect sender and hidden URLs, sort messages, compare attempts and explain judgments; domain spoofs/Unicode, network transmission, psychology, spearphishing, malware and espionage | Mail model/fullscreen simulator, warning-sign evidence, hostname/domain tables, local Unicode code-point comparison, attachment/malware exercises and final checklist | Main-workbook explanations/attempt comparison and further transmission/certificate, psychology, spearphishing and espionage modules; reusable screenshot/hotspot annotation. Current domain tables are authored examples, not a general URL parser or trust oracle. |
| [Evacuation PDF](../../resources/workbookpdfs/20211110EvakuierungGitterautomat.pdf), 20 pages | Configure/run a grid automaton, record evacuation steps and convert to time (pp. 7–9); compare layouts, congestion and model realism (pp. 10–15) | Numeric/text inputs, saved floor construction and local simulation comparisons; locker/door experiments, budget selections and model critique | Exact source layouts, fuller palettes and source material; no new engine (see [Evacuation](#evacuation-reuse-the-existing-simulator)). |
| [Visual Novel PDF](../../resources/workbookpdfs/20250330ArbeitsheftVisualNovel.pdf), 19 pages | Scratch movement/variables/lists and code predictions (pp. 3–9); scene spreadsheet/CSV import with positions (pp. 10–11); data-structure comparison (pp. 12–14); nested scene tables/lists (pp. 15–16) | Text, single/multiple choices, existing programming editors for their supported subset | Structured scene-table editor with validated CSV import/export and scene preview; local project/file submission; list/nested-data inspector. Existing Snap turtle conversion does not support every Scratch story block or scene asset. |
| [Embroidery PDF](../../resources/workbookpdfs/20250402StickmaschineArbeitsheft.pdf), 23 pages | Turtle primitives/coordinates (pp. 2–5), repetitions/pattern recreation (pp. 6–12), custom blocks/parameters (pp. 13–17), modulo table/conditions (pp. 18–20), recursion and creative design (pp. 21–23) | Existing turtle shape recreation, Eva/Snap editors, text/numeric inputs and answer tables | Further authored patterns and constraints; reliable execution/grading for recursion/custom blocks and design export. Existing visual previews do not imply complete automated pattern/command-limit grading. |

## Implementation structure

Native adaptations follow the [interaction architecture](../architecture/workbook-interaction-architecture.md);
workbook factories live under `modules/core/shared/.../workbook/content/` and styles in
`homepage/css/workbook/digital-workbooks.css`. Open research and judgments remain ungraded.

## PRIMM worksheets (Python course, Caesar)

Reviewed on 2026-12-07 against the [PRIMM repository](https://github.com/doktoroste/digitales-arbeitsblatt-primm)
(Git submodule `resources/programs/20260223MaxDrostePrimm`, published in its newest version, see [deployment](../workflow/deployment.md#website)):
the Python course `content/python_intro/` (10 sheets, `index.htm`) and the examples `content/examples/` (Caesar and
grades, `examples.htm`; Vigenère and the JavaScript course are disabled upstream).

A sheet shows one fixed program (per language, with explanations of its lines) and tasks in PRIMM order (predict, run,
investigate, modify, make, optional extra tasks), each split into subtasks with one answer type:

| Answer type | Course / examples | Behaviour | Platform | Migration |
| --- | --- | --- | --- | --- |
| `none` | 25 / 4 | Instruction, mostly "run it in Thonny" | Display elements | Run in the embedded editor instead |
| `textShort`, `text`, `textLong` | 62 / 28 | Free text, ungraded | `TextInteraction`; `TextInputWithScaffoldingAndGrading` where LLM feedback is wanted | Supported |
| `textShortCheckable` | 34 / 7 | One check: trimmed exact match against accepted answers, then locked, shows the answer | `TextInteraction` with a `TextCheck` (`AcceptedAnswers`, shared with table cells) | Supported; checked as often as wanted |
| `multipleChoice` | 9 / 2 | One correct option, feedback per option | `WorkbookContentChoiceInteraction` (`feedbackIfChosen`) | Supported |
| `code` | 62 / 8 | Plain textarea; not run or checked | `ProgrammingExercise`: editor, unit tests, turtle graders, hints | Main gain: run and test modify/make tasks |
| `canvas` | 0 / 0 | Colour-filled canvas (prototype) | — | Drop |

Scaffolding: staged hints (next one after 10 s, none after checking) map to collapsible hints, which have no staging or
delay yet; the "answer options" help turns a text subtask into a choice (8 times in Caesar); sentence starters and
line explanations are collapsible content. The optional per-task survey (two 5-point items, problems) maps to
`LikertScaleInteraction` plus text.

Programs: the course uses `print`, `input`, loops, `def`, lists, `random.randint` and turtle (`forward`, `left`/`right`,
`penup`/`pendown`, `pencolor`, `pensize`, `goto`, `dot`, `speed`, `write`, `mainloop`). Not representable in
`BeExpression` yet, hence unsupported: `input` (12 uses; `IntrinsicSpellings`) and `mainloop`; turtle `write` is a
drawing command (`TurtleCommand.Write`, shown as text, not compared as geometry), list slices without a step are
the list intrinsic `ListSlice`, and `xs.remove(v)` and `xs.pop()` are removals at a computed position. Task
texts name line numbers and function names per language (`shift_character`/`shiftCharacter`); with Java or Snap
offered instead of JavaScript they must avoid line numbers or follow the selected language.

Dropped with the migration: sidebar and table of contents, pinning and moving the code, copying/exporting code
(the editor's own), JSON export and `localStorage` (interaction history), per-subtask time tracking (history
timestamps; active periods are not recorded). Sheet navigation and `?ws=` become workbook chapters.

### Native Python course

[`CreatePrimmPythonWorkbook`](../../modules/core/shared/src/main/scala/it/evadid/workbook/content/wip/CreatePrimmPythonWorkbook.scala)
(`homepage/workbook/primm-python/`, catalogue entry `primm-python`) holds the eight sheets Max's `index.htm` loads, one
section each. [import-primm-worksheets.mjs](../../tools/dev/import-primm-worksheets.mjs) generates the German map
`primmPythonWorkbook`, the structure `PrimmPythonCourse` and the pictures in `workbookresources/primmPython/`, and lists
every adaptation; change the importer, not its outputs. The English and Danish maps are translated by hand; program
code, its names and outputs stay German.

- Texts stay word for word, as Markdown. Every instruction to run code gets an editor starting from the sheet's
  program (`mainloop()` dropped; starter code from a hint becomes the editor's start).
- Free text → `TextInteraction`; checkable short text → `TextInteraction` with a `TextCheck`; choices →
  `contentChoice` with per-option `explanations`; code → Python `ProgrammingExercise`, showing the console beside the
  editor unless it draws, with the editor's AI hints instead of Max's.
- The program is a language-map `code` entry; its copy in `PrimmPythonCourse` starts the editors
  (`PrimmPythonWorkbookSpec` keeps both equal).
- `TodoLabel`s mark what is missing: Max's staged hints (kept as `<subtask>Hint<n>`, decision pending), the per-task
  survey and tasks that need `input()` (`Verzweigungen` reads a fixed weekday and says so).
- Not migrated: Caesar and grades (`examples.htm`), `03_Datentypen` and `07_Funktionen_Rechner` (not loaded by
  `index.htm`).

## Image recognition

The partial native edition covers threshold-neuron experiments, binary-pixel
features, robustness/generalization reflections and school-chatbot research.
Neuron grading accepts any parameters matching the authored examples. These are
inspectable fixed-rule experiments, not network training or complete digit
recognition; matching the examples does not establish generalization.

Robustness variants are explicitly identified digital counterfactuals, not exact
reproductions of every source figure. The workbook distinguishes distribution
shift, adversarial examples and overfitting. It downloads no model or dataset.

## Phishing warning signs, domains and attachments

The edition combines the [mail simulator](../architecture/email-simulator.md) with warning-sign
evidence, domain/Unicode analysis, attachment risks and the final checklist.
Domain and file-risk judgments require human reasoning. The domain examples do
not implement a public-suffix resolver or certify a URL as safe. Unicode analysis
preserves the original code points, including malformed UTF-16, without
normalizing away the evidence. Non-Latin characters are not inherently suspicious.

## Blockchain

The first native adaptation covers the learner activities through source page 29:
trust and ledgers, pseudonyms, square-middle/SHA-256 experiments, linked blocks,
mining/tampering, energy and final judgments. Initial claims and final assessments
are saved separately.

The shared models use exact arithmetic and explicit teaching assumptions. Mining
runs in bounded batches, yields to the UI and cancels on edits or close. The
simulator demonstrates proof of work; it does not implement a wallet, Bitcoin
header serialization, signature verification or network consensus. Research
questions record sources/dates rather than hard-code changing network facts.

Important source corrections are retained in the lesson:

- The square-middle solution sheet's 35/45 collision is incorrect; 35 and 65
  produce the same middle-digit hash under the stated rule.
- SHA-256 preimages are computationally infeasible, not mathematically impossible.
  Single-hash text experiments differ from Bitcoin block hashing.
- Longest-chain reasoning assumes equal difficulty; Bitcoin compares cumulative
  work. Addresses and signatures have different roles.
- The source's energy period is inconsistent. Classroom estimates state their
  assumptions, and allocated energy per transaction is not marginal energy cost.

## Evacuation: reuse the existing simulator

The evacuationGrid engine already exists in `it.evadid.evacuation.evacuationGrid` (core), with its browser parts in
`homepage.webElements.editor.evacuation.grid`, and at
<https://evadid.it/eva2/>. Workbook editors reuse its construction and playback
facilities (`ScenarioEditorMode`, its canvas floor map and sprite selection, player, strategies, movement rules) with injected local state; they must not change the standalone
application's global state. A saved floor (`EvacuationFloorPlan`) is evacuationGrid's scenario
string; evacuationGrid's floor model (`EvaFloorMap`, `FloorMapIO`) and sprite map definitions
(`SpriteMapDefinitions`) live in the shared core, so that answers are decoded and
validated without the browser. `EvaScenarioEditor` edits a `Var[EvaFloorMap]` with evacuationGrid's
layout (main canvas, extension/removal controls, sprite selection); `ScenarioEditor`
binds it to the answer and adds evacuationGrid's "Scenario as String" with its presets. The
workbook ships evacuationGrid's images for the `default16` and `topdown32` sprite maps in
`resources/workbookresources/evacuation/evacuationGrid/`.

The flow network (`evacuationFlow`, the original EVA1: routers holding people, exits,
connections with a width and a travel time; `modules/core/shared/.../evacuation/evacuationFlow/`)
is the `EvacuationFlowInteraction`. Its answer is an `EvacuationFlowScenario`: the graph, the
size of its drawing area and an optional background image. How it evacuates is not part of the
answer: each strategy (closest goal, multiple goals 30 %/50 %) is its own
`EvacuationFlowResult` annotation (`EvacuationFlowAnnotator`, request
`AnnotationRequest.SimulateFlow`), which the player shows for the chosen strategy and requests
when none is recorded; a grader can ask whether a result of a strategy exists. Its line opens
`EvacuationFlowEditor` and `EvacuationFlowPlayer` beside a preview. It is in the test workbook
only. The grid automaton (`evacuationGrid`, the original EVA2) keeps its algorithm, strategies,
configuration and scenario cache in core; only its standalone page and canvas controls stay in
the client.

Animation state is transient. Runs have finite budgets and retain
explicit evacuated, blocked or step-limit outcomes. A blocked run must not be
plotted as a successful evacuation. Later layout edits do not rewrite earlier
measurements or predictions.

Digital layouts are authored teaching examples, not exact reproductions of the
source sports hall. The PDF's 1.2 m door cannot be represented exactly by 0.5 m
cells. Time conversion follows the source cell-size/speed assumption, including
its simplified treatment of diagonal movement; animation speed is independent.
Construction criteria do not certify reachability or real-world safety. Original
geometry, source diagrams/newspaper material and full equivalence remain to be
reviewed. PDF page 15 repeats locker-gap instructions under a speed heading;
that apparent source error is not duplicated as another activity.

**Next step: the original sports hall.** Page 7 of the
[PDF](../../resources/workbookpdfs/20211110EvakuierungGitterautomat.pdf) loads a sports-hall scenario from a separate
WueCampus text that the PDF does not contain. Replace the authored 11 × 9 locker room only with a verified adaptation:

1. Compare the PDF's sports-hall figures with the native scenarios in `DefaultFloors` (`dfSportsHall40/70/120`,
   `tdSportsHall40`; their names prove no equivalence) and record dimensions, exits, lockers, occupants and movement
   properties; find the original load code where the figures do not settle them.
2. Check the fit: `EvacuationFloorPlan` saves evacuationGrid scenario strings (`default16`, `topdown32`, at most
   64 × 64 cells); never flatten obstacles, widen doors or change movement properties silently.
3. Add verified presets in `CreateEvacuationWorkbook` through `EvacuationSimulationInteraction`; keep interaction and
   answer ids, and never overwrite a saved answer by changing a default.
4. Bring the source figures and instructions into the locker and door tasks (images in
   `resources/workbookresources/evacuation/`, text in the language maps); explain the 0.5 m grid against the PDF's
   1.2 m door and invent no reference time.
5. Tests: geometry of the confirmed scenario, round trips of old and new floor answers, deterministic playback, stable
   activity ids; browser checks for editing, comparison runs and reload. Keep the classic PDF link until a page-by-page
   equivalence review passes.

## Separate embroidery preview edition

A separate edition with geometric targets; see its [edition notes](../architecture/workbooks/embroidery.md).

## German and English native editions

Each native catalogue entry offers German and English lesson and editor texts; language switches keep the workbook and
its answers. Keep placeholders and download URLs intact and make encoded examples match the translated plaintext.
Original documents, figures and simulator data stay in their original languages; unused imported entries need
translation once a component uses them.

## Verification

Migration checks live in `tools/dev/` (links, authored content, browser editing, cancellation, language switches and
restoration) and complement manual source and visual review; see the [test guide](../workflow/tests.md).

```sh
npm run test:static
sbt buildClientDev buildWorkerDev
npm run test:workbooks
```
