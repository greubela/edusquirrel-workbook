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

  test("lines are sewn as staggered rows at TurtleStitch's size, with jumps and thread changes") {
    import TurtleCommand.*
    val drawn = lines(Forward(100), TurtleCommand.Left(90), Forward(25), PenUp, Forward(1000), PenDown, Color("red"), Backward(33.3), Color("black"), Forward(7))
    val records = decode(EmbroideryFile.dst(drawn, 1, "x").getOrElse(fail("no file")))
    val sewn = records.scanLeft((Move.Jump, 0, 0))((at, move) => (move._1, at._2 + move._2, at._3 + move._3)).drop(1)
    val stitches = records.filter(_._1 == Move.Stitch).filterNot(move => move._2 == 0 && move._3 == 0)

    assert(stitches.forall(move => math.hypot(move._2, move._3) <= 26), stitches)
    assertEquals(records.count(_._1 == Move.Color), 2)
    assertEquals(records.last._1, Move.End)
    assert(records.filter(_._1 == Move.Jump).map(_._3).sum > 1900, records)

    // 100 steps are 20 mm. Three rows 0.4 mm apart fill the first line, neighbours going down at different places.
    val rows = sewn.takeWhile(_._1 != Move.Color).filter(at => at._2 > 10 && at._2 < 190 && at._3 < 10).groupMap(_._3)(_._2)
    assertEquals(rows.keys.toList.sorted, List(0, 4, 8))
    assertEquals(rows(0).toSet, rows(8).toSet)
    assert(rows(0).toSet.intersect(rows(4).toSet).isEmpty, rows)
  }

  test("a wider line has more rows, and the header describes the file") {
    val drawn = lines(TurtleCommand.Forward(100))
    val file = EmbroideryFile.dst(drawn, 10, "Übung square").getOrElse(fail("no file"))
    val records = decode(file)
    val header = new String(file.take(512), "US-ASCII").takeWhile(_ != '\u001a').split('\r').map(field => field.take(3) -> field.drop(3)).toMap
    assertEquals(header("LA:"), "bung square".padTo(16, ' '))
    assertEquals(header.removed("LA:").view.mapValues(_.replace(" ", "")).toMap, Map("ST:" -> (records.size - 1).toString, "CO:" -> "0",
      "+X:" -> "216", "-X:" -> "0", "+Y:" -> "16", "-Y:" -> "0", "AX:" -> "+216", "AY:" -> "+16", "MX:" -> "+0", "MY:" -> "+0", "PD:" -> "******"))
    assertEquals((records.map(_._2).sum, records.map(_._3).sum), (216, 16))
  }

  test("the rows of a closed figure meet at every corner") {
    val square = lines(Vector.fill(4)(Vector[TurtleCommand[Double]](TurtleCommand.Forward(100), TurtleCommand.Left(90))).flatten*)
    val records = decode(EmbroideryFile.dst(square, 1, "x").getOrElse(fail("no file")))
    val needles = records.map(move => (move._2, move._3)).scanLeft((-4, -4))((at, move) => (at._1 + move._1, at._2 + move._2)).toSet
    for (aside <- Seq(-4, 0, 4); x <- Seq(aside, 200 - aside); y <- Seq(aside, 200 - aside)) assert(needles((x, y)), (x, y))
  }

  test("a wide band's way around sharp corners is sewn in short stitches, and the file ends where its header says") {
    for (side <- Seq(1000.0, 4000.0)) {
      val triangle = lines(Vector.fill(3)(Vector[TurtleCommand[Double]](TurtleCommand.Forward(side), TurtleCommand.Left(120))).flatten*)
      val file = EmbroideryFile.dst(triangle, side / 100, "x").getOrElse(fail("no file"))
      val records = decode(file)
      assert(records.forall(move => math.hypot(move._2, move._3) <= 26), side)
      val header = new String(file.take(512), "US-ASCII").split('\r').map(field => field.take(3) -> field.drop(3).replace(" ", "")).toMap
      assertEquals((f"${records.map(_._2).sum}%+d", f"${records.map(_._3).sum}%+d"), (header("AX:"), header("AY:")), side)
    }
  }

  test("the size of a file is that of its needle path") {
    def wide(steps: Double) = EmbroideryFile.dst(lines(TurtleCommand.Forward(10), TurtleCommand.PenUp, TurtleCommand.Forward(steps),
      TurtleCommand.PenDown, TurtleCommand.Forward(10)), 1, "x")
    assert(wide(49970).exists(file => file(512 - 1) == ' '))
    assertEquals(wide(49980), None)
  }

  test("nothing to sew, and a drawing beyond what a file can hold, have no file") {
    assertEquals(EmbroideryFile.dst(Nil, 1, "x"), None)
    assertEquals(EmbroideryFile.dst(lines(TurtleCommand.Forward(0)), 1, "x"), None)
    assertEquals(EmbroideryFile.dst(lines(TurtleCommand.Forward(1e9)), 1, "x"), None)
  }
}
