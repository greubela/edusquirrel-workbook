package it.evadid.core.datastructures.vectorShapes.blocks

import it.evadid.core.datastructures.geometry.{Bounds, Dimension, Point}
import it.evadid.core.datastructures.vectorShapes.svg.SvgPathBuilder
import munit.FunSuite

class FlowDecorationPathsSpec extends FunSuite {
  private val origin = Point(0.0, 0.0)
  private val paths = FlowDecorationPaths[Double](5.0)
  private def assertClosed(path: SvgPathBuilder[Double]): Unit = {
    assert(path.toSvgPathD.toLowerCase.endsWith("z"), path.toSvgPathD)
    assert(path.pathPoints.forall(p => p.x.isFinite && p.y.isFinite))
  }

  test("opposite arrows have mirrored footprints and retain their requested center") {
    val pairs = Seq(
      paths.controlArrowLeft(origin) -> paths.controlArrowRight(origin),
      paths.controlArrowUp(origin) -> paths.controlArrowDown(origin),
      paths.dataArrowLeft(origin) -> paths.dataArrowRight(origin))
    pairs.foreach { (left, right) =>
      assertEqualsDouble(left.bounds.width, right.bounds.width, 1e-9)
      assertEqualsDouble(left.bounds.height, right.bounds.height, 1e-9)
      assertEqualsDouble(left.bounds.startPoint.x + left.bounds.width / 2, 0.0, 1e-9)
      assertEqualsDouble(right.bounds.startPoint.y + right.bounds.height / 2, 0.0, 1e-9)
    }
    val translated = paths.controlArrowRight(Point(30.0, 40.0)).bounds
    assertEqualsDouble(translated.startPoint.x - paths.controlArrowRight(origin).bounds.startPoint.x, 30.0, 1e-9)
    assertEqualsDouble(translated.startPoint.y - paths.controlArrowRight(origin).bounds.startPoint.y, 40.0, 1e-9)
  }

  test("split, cross and union junctions close for both origin treatments and directions") {
    val junctions = Seq[(Point[Double], Boolean) => SvgPathBuilder[Double]](
      paths.controlFlowSplitDown, paths.controlFlowSplitUp, paths.controlFlowCrossDown,
      paths.controlFlowCrossUp, paths.controlFlowUnionDown, paths.controlFlowUnionUp)
    junctions.foreach { build =>
      val clean = build(origin, true)
      val square = build(origin, false)
      assertClosed(clean)
      assertClosed(square)
      assert(clean.toSvgPathD != square.toSvgPathD)
      assertEqualsDouble(clean.bounds.width, square.bounds.width, 1e-9)
      assertEqualsDouble(clean.bounds.height, square.bounds.height, 1e-9)
    }
  }

  test("backgrounds close with absent, mixed and repeated connectors and optional brackets") {
    for {
      connectors <- Seq(Nil, List(false -> false), List(true -> true), List(true -> false, false -> true))
      extraWidth <- Seq(0.0, 25.0)
      bracket <- Seq(false, true)
    } {
      val bounds = Bounds(origin, Dimension(30.0 * connectors.size + extraWidth, 40.0))
      val path = paths.buildControlFlowBackgroundMultipleSize(bounds, connectors, bracket)
      assertClosed(path)
      // Connectors protrude beyond the allocated row; the body must still span its height.
      assert(path.bounds.height >= bounds.height && path.bounds.height <= bounds.height + 10.0)
      assert(path.bounds.width >= bounds.width)
    }
  }

  test("start and stop caps handle both minimum and stretched rows") {
    for { width <- Seq(30.0, 100.0); height <- Seq(5.0, 40.0) } {
      val bounds = Bounds(origin, Dimension(width, height))
      assertClosed(paths.buildControlFlowStart(bounds))
      assertClosed(paths.buildControlFlowStop(bounds))
      assertClosed(paths.buildControlFlowStop(bounds, connectorBottom = true))
    }
  }

  test("decoration orientation does not alter its paint or layout size") {
    val paints = BlockRenderingConfig().paints
    val kinds = Seq(FlowDecorationKind.StartTriangle, FlowDecorationKind.SplitSymbol,
      FlowDecorationKind.UnionSymbol(true), FlowDecorationKind.UnionSymbol(false)) ++
      (for { direction <- Seq(false, true); active <- Seq(false, true) } yield
        FlowDecorationKind.UpDownArrow(direction, active)) ++
      (for { direction <- Seq(false, true); active <- Seq(false, true) } yield
        FlowDecorationKind.LeftRightArrow(direction, active)) ++
      Seq(FlowDecorationKind.DataArrow(false), FlowDecorationKind.DataArrow(true))
    kinds.foreach { kind =>
      val size = kind.size(5.0)
      assert(size.width > 0 && size.height > 0)
      assert(kind.path(origin, 5.0).pathPoints.nonEmpty)
      val expected = kind match {
        case FlowDecorationKind.UpDownArrow(_, false) | FlowDecorationKind.LeftRightArrow(_, false) => paints.inactiveDecoration
        case FlowDecorationKind.SplitSymbol | FlowDecorationKind.UnionSymbol(true) => paints.flowSymbol
        case FlowDecorationKind.UnionSymbol(false) => paints.inactiveFlowSymbol
        case _ => paints.activeDecoration
      }
      assertEquals(kind.paint(paints), expected)
    }
  }
}
