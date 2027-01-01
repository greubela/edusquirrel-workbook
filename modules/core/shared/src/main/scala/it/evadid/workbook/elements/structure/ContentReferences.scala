package it.evadid.workbook.elements.structure

import it.evadid.workbook.elements.{DrawingSource, ProgramSource, WorkbookContent}
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.interactions.predictRun.PredictRunInteraction
import it.evadid.workbook.interactions.programming.ProgrammingExercise
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.RecreateShapeGrader

/** What the content of one workbook refers to. A predicted run names the interaction that is its prediction
  * ([[PredictRunInteraction]]), one of the same workbook. A reference of derived content names a programming exercise of the same workbook:
  * its answer ([[ProgramSource.AnswerOf]]), its recreate-shape target ([[DrawingSource.TargetOf]]) or one of its robot
  * worlds ([[it.evadid.workbook.elements.WorldSource]]). The own answer
  * ([[ProgramSource.OwnAnswer]]) exists only in a programming exercise's previews. [[problems]] lists every reference
  * that does not hold and every view that cannot show its sources; a workbook with any fails to load.
  */
final case class ContentReferences(elements: Seq[WorkbookElement]) {

  private lazy val exercises: Map[ElementId, ProgrammingExercise] =
    elements.collect { case exercise: ProgrammingExercise => exercise.elementId -> exercise }.toMap

  private lazy val interactions: Map[ElementId, WorkbookInteractionElement[? <: InteractionFormat]] =
    elements.collect { case interaction: WorkbookInteractionElement[?] => interaction.elementId -> interaction }.toMap

  private lazy val runs: Seq[PredictRunInteraction] = elements.collect { case run: PredictRunInteraction => run }

  /** The interaction `elementId`, whose answer is a prediction. */
  def interaction(elementId: ElementId): Option[WorkbookInteractionElement[? <: InteractionFormat]] = interactions.get(elementId)

  /** The runs the interaction `elementId` is the prediction of: once one was run, it can no longer be changed. */
  def runsPredictedBy(elementId: ElementId): Seq[PredictRunInteraction] = runs.filter(_.prediction == elementId)

  /** The programming exercise `elementId`, whose answer [[ProgramSource.AnswerOf]] shows. */
  def exercise(elementId: ElementId): Option[ProgrammingExercise] = exercises.get(elementId)

  /** The grader whose target, policy and entry [[DrawingSource.TargetOf]] `elementId` and `testId` show. */
  def target(elementId: ElementId, testId: String): Option[RecreateShapeGrader] = exercise(elementId).flatMap(_.shapeGrader(testId))

  /** Why the content of `elements` cannot be shown, each naming the element that shows it. */
  lazy val problems: Seq[String] = elements.flatMap { element =>
    val ownAnswer = element.isInstanceOf[ProgrammingExercise]
    element.shownContents.flatMap(WorkbookContent.flattened).collect { case derived: DerivedContent => derived }
      .flatMap(derived => viewProblems(derived, ownAnswer)).distinct.map(problem => s"${element.elementId}: $problem")
  } ++ runs.filter(run => interaction(run.prediction).isEmpty).map(run => s"${run.elementId}: no interaction ${run.prediction} as its prediction")

  private def viewProblems(derived: DerivedContent, ownAnswer: Boolean): Seq[String] =
    derived.view.problems ++ derived.view.programs.flatMap {
      case ProgramSource.OwnAnswer if !ownAnswer => Seq("only a programming exercise's previews show its own answer")
      case ProgramSource.AnswerOf(id) if exercise(id).isEmpty => Seq(s"no programming exercise $id")
      case _ => Nil
    } ++ derived.view.drawings.flatMap {
      case DrawingSource.TargetOf(id, testId) if target(id, testId).isEmpty => Seq(s"no programming exercise $id with the target shape $testId")
      case _ => Nil
    } ++ derived.view.worldTests.collect {
      case (id, testId) if exercise(id).flatMap(_.worldGrader(testId)).isEmpty => s"no programming exercise $id with the robot world $testId"
    }
}
