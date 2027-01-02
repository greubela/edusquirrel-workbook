package it.evadid.workbook.content

import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.core.util.TestResults.orFail

import it.evadid.vm.execution.{FunctionReference, ProgramValue}

import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookId, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.grading.{Assessment, Verdict}
import it.evadid.workbook.abstractions.scaffolding.Hint
import it.evadid.workbook.abstractions.annotation.AnnotationFormat
import it.evadid.workbook.abstractions.feedback.{FeedbackFailure, FeedbackOutcome, FeedbackRecord, FeedbackSource}
import it.evadid.core.util.error.FailureCause
import it.evadid.vm.execution.{ProgramLog, ProgramLogEntry, ProgramLogEvent, ProgramRunRecord, RunObservations}
import it.evadid.vm.execution.{ProgramEntry, ProgramRunRequest}
import it.evadid.vm.execution.data.ListCommand
import it.evadid.vm.execution.ExecutionOutcome
import it.evadid.vm.modules.{ModuleCommand, SystemCommand}
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleStitchMode}
import it.evadid.vm.naming.BeEntityName
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.*
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.sync.model.InteractionHistoryJson

import java.time.Instant
import it.evadid.core.util.io.Snapshots
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.EvacuationFlowStrategy
import it.evadid.workbook.interactions.evacuation.{EvacuationFloorPlan, EvacuationFlowResult, EvacuationMeasurement, EvacuationNeighbourhood, EvacuationOutcome, EvacuationSettings}
import it.evadid.core.util.io.JsonText
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.state.ProgrammingState
import it.evadid.core.datastructures.language.AppLanguage.Python
import munit.FunSuite

/** Saved histories of every format used by a published workbook, compared with reference files. A difference is a
  * change of the persisted schema: existing records stop being readable. When that is intended (there is no legacy
  * data to keep), rewrite the files with `UPDATE_PERSISTED_SNAPSHOTS=1 sbt "coreJVM/testOnly *PersistedHistorySnapshotSpec"`.
  */
class PersistedHistorySnapshotSpec extends FunSuite {
  private val directory = "modules/core/shared/src/test/resources/persisted-histories"
  private val time = Instant.parse("2026-11-28T12:00:00.123456789Z")

  private def id(n: Int) = EventId(f"00000000-0000-4000-8000-$n%012d")

  private lazy val workbooks = WorkbookRegister.pages.map(_._2().createWorkbook)
  private lazy val published = workbooks.flatMap(_.allInteractionsInThisInstance)
  // Schema samples must not change when an authored questionnaire gains or loses statements.
  private val fixedSamples: Seq[WorkbookInteractionElement[? <: InteractionFormat]] = Seq(
    AssignmentInteraction.likert(ElementId("snapshot-survey"), None,
      Seq.tabulate(8)(i => LanguageMapContentId(s"snapshot/statement-$i")),
      Seq.tabulate(5)(i => LanguageMapContentId(s"snapshot/scale-$i"))))
  // One element per remaining format, named by workbook and element so that the samples do not depend on the catalog's order.
  private val sampleElements: Seq[(String, String)] = Seq(
    "workbookTest" -> "Turtle-Recreate-2",
    "workbookTest" -> "demo-feedback-1",
    "workbookTest" -> "evacuation-construct-floor",
    "workbookTest" -> "evacuation-flow",
    "workbookTest" -> "evacuation-simulation",
    "workbookTest" -> "mail-simulator-demo",
    "workbookTest" -> "network-training-demo",
    "workbookTest" -> "qr-summary-create",
    "workbookTest" -> "sql-students-demo",
    "workbookEvacuation" -> "evacuation-budget-AddAssembly",
    "workbookEvacuation" -> "evacuation-door-observation-plot",
    "workbookEvacuation" -> "evacuation-door-observation-relationship",
    "PlantWorkshop" -> "plant-combined-reorder",
    "PlantWorkshop" -> "plant-wiring-slideshow-a",
    "workbookBlockchain" -> "blockchain-ledger-bitcoin-ledger",
    "workbookBlockchain" -> "blockchain-pow-mining-lab",
    "workbookBlockchain" -> "blockchain-hash-collision",
    "workbookBlockchain" -> "blockchain-trust-last-payment-flow-chain",
    "workbookBlockchain" -> "blockchain-hash-sha-compare",
    "workbookImageRecognition" -> "image-everyday-find-cats-marks",
    "workbookFaceRecognition" -> "face-s3-count-groups",
    "workbookImageRecognition" -> "image-pixel-experiment",
    "workbookImageRecognition" -> "image-binary-pixels-guessing-game-rounds",
    "workbookImageRecognition" -> "image-pool-neuron",
    "EmbroideryWorkbook" -> "embroidery-explore-counting",
    "EmbroideryWorkbook" -> "embroidery-condition-run",
    "CompressionWorkbook" -> "answer-intro-ethics",
    "workbookPhishing" -> "phishing-unicode")
  private lazy val samples: Seq[WorkbookInteractionElement[? <: InteractionFormat]] =
    fixedSamples ++ sampleElements.map(sampleElement)

  /** The only interaction `element` of the only workbook `workbook`. */
  private def sampleElement(workbook: String, element: String): WorkbookInteractionElement[? <: InteractionFormat] =
    workbooks.filter(_.workbookId == WorkbookId(workbook)) match {
      case Seq(only) => only.allInteractionsInThisInstance.filter(_.elementId == ElementId(element)) match {
        case Seq(interaction) => interaction
        case found => fail(s"$workbook has ${found.size} interactions $element, expected one")
      }
      case found => fail(s"${found.size} workbooks $workbook, expected one")
    }

  /** An answer, a grading start and result, and a hint for `interaction`'s default answer, with fixed IDs and times. */
  private def history[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): InteractionHistory[F] = {
    val format = interaction.interactionFormat
    val answer = interaction.defaultValue
    val base = InteractionHistory.empty(format).addEvent(AnswerChangedEvent[F](answer, time, UpdateImportance.MAJOR, id(1)))
    val reference = base.referenceOf(answer)
    val graded = interaction.gradingElements.headOption.fold(base) { grader =>
      val source = InteractionFormat.gradingSource(format, grader.reference)
      base.addEvent(FeedbackRequestedEvent[F](source, reference, time.plusNanos(1), eventId = id(2)))
        .addEvent(FeedbackEndedEvent[F](FeedbackRecord(source, reference, FeedbackOutcome.Completed(Assessment[InteractionFormat.Grading[F]](Verdict.Incorrect,
          Some(WorkbookContent(LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(English -> "Feedback")))), None)), time.plusNanos(2)),
          eventId = id(3)))
    }
    val hinted = interaction.scaffoldingElements.headOption.fold(graded) { scaffolder =>
      val source = InteractionFormat.hintSource(format, scaffolder.reference)
      graded.addEvent(FeedbackEndedEvent[F](FeedbackRecord(source, reference, FeedbackOutcome.Completed(
        Hint[InteractionFormat.Scaffolding[F]](LanguageMap.mapBasedLanguageMap(Map(English -> "Hint")), scaffolder.scaffoldingEntity, None)),
        time.plusNanos(3)), eventId = id(4)))
    }
    val annotated = interaction.annotators.zipWithIndex.foldLeft(hinted) { case (history, (annotator, index)) =>
      history.addEvent(FeedbackRequestedEvent[F](FeedbackSource.Annotation(annotator.format), reference, time.plusNanos(4), eventId = id(5 + 2 * index)))
        .addEvent(FeedbackEndedEvent[F](FeedbackRecord(FeedbackSource.Annotation(annotator.format), reference,
          FeedbackOutcome.Failed(FeedbackFailure(FailureCause.Unreachable, "Error"), Some(sampleAnnotation(annotator.format))), time.plusNanos(5)),
          eventId = id(6 + 2 * index)))
    }
    annotated
  }

  /** `interaction`'s [[history]] as saved, its events ordered by ID. */
  private def sample[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): String = {
    val json = ujson.read(InteractionHistoryJson.fromHistory(interaction.interactionFormat, history(interaction)).serialized)
    json("historyJson")("events")("values") = ujson.Arr.from(json("historyJson")("events")("values").arr.sortBy(_("eventId").str))
    json.render(indent = 2) + "\n"
  }

  /** One turtle command of each kind, as a run records them compactly. */
  private val everyTurtleCommand: List[TurtleCommand[Double]] = {
    import TurtleCommand.*
    List(Forward(100), Backward(1.5), Left(90), Right(45), SetHeading(0), SetX(1), SetY(2), Dot(3), PenSize(4), Speed(5),
      Goto(1, 2), Towards(3, 4), ArcLeft(10, 90), ArcRight(10, 180), PenUp, PenDown, ShowTurtle, HideTurtle, Home, Reset,
      Clear, Circle(50), Circle(50, None, Some(6)), Circle(50, Some(180), Some(6)), Color("red"), Write("Hi 'there'"),
      Stitch(TurtleStitchMode.Satin, Seq(2, 3), Seq("a")), Unsupported(BeEntityName.fromCodeString("wobble"), Seq(1), Seq("b")))
  }

  /** A value of every annotation format with each of its parts. */
  private def sampleAnnotation[A](format: AnnotationFormat[?, A]): A = format match {
    case AnnotationFormat.ProgramRunFormat => ProgramRunRecord.Console(
      ProgramRunRequest(ProgramEntry.Call(FunctionReference("sort"), Seq(ProgramValue.NumberList(Seq(2, 1))))),
      ExecutionOutcome.Completed, ProgramLog((List(ModuleCommand.System(SystemCommand.PrintToOut("Output\n")),
        ModuleCommand.System(SystemCommand.PrintToErr("Error\n"))) ++ everyTurtleCommand.map(ModuleCommand.Turtle(_)))
        .map(command => ProgramLogEvent(Instant.EPOCH, ProgramLogEntry.Module(command))).toVector),
      RunObservations(Vector(Vector(1, 2)), List(ListCommand.Get(0, 2), ListCommand.Set(0, 1)), Some(1),
        Map(TurtleOperations.reference("forward") -> 1)))
    case AnnotationFormat.EvacuationFlowResultFormat => EvacuationFlowResult(EvacuationFlowStrategy.MultipleGoal30, 2400, 3, 7,
      List(900L, 1800L, 2400L))
    case AnnotationFormat.EvacuationGridRunFormat => EvacuationMeasurement("Run", EvacuationFloorPlan.sketched("PP.E"),
      EvacuationSettings(EvacuationNeighbourhood.Eight, 1.5), 3, 0, EvacuationOutcome.Evacuated)
  }

  test("published formats are covered") {
    val sampled = samples.map(_.interactionFormat.persistedName)
    assertEquals(sampled.diff(sampled.distinct), Nil, "formats with more than one sample")
    assertEquals(published.map(_.interactionFormat.persistedName).distinct.diff(sampled), Nil, "formats without a sample")
    published.foreach(interaction => interaction.annotators.foreach(annotator =>
      assert(interaction.interactionFormat.annotationFormats.contains(annotator.format),
        s"${interaction.keyForSerialization} generates ${annotator.format.persistedName}, which ${interaction.interactionFormat.persistedName} does not list")))
  }

  test("saved histories keep their persisted schema for every format") {
    val differences = samples.flatMap { interaction =>
      val path = s"$directory/${interaction.interactionFormat.persistedName}.json"
      val written = sample(interaction)
      Option.when(!Snapshots.matches(path, written))(interaction.interactionFormat.persistedName)
    }
    assertEquals(differences, Nil, "persisted schema changed for these formats; see the spec's comment")
  }

  test("a saved history of every format reads back as written, its answer included") {
    samples.foreach { interaction =>
      val read = InteractionHistoryJson.deserialize(sample(interaction)).typedAs(interaction.interactionFormat).orFail
      assertEquals(read, history(interaction), interaction.interactionFormat.persistedName)
    }
  }

  test("a program saved as a tree, with its lists, objects and abstract classes, keeps its persisted schema") {
    val program = ProgrammingState.fromRaw("from abc import ABC, abstractmethod\n\nclass Animal(ABC):\n    def __init__(self, name: str):\n        self.name = name\n\n" +
      "    @abstractmethod\n    def sound(self) -> str:\n        pass\n\nclass Cat(Animal):\n    def __init__(self, name: str):\n        super().__init__(name)\n\n" +
      "    def sound(self) -> str:\n        return \"Meow\"\n\ncats = [Cat(\"Mia\")]\nages = {\"Mia\": 3}\nprint(cats[0].sound(), ages[\"Mia\"], {1, 2})\n", Python).toBeExpression.expression
    val written = ujson.read(JsonText.write[BeExpression](program)).render(indent = 2) + "\n"
    assert(Snapshots.matches(s"$directory/programs/objects.json", written), "persisted schema changed; see the spec's comment")
    assertEquals(JsonText.read[BeExpression](written), program)
  }

  test("saved restorations keep their persisted schema beside unchanged answer events") {
    val interaction = TextInteraction(ElementId("snapshot-text"))
    val format = interaction.interactionFormat
    val history = InteractionHistory.empty(format)
      .addEvent(AnswerChangedEvent[format.type]("written", time, UpdateImportance.MAJOR, id(1)))
      .addEvent(AnswerRestoredEvent[format.type](interaction.defaultValue, None, time.plusNanos(1), UpdateImportance.MINOR, id(2)))
      .addEvent(AnswerRestoredEvent[format.type]("written", Some(id(1)), time.plusNanos(2), UpdateImportance.MINOR, id(3)))
    val json = ujson.read(InteractionHistoryJson.fromHistory(format, history).serialized)
    json("historyJson")("events")("values") = ujson.Arr.from(json("historyJson")("events")("values").arr.sortBy(_("eventId").str))
    val written = json.render(indent = 2) + "\n"
    val path = s"$directory/restorations/${format.persistedName}.json"
    assert(Snapshots.matches(path, written), "persisted schema changed; see the spec's comment")
    assertEquals(InteractionHistoryJson.deserialize(written).typedAs(format).orFail, history)
  }
}
