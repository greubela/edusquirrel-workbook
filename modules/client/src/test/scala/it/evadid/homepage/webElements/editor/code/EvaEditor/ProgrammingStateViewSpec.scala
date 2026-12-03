package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

class ProgrammingStateViewSpec extends FunSuite {
  private def pythonText(answer: Var[ProgrammingState]) = ProgrammingStateView(answer, inactive = "") {
    case value: ProgrammingStateInternalRepresentation if value.associatedLanguage == Python => value.toString
  }((_, text) => ProgrammingState.fromRaw(text, Python))

  test("an active view reads and writes the answer in its representation") {
    val answer = Var[ProgrammingState](ProgrammingState.fromRaw("print(1)", Python))
    val text = pythonText(answer)
    assertEquals(text.now(), "print(1)")
    text.set("print(2)")
    assertEquals(answer.now(), ProgrammingState.fromRaw("print(2)", Python): ProgrammingState)
  }

  test("after a switch to another language the outgoing view cannot overwrite the converted answer") {
    val answer = Var[ProgrammingState](ProgrammingState.fromRaw("print(1)", Python))
    val text = pythonText(answer)
    val converted = ProgrammingState.fromRaw("class Main {}", Java)
    answer.set(converted)
    assertEquals(text.now(), "", "the inactive placeholder")
    text.set("")
    assertEquals(answer.now(), converted: ProgrammingState)
  }
}
