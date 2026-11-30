package it.evadid.homepage.webElements.editor.code.uml

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.UmlClassDiagram
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.annotation.AnnotationFormat
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.control.InteractionSignals.*
import it.evadid.workbook.interactions.programming.state.ProgrammingState

/** The class diagram annotation of an exercise ([[AnnotationFormat.ClassDiagramFormat]]) as the class diagram tab shows
  * it: `latest` is the diagram of the newest answer in the history that has one, and whether a newer answer exists.
  * That diagram stays `shown` while newer answers are annotated (or cannot be, such as unreadable programs), and
  * `stale` marks it as outdated then.
  */
final case class ClassDiagramSource(latest: Signal[Option[(UmlClassDiagram, Boolean)]]) {
  val shown: Signal[Option[UmlClassDiagram]] = latest.map(_.map(_._1)).distinct
  val stale: Signal[Boolean] = latest.map(_.exists(_._2)).distinct
}

object ClassDiagramSource {
  /** The class diagram annotations in the history of `exercise` in `interactions`. */
  def of[F <: InteractionFormat](interactions: InteractionController, exercise: WorkbookInteractionElement[F])
      (using programs: InteractionFormat.State[F] =:= ProgrammingState): ClassDiagramSource =
    ClassDiagramSource(interactions.latestCompletedAnnotationSignal(exercise,
      programs.substituteContra[[S] =>> AnnotationFormat[S, UmlClassDiagram]](AnnotationFormat.ClassDiagramFormat)))
}
