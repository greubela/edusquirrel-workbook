package it.evadid.vm.execution.turtle

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.core.datastructures.geometry.Point
import it.evadid.vm.execution.turtle.TurtleGraphic.Movement

import java.nio.charset.StandardCharsets.US_ASCII

/** A turtle drawing as an embroidery machine's file in Tajima's DST format: a header of 512 bytes, then records of three
  * bytes, each moving the needle by at most 12.1 mm per axis in steps of 0.1 mm. The format holds no colors, only stops
  * to change the thread, and no texts.
  *
  * The size is TurtleStitch's: five steps of the turtle are a millimetre. Every line is sewn as a running stitch, split
  * evenly into stitches of at most [[MaxStitch]]: a program sets no stitch type, and a long line as a single stitch would
  * lie loose on the fabric.
  */
object EmbroideryFile {
  /** Units of 0.1 mm per step of the turtle. */
  private val UnitsPerStep = 2.0
  /** The longest stitch, in units: 2 mm. */
  private val MaxStitch = 20.0
  /** The longest move of one record per axis, in units. */
  private val MaxMove = 121
  /** The most stitches of a file; more than machines hold. */
  private val MaxStitches = 200000
  /** The largest extent the header can state, in units. */
  private val MaxExtent = 99999
  private val HeaderSize = 512

  /** A needle position in units, positive y upwards. */
  private final case class Needle(x: Int, y: Int)

  private enum Record {
    case Stitch(dx: Int, dy: Int)
    case Jump(dx: Int, dy: Int)
    case ColorChange
  }

  /** The file sewing `lines` in their order, each in its color, named `name` in its header; none where there is nothing
    * to sew or the drawing is too large to be sewn. Lines that do not continue the one before are reached by a jump. It starts at the first line's start.
    */
  def dst(lines: Seq[Movement], name: String): Option[Array[Byte]] = {
    def length(line: Movement): Double = math.hypot(line.end.x - line.start.x, line.end.y - line.start.y) * UnitsPerStep

    def fits(point: Point[Double]): Boolean = lines.headOption.exists(first =>
      Seq(point.x - first.start.x, point.y - first.start.y).forall(distance => math.abs(distance) * UnitsPerStep <= MaxExtent))

    Option.when(lines.nonEmpty && lines.forall(line => fits(line.start) && fits(line.end)) &&
      lines.iterator.map(line => math.ceil(length(line) / MaxStitch)).sum <= MaxStitches) {
      val origin = lines.head.start

      def needle(x: Double, y: Double): Needle =
        Needle(math.round((x - origin.x) * UnitsPerStep).toInt, math.round((origin.y - y) * UnitsPerStep).toInt)

      def along(line: Movement): Vector[Needle] = {
        val stitches = math.max(1, math.ceil(length(line) / MaxStitch - 1e-9).toInt)
        (1 to stitches).map { index =>
          val part = index.toDouble / stitches
          needle(line.start.x + (line.end.x - line.start.x) * part, line.start.y + (line.end.y - line.start.y) * part)
        }.toVector
      }

      val start = (Needle(0, 0), threadOf(lines.head))
      // For each line: the jump to it, the change of thread, the needle going down there, its stitches.
      val sewn = lines.scanLeft((start, Vector[Record](Record.Jump(0, 0), Record.Stitch(0, 0)), Vector(Needle(0, 0)))) {
        case (((at, thread), _, _), line) =>
          val (from, path, next) = (needle(line.start.x, line.start.y), along(line), threadOf(line))
          val jumps = jump(at, from)
          val change = Option.when(next != thread)(Record.ColorChange)
          val down = Option.when(jumps.nonEmpty || change.nonEmpty)(Record.Stitch(0, 0))
          val stitches = (from +: path).zip(path).collect { case (a, b) if a != b => Record.Stitch(b.x - a.x, b.y - a.y) }
          ((path.last, next), jumps ++ change ++ down ++ stitches, from +: path)
      }
      val records = sewn.iterator.flatMap(_._2).toVector
      header(name, records, sewn.flatMap(_._3), sewn.last._1._1) ++ records.iterator.flatMap(bytes) ++ Array(0x00, 0x00, 0xF3).map(_.toByte)
    }
  }

  /** The color of `line`'s thread: the turtle draws in black before its program sets a color. */
  private def threadOf(line: Movement): RGBColor = line.color.getOrElse(RGBColor.black)

  private def jump(from: Needle, to: Needle): Vector[Record] = {
    val (dx, dy) = (to.x - from.x, to.y - from.y)
    val jumps = math.ceil(math.max(math.abs(dx), math.abs(dy)).toDouble / (MaxMove - 1)).toInt
    val stops = (0 to jumps).map(index => if jumps == 0 then to else
      Needle(from.x + math.round(dx.toDouble * index / jumps).toInt, from.y + math.round(dy.toDouble * index / jumps).toInt))
    stops.zip(stops.drop(1)).map((a, b) => Record.Jump(b.x - a.x, b.y - a.y)).toVector
  }

  private def header(name: String, records: Vector[Record], path: Seq[Needle], end: Needle): Array[Byte] = {
    def padded(value: Int, width: Int): String = value.toString.reverse.padTo(width, ' ').reverse

    def signed(value: Int): String = (if value < 0 then "-" else "+") + padded(math.abs(value), 5)

    val fields = Seq(
      "LA:" + name.filter(c => c >= ' ' && c < 127).take(16).padTo(16, ' '),
      "ST:" + padded(records.size, 7),
      "CO:" + padded(records.count(_ == Record.ColorChange), 3),
      "+X:" + padded(path.map(_.x).max, 5), "-X:" + padded(-path.map(_.x).min, 5),
      "+Y:" + padded(path.map(_.y).max, 5), "-Y:" + padded(-path.map(_.y).min, 5),
      "AX:" + signed(end.x), "AY:" + signed(end.y), "MX:" + signed(0), "MY:" + signed(0), "PD:******")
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
