package it.evadid.workbook.interactions.programming

import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.util.error.SerializedException
import it.evadid.vm.execution.{ExecutionLimits, ExecutionOutcome, ModuleInputs, ProgramEngine, ProgramRun, ProgramRunRecord, ProgramRunRequest, ProgramStop}
import it.evadid.vm.worker.WorkerCommands
import it.evadid.vm.worker.WorkerCommands.RunProgramRequest
import it.evadid.workbook.abstractions.{ExecutionContextInformation, FeedbackRunningBehavior, WorkbookInteractionElement}
import it.evadid.workbook.interactions.programming.forms.{ExecutionWorker, ProgramForms, ProgramWorkers}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, WorkbookInteractionAnnotator}
import it.evadid.workbook.abstractions.feedback.FeedbackRun
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramRunFormat
import it.evadid.workbook.abstractions.grading.GradingEvidence
import it.evadid.vm.state.ProgrammingState

import it.evadid.core.datastructures.state.State

import java.util.concurrent.atomic.AtomicBoolean
import scala.concurrent.{ExecutionContext, Future}
import scala.concurrent.duration.DurationInt

/** Runs a program as a request configures it ([[AnnotationRequest.programRun]]) by the engine it names
  * ([[ProgramRunRequest.engine]]) and annotates it with the run ([[ProgramRunFormat]]), one annotation per request:
  * the learner's own runs (Run, the green flags, the run after a change, by the engine they prefer), the debugger's
  * stepped run and the runs graders judge ([[ProgramRunAnnotator.read]]).
  *
  * A static run executes here, without a worker ([[ProgramRun.of]]): the interpreter's limits end it, and stopping ends
  * it at its next step; the startup run with default limits is the analysis's ([[ProgramForms.analysis]]),
  * so the program runs from its start once for the analysis and this annotation. A run in Pyodide runs on a worker of
  * its own ([[ProgramTraceAnnotator.runInPyodide]]), its log arriving as parts; stopping terminates the worker. At most
  * `maxConcurrentRuns` runs that may run in Pyodide go at once ([[limited]]); another one stops the oldest. A request an
  * engine cannot run ends as [[ExecutionOutcome.Unrunnable]] with the reason ([[ProgramTraceAnnotator.unsupported]]);
  * [[ProgramEngine.PyodideOrStatic]] then runs statically, and so it does where no worker is available. A program
  * that cannot run, fails or exceeds its limits completes the annotation with the reason, as that is the answer's result.
  * `inputs` are what the learner's own runs read ([[ownRequest]], [[ProgramRunAnnotator.inputsOf]]); every other request
  * names its own.
  */
final case class ProgramRunAnnotator(override val runningBehavior: FeedbackRunningBehavior = FeedbackRunningBehavior.RUN_ONLY_MANUALLY,
    override val maxConcurrentRuns: Int = 3, inputs: ModuleInputs = ModuleInputs.none)
  extends WorkbookInteractionAnnotator[ProgrammingState, ProgramRunRecord] {
  require(maxConcurrentRuns > 0, "At least one program must be able to run")
  val format: AnnotationFormat[ProgrammingState, ProgramRunRecord] = ProgramRunFormat

  /** The learner's own run (Run, the automatic run after a change): from the program's start, with the program's calls
    * traced for the console, by the engine the user prefers ([[ExecutionContextInformation.preferredEngine]]).
    */
  override def ownRequest(execution: ExecutionContextInformation): AnnotationRequest =
    ProgramRunAnnotator.learnerRun(execution.preferredEngine, inputs)(AnnotationRequest.OfAnswer)

  /** Only runs that may run on a worker of their own count against the limit: a static run needs no worker, and a run
    * bounded by its limits waits for the shared one ([[ProgramStop.Limits]]).
    */
  override def limited(request: AnnotationRequest): Boolean = request match {
    case AnnotationRequest.Run(run) => run.engine != ProgramEngine.Static && run.stop == ProgramStop.Manual
    case _ => true
  }

  def annotate(state: ProgrammingState, request: AnnotationRequest, execution: ExecutionContextInformation,
      partial: ProgramRunRecord => Unit): FeedbackRun[ProgramRunRecord] = ProgramRunFormat.run(state, request) match {
    case None => FeedbackRun(Future.failed(SerializedException("A program run needs its request")), () => ())
    case Some(run) => ProgramRunAnnotator.start(state, run, execution.programs, partial)(using execution.futureExecutionContext)
  }
}

object ProgramRunAnnotator {
  /** What the learner's own runs of `interaction`'s answer read; none where it offers no runs. */
  def inputsOf(interaction: WorkbookInteractionElement[?]): ModuleInputs =
    interaction.annotators.collectFirst { case runs: ProgramRunAnnotator => runs.inputs }.getOrElse(ModuleInputs.none)

  /** The learner's run `request` by `engine` reading `inputs`: the answer's own run is the whole program's, traced for the
    * console. The one place the learner's runs (Run, the run after a change, the green flags, the debugger) get both.
    */
  def learnerRun(engine: ProgramEngine, inputs: ModuleInputs = ModuleInputs.none)(request: AnnotationRequest): AnnotationRequest = request match {
    case AnnotationRequest.OfAnswer => AnnotationRequest.Run(ProgramRunRequest(recordCalls = true, engine = engine, inputs = inputs))
    case AnnotationRequest.Run(run) => AnnotationRequest.Run(run.copy(engine = engine, inputs = inputs))
    case other => other
  }

  /** Runs `run` of `state` by the engine it names: the one place that hands a run to its engine, for the answer's runs
    * ([[ProgramRunAnnotator.annotate]]) and any other program's ([[result]]). Parts arrive as `partial`; a run that
    * ends as the answer's result fails with [[FeedbackRun.Ended]].
    */
  def start(state: ProgrammingState, run: ProgramRunRequest, programs: ProgramForms,
      partial: ProgramRunRecord => Unit)(using ExecutionContext): FeedbackRun[ProgramRunRecord] = run.engine match {
    case ProgramEngine.Static => static(state, run, programs)
    case ProgramEngine.Pyodide => ProgramTraceAnnotator.unsupported(state, run) match {
      case Some(reason) => FeedbackRun.ended(unrunnable(run, reason))
      case None => worker(state, run, programs.workers).fold(ProgramTraceAnnotator.noWorker)(ProgramTraceAnnotator.runInPyodide(state, run, _, partial))
    }
    case ProgramEngine.PyodideOrStatic =>
      val pyodide = if ProgramTraceAnnotator.unsupported(state, run).isEmpty then worker(state, run, programs.workers) else None
      pyodide.fold(static(state, run, programs))(ProgramTraceAnnotator.runInPyodide(state, run, _, partial))
  }

  /** The worker Pyodide runs `run` of `state` on ([[ProgramStop]]) and how to release it: one bounded by its limits runs
    * on the shared worker, where there is one, and releasing it does nothing; any other on a worker of its own
    * within its time, which releasing terminates. None where no such worker is available.
    */
  private def worker(state: ProgrammingState, run: ProgramRunRequest,
      workers: ProgramWorkers): Option[ExecutionWorker] = run.stop match {
    case ProgramStop.Limits => Option.when(WorkerCommands.runProgram.isHandledBy(workers.shared, RunProgramRequest(state, run)))(
      ExecutionWorker(workers.shared, () => ()))
    case ProgramStop.Manual => workers.isolated(run.limits.maxSeconds.seconds)
  }

  /** The whole record of `run` of `state`, a program that is no answer (a sample solution, the program of a find-the-line
    * exercise): its parts joined as an answer's annotation joins them, ended with what it logged; it fails only where the
    * execution itself fails. Callers read it through [[ProgramForms.run]], which shares it.
    */
  def result(state: ProgrammingState, run: ProgramRunRequest, programs: ProgramForms)(using ExecutionContext): Future[ProgramRunRecord] = {
    val request = AnnotationRequest.Run(run)
    val parts = State(ProgramRunFormat.empty(state, request))
    start(state, ProgramRunFormat.run(state, request).getOrElse(run), programs, part => parts.update(ProgramRunFormat.append(_, part)))
      .result.recover { case FeedbackRun.Ended(part: ProgramRunRecord) => ProgramRunFormat.append(parts.now(), part) }
  }

  /** The run `run` of the graded answer, as a grader reads it from `evidence`: the recorded one, else a new one. */
  def read(evidence: GradingEvidence[ProgrammingState], run: ProgramRunRequest): Future[ProgramRunRecord] =
    evidence.annotations.fold(Future.failed[ProgramRunRecord](SerializedException("The program run cannot be read here"))) {
      _.annotation(ProgramRunFormat, AnnotationRequest.Run(run), force = true)
    }

  /** `run` of `state` on the interpreter; the startup run with default limits, reading any inputs, is the analysis's,
    * recorded for `run`.
    */
  private def static(state: ProgrammingState, run: ProgramRunRequest, programs: ProgramForms)(using ExecutionContext): FeedbackRun[ProgramRunRecord] =
    // The interpreter measures no time and is never stopped by request, so these do not change its run.
    if run.copy(engine = ProgramEngine.Static, recordCalls = false, observe = false, stop = ProgramStop.Manual,
      limits = run.limits.copy(maxSeconds = ExecutionLimits().maxSeconds)) == ProgramRunRequest(inputs = run.inputs).resolved(state) then
      FeedbackRun(programs.analysis(state, ProgramRunRequest(inputs = run.inputs)).map(_.run match {
        case console: ProgramRunRecord.Console => console.copy(request = run)
        case other => other
      }), () => ())
    else {
      val cancelled = AtomicBoolean(false)
      FeedbackRun(Future(ProgramRun.of(state, run, () => cancelled.get())), () => cancelled.set(true))
    }

  /** The record of `run`, which Pyodide cannot run for `reason`. */
  private def unrunnable(run: ProgramRunRequest, reason: MessageText): ProgramRunRecord = ProgramRunRecord.empty(run) match {
    case stepped: ProgramRunRecord.Stepped => stepped.copy(outcome = ExecutionOutcome.Unrunnable(reason), ranOn = ProgramEngine.Pyodide)
    case console: ProgramRunRecord.Console => console.copy(outcome = ExecutionOutcome.Unrunnable(reason), ranOn = ProgramEngine.Pyodide)
  }
}
