package it.evadid.workbook.abstractions.annotation

import it.evadid.vm.execution.python.{ProgramSteps, ProgramTrace}
import it.evadid.vm.execution.{ProgramRun, ProgramRunConfig}
import it.evadid.vm.execution.unittest.{ProgramTest, ProgramTestRun}
import it.evadid.workbook.interactions.programming.ProgramTraceAnnotator
import it.evadid.vm.state.ProgrammingState
import it.evadid.workbook.interactions.evacuation.{EvacuationFlowAnnotator, EvacuationFlowResult, EvacuationFlowScenario}
import upickle.default.*

/** What an annotation of answers of type `S` is and how it is saved: a workbook-independent singleton with a stable
  * name and the codec of its value `A`. Annotations arrive in parts: `append` adds a part to what arrived so far,
  * starting from `empty`. Generating one is the work of a [[WorkbookInteractionAnnotator]].
  */
sealed trait AnnotationFormat[-S, A] {
  /** The stable name saved annotations are tagged with; independent of the object's name. */
  def name: String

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
  sealed abstract class Typed[S, A](val name: String)(using rw: ReadWriter[A]) extends AnnotationFormat[S, A] {
    final def codec: ReadWriter[A] = rw
  }

  /** The console log of a run of the program's Python form in Pyodide
    * ([[it.evadid.workbook.interactions.programming.PyodideTraceAnnotator]]): output, errors and traced calls. Parts are
    * the entries logged since the previous part. Its persisted name stays `ProgramTrace`, which the version deployed for
    * the GdP course wrote.
    */
  case object PyodideTraceFormat extends Typed[ProgrammingState, ProgramTrace]("ProgramTrace") {
    /** A run names the main method it starts at from its start, so that a run stopped or failed before its first entry
      * also answers its request; none where it cannot start at the requested one.
      */
    def empty(state: ProgrammingState, request: AnnotationRequest): ProgramTrace =
      ProgramTrace.empty.copy(main = ProgramTraceAnnotator.mainToRun(state, request).toOption.flatten)

    def append(current: ProgramTrace, part: ProgramTrace): ProgramTrace = current.followedBy(part)

    /** A run answers a request that starts the program at the main method it ran
      * ([[it.evadid.workbook.interactions.programming.ProgramTraceAnnotator.mainToRun]]).
      */
    def answers(state: ProgrammingState, value: ProgramTrace, request: AnnotationRequest): Boolean =
      ProgramTraceAnnotator.mainToRun(state, request).contains(value.main)

    /** Runs of the same main method. */
    override def sameRequest(first: ProgramTrace, second: ProgramTrace): Boolean = first.main == second.main
  }

  /** A run of a Python program line by line in Pyodide ([[it.evadid.workbook.interactions.programming.PyodideStepsAnnotator]]):
    * each step with the program's calls, their variables and what it logged. Parts are the entries logged since the
    * previous part, read as steps ([[ProgramSteps.followedBy]]). Requests answer as for [[PyodideTraceFormat]], by the
    * main method a run starts at.
    */
  case object ProgramStepsFormat extends Typed[ProgrammingState, ProgramSteps]("ProgramSteps") {
    def empty(state: ProgrammingState, request: AnnotationRequest): ProgramSteps =
      ProgramSteps.empty.copy(main = ProgramTraceAnnotator.mainToRun(state, request).toOption.flatten)

    def append(current: ProgramSteps, part: ProgramSteps): ProgramSteps = current.followedBy(part)

    def answers(state: ProgrammingState, value: ProgramSteps, request: AnnotationRequest): Boolean =
      ProgramTraceAnnotator.mainToRun(state, request).contains(value.main)

    override def sameRequest(first: ProgramSteps, second: ProgramSteps): Boolean = first.main == second.main
  }

  /** The ways Eva runs a program with a console, in the order it offers them: statically and in Pyodide. */
  lazy val programRuns: Seq[AnnotationFormat[ProgrammingState, ?]] = List(ProgramRunFormat, PyodideTraceFormat)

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

  /** A static run of the program on the shared interpreter
    * ([[it.evadid.workbook.interactions.programming.ProgramRunAnnotator]]), one per run configuration
    * ([[AnnotationRequest.RunProgram]]): Eva's static Run (the startup run, from a chosen main method for a green flag)
    * and the runs graders judge, e.g. a call's result, the calls or the drawing. A run arrives at once.
    */
  case object ProgramRunFormat extends Typed[ProgrammingState, ProgramRun]("ProgramRun") {
    def empty(state: ProgrammingState, request: AnnotationRequest): ProgramRun =
      ProgramRun(runOf(state, request).getOrElse(ProgramRunConfig()))

    def append(current: ProgramRun, part: ProgramRun): ProgramRun = part

    def answers(state: ProgrammingState, value: ProgramRun, request: AnnotationRequest): Boolean =
      runOf(state, request).contains(value.run)

    override def sameRequest(first: ProgramRun, second: ProgramRun): Boolean = first.run == second.run

    override def concurrentRequests: Boolean = true

    override def canonical(state: ProgrammingState, request: AnnotationRequest): AnnotationRequest =
      runOf(state, request).fold(request)(AnnotationRequest.RunProgram(_))

    /** The run `request` asks for, as `state`'s runs record it ([[ProgramRunConfig.normalized]]): the startup run for the
      * answer (Run) or from a chosen main method (a green flag), else the configured one; none for a unit test.
      */
    def runOf(state: ProgrammingState, request: AnnotationRequest): Option[ProgramRunConfig] = (request match {
      case AnnotationRequest.OfAnswer => Some(ProgramRunConfig())
      case AnnotationRequest.RunMain(main) => Some(ProgramRunConfig(main = Some(main)))
      case AnnotationRequest.RunProgram(run) => Some(run)
      case AnnotationRequest.RunTest(_) => None
    }).map(_.normalized(state))
  }

  lazy val knownFormats: Seq[AnnotationFormat[?, ?]] = List(ProgramRunFormat, PyodideTraceFormat, ProgramStepsFormat, ProgramTestRunFormat,
    EvacuationFlowResultFormat)

  def fromName(name: String): AnnotationFormat[?, ?] =
    knownFormats.find(_.name == name).getOrElse(throw new IllegalArgumentException(s"Unknown annotation format '$name'"))

  given ReadWriter[AnnotationFormat[?, ?]] = readwriter[String].bimap(_.name, fromName)
}
