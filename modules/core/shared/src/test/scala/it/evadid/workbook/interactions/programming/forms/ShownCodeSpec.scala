package it.evadid.workbook.interactions.programming.forms

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMapContent
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite

class ShownCodeSpec extends FunSuite {
  private val python = ProgrammingState.fromRaw("x = 1\nprint(x)\n", Python)

  test("programs are converted to the requested language and shown as blocks in Snap!") {
    ShownCode.entry(python, Java) match {
      case ShownCode.Source(Java, code, _) => assert(code.contains("x"), code)
      case other => fail(s"expected Java source, got $other")
    }
    ShownCode.entry(python, SnapLanguage) match {
      case ShownCode.Blocks(xml) => assert(xml.exists(_.contains("<project")), xml.toString)
      case other => fail(s"expected Snap! blocks, got $other")
    }
    assertEquals(ShownCode.entry(python, Python).language, Python)
  }

  test("previews show where a program starts, not its other classes") {
    val program = ProgrammingState.fromRaw("class Helper {\n  static void square() {}\n}\n\npublic class Main {\n" +
      "  public static void main(String[] args) {\n    Turtle.forward(10);\n  }\n}\n", Java)
    ShownCode.entry(program, Java) match {
      case ShownCode.Source(Java, code, _) =>
        assert(code.startsWith("public static void main"), code)
        assert(!code.contains("Helper"), code)
      case other => fail(s"expected Java source, got $other")
    }
  }

  test("a draft without the requested form keeps its own language") {
    val draft = ProgrammingState.fromRaw("def broken(:\n", Python)
    assertEquals(ShownCode.entry(draft, Java), ShownCode.Source(Python, "def broken(:"))
    assertEquals(ShownCode.entry(python, JavaScript), ShownCode.Source(Python, "x = 1\nprint(x)"))
  }

  test("authored code is shown as written, Snap! projects as blocks") {
    assertEquals(ShownCode.authored(LanguageMapContent.Code(JavaScript, "let a;")), ShownCode.Source(JavaScript, "let a;"))
    assertEquals(ShownCode.authored(LanguageMapContent.Code(SnapLanguage, "<project/>")), ShownCode.Blocks(Some(ProgrammingState.fromRaw("<project/>", SnapLanguage).toSnapXml)))
  }

  test("read-only project views retain helper definitions and detached scripts") {
    val project = ProgrammingState.fromRaw("def helper(n):\n    print(n)\n\ndef main():\n    helper(3)\n\nmain()\n", Python)
    ShownCode.project(project, Python) match {
      case ShownCode.Source(Python, code, _) =>
        assert(code.contains("def helper(n)"), code)
        assert(code.contains("def main()"), code)
      case other => fail(s"expected complete Python source, got $other")
    }
    val detached = ProgrammingState.fromRaw("def unused_code():\n    print(99)\n\nprint(1)\n", Python).toSnapStructured
    ShownCode.project(detached, SnapLanguage) match {
      case ShownCode.Blocks(xml) => assertEquals(xml, Some(detached.projectXml))
      case other => fail(s"expected complete Snap project, got $other")
    }
  }

}
