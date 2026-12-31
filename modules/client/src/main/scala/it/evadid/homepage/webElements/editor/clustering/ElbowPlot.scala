package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*

/** The elbow curve: the WCSS of a converged run for each k, the answer's k (`current`) marked. */
object ElbowPlot {
  private val Width = 300.0
  private val Height = 150.0
  private val Margin = 24.0

  def apply(points: Seq[(Int, Double)], current: Int): SvgElement = {
    val maxK = points.map(_._1).maxOption.getOrElse(1).max(2)
    val maxWcss = points.map(_._2).maxOption.filter(_ > 0).getOrElse(1.0)
    def x(k: Int): Double = Margin + (k - 1).toDouble / (maxK - 1) * (Width - 2 * Margin)
    def y(wcss: Double): Double = Height - Margin - wcss / maxWcss * (Height - 2 * Margin)
    svg.svg(svg.viewBox := s"0 0 $Width $Height", svg.cls := "cluster-elbow",
      svg.polyline(svg.cls := "cluster-elbow__axes", svg.points := s"$Margin,${Margin / 2} $Margin,${Height - Margin} ${Width - Margin / 2},${Height - Margin}"),
      svg.polyline(svg.cls := "cluster-elbow__curve", svg.points := points.map((k, w) => s"${x(k)},${y(w)}").mkString(" ")),
      points.map((k, w) => svg.g(
        svg.circle(svg.cls := (if k == current then "cluster-elbow__point cluster-elbow__point--current" else "cluster-elbow__point"),
          svg.cx := x(k).toString, svg.cy := y(w).toString, svg.r := (if k == current then "5" else "3.5"),
          svg.titleTag(s"k = $k: ${ClusterLabEditor.format(w)}")),
        svg.text(svg.cls := "cluster-elbow__tick", svg.x := x(k).toString, svg.y := (Height - Margin + 14).toString, svg.textAnchor := "middle", k.toString))))
  }
}
