package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.state.{Freshness, LatestResult}
import it.evadid.workbook.abstractions.WorkbookLabel

/** How a view shows the freshness of the [[it.evadid.core.datastructures.state.LatestResult]] it shows, the same in every
  * view: a result of an earlier state is dimmed ([[dimmed]]) and a status line above it ([[line]]) says why it is not
  * current, why there is none yet, or that the current one is being computed; it keeps its place while hidden, so the
  * result does not jump.
  */
object LatestResultStatus {
  /** The status line's texts: while the current result is computed, before an outdated result's reason (`_`), before
    * the reason there is no result yet (`_`), and core's texts in words, which the reason is.
    */
  final case class Labels(pending: Signal[String], outdated: Signal[String], none: Signal[String], messages: Signal[MessageText => String])

  object Labels {
    def fromContent(text: LanguageMapContentId => Signal[String], messages: Signal[MessageText => String]): Labels =
      Labels(text(WorkbookLabel.ContentDisplay("ResultPending")), text(WorkbookLabel.ContentDisplay("ResultOutdated")),
        text(WorkbookLabel.ContentDisplay("ResultNone")), messages)
  }

  // `Option`: a console has a latest run only beside its own annotation (FeedbackControl.latestAnnotation), and some
  // consoles (the debugger's) have none; analyses and preview runs always have one and pass it as `Some`.

  /** Dims the element showing `latest`'s value while it is outdated. */
  def dimmed(latest: Signal[Option[LatestResult[?, ?]]]): Modifier[HtmlElement] =
    cls("latest-result--outdated") <-- latest.map(_.exists(_.freshness.isInstanceOf[Freshness.Outdated])).distinct

  /** The status line of `latest`: hidden for a current result or none, else "Updating …", "Outdated: `reason`" or, with
    * no value yet, "No result yet: `reason`" in the words of `labels`.
    */
  def line(latest: Signal[Option[LatestResult[?, ?]]], labels: Labels): Element = {
    val status = latest.map(_.map(shown => shown.freshness -> shown.value.nonEmpty)).distinct
    p(cls := "latest-result__status", role := "status", aria.live := "polite",
      cls("latest-result__status--hidden") <-- status.map(_.forall(_._1 == Freshness.Current)).distinct,
      child.text <-- status.flatMapSwitch {
        case Some((Freshness.Pending, _)) => labels.pending
        case Some((Freshness.Outdated(reason), shown)) => (if shown then labels.outdated else labels.none)
          .combineWith(labels.messages).map((template, message) => template.filledIn(Seq(message(reason))))
        case _ => Val("")
      })
  }
}
