package it.evadid.workbook.serialization

import it.evadid.core.util.io.serializer.{Persisted, PersistedNames}
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat
import it.evadid.workbook.abstractions.InteractionFormat.TextInteractionFormat
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.abstractions.scaffolding.WorkbookInteractionScaffolder
import it.evadid.workbook.history.events.*
import it.evadid.workbook.interactions.slideshow.{SlideshowGrader, SlideshowState}
import it.evadid.workbook.sync.UpdateImportance
import java.time.{LocalDateTime, ZoneOffset}
import munit.FunSuite
import upickle.default.*

/** Saved histories carry these names; they are fixed literals, so renaming a class or object keeps saved data
  * readable. Changing one of them changes the persisted schema.
  */
class PersistedNamesSpec extends FunSuite {
  private type Grader = WorkbookInteractionGrader[SlideshowState, Unit]

  test("the registries hold every format and annotation format under its declared name") {
    assertEquals(InteractionFormat.registry.names, Set(
      "TextInteractionFormat", "LabeledCheckboxInteractionFormat", "ChoiceInteractionFormat",
      "SqlCommandExerciseFormat", "QrCodeInteractionFormat",
      "BinaryPixelInteractionFormat", "PixelGuessingInteractionFormat", "LineSketchInteractionFormat", "CoordinatePlotInteractionFormat",
      "MailboxFormat",
      "AnswerTableInteractionFormat", "FlowChainInteractionFormat", "ImageMarksInteractionFormat", "PointGroupsInteractionFormat", "UnicodeComparisonInteractionFormat", "BlockchainInteractionFormat",
      "Sha256InteractionFormat", "SquareMiddleHashInteractionFormat", "ReorderInteractionFormat",
      "AssignmentInteractionFormat", "SlideshowFormat",
      "EvacuationConstructFloorInteractionFormat", "ThresholdNeuronInteractionFormat",
      "CompressionExperimentInteractionFormat", "ProgrammingExerciseFormat",
      "EvacuationExperimentFormat", "EvacuationFlowInteractionFormat",
      "FindLineInteractionFormat", "NetworkTrainingInteractionFormat", "PredictRunInteractionFormat"))
    assertEquals(AnnotationFormat.registry.names, Set("ProgramRun", "EvacuationFlowResult", "EvacuationGridRun", "ProgramTestRun"))
    InteractionFormat.registry.all.foreach(format => assert(InteractionFormat.registry.read(format.persistedName) eq format))
  }

  test("a registry rejects duplicate names and data naming an unknown value") {
    final case class Named(persistedName: String) extends Persisted
    intercept[IllegalArgumentException](PersistedNames(Seq(Named("a"), Named("a"))))
    val registry = PersistedNames(Seq(Named("a"), Named("b")))
    assertEquals(registry.find("b"), Some(Named("b")))
    assertEquals(registry.find("c"), None)
    intercept[Exception](read[Named](ujson.Str("c"))(using registry.readWriter))
  }

  test("grader types are saved under distinct declared names") {
    assertEquals(WorkbookInteractionGrader.registry.names, Set("CommandUsageGrader", "ProgrammingPermissionsGrader", "ProtectedFunctionsGrader", "ChoiceGrader", "ReorderGrader",
      "TableCellGrader", "SlideshowGrader", "RecreateShapeGrader", "TurtleCommandUsageGrader",
      "ProgramStructureGrader", "TextInputLlmGrader", "ProgrammingUnitTestGrader", "ProgramDataTestGrader", "AssignmentGrader", "ImageMarksGrader", "PointGroupsGrader",
      "MailSortingGrader", "MailLinkCheckGrader", "TextAnswerGrader", "FindLineGrader", "Sha256PrefixGrader", "HashCollisionGrader",
      "HashPreimageGrader", "MinedChainGrader", "PixelTargetGrader", "PixelGuessingGrader", "NetworkAccuracyGrader", "CompressionChallengeGrader", "RecreateWorldGrader"))
    val json = writeJs[Grader](SlideshowGrader(Seq(WorkbookElementReference(ElementId("slide"), None)), true))
    assertEquals(json("$type").str, "SlideshowGrader")
    assertEquals(read[Grader](json), SlideshowGrader(Seq(WorkbookElementReference(ElementId("slide"), None)), true): Grader)
    intercept[Exception](read[Grader](ujson.Obj("$type" -> "RenamedGrader", "isRequired" -> true)))
  }

  test("scaffolder types are identified under distinct declared names") {
    assertEquals(WorkbookInteractionScaffolder.registry.names, Set("DemoTutorScaffolder", "LlmChatScaffolder", "HintCardScaffolder"))
  }

  test("events are saved under their declared tags") {
    val format = TextInteractionFormat
    val event: InteractionEvent[format.type] = AnswerChangedEvent[format.type]("answer", LocalDateTime.of(2026, 11, 28, 12, 0).toInstant(ZoneOffset.UTC),
      UpdateImportance.MAJOR, EventId("00000000-0000-4000-8000-000000000001"))
    val json = ujson.read(format.codecs.eventSerializer.serialize(event))
    assertEquals(json("$type").str, "AnswerChangedEvent")
    assertEquals(format.codecs.eventSerializer.deserialize(ujson.write(json)), event)
  }
}
