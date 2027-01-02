package it.evadid.core.datastructures.vectorShapes.svg

import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.vectorShapes.svg.CanvasSvg.*
import it.evadid.core.util.text.Markup

/** The SVG of what a program draws with an HTML canvas's drawing commands: each command answers the drawing with it
  * added. It knows the commands and the clip; the rest of a canvas's state (colors, line, font, transform) comes with the
  * commands that paint ([[Look]]), as the canvas that runs the program keeps it. A path's points are taken as of the
  * transform at the time it is painted. Images are not drawn.
  *
  * @param groups the painted elements in order, grouped by the clip they are painted in
  */
final case class CanvasSvg private(private val path: Option[SvgPathBuilder[Double]] = None, private val groups: Vector[Group] = Vector.empty,
    private val clips: Vector[Clip] = Vector.empty, private val gradients: Vector[Gradient] = Vector.empty,
    private val shadows: Vector[Shadow] = Vector.empty, private val clip: Option[Int] = None, private val saved: List[Option[Int]] = Nil) {

  def beginPath: CanvasSvg = copy(path = None)

  def moveTo(x: Double, y: Double): CanvasSvg = copy(path = Some(path.fold(SvgPathBuilder(at(x, y)))(_.moveToAbs(at(x, y)))))

  def lineTo(x: Double, y: Double): CanvasSvg = path.fold(moveTo(x, y))(drawn => copy(path = Some(drawn.lineToAbs(at(x, y)))))

  def closePath: CanvasSvg = copy(path = path.map(_.closePath()))

  def quadraticCurveTo(controlX: Double, controlY: Double, x: Double, y: Double): CanvasSvg =
    extended(at(controlX, controlY))(_.quadraticBezierToAbs(at(controlX, controlY), at(x, y)))

  def bezierCurveTo(startX: Double, startY: Double, endX: Double, endY: Double, x: Double, y: Double): CanvasSvg =
    extended(at(startX, startY))(_.cubicBezierToAbs(at(startX, startY), at(endX, endY), at(x, y)))

  /** The arc around `x`, `y` between two angles in radians, clockwise on the screen, a line leading to its start. */
  def arc(x: Double, y: Double, radius: Double, start: Double, end: Double, counterClockwise: Boolean): CanvasSvg = {
    val turn = 2 * math.Pi
    val span = if counterClockwise then start - end else end - start
    val swept = if span >= turn then turn else ((span % turn) + turn) % turn

    def on(angle: Double): Point[Double] = at(x + radius * math.cos(angle), y + radius * math.sin(angle))

    // An SVG arc ends elsewhere than it starts and turns less than once, so it is drawn in two halves.
    Seq(0.5, 1.0).foldLeft(lineTo(x + radius * math.cos(start), y + radius * math.sin(start))) { (drawn, share) =>
      val angle = start + (if counterClockwise then -swept else swept) * share
      drawn.extended(on(start))(_.arcToAbs(rounded(radius), rounded(radius), 0, largeArc = false, sweep = !counterClockwise, on(angle)))
    }
  }

  /** The line towards the corner `x1`, `y1` and on to `x2`, `y2`, the corner rounded by `radius`. */
  def arcTo(x1: Double, y1: Double, x2: Double, y2: Double, radius: Double): CanvasSvg =
    path.map(_.current).fold(moveTo(x1, y1)) { from =>
      val (towards, onwards) = (math.atan2(from.y - y1, from.x - x1), math.atan2(y2 - y1, x2 - x1))
      val cross = math.sin(onwards - towards)
      if radius == 0 || math.abs(cross) < 1e-9 then lineTo(x1, y1)
      else {
        // Both lines touch the circle at the same distance from the corner.
        val reach = radius / math.abs(math.tan((onwards - towards) / 2))
        lineTo(x1 + reach * math.cos(towards), y1 + reach * math.sin(towards)).extended(at(x1, y1))(
          _.arcToAbs(rounded(radius), rounded(radius), 0, largeArc = false, sweep = cross < 0,
            at(x1 + reach * math.cos(onwards), y1 + reach * math.sin(onwards))))
      }
    }

  def rect(x: Double, y: Double, width: Double, height: Double): CanvasSvg =
    moveTo(x, y).lineTo(x + width, y).lineTo(x + width, y + height).lineTo(x, y + height).closePath

  def roundRect(x: Double, y: Double, width: Double, height: Double, radius: Double): CanvasSvg = {
    val corner = math.min(radius, math.min(width, height) / 2)
    val (right, bottom) = (x + width, y + height)
    moveTo(x + corner, y).arcTo(right, y, right, bottom, corner).arcTo(right, bottom, x, bottom, corner)
      .arcTo(x, bottom, x, y, corner).arcTo(x, y, right, y, corner).closePath
  }

  def fill(look: Look, evenOdd: Boolean): CanvasSvg =
    painted(look, pathElement(s"""fill="${look.paint.attribute}"${if evenOdd then """ fill-rule="evenodd"""" else ""}"""))

  def stroke(look: Look, line: Line): CanvasSvg = {
    val dashes = if line.dashes.isEmpty then "" else s""" stroke-dasharray="${line.dashes.map(rounded).mkString(" ")}""""
    painted(look, pathElement(s"""fill="none" stroke="${look.paint.attribute}" stroke-width="${rounded(line.width)}" """ +
      s"""stroke-linecap="${line.cap}" stroke-linejoin="${line.join}"$dashes"""))
  }

  def fillRect(x: Double, y: Double, width: Double, height: Double, look: Look): CanvasSvg =
    beginPath.rect(x, y, width, height).fill(look, evenOdd = false).copy(path = path)

  def strokeRect(x: Double, y: Double, width: Double, height: Double, look: Look, line: Line): CanvasSvg =
    beginPath.rect(x, y, width, height).stroke(look, line).copy(path = path)

  /** `text` in the CSS `font` with its baseline at `y`. */
  def fillText(text: String, x: Double, y: Double, font: String, anchor: TextAnchor, look: Look): CanvasSvg =
    painted(look, Some(s"""<text x="${rounded(x)}" y="${rounded(y)}" style="font:${Markup.escape(font)};white-space:pre" text-anchor="${anchor.name}" """ +
      s"""fill="${look.paint.attribute}"%s>${Markup.escape(text)}</text>"""))

  /** Limits what follows to the path, within the limits before it. */
  def clipToPath(transform: Transform): CanvasSvg = {
    val limits = Clip(path.fold("")(_.toSvgPathD), transform, clip)
    // Parts of a drawing often limit themselves to the same box.
    val known = clips.indexOf(limits)
    if known >= 0 then copy(clip = Some(known)) else copy(clips = clips :+ limits, clip = Some(clips.size))
  }

  def save: CanvasSvg = copy(saved = clip :: saved)

  def restore: CanvasSvg = saved match {
    case before :: earlier => copy(clip = before, saved = earlier)
    case Nil => this
  }

  /** This drawing with a new gradient, and the gradient's number. */
  def withGradient(shape: GradientShape): (CanvasSvg, Int) = (copy(gradients = gradients :+ Gradient(shape, Vector.empty)), gradients.size)

  /** This drawing with the gradient through the color `stops`, and the gradient's number; equal gradients share one. */
  def withGradient(shape: GradientShape, stops: Vector[(Double, String)]): (CanvasSvg, Int) = {
    val gradient = Gradient(shape, stops)
    val known = gradients.indexOf(gradient)
    if known >= 0 then (this, known) else (copy(gradients = gradients :+ gradient), gradients.size)
  }

  def withColorStop(gradient: Int, offset: Double, color: String): CanvasSvg =
    if gradients.isDefinedAt(gradient) then copy(gradients = gradients.updated(gradient, gradients(gradient).withStop(offset, color))) else this

  /** The drawing as an SVG document showing the area from the origin to `width`, `height`. */
  def document(width: Double, height: Double): String = {
    val definitions = gradients.zipWithIndex.map((gradient, index) => gradient.element(s"g$index")) ++
      shadows.zipWithIndex.map((shadow, index) => shadow.element(s"s$index")) ++
      clips.zipWithIndex.map((limits, index) => limits.element(s"c$index"))
    val drawn = groups.map(group => group.clip.fold(group.elements.mkString)(index => s"""<g clip-path="url(#c$index)">${group.elements.mkString}</g>"""))
    s"""<svg xmlns="http://www.w3.org/2000/svg" width="${rounded(width)}" height="${rounded(height)}" viewBox="0 0 ${rounded(width)} ${rounded(height)}">""" +
      s"<defs>${definitions.mkString}</defs>${drawn.mkString}</svg>"
  }

  /** This drawing with `command` added to its path, which starts at `start` where there is none. */
  private def extended(start: Point[Double])(command: SvgPathBuilder[Double] => SvgPathBuilder[Double]): CanvasSvg =
    copy(path = Some(command(path.getOrElse(SvgPathBuilder(start)))))

  /** The path as an element with `attributes`, `%s` standing for the look's; none for an empty path. */
  private def pathElement(attributes: String): Option[String] =
    path.map(drawn => s"""<path d="${drawn.toSvgPathD}" $attributes%s/>""")

  private def painted(look: Look, element: Option[String]): CanvasSvg = element.fold(this) { shape =>
    val cast = look.shadow.filter(_.isSeen)
    val known = cast.fold(shadows)(shadow => if shadows.contains(shadow) then shadows else shadows :+ shadow)
    val attributes = look.transform.attribute + (if look.alpha == 1 then "" else s""" opacity="${rounded(look.alpha)}"""") +
      cast.fold("")(shadow => s""" filter="url(#s${known.indexOf(shadow)})"""")
    // Only the placeholder is replaced: a text may hold percent signs of its own.
    val drawn = shape.patch(shape.indexOf("%s"), attributes, 2)
    copy(shadows = known, groups = groups match {
      case earlier :+ last if last.clip == clip => earlier :+ last.copy(elements = last.elements :+ drawn)
      case _ => groups :+ Group(clip, Vector(drawn))
    })
  }
}

object CanvasSvg {
  val empty: CanvasSvg = CanvasSvg()

  /** What a path or text is filled or stroked with. */
  enum Paint {
    case Color(css: String)
    /** The gradient numbered by [[CanvasSvg.withGradient]]. */
    case Gradient(number: Int)

    private[CanvasSvg] def attribute: String = this match {
      case Paint.Color(css) => Markup.escape(css)
      case Paint.Gradient(number) => s"url(#g$number)"
    }
  }

  /** The canvas's affine transform, as its `DOMMatrix` names it. */
  final case class Transform(a: Double = 1, b: Double = 0, c: Double = 0, d: Double = 1, e: Double = 0, f: Double = 0) {
    private[CanvasSvg] def attribute: String =
      if this == Transform() then "" else s""" transform="matrix(${Seq(a, b, c, d).map(part => math.rint(part * 1e5) / 1e5).mkString(" ")} ${rounded(e)} ${rounded(f)})""""
  }

  final case class Shadow(offsetX: Double, offsetY: Double, blur: Double, color: String) {
    def isSeen: Boolean = offsetX != 0 || offsetY != 0 || blur != 0

    private[CanvasSvg] def element(id: String): String =
      s"""<filter id="$id" x="-50%" y="-50%" width="200%" height="200%"><feDropShadow dx="${rounded(offsetX)}" dy="${rounded(offsetY)}" """ +
        s"""stdDeviation="${rounded(blur / 2)}" flood-color="${Markup.escape(color)}"/></filter>"""
  }

  /** The canvas's state that every painting command uses. */
  final case class Look(paint: Paint, transform: Transform = Transform(), alpha: Double = 1, shadow: Option[Shadow] = None)

  /** How a line is stroked; cap and join by their names, which SVG shares with the canvas. */
  final case class Line(width: Double, cap: String, join: String, dashes: Seq[Double] = Nil)

  enum TextAnchor(private[CanvasSvg] val name: String) {
    case Start extends TextAnchor("start")
    case Middle extends TextAnchor("middle")
    case End extends TextAnchor("end")
  }

  enum GradientShape {
    case Linear(fromX: Double, fromY: Double, toX: Double, toY: Double)
    case Radial(fromX: Double, fromY: Double, fromRadius: Double, toX: Double, toY: Double, toRadius: Double)
  }

  private final case class Group(clip: Option[Int], elements: Vector[String])

  private final case class Clip(path: String, transform: Transform, within: Option[Int]) {
    def element(id: String): String =
      s"""<clipPath id="$id"${within.fold("")(outer => s""" clip-path="url(#c$outer)"""")}><path d="$path"${transform.attribute}/></clipPath>"""
  }

  private final case class Gradient(shape: GradientShape, stops: Vector[(Double, String)]) {
    def withStop(offset: Double, color: String): Gradient = copy(stops = stops :+ (offset -> color))

    def element(id: String): String = {
      val colors = stops.map((offset, color) => s"""<stop offset="$offset" stop-color="${Markup.escape(color)}"/>""").mkString
      shape match {
        case GradientShape.Linear(fromX, fromY, toX, toY) =>
          s"""<linearGradient id="$id" gradientUnits="userSpaceOnUse" x1="${rounded(fromX)}" y1="${rounded(fromY)}" x2="${rounded(toX)}" y2="${rounded(toY)}">$colors</linearGradient>"""
        case GradientShape.Radial(fromX, fromY, fromRadius, toX, toY, toRadius) =>
          s"""<radialGradient id="$id" gradientUnits="userSpaceOnUse" fx="${rounded(fromX)}" fy="${rounded(fromY)}" fr="${rounded(fromRadius)}" cx="${rounded(toX)}" cy="${rounded(toY)}" r="${rounded(toRadius)}">$colors</radialGradient>"""
      }
    }
  }

  /** Two decimals, finer than a screen shows. */
  private def rounded(value: Double): Double = math.rint(value * 100) / 100

  private def at(x: Double, y: Double): Point[Double] = Point(rounded(x), rounded(y))
}
