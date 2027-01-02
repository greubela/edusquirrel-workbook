package it.evadid.core.datastructures.graph

import it.evadid.core.datastructures.geometry.Point

/** The head at an end of an arrow, as long as wide: its `size`. */
enum ArrowHead {
  case Open, Hollow, Filled

  /** Where the line ends whose head points from `before` to `tip`: an open head's line runs on to the tip. */
  def lineEnd(before: Point[Double], tip: Point[Double], size: Double): Point[Double] = this match {
    case Open => tip
    case Hollow | Filled => ArrowHead.back(before, tip, size)
  }

  /** The SVG path of the head pointing from `before` to `tip`. */
  def path(before: Point[Double], tip: Point[Double], size: Double): String = {
    val back = ArrowHead.back(before, tip, size)
    val side = Point((tip.y - back.y) / 2, (back.x - tip.x) / 2)
    val (left, right) = (back + side, back - side)
    s"M${left.x} ${left.y} L${tip.x} ${tip.y} L${right.x} ${right.y}" + (if this == Open then "" else " Z")
  }
}

object ArrowHead {
  private def back(before: Point[Double], tip: Point[Double], size: Double): Point[Double] = {
    val length = tip.distanceTo(before)
    if length == 0 then tip else tip.between(before, (size / length).min(1.0))
  }
}

/** What an arrow from a source to a target looks like: its heads and whether its line is dashed. */
enum ArrowType(val atSource: Option[ArrowHead], val atTarget: Option[ArrowHead], val dashed: Boolean) {
  /** From a class to its subclasses, which hang below it: UML's head is at the class. */
  case UmlInheritance extends ArrowType(Some(ArrowHead.Hollow), None, false)

  /** From an interface to the classes realizing it, like [[UmlInheritance]]. */
  case UmlRealization extends ArrowType(Some(ArrowHead.Hollow), None, true)

  /** From a class to one it uses. */
  case UmlAssociation extends ArrowType(None, Some(ArrowHead.Open), false)

  case Custom(source: Option[ArrowHead], target: Option[ArrowHead], dash: Boolean) extends ArrowType(source, target, dash)

  /** The SVG path of the line along `section`, without its heads, each bend rounded by at most `cornerRadius`. */
  def line(section: ElkEdgeSection, cornerRadius: Double, headSize: Double): String = {
    val points = section.points
    val start = atSource.fold(points.head)(_.lineEnd(points(1), points.head, headSize))
    val end = atTarget.fold(points.last)(_.lineEnd(points(points.size - 2), points.last, headSize))
    val bends = (start +: section.bendPoints :+ end).sliding(3).collect { case Seq(before, corner, after) =>
      def towards(other: Point[Double]) = {
        val length = corner.distanceTo(other)
        if length == 0 then corner else corner.between(other, cornerRadius.min(length / 2) / length)
      }
      val (from, to) = (towards(before), towards(after))
      s" L${from.x} ${from.y} Q${corner.x} ${corner.y} ${to.x} ${to.y}"
    }
    s"M${start.x} ${start.y}${bends.mkString} L${end.x} ${end.y}"
  }

  /** The heads at the ends of `section` and their SVG paths. */
  def heads(section: ElkEdgeSection, headSize: Double): Seq[(ArrowHead, String)] = {
    val points = section.points
    atSource.map(head => head -> head.path(points(1), points.head, headSize)).toSeq ++
      atTarget.map(head => head -> head.path(points(points.size - 2), points.last, headSize))
  }
}
