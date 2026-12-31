package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.Point
import it.evadid.workbook.interactions.clustering.{ClusterData, DistanceRule, KMeans}
import org.scalajs.dom

/** A data set drawn as an SVG: its points on a grid with equal scale on both axes, so that distances look as they are
  * computed. With `colored`, each point takes the colour of its nearest centre and the centres show as rings with a
  * cross; `regions` tints the area nearest to each centre (its Voronoi region). `clicked` receives the data coordinates
  * of a click and how far one pixel reaches there, so that the owner can find what was hit.
  */
object ClusterPlot {
  private val Size = 600.0
  private val Margin = 36.0
  private val RegionResolution = 120

  /** The square of data coordinates the plot shows: the points and centres, with a margin. */
  final case class View(low: Point[Double], span: Double) {
    def x(value: Double): Double = Margin + (value - low.x) / span * (Size - 2 * Margin)
    def y(value: Double): Double = Size - Margin - (value - low.y) / span * (Size - 2 * Margin)
    def at(px: Double, py: Double): Point[Double] =
      Point(low.x + (px - Margin) / (Size - 2 * Margin) * span, low.y + (Size - Margin - py) / (Size - 2 * Margin) * span)
    /** The data distance one unit of the drawing covers. */
    def perPixel: Double = span / (Size - 2 * Margin)
  }

  def view(data: ClusterData, centers: Seq[Point[Double]]): View = {
    val all = data.points ++ centers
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

  private def number(value: Double): String = BigDecimal(value).round(new java.math.MathContext(4)).bigDecimal.stripTrailingZeros.toPlainString

  def apply(data: Signal[ClusterData], centers: Signal[Seq[Point[Double]]], distance: Signal[DistanceRule], colored: Boolean,
      regions: Signal[Boolean], clicked: Option[(Point[Double], Double) => Unit]): SvgElement = {
    val shown = data.combineWith(centers).map((d, c) => (d, c, view(d, c)))
    val assigned = shown.combineWith(distance).map((d, c, v, rule) => (d, c, v, if colored then KMeans.assign(d.points, c, rule) else d.points.map(_ => None)))
    val current = Var(View(Point(-10, -10), 20))
    svg.svg(svg.viewBox := s"0 0 $Size $Size", svg.cls := "cluster-plot", svg.cls("cluster-plot--clickable") := clicked.nonEmpty,
      shown.map(_._3) --> current.writer,
      clicked.toSeq.map(handle => onClick --> (event => {
        val box = event.currentTarget.asInstanceOf[dom.Element].getBoundingClientRect()
        val v = current.now()
        handle(v.at((event.clientX - box.left) / box.width * Size, (event.clientY - box.top) / box.height * Size), v.perPixel * Size / box.width)
      })),
      children <-- shown.map((d, c, v) => grid(d, v)),
      child <-- (if colored then regions.combineWith(shown, distance).map { case (on, (d, c, v), rule) =>
        if on && c.nonEmpty then regionImage(c, v, rule) else svg.g() } else Val(svg.g())),
      svg.g(children <-- assigned.map((d, _, v, clusters) => d.points.zip(clusters).map((p, cluster) =>
        svg.circle(svg.cls := s"cluster-plot__point ${cluster.fold("cluster-plot__point--none")(i => s"cluster-color-$i")}",
          svg.cx := v.x(p.x).toString, svg.cy := v.y(p.y).toString, svg.r := "3.5")))),
      svg.g(children <-- (if colored then shown.map((_, c, v) => c.zipWithIndex.map((p, i) => center(v.x(p.x), v.y(p.y), i))) else Val(Nil))))
  }

  private def grid(data: ClusterData, v: View): Seq[SvgElement] = {
    val step = gridStep(v.span)
    val (fromX, fromY) = (math.ceil(v.low.x / step) * step, math.ceil(v.low.y / step) * step)
    val xs = Iterator.iterate(fromX)(_ + step).takeWhile(_ <= v.low.x + v.span).toSeq
    val ys = Iterator.iterate(fromY)(_ + step).takeWhile(_ <= v.low.y + v.span).toSeq
    val (left, right, top, bottom) = (Margin, Size - Margin, Margin, Size - Margin)
    xs.map(x => svg.line(svg.cls := (if x.abs < step / 1e6 then "cluster-plot__axis" else "cluster-plot__grid"),
        svg.x1 := v.x(x).toString, svg.x2 := v.x(x).toString, svg.y1 := top.toString, svg.y2 := bottom.toString)) ++
      ys.map(y => svg.line(svg.cls := (if y.abs < step / 1e6 then "cluster-plot__axis" else "cluster-plot__grid"),
        svg.y1 := v.y(y).toString, svg.y2 := v.y(y).toString, svg.x1 := left.toString, svg.x2 := right.toString)) ++
      xs.map(x => svg.text(svg.cls := "cluster-plot__tick", svg.x := v.x(x).toString, svg.y := (bottom + 14).toString, svg.textAnchor := "middle", number(x))) ++
      ys.map(y => svg.text(svg.cls := "cluster-plot__tick", svg.x := (left - 4).toString, svg.y := (v.y(y) + 4).toString, svg.textAnchor := "end", number(y))) ++
      Seq(svg.text(svg.cls := "cluster-plot__label", svg.x := right.toString, svg.y := (bottom + 30).toString, svg.textAnchor := "end", data.xLabel),
        svg.text(svg.cls := "cluster-plot__label", svg.x := left.toString, svg.y := (top - 12).toString, svg.textAnchor := "start", data.yLabel))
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
      KMeans.nearest(p, centers, distance).foreach { i =>
        context.fillStyle = colors(i)
        context.fillRect(column, row, 1, 1)
      }
    }
    svg.image(svg.cls := "cluster-plot__regions", svg.x := Margin.toString, svg.y := Margin.toString, svg.width := inner.toString,
      svg.height := inner.toString, svg.preserveAspectRatio := "none", svg.href := canvas.toDataURL("image/png"))
  }
}
