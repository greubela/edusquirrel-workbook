package it.evadid.homepage.webElements.editor.code.eva

import it.evadid.core.util.browser.Polling.pollUntil
import it.evadid.homepage.webElements.editor.code.EditorDomSuite

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.vm.state.ProgrammingState
import scala.concurrent.ExecutionContext

class CodeViewSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val python = ProgrammingState.fromRaw("x = 1\nprint(x)\n", Python)

  test("the chosen language is shown when offered, otherwise the first offered one, without a choice in the view") {
    val choice = Var[ProgrammingLanguage](Java)
    val view = CodeView.selectedProgram(Val(python), choice.signal, Val(Seq[ProgrammingLanguage](Python, Java)), Val(English), Val(false))
    val close = mount(view)

    def code = Option(view.ref.querySelector(".code-mirror-display__fallback")).map(_.textContent).getOrElse("")

    pollUntil(code.contains("println"), "Java is shown").flatMap { _ =>
      choice.set(C)
      pollUntil(code.contains("print(x)") && !code.contains("println"), "an unoffered choice shows the first offered language")
    }.map { _ =>
      assertEquals(view.ref.querySelectorAll("[role=tab]").length, 0)
    }.andThen(_ => close())
  }
}
