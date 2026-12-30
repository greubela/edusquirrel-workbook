package it.evadid.workbook.review

import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookElement, WorkbookInteractionElement}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookLevel}
import it.evadid.workbook.reports.{GradedPart, InteractionProgress, InteractionReport, SubmittedInteraction}
import it.evadid.workbook.session.share.WorkbookShare
import it.evadid.workbook.session.share.WorkbookShareCommands.ClassAnswers
import it.evadid.workbook.sync.model.InteractionHistoryJson

/** A learner's latest answers of `workbook` as shared with their teacher ([[WorkbookShare]]), by interaction key. Each
  * history is read as a submitted one ([[SubmittedInteraction]]), so a teacher's class overview judges answers and
  * progress by the same rules as the learner's own workbook.
  */
final case class SharedAnswers(share: WorkbookShare, workbook: Workbook, stored: Map[String, InteractionHistoryJson]) {

  def submitted[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): SubmittedInteraction[F] =
    SubmittedInteraction(interaction, stored.get(interaction.keyForSerialization))

  /** The learner's answer to `interaction` as reviewers read it. */
  def review[F <: InteractionFormat](interaction: WorkbookInteractionElement[F]): InteractionReview[F] = InteractionReview(submitted(interaction))

  /** The report of `part`'s graders on the learner's history. */
  def report[F <: InteractionFormat](part: GradedPart[F]): InteractionReport[F] = part.report(submitted(part.interaction).history)

  /** `task`'s progress at `level`, as the section menu's points show it ([[InteractionProgress.of]]). */
  def progress(task: WorkbookElement, level: WorkbookLevel): InteractionProgress =
    InteractionProgress.of(task, level, GradedPart.in(task, level).map(report(_).progress))
}

object SharedAnswers {
  /** The keys of every interaction of `workbook`, which a class overview asks for. */
  def keys(workbook: Workbook): Set[String] = workbook.allInteractionsInThisInstance.map(_.keyForSerialization).toSet

  /** Each learner of `answers`, in their order, with their answers of `workbook`. */
  def of(workbook: Workbook, answers: ClassAnswers): Seq[SharedAnswers] = answers.shares.map(share =>
    SharedAnswers(share, workbook, answers.latest.historyOnlyLatest.collect {
      case (context, history) if context.userId == share.student.id => context.keyForSerialisation -> history
    }))
}
