package it.evadid.homepage.webElements.editor.code.SnapEditor

import munit.FunSuite

class SnapBlockPickerSpec extends FunSuite {
  test("a point chooses the innermost block holding it: a block in a C-slot before the block around it") {
    val repeat = SnapBlockRegion(1, left = 0.1, top = 0.1, width = 0.6, height = 0.5)
    val forward = SnapBlockRegion(2, left = 0.2, top = 0.25, width = 0.3, height = 0.1)
    val call = SnapBlockRegion(3, left = 0.1, top = 0.7, width = 0.4, height = 0.1)
    val regions = Seq(repeat, forward, call)
    assertEquals(SnapBlockRegion.innermostAt(regions, 0.3, 0.3).map(_.number), Some(2))
    assertEquals(SnapBlockRegion.innermostAt(regions, 0.15, 0.15).map(_.number), Some(1))
    assertEquals(SnapBlockRegion.innermostAt(regions, 0.2, 0.75).map(_.number), Some(3))
    assertEquals(SnapBlockRegion.innermostAt(regions, 0.9, 0.9), None)
  }
}
