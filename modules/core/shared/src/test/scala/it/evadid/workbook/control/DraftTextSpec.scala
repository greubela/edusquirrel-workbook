package it.evadid.workbook.control

import munit.FunSuite

class DraftTextSpec extends FunSuite {
  private def follow(draft: String, next: Double) = DraftText.following[Double](draft, next, _.toString, _.toDoubleOption)

  test("a draft that reads as the new value stays; any other draft, also an invalid one, shows the new value") {
    assertEquals(follow("0.50", 0.5), "0.50", "the editor's own write does not reformat what is typed")
    assertEquals(follow("0.50", 2.0), "2.0")
    assertEquals(follow("abc", 1.0), "1.0", "a reset replaces an invalid draft")
  }
}
