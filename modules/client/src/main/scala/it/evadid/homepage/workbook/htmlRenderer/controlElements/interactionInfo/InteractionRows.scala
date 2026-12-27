package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement}

/** The rows of an interaction's rail, in their one order: the checks ([[TestRow]], with graders), the hints
  * ([[HintRow]], with scaffolders), the rows its renderer adds (`extra`), where the answer is kept ([[SyncRow]]) and
  * its earlier answers ([[HistoryRow]]).
  */
object InteractionRows {
  def of[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], reporter: GradingReporter,
      extra: Seq[InteractionRow]): Seq[InteractionRow] = {
    val view = new InteractionFeedbackView(interaction, reporter, fullInfo, LaminarRenderHelper(fullInfo))
    Option.when(reporter.isGradingSupported)(TestRow(view)).toSeq ++ Option.when(reporter.isScaffoldingSupported)(HintRow(view)) ++
      extra ++ Seq(SyncRow(fullInfo, interaction), HistoryRow(fullInfo, interaction))
  }
}
