package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.homepage.webElements.basic.{HtmlTabElement, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.Tone

/** A row of an interaction ([[InteractionRow]]) as a tab beside its editor: the row's name and badge, `icon`, a dot in
  * `tone` while the row has one (the Test tab's overall result), and `content`, the row at full height.
  */
private[interactionInfo] final class InteractionSideTab(fullInfo: FullInfo, row: InteractionRow, override val icon: UiIcon,
    tone: Signal[Option[Tone]], content: () => Element) extends HtmlTabElement[Any] {
  override val tabKey: String = row.key

  override def caption(context: Any): Signal[String] = fullInfo.signals.textSignal(row.entry.label)

  override def mark: Modifier[HtmlElement] = InteractionSideTab.mark(row, tone)

  override def content(context: Any): HtmlAppElement = HtmlAppElement(content())
}

private[interactionInfo] object InteractionSideTab {
  /** What a tab shows of `row` beside its caption: a dot in `tone` while there is one, and the row's badge. */
  def mark(row: InteractionRow, tone: Signal[Option[Tone]]): Modifier[HtmlElement] = Seq(
    child.maybe <-- tone.distinct.map(_.map(current => span(cls := s"feedback-bar-result__dot feedback-status--${current.css}", aria.hidden := true))),
    child.maybe <-- row.entry.badge.distinct.map(_.map(count => span(cls := "interaction-rail__badge", aria.hidden := true, count))))
}
