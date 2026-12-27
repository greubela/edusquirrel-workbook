package it.evadid.core.util.io

import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat

import it.evadid.workbook.session.MailCommands.SendMailRequest
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.display.TwoColumnPanel
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.core.util.io.CodecLaws.assertRoundTrips
import munit.FunSuite
import upickle.default.*

class SystematicDerivedCodecSpec extends FunSuite {
  test("protocol request records expose their own derived codec") {
    assertRoundTrips(SendMailRequest("a@example.com", "学校", "body\nline two", Nil))
  }
  test("workbook containers round-trip through the canonical element codec") {
    val panel = TwoColumnPanel(ElementId("panel"), TextInteraction(ElementId("left")), TextInteraction(ElementId("right")))
    assertRoundTrips(panel)
    assertRoundTrips[WorkbookElement](panel)
  }
  test("workbook interface readers reject incompatible element kinds") {
    val panel: WorkbookElement = TwoColumnPanel(ElementId("panel"), TextInteraction(ElementId("left")), TextInteraction(ElementId("right")))
    intercept[Exception](read[WorkbookInteractionElement[TextInteractionFormat.type]](write(panel)))
  }

  test("standalone section snapshots include prerequisites outside their child list") {
    import it.evadid.core.datastructures.language.LanguageMapContentId
    import it.evadid.workbook.elements.structure.WorkbookSection
    import WorkbookSection.WorkbookSectionMetadata
    val first = WorkbookSection(ElementId("first"), WorkbookSectionMetadata(LanguageMapContentId("first/title")), List(TextInteraction(ElementId("one"))))
    val second = WorkbookSection(ElementId("second"), WorkbookSectionMetadata(LanguageMapContentId("second/title"), List(first), List(first)),
      List(TwoColumnPanel(ElementId("panel"), TextInteraction(ElementId("left")), TextInteraction(ElementId("right")))))
    assertRoundTrips(second)
    assertRoundTrips[WorkbookElement](second)
  }

  test("workbook snapshots reject conflicting definitions with the same id") {
    val value: WorkbookElement = TwoColumnPanel(ElementId("root"), TextInteraction(ElementId("same")),
      TwoColumnPanel(ElementId("same"), TextInteraction(ElementId("left")), TextInteraction(ElementId("right"))))
    intercept[IllegalArgumentException](write(value))
  }

  test("Snap primitive defaults round-trip as JSON numbers, strings and booleans") {
    import it.evadid.vm.state.snap.SnapBlockCatalog.*
    ExtraPrimitives.flatMap(_.extraSpec).foreach(assertRoundTrips(_))
    val value = ExtraBlockSpec("example", "motion", List(ujson.Num(10), ujson.Num(1.25), ujson.Bool(true), ujson.Str("学校")))
    assertRoundTrips(value)
    assertEquals(read[ExtraBlockSpec](write(value)).defaults, value.defaults)
  }

  test("Snap primitive defaults reject structured and non-finite JSON values") {
    import it.evadid.vm.state.snap.SnapBlockCatalog.ExtraBlockSpec
    List(ujson.Null, ujson.Arr(1), ujson.Obj("x" -> 1), ujson.Num(Double.NaN),
      ujson.Num(Double.PositiveInfinity), ujson.Num(Double.NegativeInfinity)).foreach { invalid =>
      intercept[IllegalArgumentException](ExtraBlockSpec("invalid", "motion", List(invalid)))
    }
    intercept[Exception](read[ExtraBlockSpec]("""{"spec":"invalid","category":"motion","defaults":[{}]}"""))
  }

  test("derived interaction-state codecs write the same JSON as their formats' serializers") {
    import it.evadid.workbook.interactions.matching.MatchingInteractionState
    import it.evadid.workbook.interactions.codeTaskToggle.CodeTaskToggleState
    import it.evadid.workbook.interactions.sorting.sortingReasonExercise.SortingReasonInteractionState
    def compatible[T: ReadWriter](value: T, serializer: it.evadid.core.util.io.Serializer[T]): Unit = {
      assertRoundTrips(value)
      assertEquals(writeJs(value), ujson.read(serializer.serialize(value)))
      assertEquals(read[T](serializer.serialize(value)), value)
    }

    compatible(MatchingInteractionState(List(Some(1), None)), MatchingInteractionState.serializer)
    assertRoundTrips(CodeTaskToggleState(false, "print('hello')"))
    assertRoundTrips(SortingReasonInteractionState.initial(3))
  }

  test("atomic type codecs restore registered executable literal policies") {
    import it.evadid.vm.types.BeDataType
    for (value <- List(BeDataType.String, BeDataType.Int, BeDataType.Numeric, BeDataType.Boolean)) {
      assert(assertRoundTrips(value) eq value)
      assert(readBinary[BeDataType](writeBinary(value)) eq value)
    }
  }
}
