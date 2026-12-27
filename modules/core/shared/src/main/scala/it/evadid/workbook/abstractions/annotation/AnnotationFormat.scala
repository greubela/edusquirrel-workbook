package it.evadid.workbook.abstractions.annotation

import it.evadid.vm.execution.{ProgramRunRecord, ProgramRunRequest}
import it.evadid.vm.execution.unittest.{ProgramTest, ProgramTestRun}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.evacuation.{EvacuationFlowAnnotator, EvacuationFlowResult, EvacuationFlowScenario}
import it.evadid.core.util.io.serializer.{Persisted, PersistedNames}
import upickle.default.*

/** What an annotation of answers of type `S` is and how it is saved: a workbook-independent singleton with a stable
  * name and the codec of its value `A`. Annotations arrive in parts: `append` adds a part to what arrived so far,
  * starting from `empty`. Generating one is the work of a [[WorkbookInteractionAnnotator]].
  */
sealed trait AnnotationFormat[-S, A] extends Persisted {
  def codec: ReadWriter[A]

  /** The annotation of `state` that `request` asks for before any part arrived, which a generation records also when
    * it stops or fails before its first part.
    */
  def empty(state: S, request: AnnotationRequest): A

  def append(current: A, part: A): A

  /** Whether `value`, recorded for `state`, is what `request` asks for, so the request reuses it. */
  def answers(state: S, value: A, request: AnnotationRequest): Boolean

  /** Whether two values recorded for one answer answer the same requests ([[answers]]), so that a completed one
    * supersedes the other when it stopped or failed; by default every value answers every request alike.
    */
  def sameRequest(first: A, second: A): Boolean = true

  /** Whether annotations of one answer for different requests run side by side (unit-test runs of different tests);
    * otherwise a request stops the running one of another request, as the answer shows one run of a program.
    */
  def concurrentRequests: Boolean = false

  /** The one form of all requests that ask `state` for the same annotation (a Run and the startup run graders ask for),
    * so they join one run; by default the request itself.
    */
  def canonical(state: S, request: AnnotationRequest): AnnotationRequest = request
}

object AnnotationFormat {
  sealed abstract class Typed[S, A](val persistedName: String)(using rw: ReadWriter[A]) extends AnnotationFormat[S, A] {
    final def codec: ReadWriter[A] = rw
  }

  /** A run of the program, by the engine its format names ([[ProgramRunFormat]], [[PyodideTraceFormat]]), one
    * annotation per run request ([[AnnotationRequest.programRun]]): Run and the green flags, the debugger's run that
    * records steps, and the runs graders judge, which run side by side. Parts are what arrived since the previous part
    * ([[ProgramRunRecord.followedBy]]).
    */
  sealed abstract class ProgramRuns(name: String) extends Typed[ProgrammingState, ProgramRunRecord](name) {
    /** The run `request` asks of `state` as this engine records it ([[AnnotationRequest.programRun]]); an engine that
      * traces no calls of the program's own functions drops [[ProgramRunRequest.recordCalls]], so a console's run and
      * the runs graders read stay one. The one place a program-run annotation reads its request from.
      */
    def run(state: ProgrammingState, request: AnnotationRequest): Option[ProgramRunRequest] =
      AnnotationRequest.programRun(state, request).map(recorded)

    /** `run` as this engine records it. */
    protected def recorded(run: ProgramRunRequest): ProgramRunRequest = run

    /** A run names its request from its start, so that a run stopped or failed before its first part also answers it. */
    def empty(state: ProgrammingState, request: AnnotationRequest): ProgramRunRecord =
      ProgramRunRecord.empty(run(state, request).getOrElse(ProgramRunRequest()))

    def append(current: ProgramRunRecord, part: ProgramRunRecord): ProgramRunRecord = current.followedBy(part)

    def answers(state: ProgrammingState, value: ProgramRunRecord, request: AnnotationRequest): Boolean =
      run(state, request).contains(value.request)

    override def sameRequest(first: ProgramRunRecord, second: ProgramRunRecord): Boolean = first.request == second.request

    override def concurrentRequests: Boolean = true

    override def canonical(state: ProgrammingState, request: AnnotationRequest): AnnotationRequest =
      run(state, request).fold(request)(AnnotationRequest.Run(_))
  }

  /** A run in Pyodide ([[it.evadid.workbook.interactions.programming.PyodideTraceAnnotator]]). Its persisted name stays
    * `ProgramTrace`, which the version deployed for the GdP course wrote.
    */
  case object PyodideTraceFormat extends ProgramRuns("ProgramTrace")

  /** A static run on the shared interpreter ([[it.evadid.workbook.interactions.programming.ProgramRunAnnotator]]): Eva's
    * static Run and the runs graders judge, e.g. a call's result, the calls or the drawing. A run arrives at once.
    */
  case object ProgramRunFormat extends ProgramRuns("ProgramRun") {
    override protected def recorded(run: ProgramRunRequest): ProgramRunRequest = run.copy(recordCalls = false)
  }

  /** The ways Eva runs a program with a console, in the order it offers them: statically and in Pyodide. */
  lazy val programRuns: Seq[ProgramRuns] = List(ProgramRunFormat, PyodideTraceFormat)

  /** How a flow evacuation scenario evacuates with one strategy; each strategy's result is an annotation of its own,
    * which a request for that strategy reuses. The result arrives as one part.
    */
  case object EvacuationFlowResultFormat extends Typed[EvacuationFlowScenario, EvacuationFlowResult]("EvacuationFlowResult") {
    def empty(state: EvacuationFlowScenario, request: AnnotationRequest): EvacuationFlowResult =
      EvacuationFlowResult.pending(EvacuationFlowAnnotator.strategyOf(request), state.graph)

    def append(current: EvacuationFlowResult, part: EvacuationFlowResult): EvacuationFlowResult = part

    def answers(state: EvacuationFlowScenario, value: EvacuationFlowResult, request: AnnotationRequest): Boolean =
      value.strategy == EvacuationFlowAnnotator.strategyOf(request)

    override def sameRequest(first: EvacuationFlowResult, second: EvacuationFlowResult): Boolean = first.strategy == second.strategy
  }

  /** A unit-test run of the program ([[it.evadid.workbook.interactions.programming.ProgramTestAnnotator]]), one per
    * test ([[AnnotationRequest.RunTest]]), which the graders of that test read.
    */
  case object ProgramTestRunFormat extends Typed[ProgrammingState, ProgramTestRun]("ProgramTestRun") {
    def empty(state: ProgrammingState, request: AnnotationRequest): ProgramTestRun = ProgramTestRun(testOf(request).fold("")(_.key), None)

    def append(current: ProgramTestRun, part: ProgramTestRun): ProgramTestRun = part

    def answers(state: ProgrammingState, value: ProgramTestRun, request: AnnotationRequest): Boolean =
      testOf(request).exists(_.key == value.test)

    override def sameRequest(first: ProgramTestRun, second: ProgramTestRun): Boolean = first.test == second.test

    override def concurrentRequests: Boolean = true

    private def testOf(request: AnnotationRequest): Option[ProgramTest] = request match {
      case AnnotationRequest.RunTest(test) => Some(test)
      case _ => None
    }
  }

  /** Every annotation format, as the compiler finds them. */
  lazy val registry: PersistedNames[AnnotationFormat[?, ?]] = PersistedNames.ofSealed[AnnotationFormat[?, ?]]

  given ReadWriter[AnnotationFormat[?, ?]] = registry.readWriter
}
