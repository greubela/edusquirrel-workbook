package it.evadid.homepage.webElements.editor.clustering

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.{ConvexHull, Point}
import it.evadid.core.datastructures.number.DecimalText
import it.evadid.homepage.webElements.basic.{CssColors, DrawingPointer}
import it.evadid.workbook.interactions.clustering.{CenterClustering, ClusterView, DistanceRule, DrawnAxes, DrawnCenters, DrawnPoint, NewPoint, PointDrawing}
import org.scalajs.dom

/** Draws a [[PointDrawing]] as an SVG, with equal scale on both axes, so that distances look as they are computed. What
  * clicks do is up to the caller, which adds it to the drawing or to each of its points and asks [[pointer]] for the place.
  */
object PointPlot {
  private val Margin = 36.0
  private val RegionResolution = 240

  /** Where the drawing puts the coordinates `view` shows. */
  private final case class Frame(view: ClusterView) {
    private val scale = (PointDrawing.width - 2 * Margin) / view.width

    val innerWidth: Double = view.width * scale
    val innerHeight: Double = view.height * scale
    val height: Double = innerHeight + 2 * Margin

    def x(value: Double): Double = Margin + (value - view.low.x) * scale
    def y(value: Double): Double = height - Margin - (value - view.low.y) * scale
    def place(point: Point[Double]): Point[Double] = Point(x(point.x), y(point.y))
    def at(place: Point[Double]): Point[Double] =
      Point(view.low.x + (place.x - Margin) / scale, view.low.y + (height - Margin - place.y) / scale)
    def length(value: Double): Double = value * scale
    def lengthOf(drawn: Double): Double = drawn / scale
  }

  /** A coordinate or a figure with at most four significant digits. */
  def number(value: Double): String = DecimalText(BigDecimal(value).round(new java.math.MathContext(4)))

  /** The class that sets the colour of `cluster`. */
  def colorClass(cluster: Int): String = s"cluster-color-$cluster"

  /** The drawing; the modifiers of `onPoint` are added to the point with that index. A point keeps its element while the
    * drawing changes, and with it the focus.
    */
  def apply(drawing: Signal[PointDrawing], onPoint: Int => Modifier[SvgElement] = _ => emptyMod): SvgElement = {
    /** What `part` takes from the drawing, drawn again only when that changes. */
    def layer[A](of: PointDrawing => A)(part: (Frame, A) => Seq[SvgElement]): SvgElement =
      svg.g(children <-- drawing.map(current => current.shown -> of(current)).distinct.map((shown, value) => part(Frame(shown), value)))

    val frame = drawing.map(current => Frame(current.shown)).distinct
    svg.svg(svg.cls := "point-plot", svg.viewBox <-- frame.map(f => s"0 0 ${PointDrawing.width} ${f.height}"),
      svg.style <-- drawing.map(current => s"--point-plot-ratio: ${PointDrawing.width / Frame(current.shown).height}; --point-radius: ${current.pointRadius}").distinct,
      layer(_.axes)((f, axes) => axes.toSeq.flatMap(drawnAxes(_, f))),
      layer(_.centers)((f, centers) => centers.toSeq.flatMap(regions(_, f))),
      layer(current => if current.hulls then current.points else Nil)(hulls),
      layer(_.newPoint)((f, point) => point.toSeq.flatMap(reach(_, f))),
      svg.g(children <-- drawing.map(current => current.points.map(Frame(current.shown) -> _)).splitByIndex((index, _, point) => svg.circle(
        svg.cls <-- point.map((_, p) => s"point-plot__point ${p.group.fold("point-plot__point--none")(colorClass)}").distinct,
        svg.cx <-- point.map((f, p) => f.x(p.at.x).toString).distinct, svg.cy <-- point.map((f, p) => f.y(p.at.y).toString).distinct,
        svg.r <-- drawing.map(_.pointRadius.toString).distinct, onPoint(index)))),
      layer(current => (current.points.filter(_.number.nonEmpty), current.pointRadius)) { case (f, (numbered, radius)) => numbered.flatMap(numberOn(_, radius, f)) },
      layer(_.centers)((f, centers) => centers.toSeq.flatMap(_.at.zipWithIndex.map((at, i) => center(f.place(at), i)))),
      layer(current => current.newPoint.map(_ -> current.pointRadius))((f, point) => point.toSeq.map((at, radius) => newPoint(at, radius, f))))
  }

  /** Where `event` is in the coordinates of the drawing it is handled on, which shows `view`, and how far one pixel of the
    * page reaches there.
    */
  def pointer(event: dom.MouseEvent, view: ClusterView): DrawingPointer = {
    val frame = Frame(view)
    val drawn = DrawingPointer.of(event, event.currentTarget.asInstanceOf[dom.Element], PointDrawing.width, frame.height)
    DrawingPointer(frame.at(drawn.at), frame.lengthOf(drawn.perPixel))
  }

  private def drawnAxes(axes: DrawnAxes, f: Frame): Seq[SvgElement] = {
    val (xs, ys) = (f.view.xTicks, f.view.yTicks)
    val (left, right, top, bottom) = (Margin, Margin + f.innerWidth, Margin, Margin + f.innerHeight)
    def lineClass(value: Double): String = if value == 0 then "point-plot__axis" else "point-plot__grid"
    val vertical = xs.filter(axes.grid || _ == 0).map(x => line(lineClass(x), Point(f.x(x), top), Point(f.x(x), bottom)))
    val horizontal = ys.filter(axes.grid || _ == 0).map(y => line(lineClass(y), Point(left, f.y(y)), Point(right, f.y(y))))
    val ticks = if !axes.ticks then Nil else
      xs.map(x => svg.text(svg.cls := "point-plot__tick", svg.x := f.x(x).toString, svg.y := (bottom + 14).toString, svg.textAnchor := "middle", f.view.tickText(x))) ++
        ys.map(y => svg.text(svg.cls := "point-plot__tick", svg.x := (left - 4).toString, svg.y := (f.y(y) + 4).toString, svg.textAnchor := "end", f.view.tickText(y)))
    val names = if !axes.names then Nil else Seq(
      svg.text(svg.cls := "point-plot__label", svg.x := right.toString, svg.y := (bottom + 30).toString, svg.textAnchor := "end", axes.xLabel),
      svg.text(svg.cls := "point-plot__label", svg.x := left.toString, svg.y := (top - 12).toString, svg.textAnchor := "start", axes.yLabel))
    vertical ++ horizontal ++ ticks ++ names
  }

  private def line(className: String, from: Point[Double], to: Point[Double]): SvgElement =
    svg.line(svg.cls := className, svg.x1 := from.x.toString, svg.y1 := from.y.toString, svg.x2 := to.x.toString, svg.y2 := to.y.toString)

  /** The area around the points of each group. */
  private def hulls(f: Frame, points: Seq[DrawnPoint]): Seq[SvgElement] =
    points.groupMap(_.group)(point => f.place(point.at)).toSeq.collect { case (Some(group), members) => group -> members }.sortBy(_._1).map((group, members) =>
      svg.polygon(svg.cls := s"point-plot__hull ${colorClass(group)}", svg.points := ConvexHull.of(members).map(p => s"${p.x},${p.y}").mkString(" ")))

  private def center(at: Point[Double], index: Int): SvgElement = svg.g(svg.cls := s"point-plot__center ${colorClass(index)}",
    svg.circle(svg.cx := at.x.toString, svg.cy := at.y.toString, svg.r := "10"),
    svg.path(svg.d := s"M${at.x - 4.5} ${at.y - 4.5}L${at.x + 4.5} ${at.y + 4.5}M${at.x - 4.5} ${at.y + 4.5}L${at.x + 4.5} ${at.y - 4.5}"))

  /** The circle around a new point through the last of its neighbours, and the lines to them all. */
  private def reach(point: NewPoint, f: Frame): Seq[SvgElement] = {
    val at = f.place(point.at)
    point.neighbours.lastOption.map(last => svg.circle(svg.cls := "point-plot__reach", svg.cx := at.x.toString, svg.cy := at.y.toString,
      svg.r := f.length(point.at.distanceTo(last)).toString)).toSeq ++ point.neighbours.map(neighbour => line("point-plot__link", at, f.place(neighbour)))
  }

  private def newPoint(point: NewPoint, radius: Double, f: Frame): SvgElement =
    svg.circle(svg.cls := ("point-plot__new" +: point.group.map(colorClass).toSeq).mkString(" "),
      svg.cx := f.x(point.at.x).toString, svg.cy := f.y(point.at.y).toString, svg.r := radius.toString)

  private def numberOn(point: DrawnPoint, radius: Double, f: Frame): Option[SvgElement] = point.number.map(number =>
    svg.text(svg.cls := "point-plot__number", svg.x := f.x(point.at.x).toString, svg.y := f.y(point.at.y).toString,
      svg.fontSize := (radius * 1.3).toString, number.toString))

  private def regions(centers: DrawnCenters, f: Frame): Option[SvgElement] =
    centers.regions.filter(_ => centers.at.nonEmpty).map(distance => regionImage(centers.at, f, distance))

  /** The regions nearest to each centre, as a small image in the centres' colours, which the browser scales up. */
  private def regionImage(centers: Seq[Point[Double]], f: Frame, distance: DistanceRule): SvgElement = {
    val canvas = dom.document.createElement("canvas").asInstanceOf[dom.html.Canvas]
    canvas.width = RegionResolution
    canvas.height = RegionResolution
    val context = canvas.getContext("2d").asInstanceOf[dom.CanvasRenderingContext2D]
    val colors = CssColors.clusterColors(centers.size).map(_.toHex())
    for (row <- 0 until RegionResolution; column <- 0 until RegionResolution) {
      val place = Point(Margin + (column + 0.5) / RegionResolution * f.innerWidth, Margin + (row + 0.5) / RegionResolution * f.innerHeight)
      CenterClustering.nearest(f.at(place), centers, distance).foreach { i =>
        context.fillStyle = colors(i)
        context.fillRect(column, row, 1, 1)
      }
    }
    svg.image(svg.cls := "point-plot__regions", svg.x := Margin.toString, svg.y := Margin.toString, svg.width := f.innerWidth.toString,
      svg.height := f.innerHeight.toString, svg.preserveAspectRatio := "none", svg.href := canvas.toDataURL("image/png"))
  }
}
