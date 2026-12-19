package it.evadid.evacuation.core.datastructures.matrix

import munit.FunSuite

class DirectionSpec extends FunSuite {
  test("cardinal and diagonal text aliases resolve without depending on case") {
    val aliases = Seq("down" -> Direction.BOTTOM, "bottom" -> Direction.BOTTOM,
      "top" -> Direction.TOP, "up" -> Direction.TOP, "right" -> Direction.RIGHT, "left" -> Direction.LEFT,
      "topleft" -> Direction.TOP_LEFT, "upleft" -> Direction.TOP_LEFT,
      "topright" -> Direction.TOP_RIGHT, "upright" -> Direction.TOP_RIGHT,
      "bottomleft" -> Direction.BOTTOM_LEFT, "downleft" -> Direction.BOTTOM_LEFT,
      "bottomright" -> Direction.BOTTOM_RIGHT, "downright" -> Direction.BOTTOM_RIGHT)
    aliases.foreach { (name, expected) =>
      assertEquals(Direction.fromString(name.toUpperCase), Some(expected))
      assertEquals(Direction.fromPosition(expected.toPosition), Some(expected))
    }
    assertEquals(Direction.fromString(""), None)
    assertEquals(Direction.fromString("diagonal"), None)
    assertEquals(Direction.fromPosition(MatrixPosition(3, 0)), None)
  }
}
