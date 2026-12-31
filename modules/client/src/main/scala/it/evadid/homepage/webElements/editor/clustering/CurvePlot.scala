package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*

/** A figure of the clustering for each number of clusters as a curve, such as the elbow curve, the shown k (`current`)
  * marked.
  */
object CurvePlot {
  private val Width = 300.0
  private val Height = 150.0
  private val Margin = 24.0

  def apply(points: Seq[(Int, Double)], current: Signal[Int]): SvgElement = {
    val (firstK, lastK) = (points.map(_._1).minOption.getOrElse(1), points.map(_._1).maxOption.getOrElse(2))
    val low = points.map(_._2).minOption.getOrElse(0.0).min(0)
    val span = Some(points.map(_._2).maxOption.getOrElse(1.0).max(0) - low).filter(_ > 0).getOrElse(1.0)
    def x(k: Int): Double = Margin + (k - firstK).toDouble / (lastK - firstK).max(1) * (Width - 2 * Margin)
    def y(value: Double): Double = Height - Margin - (value - low) / span * (Height - 2 * Margin)
    svg.svg(svg.viewBox := s"0 0 $Width $Height", svg.cls := "cluster-curve",
      svg.polyline(svg.cls := "cluster-curve__axes", svg.points := s"$Margin,${Margin / 2} $Margin,${y(0)} ${Width - Margin / 2},${y(0)}"),
      svg.polyline(svg.cls := "cluster-curve__line", svg.points := points.map((k, value) => s"${x(k)},${y(value)}").mkString(" ")),
      points.map((k, value) => svg.g(
        svg.circle(svg.cls := "cluster-curve__point", svg.cls("cluster-curve__point--current") <-- current.map(_ == k),
          svg.cx := x(k).toString, svg.cy := y(value).toString, svg.r := "4", svg.titleTag(s"k = $k: ${ClusterPlot.number(value)}")),
        svg.text(svg.cls := "cluster-curve__tick", svg.x := x(k).toString, svg.y := (Height - 8).toString, svg.textAnchor := "middle", k.toString))))
  }
}
