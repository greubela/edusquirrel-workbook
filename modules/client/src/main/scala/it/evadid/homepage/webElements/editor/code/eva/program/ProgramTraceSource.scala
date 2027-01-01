package it.evadid.homepage.webElements.editor.code.eva.program

import com.raquo.laminar.api.L.*
import it.evadid.core.util.logging.Logger
import it.evadid.vm.execution.{ModuleInputs, ProgramEngine, ProgramRunRecord, ProgramRunRequest, RunnableProgram}
import it.evadid.workbook.abstractions.{InteractionFormat, StateReference, WorkbookInteractionElement}
import it.evadid.core.datastructures.state.LatestResult
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramRunFormat
import it.evadid.workbook.abstractions.annotation.AnnotationRequest
import it.evadid.workbook.abstractions.feedback.FeedbackState
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.interactions.programming.ProgramRunAnnotator
import it.evadid.vm.state.ProgrammingState

import java.time.Instant

/** How Eva runs the program: once per engine ([[ProgramEngine]]), each run an annotation of its own
  * ([[ProgramRunFormat]]) that the console shows as a trace. The user's `runner` setting chooses the engine
  * ([[shownRun]]): Run and the green flags ([[run]]) use it. The console shows that engine's run only; the setting, not
  * the console, switches between them.
  */
final case class ProgramTraceSource(runs: Seq[ProgramTraceSource.Run], runner: Var[ProgramEngine] = Var(ProgramEngine.Static)) {
  require(runs.nonEmpty, "A program runs in at least one way")

  /** The engine's run the setting chooses, which the console shows. */
  val shownRun: Signal[ProgramTraceSource.Run] = runner.signal.map(chosen => runs.find(_.engine == chosen).getOrElse(runs.head))

  /** Whether the user can choose how to run: more than one engine runs. */
  def choosable: Boolean = runs.size > 1

  /** Runs `request` by the chosen engine. */
  def run(request: AnnotationRequest): Unit = runs.find(_.engine == runner.now()).getOrElse(runs.head).run(request)
}

object ProgramTraceSource {
  /** The runs by one `engine` ([[RequestedAnnotation]]): Run (`run` with [[AnnotationRequest.OfAnswer]], the whole
    * program's run traced for the console) or a main method's green flag ([[AnnotationRequest.Run]] from that main),
    * each by `engine` ([[learnerRun]]), and `stop`; `annotation` is the trace of the answer's run for the latest request,
    * `requested` when `run` was last called (an unchanged answer's completed run is not run again, so a run recorded
    * before it answered that request). `startsAtMain` is whether the answer's runs start at a main method
    * ([[RunnableProgram.startsAtMain]]), so a run without one says none was found; `latest` the
    * latest run for the latest request, which the console shows while the answer has none ([[RequestedAnnotation.latest]]).
    * The feedback control owns the run; the console only shows it.
    */
  final case class Run(engine: ProgramEngine, annotation: Signal[FeedbackState[ProgramRunRecord]],
      run: AnnotationRequest => Unit, stop: () => Unit, requested: Signal[Option[Instant]] = Val(None),
      startsAtMain: Signal[Boolean] = Val(false), latest: Signal[Option[LatestResult[StateReference, ProgramRunRecord]]] = Val(None))

  /** The learner's run `request` by `engine` reading `inputs` ([[ProgramRunAnnotator.inputs]]): Run is the whole
    * program's run traced for the console. The one place the learner's runs (Run, the green flags, the debugger) get both.
    */
  def learnerRun(engine: ProgramEngine, inputs: ModuleInputs = ModuleInputs.none)(request: AnnotationRequest): AnnotationRequest = request match {
    case AnnotationRequest.OfAnswer => AnnotationRequest.Run(ProgramRunRequest(recordCalls = true, engine = engine, inputs = inputs))
    case AnnotationRequest.Run(run) => AnnotationRequest.Run(run.copy(engine = engine, inputs = inputs))
    case other => other
  }

  /** The runs of `exercise`, one per engine, in the feedback control of `interactions`' current session, chosen by
    * `runner` (the user's setting); none for an exercise that offers no run (an upload done elsewhere).
    */
  def of[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F], logger: Logger,
      runner: Var[ProgramEngine])
    (using programs: InteractionFormat.State[F] =:= ProgrammingState): Option[ProgramTraceSource] =
    Option.when(exercise.annotators.exists(_.format == ProgramRunFormat))(
      ProgramTraceSource(ProgramEngine.values.toSeq.map(runOf(interactions, exercise, _, logger)), runner))

  /** The runs by `engine`. */
  private def runOf[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F],
      engine: ProgramEngine, logger: Logger)(using programs: InteractionFormat.State[F] =:= ProgrammingState): Run = {
    val requested = RequestedAnnotation.of(interactions, exercise, ProgramRunFormat, logger,
      learnerRun(engine, ProgramRunAnnotator.inputsOf(exercise)))
    Run(engine, requested.annotation, requested.run, requested.stop, requested.requested,
      requested.program.map(_.exists(RunnableProgram.startsAtMain)).distinct, requested.latest)
  }
}
