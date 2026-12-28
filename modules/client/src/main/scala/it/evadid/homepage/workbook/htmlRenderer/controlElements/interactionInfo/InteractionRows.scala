package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import it.evadid.homepage.control.info.interaction.GradingReporter
import it.evadid.homepage.control.model.FullInfo
import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.{HtmlTabElement, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.*
import it.evadid.workbook.elements.WorkbookContent.DerivedContent
import it.evadid.workbook.reports.GradingSummary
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

  /** The rows an editor of the interaction shows beside it as tabs, at full height: the checks ([[TestPanel]], whose tab
    * shows the overall result once checked) and the hints ([[HintPanel]]). `render` draws what the tests show of the
    * answer ([[it.evadid.workbook.abstractions.WorkbookInteractionElement.testViews]]).
    */
  def sideTabs[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], reporter: GradingReporter,
      render: DerivedContent => Element): Seq[HtmlTabElement[Any]] = {
    val view = new InteractionFeedbackView(interaction, reporter, fullInfo, LaminarRenderHelper(fullInfo))
    val result = view.grading.map(summary => Option.unless(summary.status == GradingSummary.Status.NotRequested)(summary.tone))
    Option.when(reporter.isGradingSupported)(InteractionSideTab(fullInfo, TestRow(view), UiIcon.FeedbackGrading, result,
      () => TestPanel(view, render))).toSeq ++
      Option.when(reporter.isScaffoldingSupported)(InteractionSideTab(fullInfo, HintRow(view), UiIcon.FeedbackHint, Val(None),
        () => HintPanel(view)))
  }
}
