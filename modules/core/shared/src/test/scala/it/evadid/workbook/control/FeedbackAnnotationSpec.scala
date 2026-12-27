package it.evadid.workbook.control

import it.evadid.vm.execution.{ProgramEntry, ProgramRunRequest}

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.state.State
import it.evadid.vm.execution.{ProgramLogEvent, ProgramLogKind, ProgramRunRecord}
import it.evadid.workbook.abstractions.annotation.*
import it.evadid.workbook.abstractions.feedback.FeedbackRun
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.PyodideTraceFormat
import it.evadid.workbook.abstractions.{ElementId, ExecutionContextInformation, FeedbackRunningBehavior, InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.InteractionFormat.ProgrammingExerciseFormat
import it.evadid.workbook.history.events.{FeedbackEndedEvent, FeedbackRequestedEvent}
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackRecord, FeedbackSource, FeedbackState}
import it.evadid.workbook.abstractions.feedback.FeedbackRecordSyntax.*
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.model.InteractionScope
import it.evadid.workbook.support.{OfflineController, TestExecutionContext}
import it.evadid.workbook.sync.{SyncConnection, UpdateImportance, UsageContext}
import it.evadid.workbook.sync.model.InteractionHistoryJson
import it.evadid.core.util.logging.BasicLogger
import it.evadid.core.util.logging.derived.SyncLogger
import it.evadid.workbook.model.InteractionInfo
import munit.FunSuite

import java.time.Instant
import scala.concurrent.{ExecutionContext, Promise}
import it.evadid.core.datastructures.language.AppLanguage

class FeedbackAnnotationSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private type F = ProgrammingExerciseFormat.type

  private val first = ProgrammingState.fromRaw("print(1)\n", Python)
  private val second = ProgrammingState.fromRaw("print(2)\n", Python)

  private def entry(message: String) = ProgramLogEvent(Instant.EPOCH, ProgramLogKind.Output, message)

  /** A completed run of `first` (and of `second`: both start at their module code) that logged `messages`. */
  private def trace(messages: String*) = ProgramRunRecord.of(ProgramRunRequest(recordCalls = true).resolved(first), messages.map(entry))

  /** An annotator whose runs the test drives: it reports parts and completes, fails or observes cancellation. */
  private final class DrivenTrace(throwing: Boolean = false,
      override val runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY,
      override val maxConcurrentRuns: Int = Int.MaxValue)
    extends WorkbookInteractionAnnotator[ProgrammingState, ProgramRunRecord] {
    final class Run(val state: ProgrammingState, val request: AnnotationRequest, val partial: ProgramRunRecord => Unit) {
      val result = Promise[ProgramRunRecord]()
      val cancelled = State(false)
    }

    val runs = State(Vector.empty[Run])

    def last: Run = runs.now().last

    val format: AnnotationFormat[ProgrammingState, ProgramRunRecord] = PyodideTraceFormat

    def annotate(state: ProgrammingState, request: AnnotationRequest, execution: ExecutionContextInformation,
        partial: ProgramRunRecord => Unit): FeedbackRun[ProgramRunRecord] = {
      if throwing then throw IllegalStateException("no worker")
      val run = Run(state, request, partial)
      runs.update(_ :+ run)
      FeedbackRun(run.result.future, () => run.cancelled.set(true))
    }
  }

  private final case class Exercise(own: List[WorkbookInteractionAnnotator[ProgrammingState, ?]]) {
    val interaction: WorkbookInteractionElement[F] = new WorkbookInteractionElement[F] {
      override val elementId = ElementId("program")
      override val defaultValue = first
      override lazy val childrenOfThisElement = List.empty[WorkbookElement]
      override val associatedFactory = TextInteraction.factory
      override val annotationElements = own
    }
    /** Where the answers report what they ignored. */
    val logger: SyncLogger = SyncLogger(BasicLogger())
    val controller: InteractionController = {
      val created = InteractionController(State(InteractionInfo.empty(OfflineController.context)))
      created.bind(InteractionScope(OfflineController.context, Seq(interaction),
        SyncConnection.offline.copy(execution = TestExecutionContext(), logger = logger)))
      created
    }

    def control: FeedbackControl[F] = controller.feedback(interaction)

    def history = controller.currentHistory(interaction)

    def state(of: ProgrammingState = first) = control.getCurrentStateOfAnnotation(PyodideTraceFormat, of)

    /** Each answer is a millisecond after the previous one: Scala.js clocks tick in milliseconds, and answers with
      * equal timestamps leave the latest one undetermined.
      */
    private val clock = State(Instant.now())

    def answer(value: ProgrammingState, importance: UpdateImportance = UpdateImportance.MAJOR): Unit = {
      clock.update(_.plusMillis(1))
      controller.setStateFromUserInteraction(interaction, value, importance, clock.now())
    }
  }

  private def exercise(annotator: DrivenTrace): Exercise = {
    val created = Exercise(List(annotator))
    created.answer(first)
    created
  }

  test("a request is recorded, its parts are shown while it runs, and its result is recorded once it completes") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    assertEquals(value.state(), FeedbackState.NotRequested)
    val pending = value.control.getOrCalculateAnnotation(PyodideTraceFormat)
    val requested = value.history.sourcedEvents.collect { case event: FeedbackRequestedEvent[F] => event }
    assertEquals(requested.map(_.updateImportance), Set(UpdateImportance.MAJOR), "requests are kept like results")
    assertEquals(requested.map(_.state), Set(value.history.referenceOf(first)))
    assert(value.state().isInstanceOf[FeedbackState.Running[?]])
    annotator.last.partial(trace("a"))
    annotator.last.partial(trace("b"))
    value.state() match {
      case FeedbackState.Running(partial, _) => assertEquals(partial, Some(trace("a", "b")))
      case other => fail(s"expected the running parts, got $other")
    }
    assert(value.history.sourcedEvents.forall(_.isInstanceOf[FeedbackRequestedEvent[?]]), "parts never enter the history")
    annotator.last.result.success(trace("a", "b", "c"))
    pending.map { record =>
      assertEquals(record.ended, Ended.Completed)
      assertEquals(record.value, trace("a", "b", "c"), "the complete result replaces the parts")
      value.state() match {
        case FeedbackState.Ended(FeedbackOutcome.Completed(result), _) => assertEquals(result, trace("a", "b", "c"))
        case other => fail(s"expected the recorded result, got $other")
      }
      val generated = value.history.sourcedEvents.collect { case event: FeedbackEndedEvent[F] => event }
      assertEquals(generated.map(_.record), Set[FeedbackRecord[?]](record))
      assertEquals(generated.map(_.updateImportance), Set(UpdateImportance.MAJOR))
      assertEquals(value.history.recordedAnnotation(PyodideTraceFormat, first), Some(record))
    }
  }

  test("requests join a running one and reuse a completed result, which supersedes a later stopped one") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val one = value.control.getOrCalculateAnnotation(PyodideTraceFormat)
    val joined = value.control.getOrCalculateAnnotation(PyodideTraceFormat, force = true)
    assertEquals(annotator.runs.now().size, 1, "a forced request joins the running one")
    annotator.last.result.success(trace("1"))
    one.zip(joined).flatMap { (a, b) =>
      assertEquals(a, b)
      value.control.getOrCalculateAnnotation(PyodideTraceFormat)
    }.flatMap { reused =>
      assertEquals(annotator.runs.now().size, 1, "the recorded result is reused")
      assertEquals(reused.value, trace("1"))
      value.control.getOrCalculateAnnotation(PyodideTraceFormat, force = true)
    }.flatMap { again =>
      assertEquals(annotator.runs.now().size, 1, "a forced request keeps the unchanged answer's completed result")
      assertEquals(again.value, trace("1"))
      // A stopped result of the same answer, also one recorded later, is superseded by the completed one.
      value.controller.updateHistory(value.interaction)(_.addFeedback(FeedbackRecord(FeedbackSource.Annotation(PyodideTraceFormat),
        value.history.referenceOf(first), FeedbackOutcome.Stopped(Some(trace("half"))), Instant.now())))
      assertEquals(value.history.recordedAnnotation(PyodideTraceFormat, first).map(_.ended), Some(Ended.Completed))
      value.control.getOrCalculateAnnotation(PyodideTraceFormat, force = true)
    }.map { kept =>
      assertEquals(annotator.runs.now().size, 1, "the completed result is kept")
      assertEquals(kept.value, trace("1"))
    }
  }

  test("runs of different main methods run side by side; a recorded run answers requests of the main it ran") {
    import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
    def main(owner: String) = StructurePath(Vector(StructureDefinition(StructureType.Class, owner),
      StructureDefinition(StructureType.Function, "main", Some(Vector("String[]")))))

    def ran(main: StructurePath, messages: String*) = ProgramRunRecord.of(ProgramRunRequest(ProgramEntry.Startup(Some(main)), recordCalls = true), messages.map(entry))

    val annotator = DrivenTrace()
    val value = exercise(annotator)
    value.answer(ProgrammingState.fromRaw("class First {\n    public static void main(String[] args) {\n    }\n}\n\n" +
      "class Second {\n    public static void main(String[] args) {\n    }\n}", AppLanguage.Java))
    val pending = value.control.getOrCalculateAnnotation(PyodideTraceFormat)
    val first = annotator.last
    assertEquals(first.request, AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(main("First"))), recordCalls = true)), "the request names the main it starts at")
    first.partial(ran(main("First"), "1"))
    val chosen = value.control.getOrCalculateAnnotation(PyodideTraceFormat, force = true, AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(main("Second"))), recordCalls = true)))
    assert(!first.cancelled.now(), "a run of another main leaves it running")
    assertEquals(annotator.last.request, AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(main("Second"))), recordCalls = true)))
    annotator.last.result.success(ran(main("Second"), "2"))
    first.result.success(ran(main("First"), "1"))
    pending.zip(chosen).flatMap { (firstRun, completed) =>
      assertEquals((firstRun.ended, firstRun.value.main), (Ended.Completed, Some(main("First"))))
      assertEquals((completed.ended, completed.value.main), (Ended.Completed, Some(main("Second"))))
      assertEquals(value.history.sourcedEvents.count(_.isInstanceOf[FeedbackEndedEvent[?]]), 2,
        "each main's run is recorded")
      value.control.getOrCalculateAnnotation(PyodideTraceFormat, force = true, AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(main("Second"))), recordCalls = true)))
    }.flatMap { reused =>
      assertEquals(annotator.runs.now().size, 2, "the recorded run of the requested main is reused")
      assertEquals(reused.value, ran(main("Second"), "2"))
      value.control.getOrCalculateAnnotation(PyodideTraceFormat)
    }.map { record =>
      assertEquals(annotator.runs.now().size, 2, "the answer's own run is the recorded run of its first main")
      assertEquals(record.value.main, Some(main("First")))
    }
  }

  test("a plain Run records the main method it starts at from its start; its record is found by that main once saved") {
    import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
    def main(owner: String) = StructurePath(Vector(StructureDefinition(StructureType.Class, owner),
      StructureDefinition(StructureType.Function, "main", Some(Vector("String[]")))))

    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val program = ProgrammingState.fromRaw("class First {\n    public static void main(String[] args) {\n    }\n}\n\n" +
      "class Second {\n    public static void main(String[] args) {\n    }\n}", AppLanguage.Java)
    value.answer(program)
    val plain = value.control.getOrCalculateAnnotation(PyodideTraceFormat)
    value.state(program) match {
      case FeedbackState.Running(partial, _) => assertEquals(partial.flatMap(_.main), Some(main("First")), "the running record names it")
      case other => fail(s"expected the running run, got $other")
    }
    // Stopped before its first part.
    value.control.stopAnnotation(PyodideTraceFormat)
    plain.flatMap { stopped =>
      assertEquals((stopped.ended, stopped.value.main), (Ended.Stopped, Some(main("First"))))
      val saved = InteractionHistoryJson.deserialize(InteractionHistoryJson.fromHistory(ProgrammingExerciseFormat, value.history).serialized)
        .typedAs(ProgrammingExerciseFormat)
      assertEquals(saved.recordedAnnotation(PyodideTraceFormat, program).map(_.value.main), Some(Some(main("First"))), "saved with its main")
      value.control.getOrCalculateAnnotation(PyodideTraceFormat, request = AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(main("First"))), recordCalls = true)))
        .zip(value.control.getOrCalculateAnnotation(PyodideTraceFormat))
    }.flatMap { (chosen, again) =>
      assertEquals(annotator.runs.now().size, 1, "a Run of the main it ran, and a plain Run, find the recorded run")
      assertEquals((chosen, again), (value.history.recordedAnnotation(PyodideTraceFormat, program).get,
        value.history.recordedAnnotation(PyodideTraceFormat, program).get))
      val other = value.control.getOrCalculateAnnotation(PyodideTraceFormat, request = AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(main("Second"))), recordCalls = true)))
      assertEquals(annotator.runs.now().size, 2, "another main method runs")
      // Failed before its first part.
      annotator.last.result.failure(RuntimeException("no worker"))
      other
    }.map { failed =>
      assertEquals((failed.ended, failed.value.main), (Ended.Failed("no worker"), Some(main("Second"))))
    }
  }

  test("a forced request generates a stopped result anew") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val pending = value.control.getOrCalculateAnnotation(PyodideTraceFormat)
    annotator.last.partial(trace("half"))
    value.control.stopAnnotation(PyodideTraceFormat)
    pending.flatMap { stopped =>
      assertEquals(stopped.ended, Ended.Stopped)
      val forced = value.control.getOrCalculateAnnotation(PyodideTraceFormat, force = true)
      assertEquals(annotator.runs.now().size, 2)
      value.state() match {
        case FeedbackState.Running(partial, _) => assertEquals(partial, Some(ProgramRunRecord.empty(ProgramRunRequest(recordCalls = true).resolved(first))), "the new run, not the old result")
        case other => fail(s"expected the new run, got $other")
      }
      annotator.last.result.success(trace("2"))
      forced
    }.map { latest =>
      assertEquals(latest.value, trace("2"))
      assertEquals(value.history.sourcedEvents.collect { case event: FeedbackEndedEvent[?] => event.record.ended },
        Set[Ended](Ended.Completed), "the completed run supersedes the stopped one")
    }
  }

  test("stopping records what arrived as stopped, cancels the run and ignores its late parts and result") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val pending = value.control.getOrCalculateAnnotation(PyodideTraceFormat)
    val run = annotator.last
    run.partial(trace("tick"))
    value.control.stopAnnotation(PyodideTraceFormat)
    assert(run.cancelled.now())
    run.partial(trace("late"))
    run.result.success(trace("late result"))
    pending.map { record =>
      assertEquals(record.ended, Ended.Stopped)
      assertEquals(record.value, trace("tick"))
      assertEquals(value.history.sourcedEvents.count(_.isInstanceOf[FeedbackEndedEvent[?]]), 1)
      assertEquals(value.state(), FeedbackState.Ended(FeedbackOutcome.Stopped(Some(trace("tick"))), record.time))
    }
  }

  test("a failed run records its reason with what arrived before; a throwing annotator fails the same way") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val pending = value.control.getOrCalculateAnnotation(PyodideTraceFormat)
    annotator.last.partial(trace("before"))
    annotator.last.result.failure(RuntimeException("ZeroDivisionError"))
    val throwing = exercise(DrivenTrace(throwing = true))
    pending.zip(throwing.control.getOrCalculateAnnotation(PyodideTraceFormat)).map { (failed, thrown) =>
      assertEquals(failed.ended, Ended.Failed("ZeroDivisionError"))
      assertEquals(failed.value, trace("before"))
      assertEquals(thrown.ended, Ended.Failed("no worker"))
      assertEquals(thrown.value, ProgramRunRecord.empty(ProgramRunRequest(recordCalls = true).resolved(first)))
      assert(throwing.state().isInstanceOf[FeedbackState.Ended[?]])
    }
  }

  test("changing the answer leaves the earlier answer's run going; its result is recorded for that answer") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val pending = value.control.getOrCalculateAnnotation(PyodideTraceFormat)
    annotator.last.partial(trace("old"))
    value.answer(second)
    assert(!annotator.last.cancelled.now())
    assertEquals(value.state(second), FeedbackState.NotRequested, "the new answer has no annotation yet")
    annotator.last.result.success(trace("old", "done"))
    pending.map { record =>
      assertEquals(record.ended, Ended.Completed)
      assertEquals(value.history.recordedAnnotation(PyodideTraceFormat, first).map(_.value), Some(trace("old", "done")))
      value.answer(first)
      assert(value.state(first).isInstanceOf[FeedbackState.Ended[?]], "it returns with its answer")
    }
  }

  test("a new session leaves the previous session's runs going; they record nothing into it") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val pending = value.control.getOrCalculateAnnotation(PyodideTraceFormat)
    value.controller.bind(InteractionScope(UsageContext("program", "workbook", "next user"),
      value.controller.info.interactions, SyncConnection.offline))
    assert(!annotator.last.cancelled.now())
    annotator.last.result.success(trace("private"))
    pending.map { record =>
      assertEquals(record.ended, Ended.Completed)
      assert(value.history.sourcedEvents.isEmpty, "the next user's history stays empty")
      assertEquals(value.state(), FeedbackState.NotRequested)
    }
  }

  test("an interaction without an annotator of the format cannot annotate") {
    val value = Exercise(Nil)
    value.answer(first)
    value.control.getOrCalculateAnnotation(PyodideTraceFormat).failed.map { error =>
      assert(error.getMessage.contains("ProgramTrace"), error.getMessage)
      assertEquals(value.control.runningAnnotations(PyodideTraceFormat), None)
      assert(value.history.sourcedEvents.isEmpty)
    }
  }

  test("a request recorded elsewhere names no run, so its result shows once it arrives; equal results are recorded once") {
    val value = exercise(DrivenTrace())
    val at = Instant.parse("2026-11-29T12:00:00Z")
    value.controller.updateHistory(value.interaction)(_.addFeedbackRequest(FeedbackSource.Annotation(PyodideTraceFormat), first, at))
    assertEquals(value.state(), FeedbackState.NotRequested, "runs of different requests run side by side; a request does not say which run it asked for")
    val record = FeedbackRecord(FeedbackSource.Annotation(PyodideTraceFormat), value.history.referenceOf(first), FeedbackOutcome.Completed(trace("x")), at)
    value.controller.updateHistory(value.interaction)(_.addFeedback(record).addFeedback(record))
    assertEquals(value.history.sourcedEvents.size, 2, "an equal record is recorded once")
    assertEquals(value.state(), FeedbackState.Ended(FeedbackOutcome.Completed(trace("x")), at))
    assertEquals(value.state(second), FeedbackState.NotRequested, "annotations belong to their answer")
  }

  test("the running annotations are observable for views") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val observed = State(Vector.empty[Int])
    value.control.runningAnnotations(PyodideTraceFormat).get.addObserver(running => observed.update(_ :+ running.size))
    val pending = value.control.getOrCalculateAnnotation(PyodideTraceFormat)
    annotator.last.partial(trace("a"))
    annotator.last.result.success(trace("a"))
    pending.map(_ => assertEquals(observed.now().lastOption, Some(0), s"a running annotation appears and ends: ${observed.now()}"))
  }

  test("an annotator that runs automatically annotates answers of at least MINOR importance, reusing recorded results") {
    val third = ProgrammingState.fromRaw("print(3)\n", Python)
    val annotator = DrivenTrace(runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR)
    val value = exercise(annotator)
    assertEquals(annotator.runs.now().map(_.state), Vector(first), "committing the default answer (DEFAULT to MAJOR) runs it")
    annotator.last.result.success(trace("1"))
    value.answer(second)
    assertEquals(annotator.runs.now().map(_.state), Vector(first, second), "a changed MAJOR answer is annotated")
    val earlier = annotator.last
    value.answer(third, UpdateImportance.TEMPORARY)
    assertEquals(annotator.runs.now().size, 2, "typing (TEMPORARY) does not run")
    assert(!earlier.cancelled.now(), "a change does not stop the earlier answer's run")
    value.answer(third, UpdateImportance.MINOR)
    assertEquals(annotator.runs.now().map(_.state), Vector(first, second, third), "committing the typed answer runs it")
    value.answer(third, UpdateImportance.MAJOR)
    assertEquals(annotator.runs.now().size, 3, "a running annotation of the answer is joined")
    value.answer(first)
    assertEquals(annotator.runs.now().size, 3, "the recorded annotation of an answer is reused")
    assert(value.state(first).isInstanceOf[FeedbackState.Ended[?]])
    earlier.result.success(trace("2"))
    assertEquals(value.history.recordedAnnotation(PyodideTraceFormat, second).map(_.value), Some(trace("2")),
      "the earlier answer's run is recorded for it")
  }

  test("an annotator that runs only on request is not started by answer changes") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    value.answer(second)
    assert(annotator.runs.now().isEmpty)
    assertEquals(value.state(second), FeedbackState.NotRequested)
  }

  test("starting a run beyond the annotator's limit stops the oldest one, which is recorded as stopped") {
    val third = ProgrammingState.fromRaw("print(3)\n", Python)
    val annotator = DrivenTrace(runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR, maxConcurrentRuns = 2)
    val value = exercise(annotator)
    annotator.last.partial(trace("first"))
    value.answer(second)
    assertEquals(annotator.runs.now().map(_.cancelled.now()), Vector(false, false), "two runs may go at once")
    value.answer(third)
    assertEquals(annotator.runs.now().map(_.state), Vector(first, second, third))
    assertEquals(annotator.runs.now().map(_.cancelled.now()), Vector(true, false, false), "the oldest run made room")
    assertEquals(value.history.recordedAnnotation(PyodideTraceFormat, first).map(r => (r.ended, r.value)),
      Some((Ended.Stopped, trace("first"))))
    annotator.runs.now()(1).result.success(trace("2"))
    value.answer(first)
    assertEquals(annotator.runs.now().size, 3, "the stopped run's record is reused for its answer")
    assertEquals(value.history.recordedAnnotation(PyodideTraceFormat, second).map(_.ended), Some(Ended.Completed))
  }

  // MALFORMED RESULTS

  test("a run that completes without a result is recorded as failed and reported") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val pending = value.control.getOrCalculateAnnotation(PyodideTraceFormat)
    annotator.last.result.success(null)
    pending.map { record =>
      assertEquals(record.ended, Ended.Failed("The ProgramTrace annotation completed without a valid result"))
      assertEquals(value.history.recordedAnnotation(PyodideTraceFormat, first).map(_.ended), Some(record.ended))
      assert(value.logger.getOut().contains("Recovered from exception by: Recorded the missing or malformed result of the ProgramTrace annotation of program_history as failed"),
        value.logger.getOut())
    }
  }

  test("a part that cannot be added is reported and ignored; the run goes on and its result is recorded") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val pending = value.control.getOrCalculateAnnotation(PyodideTraceFormat)
    annotator.last.partial(trace("a"))
    annotator.last.partial(null)
    value.state() match {
      case FeedbackState.Running(partial, _) => assertEquals(partial.map(_.log), Some(trace("a").log))
      case other => fail(s"expected the running parts, got $other")
    }
    assert(value.logger.getOut().contains("Recovered from exception by: Ignored a malformed part of the ProgramTrace annotation of program_history"),
      value.logger.getOut())
    annotator.last.result.success(trace("a", "b"))
    pending.map(record => assertEquals((record.ended, record.value), (Ended.Completed, trace("a", "b"))))
  }
}
