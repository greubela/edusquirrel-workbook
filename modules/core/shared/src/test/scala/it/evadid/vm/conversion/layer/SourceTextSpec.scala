package it.evadid.vm.conversion.layer

import munit.FunSuite

class SourceTextSpec extends FunSuite {
  test("text utilities and line positions") {
    assertEquals(SourceText.remove("0123456789", Seq(4 -> 6, 2 -> 8, 9 -> 10)), "01" + "8")
    assertEquals(SourceText.dedent("    a\r\n      b\n\n    c  "), "a\n  b\n\nc")
    assertEquals(SourceText.indent("a\nb", 2), "  a\n  b")
    assertEquals(SourceText.blank("ab\r\ncd", Seq(1 -> 5)), "a \r\n d")
    val lines = SourceLines("ab\ncd\r\nef\rg")
    assertEquals((0 to 10).map(lines.line).toVector, Vector(1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 4))
    assertEquals(lines.column(4), 2)
    assertEquals(lines.offset(3, 2), 8)
    assertEquals(lines.span(3, 5), SourceSpan(3, 5, 2, 2))
    assertEquals((1 to 5).map(lines.lineText).toVector, Vector("ab", "cd", "ef", "g", ""))
    val text = "ab\ncd\r\nef\rg"
    assertEquals((0 to 10).map(SourceLines.lineStart(text, _)).toVector, (0 to 10).map(lines.lineStart).toVector)
    assertEquals((0 to 10).map(SourceLines.lineEnd(text, _)).toVector, Vector(2, 2, 2, 5, 5, 5, 5, 9, 9, 9, 11))
  }
}
