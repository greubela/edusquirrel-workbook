package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.basic.{ButtonState, HtmlButtonElement, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.*
import it.evadid.workbook.abstractions.{InteractionFormat, ScaffolderReference, WorkbookLabel}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.reports.ScaffoldingReport

/** The row of an interaction's hints, from every scaffolder alike: the hint chosen (at first the latest) | the hints
  * received, per scaffolder, to choose from | a request per scaffolder. Hints belong to the task, so they stay when the
  * answer changes; one given on an earlier answer says so. The rail's badge counts the hints received.
  */
private[interactionInfo] object HintRow {
  private[interactionInfo] type Sources = Seq[(ScaffolderReference, ScaffoldingReport)]

  /** A hint received: its scaffolder, its place among that scaffolder's hints and the hint. */
  private[interactionInfo] final case class Received(source: ScaffolderReference, index: Int, kind: ScaffoldingReport.Kind, hint: ScaffoldingReport.Given)

  private[interactionInfo] def received(sources: Sources): Seq[Received] =
    sources.flatMap((source, report) => report.hints.zipWithIndex.map((hint, index) => Received(source, index, report.kind, hint)))

  def apply[F <: InteractionFormat](view: InteractionFeedbackView[F]): InteractionRow = {
    val count = view.scaffoldings.map(received(_).size).distinct
    InteractionRow("hint", InteractionRow.Entry(view.scaffoldings.map(icon).distinct, WorkbookLabel.InteractionRow("Hint"), statusText(view),
      count.map(n => Option.when(n > 0)(InteractionRow.Badge.Count(n)))), () => columns(view))
  }

  /** Pending while any scaffolder works, else ready once a hint arrived, else failed where a request failed. */
  private def icon(sources: Sources): UiIcon = {
    val statuses = sources.map(_._2.status)
    if statuses.contains(ScaffoldingReport.Status.Pending) then UiIcon.ScaffoldingPending
    else if sources.exists(_._2.hints.nonEmpty) then UiIcon.ScaffoldingReady
    else if statuses.contains(ScaffoldingReport.Status.Error) then UiIcon.ScaffoldingError
    else UiIcon.ScaffoldingNone
  }

  /** Where no hint is there to show: the state of the requests. */
  private[interactionInfo] def statusText[F <: InteractionFormat](view: InteractionFeedbackView[F]): Signal[String] =
    view.scaffoldings.map { sources =>
      val statuses = sources.map(_._2.status)
      if statuses.contains(ScaffoldingReport.Status.Pending) then ScaffoldingReport.Status.Pending.message
      else if received(sources).nonEmpty then WorkbookLabel.InteractionRow("HintsReceived")
      else if statuses.contains(ScaffoldingReport.Status.Error) then ScaffoldingReport.Status.Error.message
      else WorkbookLabel.InteractionRow("NoHint")
    }.distinct.flatMapSwitch(view.label)

  private def columns[F <: InteractionFormat](view: InteractionFeedbackView[F]): InteractionRow.Columns = {
    // The hint chosen, by scaffolder and place; none chooses the latest. A new request shows its answer.
    val chosen = Var(Option.empty[(ScaffolderReference, Int)])
    val all = view.scaffoldings.map(received)
    val shown = all.combineWith(chosen.signal).map((hints, choice) =>
      choice.flatMap(at => hints.find(hint => (hint.source, hint.index) == at)).orElse(hints.maxByOption(_.hint.at))).distinct
    InteractionRow.Columns(
      child <-- shown.map(_.isEmpty).distinct.map {
        case true => span(cls := "interaction-drawer__note", role := "status", child.text <-- statusText(view))
        case false => hintText(view, shown)
      },
      div(cls := "interaction-drawer__list", children <-- view.scaffoldings.map(_.map(_._1)).distinct.map(_.map(source =>
        sourceLine(view, source, view.scaffoldings.map(_.find(_._1 == source).map(_._2)), shown, chosen)))),
      children <-- view.scaffoldings.map(_.map(_._1)).distinct.map(_.map(source =>
        request(view, source, view.scaffoldings.map(_.find(_._1 == source).map(_._2)), () => chosen.set(None)))))
  }

  /** The title of a hint: its card's number, "AI hint" with the AI badge, or its number among the scaffolder's hints. */
  private[interactionInfo] def hintTitle[F <: InteractionFormat](view: InteractionFeedbackView[F], hint: Received): Element = hint.kind match {
    case ScaffoldingReport.Kind.Steps(_) =>
      span(child.text <-- view.label(WorkbookLabel.InteractionRow("CardTitle")).map(_.filledIn(Seq((hint.index + 1).toString))))
    case ScaffoldingReport.Kind.Ai => span(child.text <-- view.label(WorkbookLabel.InteractionRow("AiTitle")),
      span(cls := "ai-badge", child.text <-- view.label(WorkbookLabel.FeedbackPanel("AiBadge"))))
    case ScaffoldingReport.Kind.Single =>
      span(child.text <-- view.label(WorkbookLabel.InteractionRow("HintTitle")).map(_.filledIn(Seq((hint.index + 1).toString))))
  }

  private def hintText[F <: InteractionFormat](view: InteractionFeedbackView[F], shown: Signal[Option[Received]]): Element =
    div(cls := "interaction-drawer__hint", aria.live := "polite",
      child.maybe <-- shown.map(_.map(hint => p(cls := "interaction-drawer__hint-title", hintTitle(view, hint),
        Option.when(!hint.hint.onCurrentAnswer)(span(cls := "interaction-drawer__note", child.text <-- view.label(WorkbookLabel.InteractionRow("EarlierAnswer"))))))),
      child.maybe <-- shown.map(_.map(hint => content(view, hint.hint))))

  /** A hint's text as the workbook shows content ([[InteractionFeedbackView.show]]): formatted text, code or an image,
    * as its card in the language file has it.
    */
  private[interactionInfo] def content[F <: InteractionFormat](view: InteractionFeedbackView[F], hint: ScaffoldingReport.Given): HtmlElement =
    div(cls := "feedback-hint-text", view.show(WorkbookContent.LanguageMapBasedContent(hint.text)))

  /** A scaffolder's hints in short (e.g. "Hint cards 2/3"), choosing its latest; while it is chosen and has several,
    * with steps to its other hints.
    */
  private def sourceLine[F <: InteractionFormat](view: InteractionFeedbackView[F], source: ScaffolderReference,
      report: Signal[Option[ScaffoldingReport]], shown: Signal[Option[Received]], chosen: Var[Option[(ScaffolderReference, Int)]]): Element = {
    val count = report.map(_.fold(0)(_.hints.size)).distinct
    val current = shown.map(_.filter(_.source == source).map(_.index)).distinct
    val name = report.map(_.map(current => (current.kind, current.hints.size))).distinct.flatMapSwitch {
      case Some((ScaffoldingReport.Kind.Steps(total), count)) => view.label(WorkbookLabel.InteractionRow("Cards")).map(_.filledIn(Seq(count.toString, total.toString)))
      case Some((ScaffoldingReport.Kind.Ai, count)) => view.label(WorkbookLabel.InteractionRow("AiHints")).map(_.filledIn(Seq(count.toString)))
      case Some((ScaffoldingReport.Kind.Single, count)) => view.label(WorkbookLabel.InteractionRow("Hints")).map(_.filledIn(Seq(count.toString)))
      case None => Val("")
    }

    def step(icon: UiIcon, name: LanguageMapContentId, to: (Int, Int) => Option[Int]) = {
      val target = current.combineWith(count).map((at, count) => at.flatMap(to(_, count)))
      button(typ := "button", cls := "interaction-drawer__icon-button", icon.element,
        title <-- view.label(name), aria.label <-- view.label(name),
        disabled <-- target.map(_.isEmpty),
        display <-- current.combineWith(count).map((at, count) => if at.isEmpty || count < 2 then "none" else ""),
        onClick.compose(_.sample(target)) --> (_.foreach(index => chosen.set(Some(source -> index)))))
    }

    div(cls := "interaction-drawer__source",
      step(UiIcon.HistoryBack, WorkbookLabel.InteractionRow("PreviousHint"), (at, _) => Option.when(at > 0)(at - 1)),
      button(typ := "button", cls := "interaction-drawer__link", cls("interaction-drawer__link--current") <-- current.map(_.nonEmpty),
        disabled <-- count.map(_ == 0), child.text <-- name,
        onClick.compose(_.sample(count)) --> (count => chosen.set(Some(source -> (count - 1))))),
      step(UiIcon.HistoryForward, WorkbookLabel.InteractionRow("NextHint"), (at, count) => Option.when(at + 1 < count)(at + 1)))
  }

  /** The request of `source`: the first or next card, asking the AI, or a hint; greyed once all cards are shown, and
    * busy while the hint is made. `onRequest` shows the answer once it arrives. A scaffolder that answers questions
    * opens the task's chat instead ([[TaskChatDialog]]); closing it shows its latest reply.
    */
  private[interactionInfo] def request[F <: InteractionFormat](view: InteractionFeedbackView[F], source: ScaffolderReference,
      report: Signal[Option[ScaffoldingReport]], onRequest: () => Unit): Element = {
    val name = report.map(_.map(current => current.kind match {
      case ScaffoldingReport.Kind.Steps(_) =>
        if current.hints.isEmpty then WorkbookLabel.InteractionRow("FirstCard") else WorkbookLabel.InteractionRow("NextCard")
      case ScaffoldingReport.Kind.Ai => WorkbookLabel.InteractionRow("AskAi")
      case ScaffoldingReport.Kind.Single => WorkbookLabel.InteractionRow("RequestHint")
    }).getOrElse(WorkbookLabel.InteractionRow("RequestHint"))).distinct.flatMapSwitch(view.label)
    val state = report.map(current => ButtonState(Some(UiIcon.FeedbackHint), enabled = current.forall(_.more),
      loading = current.exists(_.status == ScaffoldingReport.Status.Pending)))
    if view.chats(source) then {
      // A scaffolder that answers questions is asked in the task's chat.
      val open = Var(false)
      span(cls := "interaction-drawer__chat",
        // The chat stays open to questions while a reply is pending: they wait in the chat for their turn.
        HtmlButtonElement(Val(ButtonState(Some(UiIcon.FeedbackHint))), createFeedbackIcon, Some(() => createFeedbackIcon(UiIcon.FeedbackPending)), _ => open.set(true),
          cls := "feedback-action", title <-- name, aria.hasPopup := true, span(cls := "feedback-button-label", child.text <-- name)).getDomElement(),
        child.maybe <-- open.signal.distinct.map(Option.when(_)(TaskChatDialog(view, source, () => {
          onRequest()
          open.set(false)
        }))))
    }
    else HtmlButtonElement(state, createFeedbackIcon, Some(() => createFeedbackIcon(UiIcon.FeedbackPending)), _ => {
      onRequest()
      view.requestScaffolding(source)
    }, cls := "feedback-action", title <-- name, span(cls := "feedback-button-label", child.text <-- name)).getDomElement()
  }
}
