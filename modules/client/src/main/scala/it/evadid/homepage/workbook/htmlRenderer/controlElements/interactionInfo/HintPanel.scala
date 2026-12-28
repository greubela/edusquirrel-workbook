package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.Stepper
import it.evadid.workbook.abstractions.{InteractionFormat, ScaffolderReference, WorkbookLabel}
import it.evadid.workbook.reports.ScaffoldingReport

/** The Tipp tab beside an editor ([[InteractionRows.sideTabs]]): the [[HintRow]] at full height. One scaffolder at a
  * time (first the one of the latest hint), stepped through with a [[Stepper]] where there are several: every hint it gave, oldest first, each in the
  * workbook's hint box (a hint on an earlier answer says so), and below them its request.
  */
private[interactionInfo] object HintPanel {
  def apply[F <: InteractionFormat](view: InteractionFeedbackView[F]): Element = {
    val sources = view.scaffoldings.map(_.map(_._1)).distinct
    // The scaffolder chosen; none chooses the one of the latest hint, as the rail's Tipp row does, else the first.
    val chosen = Var(Option.empty[ScaffolderReference])
    val source: Signal[Option[ScaffolderReference]] = view.scaffoldings.combineWith(chosen.signal).map((all, choice) =>
      choice.filter(at => all.exists(_._1 == at)).orElse(HintRow.received(all).maxByOption(_.hint.at).map(_.source))
        .orElse(all.headOption.map(_._1))).distinct
    val at = sources.combineWith(source).map((all, current) => current.fold(0)(all.indexOf(_).max(0)))
    val stepTo = new EventBus[Int]
    val labels = Stepper.Labels(view.label(WorkbookLabel.InteractionRow("Previous")), view.label(WorkbookLabel.InteractionRow("Next")))

    def name(report: Signal[Option[ScaffoldingReport]]): Signal[String] = report.map(_.map(_.kind match {
      case ScaffoldingReport.Kind.Steps(_) => WorkbookLabel.InteractionRow("CardSource")
      case ScaffoldingReport.Kind.Ai => WorkbookLabel.InteractionRow("AiSource")
      case ScaffoldingReport.Kind.Single => WorkbookLabel.InteractionRow("HintSource")
    }).getOrElse(WorkbookLabel.InteractionRow("HintSource"))).distinct.flatMapSwitch(view.label)

    def hints(chosen: ScaffolderReference): Element = {
      val report = view.scaffoldings.map(_.find(_._1 == chosen).map(_._2))
      val received = view.scaffoldings.map(all => HintRow.received(all.filter(_._1 == chosen)))
      div(cls := "hint-panel__source",
        Stepper(sources.map(_.size), at, stepTo.emit, name(report), labels),
        div(cls := "hint-panel__hints", aria.live := "polite",
          children <-- received.map(_.map(hint => div(cls := "exercise-instruction instruction-hint hint-panel__hint",
            div(cls := "labeled_container_label", HintRow.hintTitle(view, hint),
              Option.when(!hint.hint.onCurrentAnswer)(span(" · ", child.text <-- view.label(WorkbookLabel.InteractionRow("EarlierAnswer"))))),
            div(cls := "labeled_container_content feedback-hint-text",
              child.text <-- view.languageSelection.map(hint.hint.text.resolveText))))),
          child.maybe <-- received.map(_.isEmpty).distinct.map(Option.when(_)(
            span(cls := "interaction-drawer__note", role := "status", child.text <-- HintRow.statusText(view))))),
        div(cls := "hint-panel__action", HintRow.request(view, chosen, report, () => ())))
    }

    div(cls := "hint-panel", stepTo.events.withCurrentValueOf(sources).map((index, all) => all.lift(index)) --> chosen.writer,
      child.maybe <-- source.map(_.map(hints)))
  }
}
