package it.evadid.vm.execution.robot

import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.util.io.JsonText
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.project.{ProgrammingProjectFormat, SourceKind}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.execution.{ExecutionOutcome, ModuleInputs, ProgramLogEntry, ProgramRun, ProgramRunRequest, RunnableProgram}
import it.evadid.vm.modules.{ModuleCommand, RobotCommand, RobotFunctionality}
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import munit.FunSuite

class RobotLibrarySpec extends FunSuite {
  /** A world as Robot Karol saves it: 3 × 4 fields, a cube at (2, 1), a brick at (1, 0), the robot looking south. */
  private val karolJson =
    """{"dimX":3,"dimY":4,"height":6,"karol":{"x":0,"y":0,"dir":"south"},
      |"bricks":{"offsetX":1,"offsetY":0,"dimX":1,"dimY":1,"data":[[1]]},
      |"marks":{"offsetX":-1,"offsetY":-1,"dimX":0,"dimY":0,"data":[]},
      |"blocks":{"offsetX":2,"offsetY":1,"dimX":1,"dimY":1,"data":[[true]]}}""".stripMargin

  private val start = JsonText.read[RobotWorld](karolJson)

  private val program =
    """from robot import Robot
      |def zur_wand() -> None:
      |    while not Robot.is_wall():
      |        Robot.move()
      |
      |
      |zur_wand()
      |Robot.turn_left()
      |for i in range(2):
      |    Robot.put_brick()
      |Robot.marke_setzen()
      |if Robot.ist_marke() and Robot.is_east():
      |    Robot.links_drehen()
      |""".stripMargin

  private val state = ProgrammingState.fromRaw(program, Python, Set(KnownDependencies.robot))

  private def robotCommands(run: it.evadid.vm.execution.ProgramRunRecord) =
    run.log.entries.map(_.entry).collect { case ProgramLogEntry.Module(ModuleCommand.Robot(command), _) => command }

  private def text(state: ProgrammingState) = state.asInstanceOf[ProgrammingStateTextBased].modules.head.text

  test("a world reads and writes Robot Karol's JSON world, its grids compressed to the rectangle around their content") {
    assertEquals((start.width, start.depth, start.robot), (3, 4, RobotPosition(0, 0, Heading.South)))
    assertEquals(start.bricks(0)(1), 1)
    assert(start.cubes(1)(2))
    assertEquals(JsonText.parse(JsonText.write(start)), JsonText.parse(karolJson))
  }

  test("a run applies each call to its start world by the world's rules and records actions and queries in order") {
    val run = ProgramRun.of(state, ProgramRunRequest(inputs = ModuleInputs.none.withWorld(RobotFunctionality.moduleName, start)))
    assertEquals(run.outcome, ExecutionOutcome.Completed)
    val commands = robotCommands(run)
    assertEquals(commands.take(3), Vector(RobotCommand("is_wall", Some(false)), RobotCommand("move"), RobotCommand("is_wall", Some(false))))
    assertEquals(commands.takeRight(4), Vector(RobotCommand("set_mark"), RobotCommand("is_mark", Some(true)), RobotCommand("is_east", Some(true)),
      RobotCommand("turn_left")))
    val last = start.replay(commands).last
    assertEquals(last.robot, RobotPosition(0, 3, Heading.North))
    assertEquals(last.bricks(3)(1), 2)
    assert(last.marks(3)(0))
    assert(!last.sameAs(start))
  }

  test("an action the world refuses stops the run with the world's reason") {
    val blocked = start.copy(robot = RobotPosition(2, 0, Heading.South))
    val run = ProgramRun.of(state, ProgramRunRequest(inputs = ModuleInputs.none.withWorld(RobotFunctionality.moduleName, blocked)))
    // The cube at (2, 1) is a wall: the robot turns east at once and lays bricks outside the grid.
    assertEquals(run.outcome, ExecutionOutcome.Failed(RobotWorld.noPlaceForBrick))
    assertEquals(ProgramRun.of(state, ProgramRunRequest()).outcome, ExecutionOutcome.Unrunnable(MessageText.Untranslated(RobotWorld.noWorld)))
  }

  test("Java and Python call the library through the class Robot, Snap through its blocks, and read back as the same program") {
    val java = ProgrammingStateConverter.convertToLanguage(state, Java).orThrow
    assert(text(java).contains("while (!Robot.isWall()) {"), text(java))
    assert(text(java).contains("Robot.setMark();"), text(java))
    val snap = ProgrammingStateConverter.convertToLanguage(java, SnapLanguage).orThrow
    val python = ProgrammingStateConverter.convertToLanguage(snap, Python).orThrow
    assert(text(python).contains("Robot.put_brick()"), text(python))
    assertEquals(robotCommands(ProgramRun.of(python, ProgramRunRequest(inputs = ModuleInputs.none.withWorld(RobotFunctionality.moduleName, start)))),
      robotCommands(ProgramRun.of(state, ProgramRunRequest(inputs = ModuleInputs.none.withWorld(RobotFunctionality.moduleName, start)))))
  }

  test("the bridge answers Pyodide's stubs with the world's rules: the next world, a query's answer or the reason") {
    val moved = JsonText.parse(RobotBridge(karolJson, "move"))
    assertEquals(JsonText.read[RobotWorld](moved("world").str).robot, RobotPosition(0, 1, Heading.South))
    assertEquals(JsonText.parse(RobotBridge(karolJson, "is_brick"))("answered"), ujson.False)
    assertEquals(JsonText.parse(RobotBridge(karolJson, "turn_left")).obj.get("answered"), None)
    val blocked = JsonText.write(start.copy(robot = RobotPosition(0, 0, Heading.North)))
    assertEquals(JsonText.parse(RobotBridge(blocked, "move"))("error").str, RobotWorld.wall)
  }

  test("a Python text never holds the library's class, as it holds no turtle: the download adds it once, reading takes it out") {
    val typed = state.asInstanceOf[ProgrammingStateTextBased]
    val normalized = ProgrammingStateConverter.normalization(typed).get.state
    val converted = ProgrammingStateConverter.convertToLanguage(ProgrammingStateConverter.convertToLanguage(state, Java).orThrow, Python).orThrow
    val sketch = ProgrammingState.fromRaw("from arduino import Arduino\nArduino.delay(300)\n", Python, Set(KnownDependencies.arduino)).asInstanceOf[ProgrammingStateTextBased]
    assert(!text(ProgrammingStateConverter.normalization(sketch).get.state).contains("class Arduino"))

    def downloaded(state: ProgrammingState) =
      ProgrammingStateConverter.toRaw(state, ProgrammingProjectFormat.source(SourceKind.PythonModule)).orThrow.modules.head.text

    def classes(text: String) = text.linesIterator.count(_ == "class Robot:")

    Seq(typed, normalized, converted).foreach { program =>
      assertEquals(classes(text(program)), 0, text(program))
      val file = downloaded(program)
      assertEquals(classes(file), 1, file)
      // The file read again is the program, its library known.
      val again = ProgrammingState.fromRaw(file, Python)
      assertEquals(text(again).trim, text(program).trim)
      assertEquals(again.availableDependencies, Set(KnownDependencies.robot))
      assertEquals(downloaded(again), file)
    }
    val sketchFile = downloaded(sketch)
    assert(sketchFile.contains("class Arduino:"), sketchFile)
    assertEquals(text(ProgrammingState.fromRaw(sketchFile, Python)).trim, "Arduino.delay(300)")
    val importing = ProgrammingState.fromRaw("from __future__ import annotations\nimport time\n\nArduino.delay(300)\ntime.sleep(1)\n", Python, Set(KnownDependencies.arduino))
    val importingFile = downloaded(importing)
    assert(importingFile.startsWith("from __future__ import annotations\nimport time\n\n\n") && importingFile.contains("class Arduino:"), importingFile)
    assertEquals(text(ProgrammingState.fromRaw(importingFile, Python)), text(importing))
    // The class follows a docstring and imports of several lines.
    Seq("from math import (\n    floor,\n    sqrt\n)", "from math import floor, \\\n    sqrt", "\"\"\"Eine\nSkizze\"\"\"\nfrom __future__ import annotations").foreach { start =>
      val file = downloaded(ProgrammingState.fromRaw(s"from arduino import Arduino\n$start\n\nArduino.delay(300)\n", Python, Set(KnownDependencies.arduino)))
      assert(file.startsWith(s"$start\n\n\nimport time\n\n\nclass Arduino:"), file)
    }
    // A class with a method of the student's own is theirs, not the library's.
    val edited = "from robot import Robot\n\n    @staticmethod\n    def dance():\n        Robot.move()\n"
    val library = KnownDependencies.robot.delivered(Python).head.text
    Seq("", "# mein Tanz").foreach(comment =>
      assert(text(ProgrammingState.fromRaw(s"from robot import Robot\n$library\n$comment$edited\nRobot.dance()\n", Python)).contains("class Robot:"), comment))
  }
}
