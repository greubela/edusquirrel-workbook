# UX feedback from trial runs: open work

To-dos from trial runs and student feedback on the workbooks. Only open points are listed; a point that gets a design of
its own moves into its own guide in `docs/project/` and is linked from here. Effort is a rough estimate.

## Code editor

| To-do | Effort |
| --- | --- |
| **Errors while typing.** Typing marks the rest of the code red and the error message covers the target drawing; students also ask for error explanations they understand. Design: [latest results and diagnostics while typing](../latest-results-while-typing.md). | larger |
| **Class diagram of an unreadable draft.** With an unclosed bracket the parser no longer reads the class, so the UML view shows only an empty module box. Needs fault-tolerant structure recognition in the parser. | medium |
| **More VS Code shortcuts.** Formatting and Ctrl+click exist; find out which others students miss. | small each |
| **Class diagram: `math.pow` typed in Python counts as unused.** It is read as `**`, so the library box hides it although the program calls it. Applies once the diagram shows only the members a program uses. | small |
| **Calls of the original turtle with named or paired values.** From reading the code, not tried: `circle(50, extent=90)` draws a whole circle, `goto((10, 20))` does not move, and `circle(50, None, 6)` takes the steps for the angle, since the recording in Pyodide (`PythonRuntime`) drops or misreads these values. They should draw as plain Python does. | small |
| **Functions with a decorator or default values run from a call only in Pyodide** (`@lru_cache`, `def f(a, top=5)`). The interpreter reports them as not defined, so tests that count data or commands cannot use them. No exercise needs it so far. | medium |
| **Arduino C: a variable created in a block and used after it** is declared inside the block, so the code does not compile. Java already declares it before the block; use the same rule from one place. | small |
| **`ord` of a text with several characters** stops in Python, while the Java made from it silently takes the first character. Report it on the existing way. | small |
| **Java: `c == 'H'` for a rejected `char c`** is still rewritten to `"H".equals(c)`, which is always false. Low priority, as `char c` is reported anyway. | small |
| **Messages around classes.** A Java class with both `main` and a superclass gets no message of its own; the completion offers private members; a message at a locked language tab ends with two punctuation marks ("erreichbar.: t.__name"). | small each |
| **The simulator's message about objects** ("does not support object operations") exists in English only and does not point to "With Pyodide". | small |
| **A comment directly before a class** moves to the global code in Python and Scala instead of staying with the class. | small |
| **`PythonMethodEditing` needs a neutral name**, as Arduino, Scala and `.jsh` use it too. After the libraries from files. | small |
| **A Python function body without indentation is not reported as an error**, so such a program is still downloaded. Low priority. | small |
| **Running objects in our own simulator**, with the output of an object as in the other runs. Decided, not built. Abstract classes that come from a library follow later. | medium |
| **Java: `super.x` for an inherited attribute** is refused as an unknown attribute although it is valid, since `CallBinding.memberOf` treats `super` as Python does. | small |
| **One helper for the names a program assigns in statements.** `ErrorClasses.Reading.defined`, `ReadIntrinsicCalls.keptApart` and `WhileToCountingFor.assigned` each collect them on their own; put one in `NeutralTree`. | small |
| **Move the boxes of a class diagram by drag and drop**, as in BlueJ, on the [graph model](../../architecture/graph-drawings.md). To settle then: whether the positions are saved with the answer, and how arrows run around boxes placed freely. | medium |
| **Compact graph layout with fixed connection points**, as a further [layout method](../../architecture/graph-drawings.md) beside the layered one. Andre's model is Tim Hegemann's work on orthogonal drawings ([WueOrtho](https://github.com/WueGD/wueortho), Apache-2.0). It also routes arrows around freely placed boxes, so it goes with drag and drop. | medium |
| **The table diagram of the SQL editor on the same graph model**, once an edge can end at a row of its box. | small to medium |
| **Java syntax coverage.** Not every Java construct is accepted; extend where students run into gaps. | ongoing |
| **Objects from library modules, and classes deriving from them.** A library (`BeDependency`) so far offers only static functions; it should also offer classes whose objects have methods, such as `Actor` of `strype.graphics`. A class deriving from one (`class Held(Actor)`) is rejected as unsupported in Python and Java, which support superclasses of the program only. Needs a design of its own: how the libraries and the runs represent them. | larger |
| **Other negative bounds of parts.** `t[-2:]` of a variable is written with the length; `t[-n:]` and `words[0][-2:]` are refused (`UnsupportedReason.SliceFromEnd`). Counting bounds from the end in a run as single positions do would silently give wrong parts of short lists (`xs[len(xs) - 5:]` of three items), so supporting them needs a design for bounds before the start. | medium |
| **A part of a called list up to its end** (`xs()[2:]`) calls `xs()` twice after a conversion, since the end is written as its length. Parts of texts leave the end out or are refused (`TextIntrinsics.toEnd`, `SnapTextPart`); lists need the same. | small |
| **`SystemIO` library.** Decided: `System` (output), `ReadLine` and `FetchText` become one library, `SystemIO`. Design needed: what exactly goes in, which files it needs in Java and Python, and how a task releases `fetch_text` when the console is always available. File commands may follow later. Part of moving the libraries into files (W11h). | medium |
| **Frame view of Python like [Strype](https://strype.org)** (low priority). Recommended if it comes up again: rebuild it on our syntax tree as a third mode of the Python tab beside code and diagram, with the text as the stored state; do not embed the original (a fork with Vue, it rejects type hints and rewrites the text). Then open `.spy` projects as Python; a stage for `strype.graphics` needs a design of its own. | larger |
| **Reproduce in the browser:** text selection errors other than an invisible selection; code missing after reopening a task; lines jumping when clicking through the code. Fix what still happens. | small |
| **Structogram (Nassi-Shneiderman) as another view** beside the flowchart. (#83) | medium |
| **Block editor: pick values from a list.** The value popup takes typed text; offer the known variables and typical literals to choose from. (#84) | small to medium |
| **Block editor: shape for several possible types.** Every type without a shape of its own (union, list, class, any) is drawn as the same "duck"; mark the possible types with small symbols. (#81) | medium |
| **`requests` library for Python programs**, for workbook tasks with real web data. Runs with Pyodide only. Design needed: which addresses are allowed, CORS. (#86) | larger |
| **Arduino programs that run outside the workbook.** A downloaded program's `Arduino` class only declares its commands, which do nothing or answer a fixed value (`resources/libraries`). It should simulate the board on its own, in Java and Python, as the downloaded `Turtle` and `Robot` draw on their own. | larger |
| **More Java forms converted automatically** (low priority). `text.split(",")` with a fixed separator, `a.compareTo(b) == 0`, several variables declared in one line, `new LinkedList<>()` and `Integer.toString(n)` are rejected so far. Writing `"B".equals(c)` instead of `c.equals("B")` would keep downloaded Java from failing at `null`, at the price of a less natural form. | small |
| **Inputs as a tab of Eva.** The learner sees and changes what a run is given (`ModuleInputs`: the lines `input()` reads, the robot's start world) in a further tab "Inputs" beside the code. It starts from the exercise's own inputs (`ProgrammingExercise.inputs`), which Run and a download read already. To settle then: whether the changed inputs are saved with the answer, and that tests keep their own. | medium |
| **A drawing library for learners.** A module that opens a window and draws. The downloaded `Turtle` and `Robot` each have a window of their own and share no such module. It needs commands with their spellings and Snap blocks, recording in Pyodide and in the interpreter, and a view that draws each picture as SVG. | larger |
| **Loops with `break` in tests that give inputs.** Such a test runs only programs the shared program tree can express, so a correct program with `while True` and `break` fails it. | medium |
| **The computed run stops at a variable without a value**, as Python does; now the variable counts as 0. Until then such a task runs in the editor (PRIMM sheet 1). | small |
| **The computed console shows the given input** behind its prompt, as a terminal does; now the next output follows in the same line. | small |
| **A Java variable named like a method it is set from** (`int size = size();`) becomes Python that stops at the start, as the variable hides the function there. The writer should keep the names apart. | small |
| **A Java class calling a method of a class below it** with a cast around it (`(int) (2 * x + Main.three())`) is normalized to `Integer.parseInt(…)`, which does not compile, as the method's result is not known there yet. | small |
| **Normalizing Java keeps a block comment before a class**; now it is left out, which the changes name. | small |
| **Comments in a class body, between its methods, survive a conversion**, in Java and Python; now they are left out without a message. Design needed: how the program tree keeps them. | medium |

## LLM hints

| To-do | Effort |
| --- | --- |
| A language guide for the model (the task chat names the languages, but gives no guide for them). | medium |
| After a deploy, check that hints arrive with the configured model list (`OPENAI_MODEL`, see `LlmCompletion`). | small |

## Editor tutorial and monks workbook

Instead of many hints in task texts, the editors get a tutorial told as a picture story.

| To-do | Effort |
| --- | --- |
| **Editor tutorial as a picture story**, explaining among others turtle commands (`penUp`, `setPosition`) through the class diagram, the flowchart and the reset button. | medium, content |
| **Rework the monks workbook** (on hold, not used until then). Feedback to address: the Koch template `koch(270.0, 3)` does not match its text (three curves of depth 2); tower task 1 is hard to understand; some questions have answers that are a matter of definition; texts are written from the author's view and lack definitions (the English version did not help); stories part 2 are confusing and laborious; the Minecraft "next" button is hard to find; "The diagrams" did not work; tasks should be more stepwise, with more multiple-choice questions. | large, content |

## Other bugs and wishes

| To-do | Effort |
| --- | --- |
| **Safari:** submitting failed, students had to switch to Chrome. Reproduce. | unclear |
| **Snap, chapter 3, tasks 3 and 4** suddenly could no longer be edited. Investigate. | unclear |
| **Image editor for sketch tasks.** "Sketch the output, e.g. in Paint" (PRIMM 2.1 and similar) needs a drawing field instead of a text field. | medium to large |
| **Evaluating the study mode's answers.** They are [saved only](../../architecture/workbook-interaction-architecture.md#the-study-modes-questions); showing them to teachers would name who disliked a task, so an evaluation without names fits a study better. Needs a design of its own. | medium |
| **More pictures of real bags in the embroidery workbook**, as motivation: bags that learners stitched, near the masterpiece (8.1) for example. | small, content, needs photos |
| **Old sites point to the local editors.** Later, once both editors are live: kmeans.eu leads to the cluster lab (`/editor/cluster-lab`), netvisard.de to the network trainer (`/editor/network-trainer`). Keep these two addresses stable. | small, on the old sites |
| **Licenses.** Decided: our code AGPLv3 or later, like the bundled Snap; workbook texts and our own images CC BY-NC-SA 4.0 for now. Not in effect yet: Andre puts them in place in person, with legal advice. Until then add no license files, neither ours nor the AGPL text for Snap. | legal, not a coding task |
| **Half points in the correction CSV.** The teachers' CSV (`ReviewSheet`) writes "2.5", which German Excel does not read as a number. | small |
| **Scale of five answers on a phone.** The steps of a rating scale (`.likert-row`) wrap unevenly, two of them share a line; on narrow screens each step gets its own line. Affects the study mode and the survey of the monks workbook. | small |
| **A workbook's author stands in two places**, in `DigitalWorkbookCatalog` (card on the start page) and in `WorkbookMetadata.author` (title bar). The card should read it from the workbook; mind the order of initialization described in `WorkbookRegister`. | small to medium |
| **Axes on the selection cards** differ between the fixed picture and the moving drawing (grey with a large arrowhead, blue-grey with a small one); use one style. Look at it again first. | small |
| **Rename `ExerciseContainer` to `WorkbookBox`.** Decided; a mechanical commit of its own once no other branch changes the workbooks. Saved names and ids stay. | small |
| **Autonomous weapons: move the tasks with the external NetVisard to our network trainer.** The workbook still links to NetVisard. | medium |
| **Evacuation 5.1: prediction and measured times in one diagram** instead of typing the numbers over by hand. The experiment lacks the door width as an input. Needs a design of its own, low priority. | medium |
| **Simulations for a single workbook** (ideas, not decided): two chains side by side (blockchain 5.1), page visits and an advertising network (tracking). Each would be a new building block for one workbook. | larger |
| **Proofread the translations** of the sewing machine texts (Danish, Spanish, French, Turkish, Ukrainian) and of the new PRIMM texts (English, Danish). | small, content |
| **PRIMM workbooks: check the details.** Seen once: line numbers and lines not matching in the program preview (2.2, 4.2), backticks in the text (2.4, 4.3), pen colours given in starting programs although [drawings](../../lookandfeel/turtle-drawings.md) avoid them. | small |
| **Unused files in the bundled Snap.** Nothing refers to `morphic.dist.js` and `morphic.dist.txt` in `turtlestitchsrc` (about 400 KB); they are not part of the published Snap. Delete them. | small |
| **`PersistedHistorySnapshotSpec` has no sample of a recorded program test** (`AnnotationFormat.ProgramTestRunFormat`); the compiler warns about the missing case, and no test holds its saved form. | small |
| **Try on real devices:** the needles for marking places in a picture on a tablet and a phone, and a downloaded DST file on a real embroidery machine, with sharp corners and a change of colour. | small, not a coding task |
| **Permission for the saliency maps** by Peter Eisert (autonomous weapons, marked `third-party`): ask him; Andre does this in person. | small, not a coding task |
| **Make the place of grading more obvious**, e.g. an arrow fading in beside the panel that points to the check button when nobody checks for 10 s after answering. Designed in its own thread. | medium |
| **Mark follow-up tasks.** A later [programming exercise stage](../../architecture/programming-exercise-stages.md) continues the learner's program from the task before; so far learners notice it only by their code being there again. Show it in the task's line, and with it perhaps which step an older hint belongs to. A design with pictures first, then a PR of its own. | small to medium |
| **Progress bar at the top as a horizontal graph.** Show a workbook's sections there in the arrangement and look of the section graph, from left to right. Simulated with fixed examples first and built only once the pictures are accepted. | medium |
| **Read sample solutions only when needed.** Opening a workbook reads every sample solution in it, which takes seconds for the 365 programs of the shape of the day. The shape of the day avoids it by keeping its solutions as unread text (`ShapeExercise`); reading on demand would help every workbook with sample solutions, and the gallery. Changes `ShapeTarget` and the graders with their saved format. Needs a design of its own. | larger |
| **Cards of a row below each other on narrow screens**, in every workbook, by one general rule. Today they stay side by side on a phone, too narrow to draw or read in. Low priority; show phone pictures of the affected workbooks before accepting it. | small |
| **Line width on the selection cards.** The cards of an exercise selection (shape of the day, embroidery) draw their shapes with 1 px instead of 3 px lines, so that dense shapes stay recognizable. Look at it again: simple shapes look thin now. | small |
| **Teachers adapt a workbook for their class:** leave out sections or tasks (or put a text in their place), switch hints on or off (privacy). The workbook editor can already remove elements from a copy, but learners cannot open the copy ([workbook editor: open work](../workbook-editor/open-work.md)). Needs a design of its own. (#97) | larger |
| **Exceptions, second step** (Java and Python), after the first step and inheritance: exception classes of the learner's own and `finally`. The first step knows only built-in kinds of errors. | larger |
| **Several superclasses, only for fully abstract classes and interfaces**, after inheritance and abstract classes. Several superclasses are otherwise not supported: in Python the class `super()` leads to depends on the object, so a constructor call that the editor adds can break a program that ran before. Without constructors and attributes that question does not arise. Draft: `vererbung/p4a-mehrere-oberklassen.md` in the project files. | open |
| **Downloads are normalized, and normalized programs run in the plain language**. Eva may read spellings of its own, such as `set_color("red")`, as long as normalizing writes the real command (`turtle.color("red")`). Today a single Python or Java file is downloaded as typed (`ProjectLayout.asWritten`), so such a program fails outside the workbook. The embroidery commands have no counterpart in the original turtle and need a library of their own. | medium |
| **Test with the original `turtle.py`**, without a window: it compares the lines of all workbook programs with our simulator, so that every exercise keeps running in plain Python. | small |
| **Show videos and animations (GIF) in a workbook**, above all videos: either YouTube embedded in an iframe, or our own player for videos from the resources folder. To settle first: an embedded YouTube video sends data of the learners to Google, files of our own need storage and a license. Today the workbooks link their videos (autonomous weapons, image recognition, blockchain). | medium |
| **Unused worker commands.** Only tests call `worker.parseSnapXml` and `worker.calculateQrCode`; the QR editor calculates on the page. Use them or remove them, apart from the `ProgramForms` work. | small |
| **Draw Snap previews in core.** Previews use the original Snap in the browser, which writes them as SVG. A drawing of our own in core, for previews only, would need neither Snap nor a cache in the client. Missing today: counting loops, Snap's wording of the blocks, parameters in the heads of custom blocks, arrows and the flag; blocks that only Snap knows need an answer. Design it first. | larger |

## Migrated workbooks: own design sessions

New interactions that a migrated workbook needs to reach the original's full functionality. Each needs its own design
session with Andre before it is built or changed.

| To-do | Effort |
| --- | --- |
| **Step simulator for k-means** (face recognition workbook, chapter 6): replay the algorithm step by step, as the slideshow of k-nearest neighbours does. | medium |
| **Gradable format of the k-NN programming task** (face recognition workbook, chapter 7): the native edition stores points and labels in two parallel lists and gives the sorting, because the Python reader supports neither mixed lists nor lambdas. Review the expected solution's structure by hand with Andre; larger changes may be needed for a sensible, gradable format. | medium |

### Interactions that fit the task

From the review of all migrated workbooks. Andre wants all three; the open questions are settled with Andre before building.

| To-do | Effort |
| --- | --- |
| **Further kinds of prediction.** [Predict and run](../../lookandfeel/predict-run.md) asks for the prediction in words or as a choice among drawings; numbers and places in a picture are allowed (`PredictRunInteraction.Prediction`), without a factory method until an exercise uses them. Still missing is a small drawing tool (the image editor for sketch tasks above), which is to be an interaction of its own first. The compression workbook's `PreviousAnswer` could be replaced by it. | medium |
| **Value tables instead of free text.** Questions about values while a program runs, such as `i mod 2` in embroidery 5.1 (seven number fields), become an `AnswerTableInteraction` with expected values. No new type; values computed from a run are left out. | small, content |
| **Verify progress** (an idea for later, not decided). An interaction that shows the navigation of some sections or tasks again and turns green once a requirement such as “two of these three sections” is met; the learner ticks nothing, as the workbook knows what was done. First use: the phishing workbook, which states the requirement as text until then. “x of y” exists for the exercises of one box (`ExerciseSelection.required`, `InteractionProgress.ofSelection`), not yet across sections: reuse that rule. To decide: what counts as done for a section, and whether it is an interaction at all, as it has no answer of its own. | medium |

### Image recognition workbook

The [image recognition workbook](../../lookandfeel/workbooks/image-recognition.md) adapts these tasks of the original
with existing interactions; implementing them in full needs a new interaction, each with its own design session first.

| To-do | Effort |
| --- | --- |
| **Network editor.** Drawing hidden neurons and their connections (part 2, chapter 3, tasks 2, 5 and 6), including the simplified five-pixel network of option 2; today a detector table, a pixel canvas with fixed detectors and four threshold neurons. Own design session. | large |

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
- Limiting the attempts of an exercise. The number of attempts is only shown for now.
- **Low-threshold keyword check:** an accepted answer that counts when the text contains one of its words, ignoring case
  ("farb", "colo", "farve"), as a cheap alternative to LLM grading of short answers. Little benefit expected.
