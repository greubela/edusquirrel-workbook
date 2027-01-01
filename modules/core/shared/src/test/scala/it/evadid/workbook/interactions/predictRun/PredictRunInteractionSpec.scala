package it.evadid.workbook.interactions.predictRun

import it.evadid.core.datastructures.language.AppLanguage.{English, Python}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContentId}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.abstractions.{ElementId, WorkbookId}
import it.evadid.workbook.abstractions.grading.AcceptedAnswer
import it.evadid.workbook.authoring.WorkbookStructure
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.imageMarks.ImageMarksInteraction
import it.evadid.workbook.interactions.predictRun.PredictRunProgress.*
import it.evadid.workbook.serialization.SerializedWorkbook

class PredictRunInteractionSpec extends munit.FunSuite {
  private def drawing(length: Int) = ProgrammingState.fromRaw(s"forward($length)", Python, Set(KnownDependencies.turtle))

  private val words = PredictRunInteraction.withTextPrediction(ElementId("run"), drawing(10), ElementId("guess"))
  private val drawings = PredictRunInteraction.withDrawingChoice(ElementId("run"), drawing(10), ElementId("pick"), Seq(drawing(5), drawing(10), drawing(20)))
  private val marks = words.copy(prediction = ImageMarksInteraction(ElementId("marks"), LanguageMapContentId("test/image")))

  test("a result only follows a prediction and is final") {
    assertEquals(Open.withResult, Open)
    assertEquals((Open.withPrediction(true), Predicted.withPrediction(false)), (Predicted, Open))
    assertEquals(Predicted.withResult, ResultGenerated)
    assertEquals(ResultGenerated.withPrediction(false), ResultGenerated)
  }

  test("a run reads back with its prediction, whatever its kind") {
    for (run <- Seq(words, drawings, marks)) assertEquals(SerializedWorkbook.fromElement(run).toElement, run)
  }

  test("a graded prediction, which would tell the result, and a choice without the program's own drawing are rejected") {
    val graded = TextInteraction(ElementId("guess"), Some(TextInteraction.TextCheck(Seq(AcceptedAnswer.Spelling("line")))))
    assertEquals(PredictRunInteraction.asPrediction(graded), None)
    intercept[IllegalArgumentException](words.copy(prediction = graded))
    intercept[IllegalArgumentException](PredictRunInteraction.withDrawingChoice(ElementId("run"), drawing(10), ElementId("pick"), Seq(drawing(5))))
  }

  test("the editor changes the prediction inside a run, to an allowed one only") {
    val workbook = Workbook(WorkbookId("runs"), WorkbookMetadata(Set.empty, Set.empty, LanguageMapContentId("test/title"), LanguageConfig(Seq(English))),
      Seq(WorkbookSection(ElementId("section"), WorkbookSectionMetadata(LanguageMapContentId("test/section")), Seq(words))))
    val hinted = TextInteraction(ElementId("guess"), hintCards = Seq(LanguageMapContentId("test/hint")))
    assertEquals(WorkbookStructure.replace(workbook, hinted.elementId)(_ => hinted).map(_.sections.head.sectionContent), Right(Seq(words.copy(prediction = hinted))))
    assert(WorkbookStructure.replace(workbook, hinted.elementId)(_ => words.copy(elementId = ElementId("inner"))).isLeft)
  }
}
