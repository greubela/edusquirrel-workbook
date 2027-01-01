package it.evadid.workbook.reports

import it.evadid.workbook.elements.structure.{LevelVariants, WorkbookLevel}
import it.evadid.workbook.abstractions.grading.WorkbookInteractionGrader
import it.evadid.workbook.abstractions.scaffolding.WorkbookInteractionScaffolder
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.interactions.programming.ProgrammingExerciseStage

import scala.util.Try

/** A part of a workbook that is graded on its own: `interaction` judged by `graders` and helped by `scaffolders`, shown
  * by `element`. Every interaction is one, with all its graders and scaffolders; a [[ProgrammingExerciseStage]] is one
  * of its shared exercise with the stage's. A task's progress, the section menu and the rail report on parts, so that several stages of one
  * exercise count as several tasks of one answer.
  */
final case class GradedPart[F <: InteractionFormat](element: WorkbookElement, interaction: WorkbookInteractionElement[F],
    graders: Seq[WorkbookInteractionGrader[InteractionFormat.State[F], InteractionFormat.Grading[F]]],
    scaffolders: Seq[WorkbookInteractionScaffolder[InteractionFormat.State[F], InteractionFormat.Grading[F], InteractionFormat.Scaffolding[F]]]) {
  /** The report of `history` on this part's graders and scaffolders. */
  def report(history: Try[InteractionHistory[F]]): InteractionReport[F] = InteractionReport.of(this, history)
}

object GradedPart {
  /** `interaction` with all its graders and scaffolders. */
  def whole[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): GradedPart[F] =
    GradedPart(interaction, interaction, interaction.gradingElements, interaction.scaffoldingElements)

  /** The graded parts of `element` in reading order, of a task per level only those of `level`'s variant. */
  def in(element: WorkbookElement, level: WorkbookLevel): Seq[GradedPart[? <: InteractionFormat]] = element match {
    case stage: ProgrammingExerciseStage => Seq(stage.part)
    case interaction: WorkbookInteractionElement[?] => interaction.allInteractionsInThisInstance.map(whole(_))
    case variants: LevelVariants => in(variants.variant(level), level)
    case other => other.childrenOfThisElement.flatMap(in(_, level))
  }
}
