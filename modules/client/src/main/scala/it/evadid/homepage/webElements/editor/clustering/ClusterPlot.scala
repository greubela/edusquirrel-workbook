package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.{ConvexHull, Point}
import it.evadid.core.datastructures.number.DecimalText
import it.evadid.homepage.webElements.basic.{CssColors, DrawingPointer}
import it.evadid.workbook.interactions.clustering.{CenterClustering, ClusterData, ClusterView, Clustering, DistanceRule}
import org.scalajs.dom

/** A data set drawn as an SVG: its points on a grid with equal scale on both axes, so that distances look as they are
  * computed. With a `clustering`, each point takes the colour of its cluster; `display` chooses what else shows.
  */
object ClusterPlot {
  private val Size = 600.0
  private val Margin = 36.0
  private val RegionResolution = 240

  /** What shows beside the points: the area nearest to each centre (its Voronoi region) and the convex hull of each
    * cluster; the grid, the numbers along the axes and the axes' names.
    */
  final case class Display(regions: Boolean = true, hulls: Boolean = false, grid: Boolean = true, ticks: Boolean = true, names: Boolean = true)

  /** What a click does: it receives the data coordinates and how far one pixel reaches there, so that it can find what
    * was hit.
    */
  type Click = (Point[Double], Double) => Unit

  /** Where the drawing puts the data coordinates `view` shows. */
  private final case class Frame(view: ClusterView) {
    private val inner = Size - 2 * Margin

    def x(value: Double): Double = Margin + (value - view.low.x) / view.span * inner
    def y(value: Double): Double = Size - Margin - (value - view.low.y) / view.span * inner
    def at(px: Double, py: Double): Point[Double] =
      Point(view.low.x + (px - Margin) / inner * view.span, view.low.y + (Size - Margin - py) / inner * view.span)

    /** The data distance one unit of the drawing covers. */
    def perPixel: Double = view.span / inner
  }

  /** A coordinate or a figure with at most four significant digits. */
  def number(value: Double): String = DecimalText(BigDecimal(value).round(new java.math.MathContext(4)))

  /** `data` drawn in the square `shown`; `withCenters` marks the centres as rings with a cross and
    * can show their regions, which only an assignment to the nearest centre has. */
  def apply(data: ClusterData, shown: ClusterView, clustering: Signal[Option[Clustering]], distance: DistanceRule, withCenters: Boolean,
      display: Signal[Display], clicked: Signal[Option[Click]]): SvgElement = {
    val view = Frame(shown)
    val clusters = clustering.map(_.fold(data.points.map(_ => None))(_.clusters))
    svg.svg(svg.viewBox := s"0 0 $Size $Size", svg.cls := "cluster-plot", svg.cls("cluster-plot--clickable") <-- clicked.map(_.nonEmpty),
      onClick.compose(_.withCurrentValueOf(clicked)) --> ((event, click) => click.foreach { handle =>
        val pointer = DrawingPointer.of(event, event.currentTarget.asInstanceOf[dom.Element], Size, Size)
        handle(view.at(pointer.at.x, pointer.at.y), view.perPixel * pointer.perPixel)
      }),
      svg.g(children <-- display.map(d => axes(data, view, d)).distinct),
      child <-- display.map(_.regions).distinct.combineWith(clustering).map((on, found) =>
        found.filter(_.centers.nonEmpty && withCenters && on).fold(svg.g())(c => regionImage(c.centers, view, distance))),
      svg.g(children <-- display.map(_.hulls).distinct.combineWith(clustering).map((on, found) => found.filter(_ => on).toSeq.flatMap(
        _.members(data.points).zipWithIndex.map((members, i) => svg.polygon(svg.cls := s"cluster-plot__hull cluster-color-$i",
          svg.points := ConvexHull.of(members).map(p => s"${view.x(p.x)},${view.y(p.y)}").mkString(" ")))))),
      svg.g(data.points.zipWithIndex.map((p, i) => svg.circle(
        svg.cls <-- clusters.map(all => s"cluster-plot__point ${all(i).fold("cluster-plot__point--none")(c => s"cluster-color-$c")}"),
        svg.cx := view.x(p.x).toString, svg.cy := view.y(p.y).toString, svg.r := "3.5"))),
      svg.g(children <-- clustering.map(_.filter(_ => withCenters).toSeq.flatMap(
        _.centers.zipWithIndex.map((p, i) => center(view.x(p.x), view.y(p.y), i))))))
  }

  private def axes(data: ClusterData, v: Frame, display: Display): Seq[SvgElement] = {
    val (xs, ys) = (v.view.xTicks, v.view.yTicks)
    val (left, right, top, bottom) = (Margin, Size - Margin, Margin, Size - Margin)
    def lineClass(value: Double): String = if value == 0 then "cluster-plot__axis" else "cluster-plot__grid"
    val vertical = xs.filter(display.grid || _ == 0).map(x => svg.line(svg.cls := lineClass(x),
      svg.x1 := v.x(x).toString, svg.x2 := v.x(x).toString, svg.y1 := top.toString, svg.y2 := bottom.toString))
    val horizontal = ys.filter(display.grid || _ == 0).map(y => svg.line(svg.cls := lineClass(y),
      svg.y1 := v.y(y).toString, svg.y2 := v.y(y).toString, svg.x1 := left.toString, svg.x2 := right.toString))
    val ticks = if !display.ticks then Nil else
      xs.map(x => svg.text(svg.cls := "cluster-plot__tick", svg.x := v.x(x).toString, svg.y := (bottom + 14).toString, svg.textAnchor := "middle", v.view.tickText(x))) ++
        ys.map(y => svg.text(svg.cls := "cluster-plot__tick", svg.x := (left - 4).toString, svg.y := (v.y(y) + 4).toString, svg.textAnchor := "end", v.view.tickText(y)))
    val names = if !display.names then Nil else Seq(
      svg.text(svg.cls := "cluster-plot__label", svg.x := right.toString, svg.y := (bottom + 30).toString, svg.textAnchor := "end", data.xLabel),
      svg.text(svg.cls := "cluster-plot__label", svg.x := left.toString, svg.y := (top - 12).toString, svg.textAnchor := "start", data.yLabel))
    vertical ++ horizontal ++ ticks ++ names
  }

  private def center(x: Double, y: Double, index: Int): SvgElement = svg.g(svg.cls := s"cluster-plot__center cluster-color-$index",
    svg.circle(svg.cx := x.toString, svg.cy := y.toString, svg.r := "10"),
    svg.path(svg.d := s"M${x - 4.5} ${y - 4.5}L${x + 4.5} ${y + 4.5}M${x - 4.5} ${y + 4.5}L${x + 4.5} ${y - 4.5}"))

  /** The regions nearest to each centre, as a small image in the centres' colours, which the browser scales up. */
  private def regionImage(centers: Seq[Point[Double]], v: Frame, distance: DistanceRule): SvgElement = {
    val canvas = dom.document.createElement("canvas").asInstanceOf[dom.html.Canvas]
    canvas.width = RegionResolution
    canvas.height = RegionResolution
    val context = canvas.getContext("2d").asInstanceOf[dom.CanvasRenderingContext2D]
    val colors = CssColors.clusterColors(centers.size).map(_.toHex())
    val inner = Size - 2 * Margin
    for (row <- 0 until RegionResolution; column <- 0 until RegionResolution) {
      val p = v.at(Margin + (column + 0.5) / RegionResolution * inner, Margin + (row + 0.5) / RegionResolution * inner)
      CenterClustering.nearest(p, centers, distance).foreach { i =>
        context.fillStyle = colors(i)
        context.fillRect(column, row, 1, 1)
      }
    }
    svg.image(svg.cls := "cluster-plot__regions", svg.x := Margin.toString, svg.y := Margin.toString, svg.width := inner.toString,
      svg.height := inner.toString, svg.preserveAspectRatio := "none", svg.href := canvas.toDataURL("image/png"))
  }
}
