package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import com.raquo.laminar.api.L.*
import it.evadid.util.logging.Logger
import it.evadid.vm.simulation.python.ProgramTrace
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationRequest, AnnotationState}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat.ProgramTraceFormat
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import java.time.Instant
import scala.concurrent.ExecutionContext

/** How Eva runs the program: once per kind of run the exercise offers ([[ProgramTraceFormat]], statically and in
  * Pyodide), each with a trace annotation of its own. The console shows the trace of one kind, `shown`: the kind run last,
  * at first the first one. [[runShown]] runs that kind (a main method's green flag).
  */
final case class ProgramTraceSource(runs: Seq[ProgramTraceSource.Run]) {
  require(runs.nonEmpty, "A program runs in at least one way")

  /** The kind of run the console shows. */
  val shown: Var[ProgramTraceFormat] = Var(runs.head.format)

  val shownRun: Signal[ProgramTraceSource.Run] = shown.signal.map(format => runs.find(_.format == format).getOrElse(runs.head))

  /** Runs `format`'s kind of run for `request` and shows it. */
  def run(format: ProgramTraceFormat, request: AnnotationRequest): Unit = runs.find(_.format == format).foreach { found =>
    shown.set(format)
    found.run(request)
  }

  /** Runs the kind of run the console shows for `request`. */
  def runShown(request: AnnotationRequest): Unit = run(shown.now(), request)
}

object ProgramTraceSource {
  /** One kind of run: `run` asks the editors to commit their drafts ([[InteractionController.requestCommit]]: up to
    * unreadable statements, [[it.evadid.vm.editing.commits.CommitSize]]) and requests a new trace annotation of `format`
    * for the exercise's current answer, from its first main method (Run, [[AnnotationRequest.OfAnswer]]) or a chosen one
    * (a main method's green flag, [[AnnotationRequest.RunMain]]); `stop` stops it, and `annotation` is that answer's
    * trace, running or recorded. `requested` is when `run` was last called: an unchanged answer's completed trace is not
    * run again ([[it.evadid.workbook.control.FeedbackControl.getOrCalculateAnnotation]]), so a trace recorded before it
    * answered that request. The feedback control owns the run; the console only shows it.
    */
  final case class Run(format: ProgramTraceFormat, annotation: Signal[Option[AnnotationState[ProgramTrace]]], run: AnnotationRequest => Unit,
      stop: () => Unit, requested: Signal[Option[Instant]] = Val(None))

  /** The runs of `exercise`, one per trace annotator it has, in the feedback control of `interactions`' current session. */
  def of[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F], logger: Logger)
    (using programs: InteractionFormat.State[F] =:= ProgrammingState): ProgramTraceSource = {
    val offered: Set[AnnotationFormat[?, ?]] = exercise.annotators.map(annotator => annotator.format: AnnotationFormat[?, ?]).toSet
    ProgramTraceSource(ProgramTraceFormat.all.filter(kind => offered.contains(kind)).map(kind => runOf(interactions, exercise, kind, logger)))
  }

  private def runOf[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F], kind: ProgramTraceFormat,
                                               logger: Logger)(using programs: InteractionFormat.State[F] =:= ProgrammingState): Run = {
    val format = programs.substituteContra[[S] =>> AnnotationFormat[S, ProgramTrace]](kind)
    val requested = Var(Option.empty[Instant])

    def run(request: AnnotationRequest): Unit = {
      requested.set(Some(Instant.now()))
      interactions.requestCommit(exercise)
      interactions.feedback(exercise).getOrCalculateAnnotation(format, force = true, request).failed
        .foreach(error => logger.logExceptionWarn(s"The program of ${exercise.elementId} did not run (${kind.name})", error))(using ExecutionContext.parasitic)
    }

    Run(kind, interactions.annotationSignal(exercise, format), run, () => interactions.feedback(exercise).stopAnnotation(format), requested.signal)
  }
}
