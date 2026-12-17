package it.evadid.workbook.interactions.programming


import it.evadid.workbook.abstractions.WorkbookStructuringType
import it.evadid.workbook.interactions.basic.LabeledNumberInteraction.{NumberType, NumberInteractionConfig}
import it.evadid.workbook.abstractions.grading.GradingStatus
import it.evadid.core.util.io.CodecLaws.assertRoundTrips
import munit.FunSuite
import upickle.default.*

class PracticeValueCodecSpec extends FunSuite {
  test("grading status codecs preserve each refactored status variant") {
    import GradingStatus.*
    import it.evadid.distribution.command.SerializedException
    val values: List[GradingStatus] = List(Correct, PartiallyCorrect, Incorrect, NotRequested,
      TestError(SerializedException(new IllegalArgumentException("fixture"))))
    values.foreach { value =>
      for (decoded <- List(read[GradingStatus](write(value)), readBinary[GradingStatus](writeBinary(value)))) {
        assertEquals(decoded.getClass, value.getClass)
        assertEquals(writeJs(decoded), writeJs(value))
      }
    }
    assertRoundTrips(Correct)
    assertRoundTrips(Incorrect)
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
