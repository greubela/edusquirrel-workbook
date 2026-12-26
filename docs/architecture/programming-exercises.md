# Programming exercises

`ProgrammingExercise` is the shared model for free programming, Java tasks, turtle-shape
recreation and provided projects. All use one answer-bound renderer and the same grading,
hint and annotation pipeline. Java is a language setting; shape recreation adds a grader;
a number-list or sudoku preview adds an `ExerciseDataView`.

The model contains `elementId`, a self-contained `initProgram: ProgrammingState`,
`editorConfig: ProgrammingEditorConfig`, `graders: ProgrammingGraders`, optional task text,
optional data preview and an optional provided project resource. Runtime editors and
scaffolders are derived from these values, not serialized. Use typed programming states;
the interaction itself accepts `ProgrammingState`.

```scala
import it.evadid.workbook.interactions.programming.*
import it.evadid.vm.code.defining.BeCallableReference
import it.evadid.vm.conversion.dependencies.KnownDependencies

val rules = ProgrammingEditorConfig(
  allowedDependencies = Seq(KnownDependencies.turtle),
  allowedStructures = Set(ProgramStructure.Repeat),
  maxCommandUsage = MaxCommandUsage(
    occurrencesInCode = Map(BeCallableReference.turtle("forward") -> 1)
  )
)

val task = ProgrammingExercise.recreateTurtleShape(
  elementId = "stable-exercise-id",
  initProgram = initialProgram,
  desiredResult = targetDrawing,
  editorConfig = rules,
  instructionText = Some(taskText)
)
```

Write initial programs and sample solutions strongly typed, also in Python: annotate variables,
parameters and return types (`side: float = 200`, `def hexagon(side: float) -> None:`). Without
hints a variable's type comes from its first value, so converting `side = 200` followed by
`side = side * 0.95` to Java declares `int side` and casts each product back to `int`, which
changes the drawing.

The shape factory adds its independent `RecreateShapeGrader` and, when there is public
task text, the optional hint task. Additional checks go in `ProgrammingGraders`, rather
than subtype-specific test-suite or structure-test constructor fields:

```scala
val task = ProgrammingExercise(
  elementId = "list-swap",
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
rules.copy(newCommands = Set(BeCallableReference.turtle("penup")), newStructures = Set(ProgramStructure.Repeat))
```

## Allowed changes

`editorConfig.allowedChanges` ([`AllowedChanges`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/AllowedChanges.scala))
says which parts of the starting program students may change: `WhitelistedMethods` (only these functions; all others,
`main` included, are locked), `BlacklistedMethods` (all but these) or `NonModuleMethods` (the program's own code; what its
dependencies define is locked). New functions are always allowed. Functions are `BeCallableReference`s, as for command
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

Every exercise adds the same required permission check and any configured usage limits, checked on the shared program
tree, not by text filters or editors. `ProgrammingPermissionsGrader` checks the parsed program, uncalled function bodies
included: typing a forbidden element is allowed, disallowed code stays saved and fails the grade, an unsupported or
unreadable program cannot pass, and no editor deletes or rewrites code to enforce the rules. Editors only offer what
is allowed (Snap's palette: [exercise palette](snap-editor.md#exercise-palette)). Hints use the task and usage checks
as evidence, not permission diagnostics.

Static checks (`ProgramStructureGrader`, command limits in code) judge only code that can run (`BeProgram.usedCode`):
unused code, such as Snap scripts without a startup hat, neither satisfies nor violates them.

`maxCommandUsage` has independent maps keyed by resolved callables (`BeCallableReference`, also of user-defined
functions through `BeCallableReference.of`):

```scala
val forward = BeCallableReference.turtle("forward")
val limits = MaxCommandUsage(occurrencesInCode = Map(forward -> 1), callsDuringExecution = Map(forward -> 4))
```

This permits one authored forward call reused up to four times. Missing entries are unlimited; zero forbids usage and
negative maxima are invalid. Static counts include uncalled function bodies and both branches without running the program; runtime
counts come from the bounded `BeProgramInterpreter` (nested and recursive calls included) and need a completed run, else
the grade is an error. Each limit is its own required grader: turtle limits keep the deployed `TurtleCommandUsageGrader`
identities, others use `CommandUsageGrader`. Control structures are checked by permission and structure graders, not
usage counts.

## Turtle assessment

[`TurtleGradingLogic`](../../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/programmingExerciseTurtle/TurtleGradingLogic.scala)
(core) holds the limits (comparable command types, tracing and comparison work, display range), the coverage tolerance
and the verdict: `checked` accepts a drawing or names its `TurtleDrawingProblem`, `assess` compares within the limits,
and `gradingStatus` is the verdict every grader, hint and preview uses (a drawing beyond the limits is incorrect).
Problems are `Message-TurtleDrawing*` language-map entries ([messages](messages.md#translations)). The client's
`TurtleDrawingScenes` only builds the boards' scenes from core's results.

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
the side panel the data view, the comparison and the step replay. An exercise can list its own, such as the console of
its run (`ProgrammingExecutionPanel`, as in Eva's output tab).
Resource exploration loads the XML asynchronously and opens the complete project in a
read-only in-page view, with a turtle-output panel and the original XML download.
Language switches show complete source, including helper functions and detached scripts.
The loaded project is never written into an answer history; exploration has no grader.
`ProgrammingExercise.exploreProject(id, path)` selects this configuration, and
`editorConfig.readOnly` also supports a directly supplied initial program.

The overview line of an editable exercise (`ProgrammingExerciseLine`) starts with the program card: the whole program
(as class mode shows it), which opens the editor when clicked, above one bar with the project's download per language
and its upload at the left and Edit, hint and check at the right; hint and check turn into their result, whose details
show on hover and open in the editor on a click (`FeedbackPanels.barControls`), so the line has no feedback panel of its
own. The exercise's previews follow. Framed content in an overview line is at most `--preview-max-height` (`max(160px, 30vh)`) high; a program fades out, other content scrolls, and the [content frame](../lookandfeel/content-frame.md) shows it whole. `editorConfig.projectUpload` and
`projectDownload` (both on by default) let a teacher ban uploading or downloading, in that bar and in Eva's footer.
A download that would change the program carries a warning sign and lists the changes on hover, like Eva's language tabs.

Several tasks can share one exercise's program as [stages](programming-exercise-stages.md), each with its own text and
the tests it checks.

Reading a program rather than writing one is a separate interaction: [find the statement that draws a line](find-line-exercise.md).

## Saved format

All programming exercises save in the deployed `TurtleRecreateShapeInteractionFormat`; its name, state codecs and grader
references stay as the GdP deployment wrote them, as do the Monks exercise IDs and `_history` keys
([deployed GdP data](state-and-serialization.md#data-written-by-the-deployed_for_gdp_do_not_change-version)).
`SessionFileJourneySpec` restores, edits and saves text, Snap and deployed-format histories of all six Monks programming
exercises, keeping answers and feedback.
