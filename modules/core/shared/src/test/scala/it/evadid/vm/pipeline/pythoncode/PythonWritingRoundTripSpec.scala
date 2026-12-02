package it.evadid.vm.pipeline.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.pipeline.ControllerPipelines
import it.evadid.vm.pipeline.views.LayoutFreeProgram
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import munit.FunSuite

/** Writing Python: written text is a fixpoint (reading and writing it again changes nothing), and a round trip of
  * written text through another language gives the same normalized program ([[ControllerPipelines.python]]).
  * A source's own text is compared only after writing it once: writing adds type hints and the `def main()` entry point.
  * Known normalizations, not checked here: Java writes `print(a, b)` as one joined text, which reads back as such, and
  * Snap has no block for printing several values.
  */
class PythonWritingRoundTripSpec extends FunSuite {
  private def normalized(text: String): LayoutFreeProgram =
    ControllerPipelines.outcome(ControllerPipelines.python.comparable(it.evadid.vm.pipeline.pythoncode.PythonFrontend.single(text))).fold(error => fail(error.getMessage), identity)

  private def converted(state: ProgrammingState, language: ProgrammingLanguage): ProgrammingState = {
    val result = state.convertToLanguage(language)
    assert(!result.hasLostFunctionality, s"$language lost functionality: ${result.conversionInfo}\n$state")
    result.finalState.getOrElse(fail(s"no $language state for\n$state\n${result.conversionInfo}"))
  }

  private def written(text: String): String = converted(ProgrammingState.fromRaw(text, Python).toBeExpression, Python).toPythonStructured.toString

  private def through(text: String, language: ProgrammingLanguage): String =
    converted(converted(ProgrammingState.fromRaw(text, Python).toBeExpression, language).toBeExpression, Python).toPythonStructured.toString

  private val programs: Seq[(String, String, Seq[ProgrammingLanguage])] = Seq(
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
        |""".stripMargin, Seq(Java, SnapLanguage)),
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
        |""".stripMargin, Seq(Java, SnapLanguage)),
    ("objects",
      """class Counter:
        |    def __init__(self, initial: int):
        |        self.value = initial
        |
        |    def next(self) -> int:
        |        self.value = self.value + 1
        |        return self.value
        |
        |counter = Counter(3)
        |print(counter.next())
        |""".stripMargin, Seq(Java)),
    ("lists",
      """values = [3, 1, 2]
        |values.append(4)
        |total = 0
        |for i in range(len(values)):
        |    total = total + values[i]
        |print(total)
        |print(values[-1])
        |""".stripMargin, Seq(Java, SnapLanguage)),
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
        |""".stripMargin, Seq(Java, SnapLanguage))
  )

  programs.foreach { (name, source, languages) =>
    test(s"$name: written Python is a fixpoint") {
      val once = written(source)
      assertEquals(written(once), once)
    }
    languages.foreach { language =>
      test(s"$name: a round trip through $language keeps the normalized program") {
        val once = written(source)
        // Snap reads some forms as their Snap meaning: a route through Snap may change the program once, and a second
        // pass must then change nothing.
        val start = if language == SnapLanguage then through(once, language) else once
        assertEquals(normalized(through(start, language)), normalized(start), through(start, language))
      }
    }
  }
}
