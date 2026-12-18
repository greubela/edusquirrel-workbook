package it.evadid.homepage.webElements.editor.code.SnapEditor

import munit.FunSuite

class SnapHeadingConventionSpec extends FunSuite:
  test("a direction Snap's dial points at is the turtle's heading: 0 right, counting counterclockwise") {
    assertEquals(Seq(0.0, 90.0, 180.0, 270.0, -45.0).map(SnapHeadingConvention.mirrored), Seq(90.0, 0.0, 270.0, 180.0, 135.0))
  }
