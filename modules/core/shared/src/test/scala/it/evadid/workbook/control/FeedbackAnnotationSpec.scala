package it.evadid.workbook.control

import it.evadid.workbook.abstractions.WorkbookId
import it.evadid.workbook.sync.Application
import it.evadid.workbook.session.user.UserId
import it.evadid.vm.execution.{ProgramEntry, ProgramRunRequest}

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.core.datastructures.state.{Freshness, LatestResult, State}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.execution.{ProgramLogEvent, ProgramLogKind, ProgramRunRecord}
import it.evadid.workbook.abstractions.annotation.*
import it.evadid.workbook.abstractions.feedback.FeedbackRun
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramRunFormat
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
  private def trace(messages: String*) = ProgramRunRecord.of(ProgramRunRequest().resolved(first), messages.map(entry))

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

    val format: AnnotationFormat[ProgrammingState, ProgramRunRecord] = ProgramRunFormat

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

    def state(of: ProgrammingState = first) = control.getCurrentStateOfAnnotation(ProgramRunFormat, of)

    /** The ended run of `of` as the session keeps it: runs are not recorded in the history ([[AnnotationFormat.persisted]]). */
    def kept(of: ProgrammingState = first): Option[FeedbackRecord[ProgramRunRecord]] = state(of) match {
      case FeedbackState.Ended(outcome, time) => Some(FeedbackRecord(FeedbackSource.Annotation(ProgramRunFormat), history.referenceOf(of), outcome, time))
      case _ => None
    }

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

  test("a run's parts are shown while it runs and its result once it completes; the session keeps it, not the history") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    assertEquals(value.state(), FeedbackState.NotRequested)
    val pending = value.control.getOrCalculateAnnotation(ProgramRunFormat)
    assert(value.state().isInstanceOf[FeedbackState.Running[?]])
    annotator.last.partial(trace("a"))
    annotator.last.partial(trace("b"))
    value.state() match {
      case FeedbackState.Running(partial, _) => assertEquals(partial, Some(trace("a", "b")))
      case other => fail(s"expected the running parts, got $other")
    }
    assert(value.history.sourcedEvents.isEmpty, "runs never enter the history")
    annotator.last.result.success(trace("a", "b", "c"))
    pending.map { record =>
      assertEquals(record.ended, Ended.Completed)
      assertEquals(record.value, trace("a", "b", "c"), "the complete result replaces the parts")
      value.state() match {
        case FeedbackState.Ended(FeedbackOutcome.Completed(result), _) => assertEquals(result, trace("a", "b", "c"))
        case other => fail(s"expected the recorded result, got $other")
      }
      assert(value.history.sourcedEvents.isEmpty, "runs never enter the history")
      assertEquals(value.kept(first), Some(record))
    }
  }

  test("requests join a running one and reuse a completed result") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val one = value.control.getOrCalculateAnnotation(ProgramRunFormat)
    val joined = value.control.getOrCalculateAnnotation(ProgramRunFormat, force = true)
    assertEquals(annotator.runs.now().size, 1, "a forced request joins the running one")
    annotator.last.result.success(trace("1"))
    one.zip(joined).flatMap { (a, b) =>
      assertEquals(a, b)
      value.control.getOrCalculateAnnotation(ProgramRunFormat)
    }.flatMap { reused =>
      assertEquals(annotator.runs.now().size, 1, "the recorded result is reused")
      assertEquals(reused.value, trace("1"))
      value.control.getOrCalculateAnnotation(ProgramRunFormat, force = true)
    }.map { again =>
      assertEquals(annotator.runs.now().size, 1, "a forced request keeps the unchanged answer's completed result")
      assertEquals(again.value, trace("1"))
      assertEquals(value.kept(first).map(_.ended), Some(Ended.Completed))
    }
  }

  test("runs of different main methods run side by side; a kept run answers requests of the main it ran") {
    import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
    def main(owner: String) = StructurePath(Vector(StructureDefinition(StructureType.Class, owner),
      StructureDefinition(StructureType.Function, "main", Some(Vector("String[]")))))

    def ran(main: StructurePath, messages: String*) = ProgramRunRecord.of(ProgramRunRequest(ProgramEntry.Startup(Some(main))), messages.map(entry))

    val annotator = DrivenTrace()
    val value = exercise(annotator)
    value.answer(ProgrammingState.fromRaw("class First {\n    public static void main(String[] args) {\n    }\n}\n\n" +
      "class Second {\n    public static void main(String[] args) {\n    }\n}", AppLanguage.Java))
    val pending = value.control.getOrCalculateAnnotation(ProgramRunFormat)
    val first = annotator.last
    assertEquals(first.request, AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(main("First"))))), "the request names the main it starts at")
    first.partial(ran(main("First"), "1"))
    val chosen = value.control.getOrCalculateAnnotation(ProgramRunFormat, force = true, AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(main("Second"))))))
    assert(!first.cancelled.now(), "a run of another main leaves it running")
    assertEquals(annotator.last.request, AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(main("Second"))))))
    annotator.last.result.success(ran(main("Second"), "2"))
    first.result.success(ran(main("First"), "1"))
    pending.zip(chosen).flatMap { (firstRun, completed) =>
      assertEquals((firstRun.ended, firstRun.value.main), (Ended.Completed, Some(main("First"))))
      assertEquals((completed.ended, completed.value.main), (Ended.Completed, Some(main("Second"))))
      assert(value.history.sourcedEvents.isEmpty, "runs stay in the session")
      value.control.getOrCalculateAnnotation(ProgramRunFormat, force = true, AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(main("Second"))))))
    }.flatMap { reused =>
      assertEquals(annotator.runs.now().size, 2, "the kept run of the requested main is reused")
      assertEquals(reused.value, ran(main("Second"), "2"))
      value.control.getOrCalculateAnnotation(ProgramRunFormat)
    }.map { record =>
      assertEquals(annotator.runs.now().size, 2, "the answer's own run is the kept run of its first main")
      assertEquals(record.value.main, Some(main("First")))
    }
  }

  test("a plain Run records the main method it starts at from its start; its record is found by that main") {
    import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
    def main(owner: String) = StructurePath(Vector(StructureDefinition(StructureType.Class, owner),
      StructureDefinition(StructureType.Function, "main", Some(Vector("String[]")))))

    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val program = ProgrammingState.fromRaw("class First {\n    public static void main(String[] args) {\n    }\n}\n\n" +
      "class Second {\n    public static void main(String[] args) {\n    }\n}", AppLanguage.Java)
    value.answer(program)
    val plain = value.control.getOrCalculateAnnotation(ProgramRunFormat)
    value.state(program) match {
      case FeedbackState.Running(partial, _) => assertEquals(partial.flatMap(_.main), Some(main("First")), "the running record names it")
      case other => fail(s"expected the running run, got $other")
    }
    // Stopped before its first part.
    value.control.stopAnnotation(ProgramRunFormat)
    plain.flatMap { stopped =>
      assertEquals((stopped.ended, stopped.value.main), (Ended.Stopped, Some(main("First"))))
      value.control.getOrCalculateAnnotation(ProgramRunFormat, request = AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(main("First"))))))
        .zip(value.control.getOrCalculateAnnotation(ProgramRunFormat))
    }.flatMap { (chosen, again) =>
      assertEquals(annotator.runs.now().size, 1, "a Run of the main it ran, and a plain Run, find the kept run")
      assertEquals((chosen, again), (value.kept(program).get,
        value.kept(program).get))
      val other = value.control.getOrCalculateAnnotation(ProgramRunFormat, request = AnnotationRequest.Run(ProgramRunRequest(ProgramEntry.Startup(Some(main("Second"))))))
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
    val pending = value.control.getOrCalculateAnnotation(ProgramRunFormat)
    annotator.last.partial(trace("half"))
    value.control.stopAnnotation(ProgramRunFormat)
    pending.flatMap { stopped =>
      assertEquals(stopped.ended, Ended.Stopped)
      val forced = value.control.getOrCalculateAnnotation(ProgramRunFormat, force = true)
      assertEquals(annotator.runs.now().size, 2)
      value.state() match {
        case FeedbackState.Running(partial, _) => assertEquals(partial, Some(ProgramRunRecord.empty(ProgramRunRequest().resolved(first))), "the new run, not the old result")
        case other => fail(s"expected the new run, got $other")
      }
      annotator.last.result.success(trace("2"))
      forced
    }.map { latest =>
      assertEquals(latest.value, trace("2"))
      assertEquals(value.kept().map(_.ended), Some(Ended.Completed), "the completed run replaces the stopped one")
    }
  }

  test("stopping keeps what arrived as stopped, cancels the run and ignores its late parts and result") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val pending = value.control.getOrCalculateAnnotation(ProgramRunFormat)
    val run = annotator.last
    run.partial(trace("tick"))
    value.control.stopAnnotation(ProgramRunFormat)
    assert(run.cancelled.now())
    run.partial(trace("late"))
    run.result.success(trace("late result"))
    pending.map { record =>
      assertEquals(record.ended, Ended.Stopped)
      assertEquals(record.value, trace("tick"))
      assertEquals(value.state(), FeedbackState.Ended(FeedbackOutcome.Stopped(Some(trace("tick"))), record.time))
    }
  }

  test("a failed run keeps its reason with what arrived before; a throwing annotator fails the same way") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val pending = value.control.getOrCalculateAnnotation(ProgramRunFormat)
    annotator.last.partial(trace("before"))
    annotator.last.result.failure(RuntimeException("ZeroDivisionError"))
    val throwing = exercise(DrivenTrace(throwing = true))
    pending.zip(throwing.control.getOrCalculateAnnotation(ProgramRunFormat)).map { (failed, thrown) =>
      assertEquals(failed.ended, Ended.Failed("ZeroDivisionError"))
      assertEquals(failed.value, trace("before"))
      assertEquals(thrown.ended, Ended.Failed("no worker"))
      assertEquals(thrown.value, ProgramRunRecord.empty(ProgramRunRequest().resolved(first)))
      assert(throwing.state().isInstanceOf[FeedbackState.Ended[?]])
    }
  }

  test("changing the answer leaves the earlier answer's run going; its result is kept for that answer") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val pending = value.control.getOrCalculateAnnotation(ProgramRunFormat)
    annotator.last.partial(trace("old"))
    value.answer(second)
    assert(!annotator.last.cancelled.now())
    assertEquals(value.state(second), FeedbackState.NotRequested, "the new answer has no annotation yet")
    annotator.last.result.success(trace("old", "done"))
    pending.map { record =>
      assertEquals(record.ended, Ended.Completed)
      assertEquals(value.kept(first).map(_.value), Some(trace("old", "done")))
      value.answer(first)
      assert(value.state(first).isInstanceOf[FeedbackState.Ended[?]], "it returns with its answer")
    }
  }

  test("while the answer has no run of its own, views keep the latest completed run of an earlier answer") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    def latest = value.control.latestAnnotation(ProgramRunFormat, second)
    assertEquals(value.control.latestAnnotation(ProgramRunFormat, first), None, "before any run there is none")
    val done = value.control.getOrCalculateAnnotation(ProgramRunFormat)
    annotator.last.result.success(trace("old"))
    done.flatMap { _ =>
      value.answer(second)
      assertEquals(latest, Some(LatestResult(Some(trace("old")), value.history.referenceOf(first), Freshness.Outdated(MessageText.Entry(MessageText.entryId("OutdatedChanged"))))))
      val failed = value.control.getOrCalculateAnnotation(ProgramRunFormat)
      assertEquals(latest.map(_.from), Some(value.history.referenceOf(second)), "a started run is the answer's own, from its start")
      annotator.last.partial(trace("new"))
      assertEquals(latest, Some(LatestResult(Some(trace("new")), value.history.referenceOf(second), Freshness.Current)), "a running run's parts are its own")
      annotator.last.result.failure(IllegalStateException("worker lost"))
      failed.map(_ => assertEquals(latest.flatMap(_.value), Some(trace("new")), "what arrived before the failure stays its own"))
    }
  }

  test("a new session leaves the previous session's runs going; they keep nothing in it") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val pending = value.control.getOrCalculateAnnotation(ProgramRunFormat)
    value.controller.bind(InteractionScope(UsageContext(Application.Edusquirrel, Some(WorkbookId("workbook")), UserId("next user")),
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
    value.control.getOrCalculateAnnotation(ProgramRunFormat).failed.map { error =>
      assert(error.getMessage.contains("ProgramRun"), error.getMessage)
      assertEquals(value.control.runningAnnotations(ProgramRunFormat), None)
      assert(value.history.sourcedEvents.isEmpty)
    }
  }

  test("a run recorded in a history is not read: runs belong to the session that ran them") {
    val value = exercise(DrivenTrace())
    val at = Instant.parse("2026-11-29T12:00:00Z")
    val record = FeedbackRecord(FeedbackSource.Annotation(ProgramRunFormat), value.history.referenceOf(first), FeedbackOutcome.Completed(trace("x")), at)
    value.controller.updateHistory(value.interaction)(_.addFeedback(record))
    assertEquals(value.state(), FeedbackState.NotRequested)
  }

  test("the running annotations are observable for views") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val observed = State(Vector.empty[Int])
    value.control.runningAnnotations(ProgramRunFormat).get.addObserver(running => observed.update(_ :+ running.size))
    val pending = value.control.getOrCalculateAnnotation(ProgramRunFormat)
    annotator.last.partial(trace("a"))
    annotator.last.result.success(trace("a"))
    pending.map(_ => assertEquals(observed.now().lastOption, Some(0), s"a running annotation appears and ends: ${observed.now()}"))
  }

  test("an annotator that runs automatically annotates answers of at least MINOR importance, reusing kept results") {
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
    assertEquals(annotator.runs.now().size, 3, "the kept annotation of an answer is reused")
    assert(value.state(first).isInstanceOf[FeedbackState.Ended[?]])
    earlier.result.success(trace("2"))
    assertEquals(value.kept(second).map(_.value), Some(trace("2")),
      "the earlier answer's run is kept for it")
  }

  test("an annotator that runs only on request is not started by answer changes") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    value.answer(second)
    assert(annotator.runs.now().isEmpty)
    assertEquals(value.state(second), FeedbackState.NotRequested)
  }

  test("starting a run beyond the annotator's limit stops the oldest one, which is kept as stopped") {
    val third = ProgrammingState.fromRaw("print(3)\n", Python)
    val annotator = DrivenTrace(runningBehavior = FeedbackRunningBehavior.RUN_ON_AT_LEAST_MINOR, maxConcurrentRuns = 2)
    val value = exercise(annotator)
    annotator.last.partial(trace("first"))
    value.answer(second)
    assertEquals(annotator.runs.now().map(_.cancelled.now()), Vector(false, false), "two runs may go at once")
    value.answer(third)
    assertEquals(annotator.runs.now().map(_.state), Vector(first, second, third))
    assertEquals(annotator.runs.now().map(_.cancelled.now()), Vector(true, false, false), "the oldest run made room")
    assertEquals(value.kept(first).map(r => (r.ended, r.value)),
      Some((Ended.Stopped, trace("first"))))
    annotator.runs.now()(1).result.success(trace("2"))
    value.answer(first)
    assertEquals(annotator.runs.now().size, 3, "the stopped run's record is reused for its answer")
    assertEquals(value.kept(second).map(_.ended), Some(Ended.Completed))
  }

  // MALFORMED RESULTS

  test("a run that completes without a result is kept as failed") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val pending = value.control.getOrCalculateAnnotation(ProgramRunFormat)
    annotator.last.result.success(null)
    pending.map { record =>
      assert(record.ended.isInstanceOf[Ended.Failed], record.ended)
      assertEquals(value.kept(first).map(_.ended), Some(record.ended))
    }
  }

  test("a part that cannot be added is ignored; the run goes on and its result is kept") {
    val annotator = DrivenTrace()
    val value = exercise(annotator)
    val pending = value.control.getOrCalculateAnnotation(ProgramRunFormat)
    annotator.last.partial(trace("a"))
    annotator.last.partial(null)
    value.state() match {
      case FeedbackState.Running(partial, _) => assertEquals(partial.map(_.log), Some(trace("a").log))
      case other => fail(s"expected the running parts, got $other")
    }
    annotator.last.result.success(trace("a", "b"))
    pending.map(record => assertEquals((record.ended, record.value), (Ended.Completed, trace("a", "b"))))
  }
}
