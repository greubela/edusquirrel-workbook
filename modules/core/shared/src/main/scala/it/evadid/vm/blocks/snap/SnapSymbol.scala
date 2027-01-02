package it.evadid.vm.blocks.snap

import it.evadid.core.datastructures.vectorShapes.svg.CanvasSvg
import it.evadid.core.datastructures.vectorShapes.svg.CanvasSvg.Line

/** The symbols of Snap's block labels, drawn as in its `symbols.js`.
  *
  * @param snapName its name in Snap
  * @param aspect   its width as a share of its height
  */
enum SnapSymbol(val snapName: String, val aspect: Double) {
  case Turtle extends SnapSymbol("turtle", 1.3)
  case TurtleOutline extends SnapSymbol("turtleOutline", 1.3)
  case Pipette extends SnapSymbol("pipette", 1)
  case Gear extends SnapSymbol("gearBig", 1)
  case TurnRight extends SnapSymbol("turnRight", 2.0 / 3)
  case TurnLeft extends SnapSymbol("turnLeft", 2.0 / 3)
  case Flag extends SnapSymbol("flag", 1)
  case Flash extends SnapSymbol("flash", 0.8)
  case List extends SnapSymbol("list", 0.8)
  case Pause extends SnapSymbol("pause", 1)
  case Loop extends SnapSymbol("loop", 2)
  case VerticalEllipsis extends SnapSymbol("verticalEllipsis", 0.2)

  /** The symbol `h` pixels high, painted by `pen` in `color`. */
  private[snap] def paint(pen: SnapPen, h: Double, color: SnapShade): SnapPen = {
    val w = h * aspect

    def line(width: Double) = Line(width, "butt", "miter")

    this match {
      case Turtle => pen.fill(color)(turtle(w, h))
      case TurtleOutline => pen.stroke(color, line(1))(turtle(w, h))
      case Pipette =>
        val (n, l) = (w / 4, math.max(w / 20, 0.5))

        def edge(x: Double, y: Double, endX: Double, endY: Double)(path: CanvasSvg) =
          path.moveTo(l, h - l).quadraticCurveTo(n / 2, h - n / 2, x, y).lineTo(endX, endY)

        pen.stroke(color, line(l * 2))(edge(n / 2, h - n, n * 2, n * 1.5)).stroke(color, line(l * 2))(edge(n, h - n / 2, n * 2.5, n * 2))
          .fill(color)(_.arc(n * 3, n, n - l, 0, 2 * math.Pi, false)).stroke(color, line(l * 2))(_.moveTo(n * 2, n).lineTo(n * 3, n * 2))
      case Gear =>
        val (r, spike, off, shift) = (w / 2, 36.0, 7.0, 8.0)

        def part(path: CanvasSvg, radius: Double, from: Double, to: Double) = path.arc(r, r, radius, math.toRadians(from), math.toRadians(to), false)

        pen.fill(color, evenOdd = true) { path =>
          val outline = (0 until 10).foldLeft(path.moveTo(w, r)) { (drawn, i) =>
            val start = i * spike
            part(part(part(drawn, r, start, start + off), r * 0.8, start + spike / 2 - shift, start + spike / 2 + shift), r, start + spike - off, start + spike)
          }.lineTo(w, r)
          part(part(outline, r * 0.6, 0, 360), r * 0.2, 0, 360)
        }
      case TurnRight | TurnLeft =>
        val (l, r, isRight) = (math.max(w / 10, 1), w / 2, this == TurnRight)
        pen.stroke(color, line(l))(_.arc(r, r * 2, r - l / 2, if isRight then 0 else math.Pi, -math.Pi / 2, !isRight))
          .fill(color)(_.moveTo(if isRight then w else 0, r).lineTo(r, 0).lineTo(r, r * 2).closePath)
      case Flag =>
        val l = math.max(w / 12, 1)
        pen.stroke(color, line(l))(_.moveTo(l / 2, 0).lineTo(l / 2, h))
          .stroke(color, line(h / 2))(_.moveTo(0, h / 4).bezierCurveTo(w * 0.8, h / 4, w * 0.1, h * 0.5, w, h * 0.5))
      case Flash =>
        val (w3, h3) = (w / 3, h / 3)
        val off = h3 / 3
        pen.fill(color)(_.moveTo(w3, 0).lineTo(0, h3).lineTo(w3, h3).lineTo(0, h3 * 2).lineTo(w3, h3 * 2).lineTo(0, h).lineTo(w, h3 * 2 - off)
          .lineTo(w3 * 2, h3 * 2 - off).lineTo(w, h3 - off).lineTo(w3 * 2, h3 - off).lineTo(w, 0).closePath)
      case List =>
        val (padding, item) = (h / 10, h / 5)
        pen.fill(color, evenOdd = true)(path => (0 until 4).foldLeft(path.rect(0, 0, w, h))((drawn, row) =>
          drawn.rect(padding, (padding + item) * row + padding, w - item, item)))
      case Pause => pen.fill(color)(_.rect(0, 0, w / 5 * 2, h).rect(w / 5 * 3, 0, w / 5 * 2, h))
      case Loop =>
        val (w2, h2, l) = (w / 2, h / 2, math.max(h / 10, 0.5))
        pen.stroke(color, line(l * 2))(_.moveTo(0, h - l).lineTo(w2, h - l).arc(w2, h2, h2 - l, math.Pi / 2, 0, true))
          .fill(color)(_.moveTo(w2 / 2 * 3 - l, 0).lineTo(w2 - l, h2).lineTo(w, h2).closePath)
      case VerticalEllipsis =>
        val r = w / 2
        // A canvas joins the circles by lines, which hold no area.
        pen.fill(color)(path => Seq(1, 5, 9).foldLeft(path)((drawn, at) => drawn.moveTo(r * 2, r * at).arc(r, r * at, r, 0, 2 * math.Pi, false)))
    }
  }

  private def turtle(w: Double, h: Double)(path: CanvasSvg): CanvasSvg =
    path.moveTo(0, 0).lineTo(w, h / 2).lineTo(0, h).lineTo(h / 2, h / 2).closePath
}

object SnapSymbol {
  def named(snapName: String): Option[SnapSymbol] = values.find(_.snapName == snapName)
}
