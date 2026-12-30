# Robot workbook: a robot in a brick world

Status: **design**. Decisions E1 to E9 are made; open points are listed at the end.

Goal: tasks in the style of Robot Karol Online ([karol.arrrg.de](https://karol.arrrg.de/), MIT,
[repository](https://github.com/Entkenntnis/robot-karol-online)) become programming exercises of an experimental
workbook. A robot walks a grid world, stacks bricks and sets marks; a task gives start worlds and target worlds, and a
program solves it when it turns every start world into its target.

## Decisions

- **Sources and licence.** Only the tasks built into Robot Karol Online (`lib/data/quests`, MIT) are taken over, with
  their copyright notice next to the imported data and a credit in the workbook. The community gallery (uploaded by
  teachers, not clearly under MIT) is not used without the author's permission. No images are taken over (backgrounds
  are Freepik's, the sprites' origin is unclear): the world is drawn as SVG. The workbook does not carry the name
  "Robot Karol".
- **E1 A fourth module.** The robot is a `BeModule` like the Arduino library: one operation table
  (`RobotFunctionality.operations`) from which the library class, the intrinsic `BeIntrinsic.Robot`, the dependency
  `KnownDependencies.robot`, the recorded command `ModuleCommand.Robot` and the Snap blocks follow. The world's rules
  (walls, cubes, climbing at most one brick, bricks and marks) live once, in `RobotWorld.apply`.
- **E2 Both engines, one rule.** The interpreter applies each call to the run's world. In Pyodide the recording stub
  calls the same `RobotWorld.apply` through a JavaScript module the worker registers: Python keeps the world as its JSON
  text and passes it with each call, so the bridge is a pure function and holds no state.
- **E3 Typed module inputs.** `ModuleInputs` holds a typed input per module (`ModuleInput.Pins` for the Arduino
  library's reads, `ModuleInput.World` for the robot's start world) instead of number lists only.
- **E4 Grading.** `RecreateWorldGrader(testId, start, target)`, like `RecreateShapeGrader`: the target is a world
  (`WorldTarget.Fixed`) or what a sample solution leaves (`WorldTarget.SampleSolution`). Worlds compare as Robot Karol
  compares them: bricks, marks and cubes, not the robot's position. A task with several worlds has one grader per world.
- **E5 Previews.** Two content views: `World(source)` shows a world (start, target, or what a program leaves) and
  `WorldSteps(program, testId)` replays a run command by command, ending with the comparison against the target.
  Programming exercises derive them from their world graders.
- **E6 Looks.** An isometric SVG: bricks as stacked cubes, marks as coloured tiles, cubes, the robot as a simple shape,
  coloured only through CSS variables. Core computes the scene (`RobotWorldScene`), the client only draws it.
- **E7 Languages and names.** Snap, Python and Java; Robot Karol's own language is not supported. Operations are named
  as the turtle's are: English canonical names (`robot.move()`, `Robot.turnLeft()`), German as the second spelling of
  their `BeEntityName` (`robot.schritt()`).
- **E8 Karol's world format.** A world reads and writes exactly Robot Karol's JSON world (`dimX`, `dimY`, `height`,
  `karol`, compressed `bricks`, `marks`, `blocks`), so tasks are imported and exported without a second format.
- **E9 Workbook.** `CreateRobotWorkbook`, an experimental catalogue entry, one section per chapter.

## Open points

- Commands with a count (`Schritt(3)`, `IstZiegel(2)`) and Robot Karol's negated conditions (`NichtIstWand`) are not
  supported: programs repeat and negate with the language's own means.
- The community gallery, after asking the author.
