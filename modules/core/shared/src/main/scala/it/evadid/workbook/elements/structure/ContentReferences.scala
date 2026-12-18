package it.evadid.workbook.elements.structure

import it.evadid.core.datastructures.language.{DrawingSource, ProgramSource, WorkbookContent}
import it.evadid.core.datastructures.language.WorkbookContent.DerivedContent
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader

/** What the derived content of one workbook refers to. A reference names a programming exercise of the same workbook:
  * its answer ([[ProgramSource.AnswerOf]]) or its recreate-shape target ([[DrawingSource.TargetOf]]). The own answer
  * ([[ProgramSource.OwnAnswer]]) exists only in a programming exercise's previews. [[problems]] lists every reference
  * that does not hold and every view that cannot show its sources; a workbook with any fails to load.
  */
final case class ContentReferences(elements: Seq[WorkbookElement]) {

  private lazy val exercises: Map[String, ProgrammingExercise] =
    elements.collect { case exercise: ProgrammingExercise => exercise.elementId -> exercise }.toMap

  /** The programming exercise `elementId`, whose answer [[ProgramSource.AnswerOf]] shows. */
  def exercise(elementId: String): Option[ProgrammingExercise] = exercises.get(elementId)

  /** The grader whose target and policy [[DrawingSource.TargetOf]] `elementId` shows. */
  def target(elementId: String): Option[RecreateShapeGrader] = exercise(elementId).flatMap(_.shapeGrader)

  /** Why the content of `elements` cannot be shown, each naming the element that shows it. */
  lazy val problems: Seq[String] = elements.flatMap { element =>
    val ownAnswer = element.isInstanceOf[ProgrammingExercise]
    element.shownContents.flatMap(WorkbookContent.flattened).collect { case derived: DerivedContent => derived }
      .flatMap(derived => viewProblems(derived, ownAnswer)).distinct.map(problem => s"${element.elementId}: $problem")
  }

  private def viewProblems(derived: DerivedContent, ownAnswer: Boolean): Seq[String] =
    derived.view.problems ++ derived.view.programs.flatMap {
      case ProgramSource.OwnAnswer if !ownAnswer => Seq("only a programming exercise's previews show its own answer")
      case ProgramSource.AnswerOf(id) if exercise(id).isEmpty => Seq(s"no programming exercise $id")
      case _ => Nil
    } ++ derived.view.drawings.flatMap {
      case DrawingSource.TargetOf(id) if target(id).isEmpty => Seq(s"no programming exercise $id with a target shape")
      case _ => Nil
    }
}
