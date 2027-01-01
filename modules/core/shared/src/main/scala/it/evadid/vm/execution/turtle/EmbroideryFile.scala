package it.evadid.vm.execution.turtle

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.vm.execution.turtle.TurtleGraphic.Movement

import java.nio.charset.StandardCharsets.US_ASCII

/** A turtle drawing as an embroidery machine's file in Tajima's DST format: a header of 512 bytes, then records of three
  * bytes, each moving the needle by at most 12.1 mm per axis in steps of 0.1 mm. The format holds no colors, only stops
  * to change the thread, and no texts.
  *
  * The size is TurtleStitch's: five steps of the turtle are a millimetre. Every line is filled as a band with a tatami
  * stitch: rows of short stitches along the line, close together, whose needle points are staggered from row to row. The
  * rows run along the line, not across it as TurtleStitch's do, since most bands are too narrow for several stitches across.
  */
object EmbroideryFile {
  /** Units of 0.1 mm per step of the turtle. */
  private val UnitsPerStep = 2.0
  /** The longest distance of a row's needle points, in units: 2 mm. */
  private val MaxStitch = 20.0
  /** Needle points closer than this, in units, are left out: many of them in one place break the thread. */
  private val MinStitch = 5.0
  /** The longest stitch, in units: the first and the last of a row may reach over a point left out. */
  private val LongestStitch = MaxStitch + MinStitch
  /** The distance of a band's rows, in units: about a thread's width, so that they cover the fabric. */
  private val RowDistance = 4.0
  /** The fewest rows of a band that stagger on both sides. */
  private val MinRows = 3
  /** The longest jump of one record, in units: less than the 121 per axis it holds, whatever is rounded. */
  private val LongestJump = 120.0
  /** The most stitches of a file; more than machines hold. */
  private val MaxStitches = 200000
  /** The largest extent the header can state, in units. */
  private val MaxExtent = 99999
  private val HeaderSize = 512

  /** A needle position in units, positive y upwards. */
  private final case class Needle(x: Long, y: Long)

  private enum Record {
    case Stitch(dx: Int, dy: Int)
    case Jump(dx: Int, dy: Int)
    case ColorChange
  }

  /** Lines drawn in one go with one thread. */
  private final case class Seam(thread: RGBColor, lines: Vector[Movement]) {
    /** The turn before each line and after the last, in radians, positive to the left. An open end counts as turning back. */
    def turns: Vector[Double] = {
      def turn(from: Movement, to: Movement): Double = {
        val ((ax, ay), (bx, by)) = (along(from), along(to))
        math.atan2(ax * by - ay * bx, ax * bx + ay * by)
      }

      val ends = if joined(lines.last, lines.head) then turn(lines.last, lines.head) else math.Pi
      ends +: lines.zip(lines.drop(1)).map(turn) :+ ends
    }
  }

  /** The file sewing `movements` in their order, each in its color and as a band about `lineWidth` steps wide (at least
    * [[MinRows]] rows), named `name` in its header; none where there is nothing to sew or the drawing is too large to be
    * sewn. Lines that do not continue the one before are reached by a jump. It starts at the first needle point.
    */
  def dst(movements: Seq[Movement], lineWidth: Double, name: String): Option[Array[Byte]] = {
    val lines = movements.filter(line => lengthOf(line) > 0)
    val rows = rowsOf(lineWidth * UnitsPerStep)
    if lines.isEmpty || lines.iterator.map(stitchesOf(_, rows)).sum * rows > MaxStitches then None
    else {
      val sewn = seams(lines).map(seam => seam.thread -> needlePoints(seam, rows))
      val start = sewn.head._2.head
      val path = sewn.flatMap(_._2).map(point => Needle(point.x - start.x, point.y - start.y))
      Option.when(path.forall(point => math.abs(point.x) <= MaxExtent && math.abs(point.y) <= MaxExtent)) {
        val (_, records) = sewn.foldLeft(((start, sewn.head._1), Vector[Record](Record.Jump(0, 0), Record.Stitch(0, 0)))) {
          case (((at, thread), records), (next, points)) =>
            val jumps = moves(at +: split(at, points.head, LongestJump), Record.Jump(_, _))
            val change = Option.when(next != thread)(Record.ColorChange)
            // After a jump or a change of thread the needle first goes down where it stands.
            val down = Option.when(jumps.nonEmpty || change.nonEmpty)(Record.Stitch(0, 0))
            ((points.last, next), records ++ jumps ++ change ++ down ++ moves(points, Record.Stitch(_, _)))
        }
        header(name, records, path) ++ records.iterator.flatMap(bytes) ++ Array(0x00, 0x00, 0xF3).map(_.toByte)
      }
    }
  }

  /** The odd number of rows that fills `width` units best: with it, the band's middle row lies on the line. */
  private def rowsOf(width: Double): Int =
    math.max(MinRows, 2 * math.round((math.min(width, MaxExtent) / RowDistance - 1) / 2).toInt + 1)

  /** How far a band of `rows` rows reaches to each side of its line, in units. */
  private def reachOf(rows: Int): Double = (rows - 1) / 2 * RowDistance

  /** Where `line` leads, in units, positive y upwards. */
  private def along(line: Movement): (Double, Double) =
    ((line.end.x - line.start.x) * UnitsPerStep, (line.start.y - line.end.y) * UnitsPerStep)

  private def lengthOf(line: Movement): Double = math.hypot(along(line)._1, along(line)._2)

  /** The stitches of each row of `line`, which may reach past both of its ends. */
  private def stitchesOf(line: Movement, rows: Int): Double = math.ceil((lengthOf(line) + 2 * reachOf(rows)) / MaxStitch)

  private def joined(line: Movement, next: Movement): Boolean =
    math.hypot(line.end.x - next.start.x, line.end.y - next.start.y) < 1e-6

  /** `lines` joined where one continues the other in the same color. The turtle draws in black before its program sets one. */
  private def seams(lines: Seq[Movement]): Vector[Seam] = lines.foldLeft(Vector.empty[Seam]) { (found, line) =>
    val thread = line.color.getOrElse(RGBColor.black)
    found.lastOption.filter(last => last.thread == thread && joined(last.lines.last, line)) match {
      case Some(last) => found.init :+ last.copy(lines = last.lines :+ line)
      case None => found :+ Seam(thread, Vector(line))
    }
  }

  /** Where the needle goes down to fill the band along `seam`: row by row, there and back, each row beside the last. */
  private def needlePoints(seam: Seam, rows: Int): Vector[Needle] = {
    val turns = seam.turns

    /** How far the row `aside` to the left reaches past a corner: to where it meets itself on the next line, or, where
      * the line turns back sharply, by half the band's width.
      */
    def past(turn: Double, aside: Double): Double =
      if math.abs(turn) > math.Pi / 2 + 1e-6 then reachOf(rows) else -aside * math.tan(turn / 2)

    val points = (0 until rows).toVector.flatMap { row =>
      val aside = row * RowDistance - reachOf(rows)
      val there = row % 2 == 0
      val filled = seam.lines.zip(turns.zip(turns.drop(1))).map { case (line, (before, after)) =>
        val ((dx, dy), length) = (along(line), lengthOf(line))
        val (from, to) = (-past(before, aside), length + past(after, aside))
        val stitch = length / math.ceil(length / MaxStitch)
        // Every other row goes down between the points of its neighbours.
        val shift = if there then 0.0 else stitch / 2
        val between = (math.floor(from / stitch).toInt to math.ceil(to / stitch).toInt).map(_ * stitch + shift)
          .filter(at => at - from >= MinStitch && to - at >= MinStitch)
        (from +: between :+ to).map { at =>
          (line.start.x * UnitsPerStep + (dx * at - dy * aside) / length, -line.start.y * UnitsPerStep + (dy * at + dx * aside) / length)
        }
      }
      if there then filled.flatten else filled.flatten.reverse
    }.map((x, y) => Needle(math.round(x), math.round(y)))

    // The seam's last point stays, so that the next one continues from there.
    val kept = points.foldLeft(Vector.empty[Needle])((kept, point) =>
      if kept.lastOption.forall(distance(_, point) >= MinStitch) then kept :+ point else kept)
    val sewn = if kept.last == points.last then kept else kept :+ points.last
    // At a sharp corner of a wide band, a row's way to the next line is long.
    sewn.head +: sewn.zip(sewn.drop(1)).flatMap((a, b) => split(a, b, LongestStitch))
  }

  private def distance(a: Needle, b: Needle): Double = math.hypot((a.x - b.x).toDouble, (a.y - b.y).toDouble)

  /** The needle positions from `from`, left out, to `to` in equal moves of at most `longest` units, up to rounding. */
  private def split(from: Needle, to: Needle, longest: Double): Vector[Needle] = {
    val moves = math.ceil(distance(from, to) / longest).toInt
    (1 to moves).toVector.map(index => Needle(from.x + math.round((to.x - from.x).toDouble * index / moves),
      from.y + math.round((to.y - from.y).toDouble * index / moves)))
  }

  private def moves(positions: Vector[Needle], record: (Int, Int) => Record): Vector[Record] =
    positions.zip(positions.drop(1)).map((a, b) => record((b.x - a.x).toInt, (b.y - a.y).toInt))

  private def header(name: String, records: Vector[Record], path: Seq[Needle]): Array[Byte] = {
    def padded(value: Long, width: Int): String = value.toString.reverse.padTo(width, ' ').reverse

    def signed(value: Long): String = (if value < 0 then "-" else "+") + padded(math.abs(value), 5)

    val fields = Seq(
      "LA:" + name.filter(c => c >= ' ' && c < 127).take(16).padTo(16, ' '),
      "ST:" + padded(records.size, 7),
      "CO:" + padded(records.count(_ == Record.ColorChange), 3),
      "+X:" + padded(path.map(_.x).max, 5), "-X:" + padded(-path.map(_.x).min, 5),
      "+Y:" + padded(path.map(_.y).max, 5), "-Y:" + padded(-path.map(_.y).min, 5),
      "AX:" + signed(path.last.x), "AY:" + signed(path.last.y), "MX:" + signed(0), "MY:" + signed(0), "PD:******")
    (fields.mkString("", "\r", "\r") + '\u001a').padTo(HeaderSize, ' ').getBytes(US_ASCII)
  }

  /** The bits (byte, positive, negative) of x and y that move the needle by each power of three. */
  private val Weights = Vector(
    (81, (2, 0x04, 0x08), (2, 0x20, 0x10)),
    (27, (1, 0x04, 0x08), (1, 0x20, 0x10)),
    (9, (0, 0x04, 0x08), (0, 0x20, 0x10)),
    (3, (1, 0x01, 0x02), (1, 0x80, 0x40)),
    (1, (0, 0x01, 0x02), (0, 0x80, 0x40)))

  private def bytes(record: Record): Vector[Byte] = {
    val (dx, dy, kind) = record match {
      case Record.Stitch(dx, dy) => (dx, dy, 0x03)
      case Record.Jump(dx, dy) => (dx, dy, 0x83)
      case Record.ColorChange => (0, 0, 0xC3)
    }

    /** `rest` in balanced ternary: each weight is added, taken away or left out. */
    def set(rest: Int, axis: ((Int, (Int, Int, Int), (Int, Int, Int))) => (Int, Int, Int)): Vector[(Int, Int)] =
      Weights.foldLeft((rest, Vector.empty[(Int, Int)])) { case ((left, bits), weight) =>
        val (at, plus, minus) = axis(weight)
        if left > weight._1 / 2 then (left - weight._1, bits :+ (at -> plus))
        else if left < -(weight._1 / 2) then (left + weight._1, bits :+ (at -> minus))
        else (left, bits)
      }._2

    (set(dx, _._2) ++ set(dy, _._3) :+ (2 -> kind)).foldLeft(Vector(0, 0, 0)) { case (found, (at, bit)) =>
      found.updated(at, found(at) | bit)
    }.map(_.toByte)
  }
}
