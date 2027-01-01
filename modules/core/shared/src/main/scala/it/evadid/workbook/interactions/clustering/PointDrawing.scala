package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.Point

/** What a drawing of points in a plane shows. Everything beside the points is left out unless it is given, and each part
  * holds what only makes sense with it, so that all of them combine freely.
  *
  * @param shown the part of the plane the drawing shows; y runs upwards
  * @param pointRadius how large the points are, in the drawing's own units ([[PointDrawing.width]]); lines and areas
  *                    around points grow with it
  * @param hulls whether an area in its colour lies around the points of each group
  */
final case class PointDrawing(points: Seq[DrawnPoint], shown: ClusterView, pointRadius: Double, axes: Option[DrawnAxes] = None,
    hulls: Boolean = false, centers: Option[DrawnCenters] = None, newPoint: Option[NewPoint] = None)

object PointDrawing {
  /** The width of every drawing in its own units. */
  val width: Double = 600

  /** The radius of points in a data set of many, and in a figure of few. */
  val smallRadius: Double = 3.5
  val largeRadius: Double = 7
}

/** A point in the cluster colour of its `group`, or grey without one, with a `number` on it if there is one. */
final case class DrawnPoint(at: Point[Double], group: Option[Int], number: Option[Int] = None)

/** The axes with their names; the grid, the numbers along the axes and the names can each be hidden. */
final case class DrawnAxes(xLabel: String, yLabel: String, grid: Boolean, ticks: Boolean, names: Boolean)

/** The centres of the groups in the order of the groups, and the area nearest to each (its Voronoi region) by the
  * distance `regions`, if they show.
  */
final case class DrawnCenters(at: Seq[Point[Double]], regions: Option[DistanceRule])

/** A point that is assigned to `group`, or to none, by its nearest `neighbours`, the farthest last: lines lead to them,
  * and a circle just holds them all.
  */
final case class NewPoint(at: Point[Double], group: Option[Int], neighbours: Seq[Point[Double]])
