package it.evadid.vm.state.snap

import it.evadid.core.datastructures.color.RGBColor

class SnapColorSpec extends munit.FunSuite {

  test("Snap color text is read with or without alpha, rounding fractional channels") {
    assertEquals(SnapColor.parse("1,2,3"), Some(RGBColor(1, 2, 3)))
    assertEquals(SnapColor.parse("1,2,3,1"), Some(RGBColor(1, 2, 3)))
    assertEquals(SnapColor.parse(" 0, 128, 0, 0.5 "), Some(RGBColor(0, 128, 0, 128)))
    assertEquals(SnapColor.parse("0,128,0,200"), Some(RGBColor(0, 128, 0, 200)))
    assertEquals(SnapColor.parse("145.35,26.6,206,1"), Some(RGBColor(145, 27, 206)))
  }

  test("other text is no Snap color") {
    List("", "1,2", "1,2,3,4,5", "1,x,2", "1,x,2,3", "1,,2,3", "0,300,0", "-1,0,0", "red").foreach { text =>
      assertEquals(SnapColor.parse(text), None, text)
    }
  }

  test("colors are written as Snap writes them, alpha 0–1") {
    assertEquals(SnapColor.format(RGBColor(1, 2, 3, 255)), "1,2,3,1")
    assertEquals(SnapColor.format(RGBColor(1, 2, 3, 0)), "1,2,3,0")
    assertEquals(SnapColor.format(RGBColor(1, 2, 3, 51)), "1,2,3,0.2")
    assertEquals(SnapColor.parse(SnapColor.format(RGBColor(9, 8, 7, 51))), Some(RGBColor(9, 8, 7, 51)))
  }
}
