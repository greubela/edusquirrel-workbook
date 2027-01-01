package it.evadid.vm.execution.turtle

import munit.FunSuite

/** Reads the written file back as a machine does, by the format's published bit table. */
class EmbroideryFileSpec extends FunSuite {
  private enum Move { case Stitch, Jump, Color, End }

  private def decode(file: Array[Byte]): Vector[(Move, Int, Int)] = file.drop(512).grouped(3).map { record =>
    val Array(a, b, c) = record.map(_ & 0xFF): @unchecked
    def bit(byte: Int, index: Int): Int = (byte >> index) & 1
    val x = bit(a, 0) - bit(a, 1) + 9 * (bit(a, 2) - bit(a, 3)) + 3 * (bit(b, 0) - bit(b, 1)) + 27 * (bit(b, 2) - bit(b, 3)) + 81 * (bit(c, 2) - bit(c, 3))
    val y = bit(a, 7) - bit(a, 6) + 9 * (bit(a, 5) - bit(a, 4)) + 3 * (bit(b, 7) - bit(b, 6)) + 27 * (bit(b, 5) - bit(b, 4)) + 81 * (bit(c, 5) - bit(c, 4))
    val move = c & 0xC3 match {
      case 0x03 => Move.Stitch
      case 0x83 => Move.Jump
      case 0xC3 if c == 0xF3 => Move.End
      case 0xC3 => Move.Color
    }
    (move, if move == Move.End then 0 else x, if move == Move.End then 0 else y)
  }.toVector

  private def lines(commands: TurtleCommand[Double]*) = TurtleGraphic(commands).renderMovements.filterNot(_.jump)

  test("a drawing is sewn at TurtleStitch's size in even stitches, with jumps and thread changes") {
    import TurtleCommand.*
    val drawn = lines(Forward(100), TurtleCommand.Left(90), Forward(25), PenUp, Forward(1000), PenDown, Color("red"), Backward(33.3), Color("black"), Forward(7))
    val file = EmbroideryFile.dst(drawn, "Übung square").getOrElse(fail("no file"))
    val records = decode(file)
    val stitches = records.filter(_._1 == Move.Stitch).filterNot(move => move._2 == 0 && move._3 == 0)

    // 100 steps are 20 mm: ten stitches of 2 mm to the right; then up.
    assertEquals(stitches.take(10), Vector.fill(10)((Move.Stitch, 20, 0)))
    assertEquals(stitches.slice(10, 13).map(_._3).sum, 50)
    assert(stitches.forall(move => math.hypot(move._2, move._3) <= 21), stitches)
    assertEquals(records.count(_._1 == Move.Color), 2)
    assertEquals(records.last._1, Move.End)
    assertEquals(records.filter(_._1 == Move.Jump).map(_._3).sum, 2000)

    // Rounding never adds up: the needle ends where the drawing does, as the header says.
    val endY = math.round((25 + 1000 - 33.3 + 7) * 2).toInt
    assertEquals((records.map(_._2).sum, records.map(_._3).sum), (200, endY))
    val header = new String(file.take(512), "US-ASCII").takeWhile(_ != '\u001a').split('\r').map(field => field.take(3) -> field.drop(3)).toMap
    assertEquals(header("LA:"), "bung square".padTo(16, ' '))
    assertEquals(header.view.mapValues(_.trim).filterKeys(Set("ST:", "CO:", "+X:", "-X:", "+Y:", "-Y:")).toMap,
      Map("ST:" -> (records.size - 1).toString, "CO:" -> "2", "+X:" -> "200", "-X:" -> "0", "+Y:" -> "2050", "-Y:" -> "0"))
    assertEquals(header("AY:"), "+ " + endY)
  }

  test("nothing to sew, and a drawing beyond what a file can hold, have no file") {
    assertEquals(EmbroideryFile.dst(Nil, "x"), None)
    assertEquals(EmbroideryFile.dst(lines(TurtleCommand.Forward(1e9)), "x"), None)
  }
}
