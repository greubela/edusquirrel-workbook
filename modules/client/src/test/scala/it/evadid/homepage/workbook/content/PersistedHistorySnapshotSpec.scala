package it.evadid.homepage.workbook.content

import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContentId, WorkbookContent}
import it.evadid.homepage.webElements.editor.code.EditorDomSuite
import it.evadid.homepage.workbook.content.test.CreateTestWorkbook
import it.evadid.workbook.abstractions.{FeedbackEntity, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.grading.{GradingResult, GradingStatus}
import it.evadid.workbook.abstractions.scaffolding.{ScaffoldingResult, ScaffoldingStatus}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRecord, AnnotationStatus}
import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
import it.evadid.vm.simulation.python.{ProgramLogEvent, ProgramLogKind, ProgramTrace}
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.matching.LikertScaleInteraction
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.*
import it.evadid.workbook.sync.UpdateImportance
import it.evadid.workbook.sync.model.InteractionHistoryJson

import java.time.Instant
import scala.scalajs.js

/** Saved histories of every format used by a published workbook, compared with reference files. A difference is a
  * change of the persisted schema: existing records stop being readable. When that is intended (there is no legacy
  * data to keep), rewrite the files with `UPDATE_PERSISTED_SNAPSHOTS=1 sbt client/testOnly *PersistedHistorySnapshotSpec`.
  */
class PersistedHistorySnapshotSpec extends EditorDomSuite {
  private val directory = "modules/client/src/test/resources/persisted-histories"
  private val fs = js.Dynamic.global.require("fs")
  private val update = js.Dynamic.global.process.env.UPDATE_PERSISTED_SNAPSHOTS.asInstanceOf[js.UndefOr[String]].contains("1")
  private val time = Instant.parse("2026-11-28T12:00:00.123456789Z")
  private def id(n: Int) = EventId(f"00000000-0000-4000-8000-$n%012d")

  // The test workbook first, so that the sample answers change with the fixtures rather than with course content.
  private val factories = ("design" -> CreateTestWorkbook.apply) +:
    DigitalWorkbookCatalog.entries.flatMap(entry => entry.native.map(native => entry.id -> native.factory))
  // Schema samples must not change when an authored questionnaire gains or loses statements.
  private val fixedSamples: Seq[WorkbookInteractionElement[? <: InteractionFormat]] = Seq(
    LikertScaleInteraction("snapshot-survey", None,
      Seq.tabulate(8)(i => LanguageMapContentId(s"snapshot/statement-$i")),
      Seq.tabulate(5)(i => LanguageMapContentId(s"snapshot/scale-$i"))))
  private lazy val samples: Seq[WorkbookInteractionElement[? <: InteractionFormat]] =
    (fixedSamples ++ factories.flatMap((_, factory) => factory(null).createWorkbook.allInteractionsInThisInstance.sortBy(_.keyForSerialization)))
      .distinctBy(_.interactionFormat.name)

  /** An answer, a grading start and result, and a hint for `interaction`'s default answer, with fixed IDs and times. */
  private def history[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): InteractionHistory[F] = {
    val format = interaction.interactionFormat
    val answer = interaction.defaultValue
    val base = InteractionHistory.empty(format).addEvent(AnswerChangedEvent[F](answer, time, UpdateImportance.MAJOR, id(1)))
    val reference = base.referenceOf(answer)
    val graded = interaction.gradingElements.headOption.fold(base) { grader =>
      base.addEvent(GradingStartedEvent[F](reference, time.plusNanos(1), grader.reference, eventId = id(2)))
        .addEvent(GradingCompletedEvent[F](GradingResult(grader, answer, GradingStatus.Incorrect,
          Some(WorkbookContent(LanguageMap.mapBasedLanguageMap[HumanLanguage](Map(English -> "Feedback")))), None, time.plusNanos(2)).record(reference),
          eventId = id(3)))
    }
    val hinted = interaction.scaffoldingElement.fold(graded) { scaffolder =>
      graded.addEvent(ScaffoldingCompletedEvent[F](ScaffoldingResult[InteractionFormat.State[F], InteractionFormat.Scaffolding[F]](answer,
        ScaffoldingStatus.ScaffoldingFeedback(LanguageMap.mapBasedLanguageMap(Map(English -> "Hint"))), scaffolder.scaffoldingEntity, None,
        time.plusNanos(3)).record(reference), eventId = id(4)))
    }
    val annotated = interaction.annotationElements.zipWithIndex.foldLeft(hinted) { case (history, (annotator, index)) =>
      history.addEvent(AnnotationRequestedEvent[F](reference, time.plusNanos(4), annotator.format, eventId = id(5 + 2 * index)))
        .addEvent(AnnotationGeneratedEvent[F](AnnotationRecord(reference, annotator.format, AnnotationStatus.Failed("Error"),
          sampleAnnotation(annotator.format), time.plusNanos(5)), eventId = id(6 + 2 * index)))
    }
    annotated
  }

  /** `interaction`'s [[history]] as saved, its events ordered by ID. */
  private def sample[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): String = {
    val json = ujson.read(InteractionHistoryJson.fromHistory(interaction.interactionFormat, history(interaction)).serialized)
    json("historyJson")("events")("values") = ujson.Arr.from(json("historyJson")("events")("values").arr.sortBy(_("eventId").str))
    json.render(indent = 2) + "\n"
  }

  /** A value of every annotation format with each of its parts. */
  private def sampleAnnotation[A](format: AnnotationFormat[?, A]): A = format match {
    case AnnotationFormat.ProgramTraceFormat => ProgramTrace(Vector(ProgramLogEvent(time, ProgramLogKind.Output, "Output\n"),
      ProgramLogEvent(time, ProgramLogKind.Call, "Turtle -> forward(100)"), ProgramLogEvent(time, ProgramLogKind.Error, "Error\n")), 1,
      Some(StructurePath(Vector(StructureDefinition(StructureType.Class, "Main"),
        StructureDefinition(StructureType.Function, "main", Some(Vector("String[]")))))))
  }

  test("published formats are covered") {
    assert(samples.size >= 10, samples.map(_.interactionFormat.name).toString)
    val published = factories.flatMap((_, factory) => factory(null).createWorkbook.allInteractionsInThisInstance)
    published.foreach(interaction => interaction.annotationElements.foreach(annotator =>
      assert(interaction.interactionFormat.annotationFormats.contains(annotator.format),
        s"${interaction.keyForSerialization} generates ${annotator.format.name}, which ${interaction.interactionFormat.name} does not list")))
  }

  test("saved histories keep their persisted schema for every format") {
    val differences = samples.flatMap { interaction =>
      val path = s"$directory/${interaction.interactionFormat.name}.json"
      val written = sample(interaction)
      val saved = if fs.existsSync(path).asInstanceOf[Boolean] then Some(fs.readFileSync(path, "utf8").asInstanceOf[String]) else None
      if update then { fs.writeFileSync(path, written); None }
      else Option.when(!saved.contains(written))(interaction.interactionFormat.name)
    }
    assertEquals(differences, Nil, "persisted schema changed for these formats; see the spec's comment")
  }

  test("a saved history of every format reads back as written, its answer included") {
    samples.foreach { interaction =>
      val read = InteractionHistoryJson.deserialize(sample(interaction)).typedAs(interaction.interactionFormat)
      assertEquals(read, history(interaction), interaction.interactionFormat.name)
    }
  }

  test("saved restorations keep their persisted schema beside unchanged answer events") {
    val interaction = TextInteraction("snapshot-text")
    val format = interaction.interactionFormat
    val history = InteractionHistory.empty(format)
      .addEvent(AnswerChangedEvent[format.type]("written", time, UpdateImportance.MAJOR, id(1)))
      .addEvent(AnswerRestoredEvent[format.type](interaction.defaultValue, None, time.plusNanos(1), UpdateImportance.MINOR, id(2)))
      .addEvent(AnswerRestoredEvent[format.type]("written", Some(id(1)), time.plusNanos(2), UpdateImportance.MINOR, id(3)))
    val json = ujson.read(InteractionHistoryJson.fromHistory(format, history).serialized)
    json("historyJson")("events")("values") = ujson.Arr.from(json("historyJson")("events")("values").arr.sortBy(_("eventId").str))
    val written = json.render(indent = 2) + "\n"
    val path = s"$directory/restorations/${format.name}.json"
    if update then fs.writeFileSync(path, written)
    else assertEquals(fs.readFileSync(path, "utf8").asInstanceOf[String], written, "persisted schema changed; see the spec's comment")
    assertEquals(InteractionHistoryJson.deserialize(written).typedAs(format), history)
  }
}
