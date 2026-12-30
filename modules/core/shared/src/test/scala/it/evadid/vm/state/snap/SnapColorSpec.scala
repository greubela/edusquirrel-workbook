package it.evadid.vm.state.snap

import it.evadid.core.datastructures.color.RGBColor

class SnapColorSpec extends munit.FunSuite {

  test("colors are written as Snap writes them, alpha 0–1") {
    assertEquals(SnapColor.format(RGBColor(1, 2, 3, 255)), "1,2,3,1")
    assertEquals(SnapColor.format(RGBColor(1, 2, 3, 0)), "1,2,3,0")
    assertEquals(SnapColor.format(RGBColor(1, 2, 3, 51)), "1,2,3,0.2")
    assertEquals(RGBColor.parse(SnapColor.format(RGBColor(9, 8, 7, 51))), Some(RGBColor(9, 8, 7, 51)))
  }
}
