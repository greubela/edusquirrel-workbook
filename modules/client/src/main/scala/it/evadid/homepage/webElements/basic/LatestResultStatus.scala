package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.state.Freshness
import it.evadid.workbook.abstractions.WorkbookLabel

/** How a view shows the freshness of the [[it.evadid.core.datastructures.state.LatestResult]] it shows, the same in every
  * view: a result of an earlier state is dimmed ([[dimmed]]) and a status line above it ([[line]]) says why it is not
  * current, or that the current one is being computed; it keeps its place while hidden, so the result does not jump.
  */
object LatestResultStatus {
  /** The status line's texts: while the current result is computed, before an outdated result's reason (`_`), and
    * core's texts in words, which the reason is.
    */
  final case class Labels(pending: Signal[String], outdated: Signal[String], messages: Signal[MessageText => String])

  object Labels {
    def fromContent(text: LanguageMapContentId => Signal[String], messages: Signal[MessageText => String]): Labels =
      Labels(text(WorkbookLabel.ContentDisplay("ResultPending")), text(WorkbookLabel.ContentDisplay("ResultOutdated")), messages)
  }

  /** Dims the element showing the result while `freshness` is outdated. */
  def dimmed(freshness: Signal[Option[Freshness]]): Modifier[HtmlElement] =
    cls("latest-result--outdated") <-- freshness.map(_.exists(_.isInstanceOf[Freshness.Outdated])).distinct

  /** The status line: hidden for a current result or none, else "Updating …" or "Outdated: `reason`" in the words of
    * `labels`.
    */
  def line(freshness: Signal[Option[Freshness]], labels: Labels): Element =
    p(cls := "latest-result__status", role := "status", aria.live := "polite",
      cls("latest-result__status--hidden") <-- freshness.map(_.forall(_ == Freshness.Current)).distinct,
      child.text <-- freshness.distinct.flatMapSwitch {
        case Some(Freshness.Pending) => labels.pending
        case Some(Freshness.Outdated(reason)) => labels.outdated.combineWith(labels.messages).map((outdated, message) =>
          outdated.filledIn(Seq(message(reason))))
        case _ => Val("")
      })
}
