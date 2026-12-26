package it.evadid.workbook.history

import it.evadid.vm.execution.ProgramEntry

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.execution.python.{ProgramLogEvent, ProgramLogKind, ProgramTrace}
import it.evadid.workbook.abstractions.{FeedbackEntity, GraderReference, InteractionFormat}
import it.evadid.workbook.abstractions.InteractionFormat.ProgrammingExerciseFormat
import it.evadid.workbook.abstractions.annotation.*
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.PyodideTraceFormat
import it.evadid.workbook.history.events.*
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

  private def record(status: AnnotationStatus = AnnotationStatus.Completed, time: Instant = at) =
    AnnotationRecord(ref(program), PyodideTraceFormat, status, ProgramTrace(log, 3, ProgramEntry.start), time)

  test("annotation events round-trip with their format's name, typed value and fixed tags") {
    val requested = AnnotationRequestedEvent[F](ref(program), at, PyodideTraceFormat)
    val generated = AnnotationGeneratedEvent[F](record(AnnotationStatus.Failed("boom")))
    Seq[InteractionEvent[F]](requested, generated).foreach { event =>
      val text = codecs.eventSerializer.serialize(event)
      assertEquals(codecs.eventSerializer.deserialize(text), event)
    }
    val json = ujson.read(codecs.eventSerializer.serialize(generated))
    assertEquals(json("$type").str, "AnnotationGeneratedEvent")
    assertEquals(json("record")("format").str, "ProgramTrace")
    assertEquals(json("record")("value")("omitted").num, 3.0)
    assertEquals(json("record")("time").str, "2026-11-29T12:00:00.123456789Z")
    assertEquals(ujson.read(codecs.eventSerializer.serialize(requested))("format").str, "ProgramTrace")
    val history = InteractionHistory[F](format, InteractionEvents(Set(AnswerChangedEvent[F](program, at, UpdateImportance.MAJOR), requested, generated)))
    assertEquals(codecs.historySerializer.deserialize(codecs.historySerializer.serialize(history)), history)
  }

  test("a record of an unknown annotation format cannot be read") {
    val json = ujson.read(write[AnnotationRecord[?]](record()))
    json("format") = "Unknown"
    intercept[Exception](read[AnnotationRecord[?]](json))
    assertEquals(read[AnnotationFormat[?, ?]](ujson.Str("ProgramTrace")), PyodideTraceFormat)
  }

  test("requests of every kind are kept as MAJOR events") {
    assertEquals(GradingStartedEvent[F](ref(program), at, GraderReference("g")).updateImportance, UpdateImportance.MAJOR)
    assertEquals(ScaffoldingStartedEvent[F](ref(program), at, FeedbackEntity.LlmEntity).updateImportance, UpdateImportance.MAJOR)
    assertEquals(AnnotationRequestedEvent[F](ref(program), at, PyodideTraceFormat).updateImportance, UpdateImportance.MAJOR)
    assertEquals(AnnotationGeneratedEvent[F](record()).updateImportance, UpdateImportance.MAJOR)
  }

  test("annotations belong to their answer: cleanups drop them with it, and confirmations include them") {
    val typed = ProgrammingState.fromRaw("print(2)\n", Python)
    val history = InteractionHistory.empty(format)
      .addState(InteractionState(program, UpdateImportance.MAJOR, at))
      .addAnnotationRequest(program, PyodideTraceFormat, at.plusSeconds(1))
      .addAnnotation(record(time = at.plusSeconds(2)))
      .addState(InteractionState(typed, UpdateImportance.TEMPORARY, at.plusSeconds(3)))
      .addAnnotationRequest(typed, PyodideTraceFormat, at.plusSeconds(4))
      .addState(InteractionState(program, UpdateImportance.MAJOR, at.plusSeconds(5)))
    val cleaned = history.cleanedHistory()
    assertEquals(cleaned.annotationEvents.map(_.state), Set(ref(program)), "the superseded TEMPORARY answer's request goes")
    assertEquals(cleaned.latestAnswerEvents.collect { case event: AnnotationEvent[F] => event }, cleaned.annotationEvents)
    assertEquals(history.annotationForState(PyodideTraceFormat, typed), Some(AnnotationState.Requested(at.plusSeconds(4))))
    assertEquals(history.completedAnnotation(PyodideTraceFormat, typed), None)
  }

  test("cleaning drops stopped and failed annotations that a completed one of the same answer and format supersedes") {
    val typed = ProgrammingState.fromRaw("print(2)\n", Python)
    val answered = InteractionHistory.empty(format).addState(InteractionState(program, UpdateImportance.MAJOR, at))
      .addState(InteractionState(typed, UpdateImportance.MAJOR, at.plusSeconds(1)))

    def statuses(history: InteractionHistory[F], state: ProgrammingState) = history.annotationEvents.collect {
      case event: AnnotationGeneratedEvent[F] if event.record.state == ref(state) => event.record.status
    }

    // The same time, as Scala.js's millisecond clock gives a completed result and a stop right after it.
    val cleaned = answered.addAnnotation(record(time = at.plusSeconds(2)))
      .addAnnotation(record(AnnotationStatus.Stopped, at.plusSeconds(2)))
      .addAnnotation(record(AnnotationStatus.Failed("late"), at.plusSeconds(3)))
      .addAnnotationRequest(program, PyodideTraceFormat, at.plusSeconds(4))
      .addAnnotation(AnnotationRecord(ref(typed), PyodideTraceFormat, AnnotationStatus.Stopped, ProgramTrace(log, 3, ProgramEntry.start), at.plusSeconds(5)))
      .cleanedHistory()
    assertEquals(statuses(cleaned, program), Set[AnnotationStatus](AnnotationStatus.Completed))
    assertEquals(cleaned.completedAnnotation(PyodideTraceFormat, program).map(_.status), Some(AnnotationStatus.Completed))
    assertEquals(statuses(cleaned, typed), Set[AnnotationStatus](AnnotationStatus.Stopped), "without a completed result a stop stays")
    assertEquals(cleaned.annotationEvents.count(_.isInstanceOf[AnnotationRequestedEvent[?]]), 1, "requests stay")
  }

  test("a completed run supersedes only stopped and failed runs of the same main method; completion wins a time tie") {
    import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
    def main(owner: String) = Some(StructurePath(Vector(StructureDefinition(StructureType.Class, owner),
      StructureDefinition(StructureType.Function, "main", Some(Vector("String[]"))))))

    def run(status: AnnotationStatus, main: Option[StructurePath], seconds: Int) =
      AnnotationRecord(ref(program), PyodideTraceFormat, status, ProgramTrace(log, 0, ProgramEntry.Startup(main)), at.plusSeconds(seconds))

    def runs(history: InteractionHistory[F]) = history.annotationEvents.collect {
      case event: AnnotationGeneratedEvent[F] => event.record.status -> event.record.value.asInstanceOf[ProgramTrace].main
    }

    val answered = InteractionHistory.empty(format).addState(InteractionState(program, UpdateImportance.MAJOR, at))
    // First's run stopped for Second's, at the same time on a coarse clock; Second's earlier failure is superseded.
    val cleaned = answered.addAnnotation(run(AnnotationStatus.Failed("boom"), main("Second"), 1))
      .addAnnotation(run(AnnotationStatus.Stopped, main("First"), 2))
      .addAnnotation(run(AnnotationStatus.Completed, main("Second"), 2))
      .cleanedHistory()
    assertEquals(runs(cleaned), Set[(AnnotationStatus, Option[StructurePath])](AnnotationStatus.Stopped -> main("First"),
      AnnotationStatus.Completed -> main("Second")), "another main's stopped run stays")
    assertEquals(cleaned.completedAnnotation(PyodideTraceFormat, program).map(_.value.main), Some(main("Second")))
    assertEquals(cleaned.annotationForState(PyodideTraceFormat, program), Some(AnnotationState.Generated(AnnotationStatus.Completed,
      ProgramTrace(log, 0, ProgramEntry.Startup(main("Second"))), at.plusSeconds(2))))
    val completedFirst = cleaned.addAnnotation(run(AnnotationStatus.Completed, main("First"), 3)).cleanedHistory()
    assertEquals(runs(completedFirst), Set[(AnnotationStatus, Option[StructurePath])](AnnotationStatus.Completed -> main("First"),
      AnnotationStatus.Completed -> main("Second")), "First's completed run supersedes its stop")
  }

  test("a trace keeps its latest entries and counts the omitted ones; parts append") {
    val many = (1 to ProgramTrace.maxEntries + 7).map(i => ProgramLogEvent(at, ProgramLogKind.Output, s"$i\n"))
    val trace = ProgramTrace.of(many)
    assertEquals(trace.entries.size, ProgramTrace.maxEntries)
    assertEquals(trace.omitted, 7)
    assertEquals(trace.entries.head.message, "8\n")
    val parts = PyodideTraceFormat.append(PyodideTraceFormat.append(ProgramTrace.empty, ProgramTrace.of(many.take(5))), ProgramTrace.of(many.drop(5)))
    assertEquals(parts, trace)
    intercept[IllegalArgumentException](ProgramTrace(Vector.fill(ProgramTrace.maxEntries + 1)(log.head), 0, ProgramEntry.start))
    // Parts name the main method their run started at; the trace keeps it.
    val main = StructurePath.moduleCode / StructureDefinition(
      StructureType.Function, "main")
    val started = PyodideTraceFormat.append(ProgramTrace.empty, ProgramTrace.of(many.take(5), ProgramEntry.Startup(Some(main))))
    assertEquals(PyodideTraceFormat.append(started, ProgramTrace.of(many.drop(5), ProgramEntry.Startup(Some(main)))), trace.copy(entry = ProgramEntry.Startup(Some(main))))
    assertEquals(read[ProgramTrace](write(trace.copy(entry = ProgramEntry.Startup(Some(main))))).main, Some(main))
  }

  test("interaction formats list the annotations their histories may hold; others are rejected when added or read") {
    assertEquals(InteractionFormat.knownFormats.filter(_.annotationFormats.nonEmpty).map(_.name).toSet, Set("ProgrammingExerciseFormat",
      "ProgrammingExerciseWithLlmScaffoldingAndGrading", "TurtleRecreateShapeInteractionFormat", "SortListExerciseFormat", "EvacuationFlowInteractionFormat"))
    assertEquals(format.annotationFormats, AnnotationFormat.programRuns ++ Seq(AnnotationFormat.ProgramStepsFormat, AnnotationFormat.ProgramTestRunFormat))
    type T = InteractionFormat.TextInteractionFormat.type
    val text = InteractionFormat.TextInteractionFormat
    val foreign = AnnotationRequestedEvent[T](InteractionFormat.referenceOf(text, "answer"), at, PyodideTraceFormat)
    intercept[IllegalArgumentException](InteractionHistory.empty(text).addEvent(foreign))
    // A saved event of an unlisted annotation cannot be read into the history.
    val saved = ujson.read(codecs.eventSerializer.serialize(AnnotationRequestedEvent[F](ref(program), at, PyodideTraceFormat))).render()
    intercept[IllegalArgumentException](InteractionFormat.codecsFor(text).eventSerializer.deserialize(saved))
  }
}
