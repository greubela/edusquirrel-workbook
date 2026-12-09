package it.evadid.core.datastructures.vectorShapes.blocks

import it.evadid.core.datastructures.geometry.{Dimension, Point}
import munit.FunSuite

class BlockArrangementSpec extends FunSuite {
  private val rendering = BlockRenderingConfig()
  private val children = List(Dimension(20.0, 10.0), Dimension(10.0, 20.0))

  test("rows and columns honor edge alignment without padding") {
    val row = BlockArrangement.Row(rendering, usePadding = false, horizontal = Horizontal.Right, vertical = Vertical.Bottom)
    val column = BlockArrangement.Column(rendering, usePadding = false, horizontal = Horizontal.Right, vertical = Vertical.Bottom)
    assertEquals(row.minimum(children), Dimension(30.0, 20.0))
    assertEquals(column.minimum(children), Dimension(20.0, 30.0))
    assertEquals(row.place(children, Dimension(50.0, 40.0)).map(_.startPoint), List(Point(20.0, 30.0), Point(40.0, 20.0)))
    assertEquals(column.place(children, Dimension(40.0, 50.0)).map(_.startPoint), List(Point(20.0, 20.0), Point(30.0, 30.0)))
    assertEquals(Horizontal.Left.offset(10), 0.0)
    assertEquals(Vertical.Top.offset(10), 0.0)
    assertEquals(Horizontal.Right.offset(-10), 0.0)
    assertEquals(Vertical.Bottom.offset(-10), 0.0)
    assertEquals(row.place(Nil, Dimension(0.0, 0.0)), Nil)
    assertEquals(column.place(Nil, Dimension(0.0, 0.0)), Nil)
  }

  test("every container surrounds its child and produces a finite outline") {
    BlockContainer.values.foreach { container =>
      Seq(Dimension(20.0, 10.0), Dimension(100.0, 60.0)).foreach { child =>
        val arrangement = BlockArrangement.AroundChild(container, rendering)
        val dimensions = List(container.naturalSize, child)
        val size = arrangement.minimum(dimensions)
        val placed = arrangement.place(dimensions, size)
        assertEquals(placed(1).dimension, child)
        assert(placed(1).startPoint.x >= 0 && placed(1).startPoint.y >= 0, container.toString)
        assert(placed(1).endX <= size.width && placed(1).endY <= size.height, container.toString)
        val outline = container.draw(placed.head, rendering)
        assert(outline.pathPoints.nonEmpty)
        assert(outline.pathPoints.forall(p => p.x.isFinite && p.y.isFinite))
      }
    }
  }

  test("sequence rows reject incomplete child lists instead of dropping a statement") {
    import BlockArrangement.SequenceRow.*
    Seq(List(Whole), List(FlowAndExpression)).foreach { rows =>
      val arrangement = BlockArrangement.SequenceRows(rows)
      intercept[IllegalArgumentException](arrangement.minimum(Nil))
    }
    intercept[IllegalArgumentException] {
      BlockArrangement.SequenceRows(List(FlowAndExpression)).place(children.take(1), Dimension(1.0, 1.0))
    }
    val empty = BlockArrangement.SequenceRows(Nil)
    assertEquals(empty.minimum(Nil), Dimension(0.0, 0.0))
  }
}
