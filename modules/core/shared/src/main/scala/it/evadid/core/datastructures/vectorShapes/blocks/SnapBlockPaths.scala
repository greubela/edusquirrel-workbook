package it.evadid.core.datastructures.vectorShapes.blocks

import it.evadid.core.datastructures.geometry.{Bounds, Point}
import it.evadid.core.datastructures.vectorShapes.svg.SvgPathBuilder

/** Outlines of Snap!'s blocks for the Snap look ([[BlockLook.Snap]]): commands and hats with a notch on top and a bump
  * below, which interlock when stacked [[overlap]] apart; rounded reporters; pointed predicates; C-blocks; and the
  * white input slots. Each fills the bounds it is given, the bump included.
  */
object SnapBlockPaths {
  val corner = 3.0
  /** Depth of the notch and the bump; stacked commands overlap by it. */
  val dent = 3.0
  val notchLeft = 10.0
  val notchWidth = 15.0
  /** Height of a hat block's curved top above its label. */
  val hatHeight = 12.0
  val hatWidth = 80.0
  /** How far consecutive commands overlap, so that each one's bump fills the next one's notch. */
  val overlap: Double = dent
  /** The narrowest command: room for its corners and notch. */
  val minimumCommandWidth: Double = notchLeft + notchWidth + corner * 2

  private def at(x: Double, y: Double) = Point(x, y)

  /** Rightwards along a top edge at `y`, dipping into a notch at `x`. */
  private def notch(path: SvgPathBuilder[Double], x: Double, y: Double): SvgPathBuilder[Double] =
    path.lineToAbs(at(x, y)).lineToAbs(at(x + dent, y + dent)).lineToAbs(at(x + notchWidth - dent, y + dent))
      .lineToAbs(at(x + notchWidth, y))

  /** Leftwards along a bottom edge at `y`, bulging into a bump at `x`. */
  private def bump(path: SvgPathBuilder[Double], x: Double, y: Double): SvgPathBuilder[Double] =
    path.lineToAbs(at(x + notchWidth, y)).lineToAbs(at(x + notchWidth - dent, y + dent)).lineToAbs(at(x + dent, y + dent))
      .lineToAbs(at(x, y))

  /** The right side from the top right corner at `top` to `bottom`, then the bottom edge with its bump and the left side. */
  private def rightBottomLeft(path: SvgPathBuilder[Double], b: Bounds[Double], top: Double, bottom: Double): SvgPathBuilder[Double] = {
    val (left, right) = (b.startX, b.endX)
    bump(path.lineToAbs(at(right - corner, top)).quadraticBezierToAbs(at(right, top), at(right, top + corner))
      .lineToAbs(at(right, bottom - corner)).quadraticBezierToAbs(at(right, bottom), at(right - corner, bottom)), left + notchLeft, bottom)
      .lineToAbs(at(left + corner, bottom)).quadraticBezierToAbs(at(left, bottom), at(left, bottom - corner)).closePath()
  }

  def command(b: Bounds[Double]): SvgPathBuilder[Double] = {
    val (left, top) = (b.startX, b.startY)
    val start = SvgPathBuilder(at(left, top + corner)).quadraticBezierToAbs(at(left, top), at(left + corner, top))
    rightBottomLeft(notch(start, left + notchLeft, top), b, top, b.endY - dent)
  }

  /** A command whose top bulges, starting a script. */
  def hat(b: Bounds[Double]): SvgPathBuilder[Double] = {
    val (left, top) = (b.startX, b.startY + hatHeight)
    val width = math.min(hatWidth, b.width)
    val start = SvgPathBuilder(at(left, top)).quadraticBezierToAbs(at(left + width / 2, b.startY - hatHeight * 0.6), at(left + width, top))
    rightBottomLeft(start, b, top, b.endY - dent)
  }

  def reporter(b: Bounds[Double]): SvgPathBuilder[Double] = {
    val radius = b.height / 2
    SvgPathBuilder(at(b.startX + radius, b.startY)).lineToAbs(at(b.endX - radius, b.startY))
      .arcToAbs(radius, radius, 0.0, false, true, at(b.endX - radius, b.endY)).lineToAbs(at(b.startX + radius, b.endY))
      .arcToAbs(radius, radius, 0.0, false, true, at(b.startX + radius, b.startY)).closePath()
  }

  def predicate(b: Bounds[Double]): SvgPathBuilder[Double] = {
    val tip = b.height / 2
    val middle = b.startY + b.height / 2
    SvgPathBuilder(at(b.startX, middle)).lineToAbs(at(b.startX + tip, b.startY)).lineToAbs(at(b.endX - tip, b.startY))
      .lineToAbs(at(b.endX, middle)).lineToAbs(at(b.endX - tip, b.endY)).lineToAbs(at(b.startX + tip, b.endY)).closePath()
  }

  /** A C-block: per section a header of `header` height and a mouth of `mouth` height indented by `arm`, then a
    * `footer` bar and the bump. A bump hangs into each mouth and a notch receives its last block's bump.
    */
  def cBlock(b: Bounds[Double], sections: List[(Double, Double)], arm: Double, footer: Double): SvgPathBuilder[Double] = {
    val (left, top, right) = (b.startX, b.startY, b.endX)
    val inner = left + arm
    val start = notch(SvgPathBuilder(at(left, top + corner)).quadraticBezierToAbs(at(left, top), at(left + corner, top)), left + notchLeft, top)
      .lineToAbs(at(right - corner, top)).quadraticBezierToAbs(at(right, top), at(right, top + corner))
    val (sides, end) = sections.foldLeft((start, top)) { case ((path, y), (header, mouth)) =>
      val mouthTop = y + header
      val mouthBottom = mouthTop + mouth
      val intoMouth = bump(path.lineToAbs(at(right, mouthTop - corner)).quadraticBezierToAbs(at(right, mouthTop), at(right - corner, mouthTop)),
        inner + notchLeft, mouthTop).lineToAbs(at(inner + corner, mouthTop)).quadraticBezierToAbs(at(inner, mouthTop), at(inner, mouthTop + corner))
        .lineToAbs(at(inner, mouthBottom - corner)).quadraticBezierToAbs(at(inner, mouthBottom), at(inner + corner, mouthBottom))
      (notch(intoMouth, inner + notchLeft, mouthBottom).lineToAbs(at(right - corner, mouthBottom))
        .quadraticBezierToAbs(at(right, mouthBottom), at(right, mouthBottom + corner)), mouthBottom)
    }
    val bottom = end + footer
    bump(sides.lineToAbs(at(right, bottom - corner)).quadraticBezierToAbs(at(right, bottom), at(right - corner, bottom)), left + notchLeft, bottom)
      .lineToAbs(at(left + corner, bottom)).quadraticBezierToAbs(at(left, bottom), at(left, bottom - corner)).closePath()
  }
}
