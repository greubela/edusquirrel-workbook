package it.evadid.homepage.webElements.editor.code.uml

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.UmlClassDiagram
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.annotation.{AnnotationFormat, AnnotationState, AnnotationStatus}
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** The class diagram annotation of an exercise's answer ([[AnnotationFormat.ClassDiagramFormat]]), as the class diagram
  * tab shows it: the last diagram generated stays `shown` while a newer one is pending, running or failed (for
  * example while the code cannot be read), and `stale` says that it is not the current answer's.
  */
final case class ClassDiagramSource(annotation: Signal[Option[AnnotationState[UmlClassDiagram]]]) {
  private def completed(state: Option[AnnotationState[UmlClassDiagram]]): Option[UmlClassDiagram] = state.collect {
    case AnnotationState.Generated(AnnotationStatus.Completed, diagram, _) => diagram
  }

  val shown: Signal[Option[UmlClassDiagram]] =
    annotation.scanLeft(completed)((last, next) => completed(next).orElse(last)).distinct

  val stale: Signal[Boolean] = annotation.combineWith(shown).map((current, last) => last.nonEmpty && completed(current).isEmpty).distinct
}

object ClassDiagramSource {
  /** The class diagram annotations of `exercise` in the feedback control of `interactions`' current session. */
  def of[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F])
      (using programs: InteractionFormat.State[F] =:= ProgrammingState): ClassDiagramSource =
    ClassDiagramSource(interactions.annotationSignal(exercise,
      programs.substituteContra[[S] =>> AnnotationFormat[S, UmlClassDiagram]](AnnotationFormat.ClassDiagramFormat)))
}
