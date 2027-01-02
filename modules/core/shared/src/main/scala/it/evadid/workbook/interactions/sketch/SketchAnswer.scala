package it.evadid.workbook.interactions.sketch

import it.evadid.core.datastructures.geometry.Point
import it.evadid.workbook.interactions.pixel.PixelPosition
import upickle.default.ReadWriter
import upickle.implicits.key

/** The colours of a sketch, each with the name a turtle program and the web call it by. */
enum SketchColor(val webName: String) derives ReadWriter {
  @key("red") case Red extends SketchColor("red")
  @key("blue") case Blue extends SketchColor("blue")
  @key("green") case Green extends SketchColor("green")
  @key("yellow") case Yellow extends SketchColor("yellow")
}

/** A line between two points of the grid. */
case class SketchLine(from: PixelPosition, to: PixelPosition, color: SketchColor) derives ReadWriter {
  /** Whether both lie on the same two points, whichever they start from. */
  def covers(other: SketchLine): Boolean = Set(from, to) == Set(other.from, other.to)
}

/** What a learner sketched ([[LineSketchInteraction]]), in the order drawn. */
case class SketchAnswer(lines: Seq[SketchLine] = Nil) derives ReadWriter {
  /** With `line`, in place of one between the same points; unchanged where it starts and ends at one point. */
  def draw(line: SketchLine): SketchAnswer = if line.from == line.to then this else SketchAnswer(lines.filterNot(line.covers) :+ line)

  def erase(line: SketchLine): SketchAnswer = SketchAnswer(lines.filterNot(_ == line))

  /** The line closest to `at`, in steps of the grid, if one is at most half a step away; of equally close ones the last
    * drawn, which lies on top.
    */
  def lineAt(at: Point[Double]): Option[SketchLine] =
    lines.reverse.map(line => line -> Point.distanceToSegment(at, line.from.toPoint, line.to.toPoint)).filter(_._2 <= 0.5).minByOption(_._2).map(_._1)
}
