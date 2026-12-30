package it.evadid.workbook.abstractions.grading

import it.evadid.core.datastructures.number.MeasureUnit
import munit.FunSuite

class AcceptedAnswerSpec extends FunSuite {
  test("a number answer converts units of its quantity and ignores others") {
    val energy = AcceptedAnswer.Number(820, 80, MeasureUnit.parse("kWh"))
    assertEquals(List("820", "0,82 MWh", "820000 Wh", "ca. 800 kWh", "820 km", "8200 kWh", "820 Wh").map(energy.accepts),
      List(true, true, true, true, true, false, false))
  }
}
