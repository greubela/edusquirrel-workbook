package it.evadid.core.datastructures.vectorShapes

import it.evadid.core.datastructures.geometry.{AspectRatio, Dimension, Point}
import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeCompositeControl
import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeCompositeControl.*
import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeElement.{AppElementDimensioned, AppElementMeasured, AppElementPositioned}
import it.evadid.core.datastructures.vectorShapes.abstractions.DrawingRoutine.DrawingRoutineRelativeToMaxDim
import it.evadid.core.datastructures.vectorShapes.config.{AppShapeElementConfig, AppShapeRenderingConfig}
import it.evadid.core.datastructures.vectorShapes.helper.{AlignmentInParent, RenderingDimension}
import it.evadid.core.datastructures.vectorShapes.svg.SvgPathBuilderRelativeCoords
import it.evadid.core.util.logging.Logger

/** Minimal shapes for rendering tests: a rectangle, a circle and a left-to-right row of children. */
object TestShapes {

  case class TestRectangle[T: Fractional]() extends DrawingRoutineRelativeToMaxDim[T] {
    override def draw(logger: Logger, builder: SvgPathBuilderRelativeCoords[T]): SvgPathBuilderRelativeCoords[T] =
      builder.lineToRel(100, 0).lineToRel(0, 100).lineToRel(-100, 0).lineToRel(0, -100)

    override def hasDesiredAspectRatio: Option[AspectRatio] = None
  }

  case class TestCircle[T: Fractional]() extends DrawingRoutineRelativeToMaxDim[T] {
    override def draw(logger: Logger, builder: SvgPathBuilderRelativeCoords[T]): SvgPathBuilderRelativeCoords[T] =
      builder.moveToRel(0, 50)
        .arcToRel(50, 50, 100, 0, 180, true, false)
        .arcToRel(50, 50, -100, 0, 180, true, false)

    override def hasDesiredAspectRatio: Option[AspectRatio] = Some(AspectRatio(1, 1))
  }

  case class TestRow[T: Fractional](alignment: AlignmentInParent) extends AppShapeCompositeControl[T] {
    override def calculateMyMinimumDimension(children: List[AppElementMeasured[T]], compositionConfig: AppShapeElementConfig[T], renderingConfig: AppShapeRenderingConfig[T]): RenderingDimension[T] = {
      val N = summon[Fractional[T]]
      val gapWidth = N.times(renderingConfig.gapBetweenConsecutiveShapes.width, N.fromInt(math.max(0, children.size - 1)))
      val raw = Dimension(N.plus(children.map(_.minimumDimension.fullDimension.width).foldLeft(N.fromInt(0))(N.plus), gapWidth),
        children.map(_.minimumDimension.fullDimension.height).foldLeft(N.fromInt(0))(N.max))
      RenderingDimension.fromRawDimensionAndConfig(raw, compositionConfig, renderingConfig)
    }

    override def calculateChildrenDimensions(children: List[AppElementMeasured[T]], myRenderingSize: RenderingDimension[T], compositionConfig: AppShapeElementConfig[T], renderingConfig: AppShapeRenderingConfig[T]): List[AppElementDimensioned[T]] =
      dimensionChildrenAtMinimum(children)

    override def calculateChildrenPositions(children: List[AppElementDimensioned[T]], myRenderingSize: RenderingDimension[T], compositionConfig: AppShapeElementConfig[T], renderingConfig: AppShapeRenderingConfig[T]): List[AppElementPositioned[T]] = {
      val N = summon[Fractional[T]]
      val starts = children.scanLeft(N.fromInt(0))((x, child) =>
        N.plus(N.plus(x, child.adjustedRenderingSize.fullDimension.width), renderingConfig.gapBetweenConsecutiveShapes.width))
      children.zip(starts).map { (child, x) =>
        val aligned = calculateOffset(myRenderingSize.rawDimension, child.adjustedRenderingSize.fullDimension, alignment)
        positionChild(child, Point(x, aligned.y))
      }
    }

    override def desiredAspectRatioAndAlignment: Option[(AspectRatio, AlignmentInParent)] = None
  }
}
