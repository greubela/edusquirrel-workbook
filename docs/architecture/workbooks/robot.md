# Robot workbook

A robot walks a grid world, stacks bricks and sets marks; a task gives start worlds and their targets, and a program
solves it when it turns every start world into its target. Looks and texts: [robot workbook](../../lookandfeel/workbooks/robot.md).

## Rules

- **Sources and licence.** The tasks are the built-in quests of Robot Karol Online (`lib/data/quests`, MIT, ©
  Entkenntnis), stored as their JSON worlds in `RobotQuests` with the copyright notice; the workbook credits them. The
  community gallery is not used (uploaded by teachers, not clearly under MIT). No images are taken over: the world is
  drawn as SVG. The workbook does not carry the name "Robot Karol".
- **A fourth module.** The robot is a `BeModule` like the Arduino library (`BeModules.Robot`): one operation table
  (`RobotFunctionality.operations`) from which the library class `Robot`, the intrinsic `BeIntrinsic.Robot`, the
  dependency `KnownDependencies.robot`, the recorded command `ModuleCommand.Robot` and the Snap blocks follow. The
  world's rules (walls, cubes, climbing at most one brick, bricks ahead, marks below) live in `RobotWorld.apply`
  and `RobotWorld.answer`; only the library's files repeat them (see Download).
- **Both engines, one rule.** The interpreter applies each call to the run's world (`BeProgramInterpreter.robotCall`).
  In Pyodide the recording stub (`ExecutionRecording`) calls the same rules through the JavaScript module `_eva_robot`
  the worker registers (`RobotBridge`): Python keeps the world as its JSON text and passes it with each call, so the
  bridge holds no state.
- **The start world is an input.** `ModuleInputs` holds a typed input per module (`ModuleInput.Pins` for the Arduino
  library's reads, `ModuleInput.World` for the start world). A program that calls the robot without a world is
  unrunnable (`ModuleInputs.missing`), and the run reports that instead of an error. A task's inputs for the learner's
  own runs (`ProgrammingExercise.inputs`) hold its first start world.
- **Grading.** `RecreateWorldGrader(testId, start, target)` runs the answer in `start`; the target is a written world
  (`WorldTarget.Fixed`) or what a sample solution leaves (`WorldTarget.SampleSolution`). Worlds compare as Robot Karol
  compares them (`RobotWorld.sameAs`): bricks, marks and cubes, not the robot. A task with several worlds has one
  grader per world (`ProgrammingExercise.recreateRobotWorld`).
- **Previews.** `ContentView.World(source)` shows a start or target world (`WorldSource`), `ContentView.Steps` with a
  `StepSource.World(program, start)` how a program changes a start world, command by command, and
  `ContentView.Comparison(program, elementId, testId)`, the comparison shape tasks use too, the world a world test's
  run leaves against its target in one picture (`RobotWorldScene.compared`: what is missing or too much, as
  `RobotWorld.sameAs` compares). A task's line shows the comparison with its first world, as a shape task's line shows
  its drawing against its target; each world's test shows its comparison and its steps from the start. A programming
  exercise derives its views from its graders (`previewsFromGraders`, `testViews`); one with a start world but no
  world test shows the steps from the world of its own runs (`WorldSource.RunStart`), opened at the world left.
- **Drawing.** Core computes the isometric scene (`RobotWorldScene`: polygons in drawing order, each a part and face);
  the client draws it as SVG (`RobotWorldPicture`, a comparison with its legend in `CompareWorldPreview`) and colours
  it through CSS (`workbook-interactions.css`, `.robot-world__*`, with the `--color-robot-*` tokens of `colors.css`; a
  comparison's `.robot-world--*` in the turtle's comparison colours). Steps and comparisons frame it with
  `.step-panel__frame`.
- **Download.** Outside the workbook the robot works like the turtle: the first command opens a window with the start
  world, every command changes it, and a refused command ends the program with the workbook's message. For the start world and after
  each command that changes the world the program waits 0.3 seconds (`PAUSE`, `_pause`), so that the robot's way shows; questions do not
  wait. Without a screen, or once the window is closed, the program runs on without window and pauses. The library's file
  `Robot` (in Python `robot`) repeats the rules of `RobotWorld` in a private class, beside one for the window, because a
  downloaded program runs without the workbook; `RobotLibraryFilesSpec` compares both languages with them in every
  quest's world. They repeat the drawing of `RobotWorldScene` for the same reason, which no test compares. The window has the workbook's colours (`--color-robot-*`). The start world is text at the top of the
  class `Robot`: an empty world, in a download the exercise's `inputs` (`RobotStartWorld`). A world copied from Robot Karol
  Online or from a `.kdw` file of the desktop program can take its place.
- **Languages and names.** Snap, Python and Java; Robot Karol's own language is not supported. Python and Java call
  static methods of `Robot` named like turtle commands: English canonical names (`Robot.turn_left()`,
  `Robot.turnLeft()`), German as the second spelling of their `BeEntityName` (`Robot.links_drehen()`). Snap has one
  injected block per operation (`robotTurnLeft`; queries are predicates), read and written through the shared operations
  (`RobotIntrinsics`), labelled in German through Snap's dictionary (`ExtraBlockSpec.translations`).
- **Robot Karol's world format.** A world reads and writes exactly Robot Karol's JSON world (`dimX`, `dimY`, `height`,
  `karol`, compressed `bricks`, `marks`, `blocks`), so tasks are imported and exported without a second format.
- **Workbook.** `CreateRobotWorkbook`, a catalogue entry, one section per chapter (sequences, counting
  loops, conditional loops), one exercise per quest. `RobotWorkbookSpec` solves every quest in all its worlds.

## Open points

- Commands with a count (`Schritt(3)`, `IstZiegel(2)`) and Robot Karol's negated conditions (`NichtIstWand`) are not
  supported: programs repeat and negate with the language's own means.
- In Eva, the learner's own run shows only its calls in the console: the world it leaves shows in the workbook line and
  in the tests.
- The community gallery, after asking its authors.
- `Robot` is a library class name, like `Turtle`: a Java program's own top-level class `Robot` is the
  program's own, unless it comes in a file of that name with an imported project (`LibraryFilesUsed.ofModule`).
