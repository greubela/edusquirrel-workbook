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
| **Better placement of diagrams.** Placing the boxes of a class diagram and routing its edges becomes a general graph problem (nodes with a size, directed edges), separate from the methods that solve it, and starts with a simple one. Later: better methods, such as hierarchical graph drawing, also for other graphs like the dependencies between sections. No force-directed layout as the default, it costs too much. | medium |
| **Move the boxes of a class diagram by drag and drop**, as in BlueJ. To settle then: whether the positions are saved with the answer, and how arrows run around boxes placed freely. | medium |
| **Compact graph layout with fixed connection points**, as a second layout method in a PR of its own; the basic layered method does not wait for it. Andre's model is Tim Hegemann's work on orthogonal drawings ([WueOrtho](https://github.com/WueGD/wueortho), Apache-2.0). It also routes arrows around freely placed boxes, so it goes with drag and drop. | medium |
| **The table diagram of the SQL editor on the same graph model**, once an edge can end at a row of its box. | small to medium |
| **Java syntax coverage.** Not every Java construct is accepted; extend where students run into gaps. | ongoing |
| **Objects from library modules, and inheritance.** A library (`BeDependency`) so far offers only static functions; it should also offer classes whose objects have methods, such as `Actor` of `strype.graphics`. Inheritance (`class Cat(Actor)`) is rejected as unsupported in Python and Java. Needs a design of its own: how the shared tree, the libraries and the runs represent both. | larger |
| **Other negative bounds of parts.** `t[-2:]` of a variable is written with the length; `t[-n:]` and `words[0][-2:]` are refused (`UnsupportedReason.SliceFromEnd`). Counting bounds from the end in a run as single positions do would silently give wrong parts of short lists (`xs[len(xs) - 5:]` of three items), so supporting them needs a design for bounds before the start. | medium |
| **A part of a called list up to its end** (`xs()[2:]`) calls `xs()` twice after a conversion, since the end is written as its length. Parts of texts leave the end out or are refused (`TextIntrinsics.toEnd`, `SnapTextPart`); lists need the same. | small |
| **`SystemIO` library.** Decided: `System` (output), `ReadLine` and `FetchText` become one library, `SystemIO`. Design needed: what exactly goes in, which files it needs in Java and Python, and how a task releases `fetch_text` when the console is always available. File commands may follow later. Part of moving the libraries into files (W11h). | medium |
| **Frame view of Python like [Strype](https://strype.org)** (low priority). Recommended if it comes up again: rebuild it on our syntax tree as a third mode of the Python tab beside code and diagram, with the text as the stored state; do not embed the original (a fork with Vue, it rejects type hints and rewrites the text). Then open `.spy` projects as Python; a stage for `strype.graphics` needs a design of its own. | larger |
| **Reproduce in the browser:** text selection errors other than an invisible selection; code missing after reopening a task; lines jumping when clicking through the code. Fix what still happens. | small |
| **Structogram (Nassi-Shneiderman) as another view** beside the flowchart. (#83) | medium |
| **Block editor: pick values from a list.** The value popup takes typed text; offer the known variables and typical literals to choose from. (#84) | small to medium |
| **Block editor: shape for several possible types.** Every type without a shape of its own (union, list, class, any) is drawn as the same "duck"; mark the possible types with small symbols. (#81) | medium |
| **`requests` library for Python programs**, for workbook tasks with real web data. Runs with Pyodide only. Design needed: which addresses are allowed, CORS. (#86) | larger |
| **Robot and Arduino that run outside the workbook.** A downloaded program's `Robot` and `Arduino` classes only declare their commands, which do nothing or answer a fixed value (`RobotLibrary`, `ArduinoLibrary`). They should simulate the world and the board on their own, in Java and Python, as the downloaded Java `Turtle` draws on its own. Their sources then lie beside `Turtle.java` as files. | larger |
| **More Java forms converted automatically** (low priority). `text.split(",")` with a fixed separator, `a.compareTo(b) == 0`, several variables declared in one line, `new LinkedList<>()` and `Integer.toString(n)` are rejected so far. Writing `"B".equals(c)` instead of `c.equals("B")` would keep downloaded Java from failing at `null`, at the price of a less natural form. | small |
| **Inputs as a tab of Eva.** The learner sees and changes what a run is given (`ModuleInputs`: the lines `input()` reads, the robot's start world) in a further tab "Inputs" beside the code. Builds on a programming exercise's own default inputs, which Run uses. To settle then: whether the changed inputs are saved with the answer, and that tests keep their own. | medium |
| **Drawing with `WorkbookGUI` as a library for learners**. The module that opens a window and draws for the downloaded `Turtle` and `Robot` stays internal at first. Offering it to learners needs its commands with their spellings and Snap blocks, recording in Pyodide and in the interpreter, and a view that draws each picture as SVG. | larger |
| **Loops with `break` in tests that give inputs.** Such a test runs only programs the shared program tree can express, so a correct program with `while True` and `break` fails it. | medium |
| **The computed run stops at a variable without a value**, as Python does; now the variable counts as 0. Until then such a task runs in the editor (PRIMM sheet 1). | small |
| **The computed console shows the given input** behind its prompt, as a terminal does; now the next output follows in the same line. | small |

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
| **Rework the monks workbook** (on hold, not used until then). Feedback to address: the Koch template `koch(270, 3)` does not match its text (three curves of depth 2); tower task 1 is hard to understand; some questions have answers that are a matter of definition; texts are written from the author's view and lack definitions (the English version did not help); stories part 2 are confusing and laborious; the Minecraft "next" button is hard to find; "The diagrams" did not work; tasks should be more stepwise, with more multiple-choice questions. | large, content |

## Other bugs and wishes

| To-do | Effort |
| --- | --- |
| **Safari:** submitting failed, students had to switch to Chrome. Reproduce. | unclear |
| **Snap, chapter 3, tasks 3 and 4** suddenly could no longer be edited. Investigate. | unclear |
| **Image editor for sketch tasks.** "Sketch the output, e.g. in Paint" (PRIMM 2.1 and similar) needs a drawing field instead of a text field. | medium to large |
| **Evaluating the study mode's answers.** They are [saved only](../../architecture/workbook-interaction-architecture.md#the-study-modes-questions); showing them to teachers would name who disliked a task, so an evaluation without names fits a study better. Needs a design of its own. | medium |
| **Every text in a box.** Go through the existing workbooks for texts and pictures that stand loose in a section, and give each a box with a heading ([rule](../../lookandfeel/workbook-boxes.md)). Show each change before and after. | medium, content |
| **More pictures of real bags in the embroidery workbook**, as motivation: bags that learners stitched, near the masterpiece (8.1) for example. | small, content, needs photos |
| **Old sites point to the local editors.** Later, once both editors are live: kmeans.eu leads to the cluster lab (`/editor/cluster-lab`), netvisard.de to the network trainer (`/editor/network-trainer`). Keep these two addresses stable. | small, on the old sites |
| **Licenses.** Decided: our code AGPLv3 or later, like the bundled Snap; workbook texts and our own images CC BY-NC-SA 4.0 for now. Not in effect yet: Andre puts them in place in person, with legal advice. Until then add no license files, neither ours nor the AGPL text for Snap. | legal, not a coding task |
| **Half points in the correction CSV.** The teachers' CSV (`ReviewSheet`) writes "2.5", which German Excel does not read as a number. | small |
| **Permission for the saliency maps** by Peter Eisert (autonomous weapons, marked `third-party`): ask him; Andre does this in person. | small, not a coding task |
| **Make the place of grading more obvious**, e.g. an arrow fading in beside the panel that points to the check button when nobody checks for 10 s after answering. Designed in its own thread. | medium |
| **Mark follow-up tasks.** A later [programming exercise stage](../../architecture/programming-exercise-stages.md) continues the learner's program from the task before; so far learners notice it only by their code being there again. Show it in the task's line, and with it perhaps which step an older hint belongs to. A design with pictures first, then a PR of its own. | small to medium |
| **Progress bar at the top as a horizontal graph.** Show a workbook's sections there in the arrangement and look of the section graph, from left to right. Simulated with fixed examples first and built only once the pictures are accepted. | medium |
| **Read sample solutions only when needed.** Opening a workbook reads every sample solution in it, which takes seconds for the 365 programs of the shape of the day. The shape of the day avoids it by keeping its solutions as unread text (`ShapeExercise`); reading on demand would help every workbook with sample solutions, and the gallery. Changes `ShapeTarget` and the graders with their saved format. Needs a design of its own. | larger |
| **Line width on the selection cards.** The cards of an exercise selection (shape of the day, embroidery) draw their shapes with 1 px instead of 3 px lines, so that dense shapes stay recognizable. Look at it again: simple shapes look thin now. | small |
| **Teachers adapt a workbook for their class:** leave out sections or tasks (or put a text in their place), switch hints on or off (privacy). The workbook editor can already remove elements from a copy, but learners cannot open the copy ([workbook editor: open work](../workbook-editor/open-work.md)). Needs a design of its own. (#97) | larger |
| **Exceptions, second step** (Java and Python), after the first step and inheritance: exception classes of the learner's own and `finally`. The first step knows only built-in kinds of errors. | larger |
| **Several superclasses, only for fully abstract classes and interfaces**, after inheritance and abstract classes. Several superclasses are otherwise not supported: in Python the class `super()` leads to depends on the object, so a constructor call that the editor adds can break a program that ran before. Without constructors and attributes that question does not arise. Draft: `vererbung/p4a-mehrere-oberklassen.md` in the project files. | open |
| **Downloads are normalized, and normalized programs run in the plain language**. Eva may read spellings of its own, such as `set_color("red")`, as long as normalizing writes the real command (`turtle.color("red")`). Today a single Python or Java file is downloaded as typed (`ProjectLayout.asWritten`), so such a program fails outside the workbook. The embroidery commands have no counterpart in the original turtle and need a library of their own. | medium |
| **Test with the original `turtle.py`**, without a window: it compares the lines of all workbook programs with our simulator, so that every exercise keeps running in plain Python. Comes with the change of the workbook programs to `import turtle`; before that the imports are missing. | small |
| **Show whether enough sections are done** (working name `VerifyProgressInteraction`): an element that shows the navigation once more and turns green when a requirement such as "2 of these 3" is met. First case: the modules to choose in section 4 of the phishing workbook, which are plain text until then. `ExerciseSelection` already counts the same way for the exercises inside one section. Needs a design of its own. | open |
| **Show videos and animations (GIF) in a workbook**, above all videos: either YouTube embedded in an iframe, or our own player for videos from the resources folder. To settle first: an embedded YouTube video sends data of the learners to Google, files of our own need storage and a license. Today the workbooks link their videos (autonomous weapons, image recognition, blockchain). | medium |
| **Unused worker commands.** Only tests call `worker.parseSnapXml` and `worker.calculateQrCode`; the QR editor calculates on the page. Use them or remove them, apart from the `ProgramForms` work. | small |
| **Draw Snap previews in core.** Previews use the original Snap in the browser, which writes them as SVG. A drawing of our own in core, for previews only, would need neither Snap nor a cache in the client. Missing today: counting loops, Snap's wording of the blocks, parameters in the heads of custom blocks, arrows and the flag; blocks that only Snap knows need an answer. Design it first. | larger |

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
| **Predictions by drawing.** Predicting what a program draws ([predict and run](../../lookandfeel/predict-run.md)) is done in words so far. A small drawing tool (the image editor for sketch tasks above), or a choice of drawings until then, would suit it better; a choice needs an `answerContent` of its own. The compression workbook's `PreviousAnswer` could become a predicted run's sibling or be replaced by it. | medium |
| **Value tables instead of free text.** Questions about values while a program runs, such as `i mod 2` in embroidery 5.1 (seven number fields), become an `AnswerTableInteraction` with expected values. No new type; values computed from a run are left out. | small, content |
| **A Java variable named like a method it is set from** (`int size = size();`) becomes Python that stops at the start, as the variable hides the function there. The writer should keep the names apart. | small |
| **Normalizing Java keeps a block comment before a class**; now it is left out, which the changes name. | small |

### Image recognition workbook

The [image recognition workbook](../../lookandfeel/workbooks/image-recognition.md) adapts these tasks of the original
with existing interactions; implementing them in full needs a new interaction, each with its own design session first.

| To-do | Effort |
| --- | --- |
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
