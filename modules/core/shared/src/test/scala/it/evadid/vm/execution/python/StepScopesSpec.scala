package it.evadid.vm.execution.python

import it.evadid.vm.execution.{ProgramLine, ProgramRunRecord, ProgramRecording, ProgramRunRequest}
import it.evadid.vm.execution.python.StepScopes.{Row, View}
import munit.FunSuite

class StepScopesSpec extends FunSuite {
  private def at(line: Int) = ProgramLine("main.py", line)

  private def variable(name: String, value: String, parameter: Boolean = false, items: Vector[StepVariable] = Vector.empty) =
    StepVariable(name, value, parameter, items)

  private val sizes = variable("sizes", "[25, 50]", parameter = true, items = Vector(variable("[0]", "25"), variable("[1]", "50")))
  private val module = StepFrame(None, at(17), Vector(variable("anzahl", "4")))
  private val main = StepFrame(Some("main"), at(15), Vector(sizes.copy(parameter = false)))
  private val four = StepFrame(Some("four_squares"), at(10), Vector(sizes, variable("size", "50")))

  private def square(turn: String) = StepFrame(Some("square"), at(5), Vector(variable("length", "50", parameter = true), variable("_", turn)))

  /** Lines 5 and 6 of square(50), in its second and third turn. */
  private val run = ProgramRunRecord.Stepped(ProgramRunRequest(recording = ProgramRecording.Steps), steps = Vector(
    ProgramStep(at(5), Vector(module, main, four, square("1"))),
    ProgramStep(at(5), Vector(module, main, four, square("2")))))

  /** What a row shows: a call by title (the module as `module`), the hidden calls as their path. */
  private def shown(rows: Vector[Row]): Vector[String] = rows.map {
    case Row.Call(_, level, frame, open, _) => s"$level ${if open then "▾" else "▸"} ${StepScopes.title(frame).getOrElse("module")}"
    case Row.Calls(level, calls, shownCalls) => s"$level ${if shownCalls then "hide" else "show"} ${StepScopes.path(calls)}"
    case Row.Variable(_, level, found, changed, _) => s"$level ${found.name}=${found.value}${if changed then " *" else ""}"
    case Row.Empty(level) => s"$level -"
  }

  test("the module on top, the calls between it and the running call hidden until shown, then closed, indented under their callers") {
    assertEquals(shown(StepScopes.rows(run, 1, View())), Vector(
      "0 ▾ module", "1 anzahl=4",
      "1 show main() › four_squares([25, 50])",
      "1 ▾ square(50)", "2 length=50", "2 _=2 *"), "the running call open; a value other than at the step before changed")
    val shownCalls = View().toggleCalls.toggleCall(2).toggleVariable(Vector("2", "sizes"))
    assertEquals(shown(StepScopes.rows(run, 1, shownCalls)), Vector(
      "0 ▾ module", "1 anzahl=4",
      "1 hide main() › four_squares([25, 50])",
      "1 ▸ main()",
      "2 ▾ four_squares([25, 50])", "3 sizes=[25, 50]", "4 [0]=25", "4 [1]=50", "3 size=50",
      "3 ▾ square(50)", "4 length=50", "4 _=2 *"), "shown calls closed unless opened; an unfolded variable's items below it")
    assertEquals(shown(StepScopes.rows(run, 0, View())).last, "2 _=1", "nothing changed at the first step")
    assertEquals(StepScopes.summary(four), "sizes=[25, 50], size=50")
  }

}
