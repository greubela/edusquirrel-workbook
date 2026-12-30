package it.evadid.core.datastructures.number

import munit.FunSuite

class ReadNumberSpec extends FunSuite {
  private def read(text: String): Option[(BigDecimal, Boolean, Option[String])] =
    ReadNumber.parse(text).map(number => (number.value, number.approximate, number.unit.map(_.symbol)))

  test("a number has one reading: grouping by spaces and repeated marks, the single or later mark is decimal") {
    assertEquals(read("~100 500.5t"), Some((BigDecimal("100500.5"), true, Some("t"))))
    assertEquals(read("65.536"), Some((BigDecimal("65.536"), false, None)))
    assertEquals(read("1.000.000"), Some((BigDecimal(1000000), false, None)))
    assertEquals(read("1.234,5"), Some((BigDecimal("1234.5"), false, None)))
    assertEquals(read("1,234.5"), Some((BigDecimal("1234.5"), false, None)))
    assertEquals(read("ca. 2,4 Blöcke"), Some((BigDecimal("2.4"), true, None)))
    assertEquals(read("-3 kwh"), Some((BigDecimal(-3), false, Some("kWh"))))
    assertEquals(read("2 mwh"), Some((BigDecimal(2), false, None)), "milli or mega: no unit")
    assertEquals(List("16^4", "2 bis 3", "zwei", "", "ca.").map(read), List.fill(5)(None))
  }
}
