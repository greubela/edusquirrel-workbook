package it.evadid.core.datastructures.vectorShapes.config

import it.evadid.core.datastructures.geometry.Dimension

case class AppShapeRenderingConfig[T: Fractional](
    defaultPadding: Dimension[T],
    defaultGapBetweenElements: Dimension[T],
    gapBetweenConsecutiveShapes: Dimension[T],
)

object AppShapeRenderingConfig {

  val defaultDouble: AppShapeRenderingConfig[Double] = new AppShapeRenderingConfig[Double](
    defaultPadding = Dimension[Double](2, 3),
    defaultGapBetweenElements = Dimension[Double](10, 15),
    gapBetweenConsecutiveShapes = Dimension[Double](20, 25),
  )

}
