package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.{Bounds, ConvexHull, Dimension, Point}
import it.evadid.homepage.webElements.basic.DrawingPointer
import org.scalajs.dom

/** A figure of a few large points at the places a picture has them (y downwards), for workbook tasks about groups of
  * points: coordinates have no meaning beyond the distances seen, so there are no axes. Large data sets with axes are
  * drawn by [[ClusterPlot]], whose looks and colours the points share.
  */
object PointFigure {
  val PointRadius = 11.0
  private val Margin = 36.0

  /** The part of the picture shown: all `points` with a margin. */
  private def frame(points: Seq[Point[Double]]): Bounds[Double] = {
    val bounds = Bounds.thatContainsAll(points)
    Bounds(bounds.startPoint - Point(Margin, Margin), Dimension(bounds.width + 2 * Margin, bounds.height + 2 * Margin))
  }

  /** The figure that holds all `points`, with `content` drawn in their coordinates. */
  def apply(points: Seq[Point[Double]], content: Modifier[SvgElement]*): SvgElement = {
    val shown = frame(points)
    svg.svg(svg.cls := "point-figure", svg.viewBox := s"${shown.startPoint.x} ${shown.startPoint.y} ${shown.width} ${shown.height}",
      svg.style := s"--point-figure-ratio: ${shown.width / shown.height}", content)
  }

  /** The place of `event` in the coordinates of the `figure` of `points`, as large as the page shows it. */
  def at(event: dom.MouseEvent, figure: dom.Element, points: Seq[Point[Double]]): Point[Double] = {
    val shown = frame(points)
    DrawingPointer.of(event, figure, shown.width, shown.height).at + shown.startPoint
  }

  /** A point in the colour of its cluster, or grey without one. */
  def point(at: Point[Double], cluster: Signal[Option[Int]]): SvgElement =
    svg.circle(svg.cls <-- cluster.map(pointClass), svg.cx := at.x.toString, svg.cy := at.y.toString, svg.r := PointRadius.toString)

  def pointClass(cluster: Option[Int]): String = s"cluster-plot__point ${cluster.fold("cluster-plot__point--none")(colorClass)}"

  def colorClass(cluster: Int): String = s"cluster-color-$cluster"

  /** The area around `members`, the points of `cluster` in the drawing's coordinates. */
  def hull(members: Seq[Point[Double]], cluster: Int): SvgElement = svg.polygon(svg.cls := s"cluster-plot__hull ${colorClass(cluster)}",
    svg.points := ConvexHull.of(members).map(p => s"${p.x},${p.y}").mkString(" "))
}
