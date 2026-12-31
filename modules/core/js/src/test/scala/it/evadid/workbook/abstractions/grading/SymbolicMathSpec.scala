package it.evadid.workbook.abstractions.grading

import munit.FunSuite
import scala.scalajs.js

class SymbolicMathSpec extends FunSuite {
  test("with Algebrite loaded, numbers are read exactly where it finds an exact value, and decimals step as expressions") {
    val results = Map("10000*(sqrt((3)))^(2)" -> "30000", "sin((2))" -> "sin(2)", "3*sin((2))+4+((1/10))" -> "41/10+3*sin(2)",
      "(2/10)+((1/10))" -> "3/10", "(2/10)" -> "1/5", "-((41/10))" -> "-41/10", "7/3" -> "7/3")
    val root = js.Dynamic.global.globalThis
    val previous = root.selectDynamic("Algebrite")
    root.updateDynamic("Algebrite")(js.Dynamic.literal(run = ((program: String) => results(program.linesIterator.toSeq.last)): js.Function1[String, String]))
    try {
      assertEquals(NumberMode.Integer.read("10000*sqrt(3)^2").map(_.value), Some(BigDecimal(30000)))
      assertEquals(NumberMode.Integer.read("-4,1").map(_.value), Some(BigDecimal(-4)))
      assertEquals(NumberMode.Integer.stepped("-4,1", up = true), "-3")
      assertEqualsDouble(NumberMode.Decimal.read("7/3").fold(0.0)(_.value.toDouble), 7.0 / 3, 1e-12)
      assertEqualsDouble(NumberMode.Decimal.read("sin(2)").fold(0.0)(_.value.toDouble), math.sin(2), 1e-12)
      assertEquals(NumberMode.Decimal.stepped("0,2 t", up = true), "0.3 t")
    } finally root.updateDynamic("Algebrite")(previous)
  }
}
