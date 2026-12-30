# PDF/ZIP workbook migration inventory

Open work: what of the classic PDF/ZIP workbooks is not yet native. The inventory covers the catalogue's downloads, plus the embroidery PDF linked by its workbook. ZIP contents were inspected without running their programs; PDF text was extracted locally with `pdftotext`. Page references below are physical PDF pages, not exercise numbering. Figures, open-ended responses and external tools need an authoring/visual review before declaring a complete migration.

## Intentional classic/digital coexistence

Every classic PDF/ZIP stays downloadable, in the catalogue's section **Lokal oder zum Ausdrucken** (`EntryKind.Download`).
Titles keep both forms
until content equivalence (tasks, explanations, figures, hints, teacher resources) has been reviewed; a working
simulator or passing tests do not establish it. Until then do not replace classic links or call a migration finished.
A native edition whose content review is open has the maturity `Experimental` (`DigitalWorkbookCatalog`); it becomes
`InProgress` or `Ready(since)` as the review goes on: a content-review label, not an implementation status.
That label is the only place a learner sees the review status: workbook texts name neither the source edition, its pages,
its modules nor what is still missing, and say nothing about whether an answer is graded automatically (Stickmaschine
and Mönche excepted).
Mons Komputarius has no classic edition in this repository, so none is linked.

## Resource-to-interaction map

| Workbook / source | Observed activities | Reuse now | Missing specialized interactions/editors |
| --- | --- | --- | --- |
| [Bitcoin ZIP](../../resources/workbookpdfs/20260908WorkbookBitcoin.zip): learner PDF, 29 pages; help cards and solutions | Claim/research table (pp. 1–2), third-party advantages/disadvantages (p. 5), balances and signed transaction ledger (pp. 6–13), square-middle hashing (pp. 14–15), SHA-256 experiments (pp. 16–17), linked blocks/mining/tampering (pp. 18–24), energy arithmetic and final argument (pp. 25–29) | Text inputs, answer tables, hint cards, Hashq/SHA-256 interactions, linked-block editor with mining | Learner PDF, help cards and suggested solutions (teacher boxes) migrated task by task. Sentence starters (1.3) are hint cards; the payment flowchart (1.4) is a flowchart chain. |
| [Autonomous systems ZIP](../../resources/workbookpdfs/20260907WorkbookAutonomeWaffensysteme.zip): learner PDF, 50 pages; teacher version | Train and fool a classification model (pp. 5–8); 2×2-pixel network configuration/training/test statistics (pp. 11–19); saliency/Clever Hans/overfitting (pp. 20–26); case analysis, criteria hierarchy and ethical argument (pp. 28–43) | Text, choices, reorder, sorting with reasons; threshold neuron and binary pixel canvases for introductory calculations | Small inspectable network/training simulator; training/test split controls and confusion matrix; annotation/saliency comparison; criteria hierarchy/argument map. The single-neuron editor does not implement multilayer training or image classification. |
| [Image recognition ZIP](../../resources/workbookpdfs/20260925Bilderkennung.zip): `Workbook_Teil1.pdf`, 8 pages; `Workbook_Teil2.pdf`, 10 pages | Hazard marking (part 1 p. 2), technology comparison and searching images, flowchart/algorithm discussion; pool decision/binary encoding/weights and threshold (part 1 pp. 6–8); pixel/hidden-neuron recognition, grid game and network extension (part 2 pp. 1–5), MNIST/generalization and advisory argument (pp. 6–9) | Text, choices, answer tables, binary pixel canvases and threshold-neuron interaction; robustness counterfactuals, generalization reflections and school-chatbot research/advice | Image hotspots/annotation; multilayer network editor; local grid-game state. Full source figures, early chapters and detailed network-design activities still need authoring. |
| [Face recognition ZIP](../../resources/workbookpdfs/20251117ArbeitsheftGesichtserkennung.zip): PDF, 29 pages; Python working material | Compare embeddings (p. 6), color clusters (p. 7), k-nearest-neighbor votes/ties (pp. 11–13), k-means and unknown faces (pp. 14–16), algorithm implementation (pp. 17–20), vary k on LFW examples (pp. 22–24), evidence and reflection (pp. 25–29) | Text, code exercises for supported languages, choices | Scatter/cluster editor with saved labels; deterministic k-NN/k-means step simulator; distance/vote table; explicit unknown-class policy. ZIP includes Python scripts and packaged support files: do not import their dependencies into shared core. Real face detection/model downloads are unnecessary for the coordinate exercises. |
| [Phishing ZIP](../../resources/workbookpdfs/20260907WorkbookPhishing.zip): main workbook, warning/technical/deepening modules; Python mailbox | Inspect sender and hidden URLs, sort messages, compare attempts and explain judgments; domain spoofs/Unicode, network transmission, psychology, spearphishing, malware and espionage | All learner tasks, texts and figures of the main workbook, the ten modules and the opening slide ([phishing](../lookandfeel/workbooks/phishing.md)), lesson plan and mailbox solution for teachers: mailbox, text fields, scales, matching, reorder, answer tables, Unicode comparison | Borders and spacing for tables written into texts (ASCII code, URL structure); content-equivalence review by the author. |
| [Tracking ZIP](../../resources/workbookpdfs/20261012TrackingImNetz.zip): learner PDF, 45 pages; additional material, 7 pages | Advertising profiles from search histories (pp. 2–7), HTTP sessions and cookies (pp. 8–13), third-party cookies and the cost of websites (pp. 14–19), cookie banners, GDPR and dark patterns (pp. 20–25), fingerprinting (pp. 26–29), protection plan (pp. 30–37), reflection and glossary (pp. 38–43) | All learner tasks, texts and figures and the additional material ([tracking](../lookandfeel/workbooks/tracking.md)): text fields, tables with choices, matchings, scales, gap texts as choice tables | Underlining passages of a text in colours (persons B and C); content-equivalence review by the author. |
| [Evacuation PDF](../../resources/workbookpdfs/20211110EvakuierungGitterautomat.pdf), 20 pages | Configure/run a grid automaton, record evacuation steps and convert to time (pp. 7–9); compare layouts, congestion and model realism (pp. 10–15) | Numeric/text inputs, saved floor construction and local simulation comparisons; locker/door experiments, budget selections and model critique | Exact source layouts, fuller palettes and source material; no new engine (see [Evacuation](#evacuation-the-original-sports-hall)). |
| [Visual Novel PDF](../../resources/workbookpdfs/20250330ArbeitsheftVisualNovel.pdf), 19 pages | Scratch movement/variables/lists and code predictions (pp. 3–9); scene spreadsheet/CSV import with positions (pp. 10–11); data-structure comparison (pp. 12–14); nested scene tables/lists (pp. 15–16) | Text, single/multiple choices, existing programming editors for their supported subset | Structured scene-table editor with validated CSV import/export and scene preview; local project/file submission; list/nested-data inspector. Existing Snap turtle conversion does not support every Scratch story block or scene asset. |
| [Embroidery PDF](../../resources/workbookpdfs/20250402StickmaschineArbeitsheft.pdf), 23 pages | Turtle primitives/coordinates (pp. 2–5), repetitions/pattern recreation (pp. 6–12), custom blocks/parameters (pp. 13–17), modulo table/conditions (pp. 18–20), recursion and creative design (pp. 21–23) | Existing turtle shape recreation, Eva/Snap editors, text/numeric inputs and answer tables | Further authored patterns and constraints; reliable execution/grading for recursion/custom blocks and design export. Existing visual previews do not imply complete automated pattern/command-limit grading. |

## Implementation structure

Native adaptations follow the [interaction architecture](../architecture/workbook-interaction-architecture.md);
workbook factories live under `modules/core/shared/.../workbook/content/` (a transcribed edition builds its
boxes, tables and answers with `NativeEditionFactory`) and styles in
`homepage/css/workbook/digital-workbooks.css`. Open research and judgments remain ungraded. What the adapted
editions cover and where they deliberately differ from the source is in `lookandfeel/workbooks/` (for example
[blockchain](../lookandfeel/workbooks/blockchain.md), [phishing](../lookandfeel/workbooks/phishing.md),
[tracking](../lookandfeel/workbooks/tracking.md), [image recognition](../lookandfeel/workbooks/image-recognition.md) and [evacuation](../lookandfeel/workbooks/evacuation.md));
their languages: [native editions](../lookandfeel/workbooks/native-editions.md).

## PRIMM worksheets (Python course, Caesar)

Compared with the [PRIMM repository](https://github.com/doktoroste/digitales-arbeitsblatt-primm)
(Git submodule `resources/programs/20260223MaxDrostePrimm`, published in its newest version, see [deployment](../workflow/deployment.md#website)):
the Python course `content/python_intro/` (10 sheets, `index.htm`) and the examples `content/examples/` (Caesar and
grades, `examples.htm`; Vigenère and the JavaScript course are disabled upstream).

A sheet shows one fixed program (per language, with explanations of its lines) and tasks in PRIMM order (predict, run,
investigate, modify, make, optional extra tasks), each split into subtasks with one answer type:

| Answer type | Course / examples | Behaviour | Platform | Migration |
| --- | --- | --- | --- | --- |
| `none` | 25 / 4 | Instruction, mostly "run it in Thonny" | Display elements | Run in the embedded editor instead |
| `textShort`, `text`, `textLong` | 62 / 28 | Free text, ungraded | `TextInteraction`, with `llm` where LLM feedback is wanted | Supported |
| `textShortCheckable` | 34 / 7 | One check: trimmed exact match against accepted answers, then locked, shows the answer | `TextInteraction` with a `TextCheck` (`AcceptedAnswers`, shared with table cells) | Supported; checked as often as wanted |
| `multipleChoice` | 9 / 2 | One correct option, feedback per option | `WorkbookContentChoiceInteraction` (`feedbackIfChosen`) | Supported |
| `code` | 62 / 8 | Plain textarea; not run or checked | `ProgrammingExercise`: editor, unit tests, turtle graders, hints | Main gain: run and test modify/make tasks |
| `canvas` | 0 / 0 | Colour-filled canvas (prototype) | — | Drop |

Scaffolding: staged hints (next one after 10 s, none after checking) map to hint cards (`hintCards` of a text or
choice, `HintCardScaffolder`), shown one after another without the delay; the "answer options" help turns a text subtask into a choice (8 times in Caesar); sentence starters are
the first hint card, line explanations are collapsible content. The optional per-task survey (two 5-point items, problems) maps to
`AssignmentInteraction.likert` plus text.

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
section each. The workbook is maintained in the internal format alone: the German map `primmPythonWorkbook`, the
structure `PrimmPythonCourse` with the checks of the programming tasks, and the pictures in
`workbookresources/primmPython/`; none of them reads the submodule. The submodule and the catalogue entries of the original pages stay until a full comparison of original and workbook
has been accepted. The English and Danish maps are translated by hand; program code, its names and outputs stay German.

- Every element stands in a box: the sheet's introduction (with the survey's ToDo), its program, then one box per
  task.
- Texts stay word for word, as Markdown, except hints and tasks that do not fit their program (copied from another
  task, or naming a line it lacks), listed under [Corrections](#corrections-of-the-worksheets). Every instruction to run code gets an editor starting from the sheet's
  program (`mainloop()` dropped; starter code from a hint becomes the editor's start).
- Free text → `TextInteraction`; checkable short text → `TextInteraction` with a `TextCheck`; choices →
  `contentChoice` with per-option `explanations`; code → Python `ProgrammingExercise`, showing the console beside the
  editor unless it draws, with the editor's AI hints instead of Max's.
- The program is a language-map `code` entry; its copy in `PrimmPythonCourse` starts the editors
  (`PrimmPythonWorkbookSpec` keeps both equal).
- Max's sentence starters (`<subtask>Phrasing`) and staged hints (`<subtask>Hint<n>`) of text and choice subtasks are
  their hint cards, the sentence starters first, as they reveal least; the next one is asked for at once, without the
  original's 10 s wait.
- `TodoLabel`s mark what is missing: the per-task survey and tasks that need `input()` (`Verzweigungen` reads a fixed
  weekday and says so).
- Not migrated: Caesar and grades (`examples.htm`), `03_Datentypen` and `07_Funktionen_Rechner` (not loaded by
  `index.htm`).

#### Corrections of the worksheets

Adaptations to the embedded editor: the instructions to run code in a Python interpreter or to copy it became the
editor; „Sie finden in den Hinweisen eine Starthilfe“ became „Der Editor enthält bereits eine Starthilfe“, whose code
(from Max's first hint, with `pendown()` indented in its loop) the editor starts from; „Sie finden alle Varianten in
den Hinweisen“ went with the programming tasks' hints; `mainloop()` was dropped; `Verzweigungen` reads the fixed
weekday `"Montag"` instead of `input("Gib hier einen Wochentag ein:")` (note `inputNote`), and its subtasks T2S0, T4S0–3
and `funktionen` T3S3 carry the input ToDo.

Texts that did not fit their program, replaced:

- `turtleWhileT3S0Hint0/1`: copied from T3S1 (`laenge` + 10); the task asks about the colour green.
- `turtleForT0S1Hint2`, `turtleVerzweigungenT0S0Hint2`: copied from `turtleWhileT0S1Hint2`; these programs have no
  `laenge`.
- `turtleForT3S2Hint0`: copied from `turtleWhileT3S2`; the task asks about `range(5,10)`.
- `verzweigungenT2S5Task`, `Phrasing`, `Hint0–2`: copied from `turtleVerzweigungenT2S5` (`else` in line 11); the task
  compares `if` in line 2 with `elif` in line 4.
- `verzweigungenT2S0Hint0`: points to the note below the program, as the weekday is fixed.

Added: the programming tasks' checks (`check…` texts), which the worksheets do not have.

## Evacuation: the original sports hall

The simulator and its workbook editors: [evacuation architecture](../architecture/workbooks/evacuation.md); teaching
assumptions of the layouts: [evacuation workbook](../lookandfeel/workbooks/evacuation.md).

**Next step.** Page 7 of the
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

**To do: export a flow run.** The original flow network simulator (eva1) could download a run as an Excel file.
Nothing of it is in this repository; port it once the old code is found, or else offer the run as CSV (time and people
per node), which Excel opens.

## Verification

Migration checks live in `tools/dev/` (links, authored content, browser editing, cancellation, language switches and
restoration) and complement manual source and visual review; see the [test guide](../workflow/tests.md).

```sh
npm run test:static
sbt buildClientDev buildWorkerDev
npm run test:workbooks
```

## Demos to bring into the project

- **NN-Simulator (Netvisard)**, linked from the catalogue at `evadid.it/Netvisard/` (`netvisard`, `Experimental`): its
  source code is available and may be used here, so it moves into this project as a page of its own, like the
  evacuation editors.
