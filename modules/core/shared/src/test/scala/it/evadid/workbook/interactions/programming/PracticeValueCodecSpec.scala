package it.evadid.workbook.interactions.programming


import it.evadid.workbook.abstractions.WorkbookStructuringType
import it.evadid.workbook.interactions.basic.LabeledNumberInteraction.{NumberType, NumberInteractionConfig}
import it.evadid.workbook.abstractions.grading.Verdict
import it.evadid.core.util.io.CodecLaws.assertRoundTrips
import munit.FunSuite
import upickle.default.*

class PracticeValueCodecSpec extends FunSuite {
  test("verdict codecs round trip every verdict") {
    Verdict.values.foreach { value =>
      assertEquals(read[Verdict](write(value)), value)
      assertEquals(readBinary[Verdict](writeBinary(value)), value)
      assertRoundTrips(value)
    }
  }
  test("workbook structure kinds round trip") {
    WorkbookStructuringType.values.foreach(assertRoundTrips(_))
  }
  test("number interaction configurations preserve every numeric policy") {
    NumberType.values.foreach { kind =>
      assertRoundTrips(kind)
      assertRoundTrips(NumberInteractionConfig(kind))
    }
  }
}
