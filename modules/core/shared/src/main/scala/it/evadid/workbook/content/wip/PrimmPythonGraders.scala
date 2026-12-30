package it.evadid.workbook.content.wip

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.grading.GradingImportance.REQUIRED_TEST
import it.evadid.workbook.interactions.programming.ProgrammingTestGrader
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.ProgrammingUnitTestGrader
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{ProgramStructureGrader, ProgramStructureRequirement, RecreateShapeGrader, ShapeTarget}

/** The checks of the PRIMM course's programming tasks, written by hand: the worksheets [[PrimmPythonCourse]] is generated
  * from have none. Keyed by the editor's element ID (`primm-<sheet>-t<task>-s<subtask>`); a task without an entry is
  * ungraded, as are tasks whose result is free (a "similar pattern", random dots) or needs input.
  *
  * A drawing task is checked against a sample solution, which also becomes the task's sample solution for the hints. The
  * comparison follows the start the worksheet's program uses (right turns, starting at the origin), which the editor
  * shows as the target.
  */
object PrimmPythonGraders {

  /** The tests of one task and the sample solution the hints may compare the answer with. */
  final case class PrimmChecks(tests: Seq[ProgrammingTestGrader], sampleSolution: Option[ProgrammingState] = None)

  /** The checks of the task whose editor has `elementId`, if it has any. */
  def forTask(elementId: String): Option[PrimmChecks] = checks.get(elementId)

  private def lm(key: String): LanguageMapContentId = LanguageMapContentId(s"${CreatePrimmPythonWorkbook.group}/$key")

  /** The drawing of `solution` as the task's shape, optionally with a required loop. */
  private def shape(id: String, solution: String, loop: Boolean = false): (String, PrimmChecks) = {
    val program = CreatePrimmPythonWorkbook.program(solution)
    val structure = Option.when(loop)(ProgramStructureGrader(ProgramStructureRequirement.UsesLoop, s"$id-loop", lm("checkLoop")))
    id -> PrimmChecks(RecreateShapeGrader(ShapeTarget.SampleSolution(program), REQUIRED_TEST, s"$id-shape") +: structure.toSeq, Some(program))
  }

  private def unitTest(id: String, name: String, code: String): ProgrammingUnitTestGrader =
    ProgrammingUnitTestGrader(s"$id-$name", code, publicDescription = Some(lm(s"check${name.capitalize}")))

  private def defines(id: String, function: String, parameters: String*): ProgramStructureGrader =
    ProgramStructureGrader(ProgramStructureRequirement.DefinesFunction(function, parameters), s"$id-defines-$function",
      lm(s"checkDefines${function.split('_').map(_.capitalize).mkString}"))

  /** A polygon of `colors.size` sides of `side` pixels, turning right, each side in its colour. */
  private def polygon(side: Int, colors: Seq[String]): String =
    "from turtle import *\n\n" + colors.map(color => s"pencolor(\"$color\")\nforward($side)\nright(${360 / colors.size})\n").mkString

  /** The U4's stops, from Innsbrucker Platz to Nollendorfplatz (listen, task 4). */
  private val u4 = List("Innsbrucker Platz", "Rathaus Schöneberg", "Bayerischer Platz", "Viktoria-Luise-Platz", "Nollendorfplatz")

  /** The program holds a list of strings equal to `stops`, whatever its name. */
  private def stopsTest(id: String, stops: Seq[String]): (String, PrimmChecks) = {
    val expected = stops.map(stop => "\"" + stop + "\"").mkString("[", ", ", "]")
    id -> PrimmChecks(List(unitTest(id, "stops", s"""assert any(value == $expected for value in list(globals().values()) if type(value) is list)""")))
  }

  private val renamed = u4.updated(1, "Rathaus Partyberg")

  private lazy val checks: Map[String, PrimmChecks] = Map(
    "primm-einstieg-t4-s3" -> PrimmChecks(List(unitTest("primm-einstieg-t4-s3", "swapped", "assert zahl1 == 5 and zahl2 == 10"))),
    shape("primm-turtleEinstieg-t4-s1", polygon(100, List("red", "green", "blue"))),
    shape("primm-turtleEinstieg-t4-s2", polygon(50, List("red", "orange", "yellow", "green", "blue", "violet"))),
    shape("primm-turtleEinstieg-t4-s4", polygon(75, List("red", "orange", "yellow", "green", "blue", "indigo", "violet", "pink"))),
    shape("primm-turtleFor-t3-s1", PrimmPythonCourse.sheets.find(_.stem == "turtleFor").fold("")(_.program.replace("range(10)", "range(2)"))),
    shape("primm-turtleFor-t4-s0", "from turtle import *\n\npencolor(\"blue\")\npensize(2)\nfor i in range(4):\n    forward(100)\n    right(90)\n",
      loop = true),
    shape("primm-turtleFor-t4-s1", "from turtle import *\n\npencolor(\"magenta\")\nfor laenge in range(10, 221, 10):\n    forward(laenge)\n    right(90)\n",
      loop = true),
    "primm-funktionen-t3-s1" -> PrimmChecks(List(unitTest("primm-funktionen-t3-s1", "negativeAmount",
      "assert berechne_preis(\"wasser\", -2) == 0\nassert berechne_preis(\"saft\", 2) == 3"))),
    "primm-funktionen-t3-s2" -> PrimmChecks(List(defines("primm-funktionen-t3-s2", "zeige_preis", "getraenk", "menge"))),
    "primm-funktionen-t4-s0" -> PrimmChecks(List(defines("primm-funktionen-t4-s0", "einzahlen", "betrag"),
      defines("primm-funktionen-t4-s0", "abheben", "betrag"), defines("primm-funktionen-t4-s0", "kontostand_anzeigen"))),
    "primm-funktionen-t4-s1" -> PrimmChecks(List(
      defines("primm-funktionen-t4-s1", "celsius_to_fahrenheit", "celsius"),
      defines("primm-funktionen-t4-s1", "fahrenheit_to_celsius", "fahrenheit"),
      defines("primm-funktionen-t4-s1", "km_to_m", "kilometer"), defines("primm-funktionen-t4-s1", "m_to_km", "meter"),
      unitTest("primm-funktionen-t4-s1", "conversions",
        """assert abs(celsius_to_fahrenheit(100) - 212) < 1e-9 and abs(celsius_to_fahrenheit(0) - 32) < 1e-9
          |assert abs(fahrenheit_to_celsius(212) - 100) < 1e-9
          |assert abs(km_to_m(2) - 2000) < 1e-9 and abs(m_to_km(1500) - 1.5) < 1e-9""".stripMargin))),
    stopsTest("primm-listen-t3-s0", u4),
    stopsTest("primm-listen-t3-s1", u4 :+ "Wittenbergplatz"),
    stopsTest("primm-listen-t3-s2", u4.filterNot(_ == "Viktoria-Luise-Platz") :+ "Wittenbergplatz"),
    stopsTest("primm-listen-t3-s3", u4.filterNot(_ == "Viktoria-Luise-Platz")),
    stopsTest("primm-listen-t3-s4", renamed.filterNot(_ == "Viktoria-Luise-Platz")),
    stopsTest("primm-listen-t3-s6", renamed))
}
