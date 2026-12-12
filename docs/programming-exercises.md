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

A structure check can require that a given function keeps the starting program's definition, e.g. that students
leave `main` unchanged; it compares parameters and body as `BeExpression`, so it holds in every language and calls
count by the called function's name:

```scala
ProgramStructureGrader(ProgramStructureRequirement.FunctionUnchanged("main", javaProgram), "main-unchanged",
  LanguageMapContentId("myWorkbook/mainUnchanged"))
```

Every exercise adds the same required permission check and any configured usage limits.
Hints retain the authored task checks and usage checks as evidence; palette-permission
diagnostics alone do not establish completion and are excluded from the hint criteria.
A palette offers permitted elements; typing a forbidden element is allowed and produces
a failed permission grade. These are checks on the shared program tree, not text filters
or editor-specific validators. See [Snap configuration and command limits](snap-editor.md).

Configuration does not reinterpret existing state. The primary constructor keeps the supplied
state exactly; convenience factories add the selected libraries to their initial state using
`updateDependencies`. Edits and conversions keep the state's dependencies even if its answer
violates the exercise's rules. Dependencies available to a program and permission to use them
in a particular task are separate concerns.

The renderer uses `ProgrammingExerciseLine` and a single central answer Var. Shape comparisons,
turtle replay and data views observe that answer. Expensive analysis runs through the existing
analysis/execution infrastructure. There are no separate Java or turtle exercise renderers.
Beside the program card, the workbook line shows the exercise's `previews` in order
([`ExercisePreview`](../modules/core/shared/src/main/scala/it/evadid/workbook/interactions/programming/ExercisePreview.scala)):
the turtle drawing (the default; against each recreate-shape grader's target, else alone) or the console of the
exercise's run (`ProgrammingExecutionPanel`, as in Eva's output tab).
Resource exploration loads the XML asynchronously and opens the complete project in a
read-only in-page view, with a turtle-output panel and the original XML download.
Language switches show complete source, including helper functions and detached scripts.
The loaded project is never written into an answer history; exploration has no grader.
`ProgrammingExercise.exploreProject(id, path)` selects this configuration, and
`editorConfig.readOnly` also supports a directly supplied initial program.

Reading a program rather than writing one is a separate interaction: [find the statement that draws a line](find-line-exercise.md).

All unified tasks use the deployed `TurtleRecreateShapeInteractionFormat` history contract.
Its literal name, state codecs and existing grader references remain unchanged. Monk exercise
IDs and their `_history` keys remain fixed. Current workbook definitions serialize only the
unified model; no legacy definition reader is added. The monk workbook is the deployed GdP
workbook. Its existing deployed-data importer
(`GdpDeployedData`) and historical format registrations remain intact. Session recovery restores
monk histories using the current workbook definition when an exported file embeds the former
exercise type. `SessionFileJourneySpec` covers that import and checks all six programming IDs:
restoring text, Snap and deployed-format histories, editing, then saving preserves submitted
answers and their feedback. No old element codec is registered.
