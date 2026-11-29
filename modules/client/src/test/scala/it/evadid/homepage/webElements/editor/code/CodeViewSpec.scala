package it.evadid.homepage.webElements.editor.code

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.homepage.webElements.editor.code.CodeView.Shown
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.workbook.interactions.programming.state.ProgrammingStateRaw

class CodeViewSpec extends EditorDomSuite {
  private given scala.concurrent.ExecutionContext = scala.concurrent.ExecutionContext.global
  private val environment = ProgrammingEnvironment.all
  private val python = ProgrammingStateRaw(Python, "x = 1\nprint(x)\n")

  test("programs are converted to the requested language and shown as blocks in Snap!") {
    CodeView.program(python, Java, environment) match {
      case Shown.Source(Java, code) => assert(code.contains("x"), code)
      case other => fail(s"expected Java source, got $other")
    }
    assertEquals(CodeView.program(python, SnapLanguage, environment), Shown.Blocks(python))
    assertEquals(CodeView.program(python, Python, environment).language, Python)
  }

  test("a draft without the requested form keeps its own language") {
    val draft = ProgrammingStateRaw(Python, "def broken(:\n")
    assertEquals(CodeView.program(draft, Java, environment), Shown.Source(Python, "def broken(:\n"))
    assertEquals(CodeView.program(python, JavaScript, environment), Shown.Source(Python, "x = 1\nprint(x)\n"))
  }

  test("authored code is shown as written, Snap! projects as blocks") {
    assertEquals(CodeView.authored(LanguageMapContent.Code(JavaScript, "let a;")), Shown.Source(JavaScript, "let a;"))
    assertEquals(CodeView.authored(LanguageMapContent.Code(SnapLanguage, "<project/>")), Shown.Blocks(ProgrammingStateRaw(SnapLanguage, "<project/>")))
  }

  test("the chosen language is shown when offered, otherwise the first offered one, and tabs set the choice") {
    val choice = Var[ProgrammingLanguage](Java)
    val view = CodeView.selectedProgram(Val(python), choice, Val(Seq[ProgrammingLanguage](Python, Java)), environment, Val(English))
    val close = mount(view)
    def selected = Option(view.ref.querySelector("[role=tab][aria-selected=true]")).map(_.textContent).getOrElse("")
    def code = Option(view.ref.querySelector(".code-mirror-display__fallback")).map(_.textContent).getOrElse("")
    eventually(selected == "Java" && code.contains("x"), "Java is shown").flatMap { _ =>
      choice.set(C)
      eventually(selected == "Python" && code.contains("print(x)"), "an unoffered choice shows the first offered language")
    }.map { _ =>
      view.ref.querySelectorAll("[role=tab]")(1).asInstanceOf[org.scalajs.dom.html.Button].click()
      assertEquals(choice.now(), Java)
    }.andThen(_ => close())
  }
}
