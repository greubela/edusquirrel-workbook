package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import com.raquo.laminar.api.L.*
import it.evadid.util.logging.Logger
import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.simulation.python.ProgramTrace
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, AnnotationState}
import it.evadid.workbook.interactions.programming.ProgramRunAnnotator
import it.evadid.workbook.control.InteractionController
import it.evadid.vm.state.ProgrammingState

import java.time.Instant

/** How Eva runs the program: once per kind of run the exercise offers ([[AnnotationFormat.programRuns]], statically and
  * in Pyodide), each an annotation of its own that the console shows as a trace. The console shows the trace of one
  * kind, `shown`: the kind run last, at first the first one. [[runShown]] runs that kind (a main method's green flag).
  */
final case class ProgramTraceSource(runs: Seq[ProgramTraceSource.Run]) {
  require(runs.nonEmpty, "A program runs in at least one way")

  /** The kind of run the console shows. */
  val shown: Var[AnnotationFormat[ProgrammingState, ?]] = Var(runs.head.format)

  val shownRun: Signal[ProgramTraceSource.Run] = shown.signal.map(format => runs.find(_.format == format).getOrElse(runs.head))

  /** Runs `format`'s kind of run for `request` and shows it. */
  def run(format: AnnotationFormat[ProgrammingState, ?], request: AnnotationRequest): Unit = runs.find(_.format == format).foreach { found =>
    shown.set(format)
    found.run(request)
  }

  /** Runs the kind of run the console shows for `request`. */
  def runShown(request: AnnotationRequest): Unit = run(shown.now(), request)
}

object ProgramTraceSource {
  /** One kind of run, of the annotation `format` ([[RequestedAnnotation]]): Run (`run` with
    * [[AnnotationRequest.OfAnswer]]) or a main method's green flag ([[AnnotationRequest.RunMain]]), and `stop`;
    * `annotation` is the trace of the answer's run for the latest request, `requested` when `run` was last called (an
    * unchanged answer's completed run is not run again, so a run recorded before it answered that request).
    * `startsAtMain` is whether the answer's runs start at a main method
    * ([[it.evadid.vm.analysis.ProgramAnalysis.startsAtMain]]), so a run without one says none was found.
    */
  final case class Run(format: AnnotationFormat[ProgrammingState, ?], annotation: Signal[Option[AnnotationState[ProgramTrace]]],
      run: AnnotationRequest => Unit, stop: () => Unit, requested: Signal[Option[Instant]] = Val(None),
      startsAtMain: Signal[Boolean] = Val(false))

  /** The runs of `exercise`, one per kind of run it has an annotator of, in the feedback control of `interactions`'
    * current session.
    */
  def of[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F], logger: Logger)
    (using programs: InteractionFormat.State[F] =:= ProgrammingState): ProgramTraceSource = {
    val offered: Set[AnnotationFormat[?, ?]] = exercise.annotators.map(annotator => annotator.format: AnnotationFormat[?, ?]).toSet
    ProgramTraceSource(AnnotationFormat.programRuns.filter(kind => offered.contains(kind)).map {
      case AnnotationFormat.ProgramRunFormat => runOf(interactions, exercise, AnnotationFormat.ProgramRunFormat, logger)(ProgramRunAnnotator.console)
      case AnnotationFormat.PyodideTraceFormat => runOf(interactions, exercise, AnnotationFormat.PyodideTraceFormat, logger)((_, trace) => trace)
      case other => throw IllegalArgumentException(s"${other.name} is not a kind of run")
    })
  }

  /** The run of `kind`, whose annotations the console shows as `shown` makes them traces. */
  private def runOf[F <: InteractionFormat, A](interactions: InteractionController, exercise: WorkbookInteractionElement[F],
      kind: AnnotationFormat[ProgrammingState, A], logger: Logger)(shown: (ProgrammingState, AnnotationState[A]) => AnnotationState[ProgramTrace])
    (using programs: InteractionFormat.State[F] =:= ProgrammingState): Run = {
    val requested = RequestedAnnotation.of(interactions, exercise, kind, logger)
    val annotation = requested.annotation.combineWith(requested.program)
      .map((state, answer) => state.zip(answer).map((value, program) => shown(program, value)))
    Run(kind, annotation, requested.run, requested.stop, requested.requested, requested.program.map(_.exists(ProgramAnalysis.startsAtMain)).distinct)
  }
}
