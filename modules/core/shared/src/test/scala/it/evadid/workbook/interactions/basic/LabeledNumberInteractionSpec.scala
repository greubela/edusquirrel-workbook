package it.evadid.workbook.interactions.basic

import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.interactions.basic.LabeledNumberInteraction.NumberType
import munit.FunSuite

class LabeledNumberInteractionSpec extends FunSuite {
  private def number(numberType: NumberType, diff: BigDecimal = BigDecimal(1)) =
    LabeledNumberInteraction(ElementId("n"), LanguageMapContentId("test/n"), numberType, diff = diff)

  test("an integer steps by its rounded difference and crosses zero") {
    val integer = number(NumberType.IntegerLike, BigDecimal("1.6"))
    assertEquals(integer.stepped("3", up = true), "5")
    assertEquals(integer.stepped("1", up = false), "-1")
    assertEquals(integer.stepped("", up = true), "2")
  }
  test("a fraction keeps its decimals without trailing zeros") {
    val fraction = number(NumberType.FractionLike, BigDecimal("0.25"))
    assertEquals(fraction.stepped("1.5", up = true), "1.75")
    assertEquals(fraction.stepped("0.25", up = false), "0")
  }
  test("a trailing number in a term changes in place, keeping its operator and spacing") {
    val algebraic = number(NumberType.AlgebraicLike)
    assertEquals(algebraic.stepped("sin(3) + 4", up = true), "sin(3) + 5")
    assertEquals(algebraic.stepped("x+0", up = false), "x-1")
  }
  test("an algebraic term without a trailing number gets the step appended") {
    assertEquals(number(NumberType.AlgebraicLike).stepped("sin(x)", up = false), "(sin(x)) - 1")
  }
}
