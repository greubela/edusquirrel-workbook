package it.evadid.homepage.webElements.editor.code.EvaEditor

import it.evadid.homepage.webElements.editor.code.EditorDomSuite

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.homepage.webElements.editor.code.EvaEditor.CodeView.Shown
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import org.scalajs.dom.html.Button
import scala.concurrent.ExecutionContext

class CodeViewSpec extends EditorDomSuite {
  private given ExecutionContext = ExecutionContext.global

  private val python = ProgrammingState.fromRaw("x = 1\nprint(x)\n", Python)

  test("programs are converted to the requested language and shown as blocks in Snap!") {
    CodeView.program(python, Java) match {
      case Shown.Source(Java, code) => assert(code.contains("x"), code)
      case other => fail(s"expected Java source, got $other")
    }
    CodeView.program(python, SnapLanguage) match {
      case Shown.Blocks(blocks) => assertEquals(blocks.associatedLanguage, SnapLanguage)
      case other => fail(s"expected Snap! blocks, got $other")
    }
    assertEquals(CodeView.program(python, Python).language, Python)
  }

  test("previews show where a program starts, not its other classes") {
    val program = ProgrammingState.fromRaw("class Helper {\n  static void square() {}\n}\n\npublic class Main {\n" +
      "  public static void main(String[] args) {\n    Turtle.forward(10);\n  }\n}\n", Java)
    CodeView.program(program, Java) match {
      case Shown.Source(Java, code) =>
        assert(code.startsWith("public static void main"), code)
        assert(!code.contains("Helper"), code)
      case other => fail(s"expected Java source, got $other")
    }
  }

  test("a draft without the requested form keeps its own language") {
    val draft = ProgrammingState.fromRaw("def broken(:\n", Python)
    assertEquals(CodeView.program(draft, Java), Shown.Source(Python, "def broken(:"))
    assertEquals(CodeView.program(python, JavaScript), Shown.Source(Python, "x = 1\nprint(x)"))
  }

  test("authored code is shown as written, Snap! projects as blocks") {
    assertEquals(CodeView.authored(LanguageMapContent.Code(JavaScript, "let a;")), Shown.Source(JavaScript, "let a;"))
    assertEquals(CodeView.authored(LanguageMapContent.Code(SnapLanguage, "<project/>")), Shown.Blocks(ProgrammingState.fromRaw("<project/>", SnapLanguage)))
  }

  test("the chosen language is shown when offered, otherwise the first offered one, and tabs set the choice") {
    val choice = Var[ProgrammingLanguage](Java)
    val view = CodeView.selectedProgram(Val(python), choice, Val(Seq[ProgrammingLanguage](Python, Java)), Val("Languages"), Val(English))
    val close = mount(view)

    def selected = Option(view.ref.querySelector("[role=tab][aria-selected=true]")).map(_.textContent).getOrElse("")

    def code = Option(view.ref.querySelector(".code-mirror-display__fallback")).map(_.textContent).getOrElse("")

    eventually(selected == "Java" && code.contains("x"), "Java is shown").flatMap { _ =>
      choice.set(C)
      eventually(selected == "Python" && code.contains("print(x)"), "an unoffered choice shows the first offered language")
    }.map { _ =>
      view.ref.querySelectorAll("[role=tab]")(1).asInstanceOf[Button].click()
      assertEquals(choice.now(), Java)
    }.andThen(_ => close())
  }
  test("read-only project views retain helper definitions and detached scripts") {
    val project = ProgrammingState.fromRaw("def helper(n):\n    print(n)\n\ndef main():\n    helper(3)\n\nmain()\n", Python)
    CodeView.project(project, Python) match {
      case Shown.Source(Python, code) =>
        assert(code.contains("def helper(n)"), code)
        assert(code.contains("def main()"), code)
      case other => fail(s"expected complete Python source, got $other")
    }
    val detached = ProgrammingState.fromRaw("def unused_code():\n    print(99)\n\nprint(1)\n", Python).toSnapStructured
    CodeView.project(detached, SnapLanguage) match {
      case Shown.Blocks(blocks) => assertEquals(blocks.toSnapXml, detached.projectXml)
      case other => fail(s"expected complete Snap project, got $other")
    }
  }

}
