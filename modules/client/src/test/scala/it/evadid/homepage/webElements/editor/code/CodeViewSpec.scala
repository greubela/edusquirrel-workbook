package it.evadid.homepage.webElements.editor.code

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.homepage.webElements.editor.code.CodeView.Shown
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.workbook.interactions.programming.state.ProgrammingStateRaw

class CodeViewSpec extends EditorDomSuite {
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

  test("the selected language is used when offered, otherwise the first offered language") {
    val selected = Var[ProgrammingLanguage](Java)
    val offered = Var(Seq[ProgrammingLanguage](Python, Java))
    val view = CodeView.selectedProgram(Val(python), selected.signal, offered.signal, environment, Val(English))
    val close = mount(view)
    def shown = view.ref.querySelector(".code-view__language").textContent
    try {
      assertEquals(shown, "Java")
      selected.set(C)
      assertEquals(shown, "Python")
      assert(view.ref.querySelector(".code-mirror-display__fallback").textContent.contains("print(x)"))
    } finally close()
  }
}
