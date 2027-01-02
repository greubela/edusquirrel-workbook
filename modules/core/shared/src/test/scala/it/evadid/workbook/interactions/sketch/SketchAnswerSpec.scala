package it.evadid.workbook.interactions.sketch

import it.evadid.core.datastructures.geometry.Point
import it.evadid.workbook.interactions.pixel.PixelPosition
import munit.FunSuite

class SketchAnswerSpec extends FunSuite {
  private val corner = PixelPosition(0, 0)
  private val right = PixelPosition(0, 4)
  private val below = PixelPosition(4, 0)
  private val red = SketchLine(corner, right, SketchColor.Red)

  test("a line replaces one between the same points, and one without length is not drawn") {
    val blue = SketchLine(right, corner, SketchColor.Blue)
    assert(SketchAnswer().draw(red).draw(blue) == SketchAnswer(Seq(blue)))
    assert(SketchAnswer().draw(SketchLine(corner, corner, SketchColor.Red)) == SketchAnswer())
  }

  test("the line at a place is the closest within half a step, the last drawn among equals") {
    val down = SketchLine(corner, below, SketchColor.Green)
    val answer = SketchAnswer(Seq(red, down))
    assert(answer.lineAt(Point(2.0, 0.4)).contains(red))
    assert(answer.lineAt(Point(0.0, 0.0)).contains(down))
    assert(answer.lineAt(Point(2.0, 2.0)).isEmpty)
  }
}
