package it.evadid.core.datastructures.vectorShapes.blocks

import it.evadid.core.datastructures.geometry.{Bounds, Dimension, Point}
import it.evadid.core.datastructures.vectorShapes.svg.SvgPathBuilder

/** Snap!'s block shapes for the Snap look ([[BlockLook.Snap]]), with the measures of its `blocks.js`
  * (`SyntaxElementMorph.prototype.setScale`) at `scale`: commands and hats with a notch on top and a bump below, which
  * interlock when stacked [[overlap]] apart; reporters with rounded ends; pointed predicates; C-blocks; and the input
  * slots. Each outline follows Snap's `outlinePath` of the shape and fills the bounds it is given, the bump included.
  * The paddings around a block's content are those of Snap's `fixLayout`.
  */
final case class SnapBlockPaths(scale: Double) {
  val corner: Double = 3 * scale
  val rounding: Double = 9 * scale
  val edge: Double = scale
  val inset: Double = 6 * scale
  val hatHeight: Double = 12 * scale
  val hatWidth: Double = 70 * scale
  val dent: Double = 8 * scale
  val bottomPadding: Double = 3 * scale
  val cSlotPadding: Double = 4 * scale
  val labelPadding: Double = 4 * scale
  val typeInPadding: Double = scale
  /** The gap Snap leaves after each part of a label: a third of its font height. */
  val space: Double = 4 * scale
  /** How far consecutive commands overlap: each one's bump fills the next one's notch. */
  val overlap: Double = corner

  /** Space before (left, top) and after (right, bottom) a command's content; the bottom includes the bump. */
  val commandBefore: Dimension[Double] = Dimension(edge + labelPadding, corner + edge)
  val commandAfter: Dimension[Double] = Dimension(space + labelPadding - edge, corner * 2)
  val hatBefore: Dimension[Double] = commandBefore.increaseSize(0.0, hatHeight)
  val reporterBefore: Dimension[Double] = Dimension(edge + labelPadding, edge * 2)
  val reporterAfter: Dimension[Double] = Dimension(space + labelPadding - edge, edge * 2)
  val predicateBefore: Dimension[Double] = Dimension(rounding, edge * 2)
  val predicateAfter: Dimension[Double] = Dimension(space + rounding, edge * 2)
  val minimumCommandWidth: Double = corner * 4 + edge * 2 + inset * 3 + dent
  val minimumHatWidth: Double = hatWidth * 1.5
  val minimumReporterWidth: Double = rounding * 2 + edge * 2
  /** An empty text slot: the width Snap gives a slot without text (`fontHeight / 1.3`). */
  val minimumTextSlotWidth: Double = 12 * scale / 1.3

  /** A C-slot's left arm, from the block's left edge to its nested blocks. */
  val arm: Double = edge + inset
  /** The height of an empty C-slot. */
  val emptySlotHeight: Double = corner * 4 + cSlotPadding
  /** The narrowest C-slot, empty. */
  val minimumSlotWidth: Double = corner * 4 + inset * 2 + dent + cSlotPadding * 2
  /** Below a C-block's last slot: the bottom padding and the bar with its bump. */
  val footer: Double = bottomPadding + corner * 2

  private def at(x: Double, y: Double) = Point(x, y)

  private def arc(path: SvgPathBuilder[Double], radius: Double, x: Double, y: Double, clockwise: Boolean = true) =
    path.arcToAbs(radius, radius, 0.0, false, clockwise, at(x, y))

  /** Rightwards along a top edge at `y`, dipping into a notch for a block whose left edge is at `left`. */
  private def notch(path: SvgPathBuilder[Double], left: Double, y: Double): SvgPathBuilder[Double] =
    path.lineToAbs(at(left + corner + inset, y)).lineToAbs(at(left + corner * 2 + inset, y + corner))
      .lineToAbs(at(left + corner * 2 + inset + dent, y + corner)).lineToAbs(at(left + corner * 3 + inset + dent, y))

  /** Leftwards along a bottom edge at `y`, bulging into the bump of a block whose left edge is at `left`. */
  private def bump(path: SvgPathBuilder[Double], left: Double, y: Double): SvgPathBuilder[Double] =
    path.lineToAbs(at(left + corner * 3 + inset + dent, y)).lineToAbs(at(left + corner * 2 + inset + dent, y + corner))
      .lineToAbs(at(left + corner * 2 + inset, y + corner)).lineToAbs(at(left + corner + inset, y))

  /** From the end of the top right corner down the right side, along the bottom with its bump and up the left side. */
  private def rightBottomLeft(path: SvgPathBuilder[Double], b: Bounds[Double]): SvgPathBuilder[Double] = {
    val (left, right, bottom) = (b.startX, b.endX, b.endY - corner)
    val down = arc(path.lineToAbs(at(right, bottom - corner)), corner, right - corner, bottom)
    arc(bump(down, left, bottom).lineToAbs(at(left + corner, bottom)), corner, left, bottom - corner).closePath()
  }

  /** The top right corner at `top`, from the top edge to the right side. */
  private def topRight(path: SvgPathBuilder[Double], right: Double, top: Double): SvgPathBuilder[Double] =
    arc(path.lineToAbs(at(right - corner, top)), corner, right, top + corner)

  private def topLeft(left: Double, top: Double): SvgPathBuilder[Double] =
    arc(SvgPathBuilder(at(left, top + corner)), corner, left + corner, top)

  def command(b: Bounds[Double]): SvgPathBuilder[Double] =
    rightBottomLeft(topRight(notch(topLeft(b.startX, b.startY), b.startX, b.startY), b.endX, b.startY), b)

  /** A command whose top bulges, starting a script: a circular arc to the middle of the hat, then a curve down. */
  def hat(b: Bounds[Double]): SvgPathBuilder[Double] = {
    val (left, top) = (b.startX, b.startY)
    val radius = (4 * hatHeight * hatHeight + hatWidth * hatWidth) / (8 * hatHeight)
    val curveEnd = math.min(hatWidth * 1.7, b.width - corner)
    val start = arc(SvgPathBuilder(at(left, top + hatHeight + corner)).lineToAbs(at(left, top + hatHeight)), radius, left + hatWidth / 2, top)
      .cubicBezierToAbs(at(left + hatWidth, top), at(left + hatWidth, top + hatHeight), at(left + curveEnd, top + hatHeight))
    rightBottomLeft(topRight(start, b.endX, top + hatHeight), b)
  }

  /** A reporter's ends are rounded by at most [[rounding]]. */
  def reporter(b: Bounds[Double]): SvgPathBuilder[Double] = {
    val r = math.min(rounding, b.height / 2)
    val top = arc(SvgPathBuilder(at(b.startX, b.startY + r)), r, b.startX + r, b.startY).lineToAbs(at(b.endX - r, b.startY))
    val right = arc(arc(top, r, b.endX, b.startY + r).lineToAbs(at(b.endX, b.endY - r)), r, b.endX - r, b.endY)
    arc(right.lineToAbs(at(b.startX + r, b.endY)), r, b.startX, b.endY - r).closePath()
  }

  def predicate(b: Bounds[Double]): SvgPathBuilder[Double] = {
    val middle = b.startY + math.floor(b.height / 2)
    SvgPathBuilder(at(b.startX, middle)).lineToAbs(at(b.startX + rounding, b.startY)).lineToAbs(at(b.endX - rounding, b.startY))
      .lineToAbs(at(b.endX, middle)).lineToAbs(at(b.endX - rounding, b.endY)).lineToAbs(at(b.startX + rounding, b.endY)).closePath()
  }

  /** A number slot: rounded ends of half its height. */
  def numberSlot(b: Bounds[Double]): SvgPathBuilder[Double] = {
    val r = b.height / 2
    SvgPathBuilder(at(b.startX + r, b.startY)).lineToAbs(at(b.endX - r, b.startY)).arcToAbs(r, r, 0.0, false, true, at(b.endX - r, b.endY))
      .lineToAbs(at(b.startX + r, b.endY)).arcToAbs(r, r, 0.0, false, true, at(b.startX + r, b.startY)).closePath()
  }

  /** A C-block: its C-slots at `slots` (top and height below the block's top), each reaching from the left arm to the
    * right edge; a bump hangs from each slot's top into it, and its last block's bump covers the arm below.
    */
  def cBlock(b: Bounds[Double], slots: List[(Double, Double)]): SvgPathBuilder[Double] = {
    val (left, top, right) = (b.startX, b.startY, b.endX)
    val inner = left + arm
    val start = topRight(notch(topLeft(left, top), left, top), right, top)
    val sides = slots.foldLeft(start) { case (path, (slotTop, height)) =>
      val (y, bottom) = (top + slotTop, top + slotTop + height)
      val mouth = arc(path.lineToAbs(at(right, y)), corner, right - corner, y + corner)
      val hanging = bump(mouth, inner, y + corner).lineToAbs(at(inner + corner, y + corner))
      val armTop = arc(hanging, corner, inner, y + corner * 2, clockwise = false).lineToAbs(at(inner, bottom - corner * 2))
      val armBottom = arc(armTop, corner, inner + corner, bottom - corner, clockwise = false).lineToAbs(at(right - corner, bottom - corner))
      arc(armBottom, corner, right, bottom)
    }
    rightBottomLeft(sides, b)
  }
}
