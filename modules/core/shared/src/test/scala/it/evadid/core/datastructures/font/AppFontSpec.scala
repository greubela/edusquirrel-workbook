package it.evadid.core.datastructures.font

import munit.FunSuite

class AppFontSpec extends FunSuite {
  test("CSS preserves font family, size, variant and both style flags") {
    assertEquals(AppFont("Anonymous Pro", 12.5).toCssString, "normal normal 400 12.5px 'Anonymous Pro'")
    assertEquals(AppFont("Arial", 15.5, italic = true, bold = true, variant = "small-caps").toCssString,
      "italic small-caps 700 15.5px 'Arial'")
    assertEquals(AppFont("Arial", 12.5, italic = true).toCssString, "italic normal 400 12.5px 'Arial'")
    assertEquals(AppFont("Arial", 12.5, bold = true).toCssString, "normal normal 700 12.5px 'Arial'")
  }
}
