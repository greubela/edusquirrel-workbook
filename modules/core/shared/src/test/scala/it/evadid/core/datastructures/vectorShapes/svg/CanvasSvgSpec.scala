package it.evadid.core.datastructures.vectorShapes.svg

import it.evadid.core.datastructures.vectorShapes.svg.CanvasSvg.*
import munit.FunSuite

class CanvasSvgSpec extends FunSuite {
  private val red = Look(Paint.Color("red"))

  private def ends(drawing: CanvasSvg): (Double, Double) = {
    val numbers = "-?\\d+(\\.\\d+)?".r.findAllIn("""d="([^"]*)"""".r.findFirstMatchIn(drawing.fill(red, false).document(1, 1)).get.group(1)).toVector
    (numbers(numbers.size - 2).toDouble, numbers.last.toDouble)
  }

  test("a path is filled, stroked and forgotten as on a canvas") {
    val drawing = CanvasSvg.empty.moveTo(0, 0).lineTo(10, 0).closePath.fill(red, evenOdd = true).stroke(red, Line(2, "round", "miter"))
      .beginPath.fill(red, evenOdd = false).document(20, 10)
    assertEquals("<path ".r.findAllIn(drawing).size, 2)
    assert(drawing.contains("fill-rule=\"evenodd\"") && drawing.contains("stroke-linecap=\"round\""), drawing)
  }

  test("restore returns to the clip of the matching save, and a nested clip lies within the outer one") {
    val drawing = CanvasSvg.empty.rect(0, 0, 9, 9).save.clipToPath(Transform()).save.beginPath.rect(1, 1, 2, 2).clipToPath(Transform())
      .fillRect(0, 0, 1, 1, red).restore.fillRect(0, 0, 2, 2, red).restore.fillRect(0, 0, 3, 3, red).document(9, 9)
    assertEquals("""<g clip-path="url\(#(c\d)\)">""".r.findAllMatchIn(drawing).map(_.group(1)).toList, List("c1", "c0"))
    assert(drawing.contains("""<clipPath id="c1" clip-path="url(#c0)">"""), drawing)
  }

  test("an arc ends at its end angle in the given direction, a full turn at its start") {
    assertEquals(ends(CanvasSvg.empty.arc(0, 0, 10, 0, math.Pi / 2, false)), (0.0, 10.0))
    assertEquals(ends(CanvasSvg.empty.arc(0, 0, 10, 0, math.Pi / 2, true)), (0.0, 10.0))
    assertEquals(ends(CanvasSvg.empty.arc(0, 0, 10, 0, 2 * math.Pi, false)), (10.0, 0.0))
    val sweeps = Seq(false, true).map(back => CanvasSvg.empty.arc(0, 0, 10, 0, math.Pi / 2, back).fill(red, false).document(1, 1))
    assertNotEquals(sweeps.head, sweeps.last)
  }

  test("a rounded corner touches both of its lines") {
    assertEquals(ends(CanvasSvg.empty.moveTo(0, 0).arcTo(10, 0, 10, 10, 4)), (10.0, 4.0))
    assertEquals(ends(CanvasSvg.empty.moveTo(0, 0).arcTo(10, 0, 20, 0, 4)), (10.0, 0.0), "no corner")
  }

  test("text and colors are escaped and percent signs stay") {
    val drawing = CanvasSvg.empty.fillText("a < b %s & c", 1, 2, "bold 10px \"Comic\"", red.copy(alpha = 0.5)).document(9, 9)
    assert(drawing.contains(">a &lt; b %s &amp; c</text>") && drawing.contains("opacity=\"0.5\"") && drawing.contains("&quot;Comic&quot;"), drawing)
  }

  test("a paint refers to its gradient; equal gradients share one") {
    val (drawing, number) = CanvasSvg.empty.withGradient(GradientShape.Linear(0, 0, 0, 5), Vector(0.0 -> "red", 1.0 -> "blue"))
    val drawn = drawing.fillRect(0, 0, 5, 5, Look(Paint.Gradient(number)))
    assertEquals(drawn.withGradient(GradientShape.Linear(0, 0, 0, 5), Vector(0.0 -> "red", 1.0 -> "blue")), (drawn, number))
    val svg = drawn.document(5, 5)
    assert(svg.contains("fill=\"url(#g0)\"") && svg.contains("""stop-color="red"/><stop offset="1"""), svg)
  }
}
