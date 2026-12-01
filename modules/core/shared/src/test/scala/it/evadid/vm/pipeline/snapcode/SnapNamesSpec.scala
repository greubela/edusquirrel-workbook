package it.evadid.vm.pipeline.snapcode

import it.evadid.core.datastructures.language.AppLanguage.{Python, SnapLanguage}
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateSnapScalaModel}
import munit.FunSuite

/** A name a Snap project spells beyond any naming style (`my var`) keeps its spelling when the program is written to
  * Snap again; other languages spell it in their naming style.
  */
class SnapNamesSpec extends FunSuite {
  private val python = ProgrammingState.fromRaw("my_var = 3\nprint(my_var)\n", Python)
  private val spaced = ProgrammingStateSnapScalaModel.of(python.toBeExpression).projectXml.replace("my_var", "my var")

  test("a Snap name with a space survives writing Snap again") {
    assert(spaced.contains("\"my var\""), spaced)
    val again = ProgrammingStateSnapScalaModel.of(ProgrammingState.fromRaw(spaced, SnapLanguage).toBeExpression).projectXml
    assert(again.contains("var=\"my var\""), again)
    assert(!again.contains("my_var"), again)
  }

  test("other languages write a Snap name in their naming style") {
    val read = ProgrammingState.fromRaw(spaced, SnapLanguage).toBeExpression
    assert(read.toPythonCode.contains("my_var: float = 3"), read.toPythonCode)
    assert(read.toJavaCode.contains("myVar"), read.toJavaCode)
  }

  test("names other languages read carry no Snap spelling") {
    assertEquals(ProgrammingStateSnapScalaModel.of(python.toBeExpression).projectXml.contains("my_var"), true)
  }
}
