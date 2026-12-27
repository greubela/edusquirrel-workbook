package it.evadid.workbook.history

import it.evadid.vm.execution.{ProgramEntry, ProgramLog, ProgramRunRequest}

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.execution.{ProgramLogEvent, ProgramLogKind, ProgramRunRecord}
import it.evadid.workbook.abstractions.{FeedbackEntity, GraderReference, InteractionFormat}
import it.evadid.workbook.abstractions.InteractionFormat.ProgrammingExerciseFormat
import it.evadid.workbook.abstractions.annotation.*
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.PyodideTraceFormat
import it.evadid.workbook.history.events.*
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackRecord, FeedbackSource, FeedbackState}
import it.evadid.workbook.abstractions.feedback.FeedbackRecordSyntax.*
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.sync.UpdateImportance
import munit.FunSuite
import upickle.default.*

import java.time.Instant
import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}

/** Saved annotations: their events, codecs and the projections and cleanups that include them. */
class AnnotationHistorySpec extends FunSuite {
  private type F = ProgrammingExerciseFormat.type
  private val format: F = ProgrammingExerciseFormat
  private val codecs = InteractionFormat.codecsFor(format)
  private val at = Instant.parse("2026-11-29T12:00:00.123456789Z")
  private val program = ProgrammingState.fromRaw("print('学校')\n", Python)

  private def ref(state: ProgrammingState) = InteractionFormat.referenceOf(format, state)

  private val log = Vector(ProgramLogEvent(at, ProgramLogKind.Output, "学校\n"), ProgramLogEvent(at, ProgramLogKind.Call, "Turtle -> forward(100)"))

  private val source = FeedbackSource.Annotation(PyodideTraceFormat)

  private def record(status: Ended = Ended.Completed, time: Instant = at) =
    FeedbackRecord(source, ref(program), outcomeOf(status, ProgramRunRecord.Console(ProgramRunRequest(ProgramEntry.start), log = ProgramLog(log, 3))), time)

  test("annotation events round-trip with their format's name, typed value and fixed tags") {
    val requested = FeedbackRequestedEvent[F](source, ref(program), at)
    val generated = FeedbackEndedEvent[F](record(Ended.Failed("boom")))
    Seq[InteractionEvent[F]](requested, generated).foreach { event =>
      val text = codecs.eventSerializer.serialize(event)
      assertEquals(codecs.eventSerializer.deserialize(text), event)
    }
    val json = ujson.read(codecs.eventSerializer.serialize(generated))
    assertEquals(json("$type").str, "FeedbackEndedEvent")
    assertEquals(json("record")("source")("format").str, "ProgramTrace")
    assertEquals(json("record")("outcome")("failure")("cause").str, "Internal")
    assertEquals(json("record")("outcome")("partial")("log")("omitted").num, 3.0)
    assertEquals(json("record")("time").str, "2026-11-29T12:00:00.123456789Z")
    assertEquals(ujson.read(codecs.eventSerializer.serialize(requested))("source")("format").str, "ProgramTrace")
    val history = InteractionHistory[F](format, InteractionEvents(Set(AnswerChangedEvent[F](program, at, UpdateImportance.MAJOR), requested, generated)))
    assertEquals(codecs.historySerializer.deserialize(codecs.historySerializer.serialize(history)), history)
  }

  test("a record of an unknown annotation format cannot be read") {
    val json = ujson.read(write[FeedbackRecord[?]](record()))
    json("source")("format") = "Unknown"
    intercept[Exception](read[FeedbackRecord[?]](json))
    assertEquals(read[AnnotationFormat[?, ?]](ujson.Str("ProgramTrace")), PyodideTraceFormat)
  }

  test("requests of every kind are kept as MAJOR events") {
    assertEquals(GradingStartedEvent[F](ref(program), at, GraderReference("g")).updateImportance, UpdateImportance.MAJOR)
    assertEquals(ScaffoldingStartedEvent[F](ref(program), at, FeedbackEntity.LlmEntity).updateImportance, UpdateImportance.MAJOR)
    assertEquals(FeedbackRequestedEvent[F](source, ref(program), at).updateImportance, UpdateImportance.MAJOR)
    assertEquals(FeedbackEndedEvent[F](record()).updateImportance, UpdateImportance.MAJOR)
  }

  test("annotations belong to their answer: cleanups drop them with it, and confirmations include them") {
    val typed = ProgrammingState.fromRaw("print(2)\n", Python)
    val history = InteractionHistory.empty(format)
      .addState(InteractionState(program, UpdateImportance.MAJOR, at))
      .addFeedbackRequest(source, program, at.plusSeconds(1))
      .addFeedback(record(time = at.plusSeconds(2)))
      .addState(InteractionState(typed, UpdateImportance.TEMPORARY, at.plusSeconds(3)))
      .addFeedbackRequest(source, typed, at.plusSeconds(4))
      .addState(InteractionState(program, UpdateImportance.MAJOR, at.plusSeconds(5)))
    val cleaned = history.cleanedHistory()
    assertEquals(cleaned.sourcedEvents.map(_.state), Set(ref(program)), "the superseded TEMPORARY answer's request goes")
    assertEquals(cleaned.latestAnswerEvents.collect { case event: SourcedFeedbackEvent[F] => event }, cleaned.sourcedEvents)
    assert(history.sourcedEvents.exists(event => event.state == ref(typed) && event.isInstanceOf[FeedbackRequestedEvent[?]]))
    assertEquals(history.recordedAnnotation(PyodideTraceFormat, typed), None)
  }

  test("cleaning drops stopped and failed annotations that a completed one of the same answer and format supersedes") {
    val typed = ProgrammingState.fromRaw("print(2)\n", Python)
    val answered = InteractionHistory.empty(format).addState(InteractionState(program, UpdateImportance.MAJOR, at))
      .addState(InteractionState(typed, UpdateImportance.MAJOR, at.plusSeconds(1)))

    def statuses(history: InteractionHistory[F], state: ProgrammingState) = history.sourcedEvents.collect {
      case event: FeedbackEndedEvent[F] if event.record.state == ref(state) => event.record.ended
    }

    // The same time, as Scala.js's millisecond clock gives a completed result and a stop right after it.
    val cleaned = answered.addFeedback(record(time = at.plusSeconds(2)))
      .addFeedback(record(Ended.Stopped, at.plusSeconds(2)))
      .addFeedback(record(Ended.Failed("late"), at.plusSeconds(3)))
      .addFeedbackRequest(source, program, at.plusSeconds(4))
      .addFeedback(FeedbackRecord(source, ref(typed), outcomeOf(Ended.Stopped, ProgramRunRecord.Console(ProgramRunRequest(ProgramEntry.start), log = ProgramLog(log, 3))), at.plusSeconds(5)))
      .cleanedHistory()
    assertEquals(statuses(cleaned, program), Set[Ended](Ended.Completed))
    assertEquals(cleaned.recordedAnnotation(PyodideTraceFormat, program).map(_.ended), Some(Ended.Completed))
    assertEquals(statuses(cleaned, typed), Set[Ended](Ended.Stopped), "without a completed result a stop stays")
    assertEquals(cleaned.sourcedEvents.count(_.isInstanceOf[FeedbackRequestedEvent[?]]), 1, "requests stay")
  }

  test("a completed run supersedes only stopped and failed runs of the same main method; completion wins a time tie") {
    import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
    def main(owner: String) = Some(StructurePath(Vector(StructureDefinition(StructureType.Class, owner),
      StructureDefinition(StructureType.Function, "main", Some(Vector("String[]"))))))

    def run(status: Ended, main: Option[StructurePath], seconds: Int) =
      FeedbackRecord(source, ref(program), outcomeOf(status, ProgramRunRecord.Console(ProgramRunRequest(ProgramEntry.Startup(main)), log = ProgramLog(log, 0))), at.plusSeconds(seconds))

    def runs(history: InteractionHistory[F]) = history.sourcedEvents.collect {
      case event: FeedbackEndedEvent[F] => event.record.ended -> event.record.outcome.arrived.collect { case run: ProgramRunRecord => run }.flatMap(_.main)
    }

    val answered = InteractionHistory.empty(format).addState(InteractionState(program, UpdateImportance.MAJOR, at))
    // First's run stopped for Second's, at the same time on a coarse clock; Second's earlier failure is superseded.
    val cleaned = answered.addFeedback(run(Ended.Failed("boom"), main("Second"), 1))
      .addFeedback(run(Ended.Stopped, main("First"), 2))
      .addFeedback(run(Ended.Completed, main("Second"), 2))
      .cleanedHistory()
    assertEquals(runs(cleaned), Set[(Ended, Option[StructurePath])](Ended.Stopped -> main("First"),
      Ended.Completed -> main("Second")), "another main's stopped run stays")
    assertEquals(cleaned.recordedAnnotation(PyodideTraceFormat, program).map(_.value.main), Some(main("Second")))
    assertEquals(cleaned.annotationForState(PyodideTraceFormat, program, AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(main("Second"))))), FeedbackState.Ended(FeedbackOutcome.Completed(
      ProgramRunRecord.Console(ProgramRunRequest(ProgramEntry.Startup(main("Second"))), log = ProgramLog(log, 0))), at.plusSeconds(2)))
    val completedFirst = cleaned.addFeedback(run(Ended.Completed, main("First"), 3)).cleanedHistory()
    assertEquals(runs(completedFirst), Set[(Ended, Option[StructurePath])](Ended.Completed -> main("First"),
      Ended.Completed -> main("Second")), "First's completed run supersedes its stop")
  }

  test("a console run keeps its latest entries and counts the omitted ones; parts append") {
    val many = (1 to ProgramLog.maxEntries + 7).map(i => ProgramLogEvent(at, ProgramLogKind.Output, s"$i\n"))
    // Parts name the main method their run started at; the run keeps it.
    val main = StructurePath.moduleCode / StructureDefinition(StructureType.Function, "main")
    val request = ProgramRunRequest(ProgramEntry.Startup(Some(main)))
    val trace = ProgramRunRecord.of(request, many)
    assertEquals(trace.log.entries.size, ProgramLog.maxEntries)
    assertEquals(trace.log.omitted, 7)
    assertEquals(trace.log.entries.head.message, "8\n")
    val parts = PyodideTraceFormat.append(PyodideTraceFormat.append(ProgramRunRecord.empty(request), ProgramRunRecord.of(request, many.take(5))),
      ProgramRunRecord.of(request, many.drop(5)))
    assertEquals(parts, trace)
    assertEquals(read[ProgramRunRecord](write(trace)), trace)
  }

  test("interaction formats list the annotations their histories may hold; others are rejected when added or read") {
    assertEquals(InteractionFormat.registry.all.filter(_.annotationFormats.nonEmpty).map(_.persistedName).toSet, Set("ProgrammingExerciseFormat",
      "ProgrammingExerciseWithLlmScaffoldingAndGrading", "TurtleRecreateShapeInteractionFormat", "SortListExerciseFormat", "EvacuationFlowInteractionFormat"))
    assertEquals(format.annotationFormats, AnnotationFormat.programRuns :+ AnnotationFormat.ProgramTestRunFormat)
    type T = InteractionFormat.TextInteractionFormat.type
    val text = InteractionFormat.TextInteractionFormat
    val foreign = FeedbackRequestedEvent[T](source, InteractionFormat.referenceOf(text, "answer"), at)
    intercept[IllegalArgumentException](InteractionHistory.empty(text).addEvent(foreign))
    // A saved event of an unlisted annotation cannot be read into the history.
    val saved = ujson.read(codecs.eventSerializer.serialize(FeedbackRequestedEvent[F](source, ref(program), at))).render()
    intercept[IllegalArgumentException](InteractionFormat.codecsFor(text).eventSerializer.deserialize(saved))
  }
}
