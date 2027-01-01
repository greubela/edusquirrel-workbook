package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.geometry.Point
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleGraphic}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleScene, TurtleSceneSvg}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleScene.{LineResult, RenderedLine}
import munit.FunSuite

/** The static image shows a scene as its board does before anyone turns to it: in the same view, stacked by the same
  * layers, and the page inserts it as markup, so the turtle's texts must not become markup.
  */
class TurtleSceneSvgSpec extends FunSuite {
  private def line(from: (Double, Double), to: (Double, Double), result: LineResult, jump: Boolean = false) =
    RenderedLine(Point(from._1, from._2), Point(to._1, to._2), result, jump)

  private def image(scene: TurtleScene, width: Double, height: Double): String =
    TurtleSceneSvg.svg(scene, width, height).fold(problem => fail(problem), identity)

  test("the image shows the board's view, stacks by the board's layers and escapes the turtle's texts") {
    // A wide drawing on a square view; the current step comes first, the template last.
    val scene = TurtleScene(
      List(line((0, 0), (100, 0), LineResult.Current), line((100, 0), (100, -20), LineResult.Correct),
        line((100, -20), (0, -20), LineResult.Unexpected, jump = true)),
      Nil, texts = Seq(TurtleGraphic.Label(Point(50.0, -10.0), "<b>\"Tom\" & 'Jerry'</b>")),
      template = List(line((0, 0), (100, 0), LineResult.Neutral)))
    val svg = image(scene, 200, 200)

    // The view of the board: the scene's bounds fitted to the view's shape, positive y upwards.
    val bounds = TurtleScene.fitToRatio(TurtleScene.displayBounds(scene).fold(fail(_), identity), 1.0)

    def pixel(x: Double, y: Double) =
      (TurtleScene.format(math.rint((x - bounds(0)) / (bounds(2) - bounds(0)) * 200 * 100) / 100),
        TurtleScene.format(math.rint((bounds(1) - y) / (bounds(1) - bounds(3)) * 200 * 100) / 100))

    val (x1, y1) = pixel(100, 0)
    val (x2, y2) = pixel(100, 20)
    assert(svg.contains(s"""<path class="turtle-line turtle-line--correct" d="M$x1 ${y1}L$x2 $y2"/>"""), svg)

    // Pen-up travel beneath the drawing, the current step above it, the turtle's texts on top.
    val stacked = List("\"turtle-axis\"", "turtle-line--template", "turtle-line--unexpected turtle-line--jump", "turtle-line--correct",
      "turtle-line--current", "turtle-text").map(svg.indexOf)
    assert(stacked.forall(_ >= 0) && stacked == stacked.sorted, clues(stacked, svg))

    assert(svg.contains(">&lt;b&gt;&quot;Tom&quot; &amp; &apos;Jerry&apos;&lt;/b&gt;</text>"), svg)
    assert(!svg.contains("<b>"))
  }

  test("lines and texts appear in the color the program drew them in, black and no color in ink") {
    val drawn = TurtleGraphic.TurtleGraphicProgram(List(TurtleCommand.Forward(10.0), TurtleCommand.Color("red"), TurtleCommand.Forward(20.0),
      TurtleCommand.Write("here"), TurtleCommand.Color("black"), TurtleCommand.Forward(30.0)))
    val lines = drawn.renderMovements.map(move => RenderedLine(move.start, move.end, LineResult.Neutral, move.jump, move.color))
    val svg = image(TurtleScene(lines, Nil, texts = drawn.renderLabels), 200, 200)
    val red = s"""style="${TurtleScene.PenColorVariable}: #ff0000""""
    val elements = svg.split("(?=<)").filter(element => element.contains("turtle-line") || element.contains("turtle-text"))
    assertEquals(elements.map(_.contains(red)).toList, List(false, true, false, true), svg)
    assertEquals(elements.count(_.contains("style=")), 2, svg)
  }

  test("a file shows the drawing alone, in explicit colors that need no page's styles") {
    val drawn = TurtleGraphic.TurtleGraphicProgram(List(TurtleCommand.Forward(100.0), TurtleCommand.Color("red"), TurtleCommand.Forward(100.0),
      TurtleCommand.Write("a < b")))
    val lines = drawn.renderMovements.map(move => RenderedLine(move.start, move.end, LineResult.Neutral, move.jump, move.color))
    val image = TurtleSceneSvg.file(TurtleScene(lines, Nil, marker = Some(Point(0.0, 0.0)), texts = drawn.renderLabels, template = lines)).fold(fail(_), identity)
    assertEquals("""stroke="(#\w+)"""".r.findAllMatchIn(image.svg).map(_.group(1)).toList, List("#000000", "#ff0000"), image.svg)
    assert(image.svg.contains("""fill="#ff0000"""") && image.svg.contains("a &lt; b") && !image.svg.contains("class=") && !image.svg.contains("var("), image.svg)
    assert(image.width > image.height)
  }

  test("lines drawn alike share a path, and a line between them keeps its place in the stack") {
    def unit(index: Int, result: LineResult) = line((index * 10, 0), (index * 10 + 10, 0), result)
    val results = List(LineResult.Unexpected, LineResult.Unexpected, LineResult.Duplicate, LineResult.Unexpected)
    val svg = image(TurtleScene(results.zipWithIndex.map((result, index) => unit(index, result)), Nil), 200, 200)
    val paths = """<path class="turtle-line turtle-line--(\w+)" d="([^"]*)"/>""".r.findAllMatchIn(svg)
      .map(found => found.group(1) -> found.group(2).count(_ == 'M')).toList
    assertEquals(paths, List("unexpected" -> 2, "duplicate" -> 1, "unexpected" -> 1))
  }

  test("a scene no view can display has no image") {
    assert(TurtleSceneSvg.svg(TurtleScene(List(line((0, 0), (Double.NaN, 0), LineResult.Neutral)), Nil), 100, 100).isLeft)
  }
}
