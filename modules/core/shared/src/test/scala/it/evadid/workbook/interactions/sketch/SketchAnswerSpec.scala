package it.evadid.workbook.interactions.sketch

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.util.io.JsonText
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.interactions.pixel.PixelPosition
import munit.FunSuite

class SketchAnswerSpec extends FunSuite {
  private val corner = PixelPosition(0, 0)
  private val right = PixelPosition(0, 4)
  private val below = PixelPosition(4, 0)
  private val red = SketchLine(corner, right, RGBColor.red)

  test("a line replaces one between the same points, and one without length is not drawn") {
    val blue = SketchLine(right, corner, RGBColor.blue)
    assert(SketchAnswer().draw(red).draw(blue) == SketchAnswer(Seq(blue)))
    assert(SketchAnswer().draw(SketchLine(corner, corner, RGBColor.red)) == SketchAnswer())
  }

  test("a stored sketch reads back") {
    val text = """{"lines":[{"from":{"row":0,"column":0},"to":{"row":0,"column":4},"color":"#ff0000"}]}"""
    assertEquals(JsonText.read[SketchAnswer](text), SketchAnswer(Seq(red)))
    assertEquals(JsonText.write(SketchAnswer(Seq(red))), text)
  }

  test("the line at a place is the closest within half a step, the last drawn among equals") {
    val down = SketchLine(corner, below, RGBColor.green)
    val answer = SketchAnswer(Seq(red, down))
    assert(answer.lineAt(Point(2.0, 0.4)).contains(red))
    assert(answer.lineAt(Point(0.0, 0.0)).contains(down))
    assert(answer.lineAt(Point(2.0, 2.0)).isEmpty)
  }

  test("a task's own colours replace the default ones, which keep their names") {
    val task = LineSketchInteraction(ElementId("sketch"))
    assertEquals(task.palette.map(_._1), LineSketchInteraction.defaultColors.map(_._1))
    val own = task.copy(colors = Some(Seq(RGBColor.blue, RGBColor.black))).palette
    assertEquals(own.map((color, name) => color -> name.isDefined), Seq(RGBColor.blue -> true, RGBColor.black -> false))
  }
}
