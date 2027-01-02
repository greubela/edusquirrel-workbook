# Programming exercises

`ProgrammingExercise` is the shared model for free programming, Java tasks, turtle-shape
recreation, sorting tasks and provided projects. All use one answer-bound renderer and the same grading,
hint and annotation pipeline. Java is a language setting; shape recreation adds a grader;
a number-list or sudoku preview adds an `ExerciseDataView`. `ProgrammingExercise.sortList` builds a sorting task:
one `ProgramDataTestGrader` per test list checks the sorted result and the `SortingMethod`
([`SortListTests`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/programmingExerciseRegular/SortListTests.scala)),
and its previews replay the example list step by step (`StepSource.NumberList`).

The model contains `elementId`, a self-contained `initProgram: ProgrammingState`,
`editorConfig: ProgrammingEditorConfig`, `graders: ProgrammingGraders`, optional task text,
optional data preview and an optional provided project resource. Runtime editors and
scaffolders are derived from these values, not serialized. Use typed programming states;
the interaction itself accepts `ProgrammingState`.

```scala
import it.evadid.workbook.interactions.programming.*
import it.evadid.vm.code.defining.BeReference
import it.evadid.vm.conversion.dependencies.KnownDependencies

val rules = ProgrammingEditorConfig(
  allowedDependencies = Seq(KnownDependencies.turtle),
  allowedStructures = Set(ProgramStructure.Repeat),
  maxCommandUsage = MaxCommandUsage(
    occurrencesInCode = Map(TurtleOperations.reference("forward") -> 1)
  )
)

val task = ProgrammingExercise.recreateTurtleShape(
  elementId = ElementId("stable-exercise-id"),
  initProgram = initialProgram,
  target = ShapeTarget.Drawing(targetDrawing),
  editorConfig = rules,
  instructionText = Some(taskText)
)
```

Write initial programs and sample solutions strongly typed, also in Python: annotate variables,
parameters and return types (`side: float = 200`, `def hexagon(side: float) -> None:`). Without
hints a variable's type comes from its first value, so converting `side = 200` followed by
`side = side * 0.95` to Java declares `int side` and casts each product back to `int`, which
changes the drawing.

The target (`ShapeTarget`) is either a written drawing (`ShapeTarget.Drawing`) or the drawing a sample solution draws
(`ShapeTarget.SampleSolution`), which also becomes the task's sample solution. The grader and the target previews run a
sample solution as every other program runs, through `ProgramForms.run`
(engine `PyodideOrStatic`, cached per page), so its drawing is known once that run ended.

How a shape test compares (`ShapeComparison`, given to `ProgrammingExercise.recreateTurtleShape` and kept by
`RecreateShapeGrader`) is one configuration with explicit properties, all off by default:
- `matching`: `LineMatching.Exact(travel, repeats, tolerance)` matches each target piece by a drawn piece however the
  lines are split; `travel` compares pen-up travel too, `repeats` counts a piece drawn again as an error (drawn twice),
  `tolerance` is the distance within which two points count as one (default `1e-7`).
  `LineMatching.Covered(tolerance)` only asks that every target line be covered within the tolerance, however and how
  often it is drawn (e.g. the Koch snowflake).
- `colors`: a target line drawn after its program set a pen colour (`TurtleGraphic.Movement.color`, read by
  `RGBColor.parse`, so `"red"`, `"#ff0000"` and `rgb(255,0,0)` are one colour) must be drawn in that colour, else it is
  in the wrong colour (`WRONG_COLOR`, shown in its own colour). Lines drawn before any colour call, or after one the
  trace cannot read, may have any colour.

Pen size, written texts and fill colours are not compared. A free drawing has no target (`ShapeTarget.AnyDrawing`):
it passes once it draws a line.

The shape factory adds its independent `RecreateShapeGrader` and, when there is public
task text, the optional hint task. Further shape tests go in `ProgrammingGraders`, each with its own entry, such as
`polygon(7, 40)` against the sample solution's drawing of the same call; the first shape test is the exercise's shape,
which its line compares with (`ProgrammingExercise.shapeGraders`).

Every programming test knows its entry (`ProgrammingTestGrader.entry`, a `ProgramEntry`, by default the program's
start): a test that runs the program judges the run from there (a shape test, a data test's call, a command count
during execution, a unit test's `run_program()`); a test of the code as written (structure, a count in the code)
judges the code a run from there reaches (see [Permissions and usage limits](#permissions-and-usage-limits)); the
permission check and protected functions judge the whole program. What a call draws is a shape test with that call as
its entry; how a run from an entry calls the program's functions is a unit test made by
`ProgrammingUnitTestGrader.calls`: the number of calls of one function and its first calls with their arguments, from
the calls the harness traces (`trace_calls=True`). The snowflake checks its recursion so: `koch(135, 3)` calls `koch`
85 times, first `koch(135, 3)`, `koch(45, 2)`, `koch(15, 1)`, `koch(5, 0)`. What a run from the start prints is a unit test made by
`ProgrammingUnitTestGrader.printing` ([program output](program-execution-interface.md)). A sample solution runs from the test's entry too
(`ShapeTarget.drawing`). Additional checks go in `ProgrammingGraders`, rather
than subtype-specific test-suite or structure-test constructor fields:

```scala
val task = ProgrammingExercise(
  elementId = ElementId("list-swap"),
  initProgram = javaProgram,
  editorConfig = ProgrammingEditorConfig.java,
  graders = ProgrammingGraders(availableGraders = checks, hintTask = Some(taskText)),
  instructionText = Some(taskText),
  dataView = Some(listPreview)
)
```

`editorConfig.newCommands` and `newStructures` name what a task introduces compared with the one before; the block
palette labels the blocks they offer with a small, faded "new" beside the block (`SnapCodeEditorConfig.forProgramming`,
`SnapPaletteInstaller`). They allow nothing themselves, and the text editors ignore them:

```scala
rules.copy(newCommands = Set(TurtleOperations.reference("penup")), newStructures = Set(ProgramStructure.Repeat))
```

## Allowed changes

`editorConfig.allowedChanges` ([`AllowedChanges`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/AllowedChanges.scala))
says which parts of the starting program students may change: `WhitelistedMethods` (only these functions; all others,
`main` included, are locked), `BlacklistedMethods` (all but these) or `NonModuleMethods` (the program's own code; what its
dependencies define is locked). New functions are always allowed. Functions are `BeReference.OfFunction`s, as for command
limits, so the rule holds after a language switch; `AllowedChanges.functionsNamed` finds them in the starting program
by name (`"main"`, `"Main.draw"`):

```scala
ProgrammingEditorConfig.java.copy(allowedChanges = AllowedChanges.BlacklistedMethods(AllowedChanges.functionsNamed(initProgram, "main")))
```

A restricted exercise adds a required `ProtectedFunctionsGrader`: each locked function keeps the starting program's
parameters and body as `BeExpression` (calls count by the called function's signature, so helpers may change or move).
Like the permission check it is a diagnostic, not task-completion evidence for hints.
The Java/Python structure editors lock the same definitions (`AllowedChanges.lockedSpans`, matched by name in the
shown text): CodeMirror drops the reader's changes there and shows them greyed (`CodeMirrorLockedRanges`); a new
document, such as a language switch, still applies. The class diagram offers no Delete for a locked method. Snap blocks nothing: the
editors only help avoid accidents, and the grader decides. A starting program's empty `main` is no definition and cannot be named.

## Permissions and usage limits

Every exercise adds the same permission check and any configured usage limits, checked on the shared program
tree, not by text filters or editors. The permission check is an optional test: the allowed constructs guide the
learner, and a program using others still solves the task; the usage limits stay required. `ProgrammingPermissionsGrader` checks the parsed program, uncalled function bodies
included: typing a forbidden element is allowed, disallowed code stays saved and fails the grade, an unsupported or
unreadable program cannot pass the check, and no editor deletes or rewrites code to enforce the rules. Editors only offer what
is allowed (Snap's palette: [exercise palette](snap-editor.md#exercise-palette)). Hints use the task and usage checks
as evidence, not permission diagnostics.

Static checks (`ProgramStructureGrader`, command limits in code) judge only the code a run from the test's entry
reaches (`RunnableProgram.reach`, `BeProgram.usedCode`): from the start, the startup and every function it calls,
transitively; from a call, that function and the functions it calls. A call reaches every function of its name and
number of parameters. Other code, such as an uncalled function or Snap scripts without a startup hat, neither satisfies
nor violates them; without the entry's function nothing is reached. The permission check and protected functions
judge the whole program.

`maxCommandUsage` has independent maps keyed by resolved functions (`BeReference.OfFunction`, also of user-defined
functions through `BeFunctionSignature.reference`):

```scala
val forward = TurtleOperations.reference("forward")
val limits = MaxCommandUsage(occurrencesInCode = Map(forward -> 1), callsDuringExecution = Map(forward -> 4))
```

This permits one authored forward call reused up to four times. Missing entries are unlimited; zero forbids usage and
negative maxima are invalid. Static counts include both branches of reached code without running the program; runtime
counts come from the bounded `BeProgramInterpreter` (nested and recursive calls included) and need a completed run, else
the grade is an error. Each limit is its own required grader: turtle limits keep the deployed `TurtleCommandUsageGrader`
identities, others use `CommandUsageGrader`. Control structures are checked by permission and structure graders, not
usage counts.

## Turtle assessment

[`TurtleGradingLogic`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/programmingExerciseTurtle/TurtleGradingLogic.scala)
(core) holds the limits (comparable command types, tracing and comparison work, display range), the coverage tolerance
and the verdict: `checked` accepts a drawing or names its `TurtleDrawingProblem`, and `assess` compares within the
limits; the comparison holds the verdict every grader, hint and preview uses. A drawing beyond the limits is incorrect.
`freeVerdict` judges a drawing without a target.
Problems are `Message-TurtleDrawing*` language-map entries ([messages](messages.md#translations)).
`TurtleDrawingScenes` builds the scenes views show from these results, in the worker
([program forms](program-analysis-and-execution.md#a-program-in-another-form)).

## State and rendering

Configuration never reinterprets state: the primary constructor keeps the supplied state exactly, convenience factories
add their libraries with `updateDependencies`, and edits and conversions keep a state's dependencies even when the
answer breaks the exercise's rules. Libraries available to a program and permission to use them are separate.

One renderer, `ProgrammingExerciseLine`, serves every kind; drawings, replays and data views observe the one central
answer Var, and analysis runs on the shared [analysis and execution](program-analysis-and-execution.md) infrastructure.
Beside the program card, the workbook line shows the exercise's overview previews, and Eva's side panel its side
previews, both [derived content](derived-content.md) of the answer
([`ExercisePreviews`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ExercisePreviews.scala)).
By default they derive from the graders: the line shows the answer against the recreate-shape target, else its drawing;
the side panel, in the Aufgabe tab, the first recreate-shape target alone (Vorlage) and the data view; the comparison and
the step replay are the shape tests' views in the Test tab. An exercise can list its own, such as the console of
its run (`ProgrammingExecutionPanel`, as in Eva's output tab).
Resource exploration loads the XML asynchronously and opens the complete project in a
read-only in-page view, with a turtle-output panel and the original XML download.
Language switches show complete source, including helper functions and detached scripts.
The loaded project is never written into an answer history; exploration has no grader.
`ProgrammingExercise.exploreProject(id, path)` selects this configuration, and
`editorConfig.readOnly` also supports a directly supplied initial program.

How the overview line looks (program card, Code row, previews, download and upload): [controls and layout](../lookandfeel/controls-and-layout.md#programming-exercise-line).

Several tasks can share one exercise's program as [stages](programming-exercise-stages.md), each with its own text and
the tests it checks.

Reading a program rather than writing one is a separate interaction: [find the statement that draws a line](find-line-exercise.md).

## Saved format

All programming exercises save in `ProgrammingExerciseFormat`. Histories saved under the names the GdP deployment used for
programs (`TurtleRecreateShapeInteractionFormat`, `ProgrammingExerciseWithLlmScaffoldingAndGrading`) are read as it
(`GdpDeployedData.format`); state codecs and grader references stay as that deployment wrote them, as do the Monks exercise IDs and `_history` keys
([deployed GdP data](state-and-serialization.md#data-written-by-the-deployed_for_gdp_do_not_change-version)).
`SessionFileJourneySpec` restores, edits and saves text, Snap and deployed-format histories of all six Monks programming
exercises, keeping answers and feedback.
