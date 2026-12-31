package it.evadid.core.datastructures.number

import munit.FunSuite

class ReadNumberSpec extends FunSuite {
  private def read(text: String): Option[(BigDecimal, NumberBound, Option[NumberUnit])] =
    ReadNumber.parse(text).map(number => (number.value, number.bound, number.unit))

  private def measure(symbol: String): Option[NumberUnit] = MeasureUnit.parse(symbol).map(NumberUnit.Measure(_))

  private def ignored(text: String): Option[Seq[String]] =
    ReadNumber.parse(text).map(_.ignored.map(span => text.substring(span.start, span.end)))

  test("a literal has one reading: grouping by spaces and repeated marks, the single or later mark is decimal") {
    assertEquals(read("~100 500.5t"), Some((BigDecimal("100500.5"), NumberBound.Approximately, measure("t"))))
    assertEquals(read("65.536"), Some((BigDecimal("65.536"), NumberBound.Exact, None)))
    assertEquals(read("1.000.000"), Some((BigDecimal(1000000), NumberBound.Exact, None)))
    assertEquals(read("1.234,5"), Some((BigDecimal("1234.5"), NumberBound.Exact, None)))
    assertEquals(read("1,234.5"), Some((BigDecimal("1234.5"), NumberBound.Exact, None)))
    assertEquals(read("1.5e3"), Some((BigDecimal(1500), NumberBound.Exact, None)))
    assertEquals(read("-3 kwh"), Some((BigDecimal(-3), NumberBound.Exact, measure("kWh"))))
    assertEquals(read("2 mwh"), Some((BigDecimal(2), NumberBound.Exact, Some(NumberUnit.Custom("mwh")))), "milli or mega: a word of the learner's")
  }

  test("a mark before the number says how it is meant, in any letter case, followed by an optional dot") {
    assertEquals(read("ca. 10 Tonnen"), Some((BigDecimal(10), NumberBound.Approximately, measure("t"))))
    assertEquals(read("Ungefähr 3"), Some((BigDecimal(3), NumberBound.Approximately, None)))
    assertEquals(read(">= 5 kg"), Some((BigDecimal(5), NumberBound.AtLeast, measure("kg"))))
    assertEquals(read("weniger als 2 Kilowattstunden"), Some((BigDecimal(2), NumberBound.Below, measure("kWh"))))
    assertEquals(read("<0,5"), Some((BigDecimal("0.5"), NumberBound.Below, None)))
  }

  test("the number is an expression, and whatever fits no part of it is ignored and reported") {
    assertEquals(read("- 3 * 10 ^ d5 Äpfel"), Some((BigDecimal(-300000), NumberBound.Exact, Some(NumberUnit.Custom("Äpfel")))))
    assertEquals(ignored("- 3 * 10 ^ d5 Äpfel"), Some(List("d")))
    assertEquals(read("3sin(2)+ (4)").map(_._1.toDouble), Some(3 * math.sin(2) + 4))
    assertEquals(read("16^4").map(_._1), Some(BigDecimal(65536)))
    assertEquals(read("ln(e)^2").map(_._1), Some(BigDecimal(1)), "the power is of the logarithm, not of its argument")
    assertEquals(read("2^-1 + (1").map(_._1), Some(BigDecimal("1.5")), "an open bracket closes at the end")
    assertEquals(ignored("2 bis 3"), Some(List("bis", "3")))
    assertEquals(List("zwei", "", "ca.", "1/0", "sqrt(-1)").map(read), List.fill(5)(None))
  }

  test("the number's expression is exact for Algebrite and stands where the number stands") {
    val number = ReadNumber.parse("ca. 2,5 t")
    assertEquals(number.map(_.expression), Some("(25/10)"))
    assertEquals(number.map(read => "ca. 2,5 t".substring(read.number.start, read.number.end)), Some("2,5"))
  }

  test("integer mode drops the decimals and steps by one from the whole part of the exact value; the spinner keeps the mark and the unit") {
    def whole(text: String) = NumberMode.Integer.read(text).map(_.value)
    assertEquals(List("4,0", "4,9", "-4,1", "-0,5", "sqrt(3)^2").map(whole), List(4, 4, -4, 0, 3).map(value => Some(BigDecimal(value))))
    val algebrite = Map("(25/10)+((1/10))" -> "13/5", "3" -> "3", "sin((0))+(5/10)" -> "1/2", "(49/10)" -> "49/10", "-((41/10))" -> "-41/10",
      "10000*(sqrt((3)))^(2)" -> "30000")
    assertEquals(NumberMode.Decimal.stepped("ca. 2,5 t", up = true, algebrite), "ca. 2.6 t")
    assertEquals(NumberMode.Integer.stepped("~3 Äpfel", up = true, algebrite), "~4 Äpfel")
    assertEquals(NumberMode.Integer.stepped("sin(0) + 0.5 t", up = true, algebrite), "1 t")
    assertEquals(NumberMode.Integer.stepped("4,9", up = false, algebrite), "3")
    assertEquals(NumberMode.Integer.stepped("-4,1", up = true, algebrite), "-3")
    assertEquals(NumberMode.Integer.stepped("10000*sqrt(3)^2", up = true, algebrite), "30001")
    assertEquals(NumberMode.Integer.stepped("", up = false, algebrite), "-1")
  }
}
