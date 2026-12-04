package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.core.datastructures.language.AppLanguage.{Python, ProgrammingLanguage, SnapLanguage}
import it.evadid.vm.conversion.Pipelines
import it.evadid.vm.conversion.views.LayoutFreeProgram
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

/** Writing Python through Snap: after one route through Snap, a further round trip of the written text gives the same
  * normalized program ([[Pipelines.python]]). A source's own text is compared only after writing it once: writing adds
  * type hints and the `def main()` entry point. Snap has no block for printing several values. Fixpoints and the route
  * through Java are checked for the corpus ([[it.evadid.vm.conversion.roundtrip.CorpusRoundTripSpec]]).
  */
class PythonWritingRoundTripSpec extends FunSuite {
  private def normalized(text: String): LayoutFreeProgram =
    Pipelines.python.comparable(it.evadid.vm.conversion.pythoncode.PythonFrontend.single(text)).toEither.fold(error => fail(error.getMessage), identity)

  private def converted(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState = {
    val result = ProgrammingStateConverter.convertToLanguage(state, language)
    assert(!result.losesFunctionality, s"$language lost functionality: ${result.messages}\n$state")
    result.toOption.getOrElse(fail(s"no $language state for\n$state\n${result.messages}"))
  }

  private def written(text: String): String = converted(ProgrammingState.fromRaw(text, Python, KnownDependencies.libraries).toBeExpression, Python).toPythonState.toString

  private def through(text: String, language: ProgrammingLanguage): String =
    converted(converted(ProgrammingState.fromRaw(text, Python, KnownDependencies.libraries).toBeExpression, language).toBeExpression, Python).toPythonState.toString

  private val programs: Seq[(String, String)] = Seq(
    ("module variables and functions",
      """total = 0
        |
        |def add(amount: int):
        |    global total
        |    total = total + amount
        |
        |for i in range(1, 6):
        |    add(i)
        |count = 0
        |while count < 3:
        |    count += 1
        |print(total + count)
        |""".stripMargin),
    ("text, conditions and division",
      """name = "Ada"
        |a = 7
        |b = 2
        |if name == "Ada":
        |    print("hello " + name)
        |elif a > b:
        |    print(a / b)
        |else:
        |    print(a % b)
        |""".stripMargin),
    ("lists",
      """values = [3, 1, 2]
        |values.append(4)
        |total = 0
        |for i in range(len(values)):
        |    total = total + values[i]
        |print(total)
        |print(values[-1])
        |""".stripMargin),
    ("turtle",
      """import turtle
        |
        |def square(size: int):
        |    for _ in range(4):
        |        turtle.forward(size)
        |        turtle.right(90)
        |
        |turtle.penup()
        |square(50)
        |""".stripMargin)
  )

  programs.foreach { (name, source) =>
    test(s"$name: a round trip through Snap keeps the normalized program") {
      // Snap reads some forms as their Snap meaning: a route through Snap may change the program once, and a second
      // pass must then change nothing.
      val start = through(written(source), SnapLanguage)
      assertEquals(normalized(through(start, SnapLanguage)), normalized(start), through(start, SnapLanguage))
    }
  }
}
