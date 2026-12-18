package it.evadid.core.util.text

import munit.FunSuite

class CodeStringBuilderMutableSpec extends FunSuite {
  private val q = "\"\"\""

  private def continued(text: String): List[Boolean] = CodeStringBuilderMutable.continuesLiteral(text.split("\n", -1).toIndexedSeq).toList

  private def indented(text: String): String =
    CodeStringBuilderMutable().appendNextLine("def f():").changeIntLevel(1).appendAsLines(text).toString

  test("lines continuing a multi-line literal are found") {
    val cases = Seq(
      s"x = ${q}a\nb$q\ny" -> List(false, true, false),
      "x = '''a\n\n  b'''" -> List(false, true, true),
      s"x = ${q}a$q\ny" -> List(false, false),
      s"x = f${q}a {b}\nc$q" -> List(false, true),
      s"x = ${q}a$q + ${q}b\nc$q" -> List(false, true),
      s"x = ${q}a \\$q b\nc$q" -> List(false, true),
      s"x = ${q}a\n# not a comment $q\ny" -> List(false, true, false),
      s"x = '$q'\ny" -> List(false, false),
      s"x = \"'''\"\ny" -> List(false, false),
      s"x = 1  # $q\ny" -> List(false, false),
      s"x = 1; // $q\ny" -> List(false, false),
      "x = '\"'\ny" -> List(false, false),
      "x = 'a\\\nb'\ny" -> List(false, true, false),
      "x = 'a\\\\'\ny" -> List(false, false),
      s"x = ${q}never closed\na\nb" -> List(false, true, true),
      "x = 'unclosed\ny" -> List(false, false))
    assertEquals(cases.flatMap((text, expected) => Option.when(continued(text) != expected)(text -> continued(text))).toList, Nil)
  }

  test("only code lines are indented") {
    assertEquals(indented(s"x = ${q}a\n\n  b$q\ny = 1"), s"def f():\n    x = ${q}a\n\n  b$q\n    y = 1")
    assertEquals(indented("if x:\n    y = 1"), "def f():\n    if x:\n        y = 1")
  }

  test("code builder supports inline parameters, multiline input and indentation changes") {
    val builder = CodeStringBuilderMutable("f").appendParameters(List("a", "b")).appendInLine(":")
      .setIntLevel(1).appendAllAsLines(List("first\nsecond", "third"))
      .changeIntLevel(-1).appendNextLine("end")
    assertEquals(builder.toString, "f(a,b):\n    first\n    second\n    third\nend")
    assert(builder.appendAllAsLines(Nil) eq builder)
    assertEquals(CodeStringBuilderMutable().appendParameters(Nil).toString, "()")
    assertEquals(CodeStringBuilderMutable().changeForEach(List(1, 2), (b, n: Int) => b.appendInLine(n.toString)).toString, "12")
  }
}
