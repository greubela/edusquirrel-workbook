package it.evadid.workbook.interactions.flowChain

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.flowChain.FlowChainEditProblem.*
import it.evadid.workbook.interactions.flowChain.FlowChainPart.{Fixed, Gap}
import munit.FunSuite

class FlowChainInteractionSpec extends FunSuite {
  private def fixed(key: String) = Fixed(WorkbookContent(LanguageMapContentId(s"test/$key")))

  /** Me → ? → bank → ? → recipient */
  private val chain = FlowChainInteraction(ElementId("chain"), List(fixed("me"), Gap, fixed("bank"), Gap, fixed("recipient")))
  private def answer(gaps: Seq[String]*) = FlowChainAnswer(gaps.map(FlowGap(_)))
  private val filled = answer(List("Sparkasse", "PayPal"), List("Max"))

  test("stations are inserted, renamed, moved within and across gaps and removed at their positions") {
    assertEquals(chain.insert(filled, StationPosition(1, 1)), Right(answer(List("Sparkasse", "PayPal"), List("Max", ""))))
    assertEquals(chain.append(filled, 0), Right(answer(List("Sparkasse", "PayPal", ""), List("Max"))))
    assertEquals(chain.rename(filled, StationPosition(0, 1), " PayPal (mein Konto) "),
      Right(answer(List("Sparkasse", " PayPal (mein Konto) "), List("Max"))))
    assertEquals(chain.move(filled, StationPosition(0, 1), StationPosition(0, 0)), Right(answer(List("PayPal", "Sparkasse"), List("Max"))))
    assertEquals(chain.move(filled, StationPosition(0, 0), StationPosition(0, 1)), Right(answer(List("PayPal", "Sparkasse"), List("Max"))))
    assertEquals(chain.move(filled, StationPosition(0, 1), StationPosition(1, 1)), Right(answer(List("Sparkasse"), List("Max", "PayPal"))))
    assertEquals(chain.landsBefore(StationPosition(0, 0), StationPosition(0, 1)), StationPosition(0, 2))
    assertEquals(chain.landsBefore(StationPosition(0, 1), StationPosition(0, 0)), StationPosition(0, 0))
    val emptied = chain.remove(filled, StationPosition(1, 0))
    assertEquals(emptied, Right(answer(List("Sparkasse", "PayPal"), Nil)))
    assertEquals(emptied.flatMap(chain.insert(_, StationPosition(1, 0))), Right(answer(List("Sparkasse", "PayPal"), List(""))))
  }

  test("positions outside the gaps and answers of other dimensions are refused") {
    for (at <- List(StationPosition(2, 0), StationPosition(-1, 0), StationPosition(0, 2), StationPosition(0, -1))) {
      assertEquals(chain.remove(filled, at), Left(OutsidePosition))
      assertEquals(chain.rename(filled, at, "x"), Left(OutsidePosition))
    }
    assertEquals(chain.insert(filled, StationPosition(0, 3)), Left(OutsidePosition))
    assertEquals(chain.append(filled, 2), Left(OutsidePosition))
    assertEquals(chain.move(filled, StationPosition(0, 0), StationPosition(1, 2)), Left(OutsidePosition))
    assertEquals(chain.insert(answer(List("")), StationPosition(0, 0)), Left(DimensionMismatch))
    intercept[IllegalArgumentException](chain.validateState(answer(List(""))))
  }

  test("answers round-trip with empty gaps and special characters, and the stored gaps are checked") {
    val serializer = chain.interactionFormat.stateSerializer
    val written = answer(List(" Quotes: \"Grüße\"\n\\ ", ""), Nil)
    assertEquals(serializer.deserialize(serializer.serialize(written)), written)
    intercept[IllegalArgumentException](chain.validateState(serializer.deserialize(serializer.serialize(answer(Nil)))))
  }

  test("a chain needs a gap, and two gaps never touch") {
    intercept[IllegalArgumentException](FlowChainInteraction(ElementId("fixed"), List(fixed("me"))))
    intercept[IllegalArgumentException](FlowChainInteraction(ElementId("touching"), List(fixed("me"), Gap, Gap)))
    assertEquals(List(1, 3).map(chain.gapsBefore), List(0, 1))
  }
}
