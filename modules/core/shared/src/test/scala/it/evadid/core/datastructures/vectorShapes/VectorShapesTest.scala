package it.evadid.core.datastructures.vectorShapes

import munit.FunSuite
import it.evadid.core.datastructures.geometry.{Bounds, Dimension, Point}
import it.evadid.core.datastructures.vectorShapes.abstractions.AppShapeElement.AppShapeComposition
import it.evadid.core.datastructures.vectorShapes.atomar.AppShapeDrawingRoutineElement
import it.evadid.core.datastructures.vectorShapes.config.{AppShapeElementConfig, AppShapeRenderingConfig}
import it.evadid.core.datastructures.vectorShapes.helper.AlignmentInParent
import it.evadid.core.datastructures.vectorShapes.TestShapes.*
import it.evadid.core.datastructures.matrix.Matrix

class VectorShapesTest extends FunSuite {
  private val renderingConfig = AppShapeRenderingConfig.defaultDouble.copy(
    defaultPadding = Dimension(2.0, 3.0),
    gapBetweenConsecutiveShapes = Dimension(5.0, 7.0)
  )
  private val shapeConfig = AppShapeElementConfig.EvaShapeConfigDefault[Double]

  private def rectangle(width: Double, height: Double) =
    AppShapeDrawingRoutineElement(TestRectangle[Double](), shapeConfig, Some(Dimension(width, height)))

  test("an atomic shape renders inside rather than beyond its padding") {
    val rendered = rectangle(10, 20).renderWithMinimumDimension(renderingConfig)

    assertEquals(rendered.myBounds, Bounds(Point(2.0, 3.0), Dimension(10.0, 20.0)))
  }

  test("explicit bounds preserve their origin and reserve padding for shape content") {
    val rendered = rectangle(1, 1).renderComposition(
      renderingConfig,
      Bounds(Point(100.0, 200.0), Dimension(50.0, 40.0))
    )

    assertEquals(rendered.myBounds, Bounds(Point(102.0, 203.0), Dimension(48.0, 37.0)))
  }

  test("bounds smaller than padding are rejected instead of producing negative dimensions") {
    intercept[IllegalArgumentException] {
      rectangle(1, 1).renderComposition(
        renderingConfig,
        Bounds(Point(10.0, 20.0), Dimension(1.0, 2.0))
      )
    }
  }

  test("negative atomic minimum dimensions are rejected") {
    intercept[IllegalArgumentException] {
      rectangle(-1, 10).renderWithMinimumDimension(renderingConfig)
    }
  }

}
