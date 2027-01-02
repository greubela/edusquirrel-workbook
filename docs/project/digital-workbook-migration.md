# PDF/ZIP workbook migration inventory

Open work: what of the classic PDF/ZIP workbooks is not yet native. The inventory covers the catalogue's downloads, plus the embroidery PDF linked by its workbook. ZIP contents were inspected without running their programs; PDF text was extracted locally with `pdftotext`. Page references below are physical PDF pages, not exercise numbering. Figures, open-ended responses and external tools need an authoring/visual review before declaring a complete migration.

## Intentional classic/digital coexistence

Every classic PDF/ZIP stays downloadable, in the catalogue's section **Lokal oder zum Ausdrucken** (`EntryKind.Download`),
until everything in the native workbooks is finished and accepted. Only then are the PDFs deleted.
Titles keep both forms
until content equivalence (tasks, explanations, figures, hints, teacher resources) has been reviewed; a working
simulator or passing tests do not establish it. Until then do not replace classic links or call a migration finished.
A native edition whose content review is open has the maturity `Unstable` (`DigitalWorkbookCatalog`), or `Unfinished`
while tasks of the original are missing or replaced by simpler ones; it becomes `Ready(since)` once the review is done: a
content-review label, not an implementation status.
That label is the only place a learner sees the review status: workbook texts name neither the source edition, its pages,
its modules nor what is still missing, and say nothing about whether an answer is graded automatically (Stickmaschine
and Mönche excepted).
Mons Komputarius has no classic edition in this repository, so none is linked.

## Resource-to-interaction map

| Workbook / source | Observed activities | Reuse now | Missing specialized interactions/editors |
| --- | --- | --- | --- |
| [Bitcoin ZIP](../../resources/workbookpdfs/20260908WorkbookBitcoin.zip): learner PDF, 29 pages; help cards and solutions | Claim/research table (pp. 1–2), third-party advantages/disadvantages (p. 5), balances and signed transaction ledger (pp. 6–13), square-middle hashing (pp. 14–15), SHA-256 experiments (pp. 16–17), linked blocks/mining/tampering (pp. 18–24), energy arithmetic and final argument (pp. 25–29) | Text inputs, answer tables, hint cards, Hashq/SHA-256 interactions, linked-block editor with mining | Learner PDF, help cards and suggested solutions (teacher boxes) migrated task by task. Sentence starters (1.3) are hint cards; the payment flowchart (1.4) is a flowchart chain. |
| [Autonomous systems ZIP](../../resources/workbookpdfs/20260907WorkbookAutonomeWaffensysteme.zip): learner PDF, 50 pages; teacher version | Train and fool a classification model (pp. 5–8); 2×2-pixel network configuration/training/test statistics (pp. 11–19); saliency/Clever Hans/overfitting (pp. 20–26); case analysis, criteria hierarchy and ethical argument (pp. 28–43) | All learner tasks, texts and figures, the help cards and the solution sketches ([autonomous weapons](../lookandfeel/workbooks/autonomous-weapons.md)): text fields, answer tables, a scale for the criteria hierarchy; added: a threshold neuron over 2×2 pixels and a 6×6 flag canvas with fixed detectors; Teachable Machine, NetVisard and the videos stay external links | Small inspectable network/training simulator with training/test split and confusion matrix (the single-neuron editor does not train multilayer networks or classify images); annotation/saliency comparison; content-equivalence review by the author. |
| [Image recognition ZIP](../../resources/workbookpdfs/20260925Bilderkennung.zip): `Workbook_Teil1.pdf`, 8 pages; `Workbook_Teil2.pdf`, 10 pages | Hazard marking (part 1 p. 2), technology comparison and searching images, flowchart/algorithm discussion; pool decision/binary encoding/weights and threshold (part 1 pp. 6–8); pixel/hidden-neuron recognition, grid game and network extension (part 2 pp. 1–5), MNIST/generalization and advisory argument (pp. 6–9) | Chapters 1–3 box by box ([image recognition](../lookandfeel/workbooks/image-recognition.md)): text, tables with choices, matching, marks in pictures, binary pixel canvases and threshold neurons; robustness counterfactuals, generalization reflections and school-chatbot research/advice | Multilayer network editor (learners draw hidden neurons); local grid-game state; the simplified five-pixel network of chapter 3 (option 2); chapter 4 box by box; content-equivalence review by the author. |
| [Face recognition ZIP](../../resources/workbookpdfs/20251117ArbeitsheftGesichtserkennung.zip): PDF, 29 pages; Python working material | Compare embeddings (p. 6), color clusters (p. 7), k-nearest-neighbor votes/ties (pp. 11–13), k-means and unknown faces (pp. 14–16), algorithm implementation (pp. 17–20), vary k on LFW examples (pp. 22–24), evidence and reflection (pp. 25–29) | All learner tasks, texts and figures except those below ([face recognition](../lookandfeel/workbooks/face-recognition.md)): text fields, choices, answer tables, reorder, groups of points to colour, slideshows of k-nearest neighbours, a two-stage Python exercise | Deterministic k-means step simulator; content-equivalence review by the author. |
| [Phishing ZIP](../../resources/workbookpdfs/20260907WorkbookPhishing.zip): main workbook, warning/technical/deepening modules; Python mailbox | Inspect sender and hidden URLs, sort messages, compare attempts and explain judgments; domain spoofs/Unicode, network transmission, psychology, spearphishing, malware and espionage | All learner tasks, texts and figures of the main workbook, the ten modules and the opening slide ([phishing](../lookandfeel/workbooks/phishing.md)), lesson plan and mailbox solution for teachers: mailbox, text fields, scales, matching, reorder, answer tables, Unicode comparison | Content-equivalence review by the author. |
| [Tracking ZIP](../../resources/workbookpdfs/20261012TrackingImNetz.zip): learner PDF, 45 pages; additional material, 7 pages | Advertising profiles from search histories (pp. 2–7), HTTP sessions and cookies (pp. 8–13), third-party cookies and the cost of websites (pp. 14–19), cookie banners, GDPR and dark patterns (pp. 20–25), fingerprinting (pp. 26–29), protection plan (pp. 30–37), reflection and glossary (pp. 38–43) | All learner tasks, texts and figures and the additional material ([tracking](../lookandfeel/workbooks/tracking.md)): text fields, tables with choices, matchings, scales, gap texts as choice tables | Several categories per search query instead of underlining (persons B and C, waits for n:m assignments); content-equivalence review by the author. |
| [Evacuation PDF](../../resources/workbookpdfs/20211110EvakuierungGitterautomat.pdf), 20 pages | Configure/run a grid automaton, record evacuation steps and convert to time (pp. 7–9); compare layouts, congestion and model realism (pp. 10–15) | Numeric/text inputs, saved floor construction and local simulation comparisons; locker/door experiments, budget selections and model critique | Missing source picture (p. 6 III) (see [Evacuation](#evacuation-the-original-sports-hall)). |
| [Visual Novel PDF](../../resources/workbookpdfs/20250330ArbeitsheftVisualNovel.pdf), 19 pages | Scratch movement/variables/lists and code predictions (pp. 3–9); scene spreadsheet/CSV import with positions (pp. 10–11); data-structure comparison (pp. 12–14); nested scene tables/lists (pp. 15–16) | Deferred (see [below](#deferred-migrations)); a draft of all learner tasks, texts, figures, help cards and the appendix exists, not listed ([visual novel](../lookandfeel/workbooks/visual-novel.md)) | Structured scene-table editor with validated CSV import/export and scene preview; Scratch inside the workbook and submission of the `.sb3` projects; list/nested-data inspector; content-equivalence review by the author. |
| [Embroidery PDF](../../resources/workbookpdfs/20250402StickmaschineArbeitsheft.pdf), 23 pages | Turtle primitives/coordinates (pp. 2–5), repetitions/pattern recreation (pp. 6–12), custom blocks/parameters (pp. 13–17), modulo table/conditions (pp. 18–20), recursion and creative design (pp. 21–23) | Existing turtle shape recreation, Eva/Snap editors, text/numeric inputs and answer tables | Further authored patterns and constraints; reliable execution/grading for recursion/custom blocks and design export. Existing visual previews do not imply complete automated pattern/command-limit grading. |

## Deferred migrations

Workbooks built around Scratch stay with Scratch for now: their tasks rely on Scratch's own interface and on several
sprites interacting, which the workbook's programming editors (Snap included) deliberately leave out, so the existing
interactions would carry only the questions around the Scratch work.

To do: migrate both once the platform can carry the Scratch work itself (several interacting sprites in an editor,
or Scratch embedded in a workbook), which needs its own design first.

- **Visual Novel PDF:** a native draft (`CreateVisualNovelWorkbook`, language map `visualNovelWorkbook`) is kept but not
  listed in the catalogue, so it is not reachable and not covered by the workbook definition specs.
- **Scratch workbook (Flappy Bird, standalone entry `scratch`):** no native edition is started; the entry stays a link
  to its own site, whose code lives in another repository and does not run on this platform.

## Implementation structure

Native adaptations follow the [interaction architecture](../architecture/workbook-interaction-architecture.md);
workbook factories live under `modules/core/shared/.../workbook/content/` (a transcribed edition builds its
boxes, tables and answers with the factory methods of their classes, e.g. `ExerciseContainer.text`, `ExerciseContainer.solved` or
`TextInteraction.question`, and writes every element ID out) and styles in
`homepage/css/workbook/digital-workbooks.css`. Open research and judgments remain ungraded. What the adapted
editions cover and where they deliberately differ from the source is in `lookandfeel/workbooks/` (for example
[blockchain](../lookandfeel/workbooks/blockchain.md), [phishing](../lookandfeel/workbooks/phishing.md),
[tracking](../lookandfeel/workbooks/tracking.md), [autonomous weapons](../lookandfeel/workbooks/autonomous-weapons.md), [face recognition](../lookandfeel/workbooks/face-recognition.md), [image recognition](../lookandfeel/workbooks/image-recognition.md) and [evacuation](../lookandfeel/workbooks/evacuation.md));
their languages: [native editions](../lookandfeel/workbooks/native-editions.md).

## PRIMM worksheets (Python course, examples)

Compared with the [PRIMM repository](https://github.com/doktoroste/digitales-arbeitsblatt-primm)
(Git submodule `resources/programs/20260223MaxDrostePrimm`, published in its newest version, see [deployment](../workflow/deployment.md#website)):
the Python course `content/python_intro/` (10 sheets, `index.htm`) and the examples `content/examples/` (Caesar and
grades, `examples.htm`; Vigenère and the JavaScript course are disabled upstream).

A sheet shows one fixed program (per language, with explanations of its lines) and tasks in PRIMM order (predict, run,
investigate, modify, make, optional extra tasks), each split into subtasks with one answer type:

| Answer type | Course / examples | Behaviour | Platform | Migration |
| --- | --- | --- | --- | --- |
| `none` | 25 / 4 | Instruction, mostly "run it in Thonny" | Display elements | Run in the embedded editor instead; the turtle sheets' first run and its changed versions cover their drawing until it is predicted (`PredictRunInteraction`) |
| `textShort`, `text`, `textLong` | 62 / 28 | Free text, ungraded | `TextInteraction`, with `llm` where LLM feedback is wanted | Supported |
| `textShortCheckable` | 34 / 7 | One check: trimmed exact match against accepted answers, then locked, shows the answer | A number: `NumberInteraction` with a `TextCheck` (`AcceptedAnswer.Number`); a term: `TextInteraction` graded by the LLM | Supported; checked as often as wanted, the explanation only once right |
| `multipleChoice` | 9 / 2 | One correct option, feedback per option | `WorkbookContentChoiceInteraction` (an option's `explanation`) | Supported |
| `code` | 62 / 8 | Plain textarea; not run or checked | `ProgrammingExercise`: editor, unit tests, turtle graders, hints | Main gain: run and test modify/make tasks |
| `canvas` | 0 / 0 | Colour-filled canvas (prototype) | — | Drop |

Scaffolding: staged hints (next one after 10 s, none after checking) map to hint cards (`hintCards` of a text or
choice, `HintCardScaffolder`), shown one after another without the delay; the "answer options" help turns a text subtask into a choice (8 times in Caesar); sentence starters are
the first hint card, line explanations are collapsible content; programming tasks offer the editor's AI hints beside
them. The optional per-task survey is the platform's study mode
([questions](../architecture/workbook-interaction-architecture.md#the-study-modes-questions)).

Programs: the course uses `print`, `input`, loops, `def`, lists, `random.randint` and turtle (`forward`, `left`/`right`,
`penup`/`pendown`, `pencolor`, `pensize`, `goto`, `dot`, `speed`, `write`, `mainloop`). Not representable in
`BeExpression` yet, hence unsupported: `mainloop`. `input` is the intrinsic `ReadLine` (Java `Scanner.nextLine`,
Snap "ask and wait"); graders give a run input lines (`run_program(lines=[…])`), the learner's own runs read the
exercise's (`ProgrammingExercise.inputs`), which the task text names, and reading past the last line fails as in
CPython. Turtle `write` is a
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
`workbookresources/primmPython/`; none of them reads the submodule. The English and Danish maps are translated by hand; program code, its names and outputs stay German.

- Every element stands in an `ExerciseContainer`: the sheet's introduction, its program (a `ColumnPanel` of the program
  text and the explanations of its parts, each under the softer title of a `LabeledWorkbookElement`), then one per task.
- Texts stay word for word, as Markdown, except where they did not fit their program; they address learners with
  "du" throughout. Task titles carry no number, since the workbook numbers its tasks; texts refer to a task of their
  sheet by its title. Every instruction to run code
  gets an editor starting from the sheet's program (`mainloop()` dropped; starter code from a hint becomes the
  editor's start).
- Free text → `TextInteraction`; a checkable number → `NumberInteraction` with a `TextCheck`; a checkable term →
  `TextInteraction` graded by the LLM against Max's explanation as solution, since exact spellings rejected right
  answers ("die zu setzende Farbe", English or Danish answers); choices →
  `contentChoice` with per-option `explanations`; code → Python `ProgrammingExercise`, showing the console beside the
  editor unless it draws, with the editor's AI hints beside Max's hint cards (`ProgrammingGraders.hintCards`).
- Tasks that continue one program share an editor, as stages with tests of their own (`PrimmAnswer.Stage`,
  [design](../architecture/programming-exercise-stages.md)); the tests of the list sheet search the output, as the list
  itself changes from stage to stage. Tasks for a new program start empty or with the values their text gives.
  A test that gives input lines runs the shared program, which has no `break` yet, so the hints end a loop by its condition.
- Drawing tasks are shape recreation with colours (`PrimmCheck.Draws`): the line shows the target, which replaces Max's
  picture, and the editor compares the answer with it. Texts give the numbers and colours the target needs. Without a
  target stay drawings at random, and the tasks that change only the labels (`turtle.write`), which are not compared.
  An endless loop cannot be run to its end, so the turtle walks around the circle once. The grid of dots has 7 × 7 dots
  instead of 20 × 20, which would exceed the comparison's limit (`TurtleGradingLogic`).
- Questions for single terms or values that belong together are one matching task (`PrimmAnswer.Match`) with Max's
  explanations; its items and options are our own.
- A question about values while the program runs → `AnswerTableInteraction` with expected answers instead of
  free text, which could not be checked (`PrimmAnswer.Table`, `i` and `laenge` in each pass of
  their loops); its task text is our own.
- The program is a language-map `code` entry; its copy in `PrimmPythonCourse` starts the editors
  (`PrimmPythonWorkbookSpec` keeps both equal).
- Max's sentence starters (`<subtask>Phrasing`) and staged hints (`<subtask>Hint<n>`) are a subtask's hint cards,
  the sentence starters first, as they reveal least; the next one is asked for at once, without the original's 10 s
  wait.
- Max's "answer options" help makes the subtask a choice (`contentChoice`, several correct options allowed).
- One predicted run replaces predicting, running and comparing across tasks: the comparison stands below it in the
  first task, and a change to the program is predicted and run already made, with the changed program shown before the
  text that asks about it. Max's tasks to describe the whole program before predicting are left out. Its result is the computed drawing or
  output. A program that ends with Python's error for an undefined variable runs in an editor instead, as the computed
  run gives such a variable a value.
- Not migrated: `03_Datentypen` and `07_Funktionen_Rechner` (not loaded by `index.htm`).

### Native PRIMM examples

Max's examples (`examples.htm`, Caesar and grades) are a workbook of their own, independent of the course
(`homepage/workbook/primm-python-examples/`, catalogue entry `primm-python-examples`): their structure
`PrimmPythonExamples`, their map `primmPythonExamplesWorkbook` and their pictures in
`workbookresources/primmPythonExamples/`. Both workbooks share only the worksheet format and the factory, one
`PrimmEdition` each (`Course`, `Examples`); the rules above apply to both. Editors offer Python only.

- Caesar needs Python's `ord`, `chr` and `isalpha`, which are text intrinsics (`TextCode`, `TextFromCode`,
  `TextIsLetters`; Java `Character.codePointAt`/`Character.toString` and the helper `WorkbookHelper.isLetters`, Snap
  "unicode of"/"unicode as letter", no Snap block for letters), and loops over a text (`for char in text:`): a
  `BeForEach` over the list of its characters (`TextCharacters`), in Java `WorkbookHelper.characters(text)`, in Snap
  "split text by letter".
- Max's letter-frequency picture (from Duden) is a hint card itself, an image entry with caption.
- Not migrated: the Vigenère worksheet (`02_vigenere.js`), which no page loads and whose tasks 4 and 5 are still
  Caesar's; only Caesar's closing make task (write a Vigenère encryption) is part of the workbook.
- Open: the block editor has no templates for `ord`/`chr`.

## Evacuation: the original sports hall

The simulator and its workbook editors: [evacuation architecture](../architecture/workbooks/evacuation.md); how the
edition follows the PDF: [evacuation workbook](../lookandfeel/workbooks/evacuation.md).

Pages 8–14 start from the PDF's sports hall, `DefaultFloors.dfSportsHall40` (`CreateEvacuationWorkbook.sportsHall`):
its locker corridor is the figure on p. 11 (four lockers, the dividing wall, the narrowing door), and it evacuates in
41 steps, 20.5 s at the default 1 m/s, the 20 s the PDF marks for the current door on p. 13. The WueCampus load code
itself is not available; its 40 people are inferred from that time (`dfSportsHall120` takes 79 steps).

**To do: export a flow run** (on hold until Andre has found the old Excel file and what it contained). The original flow
network simulator (eva1) could download a run as an Excel file; its code is not in this repository. A CSV download is
built, without a pull request, on branch `claude/project-thread-l4bdt9`: one row per change, one column per node with
the people there, the time in whole milliseconds because German Excel does not read "20.5" as a number. Still to
decide: the button as a fourth symbol beside restart, play and pause (built, recommended) or with text like the scenario
downloads; milliseconds (built, recommended), seconds with a comma, or an ODS file in addition.

## Verification

Migration checks live in `tools/dev/` (links, authored content, browser editing, cancellation, language switches and
restoration) and complement manual source and visual review; see the [test guide](../workflow/tests.md).

```sh
npm run test:static
sbt buildClientDev buildWorkerDev
npm run test:workbooks
```

## Demos to bring into the project

- **NN-Simulator (Netvisard)**, linked from the catalogue at `evadid.it/Netvisard/` (`netvisard`, `Unstable`): the
  [network trainer](../architecture/workbooks/network-trainer.md) is its counterpart in this project. The workbooks
  still link to the original; moving their tasks to the network trainer is open.
