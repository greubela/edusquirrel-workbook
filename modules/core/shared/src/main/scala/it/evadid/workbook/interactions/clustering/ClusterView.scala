package it.evadid.workbook.interactions.clustering

import it.evadid.core.datastructures.geometry.{Bounds, Point}
import it.evadid.core.datastructures.number.DecimalText

/** The square of data coordinates a drawing of points shows, from `low` on `span` wide and high. */
final case class ClusterView(low: Point[Double], span: Double) {
  def contains(point: Point[Double]): Boolean =
    point.x >= low.x && point.x <= low.x + span && point.y >= low.y && point.y <= low.y + span

  /** The distance between grid lines: 1, 2 or 5 times a power of ten, about a tenth of the span. */
  val gridStep: Double = {
    val rough = span / 10
    val power = math.pow(10, math.floor(math.log10(rough)))
    Seq(1.0, 2.0, 5.0).map(_ * power).find(_ >= rough).getOrElse(10 * power)
  }

  /** `tick`, one of the multiples of the grid step, with as many decimals as the step has. */
  def tickText(tick: Double): String =
    DecimalText(BigDecimal(tick).setScale((-math.floor(math.log10(gridStep * 1.5)).toInt).max(0), BigDecimal.RoundingMode.HALF_UP))

  def xTicks: Seq[Double] = ticks(low.x)

  def yTicks: Seq[Double] = ticks(low.y)

  /** The multiples of the grid step from `from` on, each computed on its own, so that zero is exactly zero. */
  private def ticks(from: Double): Seq[Double] =
    (math.ceil(from / gridStep).toLong to math.floor((from + span) / gridStep).toLong).map(_ * gridStep)

  /** The view of `after`, which `before` became: this one while only one point was added or removed inside it, so that a
    * drawing stays in place while points are clicked, else one fitted to `after`.
    */
  def following(before: Seq[Point[Double]], after: Seq[Point[Double]]): ClusterView =
    if before.diff(after).size + after.diff(before).size <= 1 && after.forall(contains) then this else ClusterView.of(after)
}

object ClusterView {
  /** The span where the points have none. */
  private val defaultSpan = 20.0

  /** The view of all `points` with a margin; around the origin without points. */
  def of(points: Seq[Point[Double]]): ClusterView = {
    val bounds = Bounds.thatContainsAll(points)
    val span = Some(bounds.width.max(bounds.height) * 1.08).filter(_ > 0).getOrElse(defaultSpan)
    ClusterView(Point(bounds.centerX - span / 2, bounds.centerY - span / 2), span)
  }
}
