package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.io.TestFiles
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.execution.ProgramRun
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.interactions.programming.programmingExerciseRobot.WorldTarget
import munit.FunSuite

/** The imported quests read as worlds the robot's rules can solve: a solution of each turns every start world into its
  * target, so the import (Robot Karol's JSON) and the rules (climbing, bricks, marks, sensors) agree with Robot Karol's.
  */
class RobotWorkbookSpec extends FunSuite {
  private lazy val workbook = CreateRobotWorkbook().createWorkbook

  private lazy val exercises: Map[String, ProgrammingExercise] =
    workbook.allChildrenFullSubtree.collect { case exercise: ProgrammingExercise => exercise.elementId.text -> exercise }.toMap

  private def usedKeys(value: Any): List[String] = value match {
    case id: LanguageMapContentId => if id.languageMapId == CreateRobotWorkbook.group.toLowerCase then List(id.entryKey) else Nil
    case values: IterableOnce[?] => values.iterator.toList.flatMap(usedKeys)
    case product: Product => product.productIterator.toList.flatMap(usedKeys)
    case _ => Nil
  }

  test("every language-map entry the workbook names exists in German and English") {
    Seq("de", "en").foreach { language =>
      val keys = ujson.read(TestFiles.read(s"resources/languageMaps/eva/${CreateRobotWorkbook.group}/map-$language.json")).obj.keySet.map(_.toLowerCase)
      assertEquals(usedKeys(workbook).distinct.filterNot(keys), Nil, language)
    }
  }

  private val prelude =
    """def turn_around() -> None:
      |    Robot.turn_left()
      |    Robot.turn_left()
      |
      |
      |def put(count: int) -> None:
      |    for i in range(count):
      |        Robot.put_brick()
      |
      |
      |def walk(count: int) -> None:
      |    for i in range(count):
      |        Robot.move()
      |
      |
      |""".stripMargin

  /** A solution of each quest, by quest ID. */
  private val solutions: Map[Int, String] = Map(
    1 -> "walk(2)\nput(1)",
    47 -> "walk(2)\nRobot.turn_left()\nwalk(1)\nput(1)",
    48 -> "Robot.pick_up_brick()\nwalk(2)\nRobot.pick_up_brick()",
    39 -> "Robot.turn_right()\nRobot.pick_up_brick()\nRobot.turn_left()\nwalk(3)\nput(1)",
    49 -> "walk(1)\nRobot.turn_right()\nwalk(1)\nRobot.set_mark()",
    41 -> "Robot.remove_mark()\nwalk(2)\nRobot.remove_mark()\nwalk(1)\nRobot.turn_right()\nwalk(2)\nRobot.remove_mark()",
    6 -> "put(1)\nwalk(1)\nput(2)\nwalk(1)\nput(3)",
    44 -> "put(1)\nwalk(1)\nput(1)\nwalk(1)\nput(1)",
    43 -> "for k in range(3):\n    walk(1)\n    Robot.set_mark()",
    2 -> "for k in range(3):\n    walk(2)\n    Robot.set_mark()",
    40 -> ("walk(3)\nput(1)\nRobot.turn_left()\nwalk(4)\nRobot.turn_right()\nput(1)\nturn_around()\nwalk(2)\nput(1)\n" +
      "Robot.turn_left()\nwalk(4)\nRobot.turn_right()\nput(1)"),
    31 -> "for k in range(8):\n    put(1)\n    walk(2)\n    Robot.set_mark()",
    22 -> "walk(3)\nRobot.turn_left()\nwalk(3)\nRobot.turn_left()\nwalk(3)\nRobot.set_mark()",
    42 -> "for k in range(4):\n    put(1)\n    Robot.turn_left()",
    7 -> ("Robot.turn_left()\nwalk(1)\nRobot.turn_right()\nput(1)\nRobot.turn_left()\nwalk(1)\nRobot.turn_right()\nput(1)\n" +
      "Robot.turn_left()\nwalk(2)\nRobot.turn_right()\nfor k in range(5):\n    walk(1)\n    Robot.turn_right()\n    put(1)\n    Robot.turn_left()"),
    23 -> "for k in range(4):\n    for j in range(4):\n        Robot.set_mark()\n        walk(1)\n    Robot.turn_left()",
    10 -> ("walk(1)\nturn_around()\nput(2)\nRobot.turn_right()\nwalk(4)\nRobot.turn_left()\nput(2)\nturn_around()\nwalk(2)\nput(2)\n" +
      "Robot.turn_right()\nwalk(4)\nRobot.turn_left()\nput(2)\nRobot.turn_left()\nwalk(1)\nheights = [1, 2, 1]\n" +
      "for side in range(4):\n    for k in range(3):\n        Robot.turn_right()\n        put(heights[k])\n        Robot.turn_left()\n" +
      "        if k < 2:\n            walk(1)\n    Robot.turn_left()"),
    9 -> ("walk(1)\nRobot.turn_left()\nwalk(1)\nfor side in range(4):\n    for height in [1, 2, 3, 2, 1]:\n        Robot.turn_left()\n" +
      "        put(height)\n        Robot.turn_right()\n        if not Robot.is_wall():\n            walk(1)\n    turn_around()\n    walk(1)\n" +
      "    Robot.turn_left()"),
    32 -> ("for stack in range(3):\n    for k in range(3):\n        Robot.pick_up_brick()\n    turn_around()\n    walk(2)\n    put(3)\n" +
      "    Robot.turn_left()\n    if not Robot.is_wall():\n        walk(1)\n        Robot.turn_left()\n        walk(2)"),
    29 -> "while Robot.is_brick():\n    Robot.pick_up_brick()",
    35 -> "while Robot.is_brick():\n    Robot.pick_up_brick()\n    walk(1)",
    36 -> "Robot.set_mark()\nwhile not Robot.is_wall():\n    walk(1)\n    Robot.set_mark()",
    25 -> "while not Robot.is_mark():\n    walk(1)\nRobot.remove_mark()",
    27 -> "while not Robot.is_wall():\n    walk(1)\nRobot.set_mark()",
    4 -> "while Robot.is_brick():\n    walk(1)\nRobot.set_mark()",
    24 -> "for side in range(4):\n    while not Robot.is_wall():\n        put(1)\n        walk(1)\n    Robot.turn_left()")

  /** The football pitch, row by row (1: a brick): each row laid from the row below, facing north, the last from above. */
  private val pitch: String = {
    val world = RobotQuests.chapters.flatMap(_.quests).find(_.id == 65).get.worlds.head._2
    val rows = world.bricks.map(_.mkString("[", ", ", "]")).mkString("[", ", ", "]")
    s"""rows = $rows
       |for y in range(len(rows) - 1):
       |    walk(1)
       |    Robot.turn_left()
       |    for x in range(len(rows[0])):
       |        Robot.turn_left()
       |        put(rows[y][x])
       |        Robot.turn_right()
       |        if x < len(rows[0]) - 1:
       |            walk(1)
       |    turn_around()
       |    walk(len(rows[0]) - 1)
       |    Robot.turn_left()
       |turn_around()
       |walk(1)
       |Robot.turn_right()
       |for x in range(len(rows[0])):
       |    Robot.turn_right()
       |    put(rows[len(rows) - 1][x])
       |    Robot.turn_left()
       |    if x < len(rows[0]) - 1:
       |        walk(1)
       |""".stripMargin
  }

  test("a solution of each quest turns every start world into its target") {
    val quests = RobotQuests.chapters.flatMap(_.quests)
    assertEquals(quests.size, 27)
    val failures = quests.flatMap { quest =>
      val code = prelude + (if quest.id == 65 then pitch else solutions(quest.id)) + "\n"
      val solution = ProgrammingState.fromRaw(code, Python, Set(KnownDependencies.robot))
      exercises(s"robot-q${quest.id}").worldGraders.zip(quest.worlds).flatMap { (grader, world) =>
        val run = ProgramRun.of(solution, grader.run)
        val (verdict, _) = grader.evaluate(run, world._2)
        Option.when(verdict != Verdict.Correct)(s"${grader.testId}: ${run.outcome}")
      }
    }
    assertEquals(failures, Nil)
  }
}
