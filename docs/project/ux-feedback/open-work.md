# UX feedback from trial runs: open work

To-dos from trial runs and student feedback on the workbooks. Only open points are listed; a point that gets a design of
its own moves into its own guide in `docs/project/` and is linked from here. Effort is a rough estimate.

## Code editor

| To-do | Effort |
| --- | --- |
| **Errors while typing.** Typing marks the rest of the code red and the error message covers the target drawing; students also ask for error explanations they understand. Design: [latest results and diagnostics while typing](../latest-results-while-typing.md). | larger |
| **Class diagram of an unreadable draft.** With an unclosed bracket the parser no longer reads the class, so the UML view shows only an empty module box. Needs fault-tolerant structure recognition in the parser. | medium |
| **More VS Code shortcuts.** Formatting and Ctrl+click exist; find out which others students miss. | small each |
| **Java syntax coverage.** Not every Java construct is accepted; extend where students run into gaps. | ongoing |
| **Objects from library modules, and inheritance.** A library (`BeDependency`) so far offers only static functions; it should also offer classes whose objects have methods, such as `Actor` of `strype.graphics`. Inheritance (`class Cat(Actor)`) is rejected as unsupported in Python and Java. Needs a design of its own: how the shared tree, the libraries and the runs represent both. | larger |
| **Frame view of Python like [Strype](https://strype.org)** (low priority). Recommended if it comes up again: rebuild it on our syntax tree as a third mode of the Python tab beside code and diagram, with the text as the stored state; do not embed the original (a fork with Vue, it rejects type hints and rewrites the text). Then open `.spy` projects as Python; a stage for `strype.graphics` needs a design of its own. | larger |
| **Reproduce in the browser:** text selection errors other than an invisible selection; code missing after reopening a task; lines jumping when clicking through the code. Fix what still happens. | small |
| **Structogram (Nassi-Shneiderman) as another view** beside the flowchart. (#83) | medium |
| **Block editor: pick values from a list.** The value popup takes typed text; offer the known variables and typical literals to choose from. (#84) | small to medium |
| **Block editor: shape for several possible types.** Every type without a shape of its own (union, list, class, any) is drawn as the same "duck"; mark the possible types with small symbols. (#81) | medium |
| **`requests` library for Python programs**, for workbook tasks with real web data. Runs with Pyodide only. Design needed: which addresses are allowed, CORS. (#86) | larger |

## LLM hints

| To-do | Effort |
| --- | --- |
| Hints are of little use after working locally and logging in later. Investigate. | medium |
| A language guide for the model (the task chat names the languages, but gives no guide for them). | medium |
| After a deploy, check that hints arrive with the configured model list (`OPENAI_MODEL`, see `LlmCompletion`). | small |

## Editor tutorial and monks workbook

Instead of many hints in task texts, the editors get a tutorial told as a picture story.

| To-do | Effort |
| --- | --- |
| **Editor tutorial as a picture story**, explaining among others turtle commands (`penUp`, `setPosition`) through the class diagram, the flowchart and the reset button. | medium, content |
| **Rework the monks workbook** (on hold, not used until then). Feedback to address: the Koch template `koch(270, 3)` does not match its text (three curves of depth 2); tower task 1 is hard to understand; some questions have answers that are a matter of definition; texts are written from the author's view and lack definitions (the English version did not help); stories part 2 are confusing and laborious; the Minecraft "next" button is hard to find; "The diagrams" did not work; tasks should be more stepwise, with more multiple-choice questions. | large, content |

## Other bugs and wishes

| To-do | Effort |
| --- | --- |
| **Safari:** submitting failed, students had to switch to Chrome. Reproduce. | unclear |
| **Snap, chapter 3, tasks 3 and 4** suddenly could no longer be edited. Investigate. | unclear |
| **Attempt counter** as part of the interaction configuration. There is no "partly correct" result. | medium |
| **Turtle drawings in their own colours.** `ShapeComparison(colors = true)` lets a test check the pen colours, but no view shows them: a drawing without a target is black, a comparison has the colours of its result. PRIMM 2.2 therefore contradicts a correct prediction (red, blue, green, yellow). Ideas: a drawing without a target always in its own colours, and a comparison while the pointer is on a button or area below it. To be decided with Andre. | medium |
| **Image editor for sketch tasks.** "Sketch the output, e.g. in Paint" (PRIMM 2.1 and similar) needs a drawing field instead of a text field. | medium to large |
| **Feedback on a task:** a tile in the interaction panel (thumbs up/down and free text), or a "study mode" in the user config that shows the feedback section after every interaction. PRIMM's per-task survey would become this. | medium |
| **Old sites point to the local editors.** Later, once both editors are live: kmeans.eu leads to the cluster lab (`/editor/cluster-lab`), netvisard.de to the network trainer (`/editor/network-trainer`). Keep these two addresses stable. | small, on the old sites |
| **Licenses.** Decided: our code AGPLv3 or later, like the bundled Snap; workbook texts and our own images CC BY-NC-SA 4.0 for now. Not in effect yet: Andre puts them in place in person, with legal advice. Until then add no license files, neither ours nor the AGPL text for Snap. | legal, not a coding task |
| **Half points in the correction CSV.** The teachers' CSV (`ReviewSheet`) writes "2.5", which German Excel does not read as a number. | small |
| **Permission for the saliency maps** by Peter Eisert (autonomous weapons, marked `third-party`): ask him; Andre does this in person. | small, not a coding task |
| **Author in the title bar.** A workbook's author (e.g. Maximilian Droste for PRIMM) shows in the workbook's title bar instead of a credits text in the overview. | small |
| **Make the place of grading more obvious**, e.g. an arrow fading in beside the panel that points to the check button when nobody checks for 10 s after answering. Designed in its own thread. | medium |
| **Embroidery file of a turtle drawing (DST)**, so that a drawing can be stitched on a machine; reference: [turtleShepherd.js](https://github.com/backface/turtlestitch/blob/master/stitchcode/turtleShepherd.js). In the same place, the drawing as PNG (`SvgImage.png` exists, used only by the cluster lab). (#85, #71) | medium |
| **Teachers adapt a workbook for their class:** leave out sections or tasks (or put a text in their place), switch hints on or off (privacy). The workbook editor can already remove elements from a copy, but learners cannot open the copy ([workbook editor: open work](../workbook-editor/open-work.md)). Needs a design of its own. (#97) | larger |

## Migrated workbooks: own design sessions

New interactions that a migrated workbook needs to reach the original's full functionality. Each needs its own design
session with Andre before it is built or changed.

| To-do | Effort |
| --- | --- |
| **Cluster editor** (face recognition workbook, p. 7): learners mark groups of points in a scatter plot. Own design session. | larger |
| **Step simulator for k-NN and k-means** (face recognition workbook, chapters 5 and 6, and 8.3 of the original): run the algorithms step by step, including k-NN on the real LFW face vectors, which needs the data and vector maths in the browser. Own design session. | larger |
| **Gradable format of the k-NN programming task** (face recognition workbook, chapter 7): the native edition stores points and labels in two parallel lists and gives the sorting, because the Python reader supports neither mixed lists nor lambdas. Review the expected solution's structure by hand with Andre; larger changes may be needed for a sensible, gradable format. | medium |

### Interactions that fit the task

From the review of all migrated workbooks. Andre wants all three; the open questions are settled with Andre before building.

| To-do | Effort |
| --- | --- |
| **Predict, run, compare.** Today the result stands there before it is predicted: embroidery 5.2, 5.3 and 6.1 are recreate-shape exercises that start solved, and the four turtle sheets of the PRIMM course draw at once. An interaction of its own names the prediction, any existing interaction of the workbook, by element ID; its result stays covered until the learner has predicted and presses Run, then both stand side by side. Its answer holds only that it was run. `ContentReferences` has to check references to interactions other than programming exercises. It could later replace the compression workbook's `PreviousAnswer`. Open: whether the prediction can still change after the run (suggested: no); a small drawing tool as a form of prediction (the image editor for sketch tasks above), until then a choice of drawings. | medium |
| **Mark places in a picture.** A click sets a numbered mark, optionally with a line of text; where the author gives areas, a grader says which were found. For the hazards in the street picture (image recognition 0.2), suspicious places in pictured messages (phishing), cookie banners (tracking) and saliency maps (autonomous weapons). First without free shapes and without marking text. Needs a way to set marks by keyboard. | medium |
| **Value tables instead of free text.** Questions about values while a program runs, such as what happens to `i` in PRIMM 4.3, `i mod 2` in embroidery 5.1 (seven number fields) and the Koch curve's lines and width per level in embroidery 6.1, become an `AnswerTableInteraction` with expected values. No new type; values computed from a run are left out. | small, content |

### Image recognition workbook

The [image recognition workbook](../../lookandfeel/workbooks/image-recognition.md) adapts these tasks of the original
with existing interactions; implementing them in full needs a new interaction, each with its own design session first.

| To-do | Effort |
| --- | --- |
| **Picture choice.** Ticking the cat photos in the photo library (part 1, chapter 1.2, task 4); today a written answer. Own design session. | medium |
| **Network editor.** Drawing hidden neurons and their connections (part 2, chapter 3, tasks 2, 5 and 6), including the simplified five-pixel network of option 2; today a detector table, a pixel canvas with fixed detectors and four threshold neurons. Own design session. | large |
| **Guessing game with game state.** Guessing digits by naming fields, with rounds and score (part 2, chapter 3, task 3); today played on paper. Own design session. | medium |

## Ideas for new workbooks

- Islamic patterns and tilings (#89); puzzle tilings (#90)
- Navigation at sea in former times (#91): trigonometry through navigation, with GeoGebra-like tasks and calculations
- Naive questions of pupils, lower secondary (#92)
- "What does my filter bubble look like, and yours?" (#93)
- Series: fundamental ideas of computer science (#94)

## Unclear: ask before working on these

- "Page margin like an artifact", Esc in the window, mouse-over when embedded.

## On hold

- Event hat block, flowchart tooltips, run status.
- **Low-threshold keyword check:** an accepted answer that counts when the text contains one of its words, ignoring case
  ("farb", "colo", "farve"), as a cheap alternative to LLM grading of short answers. Little benefit expected.
