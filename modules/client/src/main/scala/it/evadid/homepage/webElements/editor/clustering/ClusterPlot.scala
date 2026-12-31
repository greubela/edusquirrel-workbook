package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.{ConvexHull, Point}
import it.evadid.workbook.interactions.clustering.{CenterClustering, ClusterData, Clustering, DistanceRule}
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

  /** A square of data coordinates to draw. */
  final case class View(low: Point[Double], span: Double) {
    def x(value: Double): Double = Margin + (value - low.x) / span * (Size - 2 * Margin)
    def y(value: Double): Double = Size - Margin - (value - low.y) / span * (Size - 2 * Margin)
    def at(px: Double, py: Double): Point[Double] =
      Point(low.x + (px - Margin) / (Size - 2 * Margin) * span, low.y + (Size - Margin - py) / (Size - 2 * Margin) * span)
    /** The data distance one unit of the drawing covers. */
    def perPixel: Double = span / (Size - 2 * Margin)
  }

  /** The square that shows `all` points with a margin. */
  def view(all: Seq[Point[Double]]): View = {
    if all.isEmpty then View(Point(-10, -10), 20) else {
      val (minX, maxX, minY, maxY) = (all.map(_.x).min, all.map(_.x).max, all.map(_.y).min, all.map(_.y).max)
      val span = (maxX - minX).max(maxY - minY).max(1e-9) * 1.08
      View(Point((minX + maxX - span) / 2, (minY + maxY - span) / 2), span)
    }
  }

  /** The distance between grid lines: 1, 2 or 5 times a power of ten, about a tenth of `span`. */
  private def gridStep(span: Double): Double = {
    val rough = span / 10
    val power = math.pow(10, math.floor(math.log10(rough)))
    Seq(1.0, 2.0, 5.0, 10.0).map(_ * power).find(_ >= rough).getOrElse(10 * power)
  }

  /** A coordinate or a figure with at most four significant digits. */
  def number(value: Double): String = BigDecimal(value).round(new java.math.MathContext(4)).bigDecimal.stripTrailingZeros.toPlainString

  /** `data` drawn in the square `view`; `withCenters` marks the centres as rings with a cross. */
  def apply(data: ClusterData, view: View, clustering: Signal[Option[Clustering]], distance: DistanceRule, withCenters: Boolean,
      display: Signal[Display], clicked: Signal[Option[Click]]): SvgElement = {
    val clusters = clustering.map(_.fold(data.points.map(_ => None))(_.clusters))
    svg.svg(svg.viewBox := s"0 0 $Size $Size", svg.cls := "cluster-plot", svg.cls("cluster-plot--clickable") <-- clicked.map(_.nonEmpty),
      onClick.compose(_.withCurrentValueOf(clicked)) --> ((event, click) => click.foreach { handle =>
        val box = event.currentTarget.asInstanceOf[dom.Element].getBoundingClientRect()
        handle(view.at((event.clientX - box.left) / box.width * Size, (event.clientY - box.top) / box.height * Size), view.perPixel * Size / box.width)
      }),
      svg.g(children <-- display.map(d => axes(data, view, d)).distinct),
      child <-- display.map(_.regions).distinct.combineWith(clustering).map((on, found) =>
        found.filter(_.centers.nonEmpty && on).fold(svg.g())(c => regionImage(c.centers, view, distance))),
      svg.g(children <-- display.map(_.hulls).distinct.combineWith(clustering).map((on, found) => found.filter(_ => on).toSeq.flatMap(
        _.members(data.points).zipWithIndex.map((members, i) => svg.polygon(svg.cls := s"cluster-plot__hull cluster-color-$i",
          svg.points := ConvexHull.of(members).map(p => s"${view.x(p.x)},${view.y(p.y)}").mkString(" ")))))),
      svg.g(data.points.zipWithIndex.map((p, i) => svg.circle(
        svg.cls <-- clusters.map(all => s"cluster-plot__point ${all(i).fold("cluster-plot__point--none")(c => s"cluster-color-$c")}"),
        svg.cx := view.x(p.x).toString, svg.cy := view.y(p.y).toString, svg.r := "3.5"))),
      svg.g(children <-- clustering.map(_.filter(_ => withCenters).toSeq.flatMap(
        _.centers.zipWithIndex.map((p, i) => center(view.x(p.x), view.y(p.y), i))))))
  }

  private def axes(data: ClusterData, v: View, display: Display): Seq[SvgElement] = {
    val step = gridStep(v.span)
    val (fromX, fromY) = (math.ceil(v.low.x / step) * step, math.ceil(v.low.y / step) * step)
    val xs = Iterator.iterate(fromX)(_ + step).takeWhile(_ <= v.low.x + v.span).toSeq
    val ys = Iterator.iterate(fromY)(_ + step).takeWhile(_ <= v.low.y + v.span).toSeq
    val (left, right, top, bottom) = (Margin, Size - Margin, Margin, Size - Margin)
    def isAxis(value: Double): Boolean = value.abs < step / 1e6
    def lineClass(value: Double): String = if isAxis(value) then "cluster-plot__axis" else "cluster-plot__grid"
    val vertical = xs.filter(display.grid || isAxis(_)).map(x => svg.line(svg.cls := lineClass(x),
      svg.x1 := v.x(x).toString, svg.x2 := v.x(x).toString, svg.y1 := top.toString, svg.y2 := bottom.toString))
    val horizontal = ys.filter(display.grid || isAxis(_)).map(y => svg.line(svg.cls := lineClass(y),
      svg.y1 := v.y(y).toString, svg.y2 := v.y(y).toString, svg.x1 := left.toString, svg.x2 := right.toString))
    val ticks = if !display.ticks then Nil else
      xs.map(x => svg.text(svg.cls := "cluster-plot__tick", svg.x := v.x(x).toString, svg.y := (bottom + 14).toString, svg.textAnchor := "middle", number(x))) ++
        ys.map(y => svg.text(svg.cls := "cluster-plot__tick", svg.x := (left - 4).toString, svg.y := (v.y(y) + 4).toString, svg.textAnchor := "end", number(y)))
    val names = if !display.names then Nil else Seq(
      svg.text(svg.cls := "cluster-plot__label", svg.x := right.toString, svg.y := (bottom + 30).toString, svg.textAnchor := "end", data.xLabel),
      svg.text(svg.cls := "cluster-plot__label", svg.x := left.toString, svg.y := (top - 12).toString, svg.textAnchor := "start", data.yLabel))
    vertical ++ horizontal ++ ticks ++ names
  }

  private def center(x: Double, y: Double, index: Int): SvgElement = svg.g(svg.cls := s"cluster-plot__center cluster-color-$index",
    svg.circle(svg.cx := x.toString, svg.cy := y.toString, svg.r := "10"),
    svg.path(svg.d := s"M${x - 4.5} ${y - 4.5}L${x + 4.5} ${y + 4.5}M${x - 4.5} ${y + 4.5}L${x + 4.5} ${y - 4.5}"))

  /** The regions nearest to each centre, as a small image in the centres' colours, which the browser scales up. */
  private def regionImage(centers: Seq[Point[Double]], v: View, distance: DistanceRule): SvgElement = {
    val canvas = dom.document.createElement("canvas").asInstanceOf[dom.html.Canvas]
    canvas.width = RegionResolution
    canvas.height = RegionResolution
    val context = canvas.getContext("2d").asInstanceOf[dom.CanvasRenderingContext2D]
    val colors = centers.indices.map(i => dom.window.getComputedStyle(dom.document.documentElement).getPropertyValue(s"--cluster-color-$i").trim)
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
