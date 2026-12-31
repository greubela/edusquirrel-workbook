package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.UiIcon
import it.evadid.homepage.webElements.editor.AnswerHistory
import it.evadid.workbook.abstractions.{InteractionFormat, WorkbookInteractionElement, WorkbookLabel}

/** The row of an interaction's earlier answers: copy and paste ([[AnswerClipboard]]) | the steps through the written answers
  * ([[AnswerHistory.stepper]]), which restore an answer at once | (empty). Its rail entry reads no history, so a
  * closed row costs nothing.
  */
private[interactionInfo] object HistoryRow {
  def apply[F <: InteractionFormat](fullInfo: FullInfo, interaction: WorkbookInteractionElement[F]): InteractionRow = {
    def text(id: LanguageMapContentId) = fullInfo.signals.textSignal(id)
    InteractionRow("history", InteractionRow.Entry(Val(UiIcon.History), WorkbookLabel.InteractionRow("History"), text(WorkbookLabel.InteractionRow("HistoryTooltip"))), () =>
      InteractionRow.Columns(div(cls := "interaction-drawer__links", AnswerClipboard(fullInfo, interaction)),
        AnswerHistory.of(fullInfo.interactions, interaction).stepper(AnswerHistory.Labels.fromContent(text),
          text(WorkbookLabel.InteractionRow("Position")), text(WorkbookLabel.InteractionRow("PositionAt")), text(WorkbookLabel.InteractionRow("Draft"))),
        emptyMod))
  }
}
