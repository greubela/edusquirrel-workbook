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
  * its earlier answers ([[HistoryRow]], where the learner may return to them). An `embedded` interaction, shown in the
  * line without a rail of its own, adds its hints and is kept with the line's answer.
  */
object InteractionRows {
  def of[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], reporter: GradingReporter,
                                    extra: Seq[InteractionRow], embedded: Option[WorkbookInteractionElement[? <: InteractionFormat]] = None): Seq[InteractionRow] = {
    val view = new InteractionFeedbackView(interaction, reporter, fullInfo, LaminarRenderHelper(fullInfo))
    Option.when(reporter.isGradingSupported)(TestRow(view)).toSeq ++ hints(fullInfo, interaction, reporter) ++
      embedded.flatMap(hints(fullInfo, _)) ++ extra ++ Seq(SyncRow(fullInfo, interaction +: embedded.toSeq)) ++ Option.when(interaction.offersEarlierAnswers)(HistoryRow(fullInfo, interaction))
  }

  private def hints(fullInfo: FullInfo, embedded: WorkbookInteractionElement[? <: InteractionFormat]): Option[InteractionRow] =
    hints(fullInfo, embedded, fullInfo.reporters.reportersFor(embedded).grading)

  private def hints[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], reporter: GradingReporter): Option[InteractionRow] =
    Option.when(reporter.isScaffoldingSupported)(HintRow(new InteractionFeedbackView(interaction, reporter, fullInfo, LaminarRenderHelper(fullInfo))))

  /** The checks beside an editor: `panel`, the [[TestRow]] at full height ([[TestPanel]]); `mark`, the overall result
    * once checked, for the tab that holds them; and `tab`, both as a tab of their own.
    */
  final case class SideChecks(panel: () => Element, mark: Modifier[HtmlElement], tab: HtmlTabElement[Any])

  /** What an editor of the interaction shows beside it, at full height: the checks (with graders) and the hints tab
    * ([[HintPanel]], with scaffolders).
    */
  final case class SideRows(checks: Option[SideChecks], hints: Option[HtmlTabElement[Any]])

  /** The rows an editor of `interaction` shows beside it. `render` draws what the tests show of the answer
    * ([[it.evadid.workbook.abstractions.WorkbookInteractionElement.testViews]]).
    */
  def side[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F], reporter: GradingReporter,
      render: DerivedContent => Element): SideRows = {
    val view = new InteractionFeedbackView(interaction, reporter, fullInfo, LaminarRenderHelper(fullInfo))
    val result = view.grading.map(summary => Option.unless(summary.status == GradingSummary.Status.NotRequested)(summary.tone))
    val tests = TestRow(view)
    val panel = () => TestPanel(view, render)
    SideRows(
      Option.when(reporter.isGradingSupported)(SideChecks(panel, InteractionSideTab.mark(fullInfo, tests, result),
        InteractionSideTab(fullInfo, tests, UiIcon.FeedbackGrading, result, panel))),
      Option.when(reporter.isScaffoldingSupported)(InteractionSideTab(fullInfo, HintRow(view), UiIcon.FeedbackHint, Val(None),
        () => HintPanel(view))))
  }
}
