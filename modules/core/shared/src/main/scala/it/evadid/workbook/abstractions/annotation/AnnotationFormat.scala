package it.evadid.workbook.abstractions.annotation

import it.evadid.vm.execution.{ProgramEngine, ProgramRunRecord, ProgramRunRequest}
import it.evadid.workbook.abstractions.ExecutionContextInformation
import it.evadid.vm.execution.unittest.{ProgramTest, ProgramTestRun}
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.evacuation.{EvacuationExperiment, EvacuationFlowAnnotator, EvacuationFlowResult, EvacuationFlowScenario, EvacuationMeasurement, EvacuationRun}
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

  /** What [[AnnotationRequest.OfAnswer]] asks of this format in a session run with `execution`: the request itself by
    * default; a program run's is the learner's own run by the engine they prefer.
    */
  def ownRequest(execution: ExecutionContextInformation): AnnotationRequest = AnnotationRequest.OfAnswer

  /** Whether the history records annotations of this format; otherwise they stay in the session's
    * [[it.evadid.workbook.control.FeedbackControl]], where equal requests share them, and are generated anew after a
    * reload.
    */
  def persisted: Boolean = true
}

object AnnotationFormat {
  sealed abstract class Typed[S, A](val persistedName: String)(using rw: ReadWriter[A]) extends AnnotationFormat[S, A] {
    final def codec: ReadWriter[A] = rw
  }

  /** A run of the program ([[it.evadid.workbook.interactions.programming.ProgramRunAnnotator]]), one annotation per run
    * request ([[AnnotationRequest.programRun]]), whichever engine it names ([[ProgramRunRequest.engine]]): Run and the
    * green flags, the debugger's run that records steps, and the runs graders judge, which run side by side. Parts are
    * what arrived since the previous part ([[ProgramRunRecord.followedBy]]).
    */
  case object ProgramRunFormat extends Typed[ProgrammingState, ProgramRunRecord]("ProgramRun") {
    /** The run `request` asks of `state` as it is recorded ([[AnnotationRequest.programRun]]); a static run drops
      * [[ProgramRunRequest.recordCalls]], as the interpreter traces no calls, so a console's static run and the runs
      * graders read stay one. The one place a program-run annotation reads its request from.
      */
    def run(state: ProgrammingState, request: AnnotationRequest): Option[ProgramRunRequest] =
      AnnotationRequest.programRun(state, request).map(run => if run.engine == ProgramEngine.Static then run.copy(recordCalls = false) else run)

    /** The learner's own run (Run, the automatic run after a change): from the program's start, with the program's calls
      * traced for the console, by the engine the user prefers ([[ExecutionContextInformation.preferredEngine]]).
      */
    override def ownRequest(execution: ExecutionContextInformation): AnnotationRequest =
      AnnotationRequest.Run(ProgramRunRequest(recordCalls = true, engine = execution.preferredEngine))

    /** A run names its request from its start, so that a run stopped or failed before its first part also answers it. */
    def empty(state: ProgrammingState, request: AnnotationRequest): ProgramRunRecord =
      ProgramRunRecord.empty(run(state, request).getOrElse(ProgramRunRequest()))

    def append(current: ProgramRunRecord, part: ProgramRunRecord): ProgramRunRecord = current.followedBy(part)

    def answers(state: ProgrammingState, value: ProgramRunRecord, request: AnnotationRequest): Boolean =
      run(state, request).contains(value.request)

    override def sameRequest(first: ProgramRunRecord, second: ProgramRunRecord): Boolean = first.request == second.request

    /** Runs are derived and cheap to repeat; every reader is in the session (console, debugger, previews, graders). */
    override def persisted: Boolean = false

    override def concurrentRequests: Boolean = true

    override def canonical(state: ProgrammingState, request: AnnotationRequest): AnnotationRequest =
      run(state, request).fold(request)(AnnotationRequest.Run(_))
  }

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

  /** What the run of an evacuation experiment's floor with its settings measures; it arrives as one part. The runs the
    * learner records for comparison are part of the answer ([[EvacuationExperiment.measurements]]).
    */
  case object EvacuationGridRunFormat extends Typed[EvacuationExperiment, EvacuationMeasurement]("EvacuationGridRun") {
    def empty(state: EvacuationExperiment, request: AnnotationRequest): EvacuationMeasurement = EvacuationRun.pending(state.floor, state.settings)

    def append(current: EvacuationMeasurement, part: EvacuationMeasurement): EvacuationMeasurement = part

    def answers(state: EvacuationExperiment, value: EvacuationMeasurement, request: AnnotationRequest): Boolean =
      value.floor == state.floor && value.settings == state.settings

    /** Runs are derived, one per change of the floor while simulating, and read only in the session (the editor). */
    override def persisted: Boolean = false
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
