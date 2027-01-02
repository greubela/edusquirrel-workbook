package it.evadid.workbook.elements.structure

import it.evadid.workbook.elements.{DrawingSource, ProgramSource, WorkbookContent, WorldSource}
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader

/** What the derived content of one workbook refers to. A reference names a programming exercise of the same workbook:
  * its answer ([[ProgramSource.AnswerOf]]), its recreate-shape target ([[DrawingSource.TargetOf]]), one of its robot
  * worlds ([[it.evadid.workbook.elements.WorldSource]]) or the test a comparison compares with
  * ([[it.evadid.workbook.elements.ContentView.Comparison]]). The own answer
  * ([[ProgramSource.OwnAnswer]]) exists only in a programming exercise's previews. [[problems]] lists every reference
  * that does not hold and every view that cannot show its sources; a workbook with any fails to load.
  */
final case class ContentReferences(elements: Seq[WorkbookElement]) {

  private lazy val exercises: Map[ElementId, ProgrammingExercise] =
    elements.collect { case exercise: ProgrammingExercise => exercise.elementId -> exercise }.toMap

  /** The programming exercise `elementId`, whose answer [[ProgramSource.AnswerOf]] shows. */
  def exercise(elementId: ElementId): Option[ProgrammingExercise] = exercises.get(elementId)

  /** The grader whose target, policy and entry [[DrawingSource.TargetOf]] `elementId` and `testId` show. */
  def target(elementId: ElementId, testId: String): Option[RecreateShapeGrader] = exercise(elementId).flatMap(_.shapeGrader(testId))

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
      case DrawingSource.TargetOf(id, testId) if target(id, testId).isEmpty => Seq(s"no programming exercise $id with the target shape $testId")
      case _ => Nil
    } ++ derived.view.comparedTargets.flatMap { (id, testId) =>
      Option.when(exercise(id).flatMap(_.targetGrader(testId)).isEmpty)(s"no programming exercise $id with the target test $testId")
    } ++ derived.view.worlds.flatMap {
      case WorldSource.Fixed(_) => None
      case WorldSource.StartOf(id, testId) => missingWorld(id, testId)
      case WorldSource.TargetOf(id, testId) => missingWorld(id, testId)
      case WorldSource.RunStart(id) => Option.when(exercise(id).flatMap(_.startWorld).isEmpty)(s"no programming exercise $id whose runs start in a robot world")
    }

  private def missingWorld(id: ElementId, testId: String): Option[String] =
    Option.when(exercise(id).flatMap(_.worldGrader(testId)).isEmpty)(s"no programming exercise $id with the robot world $testId")
}
