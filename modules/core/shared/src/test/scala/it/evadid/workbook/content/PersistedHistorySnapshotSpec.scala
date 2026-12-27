package it.evadid.workbook.content

import it.evadid.vm.execution.{FunctionReference, ProgramValue}

import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.content.test.CreateTestWorkbook
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.grading.{Assessment, Verdict}
import it.evadid.workbook.abstractions.scaffolding.Hint
import it.evadid.workbook.abstractions.annotation.AnnotationFormat
import it.evadid.workbook.abstractions.feedback.{FeedbackFailure, FeedbackOutcome, FeedbackRecord, FeedbackSource}
import it.evadid.core.util.error.FailureCause
import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
import it.evadid.vm.execution.python.{ProgramStep, StepFrame, StepVariable}
import it.evadid.vm.execution.{ExecutionLimits, ProgramLog, ProgramLogEntry, ProgramLogEvent, ProgramLogKind, ProgramRunRecord, RunObservations}
import it.evadid.vm.execution.{ProgramEntry, ProgramRunRequest}
import it.evadid.vm.execution.data.ListCommand
import it.evadid.vm.execution.ExecutionOutcome
import it.evadid.vm.code.defining.BeCallableReference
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
import it.evadid.workbook.interactions.evacuation.EvacuationFlowResult
import munit.FunSuite

/** Saved histories of every format used by a published workbook, compared with reference files. A difference is a
  * change of the persisted schema: existing records stop being readable. When that is intended (there is no legacy
  * data to keep), rewrite the files with `UPDATE_PERSISTED_SNAPSHOTS=1 sbt "coreJVM/testOnly *PersistedHistorySnapshotSpec"`.
  */
class PersistedHistorySnapshotSpec extends FunSuite {
  private val directory = "modules/core/shared/src/test/resources/persisted-histories"
  private val time = Instant.parse("2026-11-28T12:00:00.123456789Z")

  private def id(n: Int) = EventId(f"00000000-0000-4000-8000-$n%012d")

  // The test workbook first, so that the sample answers change with the fixtures rather than with course content.
  private val factories = ("design" -> (() => CreateTestWorkbook())) +:
    DigitalWorkbookCatalog.entries.flatMap(entry => entry.native.map(native => entry.id -> native.factory))
  // Schema samples must not change when an authored questionnaire gains or loses statements.
  private val fixedSamples: Seq[WorkbookInteractionElement[? <: InteractionFormat]] = Seq(
    AssignmentInteraction.likert(ElementId("snapshot-survey"), None,
      Seq.tabulate(8)(i => LanguageMapContentId(s"snapshot/statement-$i")),
      Seq.tabulate(5)(i => LanguageMapContentId(s"snapshot/scale-$i"))))
  private lazy val samples: Seq[WorkbookInteractionElement[? <: InteractionFormat]] =
    (fixedSamples ++ factories.flatMap((_, factory) => factory().createWorkbook.allInteractionsInThisInstance.sortBy(_.keyForSerialization)))
      .distinctBy(_.interactionFormat.persistedName)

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
    case AnnotationFormat.PyodideTraceFormat => ProgramRunRecord.Stepped(ProgramRunRequest(ProgramEntry.Startup(Some(StructurePath(Vector(
      StructureDefinition(StructureType.Class, "Main"), StructureDefinition(StructureType.Function, "main", Some(Vector("String[]"))))))),
      ExecutionLimits(maxRecordedSteps = 50), recordSteps = true), ExecutionOutcome.Failed("Error"),
      Vector(ProgramLogEvent(time, ProgramLogKind.Warning, "Note\n")),
      Vector(ProgramStep(2, Vector(StepFrame(None, 5, Vector(StepVariable("total", "0"))), StepFrame(Some("square"), 2,
        Vector(StepVariable("size", "'10'")))), Vector(ProgramLogEvent(time, ProgramLogKind.Output, "Output\n"),
        ProgramLogEvent(time, ProgramLogEntry.Module(ModuleCommand.Turtle(TurtleCommand.Forward(10)))), ProgramLogEvent(time, ProgramLogKind.Call, "square(10)"),
        ProgramLogEvent(time, ProgramLogKind.Error, "Error\n")))))
    case AnnotationFormat.ProgramRunFormat => ProgramRunRecord.Console(
      ProgramRunRequest(ProgramEntry.Call(FunctionReference("sort"), Seq(ProgramValue.NumberList(Seq(2, 1))))),
      ExecutionOutcome.Completed, ProgramLog((List(ModuleCommand.System(SystemCommand.PrintToOut("Output\n")),
        ModuleCommand.System(SystemCommand.PrintToErr("Error\n"))) ++ everyTurtleCommand.map(ModuleCommand.Turtle(_)))
        .map(command => ProgramLogEvent(Instant.EPOCH, ProgramLogEntry.Module(command))).toVector, 1),
      RunObservations(Vector(Vector(1, 2)), List(ListCommand.Get(0, 2), ListCommand.Set(0, 1)), Some(1),
        Map(BeCallableReference.turtle("forward") -> 1)))
    case AnnotationFormat.EvacuationFlowResultFormat => EvacuationFlowResult(EvacuationFlowStrategy.MultipleGoal30, 2400, 3, 7,
      List(900L, 1800L, 2400L))
  }

  test("published formats are covered") {
    assert(samples.size >= 10, samples.map(_.interactionFormat.persistedName).toString)
    val published = factories.flatMap((_, factory) => factory().createWorkbook.allInteractionsInThisInstance)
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
      val read = InteractionHistoryJson.deserialize(sample(interaction)).typedAs(interaction.interactionFormat)
      assertEquals(read, history(interaction), interaction.interactionFormat.persistedName)
    }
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
    assertEquals(InteractionHistoryJson.deserialize(written).typedAs(format), history)
  }
}
