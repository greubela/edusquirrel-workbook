package it.evadid.homepage.control.info.interaction

import com.raquo.laminar.api.L.*
import it.evadid.workbook.control.InteractionController
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, WorkbookInteractionElement}
import it.evadid.workbook.interactions.programming.ProgrammingExerciseStage
import it.evadid.workbook.reports.GradedPart
import it.evadid.workbook.session.AllWorkbookInfo

/** One set of shared reporters per interaction of the loaded workbook; only replacing that workbook instance
  * replaces them. Icons, sidebars, inline panels and editors read the same reporter instances. Each check the user asks
  * for tells `checkRequested`.
  */
final class InteractionReporterRegistry(workbook: Signal[Option[AllWorkbookInfo]], interactions: InteractionController,
    checkRequested: () => Unit, owner: Owner) {

  /** The shared reporters of the loaded workbook: per interaction, and per programming exercise stage (by its id) the
    * grading reporter of its graded part.
    */
  private val loaded: StrictSignal[InteractionReporterRegistry.Loaded] =
    workbook.map(_.map(_.loadedWorkbook))
      .distinctByFn((previous, next) => previous.zip(next).exists((a, b) => a eq b) || (previous.isEmpty && next.isEmpty))
      .map(loadedWorkbook => InteractionReporterRegistry.Loaded(
        loadedWorkbook.toSeq.flatMap(_.allContainedInteractionsById.values).map { interaction =>
          interaction -> new InteractionReporters(interaction, interactions, checkRequested)
        }.toMap,
        loadedWorkbook.toSeq.flatMap(_.partsOfAllLevels).collect { case (_, GradedPart(stage: ProgrammingExerciseStage, _, _)) =>
          stage.elementId -> (stage, GradingReporter(stage.part, interactions, checkRequested))
        }.toMap)).observe(using owner)

  val all: StrictSignal[Map[WorkbookInteractionElement[? <: InteractionFormat], InteractionReporters[? <: InteractionFormat]]] =
    loaded.map(_.interactions).observe(using owner)

  def reportersFor(interaction: WorkbookInteractionElement[? <: InteractionFormat]): InteractionReporters[? <: InteractionFormat] =
    loaded.now().interactions.get(interaction).filter(entry => entry.interaction eq interaction).getOrElse(
      throw new IllegalArgumentException(s"Interaction ${interaction.elementId} does not belong to the loaded workbook"))

  /** The grading reporter of `part`: its interaction's, or its stage's. */
  def gradingFor(part: GradedPart[? <: InteractionFormat]): GradingReporter = part.element match {
    case stage: ProgrammingExerciseStage => loaded.now().stages.get(stage.elementId).filter(_._1 eq stage).map(_._2).getOrElse(
      throw new IllegalArgumentException(s"Stage ${stage.elementId} does not belong to the loaded workbook"))
    case _ => reportersFor(part.interaction).grading
  }
}

object InteractionReporterRegistry {
  private final case class Loaded(
      interactions: Map[WorkbookInteractionElement[? <: InteractionFormat], InteractionReporters[? <: InteractionFormat]],
      stages: Map[ElementId, (ProgrammingExerciseStage, GradingReporter)])
}
