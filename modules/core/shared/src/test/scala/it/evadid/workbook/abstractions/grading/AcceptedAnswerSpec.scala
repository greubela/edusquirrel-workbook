package it.evadid.workbook.abstractions.grading

import it.evadid.core.datastructures.number.{MeasureUnit, NumberBound, NumberMode, NumberUnit}
import munit.FunSuite

class AcceptedAnswerSpec extends FunSuite {
  private def accepted(answer: AcceptedAnswer, typed: String*): List[Boolean] = typed.toList.map(answer.accepts(_, NumberMode.Decimal))

  test("a number answer converts units of its quantity and ignores others") {
    val energy = AcceptedAnswer.Number(820, 80, MeasureUnit.parse("kWh").map(NumberUnit.Measure(_)))
    assertEquals(accepted(energy, "820", "0,82 MWh", "820000 Wh", "ca. 800 kWh", "820 km", "8200 kWh", "820 Wh"),
      List(true, true, true, true, true, false, false))
  }

  test("a custom unit accepts its words in any letter case or none; a bound only the same bound") {
    val apples = AcceptedAnswer.Number(3, unit = Some(NumberUnit.Custom("Äpfel")))
    assertEquals(accepted(apples, "3 äpfel", "3", "3 Birnen", "3 kg", "≥ 3 Äpfel"), List(true, true, false, false, false))
    val atLeast = AcceptedAnswer.Number(5, bound = NumberBound.AtLeast)
    assertEquals(accepted(atLeast, "mindestens 5", ">=5", "5", "> 5"), List(true, true, false, false))
  }

  test("a number field in integer mode reads whole numbers only") {
    assertEquals(AcceptedAnswer.Number(4).accepts("4", NumberMode.Integer), true)
    assertEquals(AcceptedAnswer.Number(4).accepts("4,9", NumberMode.Integer), false)
    assertEquals(AcceptedAnswer.Number(4).accepts("4,9", NumberMode.Decimal), false)
  }
}
