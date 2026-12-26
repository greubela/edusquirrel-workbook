package it.evadid.homepage.webElements.editor.code.eva.program

import com.raquo.laminar.api.L.*
import it.evadid.workbook.session.user.ProgramRunner
import it.evadid.core.util.logging.Logger
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.execution.ProgramRunRecord
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, AnnotationState}
import it.evadid.workbook.interactions.programming.ProgramTraceAnnotator
import it.evadid.workbook.control.InteractionController
import it.evadid.vm.state.ProgrammingState

import java.time.Instant

/** How Eva runs the program: once per kind of run the exercise offers ([[AnnotationFormat.programRuns]], statically and
  * in Pyodide), each an annotation of its own that the console shows as a trace. The user's `runner` setting chooses
  * the kind ([[shownRun]]): Run and the green flags ([[run]]) use it; an exercise that does not offer the chosen kind
  * uses its first one. The console shows that kind's run only; the setting, not the console, switches between them.
  */
final case class ProgramTraceSource(runs: Seq[ProgramTraceSource.Run], runner: Var[ProgramRunner] = Var(ProgramRunner.Static)) {
  require(runs.nonEmpty, "A program runs in at least one way")

  /** The kind of run the setting chooses, which the console shows. */
  val shownRun: Signal[ProgramTraceSource.Run] =
    runner.signal.map(chosen => runs.find(_.format == ProgramRunner.format(chosen)).getOrElse(runs.head))

  /** Whether the user can choose how to run: the exercise offers more than one kind. */
  def choosable: Boolean = runs.size > 1

  /** Runs the chosen kind of run for `request`. */
  def run(request: AnnotationRequest): Unit =
    runs.find(_.format == ProgramRunner.format(runner.now())).getOrElse(runs.head).run(request)
}

object ProgramTraceSource {
  /** One kind of run, of the annotation `format` ([[RequestedAnnotation]]): Run (`run` with
    * [[AnnotationRequest.OfAnswer]]) or a main method's green flag ([[AnnotationRequest.Run]] from that main), and `stop`;
    * `annotation` is the trace of the answer's run for the latest request, `requested` when `run` was last called (an
    * unchanged answer's completed run is not run again, so a run recorded before it answered that request).
    * `startsAtMain` is whether the answer's runs start at a main method
    * ([[it.evadid.vm.analysis.ProgramAnalysis.startsAtMain]]), so a run without one says none was found.
    * The feedback control owns the run; the console only shows it.
    */
  final case class Run(format: AnnotationFormat[ProgrammingState, ?], annotation: Signal[Option[AnnotationState[ProgramRunRecord]]],
      run: AnnotationRequest => Unit, stop: () => Unit, requested: Signal[Option[Instant]] = Val(None),
      startsAtMain: Signal[Boolean] = Val(false)) {
    /** The setting's option running this kind. */
    def runner: ProgramRunner = ProgramRunner.of(format).getOrElse(ProgramRunner.Static)
  }

  /** The runs of `exercise`, one per kind of run it has an annotator of, in the feedback control of `interactions`'
    * current session, chosen by `runner` (the user's setting); none for an exercise that offers no run (an upload done
    * elsewhere).
    */
  def of[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F], logger: Logger,
      runner: Var[ProgramRunner])
    (using programs: InteractionFormat.State[F] =:= ProgrammingState): Option[ProgramTraceSource] = {
    val offered: Set[AnnotationFormat[?, ?]] = exercise.annotators.map(annotator => annotator.format: AnnotationFormat[?, ?]).toSet
    val kinds = AnnotationFormat.programRuns.filter(kind => offered.contains(kind))
    Option.when(kinds.nonEmpty)(ProgramTraceSource(kinds.map(runOf(interactions, exercise, _, logger)), runner))
  }

  /** The run of `kind`, whose annotations the console shows as failed where the program did not complete
    * ([[ProgramTraceAnnotator.shown]]).
    */
  private def runOf[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F],
      kind: AnnotationFormat.ProgramRuns, logger: Logger)(using programs: InteractionFormat.State[F] =:= ProgrammingState): Run = {
    val requested = RequestedAnnotation.of(interactions, exercise, kind, logger)
    Run(kind, requested.annotation.map(_.map(ProgramTraceAnnotator.shown)), requested.run, requested.stop, requested.requested, requested.program.map(_.exists(ProgramAnalysis.startsAtMain)).distinct)
  }
}
