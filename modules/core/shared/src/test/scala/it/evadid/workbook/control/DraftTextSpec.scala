package it.evadid.workbook.control

import munit.FunSuite

class DraftTextSpec extends FunSuite {
  private def follow(draft: String, next: Double) = DraftText.following[Double](draft, next, _.toString, _.toDoubleOption)

  test("a draft that reads as the new value stays; any other draft, also an invalid one, shows the new value") {
    assertEquals(follow("0.50", 0.5), "0.50", "the editor's own write does not reformat what is typed")
    assertEquals(follow("0.50", 2.0), "2.0")
    assertEquals(follow("abc", 1.0), "1.0", "a reset replaces an invalid draft")
  }

  test("typed text merges with an outside change: both sides' lines are kept, typed lines win where both changed the same lines") {
    val base = "class Konto {\n  int stand = 0;\n\n  void einzahlen(int betrag) {\n    stand += betrag;\n  }\n\n  int abfragen() {\n    return stand;\n  }\n}\n"
    val typed = base.replace("int stand = 0;", "int stand = 10;")
    val outside = base.replace("return stand;", "return stand * 2;")
    assertEquals(DraftText.followingText(typed, base, outside),
      base.replace("int stand = 0;", "int stand = 10;").replace("return stand;", "return stand * 2;"), "two places of one text")
    assertEquals(DraftText.followingText(typed, base, base.replace("int stand = 0;", "int stand = 5;")), typed,
      "the same line: typed wins")
    val nextLine = base.replace("  void einzahlen(int betrag) {", "  void einzahlen(long betrag) {")
    assertEquals(DraftText.followingText(base.replace("\n\n  void", "\n  // Einzahlung\n  void"), base, nextLine),
      nextLine.replace("\n\n  void", "\n  // Einzahlung\n  void"), "adjoining lines: both are kept")
    assertEquals(DraftText.followingText(base.replace("  }\n}", "  }\n  int a;\n}"), base, base.replace("  }\n}", "  }\n  int b;\n}")),
      base.replace("  }\n}", "  }\n  int a;\n}"), "insertions at the same place: typed wins")
    assertEquals(DraftText.followingText(base, base, outside), outside, "nothing typed: the field follows")
    assertEquals(DraftText.followingText(typed, base, typed), typed, "the editor's own commit")
    assertEquals(DraftText.followingText("Entwurf", "alt", "von außen"), "Entwurf", "one line changed on both sides")
    val sameLines: (String, String) => Boolean = (a, b) => a.replace("\r\n", "\n") == b.replace("\r\n", "\n")
    assertEquals(DraftText.followingText("x\r\ny", "alt", "x\ny", sameLines), "x\r\ny", "an equivalent text keeps how it was typed")
  }
}
