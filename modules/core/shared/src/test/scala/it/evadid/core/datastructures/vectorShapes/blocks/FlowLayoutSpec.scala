package it.evadid.core.datastructures.vectorShapes.blocks

import it.evadid.core.datastructures.geometry.{Bounds, Dimension, Point}
import munit.FunSuite

class FlowLayoutSpec extends FunSuite {
  private val rendering = BlockRenderingConfig(segmentSize = 5)

  test("each flow shape spans its minimum row and accepts extra background space") {
    val shapes = Seq(FlowShape.ProgramStarter, FlowShape.ProgramStopper, FlowShape.Empty, FlowShape.FunctionCall,
      FlowShape.IfElseSplit, FlowShape.IfElseCross, FlowShape.IfElseUnion, FlowShape.RepetitionSplit, FlowShape.RepetitionUnion,
      FlowShape.Directed(true, true), FlowShape.Directed(false, false), FlowShape.DownUp(true))
    shapes.foreach { shape =>
      val size = shape.naturalSize(5)
      Seq(size, size.increaseSize(20.0, 20.0)).foreach { allocated =>
        val path = shape.background(Bounds(Point(0.0, 0.0), allocated), 5)
        assert(path.toSvgPathD.toLowerCase.endsWith("z"), shape.toString)
        assert(path.pathPoints.forall(point => point.x.isFinite && point.y.isFinite))
        assert(path.bounds.width >= allocated.width, shape.toString)
        assert(path.bounds.height >= allocated.height, shape.toString)
      }
    }
  }

  test("an empty flow layout has no columns or extent and rejects mismatched row heights") {
    val empty = FlowLayout(Nil)
    assertEquals(empty.columnWidths(5), Seq.empty)
    assertEquals(empty.flowHeights(5), Seq.empty)
    assertEquals(empty.overlay(rendering, Nil).displaySize(5), Dimension(0.0, 0.0))
    intercept[IllegalArgumentException](empty.overlay(rendering, Seq(10.0)))
  }

  test("handled paths reopen while paused and finished paths retain their status") {
    val path = FlowOverlayBuilder(Nil, Nil).startNewPathAt(Point(0.0, 0.0)).firstOpenPath
    val paused = path.copy(status = FlowPathStatus.Paused)
    val finished = path.copy(status = FlowPathStatus.Finished)
    val handled = path.changeLastPath(_.verticalLineWithHeight(20))
    val reset = FlowOverlayBuilder(Seq(paused, finished, handled), Nil).resetHandledToOpen()
    assertEquals(reset.paths.map(_.status), Seq(FlowPathStatus.Paused, FlowPathStatus.Finished, FlowPathStatus.Open))
    assertEquals(reset.firstOpenPath.lastSegment.path.current, Point(0.0, 20.0))
    intercept[IllegalArgumentException](FlowPath(FlowPathStatus.Open, Nil).changeLastPath(identity))
  }
}
