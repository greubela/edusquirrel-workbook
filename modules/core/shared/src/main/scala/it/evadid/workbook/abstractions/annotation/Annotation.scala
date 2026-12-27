package it.evadid.workbook.abstractions.annotation

import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackRunningBehavior, StateReference}
import upickle.default.*

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import it.evadid.vm.execution.ProgramRunRequest
import it.evadid.vm.state.ProgrammingState
import it.evadid.vm.execution.unittest.ProgramTest
import upickle.implicits.key
import it.evadid.evacuation.evacuationFlow.algorithm.strategy.EvacuationFlowStrategy

/** How the generation of an annotation ended. */
enum AnnotationStatus derives ReadWriter {
  @key("Completed")
  case Completed
  /** Stopped on request, or because its answer changed; the value holds what arrived until then. */
  @key("Stopped")
  case Stopped
  /** The value holds what arrived before the failure. */
  @key("Failed")
  case Failed(message: String)

  /** Whether a forced request generates the annotation again: a completed one is the answer's result and is kept,
    * as a completed grading is; a stopped or failed one is generated anew.
    */
  def shouldRetry: Boolean = this != Completed
}

/** A generated annotation as saved in a history. It refers to its answer instead of copying it. */
final case class AnnotationRecord[A](state: StateReference, format: AnnotationFormat[?, A], status: AnnotationStatus,
    value: A, time: Instant)

object AnnotationRecord {
  /** The value is saved with its format's codec; the format's name selects that codec when reading. */
  given ReadWriter[AnnotationRecord[?]] = readwriter[ujson.Value].bimap[AnnotationRecord[?]](record => encode(record), decode)

  private def encode[A](record: AnnotationRecord[A]): ujson.Value = ujson.Obj(
    "state" -> writeJs(record.state), "format" -> record.format.persistedName, "status" -> writeJs(record.status),
    "value" -> writeJs(record.value)(using record.format.codec), "time" -> writeJs(record.time))

  private def decode(json: ujson.Value): AnnotationRecord[?] = typed(AnnotationFormat.registry.read(json("format").str), json)

  private def typed[A](format: AnnotationFormat[?, A], json: ujson.Value): AnnotationRecord[A] = AnnotationRecord(
    JsonText.read[StateReference](json("state")), format, JsonText.read[AnnotationStatus](json("status")),
    JsonText.read[A](json("value"))(using format.codec), JsonText.read[Instant](json("time")))
}

/** What is known about one annotation of one answer. */
enum AnnotationState[+A] {
  /** Recorded as requested without a result here: it runs in another session, or its session ended first. */
  case Requested(since: Instant)
  /** Running in this session; `partial` holds the parts that arrived so far. */
  case Running(partial: A, since: Instant)
  case Generated(status: AnnotationStatus, value: A, at: Instant)
}

/** What a request asks of an annotation besides its answer. Requests are not saved: a recorded annotation tells what it
  * answers ([[AnnotationFormat.answers]]).
  */
enum AnnotationRequest {
  /** The annotation of the answer as it is: a program runs from its own start, its first main method. */
  case OfAnswer
  /** A run of the program as `run` asks ([[it.evadid.vm.execution.ProgramRunRequest]]): from a main method (a green
    * flag), or a call that graders judge. The format is the engine that runs it.
    */
  case Run(run: ProgramRunRequest)
  /** A run of the unit test `test` ([[it.evadid.vm.execution.unittest.ProgramTest]]), which a unit-test grader grades. */
  case RunTest(test: ProgramTest)
  /** A simulation of a flow evacuation scenario with `strategy`; [[OfAnswer]] simulates with the closest goal. */
  case SimulateFlow(strategy: EvacuationFlowStrategy)
}

object AnnotationRequest {
  /** The program run `request` asks of `state`, as its run records it ([[ProgramRunRequest.resolved]]): the startup run
    * for the answer, else the requested run; none for a request that is not a program run's. The one place every
    * program-run format reads its request from.
    */
  def programRun(state: ProgrammingState, request: AnnotationRequest): Option[ProgramRunRequest] = (request match {
    case OfAnswer => Some(ProgramRunRequest())
    case Run(run) => Some(run)
    case _ => None
  }).map(_.resolved(state))
}

/** Generates annotations of one format for an interaction's answers. Configured on the interaction element next to
  * its graders, at most one per format; [[it.evadid.workbook.control.FeedbackControl]] calls it.
  */
trait WorkbookInteractionAnnotator[S, A] {
  def format: AnnotationFormat[S, A]

  /** Whether a changed answer is annotated without a request, as graders can grade it; by default only on request. */
  def runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY

  /** How many of its annotations may run at once in a session; starting another stops the oldest. */
  def maxConcurrentRuns: Int = Int.MaxValue

  /** Starts generating the annotation of `state` that `request` asks for; parts go to `partial` as they arrive. */
  def annotate(state: S, request: AnnotationRequest, execution: ExecutionContextInformation, partial: A => Unit): AnnotationRun[A]
}

/** A started generation: its complete result, and how to stop it. Once stopped, `result` may never complete. A result
  * that fails with [[AnnotationRun.Ended]] completes the annotation with the parts that arrived and the last part it
  * holds; any other failure fails it.
  */
final case class AnnotationRun[A](result: Future[A], cancel: () => Unit)

object AnnotationRun {
  /** Ends a generation whose parts so far are its result, followed by `part`: a program run that stopped at an error or
    * its time limit, whose output until then is the answer's result.
    */
  final case class Ended[A](part: A) extends RuntimeException("The annotation ended with the parts that arrived", null, false, false)

  /** A generation that ends at once with `part` ([[Ended]]). */
  def ended[A](part: A): AnnotationRun[A] = AnnotationRun(Future.failed(Ended(part)), () => ())
}

/** How a grader reads an annotation of the answer it grades ([[it.evadid.workbook.abstractions.grading.GradingEvidence]]). */
trait AnnotationReader[S] {
  /** The value of the completed annotation of `format` that answers `request`: recorded, joined while it runs, or
    * generated now; `force` generates anew one whose status asks for it ([[AnnotationStatus.shouldRetry]]). Fails with
    * the reason of an annotation that did not complete.
    */
  def annotation[A](format: AnnotationFormat[S, A], request: AnnotationRequest, force: Boolean): Future[A]
}

object AnnotationReader {
  /** Generates the annotations of `state` with `annotators`, one per format, without recording them: grading outside a
    * session.
    */
  def unrecorded[S](state: S, annotators: Seq[WorkbookInteractionAnnotator[S, ?]], execution: ExecutionContextInformation): AnnotationReader[S] =
    new AnnotationReader[S] {
      def annotation[A](format: AnnotationFormat[S, A], request: AnnotationRequest, force: Boolean): Future[A] =
        annotators.find(_.format == format).fold(Future.failed(new IllegalArgumentException(s"No annotator of ${format.persistedName}"))) { annotator =>
          annotator.asInstanceOf[WorkbookInteractionAnnotator[S, A]].annotate(state, request, execution, _ => ()).result
            .recover { case AnnotationRun.Ended(part) => format.append(format.empty(state, request), part.asInstanceOf[A]) }(using ExecutionContext.parasitic)
        }
    }
}
