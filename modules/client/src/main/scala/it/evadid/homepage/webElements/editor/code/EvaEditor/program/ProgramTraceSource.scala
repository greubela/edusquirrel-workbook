package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.user.ProgramRunner
import it.evadid.util.logging.Logger
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.simulation.python.ProgramTrace
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, AnnotationState}
import it.evadid.workbook.interactions.programming.ProgramRunAnnotator
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.vm.state.ProgrammingState

import java.time.Instant
import scala.concurrent.ExecutionContext

/** How Eva runs the program: once per kind of run the exercise offers ([[AnnotationFormat.programRuns]], statically and
  * in Pyodide), each an annotation of its own that the console shows as a trace. The user's `runner` setting chooses
  * the kind ([[shownRun]]): Run and the green flags ([[run]]) use it; an exercise that does not offer the chosen kind
  * uses its first one. The console shows that kind's run too, unless the user views the result of another kind
  * ([[view]], [[viewedRun]]) until the next run or setting.
  */
final case class ProgramTraceSource(runs: Seq[ProgramTraceSource.Run], runner: Var[ProgramRunner] = Var(ProgramRunner.Static)) {
  require(runs.nonEmpty, "A program runs in at least one way")

  /** The kind of run the setting chooses, which the console shows. */
  val shownRun: Signal[ProgramTraceSource.Run] =
    runner.signal.map(chosen => runs.find(_.format == ProgramTraceSource.format(chosen)).getOrElse(runs.head))

  /** Another kind's result the user views, while the setting is still the one it was chosen under. */
  private val viewing = Var(Option.empty[(ProgramRunner, ProgramTraceSource.Run)])

  /** The kind of run whose result the console shows: the one viewed, else the chosen one. */
  val viewedRun: Signal[ProgramTraceSource.Run] = viewing.signal.combineWith(runner.signal, shownRun)
    .map((viewed, chosen, shown) => viewed.collect { case (under, run) if under == chosen => run }.getOrElse(shown)).distinct

  /** The kinds of run with a result (running or recorded) for the current answer, in the order of [[runs]]. */
  val withResults: Signal[Seq[ProgramTraceSource.Run]] =
    Signal.combineSeq(runs.map(kind => kind.annotation.map(found => Option.when(found.nonEmpty)(kind)))).map(_.flatten).distinct

  /** Whether the user can choose how to run: the exercise offers more than one kind. */
  def choosable: Boolean = runs.size > 1

  /** Shows the result of `kind` until the next run or a change of the setting. */
  def view(kind: ProgramTraceSource.Run): Unit = viewing.set(Some(runner.now() -> kind))

  /** Runs the chosen kind of run for `request`; the console shows it again. */
  def run(request: AnnotationRequest): Unit = {
    viewing.set(None)
    runs.find(_.format == ProgramTraceSource.format(runner.now())).getOrElse(runs.head).run(request)
  }
}

object ProgramTraceSource {
  /** The annotation a `runner` runs the program as. */
  def format(runner: ProgramRunner): AnnotationFormat[ProgrammingState, ?] = runner match {
    case ProgramRunner.Static => AnnotationFormat.ProgramRunFormat
    case ProgramRunner.Pyodide => AnnotationFormat.PyodideTraceFormat
  }

  /** One kind of run, of the annotation `format`: `run` asks the editors to commit their drafts
    * ([[InteractionController.requestCommit]]: up to unreadable statements, [[it.evadid.vm.editing.commits.CommitSize]])
    * and requests a new annotation of `format` for the exercise's current answer, from its first main method (Run,
    * [[AnnotationRequest.OfAnswer]]) or a chosen one (a main method's green flag, [[AnnotationRequest.RunMain]]); `stop`
    * stops it, and `annotation` is the trace of that answer's run for the latest request, running or recorded.
    * `requested` is when `run` was last called: an unchanged answer's completed run is not run again
    * ([[it.evadid.workbook.control.FeedbackControl.getOrCalculateAnnotation]]), so a run recorded before it answered
    * that request. `startsAtMain` is whether the answer's runs start at a main method
    * ([[it.evadid.vm.analysis.ProgramAnalysis.startsAtMain]]), so a run without one says none was found. The feedback
    * control owns the run; the console only shows it.
    */
  final case class Run(format: AnnotationFormat[ProgrammingState, ?], annotation: Signal[Option[AnnotationState[ProgramTrace]]],
      run: AnnotationRequest => Unit, stop: () => Unit, requested: Signal[Option[Instant]] = Val(None),
      startsAtMain: Signal[Boolean] = Val(false)) {
    /** The setting's option running this kind. */
    def runner: ProgramRunner = if format == AnnotationFormat.PyodideTraceFormat then ProgramRunner.Pyodide else ProgramRunner.Static
  }

  /** The runs of `exercise`, one per kind of run it has an annotator of, in the feedback control of `interactions`'
    * current session, chosen by `runner` (the user's setting).
    */
  def of[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F], logger: Logger,
      runner: Var[ProgramRunner])
    (using programs: InteractionFormat.State[F] =:= ProgrammingState): ProgramTraceSource = {
    val offered: Set[AnnotationFormat[?, ?]] = exercise.annotators.map(annotator => annotator.format: AnnotationFormat[?, ?]).toSet
    ProgramTraceSource(AnnotationFormat.programRuns.filter(kind => offered.contains(kind)).map {
      case AnnotationFormat.ProgramRunFormat => runOf(interactions, exercise, AnnotationFormat.ProgramRunFormat, logger)(ProgramRunAnnotator.console)
      case AnnotationFormat.PyodideTraceFormat => runOf(interactions, exercise, AnnotationFormat.PyodideTraceFormat, logger)((_, trace) => trace)
      case other => throw IllegalArgumentException(s"${other.name} is not a kind of run")
    }, runner)
  }

  /** The run of `kind`, whose annotations the console shows as `shown` makes them traces. */
  private def runOf[F <: InteractionFormat, A](interactions: InteractionController, exercise: WorkbookInteractionElement[F],
      kind: AnnotationFormat[ProgrammingState, A], logger: Logger)(shown: (ProgrammingState, AnnotationState[A]) => AnnotationState[ProgramTrace])
    (using programs: InteractionFormat.State[F] =:= ProgrammingState): Run = {
    val format = programs.substituteContra[[S] =>> AnnotationFormat[S, A]](kind)
    val requested = Var(Option.empty[Instant])
    val request = Var[AnnotationRequest](AnnotationRequest.OfAnswer)

    def run(asked: AnnotationRequest): Unit = {
      requested.set(Some(Instant.now()))
      request.set(asked)
      interactions.requestCommit(exercise)
      interactions.feedback(exercise).getOrCalculateAnnotation(format, force = true, asked).failed
        .foreach(error => logger.logExceptionWarn(s"The program of ${exercise.elementId} did not run (${kind.name})", error))(using ExecutionContext.parasitic)
    }

    val program = interactions.historySignal(exercise).map(_.latestAnswer.map(answer => programs(answer.value)))
    val annotation = request.signal.flatMapSwitch(asked => interactions.annotationSignal(exercise, format, asked)
      .combineWith(program).map((state, answer) => state.zip(answer).map((value, program) => shown(program, value))))
    Run(kind, annotation, run, () => interactions.feedback(exercise).stopAnnotation(format, request.now()), requested.signal,
      program.map(_.exists(ProgramAnalysis.startsAtMain)).distinct)
  }
}
